@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.Foundation.NSInputStream
import platform.Foundation.NSOutputStream
import platform.Foundation.NSStream
import platform.Foundation.NSStreamSocketSecurityLevelKey
import platform.Foundation.NSStreamSocketSecurityLevelNegotiatedSSL
import platform.Foundation.NSStreamStatusAtEnd
import platform.Foundation.NSStreamStatusClosed
import platform.Foundation.NSStreamStatusError
import platform.Foundation.getStreamsToHostWithName
import platform.posix.usleep
import kotlin.random.Random
import kotlin.time.TimeSource

private const val UDP_BUFFER = 4096

actual suspend fun dnsQuery(
    server: String,
    port: Int,
    name: String,
    type: DnsRecordType,
    transport: DnsTransport,
    timeoutMs: Int,
    ednsPayloadSize: Int,
    dnssecOk: Boolean,
): DnsResult = withContext(Dispatchers.IO) {
    val id = Random.nextInt(0, 0xFFFF)
    val query = runCatching { DnsWire.buildQuery(id, name, type, ednsPayloadSize, dnssecOk) }.getOrNull()
        ?: return@withContext DnsResult.Failed(DnsFailure.Malformed)
    when (transport) {
        DnsTransport.UDP -> overUdp(server, port, id, query, timeoutMs, name, type.value)
        DnsTransport.TCP -> overTcp(server, port, id, query, timeoutMs, name, type.value)
        DnsTransport.DOT -> overTls(server, port, id, query, timeoutMs, name, type.value)
        DnsTransport.DOH -> overHttps(server, id, query, timeoutMs, name, type.value)
    }
}

private fun overUdp(server: String, port: Int, id: Int, query: ByteArray, timeoutMs: Int, askedName: String, askedType: Int): DnsResult {
    val endpoint = PosixNet.resolve(server, port, datagram = true).firstOrNull() ?: return DnsResult.Failed(DnsFailure.Unreachable)
    val fd = PosixNet.openUdp(endpoint)
    if (fd < 0) return DnsResult.Failed(DnsFailure.Unreachable)
    try {
        val started = TimeSource.Monotonic.markNow()
        if (!PosixNet.sendTo(fd, endpoint, query)) return DnsResult.Failed(DnsFailure.Unreachable)
        val buffer = ByteArray(UDP_BUFFER)
        while (true) {
            val left = (timeoutMs - started.elapsedNow().inWholeMilliseconds).toInt()
            if (left <= 0) return DnsResult.Failed(DnsFailure.Timeout)
            val n = PosixNet.receive(fd, buffer, left)
            if (n < 0) return DnsResult.Failed(DnsFailure.Timeout)
            val parsed = DnsWire.parseReply(buffer, n, id, started.elapsedNow().inWholeMilliseconds, askedName, askedType)
            if (parsed is DnsResult.Failed && parsed.reason == DnsFailure.Mismatch) continue
            return parsed
        }
    } finally {
        PosixNet.shut(fd)
    }
}

private fun overTcp(server: String, port: Int, id: Int, query: ByteArray, timeoutMs: Int, askedName: String, askedType: Int): DnsResult {
    val started = TimeSource.Monotonic.markNow()
    val fd = PosixNet.connectTcp(server, port, timeoutMs)
    if (fd < 0) return DnsResult.Failed(DnsFailure.Unreachable)
    try {
        val framed = byteArrayOf(((query.size shr 8) and 0xff).toByte(), (query.size and 0xff).toByte()) + query
        if (!PosixNet.writeAll(fd, framed, timeoutMs)) return DnsResult.Failed(DnsFailure.Timeout)
        val left = { (timeoutMs - started.elapsedNow().inWholeMilliseconds).toInt().coerceAtLeast(1) }
        val head = PosixNet.readExactly(fd, 2, left()) ?: return DnsResult.Failed(DnsFailure.Timeout)
        val length = ((head[0].toInt() and 0xff) shl 8) or (head[1].toInt() and 0xff)
        if (length <= 0) return DnsResult.Failed(DnsFailure.Malformed)
        val reply = PosixNet.readExactly(fd, length, left()) ?: return DnsResult.Failed(DnsFailure.Timeout)
        return DnsWire.parseReply(reply, length, id, started.elapsedNow().inWholeMilliseconds, askedName, askedType)
    } finally {
        PosixNet.shut(fd)
    }
}

