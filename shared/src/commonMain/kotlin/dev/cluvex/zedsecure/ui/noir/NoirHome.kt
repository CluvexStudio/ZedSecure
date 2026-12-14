@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.core.ConnectionFault
import dev.cluvex.zedsecure.data.net.NetworkInfo
import dev.cluvex.zedsecure.domain.config.Subscription
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.domain.model.NoirBlock
import dev.cluvex.zedsecure.domain.model.NoirDensity
import dev.cluvex.zedsecure.domain.model.NoirHero
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.ui.bento.BentoActiveServer
import dev.cluvex.zedsecure.ui.bento.BentoServerPick
import dev.cluvex.zedsecure.ui.bento.bentoUpdatedAgo
import dev.cluvex.zedsecure.ui.components.NoteText
import dev.cluvex.zedsecure.ui.connection.ConnectionUiState
import dev.cluvex.zedsecure.ui.format.ltrIsolate
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import dev.cluvex.zedsecure.ui.home.ServerFlag
import dev.cluvex.zedsecure.ui.home.faultHint
import dev.cluvex.zedsecure.ui.home.faultTitle
import dev.cluvex.zedsecure.ui.home.serverFlagOf
import dev.cluvex.zedsecure.ui.onboarding.TourTargets
import dev.cluvex.zedsecure.ui.onboarding.tourTargetInPage
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import dev.cluvex.zedsecure.ui.platform.appVerticalScroll
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val SparkPoints = 32
private const val TitleTaps = 5
private const val BurstTaps = 3
private const val TapWindowMs = 1_200L
private val Gutter = 16.dp
private val HeaderHeight = 52.dp
private val ServerLineHeight = 60.dp
private val BoardSpace = 62.dp
private val MinimalHero = 140.dp
private val RiseEase = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)
private val HomeMark: Path by lazy { PathParser().parsePathString(GlassIcons.ZedMark).toPath() }

internal object NoirHomeFormat {
    private val us = java.util.Locale.US

