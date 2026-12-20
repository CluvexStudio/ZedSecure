package dev.cluvex.zedsecure.core

import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class AetherProcess(
    private val binary: File,
    private val workDir: File,
    private val environment: Map<String, String> = emptyMap(),
    private val launcher: (ProcessBuilder) -> Process = { it.start() },
    private val onLine: (level: Char, text: String) -> Unit,
) {
    enum class Failure { Missing, Exited, NoEchKey, Fatal, Timeout }

    @Volatile var failure: Failure? = null
        private set

    @Volatile var failureText: String = ""
        private set

    @Volatile private var process: Process? = null

    @Volatile private var stopping = false

    val isRunning: Boolean get() = process?.isAlive == true

    fun start(arguments: List<String>): Boolean {
        stop()
        stopping = false
        failure = null
        failureText = ""
        if (!binary.isFile || !binary.canExecute()) {
            failure = Failure.Missing
            return false
        }
        workDir.mkdirs()
        return runCatching {
            val builder = ProcessBuilder(listOf(binary.absolutePath) + arguments)
                .directory(workDir)
                .redirectErrorStream(true)
            builder.environment().apply {
                keys.filter { it.startsWith("AETHER_") }.forEach { remove(it) }
                put("HOME", workDir.absolutePath)
                put("NO_COLOR", "1")
                putAll(environment)
            }
            val started = launcher(builder)
            process = started
            Thread {
                runCatching {
                    started.inputStream.bufferedReader().forEachLine { raw -> read(raw) }
                }
                val code = runCatching { started.waitFor() }.getOrDefault(-1)
                if (!stopping && failure == null) {
                    failure = Failure.Exited
                    if (failureText.isEmpty()) failureText = "exit $code"
                }
                onLine('I', "the core stopped (exit $code)")
            }.apply { isDaemon = true; name = "aether-output"; start() }
            true
        }.getOrElse {
            failure = Failure.Fatal
            failureText = it.message.orEmpty()
            false
        }
    }

    private fun read(raw: String) {
        val line = raw.trimEnd()
        if (line.isEmpty()) return
        val (level, text) = parse(line)
        if (text.contains(NO_ECH_KEY)) {
            failure = Failure.NoEchKey
            failureText = text
        } else if (line.startsWith("Error:")) {
            failure = Failure.Fatal
            failureText = line.removePrefix("Error:").trim()
        }
        onLine(level, text)
    }

    fun awaitReady(port: Int, budgetMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + budgetMs
        var socket: Socket? = null
        try {
            while (System.currentTimeMillis() < deadline) {
                if (stopping || !isRunning) return false
                if (failure == Failure.NoEchKey || failure == Failure.Fatal) return false
                if (socket == null) {
                    socket = runCatching {
                        Socket().apply {
                            connect(InetSocketAddress("127.0.0.1", port), 1_000)
                            soTimeout = POLL_MS.toInt()
                            getOutputStream().apply { write(GREETING); flush() }
                        }
                    }.getOrNull()
                    if (socket == null) {
                        Thread.sleep(POLL_MS)
                        continue
                    }
                }
                try {
                    val input = socket.getInputStream()
                    val version = input.read()
                    val method = input.read()
                    if (version == 5 && (method == 0 || method == 0xFF)) return true
                    runCatching { socket.close() }
                    socket = null
                    Thread.sleep(POLL_MS)
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                    runCatching { socket?.close() }
                    socket = null
                    Thread.sleep(POLL_MS)
                }
            }
            if (failure == null) failure = Failure.Timeout
            return false
        } finally {
            runCatching { socket?.close() }
        }
    }

    fun stop() {
        stopping = true
        val running = process ?: return
        process = null
        runCatching {
            running.destroy()
            if (!running.waitFor(2, TimeUnit.SECONDS)) running.destroyForcibly()
        }
    }

    companion object {
        fun parse(line: String): Pair<Char, String> {
            val match = HEADER.find(line)
            val level = when (match?.groupValues?.get(2)) {
                "ERROR" -> 'E'
                "WARN" -> 'W'
                "DEBUG", "TRACE" -> 'D'
                else -> if (line.startsWith("Error:")) 'E' else 'I'
            }
            return level to (match?.groupValues?.get(4) ?: line)
        }

        private val HEADER = Regex("""^\[(\S+)\s+(ERROR|WARN|INFO|DEBUG|TRACE)\s+(\S+)]\s?(.*)$""")
        private const val NO_ECH_KEY = "ECH is on but there is no ECH key to offer"
        private val GREETING = byteArrayOf(5, 1, 0)
        private const val POLL_MS = 500L
    }
}
