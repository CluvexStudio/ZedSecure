package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.data.net.SpeedGrade
import dev.cluvex.zedsecure.data.net.SpeedScores
import dev.cluvex.zedsecure.data.net.SpeedTestEngine
import dev.cluvex.zedsecure.data.net.SpeedTestPhase
import dev.cluvex.zedsecure.data.net.SpeedTestState
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.ui.format.ltrIsolate
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin

private val SPEED_STEP_BYTES = listOf(100_000L, 1_000_000L, 10_000_000L, 25_000_000L, 100_000_000L)

@Composable
internal fun NoirToolsSpeedTest(
    st: SpeedTestState,
    contentPadding: PaddingValues,
    modifier: Modifier,
    connected: Boolean,
    viaDefaultRoute: Boolean,
    unsupported: Boolean,
    saveData: Boolean,
    onSaveData: (Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val c = Noir.colors
    val haptics = rememberNoirHaptics()
    var lastPhase by remember { mutableStateOf(st.phase) }
    LaunchedEffect(st.phase) {
        if (st.phase == SpeedTestPhase.Done && lastPhase != SpeedTestPhase.Done) haptics.confirm()
        lastPhase = st.phase
    }
    NoirPage(
        title = stringResource(Res.string.speedtest_title),
        contentPadding = contentPadding,
        modifier = modifier,
        subtitle = stringResource(Res.string.speedtest_subtitle),
    ) {
        if (unsupported) {
            NoirCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.speedtest_unsupported_dns), style = NoirType.body(15.sp), color = c.text2)
            }
        } else {
            SpeedRoute(st, connected, viaDefaultRoute)
            if (!connected) {
                Text(
                    stringResource(Res.string.speedtest_not_connected),
                    style = NoirType.caption(13.sp),
                    color = c.text2,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            SpeedGaugeCard(st)
            if (st.running || st.phase == SpeedTestPhase.Done || st.phase == SpeedTestPhase.Stopped) SpeedSteps(st)
            if (st.hasResults) SpeedResults(st)
            st.scores?.let { SpeedQuality(it) }
            SpeedMetaCard(st)
            SpeedSaveData(saveData, enabled = !st.running, onChange = onSaveData)
            NoirButton(
                text = stringResource(
                    when {
                        st.running -> Res.string.speedtest_stop
                        st.hasResults -> Res.string.speedtest_restart
                        else -> Res.string.speedtest_start
                    },
                ),
                onClick = {
                    if (st.running) {
                        haptics.tick()
                        onStop()
                    } else {
                        haptics.confirm()
                        onStart()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                kind = if (st.running) NoirButtonKind.Danger else NoirButtonKind.Accent,
                icon = when {
                    st.running -> GlassIcons.Stop
                    st.hasResults -> GlassIcons.Refresh
                    else -> GlassIcons.Play
                },
                height = 58.dp,
            )
            Text(
                if (st.bytesUsed > 0) {
                    stringResource(Res.string.speedtest_data_used, ltrIsolate(megabytes(st.bytesUsed))) +
                        " · " + ltrIsolate("${st.elapsedMs / 1000} s")
                } else {
                    stringResource(Res.string.speedtest_data_full)
                },
                style = NoirType.caption(12.5.sp),
                color = c.text3,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun SpeedRoute(st: SpeedTestState, connected: Boolean, viaDefaultRoute: Boolean) {
    val c = Noir.colors
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NoirToolsPill(
            stringResource(
                when {
                    viaDefaultRoute -> Res.string.speedtest_via_default_route
                    connected -> Res.string.speedtest_via_tunnel
                    else -> Res.string.speedtest_via_direct
                },
            ),
            modifier = Modifier.weight(1f, fill = false),
            color = if (connected) c.onAccent else c.text,
            container = if (connected) c.accent else c.raised2,
            dot = if (connected) c.onAccent else c.bad,
        )
        val meta = st.meta
        val colo = meta?.colo
        if (meta != null && colo != null) {
            NoirToolsPill(
                listOfNotNull(colo, meta.coloCity).joinToString(" · "),
                modifier = Modifier.weight(1f, fill = false),
                numeric = true,
            )
        }
    }
}

@Composable
private fun SpeedGaugeCard(st: SpeedTestState) {
    val c = Noir.colors
    val p = Noir.prefs
    val m = Noir.motion
    val pinging = st.phase == SpeedTestPhase.Ping
    val value = when {
        st.running -> if (pinging) st.pingMs ?: 0.0 else st.liveMbps
        st.downloadMbps != null -> st.downloadMbps
        else -> 0.0
    }
    val fraction = if (pinging) value / 300.0 else log10(1.0 + value) / log10(1001.0)
    val sweep by animateFloatAsState(fraction.toFloat().coerceIn(0f, 1f), m.settle(), label = "noir-speed-sweep")
    val tone by animateColorAsState(speedPhaseTone(st.phase), m.settle(), label = "noir-speed-tone")
    val run by animateFloatAsState(st.progress.coerceIn(0f, 1f), m.settle(), label = "noir-speed-run")
    val samples = (if (st.phase == SpeedTestPhase.Upload) st.upSamples else st.downSamples).map { it.mbps.toFloat() }
    val track = c.raised3
    val tickOff = c.line2
    val tip = c.text
    val glow = p.glow
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                NoirType.caps(stringResource(speedPhaseLabel(st.phase))),
                style = NoirType.eyebrow(),
                color = tone,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            st.step?.let { step ->
                Text(
                    ltrIsolate("${speedSizeLabel(step.bytes)} · ${step.done}/${step.count}"),
                    style = NoirType.mono(12.sp),
                    color = c.text2,
                    maxLines = 1,
                )
            }
        }
        Box(Modifier.size(248.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 12.dp.toPx()
                val ring = 14.dp.toPx()
                val inset = stroke / 2f + ring
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)
                val outer = size.minDimension / 2f - 2.dp.toPx()
                val ticks = 30
                for (i in 0..ticks) {
                    val t = i / ticks.toFloat()
                    val a = (135.0 + 270.0 * t) * PI / 180.0
                    val major = i % 5 == 0
                    val inner = outer - (if (major) 8.dp else 4.dp).toPx()
                    val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                    drawLine(
                        color = if (sweep > 0.002f && t <= sweep) tone else tickOff,
                        start = center + dir * inner,
                        end = center + dir * outer,
                        strokeWidth = (if (major) 2.dp else 1.dp).toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                drawArc(
                    color = track,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                if (sweep > 0.002f) {
                    if (glow) {
                        drawArc(
                            color = tone.copy(alpha = 0.16f),
                            startAngle = 135f,
                            sweepAngle = 270f * sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(stroke * 2.4f, cap = StrokeCap.Round),
                        )
                    }
                    drawArc(
                        color = tone,
                        startAngle = 135f,
                        sweepAngle = 270f * sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                    val end = (135.0 + 270.0 * sweep) * PI / 180.0
                    val radius = arcSize.width / 2f
                    drawCircle(
                        color = tip,
                        radius = stroke * 0.28f,
                        center = center + Offset(cos(end).toFloat(), sin(end).toFloat()) * radius,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                NoirToolsLtr {
                    NoirOdometer(
                        if (pinging) value.roundToInt().toString() else speedMbpsLabel(value),
                        style = NoirType.mono(56.sp, FontWeight.SemiBold),
                        color = c.text,
                    )
                }
                Text(
                    stringResource(if (pinging) Res.string.speedtest_ms else Res.string.speedtest_mbps),
                    style = NoirType.label(14.sp),
                    color = c.text2,
                    maxLines = 1,
                )
            }
        }
        SpeedPhaseStrip(st)
        if (samples.isNotEmpty()) {
            val peak = (samples.maxOrNull() ?: 1f).coerceAtLeast(1f)
            val dim = c.text.copy(alpha = 0.2f)
            Canvas(Modifier.fillMaxWidth().height(52.dp)) {
                val shown = samples.takeLast(32)
                val gap = 3.dp.toPx()
                val bar = ((size.width - gap * (shown.size - 1)) / shown.size).coerceIn(2f, 10.dp.toPx())
                shown.forEachIndexed { i, v ->
                    val h = (v / peak * size.height).coerceAtLeast(4.dp.toPx())
                    drawRoundRect(
                        color = if (i == shown.lastIndex) tone else dim,
                        topLeft = Offset(i * (bar + gap), size.height - h),
                        size = Size(bar, h),
                        cornerRadius = CornerRadius(bar / 2f, bar / 2f),
                    )
                }
            }
        }
        if (st.running) {
            Box(Modifier.fillMaxWidth().height(3.dp).clip(NoirShapes.pill).background(track)) {
                Box(Modifier.fillMaxWidth(run).fillMaxHeight().clip(NoirShapes.pill).background(tone))
            }
        }
    }
}

@Composable
private fun SpeedPhaseStrip(st: SpeedTestState) {
    val c = Noir.colors
    val m = Noir.motion
    val order = listOf(SpeedTestPhase.Ping, SpeedTestPhase.Download, SpeedTestPhase.Upload)
    val at = order.indexOf(st.phase)
    val finished = st.phase == SpeedTestPhase.Done
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        order.forEachIndexed { i, phase ->
            val done = finished || (at >= 0 && i < at)
            val now = i == at
            val bar by animateColorAsState(
                when {
                    now -> speedPhaseTone(phase)
                    done -> c.text2
                    else -> c.raised3
                },
                m.settle(),
                label = "noir-speed-phase",
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(NoirShapes.pill).background(bar))
                val ping = st.pingMs
                Text(
                    if (phase == SpeedTestPhase.Ping && ping != null) {
                        stringResource(Res.string.speedtest_ping) + " · " + ltrIsolate("${ping.roundToInt()} ms")
                    } else {
                        stringResource(speedPhaseLabel(phase))
                    },
                    style = NoirType.caption(12.sp, FontWeight.SemiBold),
                    color = when {
                        now -> c.text
                        done -> c.text2
                        else -> c.text3
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SpeedSteps(st: SpeedTestState) {
    val c = Noir.colors
    val upload = st.step?.upload ?: (st.phase == SpeedTestPhase.Upload)
    val sizes = if (upload) SPEED_STEP_BYTES.map { if (it == 100_000_000L) 50_000_000L else it } else SPEED_STEP_BYTES
    val current = st.step?.bytes
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        shape = NoirShapes.row(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NoirEyebrow(stringResource(Res.string.speedtest_steps))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            sizes.forEach { bytes ->
                val active = bytes == current
                val passed = current != null && bytes < current
                Box(
                    Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(NoirShapes.pill)
                        .background(
                            when {
                                active -> c.accent
                                passed -> c.raised3
                                else -> c.raised2
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        ltrIsolate(speedSizeLabel(bytes)),
                        style = NoirType.mono(11.5.sp),
                        color = when {
                            active -> c.onAccent
                            passed -> c.text
                            else -> c.text3
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedResults(st: SpeedTestState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SpeedBigResult(
            "↓ " + stringResource(Res.string.speedtest_download),
            st.downloadMbps,
            speedPhaseTone(SpeedTestPhase.Download),
            Modifier.weight(1f),
        )
        SpeedBigResult(
            "↑ " + stringResource(Res.string.speedtest_upload),
            st.uploadMbps,
            speedPhaseTone(SpeedTestPhase.Upload),
            Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SpeedSmallResult(stringResource(Res.string.speedtest_ping), st.pingMs, Modifier.weight(1f))
        SpeedSmallResult(stringResource(Res.string.speedtest_jitter), st.jitterMs, Modifier.weight(1f))
    }
    if (st.downLoadedPingMs != null || st.upLoadedPingMs != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpeedSmallResult(stringResource(Res.string.speedtest_loaded_down), st.downLoadedPingMs, Modifier.weight(1f))
            SpeedSmallResult(stringResource(Res.string.speedtest_loaded_up), st.upLoadedPingMs, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SpeedBigResult(caption: String, mbps: Double?, tone: Color, modifier: Modifier) {
    val c = Noir.colors
    NoirCard(
        modifier = modifier,
        shape = NoirShapes.row(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.width(22.dp).height(3.dp).clip(NoirShapes.pill).background(tone))
        Spacer(Modifier.height(4.dp))
        Text(
            caption,
            style = NoirType.caption(12.5.sp, FontWeight.SemiBold),
            color = c.text2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        NoirToolsLtr {
            NoirOdometer(
                mbps?.let(::speedMbpsLabel) ?: "—",
                style = NoirType.mono(34.sp, FontWeight.SemiBold),
                color = c.text,
            )
        }
        Text(stringResource(Res.string.speedtest_mbps), style = NoirType.caption(12.sp), color = c.text3)
    }
}

@Composable
private fun SpeedSmallResult(caption: String, ms: Double?, modifier: Modifier) {
    val c = Noir.colors
    NoirCard(
        modifier = modifier,
        shape = NoirShapes.row(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(caption, style = NoirType.caption(12.5.sp), color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            ltrIsolate(ms?.let { "%.1f ms".format(Locale.ROOT, it) } ?: "—"),
            style = NoirType.mono(20.sp, FontWeight.SemiBold),
            color = c.text,
            maxLines = 1,
        )
    }
}

@Composable
private fun SpeedQuality(scores: SpeedScores) {
    val c = Noir.colors
    NoirCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NoirEyebrow(stringResource(Res.string.speedtest_quality))
        listOf(
            stringResource(Res.string.speedtest_streaming) to scores.streaming,
            stringResource(Res.string.speedtest_gaming) to scores.gaming,
            stringResource(Res.string.speedtest_rtc) to scores.rtc,
        ).forEach { (label, grade) ->
            val tone = speedGradeTone(grade)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    style = NoirType.body(14.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(112.dp),
                )
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val level = grade?.ordinal ?: -1
                    repeat(5) { i ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(NoirShapes.pill)
                                .background(if (i <= level) tone else c.raised3),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    speedGradeLabel(grade),
                    style = NoirType.label(13.sp),
                    color = tone,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(66.dp),
                )
            }
        }
    }
}

@Composable
private fun SpeedMetaCard(st: SpeedTestState) {
    val meta = st.meta ?: return
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        shape = NoirShapes.row(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NoirToolsInfoRow(
            stringResource(Res.string.speedtest_server),
            listOfNotNull(meta.colo, meta.coloCity).joinToString(" · "),
            numeric = true,
        )
        meta.clientIp?.let { NoirToolsInfoRow(stringResource(Res.string.map_ip), it, numeric = true) }
        val network = listOfNotNull(meta.network, meta.asn?.let { "AS$it" }).joinToString(" · ")
        if (network.isNotBlank()) NoirToolsInfoRow(stringResource(Res.string.map_network), network, numeric = true)
    }
}

@Composable
private fun SpeedSaveData(saveData: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val c = Noir.colors
    NoirCard(
        modifier = Modifier.fillMaxWidth(),
        shape = NoirShapes.row(),
        onClick = { onChange(!saveData) },
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Res.string.speedtest_save_data), style = NoirType.label(15.sp), color = c.text)
                Text(
                    stringResource(Res.string.speedtest_save_data_sum, (SpeedTestEngine.SAVER_LIMIT_BYTES / 1_000_000).toString()),
                    style = NoirType.caption(12.5.sp),
                    color = c.text2,
                )
            }
            NoirSwitch(checked = saveData, onCheckedChange = onChange, enabled = enabled)
        }
    }
}

@Composable
@ReadOnlyComposable
private fun speedPhaseTone(phase: SpeedTestPhase): Color {
    val c = Noir.colors
    return when (phase) {
        SpeedTestPhase.Ping -> c.amber
        SpeedTestPhase.Upload -> c.chalk
        SpeedTestPhase.Error -> c.bad
        else -> c.accent
    }
}

@Composable
@ReadOnlyComposable
private fun speedGradeTone(grade: SpeedGrade?): Color {
    val c = Noir.colors
    return when (grade) {
        SpeedGrade.Great, SpeedGrade.Good -> c.accent
        SpeedGrade.Average -> c.amber
        SpeedGrade.Poor -> c.warn
        SpeedGrade.Bad -> c.bad
        null -> c.text3
    }
}

@Composable
private fun speedGradeLabel(grade: SpeedGrade?): String = when (grade) {
    SpeedGrade.Bad -> stringResource(Res.string.speedtest_grade_bad)
    SpeedGrade.Poor -> stringResource(Res.string.speedtest_grade_poor)
    SpeedGrade.Average -> stringResource(Res.string.speedtest_grade_average)
    SpeedGrade.Good -> stringResource(Res.string.speedtest_grade_good)
    SpeedGrade.Great -> stringResource(Res.string.speedtest_grade_great)
    null -> "—"
}

private fun speedPhaseLabel(phase: SpeedTestPhase): StringResource = when (phase) {
    SpeedTestPhase.Upload -> Res.string.speedtest_upload
    SpeedTestPhase.Ping -> Res.string.speedtest_ping
    else -> Res.string.speedtest_download
}

private fun speedMbpsLabel(value: Double): String = when {
    value >= 100 -> value.roundToInt().toString()
    value >= 10 -> "%.1f".format(Locale.ROOT, value)
    else -> "%.2f".format(Locale.ROOT, value)
}

private fun speedSizeLabel(bytes: Long): String = when {
    bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
    else -> "${bytes / 1_000} KB"
}

private fun megabytes(bytes: Long): String = "%.1f".format(Locale.ROOT, bytes / 1_000_000.0)
