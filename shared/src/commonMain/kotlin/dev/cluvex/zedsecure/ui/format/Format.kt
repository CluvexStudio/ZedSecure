package dev.cluvex.zedsecure.ui.format

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.cluvex.zedsecure.platform.fmt

fun formatRate(bytesPerSecond: Long): Pair<String, String> = when {
    bytesPerSecond <= 0 -> "%d".fmt(0) to "B/s"
    bytesPerSecond < 1_024 -> "%d".fmt(bytesPerSecond) to "B/s"
    bytesPerSecond < 1_048_576 -> {
        val kb = bytesPerSecond / 1024.0
        (if (kb < 10) "%.1f".fmt(kb) else "%d".fmt(kb.toInt())) to "KB/s"
    }
    bytesPerSecond < 1_073_741_824 -> "%.1f".fmt(bytesPerSecond / 1_048_576.0) to "MB/s"
    else -> "%.2f".fmt(bytesPerSecond / 1_073_741_824.0) to "GB/s"
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "%d B".fmt(0)
    bytes < 1_024 -> "%d B".fmt(bytes)
    bytes < 1_048_576 -> "%.1f KB".fmt(bytes / 1024.0)
    bytes < 1_073_741_824 -> "%.1f MB".fmt(bytes / 1_048_576.0)
    else -> "%.2f GB".fmt(bytes / 1_073_741_824.0)
}

fun formatElapsed(totalSeconds: Int): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".fmt(h, m, s) else "%02d:%02d".fmt(m, s)
}

private const val LRI = '⁦'
private const val PDI = '⁩'

private var rightToLeft by mutableStateOf(false)

fun isolateForRightToLeft(rtl: Boolean) {
    rightToLeft = rtl
}

fun ltrIsolate(text: String): String = if (text.isEmpty() || !rightToLeft) text else "$LRI$text$PDI"
