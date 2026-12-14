package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.isRenderEffectSupported
import com.kyant.backdrop.shadow.Shadow
import dev.cluvex.zedsecure.data.net.NetworkInfo
import dev.cluvex.zedsecure.data.net.NetworkInfoRepository
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.nav_home
import dev.cluvex.zedsecure.shared.resources.state_connected
import dev.cluvex.zedsecure.shared.resources.state_connecting
import dev.cluvex.zedsecure.shared.resources.state_disconnecting
import dev.cluvex.zedsecure.shared.resources.state_error
import dev.cluvex.zedsecure.shared.resources.state_idle
import dev.cluvex.zedsecure.shared.resources.state_reconnecting
import dev.cluvex.zedsecure.ui.connection.ConnectionUiState
import dev.cluvex.zedsecure.ui.glass.glassTabIcon
import dev.cluvex.zedsecure.ui.home.serverFlagOf
import dev.cluvex.zedsecure.ui.navigation.TopDestination
import dev.cluvex.zedsecure.ui.onboarding.TourTargets
import dev.cluvex.zedsecure.ui.onboarding.tourTarget
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max

private val DockExitEase = CubicBezierEasing(0.5f, 0f, 0.75f, 0f)

internal object NoirDockMetrics {
    val height: Dp = 64.dp
    val margin: Dp = 18.dp
    val pill: Dp = 52.dp
    val gap: Dp = 10.dp

    fun reserve(statusPill: Boolean): Dp = height + margin + 10.dp + (if (statusPill) pill + gap else 0.dp)
}

@Composable
internal fun NoirDockChrome(
    tabs: List<TopDestination>,
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
    dockVisible: Boolean,
    backdrop: Backdrop?,
    ui: StateFlow<ConnectionUiState>,
    info: StateFlow<NetworkInfo>,
    serverName: String?,
    serverCountry: String?,
    exitGeneration: Int,
    locatesExit: Boolean,
    onLocate: (String) -> Unit,
    onOpenHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = Noir.prefs
    val blurred = if (backdrop != null && prefs.blur && isRenderEffectSupported()) backdrop else null
    Box(modifier) {
        DockScrim(dockVisible, Modifier.align(Alignment.BottomCenter))
        NoirDockTopEdge(blurred, Modifier.align(Alignment.TopCenter))
        if (prefs.statusPill) {
            NoirStatusPill(
                visible = dockVisible && current != TopDestination.Home,
                ui = ui,
                info = info,
                serverName = serverName,
                serverCountry = serverCountry,
                exitGeneration = exitGeneration,
                locatesExit = locatesExit,
                onLocate = onLocate,
                backdrop = blurred,
                onClick = onOpenHome,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        NoirDock(
            tabs = tabs,
            current = current,
            onSelect = onSelect,
            visible = dockVisible,
            backdrop = blurred,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

private fun Modifier.noirDockSurface(
    backdrop: Backdrop?,
    shape: Shape,
    colors: NoirColors,
    blurStrength: Float,
): Modifier {
    val line = colors.line2
    val shade = Color.Black.copy(alpha = 0.55f)
    return if (backdrop != null) {
        val radius = (6f + 26f * blurStrength.coerceIn(0f, 1f)).dp
        val surface = colors.raised.copy(alpha = 0.76f)
        this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = { blur(radius.toPx()) },
                highlight = null,
                shadow = { Shadow(radius = 28.dp, color = shade) },
                onDrawSurface = { drawRect(surface) },
            )
            .clip(shape)
            .border(1.dp, line, shape)
    } else {
        this
            .shadow(16.dp, shape, ambientColor = shade, spotColor = shade)
            .background(colors.raised.copy(alpha = 0.97f), shape)
            .border(1.dp, line, shape)
    }
}

@Composable
private fun DockScrim(visible: Boolean, modifier: Modifier) {
    val look = LocalNoirLook.current
    val ground = look.colors.ground
    val shown = animateFloatAsState(if (visible) 1f else 0f, look.motion.tween(320), label = "noir-dock-scrim")
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier
            .fillMaxWidth()
            .height(nav + NoirDockMetrics.height + NoirDockMetrics.margin + 30.dp)
            .graphicsLayer { alpha = shown.value }
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to ground.copy(alpha = 0.6f),
                        1f to ground.copy(alpha = 0.9f),
                    ),
                )
            },
    )
}

