package dev.cluvex.zedsecure.platform

internal expect fun systemRegion(): String

internal expect fun isoCountries(): List<String>

internal expect fun countryDisplayName(code: String, english: Boolean = false): String?

internal expect fun decomposeNfd(text: String): String
