@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.action_back
import dev.cluvex.zedsecure.ui.bento.BentoFlag
import dev.cluvex.zedsecure.ui.components.LocalPageBack
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import dev.cluvex.zedsecure.ui.home.ServerFlag
import dev.cluvex.zedsecure.ui.platform.appVerticalScroll
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object NoirShapes {
    val pill: Shape = RoundedCornerShape(percent = 50)

    @Composable
    @ReadOnlyComposable
    fun card(): Shape = RoundedCornerShape(Noir.corner)

    @Composable
    @ReadOnlyComposable
    fun row(): Shape = RoundedCornerShape(Noir.corner * 0.74f)

    @Composable
    @ReadOnlyComposable
    fun small(): Shape = RoundedCornerShape(Noir.corner * 0.62f)

    @Composable
    @ReadOnlyComposable
    fun tiny(): Shape = RoundedCornerShape(max(5f, Noir.corner.value * 0.3f).dp)
}

class NoirHaptics(private val feedback: HapticFeedback, private val enabled: Boolean) {
    fun tick() {
        if (enabled) feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    fun toggle(on: Boolean) {
        if (enabled) feedback.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    }

    fun confirm() {
        if (enabled) feedback.performHapticFeedback(HapticFeedbackType.Confirm)
    }

    fun reject() {
        if (enabled) feedback.performHapticFeedback(HapticFeedbackType.Reject)
    }

    fun heavy() {
        if (enabled) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
    }
}

@Composable
fun rememberNoirHaptics(): NoirHaptics {
    val feedback = LocalHapticFeedback.current
    val enabled = Noir.prefs.haptics
    return remember(feedback, enabled) { NoirHaptics(feedback, enabled) }
}

private class NoirHighlightNode(
    private val source: InteractionSource,
    private val color: Color,
) : Modifier.Node(), DrawModifierNode {
    private val level = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            val presses = mutableListOf<PressInteraction.Press>()
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses += interaction
                    is PressInteraction.Release -> presses -= interaction.press
                    is PressInteraction.Cancel -> presses -= interaction.press
                    else -> return@collect
                }
                val target = if (presses.isEmpty()) 0f else 1f
                launch {
                    level.animateTo(target, tween(if (target > 0f) 70 else 300)) { invalidateDraw() }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = level.value
        if (a > 0f) drawRect(color.copy(alpha = color.alpha * a))
    }
}

private class NoirHighlight(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = NoirHighlightNode(interactionSource, color)

    override fun equals(other: Any?): Boolean = other is NoirHighlight && other.color == color

    override fun hashCode(): Int = color.hashCode()
}

@Composable
fun noirHighlight(color: Color = Noir.colors.text.copy(alpha = 0.07f)): Indication = remember(color) { NoirHighlight(color) }

@Composable
fun Modifier.noirPress(interaction: InteractionSource, pressedScale: Float = 0.96f): Modifier {
    val look = LocalNoirLook.current
    if (!look.prefs.springPress || look.motion.reduced) return this
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = if (pressed) look.motion.snappy() else look.motion.bouncy(),
        label = "noir-press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun Modifier.noirTilt(maxDegrees: Float = 5f): Modifier {
    val look = LocalNoirLook.current
    if (!look.prefs.tilt || look.motion.reduced) return this
    val rx = remember { Animatable(0f) }
    val ry = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val motion = look.motion
    return this
        .pointerInput(maxDegrees) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                fun target(p: Offset): Pair<Float, Float> {
                    val nx = ((p.x / size.width.coerceAtLeast(1)) - 0.5f) * 2f
                    val ny = ((p.y / size.height.coerceAtLeast(1)) - 0.5f) * 2f
                    return (-ny.coerceIn(-1f, 1f) * maxDegrees) to (nx.coerceIn(-1f, 1f) * maxDegrees)
                }
                val (sx, sy) = target(down.position)
                scope.launch { rx.animateTo(sx, motion.snappy()) }
                scope.launch { ry.animateTo(sy, motion.snappy()) }
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val (tx, ty) = target(change.position)
                    scope.launch { rx.snapTo(tx) }
                    scope.launch { ry.snapTo(ty) }
                }
                scope.launch { rx.animateTo(0f, motion.bouncy()) }
                scope.launch { ry.animateTo(0f, motion.bouncy()) }
            }
        }
        .graphicsLayer {
            rotationX = rx.value
            rotationY = ry.value
            cameraDistance = 14f * density
        }
}

