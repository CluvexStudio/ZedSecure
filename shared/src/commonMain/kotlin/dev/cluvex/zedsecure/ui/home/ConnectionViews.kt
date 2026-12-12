package dev.cluvex.zedsecure.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.core.ConnRoute
import dev.cluvex.zedsecure.core.ConnSite
import dev.cluvex.zedsecure.core.ConnectionFeed
import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.conn_route_block
import dev.cluvex.zedsecure.shared.resources.conn_route_direct
import dev.cluvex.zedsecure.shared.resources.conn_route_dns
import dev.cluvex.zedsecure.shared.resources.conn_route_proxy
import dev.cluvex.zedsecure.shared.resources.copied
import dev.cluvex.zedsecure.shared.resources.logs_no_match
import dev.cluvex.zedsecure.shared.resources.logs_sites_empty
import dev.cluvex.zedsecure.ui.glass.Glass
import dev.cluvex.zedsecure.ui.glass.GlassShapes
import dev.cluvex.zedsecure.ui.glass.glassModule
import dev.cluvex.zedsecure.ui.noir.Noir
import dev.cluvex.zedsecure.ui.noir.NoirShapes
import dev.cluvex.zedsecure.ui.noir.NoirType
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import dev.cluvex.zedsecure.ui.platform.mouseDragScrollVertical
import org.jetbrains.compose.resources.stringResource

internal val ConnDnsBlue = Color(0xFF8FD3FF)

@Composable
fun connRouteLabel(route: ConnRoute): String = stringResource(
    when (route) {
        ConnRoute.Proxy -> Res.string.conn_route_proxy
        ConnRoute.Direct -> Res.string.conn_route_direct
        ConnRoute.Block -> Res.string.conn_route_block
        ConnRoute.Dns -> Res.string.conn_route_dns
    },
)

fun connSiteMeta(site: ConnSite): String = buildList {
    val nets = site.networks.map { it.lowercase() }.sorted().joinToString("+")
    val ports = site.ports.joinToString(",")
    listOf(nets, ports).filter { it.isNotEmpty() }.joinToString(" ").takeIf { it.isNotEmpty() }?.let(::add)
    site.protocol.takeIf { it.isNotBlank() }?.let(::add)
    if (!ConnectionFeed.isStandardOutbound(site.outbound)) add(site.outbound)
    site.app.takeIf { it.isNotBlank() }?.let(::add)
    if (site.hits > 1) add("${site.hits}×")
}.joinToString(" · ")

fun connExport(sites: List<ConnSite>): String = sites.joinToString("\n") { site ->
    val time = LogBus.clock(site.last).substring(0, 8)
    "$time  ${site.route.name.uppercase().padEnd(6)}  ${site.host}  ${connSiteMeta(site)}"
}

fun connMatches(site: ConnSite, query: String): Boolean {
    val needle = query.trim()
    if (needle.isEmpty()) return true
    return site.host.contains(needle, ignoreCase = true) ||
        site.app.contains(needle, ignoreCase = true) ||
        site.outbound.contains(needle, ignoreCase = true)
}

@Composable
fun SitesBody(sites: List<ConnSite>, anySites: Boolean, glass: Boolean, modifier: Modifier) {
    val platform = LocalPlatform.current
    val copiedText = stringResource(Res.string.copied)
    val label = if (glass) Glass.colors.label else MaterialTheme.colorScheme.onSurface
    val muted = if (glass) Glass.colors.label2 else MaterialTheme.colorScheme.onSurfaceVariant
    val proxyTone = if (glass) Glass.colors.tint else MaterialTheme.colorScheme.primary
    val blockTone = if (glass) Glass.colors.red else MaterialTheme.colorScheme.error
    val container = Modifier
        .fillMaxSize()
        .then(
            if (glass) {
                Modifier.glassModule(Glass.colors, GlassShapes.cell)
            } else {
                Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            },
        )
    Box(modifier.then(container)) {
        if (sites.isEmpty()) {
            Text(
                stringResource(if (anySites) Res.string.logs_no_match else Res.string.logs_sites_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
                modifier = Modifier.padding(16.dp),
            )
            return@Box
        }
        val listState = rememberLazyListState()
        val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().mouseDragScrollVertical(listState).padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            items(sites, key = { it.host }) { site ->
                val tone = when (site.route) {
                    ConnRoute.Proxy -> proxyTone
                    ConnRoute.Direct -> muted
                    ConnRoute.Block -> blockTone
                    ConnRoute.Dns -> ConnDnsBlue
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) {
                            platform.copyToClipboard(site.host)
                            platform.toast(copiedText)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                site.host,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                LogBus.clock(site.last).substring(0, 8) + "  " + connSiteMeta(site),
                                style = mono,
                                color = muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Text(
                        connRouteLabel(site.route),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tone,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(tone.copy(alpha = 0.12f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun NoirSitesBody(sites: List<ConnSite>, anySites: Boolean, modifier: Modifier) {
    val c = Noir.colors
    val platform = LocalPlatform.current
    val copiedText = stringResource(Res.string.copied)
    val shape = NoirShapes.row()
    Box(
        modifier
            .fillMaxSize()
            .clip(shape)
            .background(c.raised)
            .border(1.dp, c.line, shape),
    ) {
        if (sites.isEmpty()) {
            Text(
                stringResource(if (anySites) Res.string.logs_no_match else Res.string.logs_sites_empty),
                style = NoirType.body(14.sp),
                color = c.text2,
                modifier = Modifier.padding(16.dp),
            )
            return@Box
        }
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().mouseDragScrollVertical(listState).padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            items(sites, key = { it.host }) { site ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clip(NoirShapes.small())
                        .clickable(role = Role.Button) {
                            platform.copyToClipboard(site.host)
                            platform.toast(copiedText)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val tone = noirRouteTone(site.route)
                    Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                site.host,
                                style = NoirType.body(15.sp, FontWeight.SemiBold),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                LogBus.clock(site.last).substring(0, 8) + "  " + connSiteMeta(site),
                                style = NoirType.mono(11.sp),
                                color = c.text3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    NoirRoutePill(NoirType.caps(connRouteLabel(site.route)), tone)
                }
            }
        }
    }
}

@Composable
internal fun noirRouteTone(route: ConnRoute): Color {
    val c = Noir.colors
    return when (route) {
        ConnRoute.Proxy -> c.accent
        ConnRoute.Direct -> c.text2
        ConnRoute.Block -> c.bad
        ConnRoute.Dns -> ConnDnsBlue
    }
}

@Composable
internal fun NoirRoutePill(text: String, tone: Color, modifier: Modifier = Modifier) {
    val c = Noir.colors
    Box(
        modifier
            .height(24.dp)
            .clip(NoirShapes.pill)
            .background(c.raised2)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = NoirType.eyebrow(10.sp),
            color = tone,
            maxLines = 1,
        )
    }
}
