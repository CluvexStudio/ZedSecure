package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.domain.model.AppDesign
import dev.cluvex.zedsecure.domain.model.NoirAccent
import dev.cluvex.zedsecure.domain.model.NoirFont
import dev.cluvex.zedsecure.domain.model.NoirGround
import dev.cluvex.zedsecure.domain.model.NoirNumbers
import dev.cluvex.zedsecure.domain.model.NoirPrefs
import dev.cluvex.zedsecure.ui.theme.LocalAppDesign
import dev.cluvex.zedsecure.ui.theme.archivoExpandedFamily
import dev.cluvex.zedsecure.ui.theme.archivoFamily
import dev.cluvex.zedsecure.ui.theme.geistMonoFamily
import dev.cluvex.zedsecure.ui.theme.interDisplayFamily
import dev.cluvex.zedsecure.ui.theme.interFamily
import dev.cluvex.zedsecure.ui.theme.vazirmatnFamily
import kotlin.math.max
import kotlin.math.roundToInt

@Immutable
data class NoirColors(
    val ground: Color,
    val raised: Color,
    val raised2: Color,
    val raised3: Color,
    val line: Color,
    val line2: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val onAccent: Color,
    val chalk: Color,
    val onChalk: Color,
    val amber: Color,
    val idle: Color,
    val good: Color,
    val warn: Color,
    val bad: Color,
    val sheet: Color,
    val menu: Color,
    val scrim: Color,
)

object NoirPalette {
    val accents: Map<NoirAccent, Color> = linkedMapOf(
        NoirAccent.Lime to Color(0xFFC7F24E),
        NoirAccent.Chalk to Color(0xFFF2F2EF),
        NoirAccent.Ice to Color(0xFF8FD3FF),
        NoirAccent.Ember to Color(0xFFFF9A62),
        NoirAccent.Rose to Color(0xFFFF8FB4),
        NoirAccent.Violet to Color(0xFFB9A6FF),
        NoirAccent.Mint to Color(0xFF7EF0C6),
        NoirAccent.Gold to Color(0xFFF5D25C),
    )

    fun accentOf(p: NoirPrefs): Color =
        if (p.accent == NoirAccent.Custom) Color(p.customAccent).copy(alpha = 1f) else accents[p.accent] ?: Color(0xFFC7F24E)

    fun onColor(c: Color): Color = if (c.luminance() > 0.36f) Color(0xFF0A0A0A) else Color(0xFFF7F7F4)

    fun of(p: NoirPrefs): NoirColors {
        val accent = accentOf(p)
        val g = when (p.ground) {
            NoirGround.Carbon -> Ground(0xFF0A0A0A, 0xFF111111, 0xFF1A1A1A, 0xFF242424, 0xFF1F1F1F, 0xFF2E2E2C, 0xFFF2F2EF, 0xFF9A9A96, 0xFF5E5E5A)
            NoirGround.Black -> Ground(0xFF000000, 0xFF0C0C0C, 0xFF151515, 0xFF1F1F1F, 0xFF1A1A1A, 0xFF2A2A2A, 0xFFF2F2EF, 0xFF9A9A96, 0xFF5C5C58)
            NoirGround.Ink -> Ground(0xFF06080D, 0xFF0D1118, 0xFF141A23, 0xFF1C2330, 0xFF1A202B, 0xFF283040, 0xFFEEF1F6, 0xFF94A0B4, 0xFF566076)
        }
        val raised = Color(g.raised)
        val text = Color(g.text)
        return NoirColors(
            ground = Color(g.ground),
            raised = raised,
            raised2 = Color(g.raised2),
            raised3 = Color(g.raised3),
            line = Color(g.line),
            line2 = Color(g.line2),
            text = text,
            text2 = Color(g.text2),
            text3 = Color(g.text3),
            accent = accent,
            onAccent = onColor(accent),
            chalk = text,
            onChalk = Color(g.ground).let { if (it.luminance() < 0.02f) Color(0xFF0A0A0A) else it },
            amber = Color(0xFFF2B84B),
            idle = Color(0xFF77776F),
            good = Color(0xFF8BDB7F),
            warn = Color(0xFFF2B84B),
            bad = Color(0xFFFF6B5E),
            sheet = lerp(Color(g.ground), raised, 0.7f),
            menu = Color(g.raised2),
            scrim = Color.Black.copy(alpha = 0.62f),
        )
    }

