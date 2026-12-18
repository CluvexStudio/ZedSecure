@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSError
import platform.Foundation.NSHTTPCookieAcceptPolicyNever
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.uploadTaskWithRequest
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class HttpReply(val code: Int, val body: ByteArray, val headers: Map<String, String>)

internal class IosNetworkException(val code: Long, message: String) : Exception(message) {
    val timedOut: Boolean get() = code == -1001L
}

internal object IosHttp {
    const val MAX_BODY = 32 * 1024 * 1024

    private fun configuration(): NSURLSessionConfiguration =
        NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
            URLCache = null
            requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
            HTTPShouldSetCookies = false
            HTTPCookieAcceptPolicy = NSHTTPCookieAcceptPolicyNever
            timeoutIntervalForResource = 600.0
            waitsForConnectivity = false
        }

    private val session: NSURLSession by lazy { NSURLSession.sessionWithConfiguration(configuration()) }

    private val streams = StreamDelegate()

    val streamSession: NSURLSession by lazy {
        val queue = NSOperationQueue().apply { maxConcurrentOperationCount = 1 }
        NSURLSession.sessionWithConfiguration(configuration(), streams, queue)
    }

    fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        timeoutMs: Int,
    ): NSMutableURLRequest {
        val target = NSURL.URLWithString(url) ?: throw IllegalArgumentException("not a web address: $url")
        val request = NSMutableURLRequest.requestWithURL(target)
        request.setHTTPMethod(method)
        request.timeoutInterval = timeoutMs.coerceAtLeast(1_000) / 1000.0
        request.cachePolicy = NSURLRequestReloadIgnoringLocalCacheData
        headers.forEach { (name, value) ->
            if (!name.equals("Connection", ignoreCase = true) && !name.equals("Host", ignoreCase = true)) {
                request.setValue(value, forHTTPHeaderField = name)
            }
        }
        if (body != null) request.setHTTPBody(body.toNSData())
        return request
    }

    private fun reply(data: platform.Foundation.NSData?, response: NSURLResponse?, error: NSError?): Result<HttpReply> {
        if (error != null) return Result.failure(error.asException())
        val http = response as? NSHTTPURLResponse ?: return Result.failure(IllegalStateException("the server sent no HTTP answer"))
        val bytes = data?.toByteArray() ?: ByteArray(0)
        if (bytes.size > MAX_BODY) return Result.failure(IllegalStateException("the answer is larger than 32 MB"))
        return Result.success(HttpReply(http.statusCode.toInt(), bytes, headersOf(http)))
    }

    suspend fun send(request: NSURLRequest): HttpReply = suspendCancellableCoroutine { continuation ->
        val task = session.dataTaskWithRequest(request) { data, response, error ->
            reply(data, response, error).fold(
                onSuccess = { continuation.resume(it) },
                onFailure = { continuation.resumeWithException(it) },
            )
        }
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }

    fun sendBlocking(request: NSURLRequest): HttpReply {
        val done = dispatch_semaphore_create(0)
        var outcome: Result<HttpReply>? = null
        val task = session.dataTaskWithRequest(request) { data, response, error ->
            outcome = reply(data, response, error)
            dispatch_semaphore_signal(done)
        }
        task.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        return outcome!!.getOrThrow()
    }

    fun headersOf(response: NSHTTPURLResponse): Map<String, String> =
        response.allHeaderFields.entries.mapNotNull { (name, value) ->
            val key = (name as? String)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            key to (value?.toString() ?: return@mapNotNull null)
        }.toMap()

    fun register(task: NSURLSessionTask, listener: StreamListener) = streams.register(task, listener)
}

internal fun NSError.asException(): Exception = IosNetworkException(code, localizedDescription)

internal interface StreamListener {
    fun onResponse(response: NSHTTPURLResponse) = Unit

    fun onData(bytes: ByteArray): Boolean = true

    fun onSent(bytes: Long): Boolean = true

    fun onDone(error: NSError?)
}

private class StreamDelegate : NSObject(), NSURLSessionDataDelegateProtocol {
    private val guard = Guard()
    private val listeners = HashMap<ULong, StreamListener>()

    fun register(task: NSURLSessionTask, listener: StreamListener) {
        guard.locked { listeners[task.taskIdentifier] = listener }
    }

    private fun find(task: NSURLSessionTask): StreamListener? = guard.locked { listeners[task.taskIdentifier] }

    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveResponse: NSURLResponse,
        completionHandler: (NSURLSessionResponseDisposition) -> Unit,
    ) {
        (didReceiveResponse as? NSHTTPURLResponse)?.let { find(dataTask)?.onResponse(it) }
        completionHandler(NSURLSessionResponseAllow)
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: platform.Foundation.NSData) {
        val listener = find(dataTask) ?: return
        if (!listener.onData(didReceiveData.toByteArray())) dataTask.cancel()
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didSendBodyData: Long,
        totalBytesSent: Long,
        totalBytesExpectedToSend: Long,
    ) {
        val listener = find(task) ?: return
        if (!listener.onSent(didSendBodyData)) task.cancel()
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        val listener = guard.locked { listeners.remove(task.taskIdentifier) } ?: return
        listener.onDone(didCompleteWithError)
    }
}

internal fun uploadTask(request: NSURLRequest, body: ByteArray): NSURLSessionTask =
    IosHttp.streamSession.uploadTaskWithRequest(request, fromData = body.toNSData())

internal fun streamTask(request: NSURLRequest): NSURLSessionTask = IosHttp.streamSession.dataTaskWithRequest(request)
