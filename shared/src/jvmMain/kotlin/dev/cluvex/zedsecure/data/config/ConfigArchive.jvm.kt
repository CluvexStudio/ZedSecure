package dev.cluvex.zedsecure.data.config

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

internal actual fun zipEntries(bytes: ByteArray): List<ConfigArchive.Entry> {
    val utf8 = runCatching { read(bytes, Charsets.UTF_8) }.getOrNull()
    if (utf8 != null) return utf8
    return runCatching { read(bytes, Charsets.ISO_8859_1) }.getOrDefault(emptyList())
}

private fun read(bytes: ByteArray, names: Charset): List<ConfigArchive.Entry> {
    val out = ArrayList<ConfigArchive.Entry>()
    var total = 0L
    ZipInputStream(bytes.inputStream(), names).use { zip ->
        while (out.size < ConfigArchive.MAX_ENTRIES) {
            val entry = try {
                zip.nextEntry ?: break
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (_: Exception) {
                break
            }
            if (entry.isDirectory) continue
            val path = entry.name.replace('\\', '/')
            if (!ConfigArchive.wanted(path)) continue
            val data = runCatching { readCapped(zip, ConfigArchive.MAX_ENTRY_BYTES) }.getOrNull() ?: continue
            total += data.size
            if (total > ConfigArchive.MAX_TOTAL_BYTES) break
            val text = ConfigArchive.textOf(data) ?: continue
            out += ConfigArchive.Entry(path, text)
        }
    }
    return out
}

private fun readCapped(input: InputStream, cap: Int): ByteArray? {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val n = input.read(chunk)
        if (n < 0) break
        if (buffer.size() + n > cap) return null
        buffer.write(chunk, 0, n)
    }
    return buffer.toByteArray()
}
