@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.domain.config.Subscription
import dev.cluvex.zedsecure.domain.config.VpnProfile
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.domain.model.NoirDensity
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.ui.format.formatBytes
import dev.cluvex.zedsecure.ui.format.ltrIsolate
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import dev.cluvex.zedsecure.ui.onboarding.TourTargets
import dev.cluvex.zedsecure.ui.onboarding.tourTarget
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import dev.cluvex.zedsecure.ui.platform.appVerticalScroll
import dev.cluvex.zedsecure.ui.platform.onSecondaryClick
import dev.cluvex.zedsecure.ui.platform.rememberAppSheetState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val NoirServersSingBox = " · sing-box"
private const val NoirServersRiseWindowMs = 800L
private const val NoirServersRiseStepMs = 45
private const val NoirServersRiseLimit = 12
private val NoirServersRiseEasing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)

private class NoirServersMetrics(val height: Dp, val flag: Dp, val name: TextUnit, val detail: TextUnit)

private val NoirServersCompact = NoirServersMetrics(62.dp, 36.dp, 16.sp, 12.sp)
private val NoirServersNormal = NoirServersMetrics(76.dp, 44.dp, 17.sp, 13.sp)
private val NoirServersRoomy = NoirServersMetrics(90.dp, 50.dp, 18.sp, 14.sp)

private class NoirServersTool(
    val icon: ImageVector,
    val label: StringResource,
    val onClick: () -> Unit,
    val danger: Boolean = false,
)

private class NoirServersAddEntry(
    val icon: ImageVector,
    val label: StringResource,
    val onClick: () -> Unit,
    val free: Boolean = false,
)

@Composable
fun rememberNoirServersConnection(): ConnectionState {
    val flow = remember { VpnManager.status.map { it.state }.distinctUntilChanged() }
    val state by flow.collectAsStateWithLifecycle(VpnManager.status.value.state)
    return state
}

@Composable
fun noirServersGap(): Dp = when (Noir.prefs.density) {
    NoirDensity.Compact -> 6.dp
    NoirDensity.Normal -> 8.dp
    NoirDensity.Roomy -> 10.dp
}

data class NoirServersColumns(val twoColumns: Boolean) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = if (twoColumns && availableSize >= 640.dp.roundToPx()) 2 else 1
        val usable = (availableSize - spacing * (count - 1)).coerceAtLeast(0)
        val cell = usable / count
        val rest = usable % count
        return List(count) { cell + if (it < rest) 1 else 0 }
    }
}

@Composable
fun Modifier.noirServersRise(index: Int, startedAt: Long): Modifier {
    val m = Noir.motion
    val play = remember(startedAt) { m.animate && currentTimeMillis() - startedAt <= NoirServersRiseWindowMs }
    if (!play) return this
    val reveal = remember(startedAt) { Animatable(0f) }
    LaunchedEffect(reveal) {
        reveal.animateTo(
            1f,
            m.tween(680, NoirServersRiseEasing, index.coerceAtMost(NoirServersRiseLimit) * NoirServersRiseStepMs),
        )
    }
    return graphicsLayer {
        val v = reveal.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * 24.dp.toPx()
    }
}

