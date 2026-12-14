package dev.cluvex.zedsecure.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.ktx.animateColorScheme
import dev.cluvex.zedsecure.domain.model.AppDesign
import dev.cluvex.zedsecure.domain.model.BentoPrefs
import dev.cluvex.zedsecure.domain.model.GlassPrefs
import dev.cluvex.zedsecure.ui.glass.GlassLook
import dev.cluvex.zedsecure.ui.glass.GlassPalette
import dev.cluvex.zedsecure.ui.glass.LocalGlassLook
import dev.cluvex.zedsecure.ui.glass.glassColorScheme
import dev.cluvex.zedsecure.ui.bento.BentoPalettes
import dev.cluvex.zedsecure.ui.bento.BentoStyle
import dev.cluvex.zedsecure.ui.bento.LocalBentoStyle
import dev.cluvex.zedsecure.ui.bento.bentoColorScheme
import dev.cluvex.zedsecure.domain.model.ColorContrast
import dev.cluvex.zedsecure.domain.model.ColorStyle

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ZedSecureTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,

    accentColor: Int = 0,
    amoledBlack: Boolean = false,

    colorStyle: ColorStyle = ColorStyle.ZedSecure,
    colorContrast: ColorContrast = ColorContrast.Standard,
    animateColors: Boolean = true,

    design: AppDesign = AppDesign.Bento,

    bento: BentoPrefs = BentoPrefs(),

    glass: GlassPrefs = GlassPrefs(),

    noir: dev.cluvex.zedsecure.domain.model.NoirPrefs = dev.cluvex.zedsecure.domain.model.NoirPrefs(),

    reduceMotion: Boolean = false,

    languageTag: String = "en",

    fontScale: Float = 1f,

    font: dev.cluvex.zedsecure.domain.model.UiFont = dev.cluvex.zedsecure.domain.model.UiFont.Auto,

    uiScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    dev.cluvex.zedsecure.ui.format.isolateForRightToLeft(languageTag == "fa")
    val system = if (dynamicColor) dynamicColorSchemeOrNull(darkTheme) else null
    val bentoSeed = system?.primary ?: accentSeed(accentColor)
    val bentoColors = remember(bento.palette, darkTheme, bentoSeed, amoledBlack) {
        BentoPalettes.of(bento.palette, darkTheme, bentoSeed, amoledBlack)
    }
    val glassColors = remember(glass, darkTheme) { GlassPalette.of(darkTheme, glass) }
    val noirColors = remember(noir) { dev.cluvex.zedsecure.ui.noir.NoirPalette.of(noir) }
    val scheme = when (design) {
        AppDesign.Bento -> remember(bentoColors) { bentoColorScheme(bentoColors) }
        AppDesign.Glass -> remember(glassColors) { glassColorScheme(glassColors) }
        AppDesign.Noir -> remember(noirColors) { dev.cluvex.zedsecure.ui.noir.noirColorScheme(noirColors) }
        else -> (system ?: rememberZedColorScheme(darkTheme, accentColor, colorStyle, colorContrast))
            .let { if (amoledBlack) it.amoled(darkTheme) else it }
    }
    val bentoStyle = remember(bentoColors, bento, languageTag) { BentoStyle(bentoColors, bento, latin = languageTag != "fa") }
    val glassLook = remember(glassColors, glass, languageTag) { GlassLook(glassColors, glass, latin = languageTag != "fa") }
    val noirFonts = if (design == AppDesign.Noir) {
        dev.cluvex.zedsecure.ui.noir.rememberNoirFonts(noir.font, noir.numbers, languageTag)
    } else {
        dev.cluvex.zedsecure.ui.noir.NoirFonts.Fallback
    }
    val noirLook = remember(noirColors, noir, languageTag, noirFonts, reduceMotion) {
        dev.cluvex.zedsecure.ui.noir.NoirLook(
            colors = noirColors,
            prefs = noir,
            latin = languageTag != "fa",
            fonts = noirFonts,
            motion = dev.cluvex.zedsecure.ui.noir.NoirMotion(noir.speed, reduceMotion),
        )
    }
    val colorScheme = if (animateColors) {
        animateColorScheme(scheme, animationSpec = { spring(stiffness = Spring.StiffnessMediumLow) })
    } else {
        scheme
    }

    val density = LocalDensity.current
    val scale = dev.cluvex.zedsecure.domain.model.UiScale.clamp(uiScale)
    val scaled = remember(density, fontScale, scale) {
        if (fontScale == 1f && scale == 1f) density else Density(density.density * scale, density.fontScale * fontScale)
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = ZedShapes,
        typography = typographyFor(languageTag, design, font, noir.font),
    ) {
        CompositionLocalProvider(
            LocalDensity provides scaled,
            LocalAppDesign provides design,
            LocalBentoStyle provides bentoStyle,
            LocalGlassLook provides glassLook,
            dev.cluvex.zedsecure.ui.noir.LocalNoirLook provides noirLook,
            content = content,
        )
    }
}

@Composable
fun rememberZedColorScheme(
    dark: Boolean,
    accent: Int,
    style: ColorStyle,
    contrast: ColorContrast,
): ColorScheme = remember(dark, accent, style, contrast) { zedColorScheme(dark, accent, style, contrast) }

fun zedColorScheme(dark: Boolean, accent: Int, style: ColorStyle, contrast: ColorContrast): ColorScheme {
    val seed = accentSeed(accent)
    return if (style == ColorStyle.ZedSecure) {
        dynamicColorScheme(
            seedColor = seed,
            isDark = dark,
            primary = seed,
            secondary = BrandTeal,
            tertiary = BrandRose,
            style = PaletteStyle.TonalSpot,
            contrastLevel = contrast.level,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
    } else {
        dynamicColorScheme(
            seedColor = seed,
            isDark = dark,
            style = style.palette,
            contrastLevel = contrast.level,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
    }
}

fun accentSeed(index: Int): Color = AccentPresets.getOrNull(index)?.light ?: BrandIris

val ColorStyle.palette: PaletteStyle
    get() = when (this) {
        ColorStyle.ZedSecure, ColorStyle.TonalSpot -> PaletteStyle.TonalSpot
        ColorStyle.Vibrant -> PaletteStyle.Vibrant
        ColorStyle.Expressive -> PaletteStyle.Expressive
        ColorStyle.Rainbow -> PaletteStyle.Rainbow
        ColorStyle.FruitSalad -> PaletteStyle.FruitSalad
        ColorStyle.Fidelity -> PaletteStyle.Fidelity
        ColorStyle.Neutral -> PaletteStyle.Neutral
        ColorStyle.Monochrome -> PaletteStyle.Monochrome
    }

val LocalAppDesign = staticCompositionLocalOf { AppDesign.Bento }

@Composable
expect fun dynamicColorSchemeOrNull(darkTheme: Boolean): ColorScheme?
