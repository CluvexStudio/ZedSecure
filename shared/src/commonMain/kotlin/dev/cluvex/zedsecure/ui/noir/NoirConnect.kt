package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.domain.model.NoirConnect
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.action_cancel
import dev.cluvex.zedsecure.shared.resources.action_connect
import dev.cluvex.zedsecure.shared.resources.action_disconnect
import dev.cluvex.zedsecure.shared.resources.action_retry
import dev.cluvex.zedsecure.shared.resources.bento_slide_on
import dev.cluvex.zedsecure.shared.resources.bento_slide_retry
import dev.cluvex.zedsecure.shared.resources.bento_tap_cancel
import dev.cluvex.zedsecure.shared.resources.noir_home_tap_disconnect
import dev.cluvex.zedsecure.shared.resources.state_connected
import dev.cluvex.zedsecure.shared.resources.state_connecting
import dev.cluvex.zedsecure.shared.resources.state_disconnecting
import dev.cluvex.zedsecure.shared.resources.state_error
import dev.cluvex.zedsecure.shared.resources.state_idle
import dev.cluvex.zedsecure.shared.resources.state_reconnecting
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private val PillHeight = 64.dp
private val RingSize = 148.dp
private val RingInner = 116.dp
private val RingLabel = 26.dp
private val RingGap = 12.dp
private val SlideKnob = 52.dp
private val SlideInset = 6.dp
private val SlideCaption = 16.dp
private val SlideGap = 8.dp
private const val SlideThreshold = 0.82f
private val ShrinkEase = CubicBezierEasing(0.5f, 0f, 0.3f, 1f)
private val FillEase = CubicBezierEasing(0.3f, 0f, 0.2f, 1f)

internal object NoirConnectMetrics {
    fun height(kind: NoirConnect): Dp = when (kind) {
        NoirConnect.Pill -> PillHeight
        NoirConnect.Ring -> RingSize + RingGap + RingLabel
        NoirConnect.Slide -> PillHeight + SlideGap + SlideCaption
    }
}

private class NoirConnectPhase(state: ConnectionState) {
    val on = state == ConnectionState.Connected
    val busy = state == ConnectionState.Connecting || state == ConnectionState.Reconnecting
    val locked = state == ConnectionState.Disconnecting
    val idle = !on && !busy && !locked
    val error = state == ConnectionState.Error
}

@Composable
private fun statusText(state: ConnectionState): String = stringResource(
    when (state) {
        ConnectionState.Idle -> Res.string.state_idle
        ConnectionState.Connecting -> Res.string.state_connecting
        ConnectionState.Connected -> Res.string.state_connected
        ConnectionState.Reconnecting -> Res.string.state_reconnecting
        ConnectionState.Disconnecting -> Res.string.state_disconnecting
        ConnectionState.Error -> Res.string.state_error
    },
)

@Composable
private fun actionText(phase: NoirConnectPhase): String = stringResource(
    when {
        phase.on -> Res.string.action_disconnect
        phase.busy -> Res.string.action_cancel
        phase.error -> Res.string.action_retry
        else -> Res.string.action_connect
    },
)

@Composable
internal fun NoirConnectControl(
    state: ConnectionState,
    elapsedSeconds: Int,
    onToggle: () -> Unit,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    when (Noir.prefs.connect) {
        NoirConnect.Pill -> PillControl(state, elapsedSeconds, onToggle, animate, modifier)
        NoirConnect.Ring -> RingControl(state, elapsedSeconds, onToggle, animate, modifier)
        NoirConnect.Slide -> SlideControl(state, elapsedSeconds, onToggle, animate, modifier)
    }
}

