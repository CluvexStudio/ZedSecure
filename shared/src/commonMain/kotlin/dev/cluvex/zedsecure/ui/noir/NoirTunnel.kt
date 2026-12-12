package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.cluvex.zedsecure.domain.model.NoirHero
import dev.cluvex.zedsecure.ui.theme.LocalMotionBudget
import dev.cluvex.zedsecure.ui.theme.MotionBudget
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val StarAngles = floatArrayOf(8f, 38f, 67f, 95f, 122f, 151f, 183f, 212f, 240f, 268f, 301f, 333f)
private val RingEase = CubicBezierEasing(0.55f, 0f, 0.85f, 0.4f)
private val StarEase = CubicBezierEasing(0.5f, 0f, 0.9f, 0.4f)
private val FlashEase = CubicBezierEasing(0.2f, 0.8f, 0.3f, 1f)
private val GlowEase = CubicBezierEasing(0.2f, 1.1f, 0.3f, 1f)
private const val VanishY = 0.46f
private const val RingCount = 8
private const val RingPeriod = 4.8
private const val RingStep = 0.6
private const val BreathPeriod = 1.3
private const val FrameGapNanos = 33_000_000L
private const val IdleGapNanos = 66_000_000L

private fun frac(v: Double): Float = (v - floor(v)).toFloat()

private fun shade(color: Color, saturation: Float, brightness: Float): Color {
    val gray = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
    fun ch(v: Float) = ((gray + (v - gray) * saturation) * brightness).coerceIn(0f, 1f)
    return Color(ch(color.red), ch(color.green), ch(color.blue), 1f)
}

private fun swing(t: Double, period: Double): Float = ((1.0 - cos(2.0 * PI * t / period)) / 2.0).toFloat()

