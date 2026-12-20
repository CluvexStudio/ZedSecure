package dev.cluvex.zedsecure.core

import android.content.Context
import dev.cluvex.zedsecure.R
import dev.cluvex.zedsecure.core.AppLog as Log
import java.io.File

class AetherController(private val context: Context) {
    val directory: File = File(context.filesDir, "aether").apply { mkdirs() }
    val configPath: String = File(directory, "aether.toml").absolutePath

    private val process = AetherProcess(
        binary = binary(context),
        workDir = directory,
        environment = mapOf("TMPDIR" to context.cacheDir.absolutePath),
        onLine = { level, text ->
            when (level) {
                'E' -> Log.e(TAG, text)
                'W' -> Log.w(TAG, text)
                'D' -> Log.d(TAG, text)
                else -> Log.i(TAG, text)
            }
        },
    )

    val isRunning: Boolean get() = process.isRunning

    fun start(arguments: List<String>): Boolean = process.start(arguments)

    fun awaitReady(port: Int, budgetMs: Long): Boolean = process.awaitReady(port, budgetMs)

    fun stop() = process.stop()

    fun failureMessage(): String = when (process.failure) {
        AetherProcess.Failure.Missing -> context.getString(R.string.aether_missing)
        AetherProcess.Failure.NoEchKey -> context.getString(R.string.aether_no_ech_key)
        AetherProcess.Failure.Timeout -> context.getString(R.string.aether_timeout)
        AetherProcess.Failure.Fatal -> context.getString(R.string.aether_failed_reason, process.failureText.take(200))
        AetherProcess.Failure.Exited, null -> context.getString(R.string.aether_stopped)
    }

    companion object {
        private const val TAG = "Aether"

        fun binary(context: Context): File = File(context.applicationInfo.nativeLibraryDir, "libaether.so")

        fun isSupported(context: Context): Boolean = binary(context).let { it.isFile && it.canExecute() }
    }
}
