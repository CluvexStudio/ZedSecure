@file:OptIn(ExperimentalForeignApi::class, ExperimentalUnsignedTypes::class)

package dev.cluvex.zedsecure.platform

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.core.LogEntry
import dev.cluvex.zedsecure.core.LogSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault

internal actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

internal actual fun secureRandomBytes(size: Int): ByteArray {
    val out = ByteArray(size)
    if (size == 0) return out
    val status = out.usePinned { SecRandomCopyBytes(kSecRandomDefault, size.toULong(), it.addressOf(0)) }
    check(status == 0) { "the system random source failed ($status)" }
    return out
}

internal actual fun secureRandomToken(length: Int): String {
    val alphabet = TOKEN_ALPHABET
    val limit = 256 - 256 % alphabet.length
    val out = StringBuilder(length)
    while (out.length < length) {
        for (b in secureRandomBytes(length * 2)) {
            val v = b.toInt() and 0xff
            if (v < limit && out.length < length) out.append(alphabet[v % alphabet.length])
        }
    }
    return out.toString()
}

internal actual fun sha256(data: ByteArray): ByteArray {
    val out = UByteArray(CC_SHA256_DIGEST_LENGTH)
    out.usePinned { digest ->
        if (data.isEmpty()) {
            CC_SHA256(null, 0u, digest.addressOf(0))
        } else {
            data.usePinned { input -> CC_SHA256(input.addressOf(0), data.size.toUInt(), digest.addressOf(0)) }
        }
    }
    return out.toByteArray()
}

internal actual fun hasAesGcmHardware(): Boolean = true

internal actual fun installLocalProxyAuthenticator() = Unit

actual fun platformLog(tag: String, message: String) {
    println("I/$tag: $message")
    LogBus.noteOwnTag(tag)
    val source = LogBus.sourceOfTag(tag)
    val now = currentTimeMillis()
    val prefix = if (source == LogSource.App) "$tag: " else ""
    LogBus.add(message.lines().filter { it.isNotBlank() }.map { LogEntry(now, source, 'I', LogBus.clean(prefix + it)) })
}