@Composable
internal fun NoirTunnelHero(
    on: Boolean,
    connecting: Boolean,
    glowColors: List<Color>,
    exitCode: String?,
    originCode: String?,
    flashKey: Int,
    animate: Boolean,
    height: Dp,
    clickLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val prefs = look.prefs
    val motion = look.motion
    val hero = prefs.hero
    val art = hero != NoirHero.Minimal
    val tunnel = hero == NoirHero.Tunnel
    val scene = hero == NoirHero.Flag || hero == NoirHero.Globe
    val shape = NoirShapes.card()
    val cornerDp = Noir.corner
    val interaction = remember { MutableInteractionSource() }
    var visible by remember { mutableStateOf(true) }
    val throttled = LocalMotionBudget.current == MotionBudget.Throttled
    val busy = on || connecting
    val running = art && animate && !motion.reduced && visible && (busy || (scene && !throttled))
    val clock = remember { mutableDoubleStateOf(0.0) }
    val speed = motion.speed
    LaunchedEffect(running, speed, throttled, busy) {
        if (!running) return@LaunchedEffect
        val gap = when {
            !busy -> IdleGapNanos
            throttled -> FrameGapNanos
            else -> 0L
        }
        var acc = clock.doubleValue
        var last = -1L
        var drawn = -1L
        while (isActive) {
            withFrameNanos { now ->
                if (last >= 0L) acc += min((now - last) / 1_000_000_000.0, 0.1) * speed
                last = now
                if (gap == 0L || drawn < 0L || now - drawn >= gap) {
                    clock.doubleValue = acc
                    drawn = now
                }
            }
        }
    }

    val level = when {
        on -> 2
        connecting -> 1
        else -> 0
    }
    val ringTone by animateFloatAsState(
        when (level) {
            2 -> 0.55f
            1 -> 0.4f
            else -> 0.2f
        },
        motion.tween(900),
        label = "noir-tunnel-ring",
    )
    val railTone by animateFloatAsState(if (on) 0.09f else 0.05f, motion.tween(900), label = "noir-tunnel-rail")
    val core by animateFloatAsState(
        when (level) {
            2 -> 1f
            1 -> 0.7f
            else -> 0.3f
        },
        motion.tween(900),
        label = "noir-tunnel-core",
    )
    val starTone by animateFloatAsState(
        if (!prefs.stars || !tunnel) 0f else when (level) {
            2 -> 1f
            1 -> 0.45f
            else -> 0f
        },
        motion.tween(900),
        label = "noir-tunnel-stars",
    )
    val saturation by animateFloatAsState(
        when (level) {
            2 -> 1.1f
            1 -> 0.55f
            else -> 0f
        },
        motion.tween(1400),
        label = "noir-tunnel-saturation",
    )
    val brightness by animateFloatAsState(
        when (level) {
            2 -> 1f
            1 -> 0.8f
            else -> 0.55f
        },
        motion.tween(1400),
        label = "noir-tunnel-brightness",
    )
    val glowBase by animateFloatAsState(
        when (level) {
            2 -> 1f
            1 -> 0.63f
            else -> 0.34f
        },
        motion.tween(1200, GlowEase),
        label = "noir-tunnel-glow",
    )
    val spread by animateFloatAsState(
        when (level) {
            2 -> 1f
            1 -> 0.55f
            else -> 0f
        },
        motion.tween(1200, GlowEase),
        label = "noir-tunnel-spread",
    )
    val breath by animateFloatAsState(
        when {
            connecting -> 0.13f
            on && !tunnel -> 0.06f
            else -> 0f
        },
        motion.tween(600),
        label = "noir-tunnel-breath",
    )
    val lift by animateFloatAsState(if (on) 1f else 0f, motion.tween(1200), label = "noir-tunnel-lift")

    val flash = remember { Animatable(1f) }
    var flashSeen by remember { mutableIntStateOf(flashKey) }
    LaunchedEffect(flashKey) {
        if (flashKey == flashSeen) return@LaunchedEffect
        flashSeen = flashKey
        if (!art || !prefs.arrivalFlash || motion.reduced || !animate) return@LaunchedEffect
        flash.snapTo(0f)
        flash.animateTo(1f, motion.tween(1000, LinearEasing))
    }

    val strength = if (prefs.glow) (prefs.glowStrength / 0.6f).coerceIn(0f, 1.6f) else 0f
    val colors = glowColors.ifEmpty { listOf(c.accent) }
    val first = colors[0]
    val second = colors.getOrElse(1) { lerp(first, c.chalk, 0.35f) }
    val third = colors.getOrElse(2) { lerp(first, Color.White, 0.55f) }
    val ink = c.text
    val ground = if (art) lerp(c.ground, Color.Black, 0.45f) else c.raised

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .onGloballyPositioned { coords ->
                val b = coords.boundsInWindow()
                visible = b.width > 1f && b.height > 1f
            }
            .noirTilt(4f)
            .noirPress(interaction, 0.975f)
            .drawBehind {
                val l = lift * min(strength, 1f)
                if (l > 0.01f) {
                    val r = size.width * 0.56f
                    val center = Offset(size.width / 2f, size.height + 4.dp.toPx())
                    drawCircle(
                        Brush.radialGradient(
                            0f to first.copy(alpha = 0.36f * l),
                            0.6f to first.copy(alpha = 0.1f * l),
                            1f to Color.Transparent,
                            center = center,
                            radius = r,
                        ),
                        radius = r,
                        center = center,
                    )
                }
            }
            .clip(shape)
            .background(ground)
            .then(if (art) Modifier else Modifier.border(1.dp, c.line, shape))
            .clickable(
                interactionSource = interaction,
                indication = noirHighlight(),
                role = Role.Button,
                onClickLabel = clickLabel,
                onClick = onClick,
            ),
    ) {
        if (scene) {
            val sceneState = remember(hero) { NoirSceneState() }
            val globe = if (hero == NoirHero.Globe) rememberNoirGlobeDots() else null
            val flags = if (hero == NoirHero.Flag) rememberNoirFlagGrids() else null
            val accent = c.accent
            val live = running
            val stars = prefs.stars
            val flash = prefs.arrivalFlash
            val topInset = with(LocalDensity.current) { 46.dp.toPx() }
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val t = clock.doubleValue
                        if (hero == NoirHero.Globe) {
                            drawNoirGlobe(globe, sceneState, t, live, on, connecting, exitCode, originCode, accent, ink, stars)
                        } else {
                            drawNoirFlag(flags, sceneState, t, live, on, connecting, exitCode, accent, flash, topInset)
                        }
                    },
            )
        } else if (art) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val t = clock.doubleValue
                        val w = size.width
                        val h = size.height
                        val vx = w / 2f
                        val vy = h * VanishY
                        val k = min(w / 358.dp.toPx(), h / 300.dp.toPx())
                        if (tunnel) {
                            val rail = ink.copy(alpha = railTone)
                            val hair = 1.dp.toPx()
                            drawLine(rail, Offset(0f, 0f), Offset(vx, vy), hair)
                            drawLine(rail, Offset(w, 0f), Offset(vx, vy), hair)
                            drawLine(rail, Offset(0f, h), Offset(vx, vy), hair)
                            drawLine(rail, Offset(w, h), Offset(vx, vy), hair)
                        }
                        val box = 220.dp.toPx() * k * (if (tunnel) 1f else 1.45f)
                        val pulse = breath * sin(2.0 * PI * t / BreathPeriod).toFloat()
                        val scaleGlow = (glowBase + pulse).coerceAtLeast(0.05f)
                        if (strength > 0f) {
                            val alpha = 0.9f * min(strength, 1.3f) * (0.55f + 0.45f * spread)
                            drawBlob(shade(first, saturation, brightness), vx, vy, box, scaleGlow, spread, 0.37f, 0.41f, 0.62f, swing(t, 14.0), -0.12f, -0.10f, 0.12f, 0.12f, 1f, 1.18f, alpha)
                            drawBlob(shade(second, saturation, brightness), vx, vy, box, scaleGlow, spread, 0.67f, 0.63f, 0.58f, swing(t, 18.0), 0.10f, 0.08f, -0.14f, -0.08f, 1.08f, 0.92f, alpha)
                            drawBlob(shade(third, saturation, brightness), vx, vy, box, scaleGlow, spread, 0.5f, 0.52f, 0.44f, swing(t, 22.0), 0f, 0.14f, 0.10f, -0.14f, 0.9f, 1.16f, alpha)
                        }
                        val coreR = 13.dp.toPx() * k * (if (tunnel) 1f else 1.4f)
                        drawCircle(
                            Brush.radialGradient(
                                0f to Color.White.copy(alpha = core),
                                0.45f to Color.White.copy(alpha = core * 0.55f),
                                1f to Color.Transparent,
                                center = Offset(vx, vy),
                                radius = coreR,
                            ),
                            radius = coreR,
                            center = Offset(vx, vy),
                        )
                        if (tunnel) {
                            for (i in 0 until RingCount) {
                                val p = frac((t + i * RingStep) / RingPeriod)
                                val e = RingEase.transform(p)
                                val sc = 0.05f + 1.09f * e
                                val op = when {
                                    p < 0.14f -> p / 0.14f * 0.4f
                                    p < 0.72f -> 0.4f + (p - 0.14f) / 0.58f * 0.55f
                                    else -> 0.95f * (1f - (p - 0.72f) / 0.28f)
                                }
                                val stroke = max(0.6f, 1.5.dp.toPx() * sc)
                                val left = vx - vx * sc
                                val top = vy - vy * sc
                                drawRoundRect(
                                    ink.copy(alpha = (ringTone * op).coerceIn(0f, 1f)),
                                    topLeft = Offset(left + stroke / 2f, top + stroke / 2f),
                                    size = Size(w * sc - stroke, h * sc - stroke),
                                    cornerRadius = CornerRadius(cornerDp.toPx() * sc),
                                    style = Stroke(stroke),
                                )
                            }
                            if (starTone > 0.01f) {
                                val travel = 240.dp.toPx() * (w / 358.dp.toPx())
                                val near = 10.dp.toPx()
                                val bar = 24.dp.toPx()
                                val thick = 2.dp.toPx()
                                StarAngles.forEachIndexed { i, deg ->
                                    val period = if (i % 2 == 1) 2.1 else 1.6
                                    val p = frac((t + i * 0.27) / period)
                                    val e = StarEase.transform(p)
                                    val x0 = near + (travel - near) * e
                                    val len = bar * (0.15f + 0.85f * e)
                                    val a = if (p < 0.3f) p / 0.3f * 0.5f else 0.5f * (1f - (p - 0.3f) / 0.7f)
                                    rotate(deg, pivot = Offset(vx, vy)) {
                                        drawLine(
                                            ink.copy(alpha = (a * starTone).coerceIn(0f, 1f)),
                                            Offset(vx + x0, vy),
                                            Offset(vx + x0 + len, vy),
                                            strokeWidth = thick,
                                            cap = StrokeCap.Round,
                                        )
                                    }
                                }
                            }
                        }
                        val fp = flash.value
                        if (fp < 1f) {
                            val e = FlashEase.transform(fp)
                            val r = 80.dp.toPx() * k * (0.2f + 4.2f * e)
                            val a = if (fp < 0.16f) fp / 0.16f else 1f - (fp - 0.16f) / 0.84f
                            drawCircle(
                                Brush.radialGradient(
                                    0f to Color.White.copy(alpha = 0.9f * a),
                                    0.48f to first.copy(alpha = 0.55f * a),
                                    0.96f to Color.Transparent,
                                    center = Offset(vx, vy),
                                    radius = r,
                                ),
                                radius = r,
                                center = Offset(vx, vy),
                            )
                        }
                    },
            )
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val edge = min(72.dp.toPx(), size.height * 0.3f)
                        val side = min(56.dp.toPx(), size.width * 0.18f)
                        drawRect(
                            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.72f), 1f to Color.Transparent, startY = 0f, endY = edge),
                            size = Size(size.width, edge),
                        )
                        drawRect(
                            Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f), startY = size.height - edge, endY = size.height),
                            topLeft = Offset(0f, size.height - edge),
                            size = Size(size.width, edge),
                        )
                        drawRect(
                            Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.6f), 1f to Color.Transparent, startX = 0f, endX = side),
                            size = Size(side, size.height),
                        )
                        drawRect(
                            Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f), startX = size.width - side, endX = size.width),
                            topLeft = Offset(size.width - side, 0f),
                            size = Size(side, size.height),
                        )
                    },
            )
        }
        overlay()
    }
}

private fun DrawScope.drawBlob(
    color: Color,
    vx: Float,
    vy: Float,
    box: Float,
    glowScale: Float,
    spread: Float,
    cx: Float,
    cy: Float,
    diameter: Float,
    phase: Float,
    fromX: Float,
    fromY: Float,
    toX: Float,
    toY: Float,
    fromScale: Float,
    toScale: Float,
    alpha: Float,
) {
    val d = box * diameter
    val dx = (fromX + (toX - fromX) * phase) * d
    val dy = (fromY + (toY - fromY) * phase) * d
    val sc = fromScale + (toScale - fromScale) * phase
    val localX = vx - box / 2f + box * cx + dx
    val localY = vy - box / 2f + box * cy + dy
    val center = Offset(vx + (localX - vx) * glowScale * spread, vy + (localY - vy) * glowScale * spread)
    val radius = (d / 2f * sc + 30.dp.toPx() * glowScale.coerceAtMost(1f)) * glowScale
    if (radius <= 0.5f) return
    drawCircle(
        Brush.radialGradient(
            0f to color.copy(alpha = alpha),
            0.5f to color.copy(alpha = alpha * 0.6f),
            1f to Color.Transparent,
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}