fun Modifier.noirGlow(colors: List<Color>, strength: Float, centerY: Float = 0f, spread: Float = 0.95f): Modifier =
    drawBehind {
        if (strength <= 0f || colors.isEmpty()) return@drawBehind
        val w = size.width
        val r = max(w, 1f) * spread
        val shown = colors.take(3)
        shown.forEachIndexed { i, c ->
            val cx = w * (0.5f + (i - (shown.size - 1) / 2f) * 0.3f)
            val center = Offset(cx, centerY)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to c.copy(alpha = 0.36f * strength),
                    0.55f to c.copy(alpha = 0.12f * strength),
                    1f to Color.Transparent,
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )
        }
    }

@Composable
fun NoirCard(
    modifier: Modifier = Modifier,
    shape: Shape = NoirShapes.card(),
    color: Color = Noir.colors.raised,
    outline: Color? = Noir.colors.line,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    pressedScale: Float = 0.975f,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val clickable = onClick != null || onLongClick != null
    Column(
        modifier
            .then(if (clickable) Modifier.noirPress(interaction, pressedScale) else Modifier)
            .clip(shape)
            .background(color)
            .then(if (outline != null) Modifier.border(1.dp, outline, shape) else Modifier)
            .then(
                if (clickable) {
                    Modifier.combinedClickable(
                        interactionSource = interaction,
                        indication = noirHighlight(),
                        enabled = enabled,
                        role = Role.Button,
                        onLongClick = onLongClick,
                        onClick = onClick ?: {},
                    )
                } else {
                    Modifier
                },
            )
            .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        content = content,
    )
}

@Composable
fun NoirSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Noir.colors
    val m = Noir.motion
    val haptics = rememberNoirHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val progress by animateFloatAsState(if (checked) 1f else 0f, m.bouncy(), label = "noir-switch")
    val stretch by animateFloatAsState(if (pressed && enabled) 1f else 0f, m.snappy(), label = "noir-switch-press")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val trackOff = c.raised3
    val trackOn = c.accent
    val thumbOff = c.text2
    val thumbOn = c.onAccent
    val border = c.line2
    Box(
        modifier
            .size(width = 50.dp, height = 30.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked,
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = {
                            haptics.toggle(it)
                            onCheckedChange(it)
                        },
                    )
                } else {
                    Modifier
                },
            )
            .drawBehind {
                val p = progress
                val radius = CornerRadius(size.height / 2f)
                drawRoundRect(lerp(trackOff, trackOn, p), cornerRadius = radius)
                if (p < 1f) {
                    drawRoundRect(
                        border.copy(alpha = border.alpha * (1f - p)),
                        cornerRadius = radius,
                        style = Stroke(1.dp.toPx()),
                    )
                }
                val pad = 4.dp.toPx()
                val d = size.height - pad * 2f
                val w = d + 6.dp.toPx() * stretch
                val x = pad + (size.width - pad * 2f - w) * p
                val left = if (rtl) size.width - x - w else x
                drawRoundRect(
                    lerp(thumbOff, thumbOn, p),
                    topLeft = Offset(left, pad),
                    size = Size(w, d),
                    cornerRadius = CornerRadius(d / 2f),
                )
            },
    )
}

