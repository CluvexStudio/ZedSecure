package dev.cluvex.zedsecure.platform

internal expect fun localOffsetMillis(epochMillis: Long): Int

internal expect fun deviceZoneId(): String

internal expect fun zoneOffsetMillis(zoneId: String, epochMillis: Long): Int?

internal class WallTime(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
    val second: Int,
    val millis: Int,
)

internal fun wallTime(epochMillis: Long, offsetMillis: Int): WallTime {
    val local = epochMillis + offsetMillis
    val days = local.floorDiv(DAY_MS)
    val inDay = local - days * DAY_MS
    val z = days + 719_468L
    val era = (if (z >= 0) z else z - 146_096L) / 146_097L
    val doe = z - era * 146_097L
    val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val d = doy - (153L * mp + 2L) / 5L + 1L
    val m = if (mp < 10L) mp + 3L else mp - 9L
    val y = yoe + era * 400L + if (m <= 2L) 1L else 0L
    return WallTime(
        year = y.toInt(),
        month = m.toInt(),
        day = d.toInt(),
        hour = (inDay / 3_600_000L).toInt(),
        minute = (inDay / 60_000L % 60L).toInt(),
        second = (inDay / 1_000L % 60L).toInt(),
        millis = (inDay % 1_000L).toInt(),
    )
}

internal fun localWallTime(epochMillis: Long): WallTime = wallTime(epochMillis, localOffsetMillis(epochMillis))

private const val DAY_MS = 86_400_000L
