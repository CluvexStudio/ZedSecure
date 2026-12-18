package dev.cluvex.zedsecure.platform

import java.text.Normalizer
import java.util.Locale

internal actual fun systemRegion(): String = Locale.getDefault().country

internal actual fun isoCountries(): List<String> = Locale.getISOCountries().toList()

internal actual fun countryDisplayName(code: String, english: Boolean): String? =
    runCatching { Locale.Builder().setRegion(code).build() }.getOrNull()
        ?.getDisplayCountry(if (english) Locale.ENGLISH else Locale.getDefault())

internal actual fun decomposeNfd(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