@Composable
fun NoirSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    stops: List<Float> = emptyList(),
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val c = Noir.colors
    val m = Noir.motion
    val haptics = rememberNoirHaptics()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val latest by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    var dragging by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (dragging) 1f else 0f, m.bouncy(), label = "noir-slider-thumb")
    fun snap(v: Float): Float {
        val clamped = v.coerceIn(valueRange.start, valueRange.endInclusive)
        return if (stops.isEmpty()) clamped else stops.minByOrNull { abs(it - clamped) } ?: clamped
    }
    fun emit(v: Float) {
        val next = snap(v)
        if (next != latest) {
            if (stops.isNotEmpty()) haptics.tick()
            change(next)
        }
    }
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val shown by animateFloatAsState(fraction, if (dragging) m.snappy() else m.settle(), label = "noir-slider-value")
    Box(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps = max(0, stops.size - 2))
                if (enabled) {
                    setProgress { target ->
                        emit(target)
                        true
                    }
                }
            }
            .pointerInput(enabled, rtl, valueRange, stops) {
                if (!enabled) return@pointerInput
                val inset = 12.dp.toPx()
                fun valueAt(x: Float): Float {
                    val f = ((x - inset) / (size.width - inset * 2f).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    return valueRange.start + span * (if (rtl) 1f - f else f)
                }
                detectTapGestures(onTap = { p ->
                    emit(valueAt(p.x))
                    finished?.invoke()
                })
            }
            .pointerInput(enabled, rtl, valueRange, stops) {
                if (!enabled) return@pointerInput
                val inset = 12.dp.toPx()
                fun valueAt(x: Float): Float {
                    val f = ((x - inset) / (size.width - inset * 2f).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    return valueRange.start + span * (if (rtl) 1f - f else f)
                }
                detectHorizontalDragGestures(
                    onDragStart = { p ->
                        dragging = true
                        emit(valueAt(p.x))
                    },
                    onDragEnd = {
                        dragging = false
                        finished?.invoke()
                    },
                    onDragCancel = { dragging = false },
                ) { p, _ ->
                    p.consume()
                    emit(valueAt(p.position.x))
                }
            }
            .drawBehind {
                val inset = 12.dp.toPx()
                val trackH = 6.dp.toPx()
                val cy = size.height / 2f
                val width = size.width - inset * 2f
                val f = if (rtl) 1f - shown else shown
                val thumbX = inset + width * f
                drawRoundRect(
                    c.raised3,
                    topLeft = Offset(inset, cy - trackH / 2f),
                    size = Size(width, trackH),
                    cornerRadius = CornerRadius(trackH / 2f),
                )
                val startX = if (rtl) thumbX else inset
                val endX = if (rtl) inset + width else thumbX
                drawRoundRect(
                    c.accent,
                    topLeft = Offset(startX, cy - trackH / 2f),
                    size = Size((endX - startX).coerceAtLeast(0f), trackH),
                    cornerRadius = CornerRadius(trackH / 2f),
                )
                stops.forEach { stop ->
                    val sf = ((stop - valueRange.start) / span).coerceIn(0f, 1f)
                    val sx = inset + width * (if (rtl) 1f - sf else sf)
                    val passed = if (rtl) sx >= thumbX else sx <= thumbX
                    drawCircle(
                        if (passed) c.onAccent.copy(alpha = 0.55f) else c.text3,
                        radius = 1.6.dp.toPx(),
                        center = Offset(sx, cy),
                    )
                }
                val r = (11.dp.toPx()) * (1f + 0.18f * grow)
                drawCircle(Color.Black.copy(alpha = 0.35f), radius = r + 2.dp.toPx(), center = Offset(thumbX, cy + 1.dp.toPx()))
                drawCircle(c.chalk, radius = r, center = Offset(thumbX, cy))
            },
    )
}

@Composable
fun NoirChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    enabled: Boolean = true,
    leading: ImageVector? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val c = Noir.colors
    val m = Noir.motion
    val interaction = remember { MutableInteractionSource() }
    val fill by animateFloatAsState(if (selected) 1f else 0f, m.settle(), label = "noir-chip")
    val bg = lerp(c.raised, c.chalk, fill)
    val fg = lerp(c.text, c.onChalk, fill)
    Row(
        modifier
            .noirPress(interaction, 0.94f)
            .height(38.dp)
            .clip(NoirShapes.pill)
            .background(bg)
            .border(1.dp, c.line.copy(alpha = 1f - fill), NoirShapes.pill)
            .combinedClickable(
                interactionSource = interaction,
                indication = noirHighlight(),
                enabled = enabled,
                role = Role.Tab,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        }
        Text(label, style = NoirType.label(14.sp), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        if (count != null) {
            Text(count.toString(), style = NoirType.mono(12.sp), color = fg.copy(alpha = 0.6f), maxLines = 1)
        }
    }
}