private fun overTls(server: String, port: Int, id: Int, query: ByteArray, timeoutMs: Int, askedName: String, askedType: Int): DnsResult = memScoped {
    val started = TimeSource.Monotonic.markNow()
    val inputVar = alloc<ObjCObjectVar<NSInputStream?>>()
    val outputVar = alloc<ObjCObjectVar<NSOutputStream?>>()
    NSStream.getStreamsToHostWithName(server, port.convert(), inputVar.ptr, outputVar.ptr)
    val input = inputVar.value ?: return@memScoped DnsResult.Failed(DnsFailure.Unreachable)
    val output = outputVar.value ?: return@memScoped DnsResult.Failed(DnsFailure.Unreachable)
    input.setProperty(NSStreamSocketSecurityLevelNegotiatedSSL, forKey = NSStreamSocketSecurityLevelKey)
    output.setProperty(NSStreamSocketSecurityLevelNegotiatedSSL, forKey = NSStreamSocketSecurityLevelKey)
    input.open()
    output.open()
    try {
        fun expired() = started.elapsedNow().inWholeMilliseconds >= timeoutMs
        fun broken(stream: NSStream) = stream.streamStatus.let { it == NSStreamStatusError || it == NSStreamStatusClosed }
        val framed = byteArrayOf(((query.size shr 8) and 0xff).toByte(), (query.size and 0xff).toByte()) + query
        var sent = 0
        while (sent < framed.size) {
            if (expired()) return@memScoped DnsResult.Failed(DnsFailure.Timeout)
            if (broken(output)) return@memScoped DnsResult.Failed(DnsFailure.Unreachable)
            if (!output.hasSpaceAvailable) {
                usleep(5_000u)
                continue
            }
            val n = framed.usePinned { output.write(it.addressOf(sent).reinterpret(), (framed.size - sent).convert()).toInt() }
            if (n < 0) return@memScoped DnsResult.Failed(DnsFailure.Unreachable)
            sent += n
        }
        var received = ByteArray(0)
        var needed = 2
        val chunk = ByteArray(4096)
        while (received.size < needed) {
            if (expired()) return@memScoped DnsResult.Failed(DnsFailure.Timeout)
            if (broken(input) || input.streamStatus == NSStreamStatusAtEnd) return@memScoped DnsResult.Failed(DnsFailure.Unreachable)
            if (!input.hasBytesAvailable) {
                usleep(5_000u)
                continue
            }
            val n = chunk.usePinned { input.read(it.addressOf(0).reinterpret(), chunk.size.convert()).toInt() }
            if (n < 0) return@memScoped DnsResult.Failed(DnsFailure.Unreachable)
            received += chunk.copyOf(n)
            if (needed == 2 && received.size >= 2) {
                val length = ((received[0].toInt() and 0xff) shl 8) or (received[1].toInt() and 0xff)
                if (length <= 0) return@memScoped DnsResult.Failed(DnsFailure.Malformed)
                needed = 2 + length
            }
        }
        val reply = received.copyOfRange(2, needed)
        DnsWire.parseReply(reply, reply.size, id, started.elapsedNow().inWholeMilliseconds, askedName, askedType)
    } finally {
        input.close()
        output.close()
    }
}

private fun overHttps(url: String, id: Int, query: ByteArray, timeoutMs: Int, askedName: String, askedType: Int): DnsResult {
    val started = TimeSource.Monotonic.markNow()
    return try {
        val request = IosHttp.request(
            "POST",
            url,
            mapOf("Content-Type" to "application/dns-message", "Accept" to "application/dns-message"),
            query,
            timeoutMs,
        )
        val reply = IosHttp.sendBlocking(request)
        if (reply.code !in 200..299) return DnsResult.Failed(DnsFailure.Refused)
        val body = reply.body.let { if (it.size > MAX_DNS_REPLY_BYTES) it.copyOf(MAX_DNS_REPLY_BYTES) else it }
        DnsWire.parseReply(body, body.size, id, started.elapsedNow().inWholeMilliseconds, askedName, askedType)
    } catch (e: IosNetworkException) {
        DnsResult.Failed(if (e.timedOut) DnsFailure.Timeout else DnsFailure.Unreachable)
    } catch (e: Exception) {
        DnsResult.Failed(DnsFailure.Unreachable)
    }
}

private const val MAX_DNS_REPLY_BYTES = 64 * 1024
