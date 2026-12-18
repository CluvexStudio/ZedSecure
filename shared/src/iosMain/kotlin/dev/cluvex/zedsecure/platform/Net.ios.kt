package dev.cluvex.zedsecure.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.TimeSource

internal actual suspend fun httpGetViaSocks(
    url: String,
    socksPort: Int?,
    userAgent: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    closeConnection: Boolean,
): String {
    val reply = IosHttp.send(IosHttp.request("GET", url, mapOf("User-Agent" to userAgent), null, connectTimeoutMs + readTimeoutMs))
    if (reply.code !in 200..299) throw IllegalStateException("HTTP ${reply.code}")
    return reply.body.decodeToString()
}

internal actual suspend fun httpTimedTransfer(
    url: String,
    socksPort: Int?,
    upload: Boolean,
    uploadBytes: Int,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
): HttpTiming {
    val headers = buildMap {
        put("User-Agent", "ZedSecure-SpeedTest")
        put("Accept-Encoding", "identity")
        if (upload) put("Content-Type", "application/octet-stream")
    }
    val request = IosHttp.request(if (upload) "POST" else "GET", url, headers, null, connectTimeoutMs + readTimeoutMs)
    val started = TimeSource.Monotonic.markNow()
    return suspendCancellableCoroutine { continuation ->
        var transferred = 0L
        var firstByte = -1L
        var status = 0
        var timing: String? = null
        val task = if (upload) uploadTask(request, ByteArray(uploadBytes)) else streamTask(request)
        IosHttp.register(task, object : StreamListener {
            override fun onResponse(response: NSHTTPURLResponse) {
                firstByte = started.elapsedNow().inWholeNanoseconds
                status = response.statusCode.toInt()
                timing = IosHttp.headersOf(response)["server-timing"]
            }

            override fun onData(bytes: ByteArray): Boolean {
                if (!upload) transferred += bytes.size
                return true
            }

            override fun onSent(bytes: Long): Boolean {
                if (upload) transferred += bytes
                return true
            }

            override fun onDone(error: NSError?) {
                val wall = started.elapsedNow().inWholeNanoseconds
                when {
                    error != null -> continuation.resumeWithException(error.asException())
                    status !in 200..299 -> continuation.resumeWithException(IllegalStateException("HTTP $status"))
                    else -> continuation.resume(
                        HttpTiming(
                            bytes = transferred,
                            wallNanos = wall,
                            ttfbNanos = if (firstByte >= 0) firstByte else wall,
                            serverMillis = serverTimingMillis(timing),
                        ),
                    )
                }
            }
        })
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

private fun serverTimingMillis(header: String?): Double {
    if (header.isNullOrBlank()) return 0.0
    val idx = header.indexOf("dur=", ignoreCase = true)
    if (idx < 0) return 0.0
    return header.substring(idx + 4).takeWhile { it.isDigit() || it == '.' }.toDoubleOrNull() ?: 0.0
}

internal actual suspend fun resolveHostAddress(host: String): String? = withContext(Dispatchers.IO) {
    PosixNet.resolve(host, 0, datagram = false).firstOrNull()?.let { PosixNet.numericHost(it) }
}

internal actual suspend fun dnsOverTcp(
    server: String,
    port: Int,
    query: ByteArray,
    socksPort: Int?,
    timeoutMs: Int,
): ByteArray = withContext(Dispatchers.IO) {
    val deadline = TimeSource.Monotonic.markNow()
    val fd = PosixNet.connectTcp(server, port, timeoutMs)
    if (fd < 0) throw IllegalStateException("could not reach $server:$port")
    try {
        val framed = byteArrayOf(((query.size shr 8) and 0xff).toByte(), (query.size and 0xff).toByte()) + query
        if (!PosixNet.writeAll(fd, framed, timeoutMs)) throw IllegalStateException("the DNS server closed the connection")
        val left = { (timeoutMs - deadline.elapsedNow().inWholeMilliseconds).toInt().coerceAtLeast(1) }
        val head = PosixNet.readExactly(fd, 2, left()) ?: throw IllegalStateException("the DNS server closed the connection")
        val length = ((head[0].toInt() and 0xff) shl 8) or (head[1].toInt() and 0xff)
        PosixNet.readExactly(fd, length, left()) ?: throw IllegalStateException("the DNS server closed the connection")
    } finally {
        PosixNet.shut(fd)
    }
}

internal actual suspend fun tcpConnectMillis(host: String, port: Int, timeoutMs: Int): Long = withContext(Dispatchers.IO) {
    val started = TimeSource.Monotonic.markNow()
    val fd = PosixNet.connectTcp(host, port, timeoutMs)
    if (fd < 0) return@withContext -1L
    val elapsed = started.elapsedNow().inWholeMilliseconds
    PosixNet.shut(fd)
    elapsed
}
