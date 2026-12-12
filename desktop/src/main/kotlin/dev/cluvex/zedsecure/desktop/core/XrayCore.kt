package dev.cluvex.zedsecure.desktop.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

class XrayCore(
    private val workDir: File,
    private val engineCgroup: String? = null,
    private val reportConnections: Boolean = true,
) {
    @Volatile private var process: Process? = null
    @Volatile private var stopped = false
    @Volatile private var config: File? = null
    private val lock = Any()

    val isRunning: Boolean get() = process?.isAlive == true

    @Volatile private var logSource = dev.cluvex.zedsecure.core.LogSource.Xray

    fun start(configJson: String, configName: String = "xray-config.json"): Boolean {
        logSource = dev.cluvex.zedsecure.core.LogSource.Xray
        val cfg = write(configName, configJson)
        return launch(localPorts(configJson)) { bin -> arrayOf(bin.absolutePath, "run", "-c", cfg.absolutePath) }
            .also { started -> if (!started) dropConfig() }
    }

    fun startSingBox(configJson: String): Boolean {
        logSource = dev.cluvex.zedsecure.core.LogSource.SingBox
        val cfg = write("sing-box-config.json", configJson)
        val dir = File(workDir, "sing-box").apply { mkdirs() }
        return launch(localPorts(configJson)) { bin -> arrayOf(bin.absolutePath, "singbox", "-c", cfg.absolutePath, "-D", dir.absolutePath) }
            .also { started -> if (!started) dropConfig() }
    }

    private fun write(name: String, text: String): File =
        File(workDir, name).also { file ->
            file.writeText(text)
            config = file
        }

    private fun dropConfig() {
        config?.delete()
        config = null
    }

    private fun echo(source: dev.cluvex.zedsecure.core.LogSource, line: String) {
        if (line.startsWith(CONN_PREFIX)) {
            dev.cluvex.zedsecure.core.ConnectionFeed.pushLine(line.substring(CONN_PREFIX.length))
            return
        }
        println("[xray] $line")
        if (line.isNotBlank()) {
            val text = line.replace(Regex("^\\d{4}/\\d\\d/\\d\\d \\d\\d:\\d\\d:\\d\\d(\\.\\d+)? "), "")
            dev.cluvex.zedsecure.core.LogBus.log(source, dev.cluvex.zedsecure.core.LogBus.levelIn(text), text)
        }
    }

    private fun launch(readyPorts: List<Int>, command: (File) -> Array<String>): Boolean {
        val bin = XrayBinary.extract(workDir) ?: run {
            System.err.println("no bundled xray for ${Os.current}")
            return false
        }
        if (stopped) return false
        return try {
            val started = EngineCgroup.start(
                ProcessBuilder(*command(bin))
                    .directory(workDir)
                    .apply {
                        environment()["XRAY_LOCATION_ASSET"] = DesktopGeoAssets.dir.absolutePath
                        if (reportConnections) environment()["ZEDSECURE_CONNS"] = "1"
                    },
                engineCgroup,
            )
            val kept = synchronized(lock) {
                if (stopped) false else { process = started; true }
            }
            if (!kept) {
                stopProcess(started)
                return false
            }
            val source = logSource
            Thread { runCatching { started.inputStream.bufferedReader().forEachLine { echo(source, it) } } }
                .apply { isDaemon = true }.start()
            Thread { runCatching { started.errorStream.bufferedReader().forEachLine { echo(source, it) } } }
                .apply { isDaemon = true }.start()
            if (readyPorts.isEmpty()) {
                Thread.sleep(300)
                process?.isAlive == true
            } else {
                waitReady(readyPorts)
            }
        } catch (e: Exception) {
            System.err.println("xray start failed: ${e.message}")
            false
        }
    }

    private fun waitReady(ports: List<Int>): Boolean {
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val running = process ?: return false
            if (!running.isAlive) return false
            if (ports.any { accepts(it) }) return true
            Thread.sleep(25)
        }
        println("[xray] the local port did not open within ${READY_TIMEOUT_MS / 1000}s; going on")
        return process?.isAlive == true
    }

    private fun accepts(port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 200) }
        true
    }.getOrDefault(false)

    fun stop() {
        val running = synchronized(lock) {
            stopped = true
            process.also { process = null }
        }
        running?.let { stopProcess(it) }
        dropConfig()
    }

    companion object {
        private const val CONN_PREFIX = "zedconn "

        private const val READY_TIMEOUT_MS = 20_000L
        private val LOCAL_LISTEN = setOf("127.0.0.1", "localhost", "::1", "0.0.0.0", "::", "")

        internal fun localPorts(configJson: String): List<Int> = runCatching {
            val root = Json.parseToJsonElement(configJson) as? JsonObject ?: return emptyList()
            val inbounds = root["inbounds"] as? JsonArray ?: return emptyList()
            inbounds.mapNotNull { element ->
                val inbound = element as? JsonObject ?: return@mapNotNull null
                val listen = (inbound["listen"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val port = (inbound["port"] as? JsonPrimitive)?.intOrNull
                    ?: (inbound["listen_port"] as? JsonPrimitive)?.intOrNull
                port?.takeIf { it in 1..65535 && listen in LOCAL_LISTEN }
            }.distinct()
        }.getOrDefault(emptyList())

        fun stopProcess(process: Process, graceMs: Long = 3_000) {
            runCatching {
                process.destroy()
                if (!process.waitFor(graceMs, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    process.waitFor(2, TimeUnit.SECONDS)
                }
            }
        }
    }
}

object XrayBinary {
    fun extract(workDir: File): File? {
        val (sub, name) = when (Os.current) {
            Os.LINUX -> "linux" to "xray"
            Os.MACOS -> "macos" to "xray"
            Os.WINDOWS -> "windows" to "xray.exe"
            else -> return null
        }
        val out = File(workDir, name)
        if (!BinaryInstall.install("/bin/$sub/$name", out)) return null
        when (Os.current) {
            Os.LINUX -> "libcronet.so"
            Os.WINDOWS -> "libcronet.dll"
            else -> null
        }?.let { cronet -> BinaryInstall.install("/bin/$sub/$cronet", File(workDir, cronet), executable = false) }
        return out
    }

    fun replace(source: InputStream, target: File): Boolean = BinaryInstall.replace(source, target)
}

internal object BinaryInstall {
    private val installed = HashSet<String>()

    @Synchronized
    fun install(resource: String, target: File, executable: Boolean = true): Boolean {
        val key = target.absolutePath
        if (key in installed && target.isFile) return true
        val stream = BinaryInstall::class.java.getResourceAsStream(resource) ?: return target.isFile
        if (!replace(stream, target) && !target.isFile) return false
        if (executable) target.setExecutable(true)
        installed += key
        return true
    }

    @Synchronized
    fun replace(source: InputStream, target: File): Boolean {
        target.parentFile?.mkdirs()
        val staged = runCatching { File.createTempFile("${target.name}.", ".new", target.parentFile) }
            .getOrElse { source.close(); return false }
        return runCatching {
            source.use { input -> staged.outputStream().use { input.copyTo(it) } }
            if (target.canExecute()) staged.setExecutable(true)
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            true
        }.getOrElse {
            staged.delete()
            false
        }
    }
}
