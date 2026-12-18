package dev.cluvex.zedsecure.platform

import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeZoneWithName

private fun dateOf(epochMillis: Long): NSDate = NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0)

internal actual fun localOffsetMillis(epochMillis: Long): Int =
    (NSTimeZone.localTimeZone.secondsFromGMTForDate(dateOf(epochMillis)) * 1000L).toInt()

internal actual fun deviceZoneId(): String = NSTimeZone.localTimeZone.name

internal actual fun zoneOffsetMillis(zoneId: String, epochMillis: Long): Int? {
    val zone = NSTimeZone.timeZoneWithName(zoneId) ?: return null
    if (zone.name != zoneId) return null
    return (zone.secondsFromGMTForDate(dateOf(epochMillis)) * 1000L).toInt()
}
