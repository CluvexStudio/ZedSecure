@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.cluvex.zedsecure.ui.noir

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.data.map.WorldMap
import dev.cluvex.zedsecure.data.net.DnsCheck
import dev.cluvex.zedsecure.data.net.IpDetails
import dev.cluvex.zedsecure.data.net.IpFlags
import dev.cluvex.zedsecure.data.net.IpRegistry
import dev.cluvex.zedsecure.data.net.IpUsage
import dev.cluvex.zedsecure.data.net.NetworkInfo
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.platform.deviceZoneId
import dev.cluvex.zedsecure.platform.fmtLatin
import dev.cluvex.zedsecure.platform.localOffsetMillis
import dev.cluvex.zedsecure.platform.wallTime
import dev.cluvex.zedsecure.platform.zoneOffsetMillis
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.ui.format.ltrIsolate
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import dev.cluvex.zedsecure.ui.map.MapLabel
import dev.cluvex.zedsecure.ui.map.MapPoint
import dev.cluvex.zedsecure.ui.map.WorldMapCanvas
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NoirToolsMapLayout(
    contentPadding: PaddingValues,
    modifier: Modifier,
    countries: List<WorldMap.Country>,
    origin: MapPoint?,
    exit: MapPoint?,
    labels: List<MapLabel>,
    reduceMotion: Boolean,
    vpnOn: Boolean,
    connected: Boolean,
    info: NetworkInfo,
    originCode: String,
    originLabel: String,
    exitCode: String,
    exitLabel: String,
    savedOrigin: Boolean,
    needsVpnOff: Boolean,
    note: StringResource?,
    serverName: String?,
    onRefresh: () -> Unit,
    onDetails: () -> Unit,
) {
    val c = Noir.colors
    NoirPage(
        title = stringResource(Res.string.map_title),
        contentPadding = contentPadding,
        modifier = modifier,
        subtitle = stringResource(Res.string.map_subtitle),
    ) {
        MapStageCard(countries, origin, exit, labels, reduceMotion, connected, info, originLabel, exitLabel)
        if (vpnOn) MapExitPanel(info, exitCode, exitLabel, connected, serverName)
        MapOriginCard(vpnOn, savedOrigin, originCode, originLabel)
        if (needsVpnOff) {
            Text(
                stringResource(Res.string.map_vpn_warning),
                style = NoirType.body(14.sp),
                color = c.bad,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        note?.let {
            Text(
                stringResource(it),
                style = NoirType.body(14.sp),
                color = c.text2,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        MapDetailsLink(onDetails)
        NoirButton(
            text = stringResource(Res.string.map_refresh),
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth(),
            kind = NoirButtonKind.Accent,
            icon = GlassIcons.Refresh,
        )
    }
}

@Composable
private fun mapForwardIcon(): ImageVector =
    GlassIcons.ChevronRight

@Composable
private fun MapStageCard(
    countries: List<WorldMap.Country>,
    origin: MapPoint?,
    exit: MapPoint?,
    labels: List<MapLabel>,
    reduceMotion: Boolean,
    connected: Boolean,
    info: NetworkInfo,
    originLabel: String,
    exitLabel: String,
) {
    val c = Noir.colors
    val shape = NoirShapes.card()
    Box(
        Modifier
            .fillMaxWidth()
            .height(320.dp)
            .clip(shape)
            .background(c.ground)
            .border(1.dp, c.line, shape),
    ) {
        WorldMapCanvas(
            countries = countries,
            origin = origin,
            exit = exit,
            accent = c.accent,
            originColor = c.chalk,
            landColor = c.text,
            reduceMotion = reduceMotion || Noir.motion.reduced,
            labels = labels,
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                NoirType.caps(stringResource(Res.string.map_route)),
                style = NoirType.eyebrow(),
                color = c.text2,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            val ping = info.pingMs
            if (connected && ping != null) {
                NoirToolsPill("$ping ms", container = c.raised.copy(alpha = 0.92f), dot = noirPingColor(ping), numeric = true)
            }
        }
        if (info.loading) {
            Box(Modifier.align(Alignment.Center)) {
                NoirSpinner(size = 34.dp, color = c.accent, stroke = 3.dp)
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (originLabel.isNotBlank()) {
                NoirToolsPill(
                    originLabel.substringBefore(','),
                    modifier = Modifier.weight(1f, fill = false),
                    container = c.raised2.copy(alpha = 0.94f),
                )
            }
            if (exitLabel.isNotBlank()) {
                if (originLabel.isNotBlank()) {
                    Icon(mapForwardIcon(), contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                }
                NoirToolsPill(
                    exitLabel.substringBefore(','),
                    modifier = Modifier.weight(1f, fill = false),
                    color = c.onAccent,
                    container = c.accent,
                )
            }
        }
    }
}

@Composable
private fun MapExitPanel(info: NetworkInfo, exitCode: String, exitLabel: String, connected: Boolean, serverName: String?) {
    val c = Noir.colors
    val p = Noir.prefs
    val code = exitCode.takeIf { it.isNotBlank() }
    val flagColors = rememberFlagColors(code)
    val glowColors = if (p.flagGlow && flagColors.isNotEmpty()) flagColors else listOf(c.accent)
    val shape = NoirShapes.card()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.raised)
            .then(if (p.glow) Modifier.noirGlow(glowColors, p.glowStrength * 0.55f) else Modifier)
            .border(1.dp, c.line, shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            NoirFlag(code, size = 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NoirEyebrow(stringResource(Res.string.map_exit))
                Text(
                    exitLabel.ifBlank { stringResource(if (info.loading) Res.string.map_locating else Res.string.map_unknown) },
                    style = NoirType.title(21.sp),
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (connected) NoirSignal(info.pingMs, height = 16.dp)
        }
        NoirHairline()
        info.isp?.takeIf { it.isNotBlank() }?.let { NoirToolsInfoRow(stringResource(Res.string.map_network), it) }
        NoirToolsInfoRow(stringResource(Res.string.map_ip), info.ipv4 ?: info.ipv6, numeric = true)
        if (connected) {
            NoirToolsInfoRow(stringResource(Res.string.map_ping), info.pingMs?.let { "$it ms" }, numeric = true)
            NoirToolsInfoRow(stringResource(Res.string.map_server), serverName)
        }
    }
}

@Composable
private fun MapOriginCard(vpnOn: Boolean, savedOrigin: Boolean, originCode: String, originLabel: String) {
    val c = Noir.colors
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        shape = NoirShapes.row(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NoirFlag(originCode.takeIf { it.isNotBlank() }, size = 34.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NoirEyebrow(stringResource(if (vpnOn && savedOrigin) Res.string.map_you_saved else Res.string.map_you))
                Text(
                    originLabel.ifBlank { stringResource(if (vpnOn) Res.string.map_no_origin else Res.string.map_unknown) },
                    style = NoirType.headline(16.sp),
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MapDetailsLink(onClick: () -> Unit) {
    val c = Noir.colors
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        shape = NoirShapes.row(),
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(40.dp).clip(NoirShapes.pill).background(c.raised2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(GlassIcons.Globe, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(Res.string.ipd_open),
                    style = NoirType.label(15.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(Res.string.ipd_open_sum),
                    style = NoirType.caption(12.5.sp),
                    color = c.text2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(mapForwardIcon(), contentDescription = null, tint = c.text3, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun NoirToolsIpDetails(
    contentPadding: PaddingValues,
    details: IpDetails,
    originCode: String,
    connected: Boolean,
    serverName: String?,
    pingMs: Int?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Noir.colors
    NoirPage(
        title = stringResource(Res.string.ipd_title),
        contentPadding = contentPadding,
        modifier = modifier,
        subtitle = stringResource(Res.string.ipd_subtitle),
    ) {
        IpHero(details)
        if (details.failed && !details.loading) {
            Text(
                stringResource(Res.string.ipd_failed),
                style = NoirType.body(14.sp),
                color = c.bad,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        if (details.countryCode != null || details.timezone != null) IpLocation(details)
        IpTimezoneNote(details.timezone)
        IpNetwork(details)
        details.flags?.let { IpReputation(it) }
        details.registry?.takeUnless { it.isEmpty }?.let { IpRegistryCard(it, showRange = details.route == null) }
        IpDns(details.dns, connected, details.loading, originCode, details.countryCode)
        IpConnection(pingMs.takeIf { connected }, serverName.takeIf { connected }, details.ipv6)
        if (details.sources.isNotEmpty()) {
            Text(
                stringResource(
                    if (details.viaTunnel) Res.string.ipd_sources_tunnel else Res.string.ipd_sources,
                    details.sources.joinToString(" · "),
                ),
                style = NoirType.caption(12.5.sp),
                color = c.text3,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        NoirButton(
            text = stringResource(Res.string.map_refresh),
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth(),
            kind = NoirButtonKind.Accent,
            icon = GlassIcons.Refresh,
            busy = details.loading,
        )
    }
}

@Composable
private fun IpHero(details: IpDetails) {
    val c = Noir.colors
    val p = Noir.prefs
    val shape = NoirShapes.card()
    val lit = p.glow && details.viaTunnel && details.ip != null
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.raised)
            .then(if (lit) Modifier.noirGlow(listOf(c.accent), p.glowStrength * 0.5f) else Modifier)
            .border(1.dp, c.line, shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                NoirType.caps(stringResource(Res.string.ipd_public_ip)),
                style = NoirType.eyebrow(),
                color = c.text2,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            when {
                details.loading -> NoirSpinner(size = 20.dp, color = c.accent)
                details.ip != null && details.viaTunnel -> NoirToolsPill(
                    stringResource(Res.string.ipd_via_tunnel),
                    color = c.onAccent,
                    container = c.accent,
                )
                details.ip != null -> NoirToolsPill(stringResource(Res.string.ipd_direct))
            }
        }
        val ip = details.ip
        Text(
            ltrIsolate(ip ?: "—"),
            style = NoirType.mono(if (ip != null && ip.contains(':')) 20.sp else 34.sp, FontWeight.SemiBold),
            color = c.text,
            maxLines = 2,
        )
        details.ipv6?.let {
            Text(ltrIsolate(it), style = NoirType.mono(13.sp), color = c.text2, maxLines = 2)
        }
        NoirToolsInfoRow(stringResource(Res.string.ipd_hostname), details.hostname, numeric = true)
    }
}

@Composable
private fun IpLocation(details: IpDetails) {
    val c = Noir.colors
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NoirToolsTile(stringResource(Res.string.ipd_country), Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                details.countryCode?.let { NoirFlag(it, size = 26.dp) }
                Text(
                    ipCountryLabel(details.countryCode, details.country),
                    style = NoirType.headline(16.sp),
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val place = listOfNotNull(details.region, details.city, details.postal).distinct().joinToString(" · ")
            if (place.isNotBlank()) {
                Text(place, style = NoirType.caption(12.5.sp), color = c.text2)
            }
        }
        NoirToolsTile(stringResource(Res.string.ipd_timezone), Modifier.weight(1f).fillMaxHeight()) {
            Text(
                ltrIsolate(details.timezone ?: "—"),
                style = NoirType.mono(14.sp),
                color = c.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ipZoneOf(details.timezone)?.let { zone ->
                Text(
                    stringResource(Res.string.ipd_local_time, ltrIsolate(ipClockIn(zone))),
                    style = NoirType.caption(12.5.sp),
                    color = c.text2,
                )
            }
        }
    }
}

@Composable
private fun IpTimezoneNote(timezone: String?) {
    val c = Noir.colors
    val device = remember { deviceZoneId() }
    val zone = ipZoneOf(timezone) ?: return
    val now = currentTimeMillis()
    if (zoneOffsetMillis(zone, now) == localOffsetMillis(now)) return
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        shape = NoirShapes.row(),
        color = c.warn.copy(alpha = 0.1f),
        outline = c.warn.copy(alpha = 0.32f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(GlassIcons.Timer, contentDescription = null, tint = c.warn, modifier = Modifier.size(18.dp))
            Text(
                stringResource(Res.string.ipd_tz_mismatch, ltrIsolate(device)),
                style = NoirType.body(14.sp),
                color = c.text,
            )
        }
    }
}

@Composable
private fun IpNetwork(details: IpDetails) {
    val rows = buildList<Triple<String, String?, Boolean>> {
        add(Triple(stringResource(Res.string.ipd_isp), details.isp, false))
        details.org?.takeIf { it != details.isp }?.let { add(Triple(stringResource(Res.string.ipd_org), it, false)) }
        details.asn?.let { asn ->
            add(Triple(stringResource(Res.string.ipd_asn), listOfNotNull("AS$asn", details.asnDomain).joinToString(" · "), true))
        }
        details.route?.let { add(Triple(stringResource(Res.string.ipd_range), it, true)) }
        if (details.usage != IpUsage.Unknown) add(Triple(stringResource(Res.string.ipd_usage), ipUsageLabel(details.usage), false))
        val lat = details.latitude
        val lon = details.longitude
        if (lat != null && lon != null) {
            add(Triple(stringResource(Res.string.ipd_coords), "%.4f, %.4f".fmtLatin(lat, lon), true))
        }
    }
    NoirCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NoirEyebrow(stringResource(Res.string.ipd_network))
        rows.forEach { (label, value, numeric) -> NoirToolsInfoRow(label, value, numeric) }
    }
}

@Composable
private fun IpReputation(flags: IpFlags) {
    val c = Noir.colors
    val chips = listOf(
        flags.vpn to if (flags.vpn) {
            flags.vpnService?.let { stringResource(Res.string.ipd_vpn_named, it) } ?: stringResource(Res.string.ipd_vpn_yes)
        } else {
            stringResource(Res.string.ipd_vpn_no)
        },
        flags.proxy to stringResource(if (flags.proxy) Res.string.ipd_proxy_yes else Res.string.ipd_proxy_no),
        flags.tor to stringResource(if (flags.tor) Res.string.ipd_tor_yes else Res.string.ipd_tor_no),
        flags.datacenter to stringResource(if (flags.datacenter) Res.string.ipd_dc_yes else Res.string.ipd_dc_no),
        flags.abuser to stringResource(if (flags.abuser) Res.string.ipd_abuse_yes else Res.string.ipd_abuse_no),
    )
    NoirCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NoirEyebrow(stringResource(Res.string.ipd_reputation))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            chips.forEach { (bad, label) ->
                val tone = if (bad) c.bad else c.good
                NoirToolsPill(label, color = tone, container = tone.copy(alpha = 0.13f), dot = tone)
            }
        }
        Text(stringResource(Res.string.ipd_reputation_note), style = NoirType.caption(12.5.sp), color = c.text2)
    }
}

@Composable
private fun IpRegistryCard(registry: IpRegistry, showRange: Boolean) {
    NoirCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NoirEyebrow(stringResource(Res.string.ipd_registry))
        registry.name?.let { NoirToolsInfoRow(stringResource(Res.string.ipd_reg_name), it, numeric = true) }
        registry.owner?.let { NoirToolsInfoRow(stringResource(Res.string.ipd_reg_owner), it) }
        if (showRange) registry.range?.let { NoirToolsInfoRow(stringResource(Res.string.ipd_range), it, numeric = true) }
        registry.registered?.let { NoirToolsInfoRow(stringResource(Res.string.ipd_reg_date), it, numeric = true) }
        registry.rir?.let { NoirToolsInfoRow(stringResource(Res.string.ipd_reg_rir), it, numeric = true) }
    }
}

@Composable
private fun IpDns(dns: DnsCheck?, connected: Boolean, loading: Boolean, originCode: String, exitCode: String?) {
    val c = Noir.colors
    NoirCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NoirEyebrow(stringResource(Res.string.ipd_dns))
        when {
            !connected -> Text(stringResource(Res.string.ipd_dns_offline), style = NoirType.body(14.sp), color = c.text2)
            dns == null -> Text(
                stringResource(if (loading) Res.string.map_locating else Res.string.ipd_dns_failed),
                style = NoirType.body(14.sp),
                color = c.text2,
            )
            dns.fake -> {
                NoirToolsInfoRow(stringResource(Res.string.ipd_dns_answer), dns.resolverIp, numeric = true)
                NoirToolsPill(stringResource(Res.string.ipd_dns_fake_chip), color = c.onAccent, container = c.accent)
                Text(stringResource(Res.string.ipd_dns_fake), style = NoirType.body(14.sp), color = c.text2)
            }
            else -> {
                val server = listOfNotNull(dns.resolverIp, dns.isp).joinToString(" · ")
                NoirToolsInfoRow(stringResource(Res.string.ipd_dns_resolver), server, numeric = true)
                if (dns.countryCode != null || dns.country != null) {
                    NoirToolsInfoRow(stringResource(Res.string.ipd_dns_country), ipCountryLabel(dns.countryCode, dns.country))
                }
                val origin = originCode.trim().uppercase().takeIf { it.length == 2 }
                val leak = origin != null && dns.countryCode == origin && exitCode != origin
                val sameAsExit = dns.countryCode != null && dns.countryCode == exitCode
                when {
                    leak -> NoirToolsPill(
                        stringResource(Res.string.ipd_dns_leak, ipCountryLabel(origin, null)),
                        color = c.bad,
                        container = c.bad.copy(alpha = 0.13f),
                        dot = c.bad,
                    )
                    origin != null || sameAsExit -> NoirToolsPill(
                        stringResource(Res.string.ipd_dns_ok),
                        color = c.good,
                        container = c.good.copy(alpha = 0.13f),
                        dot = c.good,
                    )
                    else -> NoirToolsPill(stringResource(Res.string.ipd_dns_elsewhere))
                }
            }
        }
    }
}

@Composable
private fun IpConnection(pingMs: Int?, serverName: String?, ipv6: String?) {
    val c = Noir.colors
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NoirToolsTile(stringResource(Res.string.map_ping), Modifier.weight(1f).fillMaxHeight()) {
            Text(
                ltrIsolate(pingMs?.let { "$it ms" } ?: "—"),
                style = NoirType.mono(17.sp, FontWeight.SemiBold),
                color = if (pingMs != null) noirPingColor(pingMs) else c.text,
                maxLines = 1,
            )
        }
        NoirToolsTile(stringResource(Res.string.map_server), Modifier.weight(1f).fillMaxHeight()) {
            Text(
                serverName ?: "—",
                style = NoirType.label(14.sp),
                color = c.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        NoirToolsTile(stringResource(Res.string.ipd_ipv6), Modifier.weight(1f).fillMaxHeight()) {
            Text(
                stringResource(if (ipv6 != null) Res.string.ipd_ipv6_on else Res.string.ipd_ipv6_off),
                style = NoirType.label(14.sp),
                color = c.text,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ipUsageLabel(usage: IpUsage): String = stringResource(
    when (usage) {
        IpUsage.Hosting -> Res.string.ipd_usage_hosting
        IpUsage.Isp -> Res.string.ipd_usage_isp
        IpUsage.Mobile -> Res.string.ipd_usage_mobile
        IpUsage.Business -> Res.string.ipd_usage_business
        IpUsage.Education -> Res.string.ipd_usage_education
        IpUsage.Government -> Res.string.ipd_usage_government
        IpUsage.Unknown -> Res.string.map_unknown
    },
)

private fun ipCountryLabel(code: String?, fallback: String?): String {
    val iso = code?.trim()?.uppercase()?.takeIf { it.length == 2 }
    val localized = iso?.let { dev.cluvex.zedsecure.ui.servers.countryName(it) }?.takeIf { it != iso }
    return localized ?: fallback ?: iso ?: "—"
}

private fun ipZoneOf(id: String?): String? {
    val clean = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return clean.takeIf { zoneOffsetMillis(it, 0L) != null }
}

private fun ipClockIn(zone: String): String {
    val now = currentTimeMillis()
    val time = wallTime(now, zoneOffsetMillis(zone, now) ?: 0)
    return "%02d:%02d".fmtLatin(time.hour, time.minute)
}
