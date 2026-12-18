package dev.cluvex.zedsecure.platform

import java.util.TimeZone

internal actual fun localOffsetMillis(epochMillis: Long): Int = TimeZone.getDefault().getOffset(epochMillis)

internal actual fun deviceZoneId(): String = TimeZone.getDefault().id

internal actual fun zoneOffsetMillis(zoneId: String, epochMillis: Long): Int? =
    TimeZone.getTimeZone(zoneId).takeIf { it.id == zoneId }?.getOffset(epochMillis)
