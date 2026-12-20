package dev.cluvex.zedsecure.core

import dev.cluvex.zedsecure.domain.config.AetherCommand
import dev.cluvex.zedsecure.domain.config.AetherProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class JvmAetherTools(
    private val binary: () -> File?,
    private val directory: File,
    private val environment: Map<String, String> = emptyMap(),
    private val launcher: (ProcessBuilder) -> Process = { it.start() },
) : AetherTools {
    override val supported: Boolean
        get() = binary()?.let { it.isFile && it.canExecute() } == true

    override fun identities(): List<AetherIdentity> = AetherKeys.ALL_FILES.mapNotNull { name ->
        File(directory, name).takeIf { it.isFile }?.let { runCatching { AetherKeys.parseIdentity(name, it.readText()) }.getOrNull() }
    }

    override suspend fun register(kind: String, api: AetherApi, onLine: (String) -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val renewal = File(directory, "renewal").apply { deleteRecursively(); mkdirs() }
            val arguments = listOf("--register", kind, "--config", File(renewal, "aether.toml").absolutePath) +
                api.arguments() + listOf("--log-level", "info")
            val code = run(arguments, renewal, REGISTER_MS) { line -> onLine(line); false }
            val produced = renewal.listFiles { f -> f.isFile && f.name.endsWith(".toml") && "lastconn" !in f.name }.orEmpty()
            if (produced.isEmpty()) {
                renewal.deleteRecursively()
                error("no keys were registered (exit $code)")
            }
            produced.forEach { it.copyTo(File(directory, it.name), overwrite = true) }
            renewal.deleteRecursively()
            Unit
        }
    }

    override suspend fun scan(profile: AetherProfile, onLine: (String) -> Unit): Result<AetherScanResult> = withContext(Dispatchers.IO) {
        runCatching {
            val state = AetherScanLines.State(needsExit = profile.exitLoc.isNotBlank())
            val arguments = AetherCommand.build(
                profile.copy(command = ""),
                bindPort = 0,
                configPath = File(directory, "aether.toml").absolutePath,
                scan = true,
            )
            run(arguments, directory, SCAN_MS) { line ->
                onLine(line)
                state.feed(line)
                state.done
            }
            state.result.takeIf { it.found } ?: error("no endpoint found")
        }
    }

    private suspend fun run(arguments: List<String>, workDir: File, timeoutMs: Long, onLine: (String) -> Boolean): Int {
        val bin = binary()?.takeIf { it.isFile && it.canExecute() } ?: error("the Aether core is not available")
        workDir.mkdirs()
        directory.mkdirs()
        val builder = ProcessBuilder(listOf(bin.absolutePath) + arguments).directory(workDir).redirectErrorStream(true)
        builder.environment().apply {
            keys.filter { it.startsWith("AETHER_") }.forEach { remove(it) }
            put("HOME", directory.absolutePath)
            put("NO_COLOR", "1")
            putAll(environment)
        }
        val process = launcher(builder)
        val finished = AtomicBoolean(false)
        Thread {
            runCatching {
                process.inputStream.bufferedReader().forEachLine { raw ->
                    if (raw.isBlank()) return@forEachLine
                    val (level, text) = AetherProcess.parse(raw.trimEnd())
                    LogBus.log(LogSource.Aether, level, text)
                    if (onLine(text)) finished.set(true)
                }
            }
        }.apply { isDaemon = true; name = "aether-tool"; start() }
        try {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (process.isAlive && !finished.get() && System.currentTimeMillis() < deadline) delay(250)
        } finally {
            if (process.isAlive) {
                process.destroy()
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
            }
        }
        return runCatching { process.exitValue() }.getOrDefault(-1)
    }

    private companion object {
        const val REGISTER_MS = 4 * 60_000L
        const val SCAN_MS = 8 * 60_000L
    }
}