    fun elapsed(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        return String.format(us, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
    }

    fun rate(bps: Long): Pair<String, String> = when {
        bps <= 0L -> "0" to "B/s"
        bps < 1_024L -> bps.toString() to "B/s"
        bps < 1_048_576L -> {
            val kb = bps / 1024.0
            (if (kb < 10) String.format(us, "%.1f", kb) else kb.toInt().toString()) to "KB/s"
        }
        bps < 1_073_741_824L -> String.format(us, "%.1f", bps / 1_048_576.0) to "MB/s"
        else -> String.format(us, "%.2f", bps / 1_073_741_824.0) to "GB/s"
    }

    fun bytes(b: Long): String = when {
        b <= 0L -> "0 B"
        b < 1_024L -> "$b B"
        b < 1_048_576L -> String.format(us, "%.1f KB", b / 1024.0)
        b < 1_073_741_824L -> String.format(us, "%.1f MB", b / 1_048_576.0)
        else -> String.format(us, "%.2f GB", b / 1_073_741_824.0)
    }

    fun ms(v: Int): String = "$v ms"
}

private class NoirHomeFact(
    val label: String,
    val value: String,
    val mono: Boolean = false,
    val tone: Color? = null,
    val flag: String? = null,
    val onClick: (() -> Unit)? = null,
)

private class NoirHomeTool(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun homeStateLabel(state: ConnectionState): String = stringResource(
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
private fun Modifier.rise(index: Int): Modifier {
    val motion = Noir.motion
    val progress = remember { Animatable(if (motion.animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) progress.animateTo(1f, motion.tween(680, RiseEase, delay = 40 * index))
    }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * 24.dp.toPx()
    }
}

@Composable
internal fun NoirHome(
    ui: ConnectionUiState,
    info: NetworkInfo,
    active: BentoActiveServer?,
    picks: List<BentoServerPick>,
    showLocation: Boolean,
    lockedNote: String?,
    localProxyAddress: String?,
    showConnectionInfo: Boolean,
    animate: Boolean,
    contentPadding: PaddingValues,
    onToggleConnection: () -> Unit,
    onBrowseConfigs: () -> Unit,
    onPickServer: (String) -> Unit,
    onOpenSpeedTest: (() -> Unit)?,
    onOpenMap: (() -> Unit)?,
    onRefreshInfo: () -> Unit,
    onSecretUnlocked: () -> Unit,
    onShowLogs: () -> Unit,
    onBurst: () -> Unit,
    onStatusTap: () -> Unit,
    modifier: Modifier = Modifier,
    originCode: String? = null,
    onRefreshPing: () -> Unit = {},
    onShowSites: (() -> Unit)? = null,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val prefs = look.prefs
    val motion = look.motion
    val haptics = rememberNoirHaptics()
    val state = ui.state
    val live = state == ConnectionState.Connected
    val connecting = state == ConnectionState.Connecting || state == ConnectionState.Reconnecting
    val showInfo = live && showConnectionInfo
    val scroll = rememberScrollState()
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var flashKey by remember { mutableIntStateOf(0) }
    var boardReplay by remember { mutableIntStateOf(0) }
    var titleTaps by remember { mutableIntStateOf(0) }
    var titleLast by remember { mutableLongStateOf(0L) }
    var seen by remember { mutableStateOf(state) }

    LaunchedEffect(state) {
        val before = seen
        seen = state
        if (state == ConnectionState.Connected &&
            (before == ConnectionState.Connecting || before == ConnectionState.Reconnecting)
        ) {
            haptics.confirm()
            flashKey++
        } else if (state == ConnectionState.Error && before != ConnectionState.Error) {
            haptics.reject()
        }
    }

    val down = remember { mutableStateListOf<Float>() }
    val up = remember { mutableStateListOf<Float>() }
    LaunchedEffect(ui.sessionId, live) {
        if (!live) {
            down.clear()
            up.clear()
        }
    }
    LaunchedEffect(ui.elapsedSeconds, live) {
        if (!live) return@LaunchedEffect
        down.add(ui.downloadBps.toFloat())
        up.add(ui.uploadBps.toFloat())
        while (down.size > SparkPoints) down.removeAt(0)
        while (up.size > SparkPoints) up.removeAt(0)
    }

    val exitCode = if (showInfo) info.countryCode else null
    val platform = LocalPlatform.current
    val homeCountry = remember(platform) {
        (platform.mobileNetworkCountry ?: platform.simCountry)?.trim()?.uppercase()?.takeIf { it.length == 2 }
    }
    val flagColors = rememberFlagColors(if (prefs.flagGlow) exitCode else null)
    val glowColors = flagColors.ifEmpty { listOf(c.accent) }
    val statusTitle = homeStateLabel(state)
    val boardText = when (state) {
        ConnectionState.Connected -> when {
            !showInfo -> NoirBoardText.ONLINE
            info.countryCode == null && (info.loading || info.placeLoading) -> NoirBoardText.LOCATING
            else -> NoirBoardText.exit(info.city, info.countryCode, info.country)
        }
        ConnectionState.Connecting, ConnectionState.Reconnecting -> NoirBoardText.CONNECTING
        else -> NoirBoardText.OFFLINE
    }
    val boardTone = when {
        live -> c.text
        connecting -> lerp(c.text, c.text2, 0.5f)
        state == ConnectionState.Error -> lerp(c.bad, c.text2, 0.35f)
        else -> lerp(c.text2, c.text3, 0.3f)
    }
    val place = if (showInfo) info.city?.takeIf { it.isNotBlank() } ?: info.country?.takeIf { it.isNotBlank() } else null
    val boardDescription = listOfNotNull(statusTitle, place).joinToString(", ")
    val detailsLabel = stringResource(Res.string.info_details)

    val onTitle: () -> Unit = {
        val now = currentTimeMillis()
        titleTaps = if (now - titleLast < TapWindowMs) titleTaps + 1 else 1
        titleLast = now
        if (titleTaps >= TitleTaps) {
            titleTaps = 0
            haptics.heavy()
            onSecretUnlocked()
        } else if (titleTaps > 1) {
            haptics.tick()
            if (titleTaps == BurstTaps) onBurst()
        }
    }
    val openSheet: () -> Unit = {
        haptics.tick()
        sheetOpen = true
    }
    val lifted by animateFloatAsState(if (sheetOpen) 1f else 0f, motion.spring(0.8f, 380f), label = "noir-home-lift")

    Box(modifier.fillMaxSize().background(c.ground)) {
        PageGlow(
            colors = glowColors,
            level = if (live) 1f else if (connecting) 0.45f else 0f,
            modifier = Modifier.fillMaxWidth().height(440.dp),
        )
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = contentPadding.calculateTopPadding()
            val bottom = contentPadding.calculateBottomPadding()
            val blocks = prefs.shownBlocks
            val boardFirst = blocks.firstOrNull() == NoirBlock.Board
            val fixed = top + 8.dp + HeaderHeight + 12.dp + 16.dp +
                (if (boardFirst) BoardSpace + 8.dp else 0.dp) +
                ServerLineHeight + 16.dp + NoirConnectMetrics.height(prefs.connect) + bottom + 20.dp
            val heroHeight = if (prefs.hero == NoirHero.Minimal) {
                MinimalHero
            } else {
                (maxHeight - fixed).coerceIn(168.dp, 300.dp)
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .appVerticalScroll(scroll, contentPadding)
                    .padding(top = top + 8.dp, bottom = bottom + 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .padding(horizontal = Gutter),
                ) {
                    Header(
                        onTitle = onTitle,
                        onLogs = onShowLogs,
                        onDetails = openSheet,
                        modifier = Modifier.rise(0),
                    )
                    Spacer(Modifier.height(12.dp))
                    NoirTunnelHero(
                        on = live,
                        connecting = connecting,
                        glowColors = glowColors,
                        exitCode = exitCode,
                        originCode = originCode?.takeIf { it.isNotBlank() }
                            ?: info.countryCode?.takeIf { !live && !connecting && !info.underVpn && !info.loading }
                            ?: homeCountry,
                        flashKey = flashKey,
                        animate = animate,
                        height = heroHeight,
                        clickLabel = detailsLabel,
                        onClick = openSheet,
                        modifier = Modifier
                            .rise(1)
                            .graphicsLayer {
                                val l = lifted
                                scaleX = 1f - 0.04f * l
                                scaleY = 1f - 0.04f * l
                                alpha = 1f - 0.4f * l
                            },
                    ) {
                        HeroOverlay(
                            state = state,
                            statusTitle = statusTitle,
                            info = info,
                            showInfo = showInfo,
                            minimal = prefs.hero == NoirHero.Minimal,
                            elapsedSeconds = ui.elapsedSeconds,
                            animate = animate,
                            onPing = onRefreshPing,
                        )
                    }
                    val fault = if (live) info.fault else null
                    val faultKeep = remember { arrayOfNulls<ConnectionFault>(1) }
                    if (fault != null) faultKeep[0] = fault
                    val shownFault = fault ?: faultKeep[0]
                    AnimatedVisibility(
                        visible = fault != null,
                        enter = expandVertically(motion.spring(0.8f, 380f)) + fadeIn(motion.tween(240)),
                        exit = shrinkVertically(motion.tween(220)) + fadeOut(motion.tween(160)),
                    ) {
                        Column {
                            Spacer(Modifier.height(12.dp))
                            if (shownFault != null) FaultStrip(shownFault, onShowLogs)
                        }
                    }
                    if (state == ConnectionState.Error) {
                        Spacer(Modifier.height(12.dp))
                        ErrorCard(
                            error = ui.error,
                            locked = active?.locked == true,
                            onRetry = onToggleConnection,
                            onOtherServer = onBrowseConfigs,
                            onShowLogs = onShowLogs,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    if (boardFirst) {
                        NoirBoardDisplay(
                            text = boardText,
                            tone = boardTone,
                            description = boardDescription,
                            replay = boardReplay,
                            onClick = {
                                boardReplay++
                                onStatusTap()
                            },
                            modifier = Modifier.rise(2),
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    ServerLine(
                        active = active,
                        flag = serverFlagOf(info, active?.country, showInfo).takeIf { showLocation && it.shown },
                        onClick = onBrowseConfigs,
                        modifier = Modifier.rise(3).tourTargetInPage(TourTargets.CONFIG_CARD),
                    )
                    Spacer(Modifier.height(16.dp))
                    NoirConnectControl(
                        state = state,
                        elapsedSeconds = ui.elapsedSeconds,
                        onToggle = onToggleConnection,
                        animate = animate,
                        modifier = Modifier.rise(4).tourTargetInPage(TourTargets.CORE),
                    )
                    if (localProxyAddress != null && live) {
                        Spacer(Modifier.height(12.dp))
                        ProxyChip(localProxyAddress, Modifier.align(Alignment.CenterHorizontally))
                    }
                    if (!lockedNote.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        LockedNote(lockedNote)
                    }
                    blocks.forEachIndexed { i, block ->
                        if (!(i == 0 && block == NoirBlock.Board)) {
                            val order = 5 + i
                            when (block) {
                                NoirBlock.Board -> {
                                    Spacer(Modifier.height(20.dp))
                                    NoirBoardDisplay(
                                        text = boardText,
                                        tone = boardTone,
                                        description = boardDescription,
                                        replay = boardReplay,
                                        onClick = {
                                            boardReplay++
                                            onStatusTap()
                                        },
                                        modifier = Modifier.rise(order),
                                    )
                                }
                                NoirBlock.Speed -> {
                                    Spacer(Modifier.height(20.dp))
                                    SpeedBlock(
                                        ui = ui,
                                        live = live,
                                        down = down,
                                        up = up,
                                        modifier = Modifier.rise(order).tourTargetInPage(TourTargets.TRAFFIC),
                                    )
                                }
                                NoirBlock.Quick -> {
                                    Spacer(Modifier.height(20.dp))
                                    QuickBlock(
                                        picks = picks,
                                        showLocation = showLocation,
                                        onPick = onPickServer,
                                        onBrowse = onBrowseConfigs,
                                        modifier = Modifier.rise(order),
                                    )
                                }
                                NoirBlock.Plan -> {
                                    val sub = active?.subscription?.takeIf { it.used != null || it.expireAt != null }
                                    if (sub != null) {
                                        Spacer(Modifier.height(20.dp))
                                        PlanBlock(sub, onBrowseConfigs, Modifier.rise(order))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (sheetOpen) {
            ConnectionSheet(
                ui = ui,
                info = info,
                active = active,
                showConnectionInfo = showConnectionInfo,
                localProxyAddress = localProxyAddress,
                exitText = boardText,
                exitCode = exitCode,
                statusTitle = statusTitle,
                animate = animate,
                onDismiss = { sheetOpen = false },
                onToggleConnection = onToggleConnection,
                onRefreshInfo = onRefreshInfo,
                onOpenSpeedTest = onOpenSpeedTest,
                onOpenMap = onOpenMap,
                onShowLogs = onShowLogs,
                onShowSites = onShowSites ?: onShowLogs,
            )
        }
    }
}

@Composable
private fun PageGlow(colors: List<Color>, level: Float, modifier: Modifier) {
    val look = LocalNoirLook.current
    val prefs = look.prefs
    if (!prefs.glow) return
    val shown by animateFloatAsState(level, look.motion.tween(1200), label = "noir-home-glow")
    val base = (prefs.glowStrength / 0.6f).coerceIn(0f, 1.6f) * 0.5f
    val lift = with(LocalDensity.current) { (-80).dp.toPx() }
    Box(modifier.noirGlow(colors, base * shown, centerY = lift, spread = 1.05f))
}

@Composable
private fun HomeMarkBadge(size: Dp) {
    val c = Noir.colors
    val accent = c.accent
    val ink = c.onAccent
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(accent, cornerRadius = CornerRadius(w * 0.24f))
        val s = w * 0.62f / 315f
        val dx = w / 2f - 256f * s
        val dy = h / 2f - 256f * s
        withTransform({
            translate(dx, dy)
            scale(s, s, Offset.Zero)
        }) {
            drawPath(HomeMark, ink)
        }
    }
}

@Composable
private fun Header(
    onTitle: () -> Unit,
    onLogs: () -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier,
) {
    val c = Noir.colors
    Row(modifier.fillMaxWidth().height(HeaderHeight), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier
                    .clip(NoirShapes.small())
                    .clickable(interactionSource = null, indication = null, onClick = onTitle)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeMarkBadge(30.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(Res.string.app_name),
                    style = NoirType.title(20.sp),
                    color = c.text,
                    maxLines = 1,
                )
            }
        }
        NoirIconButton(GlassIcons.Doc, stringResource(Res.string.nav_logs), onLogs, size = 40.dp, iconSize = 18.dp)
        Spacer(Modifier.width(8.dp))
        NoirIconButton(GlassIcons.Info, stringResource(Res.string.info_details), onDetails, size = 40.dp, iconSize = 18.dp)
    }
}

@Composable
private fun BoxScope.HeroOverlay(
    state: ConnectionState,
    statusTitle: String,
    info: NetworkInfo,
    showInfo: Boolean,
    minimal: Boolean,
    elapsedSeconds: Int,
    animate: Boolean,
    onPing: () -> Unit,
) {
    val c = Noir.colors
    val haptics = rememberNoirHaptics()
    val pingLabel = stringResource(Res.string.ping_test)
    val live = state == ConnectionState.Connected
    val connecting = state == ConnectionState.Connecting || state == ConnectionState.Reconnecting
    val dot = when {
        live -> c.accent
        connecting -> c.amber
        state == ConnectionState.Error -> c.bad
        else -> c.idle
    }
    Row(
        Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.weight(1f))
        val ping = info.pingMs
        if (showInfo && info.fault == null && (ping != null || info.pingLoading)) {
            HeroChip(
                onClick = {
                    haptics.tick()
                    onPing()
                },
                clickLabel = pingLabel,
            ) {
                Spacer(Modifier.width(10.dp))
                NoirSignal(ping, height = 10.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        ping != null && ping > 0 -> ltrIsolate(NoirHomeFormat.ms(ping))
                        info.pingLoading -> "…"
                        else -> "—"
                    },
                    style = NoirType.mono(11.sp),
                    color = c.text,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
        }
    }
    if (minimal) {
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NoirDot(dot, pulsing = (live || connecting) && animate, size = 8.dp)
                Text(
                    statusTitle,
                    style = NoirType.hero(30.sp),
                    color = if (live) c.text else c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (live) {
                NoirOdometer(NoirHomeFormat.elapsed(elapsedSeconds), NoirType.mono(14.sp), color = c.text2)
            }
        }
    }
}

@Composable
private fun HeroChip(onClick: (() -> Unit)? = null, clickLabel: String? = null, content: @Composable () -> Unit) {
    Row(
        Modifier
            .height(28.dp)
            .clip(NoirShapes.pill)
            .background(Color.Black.copy(alpha = 0.45f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), NoirShapes.pill)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

@Composable
private fun FaultStrip(fault: ConnectionFault, onShowLogs: () -> Unit) {
    val c = Noir.colors
    val cause = fault.cause.takeIf { it != ConnectionFault.Cause.Unknown }
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        shape = NoirShapes.row(),
        color = lerp(c.raised, c.bad, 0.1f),
        outline = c.bad.copy(alpha = 0.35f),
        onClick = onShowLogs,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(GlassIcons.Warning, contentDescription = null, tint = c.bad, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(cause?.let { faultTitle(it) } ?: Res.string.state_error),
                    style = NoirType.label(14.sp, FontWeight.Bold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(cause?.let { faultHint(it) } ?: Res.string.fault_unknown),
                    style = NoirType.caption(12.5.sp),
                    color = c.text2,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                GlassIcons.Doc,
                contentDescription = stringResource(Res.string.fault_open_logs),
                tint = c.text2,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ErrorCard(
    error: String?,
    locked: Boolean,
    onRetry: () -> Unit,
    onOtherServer: () -> Unit,
    onShowLogs: () -> Unit,
) {
    val c = Noir.colors
    val motion = Noir.motion
    val fault = error?.takeIf { it.isNotBlank() }?.let { ConnectionFault.classify(it) }
    val cause = fault?.cause?.takeIf { it != ConnectionFault.Cause.Unknown }
    val shake = remember { Animatable(0f) }
    var rawOpen by remember(error) { mutableStateOf(false) }
    LaunchedEffect(error) {
        if (!motion.animate) return@LaunchedEffect
        for (x in listOf(10f, -8f, 6f, -3f, 1.5f, 0f)) shake.animateTo(x, tween(motion.ms(55)))
    }
    NoirCard(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { translationX = shake.value * density },
        color = lerp(c.raised, c.bad, 0.08f),
        outline = c.bad.copy(alpha = 0.4f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(cause?.let { faultTitle(it) } ?: Res.string.state_error),
            style = NoirType.title(20.sp),
            color = c.text,
        )
        Text(
            stringResource(cause?.let { faultHint(it) } ?: Res.string.fault_unknown),
            style = NoirType.body(14.sp),
            color = c.text2,
        )
        val raw = if (locked) null else fault?.raw?.takeIf { it.isNotBlank() }
        if (raw != null) {
            Text(
                raw,
                style = NoirType.mono(11.5.sp).copy(textDirection = TextDirection.Ltr),
                color = c.text3,
                maxLines = if (rawOpen) 10 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { rawOpen = !rawOpen },
            )
        }
        Spacer(Modifier.height(2.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NoirButton(
                stringResource(Res.string.action_retry),
                onRetry,
                modifier = Modifier.weight(1f),
                kind = NoirButtonKind.Accent,
                height = 44.dp,
            )
            NoirButton(
                stringResource(Res.string.pixel_other_server),
                onOtherServer,
                modifier = Modifier.weight(1f),
                kind = NoirButtonKind.Ghost,
                height = 44.dp,
            )
            NoirIconButton(
                GlassIcons.Doc,
                stringResource(Res.string.fault_open_logs),
                onShowLogs,
                size = 44.dp,
                iconSize = 18.dp,
            )
        }
    }
}

@Composable
private fun ServerLine(
    active: BentoActiveServer?,
    flag: ServerFlag?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val c = Noir.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = ServerLineHeight)
            .noirPress(interaction, 0.98f)
            .clip(NoirShapes.row())
            .clickable(interactionSource = interaction, indication = noirHighlight(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (active == null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(c.raised2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(GlassIcons.Plus, contentDescription = null, tint = c.text, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(Res.string.glass_choose_server),
                    style = NoirType.headline(17.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(Res.string.bento_no_server_hint),
                    style = NoirType.caption(12.5.sp),
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            if (flag != null) NoirServerFlag(flag, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        active.name,
                        style = NoirType.headline(17.sp),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (active.locked) {
                        Icon(GlassIcons.Lock, contentDescription = null, tint = c.text2, modifier = Modifier.size(14.dp))
                    }
                }
                val sub = listOfNotNull(
                    active.detail?.takeIf { it.isNotBlank() },
                    active.engine.takeIf { it.isNotBlank() },
                ).distinct().joinToString(" · ")
                if (sub.isNotEmpty()) {
                    Text(
                        sub,
                        style = NoirType.caption(12.5.sp),
                        color = c.text2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Icon(GlassIcons.ChevronRight, contentDescription = null, tint = c.text3, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun ProxyChip(address: String, modifier: Modifier) {
    val c = Noir.colors
    val platform = LocalPlatform.current
    val copied = stringResource(Res.string.copied)
    Row(
        modifier
            .clip(NoirShapes.pill)
            .background(c.raised)
            .border(1.dp, c.line, NoirShapes.pill)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(Res.string.tray_copy_proxy),
            ) {
                platform.copyToClipboard(address)
                platform.toast(copied)
            }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(GlassIcons.Copy, contentDescription = null, tint = c.text2, modifier = Modifier.size(14.dp))
        Text(
            stringResource(Res.string.home_local_proxy, ltrIsolate(address)),
            style = NoirType.caption(13.sp),
            color = c.text2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LockedNote(note: String) {
    val c = Noir.colors
    val noteScroll = rememberScrollState()
    Box(
        Modifier
            .fillMaxWidth()
            .clip(NoirShapes.small())
            .background(c.raised)
            .border(1.dp, c.line, NoirShapes.small()),
    ) {
        NoteText(
            text = note,
            style = NoirType.body(14.sp),
            color = c.text2,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 140.dp)
                .appVerticalScroll(noteScroll)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun SpeedBlock(
    ui: ConnectionUiState,
    live: Boolean,
    down: List<Float>,
    up: List<Float>,
    modifier: Modifier,
) {
    val c = Noir.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SpeedCard(
            icon = GlassIcons.Down,
            label = stringResource(Res.string.home_download),
            bps = if (live) ui.downloadBps else 0L,
            total = ui.totalDownload,
            history = down,
            tone = c.accent,
            live = live,
            modifier = Modifier.weight(1f),
        )
        SpeedCard(
            icon = GlassIcons.Up,
            label = stringResource(Res.string.home_upload),
            bps = if (live) ui.uploadBps else 0L,
            total = ui.totalUpload,
            history = up,
            tone = c.chalk,
            live = live,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SpeedCard(
    icon: ImageVector,
    label: String,
    bps: Long,
    total: Long,
    history: List<Float>,
    tone: Color,
    live: Boolean,
    modifier: Modifier,
) {
    val c = Noir.colors
    val (value, unit) = NoirHomeFormat.rate(bps)
    NoirCard(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = if (live) tone else c.text3, modifier = Modifier.size(13.dp))
            Text(
                NoirType.caps(label),
                style = NoirType.eyebrow(10.5.sp),
                color = c.text2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.Bottom) {
                NoirOdometer(
                    text = value,
                    style = NoirType.mono(28.sp, FontWeight.SemiBold),
                    color = if (live) c.text else c.text3,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    unit,
                    style = NoirType.mono(12.sp),
                    color = c.text2,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
        Spark(history, if (live) tone else c.line2, Modifier.fillMaxWidth().height(28.dp))
        Text(
            stringResource(Res.string.noir_home_session_total, ltrIsolate(NoirHomeFormat.bytes(total))),
            style = NoirType.caption(11.5.sp),
            color = c.text3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Spark(points: List<Float>, color: Color, modifier: Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        val stroke = 1.8.dp.toPx()
        val pad = stroke
        val w = size.width
        val h = size.height
        val count = points.size
        if (count < 2) {
            drawLine(color.copy(alpha = 0.5f), Offset(0f, h - pad), Offset(w, h - pad), stroke, StrokeCap.Round)
            return@Canvas
        }
        val top = max(points.max(), 1f)
        val step = w / (SparkPoints - 1)
        val line = Path()
        val area = Path()
        var firstX = 0f
        var lastX = 0f
        for (i in 0 until count) {
            val fromEnd = (count - 1 - i) * step
            val x = if (rtl) fromEnd else w - fromEnd
            val y = h - pad - (points[i] / top) * (h - pad * 2f)
            if (i == 0) {
                line.moveTo(x, y)
                area.moveTo(x, h)
                area.lineTo(x, y)
                firstX = x
            } else {
                line.lineTo(x, y)
                area.lineTo(x, y)
            }
            lastX = x
        }
        area.lineTo(lastX, h)
        area.lineTo(firstX, h)
        area.close()
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), Color.Transparent)))
        drawPath(line, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun QuickBlock(
    picks: List<BentoServerPick>,
    showLocation: Boolean,
    onPick: (String) -> Unit,
    onBrowse: () -> Unit,
    modifier: Modifier,
) {
    val haptics = rememberNoirHaptics()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (picks.isNotEmpty()) {
            NoirEyebrow(stringResource(Res.string.noir_home_quick), Modifier.padding(horizontal = 4.dp))
        }
        picks.forEach { pick ->
            QuickRow(pick, showLocation) {
                haptics.tick()
                onPick(pick.id)
            }
        }
        BrowseRow(onBrowse)
    }
}

@Composable
private fun QuickRow(pick: BentoServerPick, showLocation: Boolean, onClick: () -> Unit) {
    val c = Noir.colors
    val prefs = Noir.prefs
    val interaction = remember { MutableInteractionSource() }
    val height = when (prefs.density) {
        NoirDensity.Compact -> 60.dp
        NoirDensity.Normal -> 72.dp
        NoirDensity.Roomy -> 84.dp
    }
    val shape = NoirShapes.row()
    Row(
        Modifier
            .fillMaxWidth()
            .height(height)
            .noirPress(interaction, 0.98f)
            .clip(shape)
            .background(c.raised)
            .border(1.dp, c.line, shape)
            .clickable(interactionSource = interaction, indication = noirHighlight(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (prefs.rowFlag && showLocation && pick.country != null) {
            NoirFlag(
                pick.country,
                size = if (prefs.density == NoirDensity.Compact) 32.dp else 38.dp,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                pick.name,
                style = NoirType.label(15.sp, FontWeight.SemiBold),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (prefs.rowProtocol && pick.detail.isNotBlank()) {
                Text(
                    pick.detail,
                    style = NoirType.caption(12.sp),
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val ping = pick.pingMs
        if (prefs.rowPing && ping != null && ping > 0) {
            Text(
                ltrIsolate(NoirHomeFormat.ms(ping)),
                style = NoirType.mono(12.sp),
                color = noirPingColor(ping),
                maxLines = 1,
            )
        }
        if (prefs.rowSignal) {
            NoirSignal(ping)
        }
    }
}

@Composable
private fun BrowseRow(onClick: () -> Unit) {
    val c = Noir.colors
    val interaction = remember { MutableInteractionSource() }
    val shape = NoirShapes.row()
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .noirPress(interaction, 0.98f)
            .clip(shape)
            .border(1.dp, c.line, shape)
            .clickable(interactionSource = interaction, indication = noirHighlight(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(GlassIcons.Server, contentDescription = null, tint = c.text2, modifier = Modifier.size(18.dp))
        Text(
            stringResource(Res.string.noir_home_all_servers),
            style = NoirType.label(15.sp, FontWeight.SemiBold),
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(GlassIcons.ChevronRight, contentDescription = null, tint = c.text3, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun PlanBlock(sub: Subscription, onClick: () -> Unit, modifier: Modifier) {
    val c = Noir.colors
    val motion = Noir.motion
    val now = currentTimeMillis()
    val used = sub.used
    val total = sub.total
    val fraction = if (used != null && total != null && total > 0) {
        (used.toDouble() / total).toFloat().coerceIn(0f, 1f)
    } else {
        null
    }
    val expireAt = sub.expireAt
    val expired = expireAt != null && expireAt <= now
    val daysLeft = expireAt?.let { ((it - now) / 86_400_000L).toInt() }
    val exhausted = fraction != null && fraction >= 1f
    val usageText = when {
        used != null && total != null -> stringResource(
            Res.string.subs_usage,
            ltrIsolate(NoirHomeFormat.bytes(used)),
            ltrIsolate(NoirHomeFormat.bytes(total)),
        )
        used != null -> stringResource(Res.string.subs_usage_unlimited, ltrIsolate(NoirHomeFormat.bytes(used)))
        else -> null
    }
    val expiryText = when {
        expired -> stringResource(Res.string.subs_expired)
        exhausted -> stringResource(Res.string.subs_quota_exhausted)
        daysLeft == null -> null
        daysLeft <= 0 -> stringResource(Res.string.subs_expires_today)
        daysLeft == 1 -> stringResource(Res.string.subs_one_day_left)
        else -> stringResource(Res.string.subs_days_left, daysLeft)
    }
    if (usageText == null && expiryText == null) return
    val alert = expired || exhausted || (daysLeft != null && daysLeft <= 3) || (fraction != null && fraction >= 0.9f)
    val updated = bentoUpdatedAgo(sub.lastUpdated)
    val filled by animateFloatAsState(fraction ?: 0f, motion.tween(900, RiseEase), label = "noir-plan-fill")
    NoirCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(c.raised2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(GlassIcons.Link, contentDescription = null, tint = c.text, modifier = Modifier.size(16.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    sub.title?.takeIf { it.isNotBlank() } ?: sub.name,
                    style = NoirType.label(15.sp, FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (updated != null) {
                    Text(updated, style = NoirType.caption(12.sp), color = c.text3, maxLines = 1)
                }
            }
            if (expiryText != null) {
                NoirBadge(
                    expiryText,
                    color = if (alert) c.bad else c.text2,
                    container = if (alert) c.bad.copy(alpha = 0.14f) else c.raised2,
                )
            }
        }
        if (fraction != null) {
            val tone = if (fraction >= 0.9f) c.bad else c.chalk
            Box(Modifier.fillMaxWidth().height(6.dp).clip(NoirShapes.pill).background(c.raised3)) {
                Box(
                    Modifier
                        .fillMaxWidth(max(filled, 0.02f))
                        .fillMaxHeight()
                        .clip(NoirShapes.pill)
                        .background(tone),
                )
            }
        }
        if (usageText != null) {
            Text(usageText, style = NoirType.body(13.5.sp), color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ConnectionSheet(
    ui: ConnectionUiState,
    info: NetworkInfo,
    active: BentoActiveServer?,
    showConnectionInfo: Boolean,
    localProxyAddress: String?,
    exitText: String,
    exitCode: String?,
    statusTitle: String,
    animate: Boolean,
    onDismiss: () -> Unit,
    onToggleConnection: () -> Unit,
    onRefreshInfo: () -> Unit,
    onOpenSpeedTest: (() -> Unit)?,
    onOpenMap: (() -> Unit)?,
    onShowLogs: () -> Unit,
    onShowSites: () -> Unit,
) {
    val c = Noir.colors
    val state = ui.state
    val live = state == ConnectionState.Connected
    val busy = state == ConnectionState.Connecting || state == ConnectionState.Reconnecting
    val showInfo = live && showConnectionInfo
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptics = rememberNoirHaptics()
    val platform = LocalPlatform.current
    val copied = stringResource(Res.string.copied)
    val closeThen: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }
    val ip = if (showInfo) info.ipv4 ?: info.ipv6 else null
    val exitName = (if (showInfo) info.city?.takeIf { it.isNotBlank() } ?: info.country?.takeIf { it.isNotBlank() } else null)
        ?: if (showInfo && (info.loading || info.placeLoading)) "…" else "—"
    val engineLine = listOfNotNull(
        active?.engine?.takeIf { it.isNotBlank() },
        active?.detail?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val passCode = exitCode?.trim()?.uppercase()?.takeIf { it.length == 2 }

    NoirSheet(onDismiss = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(Modifier.fillMaxWidth().rise(0), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.glass_connection),
                    style = NoirType.title(24.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                NoirBadge(
                    statusTitle,
                    color = if (live) c.onAccent else c.text2,
                    container = if (live) c.accent else c.raised2,
                )
            }
            PassCard(
                exitText = exitText,
                code = passCode,
                engineLine = engineLine,
                ip = ip,
                isp = if (showInfo) info.isp else null,
                session = if (live) NoirHomeFormat.elapsed(ui.elapsedSeconds) else "--:--:--",
                statusTitle = statusTitle,
                live = live,
                busy = busy,
                animate = animate,
                modifier = Modifier.rise(1),
            )
            RouteLine(
                live = live,
                busy = busy,
                exitName = exitName,
                exitCode = passCode,
                middle = active?.detail.orEmpty(),
                animate = animate,
                modifier = Modifier.rise(2),
            )
            if (live) {
                NoirLiveRouting(
                    exitCode = passCode,
                    animate = animate,
                    onSeeAll = { closeThen(onShowSites) },
                    modifier = Modifier.rise(3),
                )
            }
            SheetFacts(
                ui = ui,
                info = info,
                active = active,
                showConnectionInfo = showConnectionInfo,
                localProxyAddress = localProxyAddress,
                onCopy = { text ->
                    platform.copyToClipboard(text)
                    platform.toast(copied)
                },
                onRefreshInfo = onRefreshInfo,
                modifier = Modifier.rise(3),
            )
            val refreshLabel = stringResource(Res.string.info_refresh)
            val speedLabel = stringResource(Res.string.title_speedtest)
            val mapLabel = stringResource(Res.string.map_title)
            val logsLabel = stringResource(Res.string.nav_logs)
            val tools = buildList {
                if (showInfo) add(NoirHomeTool(GlassIcons.Refresh, refreshLabel, onRefreshInfo))
                if (onOpenSpeedTest != null && live) add(NoirHomeTool(GlassIcons.Speed, speedLabel) { closeThen(onOpenSpeedTest) })
                if (onOpenMap != null) add(NoirHomeTool(GlassIcons.MapFill, mapLabel) { closeThen(onOpenMap) })
                add(NoirHomeTool(GlassIcons.Logs, logsLabel) { closeThen(onShowLogs) })
            }
            SheetTools(tools, Modifier.rise(4))
            NoirButton(
                text = stringResource(
                    when {
                        live -> Res.string.action_disconnect
                        busy -> Res.string.action_cancel
                        else -> Res.string.action_connect
                    },
                ),
                onClick = {
                    haptics.toggle(!live && !busy)
                    onToggleConnection()
                },
                modifier = Modifier.fillMaxWidth().rise(5),
                kind = when {
                    live -> NoirButtonKind.Primary
                    busy -> NoirButtonKind.Secondary
                    else -> NoirButtonKind.Accent
                },
                icon = GlassIcons.Power,
                enabled = state != ConnectionState.Disconnecting,
                height = 56.dp,
            )
        }
    }
}

@Composable
private fun PassCard(
    exitText: String,
    code: String?,
    engineLine: String,
    ip: String?,
    isp: String?,
    session: String,
    statusTitle: String,
    live: Boolean,
    busy: Boolean,
    animate: Boolean,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val motion = look.motion
    val density = LocalDensity.current
    val shape = NoirShapes.card()
    val sheen = remember { Animatable(if (animate && motion.animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (sheen.value < 1f) sheen.animateTo(1f, motion.tween(1400, FastOutSlowInEasing, delay = 260))
    }
    val outline = with(density) { Stroke(width = 1.2.dp.toPx()) }
    val top = lerp(c.raised, Color.Black, 0.3f)
    val bottom = lerp(c.ground, Color.Black, 0.55f)
    val ipLabel = stringResource(Res.string.glass_ip_address)
    val ispLabel = stringResource(Res.string.info_isp)
    val sessionLabel = stringResource(Res.string.bento_connected_for)
    val appName = stringResource(Res.string.app_name).uppercase()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier
                .fillMaxWidth()
                .height(206.dp)
                .noirTilt(6f)
                .clip(shape)
                .background(Brush.linearGradient(listOf(top, bottom)))
                .border(1.dp, c.line2, shape)
                .drawWithContent {
                    drawContent()
                    val p = sheen.value
                    if (p <= 0f || p >= 1f) return@drawWithContent
                    val w = size.width
                    val x = -w * 0.6f + w * 2.2f * p
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.1f), Color.Transparent),
                            start = Offset(x - w * 0.3f, 0f),
                            end = Offset(x + w * 0.3f, size.height),
                        ),
                        blendMode = BlendMode.Screen,
                    )
                },
        ) {
            if (code != null) {
                Text(
                    code,
                    style = NoirType.wide(150.sp).copy(drawStyle = outline),
                    color = c.text.copy(alpha = 0.14f),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 14.dp, y = 46.dp),
                )
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HomeMarkBadge(24.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        appName,
                        style = NoirType.mono(10.sp).copy(letterSpacing = 0.14.em),
                        color = c.text2,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    Barcode(
                        seed = ip ?: exitText,
                        color = c.text.copy(alpha = 0.8f),
                        modifier = Modifier.size(width = 92.dp, height = 20.dp),
                    )
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val fit = noirFitSize(
                                exitText,
                                NoirType.wide(with(density) { 30.dp.toSp() }),
                                constraints.maxWidth.toFloat(),
                            )
                            Text(
                                exitText,
                                style = NoirType.wide(fit),
                                color = c.text,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        if (engineLine.isNotEmpty()) {
                            Text(
                                engineLine.uppercase(),
                                style = NoirType.mono(10.sp).copy(letterSpacing = 0.12.em),
                                color = c.text2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Row(
                        Modifier
                            .height(26.dp)
                            .clip(NoirShapes.pill)
                            .background(c.raised2)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        live -> c.accent
                                        busy -> c.amber
                                        else -> c.idle
                                    },
                                ),
                        )
                        Text(
                            NoirType.caps(statusTitle),
                            style = NoirType.eyebrow(10.sp),
                            color = c.text,
                            maxLines = 1,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PassField(ipLabel, ip ?: "—", mono = true, modifier = Modifier.weight(1f))
                    PassField(ispLabel, isp?.takeIf { it.isNotBlank() } ?: "—", mono = false, modifier = Modifier.weight(1f))
                    PassField(sessionLabel, session, mono = true, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PassField(label: String, value: String, mono: Boolean, modifier: Modifier) {
    val c = Noir.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            NoirType.caps(label),
            style = NoirType.eyebrow(9.5.sp),
            color = c.text2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            style = if (mono) NoirType.mono(12.sp) else NoirType.label(13.sp, FontWeight.SemiBold),
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Barcode(seed: String, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val unit = 1.5.dp.toPx()
        var hash = seed.hashCode()
        var x = 0f
        var i = 0
        while (x < size.width) {
            hash = hash * 1_103_515_245 + 12_345
            val w = unit * (1 + ((hash ushr 16) and 3))
            if (i % 2 == 0) {
                drawRect(color, topLeft = Offset(x, 0f), size = Size(min(w, size.width - x), size.height))
            }
            x += w
            i++
        }
    }
}

@Composable
private fun RouteLine(
    live: Boolean,
    busy: Boolean,
    exitName: String,
    exitCode: String?,
    middle: String,
    animate: Boolean,
    modifier: Modifier,
) {
    val look = LocalNoirLook.current
    val c = look.colors
    val motion = look.motion
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fill = animateFloatAsState(
        when {
            live -> 1f
            busy -> 0.4f
            else -> 0f
        },
        motion.tween(1200, RiseEase),
        label = "noir-route-fill",
    )
    val endTone by animateColorAsState(if (live) c.accent else c.line2, motion.tween(600), label = "noir-route-end")
    val packets = if (live && animate && motion.animate) {
        rememberInfiniteTransition(label = "noir-route").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(motion.ms(1800), easing = LinearEasing), RepeatMode.Restart),
            label = "noir-route-packets",
        )
    } else {
        null
    }
    val accent = c.accent
    val track = c.line2
    val origin = c.chalk
    val exitLabel = stringResource(Res.string.map_exit) + (exitCode?.let { " · $it" } ?: "")
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NoirEyebrow(stringResource(Res.string.noir_home_route))
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val r = size.height / 2f
            val y = size.height / 2f
            val a = r
            val b = size.width - r
            val stroke = 2.dp.toPx()
            fun at(t: Float): Float = if (rtl) b - (b - a) * t else a + (b - a) * t
            drawLine(track, Offset(a, y), Offset(b, y), stroke, StrokeCap.Round)
            val f = fill.value
            if (f > 0f) drawLine(accent, Offset(at(0f), y), Offset(at(f), y), stroke, StrokeCap.Round)
            val p = packets?.value
            if (p != null) {
                for (k in 0 until 3) {
                    val t = (p + k / 3f) % 1f
                    val glow = sin(t * PI).toFloat().coerceIn(0f, 1f)
                    drawCircle(accent.copy(alpha = glow), 2.5.dp.toPx(), Offset(at(t), y))
                }
            }
            drawCircle(origin, r, Offset(at(0f), y))
            drawCircle(endTone, r, Offset(at(1f), y))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(Res.string.noir_home_this_device),
                    style = NoirType.label(15.sp, FontWeight.Bold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    NoirType.caps(stringResource(Res.string.noir_home_your_network)),
                    style = NoirType.eyebrow(9.5.sp),
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (middle.isNotBlank()) {
                Text(
                    middle.uppercase(),
                    style = NoirType.mono(10.sp),
                    color = c.text2,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(top = 3.dp, start = 6.dp, end = 6.dp),
                )
            }
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    exitName,
                    style = NoirType.label(15.sp, FontWeight.Bold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
                Text(
                    NoirType.caps(exitLabel),
                    style = NoirType.eyebrow(9.5.sp),
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SheetFacts(
    ui: ConnectionUiState,
    info: NetworkInfo,
    active: BentoActiveServer?,
    showConnectionInfo: Boolean,
    localProxyAddress: String?,
    onCopy: (String) -> Unit,
    onRefreshInfo: () -> Unit,
    modifier: Modifier,
) {
    val c = Noir.colors
    val live = ui.state == ConnectionState.Connected
    val showInfo = live && showConnectionInfo
    val testing = stringResource(Res.string.glass_testing)
    val ipv4Label = stringResource(Res.string.info_ipv4)
    val ipv6Label = stringResource(Res.string.info_ipv6)
    val locationLabel = stringResource(Res.string.info_location)
    val ispLabel = stringResource(Res.string.info_isp)
    val pingLabel = stringResource(Res.string.home_ping)
    val engineLabel = stringResource(Res.string.dns_tunnel_engine)
    val sessionLabel = stringResource(Res.string.bento_connected_for)
    val downLabel = stringResource(Res.string.home_download)
    val upLabel = stringResource(Res.string.home_upload)
    val proxyLabel = stringResource(Res.string.glass_local_proxy)
    val timeout = stringResource(Res.string.glass_timeout)
    val ping = info.pingMs
    val pingTone = noirPingColor(ping)
    val badTone = c.bad
    val failed = showInfo && info.error != null && !info.loading && info.ipv4 == null && info.ipv6 == null
    val facts = buildList {
        if (showInfo) {
            add(
                NoirHomeFact(
                    ipv4Label,
                    info.ipv4 ?: if (info.loading) testing else "—",
                    mono = info.ipv4 != null,
                ),
            )
            info.ipv6?.takeIf { it.isNotBlank() }?.let { add(NoirHomeFact(ipv6Label, it, mono = true)) }
            val place = listOfNotNull(
                info.city?.takeIf { it.isNotBlank() },
                info.country?.takeIf { it.isNotBlank() },
            ).distinct().joinToString(", ")
            add(
                NoirHomeFact(
                    locationLabel,
                    place.ifEmpty { if (info.placeLoading || info.loading) testing else "—" },
                    flag = info.countryCode,
                ),
            )
            add(NoirHomeFact(ispLabel, info.isp?.takeIf { it.isNotBlank() } ?: if (info.loading) testing else "—"))
            val pingFailed = info.fault != null || (ping != null && ping <= 0)
            val pingValue = when {
                info.pingLoading -> testing
                pingFailed -> timeout
                ping == null -> "—"
                else -> NoirHomeFormat.ms(ping)
            }
            add(
                NoirHomeFact(
                    pingLabel,
                    pingValue,
                    mono = !info.pingLoading && !pingFailed && ping != null,
                    tone = when {
                        info.pingLoading -> null
                        pingFailed -> badTone
                        ping != null -> pingTone
                        else -> null
                    },
                ),
            )
        }
        if (active != null) {
            val engine = listOfNotNull(
                active.engine.takeIf { it.isNotBlank() },
                active.detail?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (engine.isNotEmpty()) add(NoirHomeFact(engineLabel, engine))
        }
        if (live) {
            add(NoirHomeFact(sessionLabel, NoirHomeFormat.elapsed(ui.elapsedSeconds), mono = true))
            add(NoirHomeFact(downLabel, NoirHomeFormat.bytes(ui.totalDownload), mono = true))
            add(NoirHomeFact(upLabel, NoirHomeFormat.bytes(ui.totalUpload), mono = true))
            if (localProxyAddress != null) {
                add(NoirHomeFact(proxyLabel, localProxyAddress, mono = true, onClick = { onCopy(localProxyAddress) }))
            }
        }
    }
    Column(modifier.fillMaxWidth()) {
        if (failed) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(NoirShapes.small())
                    .background(lerp(c.raised, c.warn, 0.08f))
                    .clickable(role = Role.Button, onClick = onRefreshInfo)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(GlassIcons.Warning, contentDescription = null, tint = c.warn, modifier = Modifier.size(16.dp))
                Text(
                    stringResource(Res.string.noir_home_info_failed),
                    style = NoirType.body(14.sp),
                    color = c.text,
                    modifier = Modifier.weight(1f),
                )
                Icon(GlassIcons.Refresh, contentDescription = stringResource(Res.string.info_refresh), tint = c.text2, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
        facts.forEachIndexed { i, fact ->
            if (i > 0) NoirHairline()
            FactRow(fact)
        }
    }
}

@Composable
private fun FactRow(fact: NoirHomeFact) {
    val c = Noir.colors
    val click = fact.onClick
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .then(if (click != null) Modifier.clickable(role = Role.Button, onClick = click) else Modifier)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            fact.label,
            style = NoirType.body(14.sp),
            color = c.text2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.42f),
        )
        Row(
            Modifier.weight(0.58f),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (fact.flag != null) {
                NoirFlag(fact.flag, size = 20.dp)
            }
            Text(
                if (fact.mono) ltrIsolate(fact.value) else fact.value,
                style = if (fact.mono) NoirType.mono(13.5.sp) else NoirType.body(14.sp, FontWeight.Medium),
                color = fact.tone ?: c.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (click != null) {
                Icon(GlassIcons.Copy, contentDescription = null, tint = c.text3, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun SheetTools(tools: List<NoirHomeTool>, modifier: Modifier) {
    val c = Noir.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        tools.forEach { tool ->
            NoirCard(
                modifier = Modifier.weight(1f),
                shape = NoirShapes.small(),
                onClick = tool.onClick,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(tool.icon, contentDescription = null, tint = c.text, modifier = Modifier.size(20.dp))
                Text(
                    tool.label,
                    style = NoirType.caption(12.sp),
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
