package dev.cluvex.zedsecure.desktop.core

import dev.cluvex.zedsecure.core.AetherProcess
import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.core.LogSource
import java.io.File

class DesktopAether(workDir: File, private val engineCgroup: String? = null) {
    val directory: File = File(workDir, "aether").apply { mkdirs() }
    val configPath: String = File(directory, "aether.toml").absolutePath

    private val process: AetherProcess? = BundledBinary.extract(workDir, "aether", "aether.exe")?.let { binary ->
        AetherProcess(
            binary = binary,
            workDir = directory,
            launcher = { builder -> EngineCgroup.start(builder, engineCgroup) },
            onLine = { level, text ->
                println("[aether] $text")
                LogBus.log(LogSource.Aether, level, text)
            },
        )
    }

    val isRunning: Boolean get() = process?.isRunning == true

    fun start(arguments: List<String>, port: Int, budgetMs: Long): Result<Int> {
        val engine = process ?: return Result.failure(IllegalStateException("Aether is not bundled for ${Os.current}"))
        if (!engine.start(arguments) || !engine.awaitReady(port, budgetMs)) {
            val reason = when (engine.failure) {
                AetherProcess.Failure.Missing -> "Aether is not bundled for ${Os.current}"
                AetherProcess.Failure.NoEchKey -> "ECH is on, but no usable ECH key was found, so Aether stopped instead of sending the server name in the clear"
                AetherProcess.Failure.Timeout -> "Aether found no working WARP gateway in time"
                AetherProcess.Failure.Fatal -> "Aether: ${engine.failureText.take(200)}"
                else -> "Aether stopped running"
            }
            engine.stop()
            return Result.failure(IllegalStateException(reason))
        }
        return Result.success(port)
    }

    fun stop() {
        process?.stop()
    }
}