@Composable
fun NoirServersTopBar(
    title: String,
    count: String?,
    testing: Boolean,
    onPing: () -> Unit,
    pingMenuOpen: Boolean,
    onPingMenuDismiss: () -> Unit,
    pingMenu: @Composable ColumnScope.() -> Unit,
    onAdd: () -> Unit,
    onAddLongPress: () -> Unit,
    moreMenuOpen: Boolean,
    onMore: () -> Unit,
    onMoreMenuDismiss: () -> Unit,
    moreMenu: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Noir.colors
    val haptics = rememberNoirHaptics()
    val menuShape = RoundedCornerShape(Noir.corner * 0.8f)
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 6.dp, bottom = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.weight(1f))
            Box {
                NoirIconButton(
                    icon = if (testing) GlassIcons.Stop else GlassIcons.Bolt,
                    label = stringResource(if (testing) Res.string.ping_stop else Res.string.ping_test),
                    onClick = onPing,
                    tint = if (testing) c.accent else c.text,
                    modifier = Modifier.tourTarget(TourTargets.SERVERS_PING),
                )
                DropdownMenu(
                    expanded = pingMenuOpen,
                    onDismissRequest = onPingMenuDismiss,
                    shape = menuShape,
                    containerColor = c.menu,
                    content = pingMenu,
                )
            }
            Box {
                NoirIconButton(
                    icon = GlassIcons.More,
                    label = stringResource(Res.string.servers_actions),
                    onClick = onMore,
                    modifier = Modifier.tourTarget(TourTargets.SERVERS_MORE),
                )
                DropdownMenu(
                    expanded = moreMenuOpen,
                    onDismissRequest = onMoreMenuDismiss,
                    shape = menuShape,
                    containerColor = c.menu,
                    content = moreMenu,
                )
            }
            NoirIconButton(
                icon = GlassIcons.Plus,
                label = stringResource(Res.string.servers_add),
                onClick = onAdd,
                onLongClick = {
                    haptics.heavy()
                    onAddLongPress()
                },
                tint = c.onAccent,
                container = c.accent,
                outline = null,
                modifier = Modifier.tourTarget(TourTargets.SERVERS_ADD),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp, end = 6.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                title,
                style = NoirType.hero(40.sp),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (count != null) {
                Box(Modifier.padding(bottom = 8.dp)) {
                    if (Noir.latin) {
                        NoirOdometer(
                            text = NoirType.caps(count),
                            style = NoirType.mono(11.sp).copy(letterSpacing = 0.08.em),
                            color = c.text2,
                        )
                    } else {
                        Text(count, style = NoirType.caption(12.sp), color = c.text2, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun NoirServersPingProgress(real: Boolean, done: Int, total: Int, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val target = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
    val shown by animateFloatAsState(target, Noir.motion.settle(), label = "noir-servers-ping")
    Column(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoirDot(color = c.accent, pulsing = true, size = 6.dp)
            Text(
                NoirType.caps(stringResource(if (real) Res.string.ping_real else Res.string.ping_tcp)),
                style = NoirType.eyebrow(),
                color = c.text2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            NoirOdometer(text = "$done / $total", style = NoirType.mono(12.sp), color = c.text)
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(NoirShapes.pill).background(c.raised3)) {
            Box(
                Modifier
                    .fillMaxWidth(shown.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(NoirShapes.pill)
                    .background(c.accent),
            )
        }
    }
}

@Composable
fun NoirServersSelectionBar(
    visible: Boolean,
    count: Int,
    allSelected: Boolean,
    canMove: Boolean,
    onToggleAll: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Noir.colors
    val m = Noir.motion
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(m.spring(0.8f, 420f, IntSize.VisibilityThreshold)) + fadeIn(m.tween(220)),
        exit = shrinkVertically(m.spring(0.9f, 520f, IntSize.VisibilityThreshold)) + fadeOut(m.tween(140)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .height(56.dp)
                .clip(NoirShapes.pill)
                .background(c.raised2)
                .border(1.dp, c.line2, NoirShapes.pill)
                .padding(start = 20.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(Res.string.select_count, count),
                style = NoirType.label(15.sp, FontWeight.Bold),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            NoirButton(
                text = stringResource(if (allSelected) Res.string.select_none else Res.string.select_all),
                onClick = onToggleAll,
                kind = NoirButtonKind.Ghost,
                height = 40.dp,
            )
            NoirIconButton(
                icon = GlassIcons.Folder,
                label = stringResource(Res.string.groups_move),
                onClick = onMove,
                enabled = canMove && count > 0,
                size = 42.dp,
                container = Color.Transparent,
                outline = null,
            )
            NoirIconButton(
                icon = GlassIcons.Trash,
                label = stringResource(Res.string.action_delete),
                onClick = onDelete,
                enabled = count > 0,
                size = 42.dp,
                tint = c.bad,
                container = Color.Transparent,
                outline = null,
            )
            NoirIconButton(
                icon = GlassIcons.Close,
                label = stringResource(Res.string.action_cancel),
                onClick = onClose,
                size = 42.dp,
                container = c.raised3,
                outline = null,
            )
        }
    }
}

@Composable
fun NoirServersRow(
    profile: VpnProfile,
    detail: String,
    country: String?,
    subscription: String?,
    active: Boolean,
    connection: ConnectionState,
    selecting: Boolean,
    selected: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    canShare: Boolean,
    onPingReal: () -> Unit,
    onPingTcp: () -> Unit,
    onShare: () -> Unit,
    onShareQr: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onMoveGroup: (() -> Unit)?,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val c = Noir.colors
    val m = Noir.motion
    val prefs = Noir.prefs
    val haptics = rememberNoirHaptics()
    val metrics = when (prefs.density) {
        NoirDensity.Compact -> NoirServersCompact
        NoirDensity.Normal -> NoirServersNormal
        NoirDensity.Roomy -> NoirServersRoomy
    }
    val live = active && connection == ConnectionState.Connected
    val open = expanded && !selecting
    val chosen = selecting && selected
    val ping = profile.lastPingMs
    var menuOpen by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val bring = remember { BringIntoViewRequester() }
    var wasOpen by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (open && !wasOpen) {
            delay(m.ms(300).toLong())
            bring.bringIntoView()
        }
        wasOpen = open
    }
    val fill by animateColorAsState(
        if (active || chosen || open) c.raised2 else c.raised,
        m.tween(300),
        label = "noir-servers-row-fill",
    )
    val edge by animateColorAsState(
        when {
            chosen -> c.chalk.copy(alpha = 0.6f)
            active -> c.accent.copy(alpha = 0.55f)
            else -> c.line
        },
        m.tween(300),
        label = "noir-servers-row-edge",
    )
    val wash = if (active && prefs.rowFlag && prefs.glow && prefs.flagGlow) rememberFlagColors(country) else emptyList()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shape = NoirShapes.row()
    Box(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bring)
            .noirPress(interaction, 0.975f)
            .clip(shape)
            .background(fill)
            .then(
                if (wash.isNotEmpty()) {
                    Modifier.serversWash(wash, prefs.glowStrength, rtl, 16.dp + metrics.flag / 2, metrics.height / 2)
                } else {
                    Modifier
                },
            )
            .border(1.dp, edge, shape)
            .onSecondaryClick { if (!selecting) menuOpen = true },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = metrics.height)
                    .clickable(
                        interactionSource = interaction,
                        indication = noirHighlight(),
                        role = Role.Button,
                    ) {
                        if (selecting) haptics.tick() else if (!active) haptics.confirm()
                        onClick()
                    }
                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnimatedVisibility(
                    visible = selecting,
                    enter = expandHorizontally(m.spring(0.8f, 520f, IntSize.VisibilityThreshold), expandFrom = Alignment.Start) +
                        fadeIn(m.tween(160)),
                    exit = shrinkHorizontally(m.spring(0.9f, 640f, IntSize.VisibilityThreshold), shrinkTowards = Alignment.Start) +
                        fadeOut(m.tween(110)),
                ) {
                    ServersSelectMark(selected)
                }
                if (prefs.rowFlag && country != null) {
                    ServersFlag(country, metrics.flag, active, live, fill)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (active && !(prefs.rowFlag && country != null)) {
                            NoirDot(color = if (live) c.accent else c.text2, pulsing = live, size = 7.dp)
                        }
                        Text(
                            profile.name,
                            style = NoirType.headline(metrics.name),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (active && !prefs.rowProtocol) {
                            ServersStateTag(live)
                        }
                    }
                    if (prefs.rowProtocol) {
                        ServersDetailLine(detail, metrics.detail, state = active, live = live)
                    }
                }
                if (prefs.rowSignal || prefs.rowPing) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (prefs.rowSignal) {
                            NoirSignal(pingMs = ping?.let { if (it > 0) it else -1 })
                        }
                        if (prefs.rowPing) {
                            ServersPing(ping, Modifier.widthIn(min = 38.dp))
                        }
                    }
                }
                if (selecting) {
                    Spacer(Modifier.width(6.dp))
                } else {
                    ServersChevron(open) {
                        haptics.tick()
                        onExpandedChange(!expanded)
                    }
                }
            }
            AnimatedVisibility(
                visible = open,
                enter = expandVertically(m.spring(0.74f, 360f, IntSize.VisibilityThreshold), expandFrom = Alignment.Top) +
                    fadeIn(m.tween(320, delay = 110)),
                exit = shrinkVertically(m.spring(0.9f, 520f, IntSize.VisibilityThreshold), shrinkTowards = Alignment.Top) +
                    fadeOut(m.tween(120)),
            ) {
                ServersDetails(
                    profile = profile,
                    subscription = subscription,
                    active = active,
                    connection = connection,
                    canShare = canShare,
                    onUse = onClick,
                    onPingReal = onPingReal,
                    onPingTcp = onPingTcp,
                    onShare = onShare,
                    onShareQr = onShareQr,
                    onEdit = onEdit,
                    onRename = onRename,
                    onMoveGroup = onMoveGroup,
                    onDelete = onDelete,
                )
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 14.dp)) {
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(Noir.corner * 0.8f),
                containerColor = c.menu,
            ) {
                menu { menuOpen = false }
            }
        }
    }
}

