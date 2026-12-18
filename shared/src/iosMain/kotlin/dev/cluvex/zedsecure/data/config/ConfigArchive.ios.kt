package dev.cluvex.zedsecure.data.config

import dev.cluvex.zedsecure.platform.zlibInflate

internal actual fun zipEntries(bytes: ByteArray): List<ConfigArchive.Entry> {
    val records = runCatching { centralDirectory(bytes) }.getOrNull() ?: return emptyList()
    val utf8 = records.all { it.utf8Flag || validUtf8(it.rawName) }
    val out = ArrayList<ConfigArchive.Entry>()
    var total = 0L
    for (record in records) {
        if (out.size >= ConfigArchive.MAX_ENTRIES) break
        val name = if (utf8) record.rawName.decodeToString() else latin1(record.rawName)
        if (name.endsWith("/")) continue
        val path = name.replace('\\', '/')
        if (!ConfigArchive.wanted(path)) continue
        if (record.size > ConfigArchive.MAX_ENTRY_BYTES) continue
        val data = runCatching { contentOf(bytes, record) }.getOrNull() ?: continue
        if (data.size > ConfigArchive.MAX_ENTRY_BYTES) continue
        total += data.size
        if (total > ConfigArchive.MAX_TOTAL_BYTES) break
        val text = ConfigArchive.textOf(data) ?: continue
        out += ConfigArchive.Entry(path, text)
    }
    return out
}

private class ZipRecord(
    val rawName: ByteArray,
    val utf8Flag: Boolean,
    val method: Int,
    val compressedSize: Long,
    val size: Long,
    val localOffset: Long,
)

private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)

private fun u32(b: ByteArray, at: Int): Long = (u16(b, at).toLong()) or (u16(b, at + 2).toLong() shl 16)

private fun centralDirectory(bytes: ByteArray): List<ZipRecord> {
    var end = -1
    val lowest = maxOf(0, bytes.size - 22 - 0xFFFF)
    for (i in bytes.size - 22 downTo lowest) {
        if (u32(bytes, i) == 0x06054b50L) {
            end = i
            break
        }
    }
    require(end >= 0) { "no end of central directory" }
    val count = u16(bytes, end + 10)
    var at = u32(bytes, end + 16).toInt()
    val records = ArrayList<ZipRecord>(count)
    repeat(count) {
        require(at + 46 <= bytes.size && u32(bytes, at) == 0x02014b50L) { "broken central directory" }
        val flags = u16(bytes, at + 8)
        val method = u16(bytes, at + 10)
        val compressed = u32(bytes, at + 20)
        val size = u32(bytes, at + 24)
        val nameLength = u16(bytes, at + 28)
        val extraLength = u16(bytes, at + 30)
        val commentLength = u16(bytes, at + 32)
        val local = u32(bytes, at + 42)
        require(at + 46 + nameLength <= bytes.size) { "broken file name" }
        val name = bytes.copyOfRange(at + 46, at + 46 + nameLength)
        records += ZipRecord(name, flags and 0x0800 != 0, method, compressed, size, local)
        at += 46 + nameLength + extraLength + commentLength
    }
    return records
}

private fun contentOf(bytes: ByteArray, record: ZipRecord): ByteArray? {
    val local = record.localOffset.toInt()
    if (local < 0 || local + 30 > bytes.size || u32(bytes, local) != 0x04034b50L) return null
    if (u16(bytes, local + 6) and 0x0001 != 0) return null
    val start = local + 30 + u16(bytes, local + 26) + u16(bytes, local + 28)
    val stop = start + record.compressedSize.toInt()
    if (start < 0 || stop > bytes.size || stop < start) return null
    val raw = bytes.copyOfRange(start, stop)
    return when (record.method) {
        0 -> raw
        8 -> zlibInflate(raw, -15, ConfigArchive.MAX_ENTRY_BYTES) ?: if (record.size == 0L) ByteArray(0) else null
        else -> null
    }
}

private fun validUtf8(raw: ByteArray): Boolean {
    var i = 0
    while (i < raw.size) {
        val b = raw[i].toInt() and 0xff
        val extra = when {
            b < 0x80 -> 0
            b in 0xC2..0xDF -> 1
            b in 0xE0..0xEF -> 2
            b in 0xF0..0xF4 -> 3
            else -> return false
        }
        if (i + extra >= raw.size && extra > 0) return false
        for (k in 1..extra) if ((raw[i + k].toInt() and 0xC0) != 0x80) return false
        i += extra + 1
    }
    return true
}

private fun latin1(raw: ByteArray): String = buildString(raw.size) { raw.forEach { append((it.toInt() and 0xff).toChar()) } }
