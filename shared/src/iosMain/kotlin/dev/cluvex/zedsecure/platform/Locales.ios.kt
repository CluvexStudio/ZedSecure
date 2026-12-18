package dev.cluvex.zedsecure.platform

import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCountryCode
import platform.Foundation.NSString
import platform.Foundation.ISOCountryCodes
import platform.Foundation.currentLocale
import platform.Foundation.decomposedStringWithCanonicalMapping
import kotlin.concurrent.Volatile

object IosLocale {
    @Volatile
    var languageTag: String? = null

    internal fun current(): NSLocale = languageTag?.let { NSLocale(localeIdentifier = it) } ?: NSLocale.currentLocale
}

internal actual fun systemRegion(): String =
    (NSLocale.currentLocale.objectForKey(NSLocaleCountryCode) as? String).orEmpty()

internal actual fun isoCountries(): List<String> = NSLocale.ISOCountryCodes.mapNotNull { it as? String }

internal actual fun countryDisplayName(code: String, english: Boolean): String? {
    val clean = code.trim().uppercase()
    if (clean.isEmpty()) return null
    val locale = if (english) NSLocale(localeIdentifier = "en") else IosLocale.current()
    return locale.displayNameForKey(NSLocaleCountryCode, clean)
}

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual fun decomposeNfd(text: String): String = (text as NSString).decomposedStringWithCanonicalMapping