@Composable
private fun BusyMark(animate: Boolean, color: Color, size: Dp, stroke: Dp) {
    if (animate && Noir.motion.animate) {
        NoirSpinner(size = size, color = color, stroke = stroke)
        return
    }
    Canvas(Modifier.size(size)) {
        val w = stroke.toPx()
        val box = Size(this.size.width - w, this.size.height - w)
        drawArc(color.copy(alpha = 0.18f), 0f, 360f, false, Offset(w / 2f, w / 2f), box, style = Stroke(w))
        drawArc(color, -90f, 100f, false, Offset(w / 2f, w / 2f), box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

@Composable
private fun PillControl(
    state: ConnectionState,
    elapsedSeconds: Int,
    onToggle: () -> Unit,
    animate: Boolean,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val motion = look.motion
    val haptics = rememberNoirHaptics()
    val phase = NoirConnectPhase(state)
    val action = actionText(phase)
    val status = statusText(state)
    val idleLabel = stringResource(if (phase.error) Res.string.action_retry else Res.string.action_connect)
    val onLabel = stringResource(Res.string.state_connected)
    val interaction = remember { MutableInteractionSource() }
    val shrunk = phase.busy || phase.locked
    BoxWithConstraints(modifier.fillMaxWidth().height(PillHeight), contentAlignment = Alignment.Center) {
        val full = maxWidth
        val width by animateDpAsState(
            targetValue = if (shrunk) PillHeight else full,
            animationSpec = if (shrunk) {
                motion.tween<Dp>(420, ShrinkEase)
            } else {
                motion.spring(0.62f, 260f, Dp.VisibilityThreshold)
            },
            label = "noir-pill-width",
        )
        val bg by animateColorAsState(if (phase.on) c.accent else c.chalk, motion.tween(500), label = "noir-pill-bg")
        val fg by animateColorAsState(if (phase.on) c.onAccent else c.onChalk, motion.tween(500), label = "noir-pill-fg")
        val idleShown = animateFloatAsState(
            if (phase.idle) 1f else 0f,
            motion.tween(if (phase.idle) 300 else 140, delay = if (phase.idle) 260 else 0),
            label = "noir-pill-idle",
        )
        val onShown = animateFloatAsState(
            if (phase.on) 1f else 0f,
            motion.tween(if (phase.on) 320 else 140, delay = if (phase.on) 300 else 0),
            label = "noir-pill-on",
        )
        val busyShown = animateFloatAsState(
            if (shrunk) 1f else 0f,
            motion.tween(if (shrunk) 220 else 120, delay = if (shrunk) 200 else 0),
            label = "noir-pill-busy",
        )
        Box(
            Modifier
                .width(width)
                .height(PillHeight)
                .noirPress(interaction, 0.97f)
                .clip(NoirShapes.pill)
                .background(bg)
                .clickable(
                    interactionSource = interaction,
                    indication = noirHighlight(Color.Black.copy(alpha = 0.1f)),
                    enabled = !phase.locked,
                    onClickLabel = action,
                    role = Role.Button,
                    onClick = {
                        haptics.toggle(phase.idle)
                        onToggle()
                    },
                )
                .semantics {
                    contentDescription = action
                    stateDescription = status
                },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier
                    .requiredWidth(full)
                    .graphicsLayer { alpha = idleShown.value }
                    .clearAndSetSemantics { },
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(GlassIcons.Power, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
                Text(idleLabel, style = NoirType.headline(17.sp), color = fg, maxLines = 1)
            }
            Row(
                Modifier
                    .requiredWidth(full)
                    .graphicsLayer { alpha = onShown.value }
                    .clearAndSetSemantics { }
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(fg))
                Spacer(Modifier.width(10.dp))
                Text(
                    onLabel,
                    style = NoirType.headline(17.sp),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                NoirOdometer(
                    text = NoirHomeFormat.elapsed(if (phase.on) elapsedSeconds else 0),
                    style = NoirType.mono(20.sp, FontWeight.SemiBold),
                    color = fg,
                )
            }
            if (shrunk || busyShown.value > 0.01f) {
                Box(Modifier.graphicsLayer { alpha = busyShown.value }.clearAndSetSemantics { }) {
                    BusyMark(animate, fg, 40.dp, 2.6.dp)
                }
            }
        }
    }
}

@Composable
private fun RingControl(
    state: ConnectionState,
    elapsedSeconds: Int,
    onToggle: () -> Unit,
    animate: Boolean,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val motion = look.motion
    val haptics = rememberNoirHaptics()
    val phase = NoirConnectPhase(state)
    val action = actionText(phase)
    val status = statusText(state)
    val interaction = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (phase.on) c.accent else c.raised2, motion.tween(500), label = "noir-ring-fill")
    val tint by animateColorAsState(
        when {
            phase.on -> c.onAccent
            phase.busy || phase.locked -> c.text2
            phase.error -> c.bad
            else -> c.text
        },
        motion.tween(400),
        label = "noir-ring-tint",
    )
    val progress = animateFloatAsState(if (phase.on) 1f else 0f, motion.tween(900, FillEase), label = "noir-ring-progress")
    val track = c.line2
    val accent = c.accent
    val spinTone = c.text
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RingGap),
    ) {
        Box(
            Modifier
                .size(RingSize)
                .noirPress(interaction, 0.94f)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = noirHighlight(),
                    enabled = !phase.locked,
                    onClickLabel = action,
                    role = Role.Button,
                    onClick = {
                        haptics.toggle(phase.idle)
                        onToggle()
                    },
                )
                .semantics {
                    contentDescription = action
                    stateDescription = status
                },
            contentAlignment = Alignment.Center,
        ) {
            val spinning = (phase.busy || phase.locked) && animate && motion.animate
            val turn = if (spinning) {
                rememberInfiniteTransition(label = "noir-ring-spin").animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(motion.ms(1100), easing = LinearEasing), RepeatMode.Restart),
                    label = "noir-ring-turn",
                )
            } else {
                null
            }
            val showArc = phase.busy || phase.locked
            Canvas(Modifier.size(RingSize)) {
                val stroke = 3.dp.toPx()
                val inset = stroke / 2f + 1.dp.toPx()
                val box = Size(size.width - inset * 2f, size.height - inset * 2f)
                val origin = Offset(inset, inset)
                drawArc(track, 0f, 360f, false, origin, box, style = Stroke(stroke))
                val p = progress.value
                if (p > 0f) {
                    drawArc(accent, -90f, 360f * p, false, origin, box, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                if (showArc) {
                    val start = (turn?.value ?: 0f) - 90f
                    drawArc(spinTone, start, 110f, false, origin, box, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
            Box(
                Modifier.size(RingInner).clip(CircleShape).background(fill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(GlassIcons.Power, contentDescription = null, tint = tint, modifier = Modifier.size(38.dp))
            }
        }
        Row(
            Modifier.height(RingLabel).clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val label = when {
                phase.on || phase.busy || phase.locked || phase.error -> status
                else -> stringResource(Res.string.action_connect)
            }
            Text(
                label,
                style = NoirType.headline(16.sp),
                color = when {
                    phase.on -> c.text
                    phase.error -> c.bad
                    else -> c.text2
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (phase.on) {
                NoirOdometer(
                    text = NoirHomeFormat.elapsed(elapsedSeconds),
                    style = NoirType.mono(16.sp, FontWeight.Medium),
                    color = c.text,
                )
            }
        }
    }
}

@Composable
private fun SlideControl(
    state: ConnectionState,
    elapsedSeconds: Int,
    onToggle: () -> Unit,
    animate: Boolean,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val motion = look.motion
    val haptics = rememberNoirHaptics()
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val phase = NoirConnectPhase(state)
    val pinned = phase.on || phase.busy
    val rest = if (pinned) 1f else 0f
    val action = actionText(phase)
    val status = statusText(state)
    val hint = stringResource(
        when {
            phase.locked -> Res.string.state_disconnecting
            phase.error -> Res.string.bento_slide_retry
            else -> Res.string.bento_slide_on
        },
    )
    val pinnedLabel = if (phase.on) stringResource(Res.string.state_connected) else status
    val caption = when {
        phase.on -> stringResource(Res.string.noir_home_tap_disconnect)
        phase.busy -> stringResource(Res.string.bento_tap_cancel)
        else -> ""
    }

    var position by remember { mutableFloatStateOf(rest) }
    var dragging by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }
    var settle by remember { mutableStateOf<Job?>(null) }

    fun settleTo(target: Float) {
        settle?.cancel()
        settle = scope.launch {
            animate(position, target, animationSpec = motion.spring(0.72f, 380f)) { v, _ -> position = v }
        }
    }

    LaunchedEffect(rest) { if (!dragging) settleTo(rest) }

    val onShown = animateFloatAsState(if (phase.on) 1f else 0f, motion.tween(500), label = "noir-slide-on")
    val pinnedShown = animateFloatAsState(
        if (pinned) 1f else 0f,
        motion.tween(if (pinned) 320 else 140, delay = if (pinned) 180 else 0),
        label = "noir-slide-pinned",
    )
    val labelTone by animateColorAsState(if (phase.on) c.onAccent else c.text, motion.tween(500), label = "noir-slide-tone")
    val shimmer = if (animate && motion.animate && (phase.idle || phase.error)) {
        rememberInfiniteTransition(label = "noir-slide-shimmer").animateFloat(
            initialValue = -0.3f,
            targetValue = 1.3f,
            animationSpec = infiniteRepeatable(tween(motion.ms(2400), easing = LinearEasing), RepeatMode.Restart),
            label = "noir-slide-sweep",
        )
    } else {
        null
    }
    val tap = rememberUpdatedState {
        when {
            phase.locked -> Unit
            pinned -> {
                haptics.toggle(false)
                onToggle()
            }
            else -> {
                haptics.tick()
                settle?.cancel()
                settle = scope.launch {
                    animate(position, 0.14f, animationSpec = motion.tween(140)) { v, _ -> position = v }
                    animate(position, 0f, animationSpec = motion.spring(0.45f, 380f)) { v, _ -> position = v }
                }
            }
        }
    }
    val accent = c.accent
    val chalk = c.chalk
    val textTone = c.text2

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SlideGap)) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(PillHeight)
                .clip(NoirShapes.pill)
                .background(c.raised2)
                .border(1.dp, c.line, NoirShapes.pill)
                .clearAndSetSemantics {
                    role = Role.Button
                    contentDescription = action
                    stateDescription = status
                    onClick(label = action) {
                        if (!phase.locked) onToggle()
                        true
                    }
                },
        ) {
            val density = LocalDensity.current
            val insetPx = with(density) { SlideInset.toPx() }
            val knobPx = with(density) { SlideKnob.toPx() }
            val range = with(density) { (maxWidth - SlideKnob - SlideInset * 2).toPx() }.coerceAtLeast(1f)
            val draggable = rememberDraggableState { delta ->
                if (phase.busy || phase.locked) return@rememberDraggableState
                position = (position + delta / range).coerceIn(0f, 1f)
                val nowArmed = if (pinned) position < 1f - SlideThreshold else position > SlideThreshold
                if (nowArmed != armed) {
                    armed = nowArmed
                    if (nowArmed) haptics.tick()
                }
            }
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val p = position
                        val on = onShown.value
                        val reach = (insetPx * 2f + knobPx + p * range).coerceAtMost(size.width)
                        val alpha = maxOf(0.1f + 0.3f * p, on)
                        val left = if (rtl) size.width - reach else 0f
                        drawRoundRect(
                            accent.copy(alpha = alpha),
                            topLeft = Offset(left, 0f),
                            size = Size(reach, size.height),
                            cornerRadius = CornerRadius(size.height / 2f),
                        )
                    }
                    .pointerInput(Unit) { detectTapGestures(onTap = { tap.value() }) }
                    .draggable(
                        state = draggable,
                        orientation = Orientation.Horizontal,
                        enabled = !phase.busy && !phase.locked,
                        reverseDirection = rtl,
                        onDragStarted = {
                            settle?.cancel()
                            dragging = true
                            armed = false
                        },
                        onDragStopped = {
                            dragging = false
                            val crossed = if (pinned) position < 1f - SlideThreshold else position > SlideThreshold
                            armed = false
                            if (crossed) {
                                haptics.toggle(!pinned)
                                settleTo(1f - rest)
                                onToggle()
                            } else {
                                settleTo(rest)
                            }
                        },
                    ),
            ) {
                Text(
                    hint,
                    style = NoirType.label(15.sp, FontWeight.SemiBold),
                    color = textTone,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(start = SlideInset + SlideKnob + 12.dp, end = 18.dp)
                        .graphicsLayer {
                            alpha = (1f - pinnedShown.value) * (1f - position * 1.8f).coerceIn(0f, 1f)
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                        .drawWithContent {
                            drawContent()
                            val sweep = shimmer?.value ?: return@drawWithContent
                            val w = size.width
                            val x = if (rtl) w * (1f - sweep) else w * sweep
                            drawRect(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, chalk.copy(alpha = 0.95f), Color.Transparent),
                                    startX = x - w * 0.22f,
                                    endX = x + w * 0.22f,
                                ),
                                blendMode = BlendMode.SrcAtop,
                            )
                        },
                )
                Row(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = SlideInset + SlideKnob + 14.dp)
                        .graphicsLayer { alpha = pinnedShown.value },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(labelTone))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        pinnedLabel,
                        style = NoirType.headline(16.sp),
                        color = labelTone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (phase.on) {
                        NoirOdometer(
                            text = NoirHomeFormat.elapsed(elapsedSeconds),
                            style = NoirType.mono(18.sp, FontWeight.SemiBold),
                            color = labelTone,
                        )
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset((insetPx + position * range).roundToInt(), 0) }
                        .size(SlideKnob)
                        .clip(CircleShape)
                        .background(chalk),
                    contentAlignment = Alignment.Center,
                ) {
                    if (phase.busy) {
                        BusyMark(animate, c.onChalk, 26.dp, 2.4.dp)
                    } else {
                        Icon(GlassIcons.Power, contentDescription = null, tint = c.onChalk, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        Text(
            caption,
            style = NoirType.caption(12.sp),
            color = c.text3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .height(SlideCaption)
                .padding(horizontal = 22.dp)
                .clearAndSetSemantics { },
        )
    }
}
