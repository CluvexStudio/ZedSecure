package dev.cluvex.zedsecure.data.net

import dev.cluvex.zedsecure.platform.IosHttp
import dev.cluvex.zedsecure.platform.StreamListener
import dev.cluvex.zedsecure.platform.asException
import dev.cluvex.zedsecure.platform.streamTask
import dev.cluvex.zedsecure.platform.uploadTask
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURLSessionTask
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.TimeSource

internal actual fun openSpeedLink(host: String, socksPort: Int?): SpeedLink = IosSpeedLink(host)

private class SpeedStopped : Exception("speed test stopped")

private class IosSpeedLink(private val host: String) : SpeedLink {
    private val running = HashSet<NSURLSessionTask>()

    override suspend fun get(path: String, keepBody: Boolean, onBytes: (Long) -> Boolean): SpeedResponse =
        exchange("GET", path, 0L, keepBody, onBytes)

    override suspend fun post(path: String, bytes: Long, onBytes: (Long) -> Boolean): SpeedResponse =
        exchange("POST", path, bytes, false, onBytes)

    override fun close() {
        val tasks = synchronizedTasks { running.toList().also { running.clear() } }
        tasks.forEach { it.cancel() }
    }

    private val lock = dev.cluvex.zedsecure.platform.Guard()

    private fun <T> synchronizedTasks(block: () -> T): T = lock.locked(block)

    private suspend fun exchange(
        method: String,
        path: String,
        uploadBytes: Long,
        keepBody: Boolean,
        onBytes: (Long) -> Boolean,
    ): SpeedResponse {
        val headers = buildMap {
            put("User-Agent", "ZedSecure-SpeedTest")
            put("Accept", "*/*")
            put("Accept-Encoding", "identity")
            put("Origin", "https://$host")
            if (method == "POST") put("Content-Type", "text/plain;charset=UTF-8")
        }
        val request = IosHttp.request(method, "https://$host$path", headers, null, READ_TIMEOUT_MS)
        val payload = if (method == "POST") ByteArray(uploadBytes.toInt()) { '0'.code.toByte() } else null
        val started = TimeSource.Monotonic.markNow()
        return suspendCancellableCoroutine { continuation ->
            val task = if (payload != null) uploadTask(request, payload) else streamTask(request)
            var responseAt = -1L
            var status = 0
            var headerMap: Map<String, String> = emptyMap()
            var headerBytes = 0L
            var body = 0L
            var stopped = false
            val kept = if (keepBody) ArrayList<ByteArray>() else null
            IosHttp.register(task, object : StreamListener {
                override fun onResponse(response: NSHTTPURLResponse) {
                    responseAt = started.elapsedNow().inWholeNanoseconds
                    status = response.statusCode.toInt()
                    headerMap = IosHttp.headersOf(response)
                    headerBytes = 17L + headerMap.entries.sumOf { (k, v) -> k.length + v.length + 4L } + 2L
                }

                override fun onData(bytes: ByteArray): Boolean {
                    body += bytes.size
                    kept?.add(bytes)
                    if (!onBytes(bytes.size.toLong())) {
                        stopped = true
                        return false
                    }
                    return true
                }

                override fun onSent(bytes: Long): Boolean {
                    if (!onBytes(bytes)) {
                        stopped = true
                        return false
                    }
                    return true
                }

                override fun onDone(error: NSError?) {
                    synchronizedTasks { running.remove(task) }
                    val ended = started.elapsedNow().inWholeNanoseconds
                    when {
                        stopped -> continuation.resumeWithException(SpeedStopped())
                        error != null -> continuation.resumeWithException(error.asException())
                        else -> {
                            val firstByte = if (responseAt >= 0) responseAt else ended
                            val text = kept?.let { parts ->
                                val all = ByteArray(parts.sumOf { it.size })
                                var at = 0
                                parts.forEach { it.copyInto(all, at); at += it.size }
                                all.decodeToString()
                            }
                            continuation.resume(
                                SpeedResponse(
                                    status = status,
                                    ttfbMs = firstByte / 1_000_000.0,
                                    payloadMs = (ended - firstByte) / 1_000_000.0,
                                    headerBytes = headerBytes,
                                    bodyBytes = body,
                                    serverTiming = headerMap["server-timing"],
                                    headers = headerMap,
                                    body = text,
                                ),
                            )
                        }
                    }
                }
            })
            synchronizedTasks { running.add(task) }
            continuation.invokeOnCancellation { task.cancel() }
            task.resume()
        }
    }

    private companion object {
        const val READ_TIMEOUT_MS = 20_000
    }
}
