package dev.cluvex.zedsecure.desktop.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.nio.file.Files

class PerAppTun(
    private val socksPort: Int,
    private val workDir: File,
    private val programs: List<String>,
    private val include: Boolean,
    private val bypassIps: List<String> = emptyList(),
    private val udpOverTcp: Boolean = false,
    private val dnsServers: String = ZeptunTun.DEFAULT_DNS,
    private val askPassword: ((retry: Boolean) -> AdminAnswer?)? = null,
    private val excludeCgroup: String? = null,
    private val physicalInterface: String? = null,
) : DesktopTun {
    @Volatile private var up = false
    @Volatile private var state: File? = null

    override fun start(): Boolean = when (Os.current) {
        Os.LINUX -> startLinux()
        Os.WINDOWS -> startWindows()
        else -> false
    }

    override fun stop() {
        if (!up) return
        up = false
        when (Os.current) {
            Os.LINUX -> {
                LinuxBroker.tunDown()
                if (excludeCgroup != null) LinuxBroker.includeEngines()
            }
            Os.WINDOWS -> {
                WindowsElevation.appsDown()
                discard()
            }
            else -> Unit
        }
    }

    private fun startLinux(): Boolean {
        if (!LinuxBroker.ensureEngine(workDir, askPassword)) return false
        excludeCgroup?.let { cgroup ->
            LinuxBroker.excludeEngines(cgroup).exceptionOrNull()?.let {
                println("[tun] ${it.message}")
                return false
            }
        }
        val result = LinuxBroker.appsUp(socksPort, udpOverTcp, ZeptunTun.dnsAddress(dnsServers), include, programs, bypassIps)
        result.exceptionOrNull()?.let { println("[tun] ${it.message}") }
        up = result.isSuccess
        if (!up && excludeCgroup != null) LinuxBroker.includeEngines()
        return up
    }

    private fun startWindows(): Boolean {
        val xray = XrayBinary.extract(workDir) ?: run {
            println("[tun] the per-app engine is not bundled with this build")
            return false
        }
        val dir = runCatching { Files.createTempDirectory(workDir.also { it.mkdirs() }.toPath(), "apps-").toFile() }
            .onFailure { println("[tun] could not create a state directory: ${it.message}") }
            .getOrNull() ?: return false
        state = dir
        fun stage(withIpv6: Boolean) {
            File(dir, "engine.json").writeText(
                config(socksPort, programs, include, physicalInterface, withIpv6, HevWindowsTun.ADAPTER, stack = "gvisor"),
            )
            File(dir, "tun.properties").writeText(HevWindowsTun.plan(bypassIps, dnsServers, withIpv6))
            File(dir, "engine.path").writeText(xray.absolutePath)
        }
        if (runCatching { stage(withIpv6 = true) }.isFailure || !WindowsElevation.ensure(workDir)) {
            discard()
            return false
        }
        val first = WindowsElevation.appsUp(dir)
        val result = if (first.isFailure && refusedIpv6(first.exceptionOrNull()?.message)) {
            println("[tun] Windows refused an IPv6 address on the tunnel; starting it with IPv4 only")
            runCatching { stage(withIpv6 = false) }.fold({ WindowsElevation.appsUp(dir) }, { Result.failure(it) })
        } else {
            first
        }
        result.onFailure {
            println("[tun] ${it.message}")
            discard()
            return false
        }
        up = true
        return true
    }

    private fun discard() {
        val dir = state ?: return
        state = null
        runCatching { File(dir, "hev.log").readLines().takeLast(20) }.getOrNull()
            ?.filter { it.isNotBlank() }
            ?.forEach { println("[apps] $it") }
        runCatching { dir.deleteRecursively() }
    }

    companion object {
        fun supported(os: Os = Os.current): Boolean = os == Os.LINUX || os == Os.WINDOWS

        fun programsFor(selected: Collection<String>, os: Os = Os.current): List<String> =
            selected.map { it.trim() }.filter { path ->
                when (os) {
                    Os.LINUX -> LinuxBroker.isProgramPath(path)
                    Os.WINDOWS -> WINDOWS_PATH.matches(path) && path.none { it == '"' || it.isISOControl() }
                    else -> false
                }
            }.distinct()

        internal fun refusedIpv6(error: String?): Boolean =
            error?.let { it.contains("ipv6", ignoreCase = true) || it.contains("fdfe:", ignoreCase = true) } == true

        internal fun config(
            socksPort: Int,
            programs: List<String>,
            include: Boolean,
            physicalInterface: String?,
            ipv6: Boolean,
            adapter: String,
            stack: String = "mixed",
        ): String {
            val pick = if (include) "proxy" else "direct"
            val rest = if (include) "direct" else "proxy"
            val names = programs.map { it.substringAfterLast('/').substringAfterLast('\\') }.filter { it.isNotEmpty() }.distinct()
            return buildJsonObject {
                putJsonObject("log") {
                    put("level", "warn")
                    put("timestamp", true)
                }
                putJsonArray("inbounds") {
                    addJsonObject {
                        put("type", "tun")
                        put("tag", "tun-in")
                        put("interface_name", adapter)
                        putJsonArray("address") {
                            add(JsonPrimitive("${HevWindowsTun.ADDRESS}/30"))
                            if (ipv6) add(JsonPrimitive("${HevWindowsTun.ADDRESS6}/126"))
                        }
                        put("auto_route", false)
                        put("stack", stack)
                    }
                }
                putJsonArray("outbounds") {
                    addJsonObject {
                        put("type", "socks")
                        put("tag", "proxy")
                        put("server", "127.0.0.1")
                        put("server_port", socksPort)
                        put("version", "5")
                    }
                    addJsonObject {
                        put("type", "direct")
                        put("tag", "direct")
                    }
                }
                putJsonObject("route") {
                    put("find_process", true)
                    if (physicalInterface.isNullOrBlank()) put("auto_detect_interface", true)
                    else put("default_interface", physicalInterface)
                    putJsonArray("rules") {
                        addJsonObject {
                            put("port", 53)
                            put("outbound", "proxy")
                        }
                        addJsonObject {
                            put("process_path", buildJsonArray { programs.forEach { add(JsonPrimitive(it)) } })
                            put("outbound", pick)
                        }
                        addJsonObject {
                            put("process_name", buildJsonArray { names.forEach { add(JsonPrimitive(it)) } })
                            put("outbound", pick)
                        }
                    }
                    put("final", rest)
                }
            }.toString()
        }

        private val WINDOWS_PATH = Regex("""^(?:[A-Za-z]:\\|\\\\)[^<>|?*]+$""")
    }
}
