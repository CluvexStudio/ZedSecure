package dev.cluvex.zedsecure.platform

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

internal const val MAX_TEXT_BODY = 32 * 1024 * 1024
internal const val MAX_DNS_REPLY = 64 * 1024

internal class CappedBody(private val limit: Int = MAX_TEXT_BODY) {
    private val bytes = ByteArrayOutputStream()

    fun add(buffer: ByteArray, count: Int) {
        if (count > limit - bytes.size()) throw IOException("the answer is larger than ${limit / 1024} KB")
        bytes.write(buffer, 0, count)
    }

    fun toByteArray(): ByteArray = bytes.toByteArray()
}

internal fun InputStream.readCappedText(limit: Int = MAX_TEXT_BODY): String = readCappedBytes(limit).decodeToString()

internal fun InputStream.readCappedBytes(limit: Int): ByteArray = use { input ->
    val body = CappedBody(limit)
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        body.add(buffer, count)
    }
    body.toByteArray()
}
