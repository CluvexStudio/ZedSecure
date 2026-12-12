package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.domain.model.NoirBoard
import dev.cluvex.zedsecure.domain.model.NoirConnect
import dev.cluvex.zedsecure.domain.model.NoirDensity
import dev.cluvex.zedsecure.domain.model.NoirGround
import dev.cluvex.zedsecure.domain.model.NoirHero
import dev.cluvex.zedsecure.domain.model.NoirPrefs
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import dev.cluvex.zedsecure.ui.navigation.TopDestination
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import dev.cluvex.zedsecure.ui.format.ltrIsolate

private class NoirCustomizeSeen {
    var on by mutableStateOf(false)
}

private fun Modifier.seen(state: NoirCustomizeSeen): Modifier = onGloballyPositioned { coords ->
    val bounds = coords.boundsInWindow()
    val visible = bounds.width > 0f && bounds.height > 0f
    if (state.on != visible) state.on = visible
}

@Composable
private fun rememberLoop(base: Int, live: Boolean): State<Float>? {
    if (!live) return null
    val m = Noir.motion
    val transition = rememberInfiniteTransition(label = "noir-customize-loop")
    val duration = m.ms(base).coerceAtLeast(1)
    return key(duration) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(duration, easing = LinearEasing)),
            label = "noir-customize-phase",
        )
    }
}

private fun pingPong(t: Float): Float = FastOutSlowInEasing.transform(if (t < 0.5f) t * 2f else 2f - t * 2f)

@Composable
internal fun NoirCustomizeGlowPreview(prefs: NoirPrefs, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val seen = remember { NoirCustomizeSeen() }
    val strength by animateFloatAsState(if (prefs.glow) prefs.glowStrength else 0f, m.settle(), label = "noir-glow-strength")
    val flag by animateFloatAsState(if (prefs.glow && prefs.flagGlow) 1f else 0f, m.settle(), label = "noir-glow-flag")
    val loop = rememberLoop(4200, seen.on && m.animate && prefs.glow)
    val accent = c.accent
    val ring = c.line2
    Box(
        modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(NoirShapes.row())
            .background(c.ground)
            .seen(seen),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val t = loop?.value ?: 0.25f
            val breathe = 1f + 0.07f * sin(t * 2f * PI.toFloat())
            val s = strength.coerceIn(0f, 1f)
            val f = flag.coerceIn(0f, 1f)
            if (s > 0.001f) {
                val radius = size.height * 1.05f * breathe
                drawCircle(
                    Brush.radialGradient(listOf(accent.copy(alpha = 0.55f * s), accent.copy(alpha = 0f)), center, radius),
                    radius = radius,
                    center = center,
                )
                if (f > 0.001f) {
                    val side = size.height * 0.9f
                    val left = Offset(size.width * 0.18f, size.height * 0.5f)
                    val right = Offset(size.width * 0.82f, size.height * 0.5f)
                    drawCircle(
                        Brush.radialGradient(listOf(Color(0xFFE0453A).copy(alpha = 0.32f * s * f), Color.Transparent), left, side),
                        radius = side,
                        center = left,
                    )
                    drawCircle(
                        Brush.radialGradient(listOf(Color(0xFF3B6FD8).copy(alpha = 0.32f * s * f), Color.Transparent), right, side),
                        radius = side,
                        center = right,
                    )
                }
            }
            for (i in 1..3) {
                drawCircle(
                    ring.copy(alpha = 0.6f / i),
                    radius = size.height * (0.24f + i * 0.13f),
                    center = center,
                    style = Stroke(1.dp.toPx()),
                )
            }
        }
        Row(
            Modifier
                .clip(NoirShapes.pill)
                .background(accent)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(GlassIcons.Power, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(16.dp))
            Text(stringResource(Res.string.state_connected), style = NoirType.label(14.sp), color = c.onAccent, maxLines = 1)
        }
    }
}