@Composable
fun <T> NoirSegmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return
    val c = Noir.colors
    val m = Noir.motion
    val haptics = rememberNoirHaptics()
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(NoirShapes.pill)
            .background(c.raised2)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .padding(4.dp),
    ) {
        val segment = maxWidth / options.size
        val slot by animateFloatAsState(index.toFloat(), m.bouncy(), label = "noir-segment")
        Box(
            Modifier
                .offset { IntOffset((segment.toPx() * slot).roundToInt(), 0) }
                .width(segment)
                .fillMaxHeight()
                .clip(NoirShapes.pill)
                .background(c.chalk),
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            options.forEachIndexed { i, (value, label) ->
                val on = i == index
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(NoirShapes.pill)
                        .selectable(
                            selected = on,
                            enabled = enabled,
                            role = Role.Tab,
                            interactionSource = null,
                            indication = null,
                            onClick = {
                                if (!on) haptics.tick()
                                onSelect(value)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val tone by animateFloatAsState(if (on) 1f else 0f, m.settle(), label = "noir-segment-label")
                    Text(
                        label,
                        style = NoirType.label(13.sp),
                        color = lerp(c.text2, c.onChalk, tone),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
        }
    }
}

enum class NoirButtonKind { Primary, Accent, Secondary, Ghost, Danger }

@Composable
fun NoirButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: NoirButtonKind = NoirButtonKind.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    height: Dp = 52.dp,
    onLongClick: (() -> Unit)? = null,
) {
    val c = Noir.colors
    val (bg, fg) = when (kind) {
        NoirButtonKind.Primary -> c.chalk to c.onChalk
        NoirButtonKind.Accent -> c.accent to c.onAccent
        NoirButtonKind.Secondary -> c.raised2 to c.text
        NoirButtonKind.Ghost -> Color.Transparent to c.text
        NoirButtonKind.Danger -> c.bad.copy(alpha = 0.14f) to c.bad
    }
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .noirPress(interaction, 0.96f)
            .height(height)
            .clip(NoirShapes.pill)
            .background(bg)
            .then(if (kind == NoirButtonKind.Ghost) Modifier.border(1.dp, c.line2, NoirShapes.pill) else Modifier)
            .combinedClickable(
                interactionSource = interaction,
                indication = noirHighlight(if (kind == NoirButtonKind.Primary || kind == NoirButtonKind.Accent) Color.Black.copy(alpha = 0.1f) else c.text.copy(alpha = 0.07f)),
                enabled = enabled && !busy,
                role = Role.Button,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
    ) {
        if (busy) {
            NoirSpinner(size = 18.dp, color = fg)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        }
        Text(text, style = NoirType.label(16.sp, FontWeight.Bold), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun NoirIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    tint: Color = Noir.colors.text,
    container: Color = Noir.colors.raised,
    outline: Color? = Noir.colors.line,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    NoirIconButtonImpl(rememberVectorPainter(icon), label, onClick, modifier, size, iconSize, tint, container, outline, enabled, onLongClick)
}

@Composable
fun NoirIconButton(
    res: DrawableResource,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    tint: Color = Noir.colors.text,
    container: Color = Noir.colors.raised,
    outline: Color? = Noir.colors.line,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    NoirIconButtonImpl(painterResource(res), label, onClick, modifier, size, iconSize, tint, container, outline, enabled, onLongClick)
}

@Composable
private fun NoirIconButtonImpl(
    painter: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    size: Dp,
    iconSize: Dp,
    tint: Color,
    container: Color,
    outline: Color?,
    enabled: Boolean,
    onLongClick: (() -> Unit)?,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .noirPress(interaction, 0.9f)
            .size(size)
            .clip(NoirShapes.pill)
            .background(container)
            .then(if (outline != null) Modifier.border(1.dp, outline, NoirShapes.pill) else Modifier)
            .combinedClickable(
                interactionSource = interaction,
                indication = noirHighlight(),
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painter, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun NoirEyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Noir.colors.text2,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            NoirType.caps(text),
            style = NoirType.eyebrow(),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}

@Composable
fun NoirTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Noir.colors
    val back = LocalPageBack.current
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 6.dp, bottom = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (back != null) {
                NoirIconButton(
                    icon = GlassIcons.ChevronLeft,
                    label = org.jetbrains.compose.resources.stringResource(Res.string.action_back),
                    onClick = back,
                    modifier = Modifier.offset(x = (-6).dp),
                    size = 42.dp,
                    iconSize = 18.dp,
                )
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        Text(
            title,
            style = NoirType.hero(40.sp),
            color = c.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp, end = 6.dp),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = NoirType.body(14.sp),
                color = c.text2,
                modifier = Modifier.padding(top = 6.dp, end = 6.dp),
            )
        }
    }
}

@Composable
fun NoirPage(
    title: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    scrollState: ScrollState = rememberScrollState(),
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .appVerticalScroll(scrollState, contentPadding)
            .padding(contentPadding)
            .padding(bottom = 28.dp),
    ) {
        NoirTopBar(title = title, subtitle = subtitle, actions = actions)
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun NoirSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    clearLabel: String = "",
) {
    val c = Noir.colors
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = NoirType.body(15.sp).copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(NoirShapes.pill)
                    .background(c.raised)
                    .border(1.dp, c.line, NoirShapes.pill)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(GlassIcons.Search, contentDescription = null, tint = c.text3, modifier = Modifier.size(17.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = NoirType.body(15.sp), color = c.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
                if (value.isNotEmpty()) {
                    NoirIconButton(
                        icon = GlassIcons.ClearFill,
                        label = clearLabel,
                        onClick = { onValueChange("") },
                        size = 36.dp,
                        iconSize = 16.dp,
                        tint = c.text3,
                        container = Color.Transparent,
                        outline = null,
                    )
                }
            }
        },
    )
}

@Composable
fun NoirSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Noir.colors
    val top = Noir.corner + 8.dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
        shape = RoundedCornerShape(topStart = top, topEnd = top),
        containerColor = c.sheet,
        contentColor = c.text,
        scrimColor = c.scrim,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(NoirShapes.pill)
                    .background(c.line2),
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (scrollable) Modifier.appVerticalScroll(rememberScrollState()) else Modifier)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
        ) {
            if (title != null) {
                Text(
                    title,
                    style = NoirType.title(24.sp),
                    color = c.text,
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 12.dp),
                )
            }
            content()
        }
    }
}