@Composable
fun NoirServersProviderCard(
    sub: Subscription,
    serverCount: Int,
    updatedAgo: String?,
    updating: Boolean,
    onUpdate: () -> Unit,
    onManage: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Noir.colors
    val now = currentTimeMillis()
    val used = sub.used
    val total = sub.total
    val fraction = if (used != null && total != null && total > 0) (used.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
    val expireAt = sub.expireAt
    val expired = expireAt != null && expireAt <= now
    val daysLeft = expireAt?.let { ((it - now) / 86_400_000L).toInt() }
    val exhausted = fraction != null && fraction >= 1f
    val warning = !expired && !exhausted && ((fraction != null && fraction >= 0.8f) || (daysLeft != null && daysLeft <= 3))
    val state = when {
        expired || exhausted -> c.bad
        warning -> c.warn
        else -> c.chalk
    }
    val usageText = when {
        used != null && total != null ->
            stringResource(Res.string.subs_usage, ltrIsolate(formatBytes(used)), ltrIsolate(formatBytes(total)))
        used != null -> stringResource(Res.string.subs_usage_unlimited, ltrIsolate(formatBytes(used)))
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
    NoirCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(c.raised3), contentAlignment = Alignment.Center) {
                Icon(GlassIcons.Link, contentDescription = null, tint = c.text, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    sub.title?.takeIf { it.isNotBlank() } ?: sub.name,
                    style = NoirType.headline(16.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    NoirType.caps(stringResource(Res.string.bento_sub_meta, serverCount) + (updatedAgo?.let { " · $it" } ?: "")),
                    style = serversMetaStyle(),
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                if (updating) {
                    NoirSpinner(size = 20.dp, color = c.text)
                } else {
                    NoirIconButton(
                        icon = GlassIcons.Refresh,
                        label = stringResource(Res.string.subs_update),
                        onClick = onUpdate,
                        container = c.raised3,
                        outline = null,
                    )
                }
            }
        }
        if (fraction != null) {
            ServersUsageBar(fraction, state)
        }
        if (usageText != null || expiryText != null) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    usageText.orEmpty(),
                    style = NoirType.body(13.sp),
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (expiryText != null) {
                    Text(
                        expiryText,
                        style = NoirType.label(13.sp),
                        color = if (expired || exhausted || warning) state else c.text2,
                        maxLines = 1,
                    )
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sub.supportUrl?.let { url ->
                NoirChip(
                    label = stringResource(Res.string.subs_support),
                    selected = false,
                    onClick = { onOpenUrl(url) },
                    leading = GlassIcons.Info,
                )
            }
            sub.webPageUrl?.let { url ->
                NoirChip(
                    label = stringResource(Res.string.subs_website),
                    selected = false,
                    onClick = { onOpenUrl(url) },
                    leading = GlassIcons.Globe,
                )
            }
            NoirChip(
                label = stringResource(Res.string.noir_servers_manage),
                selected = false,
                onClick = onManage,
                leading = GlassIcons.Sliders,
            )
        }
    }
}

@Composable
fun NoirServersAutoCard(
    title: String,
    line: String,
    tone: Color,
    active: Boolean,
    live: Boolean,
    onSelect: () -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Noir.colors
    val m = Noir.motion
    val haptics = rememberNoirHaptics()
    val interaction = remember { MutableInteractionSource() }
    val shape = NoirShapes.row()
    val fill by animateColorAsState(if (active) c.raised2 else c.raised, m.tween(300), label = "noir-servers-auto-fill")
    val edge by animateColorAsState(
        if (active) c.accent.copy(alpha = 0.55f) else c.line,
        m.tween(300),
        label = "noir-servers-auto-edge",
    )
    Row(
        modifier
            .fillMaxWidth()
            .noirPress(interaction, 0.975f)
            .clip(shape)
            .background(fill)
            .border(1.dp, edge, shape)
            .clickable(interactionSource = interaction, indication = noirHighlight(), role = Role.Button) {
                haptics.confirm()
                onSelect()
            }
            .heightIn(min = 76.dp)
            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).serversHalo(tone, live), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().clip(CircleShape).background(tone))
            Icon(GlassIcons.Bolt, contentDescription = null, tint = NoirPalette.onColor(tone), modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title,
                    style = NoirType.headline(17.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    ServersTag(stringResource(Res.string.config_active), color = c.onAccent, container = c.accent)
                }
            }
            Text(line, style = NoirType.body(13.sp), color = c.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        NoirIconButton(
            icon = GlassIcons.Info,
            label = stringResource(Res.string.auto_details),
            onClick = onDetails,
            size = 40.dp,
            tint = c.text2,
            container = Color.Transparent,
            outline = null,
        )
    }
}