@Composable
internal fun NoirCustomizeAccentPill(color: Color) {
    val on = NoirPalette.onColor(color)
    Row(
        Modifier
            .clip(NoirShapes.pill)
            .background(color)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(GlassIcons.Power, contentDescription = null, tint = on, modifier = Modifier.size(16.dp))
        Text(stringResource(Res.string.state_connected), style = NoirType.label(14.sp), color = on, maxLines = 1)
    }
}

@Composable
internal fun NoirCustomizeGroundArt(prefs: NoirPrefs, ground: NoirGround, modifier: Modifier = Modifier) {
    val g = remember(prefs.accent, prefs.customAccent, ground) { NoirPalette.of(prefs.copy(ground = ground)) }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(g.ground)
        drawRoundRect(
            g.raised,
            topLeft = Offset(w * 0.14f, h * 0.18f),
            size = Size(w * 0.72f, h * 0.34f),
            cornerRadius = CornerRadius(h * 0.12f),
        )
        drawRoundRect(
            g.text.copy(alpha = 0.85f),
            topLeft = Offset(w * 0.24f, h * 0.31f),
            size = Size(w * 0.34f, h * 0.08f),
            cornerRadius = CornerRadius(h * 0.04f),
        )
        drawCircle(g.accent, radius = h * 0.09f, center = Offset(w * 0.3f, h * 0.72f))
        drawRoundRect(
            g.raised2,
            topLeft = Offset(w * 0.44f, h * 0.68f),
            size = Size(w * 0.4f, h * 0.08f),
            cornerRadius = CornerRadius(h * 0.04f),
        )
    }
}

