package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cluvex.zedsecure.core.ConnRoute
import dev.cluvex.zedsecure.core.ConnSite
import dev.cluvex.zedsecure.core.ConnectionFeed
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.noir_live_routing
import dev.cluvex.zedsecure.shared.resources.noir_live_routing_all
import dev.cluvex.zedsecure.shared.resources.noir_live_routing_wait
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import dev.cluvex.zedsecure.ui.home.NoirRoutePill
import dev.cluvex.zedsecure.ui.home.connRouteLabel
import dev.cluvex.zedsecure.ui.home.noirRouteTone
import org.jetbrains.compose.resources.stringResource

private const val LIVE_ROWS = 5

private val LiveRowHeight = 46.dp

@Composable
internal fun NoirLiveRouting(
    exitCode: String?,
    animate: Boolean,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Noir.colors
    val motion = LocalNoirLook.current.motion
    DisposableEffect(Unit) {
        ConnectionFeed.attach()
        onDispose { ConnectionFeed.detach() }
    }
    val sites by ConnectionFeed.sites.collectAsStateWithLifecycle()
    val rows = remember(sites) { sites.asSequence().filter { it.route != ConnRoute.Dns }.take(LIVE_ROWS).toList() }
    val moving = animate && motion.animate
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                NoirType.caps(stringResource(Res.string.noir_live_routing)),
                style = NoirType.eyebrow(11.sp),
                color = c.text2,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (sites.isNotEmpty()) {
                Row(
                    Modifier
                        .clip(NoirShapes.pill)
                        .clickable(role = Role.Button, onClick = onSeeAll)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(Res.string.noir_live_routing_all), style = NoirType.label(13.sp), color = c.text)
                    Icon(GlassIcons.ChevronRight, contentDescription = null, tint = c.text2, modifier = Modifier.size(12.dp))
                }
            }
        }
        if (rows.isEmpty()) {
            Text(
                stringResource(Res.string.noir_live_routing_wait),
                style = NoirType.body(14.sp),
                color = c.text3,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            return@Column
        }
        LazyColumn(
            userScrollEnabled = false,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (moving) Modifier.animateContentSize(motion.spring(visibilityThreshold = IntSize.VisibilityThreshold)) else Modifier)
                .height(LiveRowHeight * rows.size),
        ) {
            items(rows, key = { it.host }) { site ->
                LiveRow(
                    site = site,
                    exitCode = exitCode,
                    modifier = if (moving) {
                        Modifier.animateItem(
                            fadeInSpec = motion.tween(520, delay = 120),
                            placementSpec = motion.spring(visibilityThreshold = IntOffset.VisibilityThreshold),
                            fadeOutSpec = motion.tween(320),
                        )
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Composable
private fun LiveRow(site: ConnSite, exitCode: String?, modifier: Modifier) {
    val c = Noir.colors
    val tone = noirRouteTone(site.route)
    val base = NoirType.caps(connRouteLabel(site.route))
    val label = if (site.route == ConnRoute.Proxy && exitCode != null) "$base · $exitCode" else base
    Column(modifier.fillMaxWidth().height(LiveRowHeight)) {
        Row(
            Modifier.fillMaxWidth().weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    site.host,
                    style = NoirType.body(15.sp, FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            NoirRoutePill(label, tone)
        }
        NoirHairline()
    }
}