    private class Ground(
        val ground: Long,
        val raised: Long,
        val raised2: Long,
        val raised3: Long,
        val line: Long,
        val line2: Long,
        val text: Long,
        val text2: Long,
        val text3: Long,
    )
}

fun noirColorScheme(c: NoirColors): ColorScheme = darkColorScheme(
    primary = c.accent,
    onPrimary = c.onAccent,
    primaryContainer = lerp(c.raised2, c.accent, 0.24f),
    onPrimaryContainer = lerp(c.accent, Color.White, 0.5f),
    inversePrimary = lerp(c.accent, Color.Black, 0.3f),
    secondary = c.chalk,
    onSecondary = c.onChalk,
    secondaryContainer = c.raised3,
    onSecondaryContainer = c.text,
    tertiary = c.good,
    onTertiary = Color.Black,
    tertiaryContainer = lerp(c.raised2, c.good, 0.24f),
    onTertiaryContainer = lerp(c.good, Color.White, 0.5f),
    background = c.ground,
    onBackground = c.text,
    surface = c.ground,
    onSurface = c.text,
    surfaceVariant = c.raised2,
    onSurfaceVariant = c.text2,
    surfaceTint = c.raised,
    inverseSurface = c.chalk,
    inverseOnSurface = c.onChalk,
    error = c.bad,
    onError = Color.Black,
    errorContainer = lerp(c.raised2, c.bad, 0.26f),
    onErrorContainer = lerp(c.bad, Color.White, 0.5f),
    outline = c.line2,
    outlineVariant = c.line,
    scrim = Color.Black,
    surfaceBright = c.raised3,
    surfaceDim = c.ground,
    surfaceContainerLowest = c.ground,
    surfaceContainerLow = c.raised,
    surfaceContainer = c.raised,
    surfaceContainerHigh = c.raised2,
    surfaceContainerHighest = c.raised3,
)

@Immutable
class NoirFonts(
    val display: FontFamily,
    val wide: FontFamily,
    val body: FontFamily,
    val mono: FontFamily,
    val trueMono: Boolean,
) {
    companion object {
        val Fallback = NoirFonts(FontFamily.Default, FontFamily.Default, FontFamily.Default, FontFamily.Monospace, true)
    }
}

@Composable
fun rememberNoirFonts(font: NoirFont, numbers: NoirNumbers, language: String): NoirFonts {
    if (font == NoirFont.System) {
        return remember(numbers) {
            NoirFonts(
                display = FontFamily.Default,
                wide = FontFamily.Default,
                body = FontFamily.Default,
                mono = if (numbers == NoirNumbers.Mono) FontFamily.Monospace else FontFamily.Default,
                trueMono = numbers == NoirNumbers.Mono,
            )
        }
    }
    val wide = archivoExpandedFamily()
    val mono = geistMonoFamily()
    val body: FontFamily
    val display: FontFamily
    when (language) {
        "fa" -> {
            body = vazirmatnFamily()
            display = body
        }
        "ru" -> {
            body = interFamily()
            display = interDisplayFamily()
        }
        else -> {
            body = archivoFamily()
            display = if (font == NoirFont.Expanded) wide else body
        }
    }
    return remember(display, wide, body, mono, numbers) {
        NoirFonts(
            display = display,
            wide = wide,
            body = body,
            mono = if (numbers == NoirNumbers.Mono) mono else body,
            trueMono = numbers == NoirNumbers.Mono,
        )
    }
}

@Immutable
class NoirMotion(val speed: Float, val reduced: Boolean) {
    val animate: Boolean get() = !reduced

    fun ms(base: Int): Int = if (reduced) 0 else max(1, (base / speed).roundToInt())

    fun <T> tween(base: Int, easing: Easing = FastOutSlowInEasing, delay: Int = 0): FiniteAnimationSpec<T> =
        if (reduced) snap() else androidx.compose.animation.core.tween(ms(base), if (delay == 0) 0 else ms(delay), easing)

    fun <T> spring(damping: Float = 0.78f, stiffness: Float = 420f, visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        if (reduced) snap() else androidx.compose.animation.core.spring(damping, stiffness * speed * speed, visibilityThreshold)

    fun <T> bouncy(visibilityThreshold: T? = null): FiniteAnimationSpec<T> = spring(0.52f, 380f, visibilityThreshold)

    fun <T> settle(visibilityThreshold: T? = null): FiniteAnimationSpec<T> = spring(0.9f, 300f, visibilityThreshold)

    fun <T> snappy(visibilityThreshold: T? = null): FiniteAnimationSpec<T> = spring(0.86f, 900f, visibilityThreshold)
}

@Immutable
class NoirLook(
    val colors: NoirColors,
    val prefs: NoirPrefs,
    val latin: Boolean,
    val fonts: NoirFonts,
    val motion: NoirMotion,
)

val LocalNoirLook = staticCompositionLocalOf {
    NoirLook(NoirPalette.of(NoirPrefs()), NoirPrefs(), latin = true, fonts = NoirFonts.Fallback, motion = NoirMotion(1f, false))
}

object Noir {
    val colors: NoirColors
        @Composable @ReadOnlyComposable get() = LocalNoirLook.current.colors