@Composable
private fun NoirDockTopEdge(backdrop: Backdrop?, modifier: Modifier) {
    val ground = Noir.colors.ground
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    if (top <= 0.dp) return
    val height = top + 16.dp
    if (backdrop != null) {
        val fade = Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent)
        Box(
            modifier
                .fillMaxWidth()
                .height(height)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { RectangleShape },
                    effects = { blur(8.dp.toPx()) },
                    highlight = null,
                    shadow = null,
                    onDrawSurface = { drawRect(ground.copy(alpha = 0.6f)) },
                    onDrawFront = { drawRect(fade, blendMode = BlendMode.DstIn) },
                ),
        )
    } else {
        Box(
            modifier
                .fillMaxWidth()
                .height(height)
                .drawBehind {
                    drawRect(
                        Brush.verticalGradient(
                            0f to ground.copy(alpha = 0.94f),
                            0.55f to ground.copy(alpha = 0.82f),
                            1f to Color.Transparent,
                        ),
                    )
                },
        )
    }
}

@Composable
private fun dockStateLabel(state: ConnectionState): String = stringResource(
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
private fun NoirStatusPill(
    visible: Boolean,
    ui: StateFlow<ConnectionUiState>,
    info: StateFlow<NetworkInfo>,
    serverName: String?,
    serverCountry: String?,
    exitGeneration: Int,
    locatesExit: Boolean,
    onLocate: (String) -> Unit,
    backdrop: Backdrop?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val motion = look.motion
    val haptics = rememberNoirHaptics()
    val status by ui.collectAsStateWithLifecycle()
    val held by info.collectAsStateWithLifecycle()
    val state = status.state
    val live = state == ConnectionState.Connected
    val exitKey = NetworkInfoRepository.exitKey(status.sessionId, exitGeneration)
    val net = held.takeIf { live && it.exitKey == exitKey } ?: NetworkInfo()
    LaunchedEffect(visible, live, exitKey, locatesExit) {
        if (visible && live && locatesExit && held.exitKey != exitKey) onLocate(exitKey)
    }
    val busy = state == ConnectionState.Connecting ||
        state == ConnectionState.Reconnecting ||
        state == ConnectionState.Disconnecting
    val stateText = dockStateLabel(state)
    val homeLabel = stringResource(Res.string.nav_home)
    val title = net.city?.takeIf { it.isNotBlank() } ?: serverName ?: stateText
    val flag = serverFlagOf(net, serverCountry, showExit = live && locatesExit)
    val dot = when {
        live -> c.accent
        busy -> c.amber
        state == ConnectionState.Error -> c.bad
        else -> c.idle
    }
    AnimatedVisibility(
        visible = visible && (serverName != null || state.isActive),
        enter = slideInVertically(motion.spring(0.62f, 300f, IntOffset.VisibilityThreshold)) { it / 3 } +
            scaleIn(motion.spring(0.62f, 300f), initialScale = 0.9f) +
            fadeIn(motion.tween(200)),
        exit = slideOutVertically(motion.tween(300, DockExitEase)) { it / 3 } +
            scaleOut(motion.tween(300, DockExitEase), targetScale = 0.9f) +
            fadeOut(motion.tween(200, delay = 80)),
        modifier = modifier,
    ) {
        val interaction = remember { MutableInteractionSource() }
        Row(
            Modifier
                .navigationBarsPadding()
                .padding(bottom = NoirDockMetrics.margin + NoirDockMetrics.height + NoirDockMetrics.gap)
                .padding(horizontal = 56.dp)
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .height(NoirDockMetrics.pill)
                .noirPress(interaction, 0.97f)
                .noirDockSurface(backdrop, NoirShapes.pill, c, look.prefs.blurStrength)
                .clickable(
                    interactionSource = interaction,
                    indication = noirHighlight(),
                    role = Role.Button,
                    onClickLabel = homeLabel,
                    onClick = {
                        haptics.tick()
                        onClick()
                    },
                )
                .padding(start = if (flag.shown) 8.dp else 18.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (flag.shown) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    if (live) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .border(2.dp, c.accent.copy(alpha = 0.7f), CircleShape),
                        )
                    }
                    NoirServerFlag(flag, size = 30.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = NoirType.label(14.sp, FontWeight.Bold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (live) {
                    NoirOdometer(
                        text = NoirHomeFormat.elapsed(status.elapsedSeconds),
                        style = NoirType.mono(11.sp),
                        color = c.text2,
                    )
                } else {
                    Text(
                        stateText,
                        style = NoirType.caption(11.sp),
                        color = c.text2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            NoirDot(dot, pulsing = busy && motion.animate, size = 7.dp)
        }
    }
}

@Composable
private fun NoirDock(
    tabs: List<TopDestination>,
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
    visible: Boolean,
    backdrop: Backdrop?,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val prefs = look.prefs
    val motion = look.motion
    val haptics = rememberNoirHaptics()
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(motion.spring(0.72f, 320f, IntOffset.VisibilityThreshold)) { it } +
            fadeIn(motion.tween(220)),
        exit = slideOutVertically(motion.tween(300, DockExitEase)) { it } + fadeOut(motion.tween(220)),
        modifier = modifier,
    ) {
        Box(
            Modifier
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = NoirDockMetrics.margin)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(NoirDockMetrics.height)
                .noirDockSurface(backdrop, NoirShapes.pill, c, prefs.blurStrength)
                .padding(6.dp),
        ) {
            DockTabs(
                tabs = tabs,
                current = current,
                labels = prefs.dockLabels,
                onSelect = { dest ->
                    if (dest != current) haptics.tick()
                    onSelect(dest)
                },
            )
        }
    }
}

@Composable
private fun DockTabs(
    tabs: List<TopDestination>,
    current: TopDestination,
    labels: Boolean,
    onSelect: (TopDestination) -> Unit,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val motion = look.motion
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val index = tabs.indexOf(current)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val count = max(tabs.size, 1)
        val slot = constraints.maxWidth.toFloat() / count
        val start = remember { Animatable(max(index, 0) * slot) }
        val end = remember { Animatable((max(index, 0) + 1) * slot) }
        val shown = animateFloatAsState(if (index >= 0) 1f else 0f, motion.tween(220), label = "noir-dock-indicator")
        LaunchedEffect(index, slot) {
            if (index < 0) return@LaunchedEffect
            val targetStart = index * slot
            val targetEnd = targetStart + slot
            if (shown.value < 0.05f) {
                start.snapTo(targetStart)
                end.snapTo(targetEnd)
                return@LaunchedEffect
            }
            val forward = targetEnd > end.value
            val lead = if (forward) end else start
            val trail = if (forward) start else end
            val leadTarget = if (forward) targetEnd else targetStart
            val trailTarget = if (forward) targetStart else targetEnd
            coroutineScope {
                launch { lead.animateTo(leadTarget, motion.spring(0.62f, 520f)) }
                launch {
                    delay(motion.ms(70).toLong())
                    trail.animateTo(trailTarget, motion.spring(0.7f, 260f))
                }
            }
        }
        val chalk = c.chalk
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val a = shown.value
                    if (a <= 0f) return@drawBehind
                    val s = start.value
                    val e = end.value
                    val width = max(e - s, size.height)
                    val left = if (rtl) size.width - s - width else s
                    drawRoundRect(
                        chalk.copy(alpha = a),
                        topLeft = Offset(left, 0f),
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                },
        )
        Row(Modifier.fillMaxSize()) {
            tabs.forEach { dest ->
                DockItem(
                    dest = dest,
                    selected = dest == current,
                    showLabel = labels,
                    onClick = { onSelect(dest) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DockItem(
    dest: TopDestination,
    selected: Boolean,
    showLabel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val tint by animateColorAsState(
        if (selected) c.onChalk else c.text2,
        look.motion.tween(260),
        label = "noir-dock-tint",
    )
    val label = stringResource(dest.labelRes)
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxHeight()
            .tourTarget(TourTargets.nav(dest.name))
            .noirPress(interaction, 0.88f)
            .clip(NoirShapes.pill)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics {
                if (!showLabel) contentDescription = label
                this.selected = selected
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            glassTabIcon(dest),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(if (showLabel) 20.dp else 22.dp),
        )
        if (showLabel) {
            Spacer(Modifier.height(2.dp))
            Text(
                label,
                style = NoirType.caption(10.sp, FontWeight.SemiBold),
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