@Composable
fun NoirServersEmptyState(onAdd: () -> Unit, onPaste: () -> Unit, modifier: Modifier = Modifier) {
    val c = Noir.colors
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .fillMaxWidth()
                .appVerticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ServersRadar(Modifier.size(148.dp))
            Spacer(Modifier.height(26.dp))
            Text(
                stringResource(Res.string.servers_empty_title),
                style = NoirType.title(26.sp),
                color = c.text,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(Res.string.servers_empty_body),
                style = NoirType.body(15.sp),
                color = c.text2,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(26.dp))
            NoirButton(
                text = stringResource(Res.string.servers_add),
                onClick = onAdd,
                kind = NoirButtonKind.Accent,
                icon = GlassIcons.Plus,
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            NoirButton(
                text = stringResource(Res.string.servers_add_clipboard),
                onClick = onPaste,
                kind = NoirButtonKind.Secondary,
                icon = GlassIcons.Clipboard,
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
            )
        }
    }
}

@Composable
fun NoirServersNoMatch(onClear: () -> Unit, modifier: Modifier = Modifier) {
    val c = Noir.colors
    Column(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(Res.string.noir_servers_no_match), style = NoirType.title(20.sp), color = c.text)
        Text(stringResource(Res.string.noir_servers_no_match_body), style = NoirType.body(15.sp), color = c.text2)
        Spacer(Modifier.height(2.dp))
        NoirButton(
            text = stringResource(Res.string.action_clear),
            onClick = onClear,
            kind = NoirButtonKind.Primary,
            height = 44.dp,
        )
    }
}