    val prefs: NoirPrefs
        @Composable @ReadOnlyComposable get() = LocalNoirLook.current.prefs

    val latin: Boolean
        @Composable @ReadOnlyComposable get() = LocalNoirLook.current.latin

    val fonts: NoirFonts
        @Composable @ReadOnlyComposable get() = LocalNoirLook.current.fonts

    val motion: NoirMotion
        @Composable @ReadOnlyComposable get() = LocalNoirLook.current.motion

    val corner: Dp
        @Composable @ReadOnlyComposable get() = LocalNoirLook.current.prefs.cornerDp.dp

    val active: Boolean
        @Composable @ReadOnlyComposable get() = LocalAppDesign.current == AppDesign.Noir
}

object NoirType {
    private val centered = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

    @Composable
    @ReadOnlyComposable
    private fun track(latinValue: TextUnit): TextUnit = if (Noir.latin) latinValue else 0.sp

    @Composable
    @ReadOnlyComposable
    private fun lines(latin: Double, persian: Double): TextUnit = if (Noir.latin) latin.em else persian.em

    @Composable
    @ReadOnlyComposable
    fun hero(size: TextUnit = 44.sp): TextStyle = TextStyle(
        fontFamily = Noir.fonts.display,
        fontWeight = FontWeight.ExtraBold,
        fontSize = size,
        lineHeight = lines(1.04, 1.45),
        letterSpacing = track((-0.045).em),
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun title(size: TextUnit = 22.sp): TextStyle = TextStyle(
        fontFamily = Noir.fonts.display,
        fontWeight = FontWeight.Bold,
        fontSize = size,
        lineHeight = lines(1.15, 1.5),
        letterSpacing = track((-0.025).em),
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun headline(size: TextUnit = 17.sp): TextStyle = TextStyle(
        fontFamily = Noir.fonts.body,
        fontWeight = FontWeight.Bold,
        fontSize = size,
        lineHeight = lines(1.25, 1.55),
        letterSpacing = track((-0.01).em),
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun body(size: TextUnit = 15.sp, weight: FontWeight = FontWeight.Normal): TextStyle = TextStyle(
        fontFamily = Noir.fonts.body,
        fontWeight = weight,
        fontSize = size,
        lineHeight = lines(1.4, 1.7),
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun label(size: TextUnit = 14.sp, weight: FontWeight = FontWeight.SemiBold): TextStyle = TextStyle(
        fontFamily = Noir.fonts.body,
        fontWeight = weight,
        fontSize = size,
        lineHeight = lines(1.25, 1.55),
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun caption(size: TextUnit = 12.sp, weight: FontWeight = FontWeight.Medium): TextStyle = TextStyle(
        fontFamily = Noir.fonts.body,
        fontWeight = weight,
        fontSize = size,
        lineHeight = lines(1.3, 1.6),
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun eyebrow(size: TextUnit = 11.sp): TextStyle = TextStyle(
        fontFamily = Noir.fonts.body,
        fontWeight = FontWeight.SemiBold,
        fontSize = size,
        lineHeight = lines(1.3, 1.6),
        letterSpacing = track(0.12.em),
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun mono(size: TextUnit = 14.sp, weight: FontWeight = FontWeight.Medium): TextStyle = TextStyle(
        fontFamily = Noir.fonts.mono,
        fontWeight = weight,
        fontSize = size,
        lineHeight = 1.2.em,
        fontFeatureSettings = "tnum",
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun wide(size: TextUnit = 26.sp, weight: FontWeight = FontWeight.ExtraBold): TextStyle = TextStyle(
        fontFamily = Noir.fonts.wide,
        fontWeight = weight,
        fontSize = size,
        lineHeight = 1.05.em,
        letterSpacing = 0.02.em,
        lineHeightStyle = centered,
    )

    @Composable
    @ReadOnlyComposable
    fun caps(text: String): String = if (Noir.latin) text.uppercase() else text
}
