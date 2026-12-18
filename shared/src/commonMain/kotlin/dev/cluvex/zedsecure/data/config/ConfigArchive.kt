package dev.cluvex.zedsecure.data.config

object ConfigArchive {
    internal const val MAX_ENTRIES = 5_000
    internal const val MAX_ENTRY_BYTES = 1 shl 20
    internal const val MAX_TOTAL_BYTES = 64 shl 20

    internal val SKIPPED = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "pdf", "apk", "exe", "dll", "so", "zip", "rar",
        "7z", "gz", "tgz", "tar", "xz", "mp3", "mp4", "mkv", "doc", "docx", "xls", "xlsx",
    )

    class Entry(val path: String, val text: String) {
        val baseName: String get() = path.substringAfterLast('/').substringBeforeLast('.').trim()
        val isOvpn: Boolean get() = path.endsWith(".ovpn", ignoreCase = true)
    }

    fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()

    fun entries(bytes: ByteArray): List<Entry> = zipEntries(bytes)

    internal fun wanted(path: String): Boolean {
        val name = path.substringAfterLast('/')
        if (name.isEmpty() || name.startsWith(".") || path.startsWith("__MACOSX/")) return false
        return name.substringAfterLast('.', "").lowercase() !in SKIPPED
    }

    internal fun textOf(data: ByteArray): String? {
        val text = data.decodeToString().trimStart('﻿').trim()
        return text.takeIf { it.isNotEmpty() && it.indexOf('\u0000') < 0 }
    }
}

internal expect fun zipEntries(bytes: ByteArray): List<ConfigArchive.Entry>
