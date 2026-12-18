@file:OptIn(ExperimentalForeignApi::class, ExperimentalUnsignedTypes::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.ZLIB_VERSION
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream

internal fun zlibInflate(data: ByteArray, windowBits: Int, cap: Int): ByteArray? {
    if (data.isEmpty()) return null
    val out = ArrayList<ByteArray>()
    var total = 0
    val chunk = ByteArray(64 * 1024)
    var stalls = 0
    memScoped {
        val stream = alloc<z_stream>()
        stream.zalloc = null
        stream.zfree = null
        stream.opaque = null
        stream.avail_in = 0u
        stream.next_in = null
        if (inflateInit2_(stream.ptr, windowBits, ZLIB_VERSION, sizeOf<z_stream>().toInt()) != Z_OK) return null
        try {
            data.usePinned { input ->
                stream.next_in = input.addressOf(0).reinterpret()
                stream.avail_in = data.size.toUInt()
                while (true) {
                    val produced = chunk.usePinned { buffer ->
                        stream.next_out = buffer.addressOf(0).reinterpret()
                        stream.avail_out = chunk.size.toUInt()
                        val status = inflate(stream.ptr, Z_NO_FLUSH)
                        if (status != Z_OK && status != Z_STREAM_END && status != Z_BUF_ERROR) return null
                        val n = chunk.size - stream.avail_out.toInt()
                        if (status == Z_STREAM_END) -(n + 1) else n
                    }
                    val ended = produced < 0
                    val n = if (ended) -produced - 1 else produced
                    if (n > 0) {
                        total += n
                        if (total > cap) return null
                        out += chunk.copyOf(n)
                    }
                    if (ended) break
                    if (n == 0) {
                        stalls++
                        if (stalls > 2 || stream.avail_in == 0u) return null
                    } else {
                        stalls = 0
                    }
                }
            }
        } finally {
            inflateEnd(stream.ptr)
        }
    }
    val result = ByteArray(total)
    var at = 0
    for (part in out) {
        part.copyInto(result, at)
        at += part.size
    }
    return result
}

internal actual fun inflateZlib(data: ByteArray): ByteArray? =
    runCatching { zlibInflate(data, 15, 256 * 1024 * 1024) }.getOrNull()?.takeIf { it.isNotEmpty() }
