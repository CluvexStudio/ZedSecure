@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_UNSPEC
import platform.posix.EINPROGRESS
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.NI_MAXHOST
import platform.posix.NI_NUMERICHOST
import platform.posix.O_NONBLOCK
import platform.posix.POLLERR
import platform.posix.POLLHUP
import platform.posix.POLLIN
import platform.posix.POLLOUT
import platform.posix.SOCK_DGRAM
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.SO_NOSIGPIPE
import platform.posix.addrinfo
import platform.posix.connect
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.freeaddrinfo
import platform.posix.getaddrinfo
import platform.posix.getnameinfo
import platform.posix.getsockopt
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recv
import platform.posix.send
import platform.posix.sendto
import platform.posix.setsockopt
import platform.posix.sockaddr
import platform.posix.socket
import platform.posix.socklen_tVar
import kotlin.time.TimeSource

internal object PosixNet {
    class Endpoint(val family: Int, val address: ByteArray)

    fun resolve(host: String, port: Int, datagram: Boolean): List<Endpoint> = memScoped {
        val hints = alloc<addrinfo>()
        hints.ai_flags = 0
        hints.ai_family = AF_UNSPEC
        hints.ai_socktype = if (datagram) SOCK_DGRAM else SOCK_STREAM
        hints.ai_protocol = 0
        hints.ai_addrlen = 0u
        hints.ai_addr = null
        hints.ai_canonname = null
        hints.ai_next = null
        val result = alloc<CPointerVar<addrinfo>>()
        if (getaddrinfo(host, port.toString(), hints.ptr, result.ptr) != 0) return@memScoped emptyList()
        val found = ArrayList<Endpoint>()
        var cursor = result.value
        while (cursor != null) {
            val info = cursor.pointed
            val address = info.ai_addr
            if (address != null && info.ai_addrlen > 0u) {
                found += Endpoint(info.ai_family, address.readBytes(info.ai_addrlen.toInt()))
            }
            cursor = info.ai_next
        }
        freeaddrinfo(result.value)
        found
    }

    fun numericHost(endpoint: Endpoint): String? = memScoped {
        val buffer = allocArray<ByteVar>(NI_MAXHOST)
        val rc = endpoint.address.usePinned {
            getnameinfo(
                it.addressOf(0).reinterpret<sockaddr>(),
                endpoint.address.size.convert(),
                buffer,
                NI_MAXHOST.convert(),
                null,
                0u,
                NI_NUMERICHOST,
            )
        }
        if (rc == 0) buffer.toKString().substringBefore('%') else null
    }

    fun connectTcp(host: String, port: Int, timeoutMs: Int): Int {
        for (endpoint in resolve(host, port, datagram = false)) {
            val fd = socket(endpoint.family, SOCK_STREAM, 0)
            if (fd < 0) continue
            quiet(fd)
            val flags = fcntl(fd, F_GETFL, 0)
            fcntl(fd, F_SETFL, flags or O_NONBLOCK)
            val rc = endpoint.address.usePinned {
                connect(fd, it.addressOf(0).reinterpret<sockaddr>(), endpoint.address.size.convert())
            }
            val connected = rc == 0 || (errno == EINPROGRESS && waitFor(fd, POLLOUT, timeoutMs) && pendingError(fd) == 0)
            if (connected) {
                fcntl(fd, F_SETFL, flags)
                return fd
            }
            platform.posix.close(fd)
        }
        return -1
    }

    fun openUdp(endpoint: Endpoint): Int {
        val fd = socket(endpoint.family, SOCK_DGRAM, 0)
        if (fd >= 0) quiet(fd)
        return fd
    }

    fun sendTo(fd: Int, endpoint: Endpoint, data: ByteArray): Boolean = data.usePinned { bytes ->
        endpoint.address.usePinned { address ->
            sendto(
                fd,
                bytes.addressOf(0),
                data.size.convert(),
                0,
                address.addressOf(0).reinterpret<sockaddr>(),
                endpoint.address.size.convert(),
            ).toLong() == data.size.toLong()
        }
    }

    fun receive(fd: Int, buffer: ByteArray, timeoutMs: Int): Int {
        if (!waitFor(fd, POLLIN, timeoutMs)) return -1
        return buffer.usePinned { recv(fd, it.addressOf(0), buffer.size.convert(), 0).toInt() }
    }

    fun writeAll(fd: Int, data: ByteArray, timeoutMs: Int): Boolean {
        val started = TimeSource.Monotonic.markNow()
        var offset = 0
        while (offset < data.size) {
            val left = (timeoutMs - started.elapsedNow().inWholeMilliseconds).toInt()
            if (left <= 0 || !waitFor(fd, POLLOUT, left)) return false
            val n = data.usePinned { send(fd, it.addressOf(offset), (data.size - offset).convert(), 0).toInt() }
            if (n <= 0) return false
            offset += n
        }
        return true
    }

    fun readExactly(fd: Int, count: Int, timeoutMs: Int): ByteArray? {
        val out = ByteArray(count)
        if (count == 0) return out
        val started = TimeSource.Monotonic.markNow()
        var offset = 0
        while (offset < count) {
            val left = (timeoutMs - started.elapsedNow().inWholeMilliseconds).toInt()
            if (left <= 0 || !waitFor(fd, POLLIN, left)) return null
            val n = out.usePinned { recv(fd, it.addressOf(offset), (count - offset).convert(), 0).toInt() }
            if (n <= 0) return null
            offset += n
        }
        return out
    }

    fun shut(fd: Int) {
        if (fd >= 0) platform.posix.close(fd)
    }

    private fun quiet(fd: Int) = memScoped {
        val one = alloc<IntVar>().apply { value = 1 }
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, one.ptr, sizeOf<IntVar>().convert())
    }

    private fun waitFor(fd: Int, events: Int, timeoutMs: Int): Boolean = memScoped {
        val entry = alloc<pollfd>()
        entry.fd = fd
        entry.events = events.toShort()
        entry.revents = 0
        val rc = poll(entry.ptr, 1u, timeoutMs.coerceAtLeast(0))
        rc > 0 && (entry.revents.toInt() and (events or POLLERR or POLLHUP)) != 0
    }

    private fun pendingError(fd: Int): Int = memScoped {
        val value = alloc<IntVar>().apply { this.value = 0 }
        val length = alloc<socklen_tVar>().apply { this.value = sizeOf<IntVar>().convert() }
        if (getsockopt(fd, SOL_SOCKET, SO_ERROR, value.ptr, length.ptr) != 0) -1 else value.value
    }
}
