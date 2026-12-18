package dev.cluvex.zedsecure.platform

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

internal actual fun String.fmt(vararg args: Any?): String = LatinFormat.format(this, args)

internal actual fun String.fmtLatin(vararg args: Any?): String = LatinFormat.format(this, args)

internal object LatinFormat {
    private val SPEC = Regex("%(\\d+\\$)?([-#+ 0,(]*)?(\\d+)?(\\.\\d+)?([a-zA-Z%])")

    fun format(pattern: String, args: Array<out Any?>): String {
        val out = StringBuilder()
        var next = 0
        var last = 0
        for (match in SPEC.findAll(pattern)) {
            out.append(pattern, last, match.range.first)
            last = match.range.last + 1
            val conversion = match.groupValues[5]
            if (conversion == "%") {
                out.append('%')
                continue
            }
            if (conversion == "n") {
                out.append('\n')
                continue
            }
            val position = match.groupValues[1].takeIf { it.isNotEmpty() }?.dropLast(1)?.toIntOrNull()
            val arg = if (position != null) args.getOrNull(position - 1) else args.getOrNull(next++)
            val flags = match.groupValues[2]
            val width = match.groupValues[3].toIntOrNull() ?: 0
            val precision = match.groupValues[4].takeIf { it.isNotEmpty() }?.drop(1)?.toIntOrNull()
            out.append(pad(convert(conversion[0], arg, flags, precision), width, flags))
        }
        out.append(pattern, last, pattern.length)
        return out.toString()
    }

    private fun convert(conversion: Char, arg: Any?, flags: String, precision: Int?): String = when (conversion) {
        'd' -> signed(integerOf(arg).toString(), flags, grouped = ',' in flags)
        'x' -> hex(arg).lowercase()
        'X' -> hex(arg).uppercase()
        'f' -> signed(fixed(doubleOf(arg), precision ?: 6), flags, grouped = ',' in flags)
        'e', 'E' -> signed(scientific(doubleOf(arg), precision ?: 6), flags, grouped = false)
            .let { if (conversion == 'E') it.uppercase() else it }
        'g', 'G' -> signed(general(doubleOf(arg), precision ?: 6), flags, grouped = false)
            .let { if (conversion == 'G') it.uppercase() else it }
        'c' -> when (arg) {
            is Char -> arg.toString()
            is Number -> arg.toInt().toChar().toString()
            else -> arg.toString()
        }
        's', 'S' -> (arg?.toString() ?: "null").let { text ->
            val cut = if (precision != null && precision < text.length) text.take(precision) else text
            if (conversion == 'S') cut.uppercase() else cut
        }
        'b', 'B' -> (arg != null && arg != false).toString()
        else -> arg.toString()
    }

    private fun pad(text: String, width: Int, flags: String): String {
        if (text.length >= width) return text
        return when {
            '-' in flags -> text.padEnd(width)
            '0' in flags -> {
                val signed = text.startsWith('-') || text.startsWith('+') || text.startsWith(' ')
                if (signed) text[0] + text.substring(1).padStart(width - 1, '0') else text.padStart(width, '0')
            }
            else -> text.padStart(width)
        }
    }

    private fun signed(body: String, flags: String, grouped: Boolean): String {
        val negative = body.startsWith('-')
        var digits = if (negative) body.substring(1) else body
        if (grouped) digits = group(digits)
        return when {
            negative -> "-$digits"
            '+' in flags -> "+$digits"
            ' ' in flags -> " $digits"
            else -> digits
        }
    }

    private fun group(digits: String): String {
        val dot = digits.indexOf('.').let { if (it < 0) digits.length else it }
        val whole = digits.substring(0, dot)
        val rest = digits.substring(dot)
        val sb = StringBuilder()
        for ((i, ch) in whole.withIndex()) {
            if (i > 0 && (whole.length - i) % 3 == 0) sb.append(',')
            sb.append(ch)
        }
        return sb.append(rest).toString()
    }

    private fun integerOf(arg: Any?): Long = when (arg) {
        is Long -> arg
        is Int -> arg.toLong()
        is Short -> arg.toLong()
        is Byte -> arg.toLong()
        is Number -> arg.toLong()
        is Char -> arg.code.toLong()
        else -> 0L
    }

    private fun hex(arg: Any?): String = when (arg) {
        is Byte -> (arg.toInt() and 0xff).toString(16)
        is Short -> (arg.toInt() and 0xffff).toString(16)
        is Int -> arg.toUInt().toString(16)
        is Long -> arg.toULong().toString(16)
        is Char -> arg.code.toString(16)
        is Number -> arg.toLong().toULong().toString(16)
        else -> "0"
    }

    private fun doubleOf(arg: Any?): Double = when (arg) {
        is Double -> arg
        is Float -> arg.toDouble()
        is Number -> arg.toDouble()
        else -> 0.0
    }

    private fun fixed(value: Double, precision: Int): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "Infinity" else "-Infinity"
        val negative = value < 0 || (value == 0.0 && 1.0 / value < 0)
        val scale = 10.0.pow(precision)
        val scaled = floor(abs(value) * scale + 0.5)
        if (scaled >= 9.0e18) {
            val plain = abs(value).toString()
            return (if (negative) "-" else "") + plain
        }
        val units = scaled.toLong()
        val text = if (precision == 0) {
            units.toString()
        } else {
            val raw = units.toString().padStart(precision + 1, '0')
            raw.substring(0, raw.length - precision) + "." + raw.substring(raw.length - precision)
        }
        return if (negative) "-$text" else text
    }

    private fun scientific(value: Double, precision: Int): String {
        if (value == 0.0) return fixed(0.0, precision) + "e+00"
        if (value.isNaN() || value.isInfinite()) return fixed(value, precision)
        var exponent = floor(log10(abs(value))).toInt()
        var mantissa = value / 10.0.pow(exponent)
        var text = fixed(mantissa, precision)
        if (text.trimStart('-').startsWith("10")) {
            exponent += 1
            mantissa = value / 10.0.pow(exponent)
            text = fixed(mantissa, precision)
        }
        val sign = if (exponent < 0) "-" else "+"
        return text + "e" + sign + abs(exponent).toString().padStart(2, '0')
    }

    private fun general(value: Double, precision: Int): String {
        val p = if (precision == 0) 1 else precision
        if (value == 0.0) return fixed(0.0, p - 1)
        val rounded = scientific(value, p - 1)
        val exponent = rounded.substringAfter('e').toInt()
        return if (exponent >= -4 && exponent < p) fixed(value, p - 1 - exponent) else rounded
    }
}