@Composable
internal fun NoirCustomizeCornerArc(corner: Int, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val shown by animateFloatAsState(corner.toFloat(), m.bouncy(), label = "noir-corner-arc")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val accent = c.accent
    val guide = c.line2
    Canvas(modifier.size(84.dp)) {
        val inset = 12.dp.toPx()
        val room = size.width - inset
        val r = (shown.coerceAtLeast(0f) * 1.5f).dp.toPx().coerceIn(0f, room)
        scale(if (rtl) -1f else 1f, 1f, pivot = center) {
            val sharp = Path().apply {
                moveTo(inset, size.height)
                lineTo(inset, inset)
                lineTo(size.width, inset)
            }
            drawPath(sharp, guide, style = Stroke(1.dp.toPx()))
            val round = Path().apply {
                moveTo(inset, size.height)
                lineTo(inset, inset + r)
                arcTo(Rect(inset, inset, inset + r * 2f, inset + r * 2f), 180f, 90f, false)
                lineTo(size.width, inset)
            }
            drawPath(round, accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
internal fun NoirCustomizeHeroArt(hero: NoirHero, stars: Boolean, selected: Boolean, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val seen = remember { NoirCustomizeSeen() }
    val period = when (hero) {
        NoirHero.Glow -> 3600
        NoirHero.Globe -> 24000
        NoirHero.Flag -> 2400
        else -> 2600
    }
    val loop = rememberLoop(period, selected && seen.on && m.animate && hero != NoirHero.Minimal)
    val accent = c.accent
    val ring = c.line2
    val star = c.text
    val globe = if (hero == NoirHero.Globe) rememberNoirGlobeDots() else null
    Canvas(modifier.fillMaxSize().seen(seen)) {
        val t = loop?.value ?: 0.35f
        val center = Offset(size.width / 2f, size.height / 2f)
        val reach = size.minDimension * 0.62f
        when (hero) {
            NoirHero.Flag -> {
                val cols = 9
                val rows = 6
                val pitch = minOf(size.width / (cols + 1f), size.height / (rows + 1.2f))
                val gx = (size.width - pitch * (cols - 1)) / 2f
                val gy = (size.height - pitch * (rows - 1)) / 2f
                for (j in 0 until rows) {
                    for (i in 0 until cols) {
                        val ph = i * 0.7f + j * 0.15f - t * 2f * PI.toFloat()
                        val base = when (j / 2) {
                            0 -> accent
                            1 -> star
                            else -> ring
                        }
                        drawCircle(
                            base.copy(alpha = 0.78f + 0.22f * cos(ph)),
                            radius = pitch * 0.34f,
                            center = Offset(gx + i * pitch, gy + j * pitch + sin(ph) * pitch * 0.22f),
                        )
                    }
                }
            }
            NoirHero.Globe -> {
                val r = size.minDimension * 0.4f
                drawCircle(Color(0xFF0E0E0E), radius = r, center = center)
                val data = globe
                if (data != null) {
                    val lon = t * 2f * PI.toFloat()
                    val cl = cos(lon)
                    val sl = sin(lon)
                    val ca = cos(0.38f)
                    val sa = sin(0.38f)
                    val d = 1.1.dp.toPx()
                    for (i in data.x.indices) {
                        val x1 = data.x[i] * cl - data.z[i] * sl
                        val z1 = data.x[i] * sl + data.z[i] * cl
                        val y2 = data.y[i] * ca - z1 * sa
                        val z2 = data.y[i] * sa + z1 * ca
                        if (z2 <= 0f) continue
                        drawRect(
                            star.copy(alpha = (0.2f + 0.6f * z2).coerceIn(0f, 1f)),
                            Offset(center.x + r * x1 - d / 2f, center.y - r * y2 - d / 2f),
                            Size(d, d),
                        )
                    }
                }
                drawCircle(accent.copy(alpha = 0.5f), radius = r, center = center, style = Stroke(1.dp.toPx()))
            }
            NoirHero.Tunnel -> {
                for (i in 0 until 4) {
                    val f = ((i + t) / 4f) % 1f
                    drawCircle(
                        ring.copy(alpha = (1f - f) * 0.9f),
                        radius = reach * (0.1f + f * 0.9f),
                        center = center,
                        style = Stroke(1.dp.toPx()),
                    )
                }
                if (stars) {
                    for (k in 0 until 9) {
                        val angle = k * 2.399963f
                        val f = (t + k * 0.11f) % 1f
                        val d = reach * (0.14f + f * 0.9f)
                        drawCircle(
                            star.copy(alpha = f * 0.85f),
                            radius = (0.6f + f * 1.2f).dp.toPx(),
                            center = center + Offset(cos(angle) * d, sin(angle) * d),
                        )
                    }
                }
                drawCircle(accent.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = center)
                drawCircle(accent, radius = 4.dp.toPx(), center = center)
            }
            NoirHero.Glow -> {
                val breathe = 0.85f + 0.15f * sin(t * 2f * PI.toFloat())
                val r = reach * breathe
                drawCircle(
                    Brush.radialGradient(listOf(accent.copy(alpha = 0.6f), accent.copy(alpha = 0f)), center, r),
                    radius = r,
                    center = center,
                )
                drawCircle(accent, radius = 5.dp.toPx(), center = center)
            }
            NoirHero.Minimal -> {
                drawCircle(ring, radius = reach * 0.42f, center = center, style = Stroke(1.dp.toPx()))
                drawCircle(accent, radius = 4.dp.toPx(), center = center)
            }
        }
    }
}

@Composable
internal fun NoirCustomizeConnectArt(connect: NoirConnect, selected: Boolean, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val seen = remember { NoirCustomizeSeen() }
    val loop = rememberLoop(
        if (connect == NoirConnect.Ring) 1800 else 2400,
        selected && seen.on && m.animate && connect != NoirConnect.Pill,
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val accent = c.accent
    val track = c.line2
    val well = c.raised3
    Box(modifier.fillMaxSize().seen(seen), contentAlignment = Alignment.Center) {
        when (connect) {
            NoirConnect.Pill -> {
                Box(
                    Modifier
                        .clip(NoirShapes.pill)
                        .background(accent)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(GlassIcons.Power, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(14.dp))
                }
            }
            NoirConnect.Ring -> {
                Canvas(Modifier.size(52.dp)) {
                    val stroke = 3.dp.toPx()
                    val r = size.minDimension / 2f - stroke
                    drawCircle(track, radius = r, style = Stroke(stroke))
                    val start = (loop?.value ?: 0.1f) * 360f - 90f
                    drawArc(
                        accent,
                        startAngle = start,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = Offset(size.width / 2f - r, size.height / 2f - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                Icon(GlassIcons.Power, contentDescription = null, tint = c.text, modifier = Modifier.size(16.dp))
            }
            NoirConnect.Slide -> {
                Canvas(Modifier.size(width = 66.dp, height = 28.dp)) {
                    val h = size.height
                    drawRoundRect(well, cornerRadius = CornerRadius(h / 2f))
                    val f = pingPong(loop?.value ?: 0.5f)
                    val knob = h / 2f - 3.dp.toPx()
                    val travel = size.width - h
                    val x0 = h / 2f + travel * f
                    val x = if (rtl) size.width - x0 else x0
                    val trailStart = if (rtl) x else 0f
                    val trailEnd = if (rtl) size.width else x
                    drawRoundRect(
                        accent.copy(alpha = 0.22f),
                        topLeft = Offset(trailStart, 0f),
                        size = Size((trailEnd - trailStart).coerceAtLeast(0f), h),
                        cornerRadius = CornerRadius(h / 2f),
                    )
                    drawCircle(accent, radius = knob, center = Offset(x, h / 2f))
                }
            }
        }
    }
}

@Composable
internal fun NoirCustomizeBoardDemo(board: NoirBoard, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val seen = remember { NoirCustomizeSeen() }
    val words = remember { listOf("NOIR", "ZED ", "FLAP") }
    var index by remember { mutableIntStateOf(0) }
    val live = seen.on && m.animate
    LaunchedEffect(live, m.speed) {
        if (!live) return@LaunchedEffect
        while (true) {
            delay(m.ms(2200).toLong().coerceAtLeast(600L))
            index = (index + 1) % words.size
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(84.dp)
            .clip(NoirShapes.row())
            .background(c.ground)
            .seen(seen),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                words[index].forEachIndexed { i, ch ->
                    NoirCustomizeFlapCell(ch, i, board)
                }
            }
        }
    }
}

@Composable
private fun NoirCustomizeFlapCell(char: Char, order: Int, board: NoirBoard) {
    val c = Noir.colors
    val m = Noir.motion
    val measurer = rememberTextMeasurer()
    val style = NoirType.wide(24.sp).copy(color = c.text)
    var current by remember { mutableStateOf(char) }
    var previous by remember { mutableStateOf(char) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(char) {
        if (char == current) return@LaunchedEffect
        previous = current
        current = char
        progress.snapTo(0f)
        delay(m.ms(order * 70).toLong())
        progress.animateTo(1f, m.tween(if (board == NoirBoard.Flap) 460 else 260, LinearEasing))
    }
    val oldText = remember(previous, style) { measurer.measure(previous.toString(), style) }
    val newText = remember(current, style) { measurer.measure(current.toString(), style) }
    val face = c.raised3
    val seam = c.ground
    Canvas(Modifier.size(width = 34.dp, height = 46.dp)) {
        val w = size.width
        val h = size.height
        val half = h / 2f
        val corner = CornerRadius(5.dp.toPx())
        val p = progress.value.coerceIn(0f, 1f)
        fun origin(layout: androidx.compose.ui.text.TextLayoutResult) =
            Offset((w - layout.size.width) / 2f, (h - layout.size.height) / 2f)
        drawRoundRect(face, cornerRadius = corner)
        if (board == NoirBoard.Plain || p >= 1f) {
            if (p < 1f) drawText(oldText, topLeft = origin(oldText), alpha = 1f - p)
            drawText(newText, topLeft = origin(newText), alpha = if (p < 1f) p else 1f)
        } else {
            val fold = cos(p * PI.toFloat())
            clipRect(bottom = half) { drawText(newText, topLeft = origin(newText)) }
            clipRect(top = half) { drawText(oldText, topLeft = origin(oldText)) }
            val shade = Color.Black.copy(alpha = (1f - abs(fold)) * 0.35f)
            if (fold > 0f) {
                scale(1f, fold, pivot = Offset(w / 2f, half)) {
                    clipRect(bottom = half) {
                        drawRoundRect(face, cornerRadius = corner)
                        drawText(oldText, topLeft = origin(oldText))
                        drawRect(shade)
                    }
                }
            } else {
                scale(1f, -fold, pivot = Offset(w / 2f, half)) {
                    clipRect(top = half) {
                        drawRoundRect(face, cornerRadius = corner)
                        drawText(newText, topLeft = origin(newText))
                        drawRect(shade)
                    }
                }
            }
        }
        if (board == NoirBoard.Flap) {
            drawRect(seam, topLeft = Offset(0f, half - 0.5.dp.toPx()), size = Size(w, 1.dp.toPx()))
        }
    }
}

@Composable
internal fun NoirCustomizeSpeedDemo(modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val seen = remember { NoirCustomizeSeen() }
    val loop = rememberLoop(1600, seen.on && m.animate)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val line = c.raised3
    val accent = c.accent
    Canvas(modifier.fillMaxWidth().height(30.dp).seen(seen)) {
        val inset = 14.dp.toPx()
        val cy = size.height / 2f
        val width = size.width - inset * 2f
        drawLine(line, Offset(inset, cy), Offset(inset + width, cy), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        val f = pingPong(loop?.value ?: 0.25f)
        val x0 = inset + width * f
        val x = if (rtl) size.width - x0 else x0
        drawCircle(accent.copy(alpha = 0.22f), radius = 12.dp.toPx(), center = Offset(x, cy))
        drawCircle(accent, radius = 6.dp.toPx(), center = Offset(x, cy))
    }
}

@Composable
internal fun NoirCustomizeRollingDemo(modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val seen = remember { NoirCustomizeSeen() }
    val values = remember { listOf("128.4", "96.0", "312.7", "48.9") }
    var index by remember { mutableIntStateOf(0) }
    val live = seen.on && m.animate
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        while (true) {
            delay(1300L)
            index = (index + 1) % values.size
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.seen(seen), verticalAlignment = Alignment.CenterVertically) {
            NoirOdometer(values[index], NoirType.mono(34.sp, FontWeight.SemiBold), color = c.text)
            Text(" MB/s", style = NoirType.mono(14.sp), color = c.text3, maxLines = 1)
        }
    }
}

@Composable
private fun NoirCustomizeBackdrop(modifier: Modifier) {
    val c = Noir.colors
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(c.ground)
        val step = 14.dp.toPx()
        var x = -h
        while (x < w) {
            drawLine(c.raised2, Offset(x, h), Offset(x + h, 0f), strokeWidth = 4.dp.toPx())
            x += step
        }
        drawCircle(c.accent, radius = h * 0.3f, center = Offset(w * 0.24f, h * 0.7f))
        drawCircle(c.chalk, radius = h * 0.2f, center = Offset(w * 0.58f, h * 0.38f))
        drawCircle(c.amber, radius = h * 0.24f, center = Offset(w * 0.84f, h * 0.8f))
    }
}

@Composable
internal fun NoirCustomizeBlurDemo(prefs: NoirPrefs, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val amount by animateFloatAsState(if (prefs.blur) prefs.blurStrength else 0f, m.settle(), label = "noir-blur-demo")
    val radius = (amount.coerceIn(0f, 1f) * 18f).dp
    Box(
        modifier
            .fillMaxWidth()
            .height(116.dp)
            .clip(NoirShapes.row()),
    ) {
        NoirCustomizeBackdrop(Modifier.fillMaxSize())
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(46.dp)
                .clipToBounds(),
        ) {
            NoirCustomizeBackdrop(
                Modifier
                    .fillMaxSize()
                    .wrapContentHeight(Alignment.Bottom, unbounded = true)
                    .height(116.dp)
                    .then(if (radius > 0.5.dp) Modifier.blur(radius) else Modifier),
            )
            Box(Modifier.matchParentSize().background(c.raised.copy(alpha = if (prefs.blur) 0.55f else 0.92f)))
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp).background(c.line2))
            Row(
                Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 30.dp, height = 20.dp).clip(NoirShapes.pill).background(c.chalk))
                repeat(3) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(c.text2))
                }
            }
        }
    }
}