@Composable
fun NoirServersAddSheet(
    onDismiss: () -> Unit,
    onPasteLink: () -> Unit,
    onImportFile: () -> Unit,
    onScanQr: () -> Unit,
    onScanQrImage: () -> Unit,
    onManual: () -> Unit,
    onCustom: () -> Unit,
    onPsiphon: () -> Unit,
    onDnsTunnel: () -> Unit,
    onMasterDns: () -> Unit,
    onOpenConnect: () -> Unit,
    onIkev2: () -> Unit,
    onTor: () -> Unit,
    onSsh: () -> Unit,
    onWarp: () -> Unit,
    onSniSpoof: () -> Unit,
    onProxyChain: () -> Unit,
    onCrossChain: () -> Unit,
    onSubscription: () -> Unit,
) {
    val platform = LocalPlatform.current
    val free = stringResource(Res.string.add_free_badge)
    NoirSheet(
        onDismiss = onDismiss,
        title = stringResource(Res.string.servers_add),
        sheetState = rememberAppSheetState(),
    ) {
        ServersFreeHint(free)
        ServersAddGroup(
            Res.string.add_group_import,
            free,
            buildList {
                add(NoirServersAddEntry(GlassIcons.Clipboard, Res.string.servers_add_clipboard, onPasteLink))
                add(NoirServersAddEntry(GlassIcons.Folder, Res.string.servers_add_file, onImportFile))
                if (platform.supportsQrScan) add(NoirServersAddEntry(GlassIcons.QrFill, Res.string.servers_add_scan_qr, onScanQr))
                add(NoirServersAddEntry(GlassIcons.Qr, Res.string.servers_add_scan_image, onScanQrImage))
                add(NoirServersAddEntry(GlassIcons.Pencil, Res.string.servers_add_manual, onManual))
                add(NoirServersAddEntry(GlassIcons.Code, Res.string.servers_add_custom, onCustom))
            },
        )
        ServersAddGroup(
            Res.string.add_group_tunnels,
            free,
            buildList {
                add(NoirServersAddEntry(GlassIcons.Bolt, Res.string.psiphon_add_title, onPsiphon, free = true))
                add(NoirServersAddEntry(GlassIcons.Layers, Res.string.tor_add_title, onTor, free = true))
                add(NoirServersAddEntry(GlassIcons.Code, Res.string.ssh_add_title, onSsh))
                add(NoirServersAddEntry(GlassIcons.Cloud, Res.string.warp_add_title, onWarp, free = true))
                if (platform.supportsSniSpoof) add(NoirServersAddEntry(GlassIcons.Wand, Res.string.snispoof_add_title, onSniSpoof))
            },
        )
        ServersAddGroup(
            Res.string.add_group_dns,
            free,
            listOf(
                NoirServersAddEntry(GlassIcons.Globe, Res.string.dns_tunnel_add_title, onDnsTunnel),
                NoirServersAddEntry(GlassIcons.Antenna, Res.string.master_dns_add_title, onMasterDns),
            ),
        )
        ServersAddGroup(
            Res.string.add_group_vpn,
            free,
            listOf(
                NoirServersAddEntry(GlassIcons.LockShield, Res.string.openconnect_add_title, onOpenConnect),
                NoirServersAddEntry(GlassIcons.Lock, Res.string.ikev2_add_title, onIkev2),
            ),
        )
        ServersAddGroup(
            Res.string.add_group_chains,
            free,
            listOf(
                NoirServersAddEntry(GlassIcons.Link, Res.string.proxychain_add_title, onProxyChain),
                NoirServersAddEntry(GlassIcons.Merge, Res.string.crosschain_add_title, onCrossChain),
            ),
        )
        ServersAddGroup(
            Res.string.add_group_subscription,
            free,
            listOf(NoirServersAddEntry(GlassIcons.Subscriptions, Res.string.subs_add, onSubscription)),
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ServersLtr(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

@Composable
private fun serversTagStyle(): TextStyle =
    if (Noir.latin) {
        NoirType.mono(9.5.sp, FontWeight.SemiBold).copy(letterSpacing = 0.08.em)
    } else {
        NoirType.caption(10.sp, FontWeight.Bold)
    }

@Composable
private fun serversMetaStyle(): TextStyle =
    if (Noir.latin) NoirType.mono(11.sp).copy(letterSpacing = 0.05.em) else NoirType.caption(12.sp)

@Composable
private fun ServersTag(
    text: String,
    color: Color,
    container: Color,
    modifier: Modifier = Modifier,
    caps: Boolean = true,
) {
    Text(
        if (caps) NoirType.caps(text) else text,
        style = serversTagStyle(),
        color = color,
        maxLines = 1,
        modifier = modifier
            .clip(NoirShapes.pill)
            .background(container)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun ServersStateTag(live: Boolean) {
    val c = Noir.colors
    ServersTag(
        text = stringResource(if (live) Res.string.noir_servers_badge_live else Res.string.noir_servers_badge_selected),
        color = if (live) c.onAccent else c.text,
        container = if (live) c.accent else c.raised3,
    )
}

@Composable
private fun ServersDetailLine(detail: String, size: TextUnit, state: Boolean, live: Boolean) {
    val c = Noir.colors
    val singBox = detail.endsWith(NoirServersSingBox)
    val plain = if (singBox) detail.removeSuffix(NoirServersSingBox) else detail
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state) {
            ServersStateTag(live)
        }
        Text(
            plain,
            style = NoirType.body(size),
            color = c.text2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (singBox) {
            ServersTag("sing-box", color = c.text2, container = c.raised3, caps = false)
        }
    }
}

@Composable
private fun ServersPing(ms: Int?, modifier: Modifier = Modifier) {
    val c = Noir.colors
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        when {
            ms == null -> Text("—", style = NoirType.mono(13.sp), color = c.text3, maxLines = 1)
            ms <= 0 -> Text(
                stringResource(Res.string.glass_timeout),
                style = NoirType.caption(12.sp, FontWeight.SemiBold),
                color = c.bad,
                maxLines = 1,
            )
            else -> ServersLtr {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NoirOdometer(text = ms.toString(), style = NoirType.mono(13.sp, FontWeight.SemiBold), color = noirPingColor(ms))
                    Text(" ms", style = NoirType.mono(11.sp), color = c.text3, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ServersChevron(open: Boolean, onToggle: () -> Unit) {
    val c = Noir.colors
    val m = Noir.motion
    val turn by animateFloatAsState(if (open) 180f else 0f, m.bouncy(), label = "noir-servers-chevron")
    val back by animateColorAsState(if (open) c.raised3 else c.raised3.copy(alpha = 0f), m.tween(220), label = "noir-servers-chevron-bg")
    val label = stringResource(if (open) Res.string.noir_servers_hide_details else Res.string.noir_servers_show_details)
    val interaction = remember { MutableInteractionSource() }
    val tint = if (open) c.text else c.text3
    Box(
        Modifier
            .noirPress(interaction, 0.86f)
            .size(40.dp)
            .clip(CircleShape)
            .background(back)
            .clickable(
                interactionSource = interaction,
                indication = noirHighlight(),
                role = Role.Button,
                onClickLabel = label,
                onClick = onToggle,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp).graphicsLayer { rotationZ = turn }) {
            val path = Path().apply {
                moveTo(size.width * 0.2f, size.height * 0.36f)
                lineTo(size.width * 0.5f, size.height * 0.66f)
                lineTo(size.width * 0.8f, size.height * 0.36f)
            }
            drawPath(path, tint, style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun ServersSelectMark(selected: Boolean) {
    val c = Noir.colors
    val p by animateFloatAsState(if (selected) 1f else 0f, Noir.motion.bouncy(), label = "noir-servers-mark")
    val k = p.coerceIn(0f, 1f)
    Box(
        Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(c.chalk.copy(alpha = k))
            .border(1.5.dp, lerp(c.line2, c.chalk, k), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            GlassIcons.CheckBold,
            contentDescription = null,
            tint = c.onChalk,
            modifier = Modifier.size(13.dp).graphicsLayer {
                alpha = k
                scaleX = 0.5f + 0.5f * p
                scaleY = 0.5f + 0.5f * p
            },
        )
    }
}

@Composable
private fun ServersFlag(country: String, size: Dp, active: Boolean, live: Boolean, ring: Color) {
    val c = Noir.colors
    Box(Modifier.size(size)) {
        Box(Modifier.matchParentSize().serversHalo(c.accent, live))
        NoirFlag(countryCode = country, size = size)
        if (active) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(ring),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (live) c.accent else c.text2))
            }
        }
    }
}

@Composable
private fun Modifier.serversHalo(color: Color, on: Boolean): Modifier {
    val m = Noir.motion
    if (!on || !m.animate) return this
    val transition = rememberInfiniteTransition(label = "noir-servers-halo")
    val wave = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(m.ms(1900), easing = LinearOutSlowInEasing), RepeatMode.Restart),
        label = "noir-servers-halo-wave",
    )
    return drawBehind {
        val p = wave.value
        val r = size.minDimension / 2f
        drawCircle(color.copy(alpha = (0.5f * (1f - p)).coerceIn(0f, 1f)), radius = r * (1f + 0.6f * p), center = center)
    }
}

private fun Modifier.serversWash(colors: List<Color>, strength: Float, rtl: Boolean, x: Dp, y: Dp): Modifier = drawBehind {
    val cx = if (rtl) size.width - x.toPx() else x.toPx()
    val cy = y.toPx()
    val r = size.width * 0.62f
    val step = if (rtl) -1f else 1f
    colors.take(2).forEachIndexed { i, col ->
        val center = Offset(cx + step * i * r * 0.35f, cy)
        drawCircle(
            brush = Brush.radialGradient(
                0f to col.copy(alpha = (0.26f * strength).coerceIn(0f, 1f)),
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
private fun ServersDetails(
    profile: VpnProfile,
    subscription: String?,
    active: Boolean,
    connection: ConnectionState,
    canShare: Boolean,
    onUse: () -> Unit,
    onPingReal: () -> Unit,
    onPingTcp: () -> Unit,
    onShare: () -> Unit,
    onShareQr: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onMoveGroup: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val haptics = rememberNoirHaptics()
    val canPing = (!profile.isManagedTunnel || profile.isSingBoxConfig) && !profile.isDnsBasedTunnel
    val ping = profile.lastPingMs
    val tools = buildList {
        if (canPing) {
            add(NoirServersTool(GlassIcons.Bolt, Res.string.ping_real, onPingReal))
            add(NoirServersTool(GlassIcons.Speed, Res.string.ping_tcp, onPingTcp))
        }
        if (canShare) {
            add(NoirServersTool(GlassIcons.Share, Res.string.action_share, onShare))
            add(NoirServersTool(GlassIcons.Qr, Res.string.noir_servers_qr, onShareQr))
        }
        if (profile.isEditable) add(NoirServersTool(GlassIcons.Sliders, Res.string.action_edit, onEdit))
        add(NoirServersTool(GlassIcons.Pencil, Res.string.servers_rename, onRename))
        if (onMoveGroup != null) add(NoirServersTool(GlassIcons.Folder, Res.string.noir_servers_move, onMoveGroup))
        add(NoirServersTool(GlassIcons.Trash, Res.string.action_delete, onDelete, danger = true))
    }
    val tech = if (profile.isCustom) {
        stringResource(Res.string.servers_custom_config)
    } else {
        profile.transportLabel.removeSuffix(NoirServersSingBox)
    }
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            serversEndpoint(profile)?.let { ServersInfo(ltrIsolate(it), GlassIcons.Globe) }
            ServersInfo(NoirType.caps(tech), GlassIcons.Layers, mono = Noir.latin)
            if (subscription != null) {
                ServersInfo(subscription, GlassIcons.Subscriptions, mono = false)
            }
            if (ping != null) {
                ServersInfo(
                    text = if (ping > 0) ltrIsolate("$ping ms") else stringResource(Res.string.glass_timeout),
                    icon = GlassIcons.Bolt,
                    color = noirPingColor(if (ping > 0) ping else -1),
                    mono = ping > 0,
                )
            }
        }
        ServersUse(active, connection) {
            haptics.confirm()
            onUse()
        }
        tools.chunked(4).forEachIndexed { r, line ->
            Row(Modifier.fillMaxWidth()) {
                line.forEachIndexed { i, tool ->
                    ServersToolCell(tool, r * 4 + i, Modifier.weight(1f))
                }
                repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun serversEndpoint(profile: VpnProfile): String? {
    if (profile.isLocked) return null
    val host = profile.address.trim()
    if (host.isEmpty() || profile.port <= 0) return null
    return if (host.contains(':') && !host.startsWith("[")) "[$host]:${profile.port}" else "$host:${profile.port}"
}

@Composable
private fun ServersInfo(
    text: String,
    icon: ImageVector,
    color: Color = Noir.colors.text2,
    mono: Boolean = true,
) {
    val c = Noir.colors
    Row(
        Modifier
            .height(28.dp)
            .clip(NoirShapes.tiny())
            .background(c.raised3)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = c.text3, modifier = Modifier.size(12.dp))
        Text(
            text,
            style = if (mono) NoirType.mono(11.sp).copy(letterSpacing = 0.04.em) else NoirType.caption(12.sp, FontWeight.SemiBold),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 260.dp),
        )
    }
}

@Composable
private fun ServersUse(active: Boolean, connection: ConnectionState, onUse: () -> Unit) {
    val c = Noir.colors
    if (active) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).clip(NoirShapes.pill).background(c.raised3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Icon(GlassIcons.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
            Text(
                stringResource(
                    if (connection == ConnectionState.Connected) Res.string.noir_servers_in_use else Res.string.noir_servers_badge_selected,
                ),
                style = NoirType.label(15.sp, FontWeight.Bold),
                color = c.text,
                maxLines = 1,
            )
        }
    } else {
        NoirButton(
            text = stringResource(if (connection.isActive) Res.string.noir_servers_switch else Res.string.noir_servers_use),
            onClick = onUse,
            kind = NoirButtonKind.Accent,
            height = 46.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ServersToolCell(tool: NoirServersTool, index: Int, modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val haptics = rememberNoirHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pop = remember { Animatable(if (m.animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        delay(m.ms(80 + index * 28).toLong())
        pop.animateTo(1f, m.bouncy())
    }
    val tint = if (tool.danger) c.bad else c.text
    Column(
        modifier
            .graphicsLayer {
                val v = pop.value
                alpha = v.coerceIn(0f, 1f)
                scaleX = 0.7f + 0.3f * v
                scaleY = 0.7f + 0.3f * v
            }
            .noirPress(interaction, 0.9f)
            .clip(NoirShapes.small())
            .clickable(interactionSource = interaction, indication = noirHighlight(), role = Role.Button) {
                haptics.tick()
                tool.onClick()
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (tool.danger) c.bad.copy(alpha = 0.14f) else c.raised3),
            contentAlignment = Alignment.Center,
        ) {
            Icon(tool.icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Text(
            stringResource(tool.label),
            style = NoirType.caption(11.sp, FontWeight.SemiBold),
            color = if (tool.danger) c.bad else c.text2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun ServersUsageBar(fraction: Float, color: Color) {
    val c = Noir.colors
    val m = Noir.motion
    val shown = remember { Animatable(if (m.animate) 0f else fraction) }
    LaunchedEffect(fraction) {
        shown.animateTo(fraction, m.spring(0.9f, 140f))
    }
    Box(Modifier.fillMaxWidth().height(6.dp).clip(NoirShapes.pill).background(c.raised3)) {
        Box(
            Modifier
                .fillMaxWidth(shown.value.coerceIn(0.02f, 1f))
                .fillMaxHeight()
                .clip(NoirShapes.pill)
                .background(color),
        )
    }
}

@Composable
private fun ServersRadar(modifier: Modifier = Modifier) {
    val c = Noir.colors
    val m = Noir.motion
    val sweep = if (m.animate) {
        rememberInfiniteTransition(label = "noir-servers-radar").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(m.ms(5200), easing = LinearEasing), RepeatMode.Restart),
            label = "noir-servers-radar-turn",
        )
    } else {
        null
    }
    val ring = c.line2
    val beam = c.accent
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            val stroke = Stroke(1.dp.toPx())
            for (i in 1..3) drawCircle(ring, radius = r * i / 3f, style = stroke)
            rotate(sweep?.value ?: 300f) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.78f to Color.Transparent,
                        1f to beam.copy(alpha = 0.32f),
                        center = center,
                    ),
                    radius = r,
                )
            }
        }
        Box(
            Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(c.raised2)
                .border(1.dp, c.line2, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(GlassIcons.Server, contentDescription = null, tint = c.text, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun ServersFreeHint(free: String) {
    val c = Noir.colors
    val shape = NoirShapes.small()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(c.accent.copy(alpha = 0.08f))
            .border(1.dp, c.accent.copy(alpha = 0.22f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ServersTag(free, color = c.onAccent, container = c.accent, modifier = Modifier.padding(top = 2.dp))
        Text(stringResource(Res.string.add_free_hint), style = NoirType.body(14.sp), color = c.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ServersAddGroup(title: StringResource, free: String, entries: List<NoirServersAddEntry>) {
    NoirEyebrow(stringResource(title), Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 8.dp))
    NoirCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(0.dp),
    ) {
        entries.forEachIndexed { i, entry ->
            if (i > 0) NoirHairline(Modifier.padding(start = 66.dp))
            ServersAddRow(entry, free)
        }
    }
}

@Composable
private fun ServersAddRow(entry: NoirServersAddEntry, free: String) {
    val c = Noir.colors
    val haptics = rememberNoirHaptics()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noirHighlight(),
                role = Role.Button,
            ) {
                haptics.tick()
                entry.onClick()
            }
            .heightIn(min = 58.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (entry.free) c.accent.copy(alpha = 0.16f) else c.raised3),
            contentAlignment = Alignment.Center,
        ) {
            Icon(entry.icon, contentDescription = null, tint = if (entry.free) c.accent else c.text, modifier = Modifier.size(18.dp))
        }
        Text(
            stringResource(entry.label),
            style = NoirType.body(16.sp, FontWeight.Medium),
            color = c.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (entry.free) {
            ServersTag(free, color = c.onAccent, container = c.accent)
        }
        Icon(GlassIcons.ChevronRight, contentDescription = null, tint = c.text3, modifier = Modifier.size(13.dp))
    }
}
