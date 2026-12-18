package dev.cluvex.zedsecure.platform

import java.util.Locale

internal actual fun String.fmt(vararg args: Any?): String = java.lang.String.format(this, *args)

internal actual fun String.fmtLatin(vararg args: Any?): String = java.lang.String.format(Locale.ROOT, this, *args)