private fun dockHidden(t: Float?): Float {
    if (t == null) return 0f
    val e = FastOutSlowInEasing
    return when {
        t < 0.3f -> 0f
        t < 0.42f -> e.transform((t - 0.3f) / 0.12f)
        t < 0.7f -> 1f
        t < 0.82f -> 1f - e.transform((t - 0.7f) / 0.12f)
        else -> 0f
    }
}

@Composable
internal fun NoirCustomizeDockDemo(prefs: NoirPrefs, tabs: List<TopDestination>, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val seen = remember { NoirCustomizeSeen() }
    var current by remember(tabs) { mutableStateOf(tabs.firstOrNull()) }
    val loop = rememberLoop(3600, prefs.dockAutoHide && seen.on && m.animate)
    val density = LocalDensity.current
    val drop = with(density) { 110.dp.toPx() }
    val lift = with(density) { 24.dp.toPx() }
    Box(
        modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(NoirShapes.row())
            .background(c.ground)
            .seen(seen),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .graphicsLayer { translationY = -lift * dockHidden(loop?.value) },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(4) { i ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clip(NoirShapes.tiny())
                        .background(c.raised)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (i == 0) c.accent else c.text3))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.fillMaxWidth(0.4f + 0.12f * (i % 3)).height(5.dp).clip(NoirShapes.pill).background(c.raised3))
                }
            }
        }
        val tab = current
        if (tab != null) {
            NoirSettingsDockPreview(
                tabs = tabs,
                current = tab,
                onSelect = { current = it },
                labels = prefs.dockLabels,
                statusPill = prefs.statusPill,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 10.dp, end = 10.dp, bottom = 12.dp)
                    .graphicsLayer { translationY = drop * dockHidden(loop?.value) },
            )
        }
    }
}