@Composable
fun NoirMenuItem(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    checked: Boolean = false,
) {
    val c = Noir.colors
    val tone = if (destructive) c.bad else c.text
    Row(
        Modifier
            .fillMaxWidth()
            .widthIn(min = 232.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noirHighlight(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (destructive) c.bad else c.text2, modifier = Modifier.size(18.dp))
        } else {
            Spacer(Modifier.size(18.dp))
        }
        Text(text, style = NoirType.body(15.sp, FontWeight.Medium), color = tone, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (checked) {
            Icon(GlassIcons.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
fun NoirHairline(modifier: Modifier = Modifier, color: Color = Noir.colors.line) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
fun NoirBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Noir.colors.text2,
    container: Color = Noir.colors.raised2,
) {
    Text(
        text,
        style = NoirType.caption(11.sp, FontWeight.SemiBold),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(NoirShapes.pill)
            .background(container)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
fun NoirSpinner(size: Dp = 20.dp, color: Color = Noir.colors.text, stroke: Dp = 2.dp) {
    val transition = rememberInfiniteTransition(label = "noir-spinner")
    val turn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "noir-spinner-turn",
    )
    Canvas(Modifier.size(size)) {
        val w = stroke.toPx()
        drawArc(
            color = color.copy(alpha = 0.18f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(w / 2f, w / 2f),
            size = Size(this.size.width - w, this.size.height - w),
            style = Stroke(w),
        )
        drawArc(
            color = color,
            startAngle = turn - 90f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(w / 2f, w / 2f),
            size = Size(this.size.width - w, this.size.height - w),
            style = Stroke(w, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun NoirDot(color: Color, pulsing: Boolean, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    val animate = pulsing && Noir.motion.animate
    val halo = if (animate) {
        val transition = rememberInfiniteTransition(label = "noir-dot")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(Noir.motion.ms(1400)), RepeatMode.Restart),
            label = "noir-dot-halo",
        )
    } else {
        null
    }
    val dot = size
    Canvas(modifier.size(dot * 2.6f)) {
        val r = dot.toPx() / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val h = halo?.value
        if (h != null) {
            drawCircle(color.copy(alpha = 0.45f * (1f - h)), radius = r * (1f + 1.6f * h), center = center)
        }
        drawCircle(color, radius = r, center = center)
    }
}

@Composable
fun NoirOdometer(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Noir.colors.text,
) {
    val look = LocalNoirLook.current
    val joined = text.any { !it.isDigit() && !it.isWhitespace() && it.code > 0x7F }
    if (!look.prefs.rollingNumbers || look.motion.reduced || joined) {
        Text(text, style = style, color = color, maxLines = 1, modifier = modifier)
        return
    }
    val motion = look.motion
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
        modifier
            .clipToBounds()
            .clearAndSetSemantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val n = text.length
        text.forEachIndexed { i, ch ->
            key(n - i) {
                if (ch.isDigit()) {
                    AnimatedContent(
                        targetState = ch,
                        transitionSpec = {
                            val up = targetState > initialState
                            val slide = motion.spring(0.82f, 520f, IntOffset.VisibilityThreshold)
                            val enter = slideInVertically(slide) { h -> if (up) h else -h } + fadeIn(motion.tween(140))
                            val exit = slideOutVertically(slide) { h -> if (up) -h else h } + fadeOut(motion.tween(110))
                            (enter togetherWith exit).using(SizeTransform(clip = true))
                        },
                        label = "noir-digit",
                    ) { d ->
                        Text(d.toString(), style = style, color = color, maxLines = 1)
                    }
                } else {
                    Text(ch.toString(), style = style, color = color, maxLines = 1)
                }
            }
        }
    }
    }
}

@Composable
fun NoirFlag(
    countryCode: String?,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    fallback: String? = null,
) {
    BentoFlag(
        countryCode = countryCode,
        modifier = modifier,
        size = size,
        corner = size / 2,
        fallback = fallback,
        container = Noir.colors.raised3,
        content = Noir.colors.text2,
    )
}

@Composable
internal fun NoirServerFlag(flag: ServerFlag, size: Dp) {
    Crossfade(flag.country, animationSpec = Noir.motion.tween(260), label = "noir-server-flag") { code ->
        if (code != null) {
            NoirFlag(code, size = size)
        } else {
            Box(
                Modifier.size(size).clip(CircleShape).background(Noir.colors.raised2),
                contentAlignment = Alignment.Center,
            ) {
                NoirSpinner(size = size * 0.42f, color = Noir.colors.text2)
            }
        }
    }
}

private val flagColorCache = HashMap<String, List<Color>>()

@Composable
fun rememberFlagColors(countryCode: String?): List<Color> {
    val code = countryCode?.trim()?.lowercase()?.takeIf { it.length == 2 && it.all { ch -> ch in 'a'..'z' } }
    var colors by remember(code) { mutableStateOf<List<Color>>(code?.let { flagColorCache[it] } ?: emptyList()) }
    LaunchedEffect(code) {
        if (code == null) {
            colors = emptyList()
            return@LaunchedEffect
        }
        flagColorCache[code]?.let {
            colors = it
            return@LaunchedEffect
        }
        val parsed = runCatching { flagColorsOf(Res.readBytes("files/flags/$code.svg").decodeToString()) }.getOrDefault(emptyList())
        flagColorCache[code] = parsed
        colors = parsed
    }
    return colors
}

private val svgColor = Regex("""(?:fill|stop-color)\s*[=:]\s*["']?\s*(#[0-9a-fA-F]{3,8}|[a-zA-Z]+)""")

private val namedColors = mapOf(
    "red" to 0xFF0000, "white" to 0xFFFFFF, "blue" to 0x0000FF, "green" to 0x008000, "yellow" to 0xFFFF00,
    "black" to 0x000000, "orange" to 0xFFA500, "navy" to 0x000080, "gold" to 0xFFD700, "maroon" to 0x800000,
    "purple" to 0x800080, "crimson" to 0xDC143C, "gray" to 0x808080, "grey" to 0x808080, "silver" to 0xC0C0C0,
    "lime" to 0x00FF00, "aqua" to 0x00FFFF, "teal" to 0x008080, "olive" to 0x808000, "fuchsia" to 0xFF00FF,
)

internal fun flagColorsOf(svg: String): List<Color> {
    class Bucket(val rgb: Int, var count: Int)
    val buckets = LinkedHashMap<Int, Bucket>()
    svgColor.findAll(svg).forEach { m ->
        val raw = m.groupValues[1]
        val rgb = when {
            raw.startsWith("#") -> {
                val hex = raw.substring(1)
                when (hex.length) {
                    3, 4 -> hex.take(3).map { "$it$it" }.joinToString("").toIntOrNull(16)
                    6, 8 -> hex.take(6).toIntOrNull(16)
                    else -> null
                }
            }
            else -> namedColors[raw.lowercase()]
        } ?: return@forEach
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val key = ((r / 28) shl 16) or ((g / 28) shl 8) or (b / 28)
        val bucket = buckets.getOrPut(key) { Bucket(rgb, 0) }
        bucket.count++
    }
    return buckets.values
        .mapNotNull { bucket ->
            val r = ((bucket.rgb shr 16) and 0xFF) / 255f
            val g = ((bucket.rgb shr 8) and 0xFF) / 255f
            val b = (bucket.rgb and 0xFF) / 255f
            val hi = max(r, max(g, b))
            val lo = min(r, min(g, b))
            if (hi < 0.16f) return@mapNotNull null
            val saturation = if (hi <= 0f) 0f else (hi - lo) / hi
            Triple(bucket, saturation, bucket.count * (0.25f + saturation))
        }
        .sortedByDescending { it.third }
        .take(3)
        .map { (bucket, _, _) -> Color(0xFF000000.toInt() or bucket.rgb) }
}

fun noirPingLevel(ms: Int?): Int = when {
    ms == null -> -1
    ms < 0 -> 0
    ms <= 180 -> 4
    ms <= 350 -> 3
    ms <= 700 -> 2
    else -> 1
}

@Composable
@ReadOnlyComposable
fun noirPingColor(ms: Int?): Color {
    val c = Noir.colors
    return when (noirPingLevel(ms)) {
        -1 -> c.text3
        4, 3 -> c.good
        2 -> c.warn
        else -> c.bad
    }
}

@Composable
fun NoirSignal(pingMs: Int?, modifier: Modifier = Modifier, height: Dp = 14.dp) {
    val c = Noir.colors
    val level = noirPingLevel(pingMs)
    val tone = noirPingColor(pingMs)
    val shown by animateFloatAsState(level.coerceAtLeast(0).toFloat(), Noir.motion.settle(), label = "noir-signal")
    val empty = c.line2
    Canvas(modifier.size(width = 19.dp, height = height)) {
        val bar = 3.dp.toPx()
        val gap = 2.dp.toPx()
        for (i in 0 until 4) {
            val h = this.size.height * (0.4f + 0.2f * i)
            val x = i * (bar + gap)
            val fill = (shown - i).coerceIn(0f, 1f)
            val color = if (level == 0) c.bad.copy(alpha = 0.55f) else lerp(empty, tone, fill)
            drawRoundRect(
                color,
                topLeft = Offset(x, this.size.height - h),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2f),
            )
        }
    }
}

@Composable
internal fun noirFitSize(text: String, style: TextStyle, maxWidthPx: Float): TextUnit {
    val measurer = rememberTextMeasurer()
    return remember(text, style, maxWidthPx) {
        if (text.isEmpty() || maxWidthPx <= 0f) return@remember style.fontSize
        val width = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        if (width <= maxWidthPx) style.fontSize else (style.fontSize.value * maxWidthPx / width * 0.97f).sp
    }
}