@Composable
internal fun NoirCustomizeRowSample(prefs: NoirPrefs, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val target = when (prefs.density) {
        NoirDensity.Compact -> 56.dp
        NoirDensity.Normal -> 66.dp
        NoirDensity.Roomy -> 78.dp
    }
    val height by animateDpAsState(target, m.bouncy(), label = "noir-row-height")
    val shape = NoirShapes.row()
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.ground)
            .padding(12.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(height.coerceAtLeast(40.dp))
                .clip(shape)
                .background(c.raised)
                .border(1.dp, c.line, shape)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                visible = prefs.rowFlag,
                enter = fadeIn(m.tween(200)) + expandHorizontally(m.tween(260)),
                exit = fadeOut(m.tween(160)) + shrinkHorizontally(m.tween(220)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NoirFlag("nl", size = 30.dp)
                    Spacer(Modifier.width(12.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.noir_customize_sample_server),
                    style = NoirType.label(15.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                AnimatedVisibility(
                    visible = prefs.rowProtocol,
                    enter = fadeIn(m.tween(200)) + expandVertically(m.tween(240)),
                    exit = fadeOut(m.tween(160)) + shrinkVertically(m.tween(200)),
                ) {
                    Text(
                        "VLESS · REALITY",
                        style = NoirType.mono(11.sp),
                        color = c.text3,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = prefs.rowPing,
                enter = fadeIn(m.tween(200)) + expandHorizontally(m.tween(260)),
                exit = fadeOut(m.tween(160)) + shrinkHorizontally(m.tween(220)),
            ) {
                Text(
                    ltrIsolate("84 ms"),
                    style = NoirType.mono(13.sp),
                    color = noirPingColor(84),
                    maxLines = 1,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            AnimatedVisibility(
                visible = prefs.rowSignal,
                enter = fadeIn(m.tween(200)) + expandHorizontally(m.tween(260)),
                exit = fadeOut(m.tween(160)) + shrinkHorizontally(m.tween(220)),
            ) {
                NoirSignal(84, Modifier.padding(start = 10.dp))
            }
        }
    }
}
