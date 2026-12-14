package dev.cluvex.zedsecure.ui.noir

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import dev.cluvex.zedsecure.data.map.WorldMap
import dev.cluvex.zedsecure.shared.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal class NoirGlobeDots(
    val x: FloatArray,
    val y: FloatArray,
    val z: FloatArray,
    val country: IntArray,
    val index: Map<String, Int>,
    val anchors: Map<String, FloatArray>,
)

internal object NoirGlobeData {
    private const val POINTS = 18000
    private val lock = Mutex()
    private var cached: NoirGlobeDots? = null

    fun peek(): NoirGlobeDots? = cached

    suspend fun load(): NoirGlobeDots? {
        cached?.let { return it }
        return lock.withLock {
            cached ?: run {
                val countries = WorldMap.countries()
                if (countries.isEmpty()) {
                    null
                } else {
                    withContext(Dispatchers.Default) { runCatching { build(countries) }.getOrNull() }?.also { cached = it }
                }
            }
        }
    }

    private fun build(countries: List<WorldMap.Country>): NoirGlobeDots {
        val boxes = countries.map { c ->
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (r in c.rings) {
                var i = 0
                while (i + 1 < r.size) {
                    minX = min(minX, r[i])
                    maxX = max(maxX, r[i])
                    minY = min(minY, r[i + 1])
                    maxY = max(maxY, r[i + 1])
                    i += 2
                }
            }
            floatArrayOf(minX, minY, maxX, maxY)
        }
        val ox = FloatArray(POINTS)
        val oy = FloatArray(POINTS)
        val oz = FloatArray(POINTS)
        val oc = IntArray(POINTS)
        val golden = PI * (3.0 - sqrt(5.0))
        var n = 0
        for (i in 0 until POINTS) {
            val sy = 1.0 - (i + 0.5) / POINTS * 2.0
            val lat = asin(sy)
            val lon = (i * golden) % (2.0 * PI) - PI
            val px = ((lon * 180.0 / PI + 180.0) / 360.0 * WorldMap.WIDTH).toFloat()
            val py = ((90.0 - lat * 180.0 / PI) / 180.0 * WorldMap.HEIGHT).toFloat()
            var hit = -1
            for (k in countries.indices) {
                val b = boxes[k]
                if (px < b[0] || px > b[2] || py < b[1] || py > b[3]) continue
                if (inside(px, py, countries[k].rings)) {
                    hit = k
                    break
                }
            }
            if (hit < 0) continue
            val cl = cos(lat)
            ox[n] = (cl * sin(lon)).toFloat()
            oy[n] = sy.toFloat()
            oz[n] = (cl * cos(lon)).toFloat()
            oc[n] = hit
            n++
        }
        val anchors = HashMap<String, FloatArray>(countries.size * 2)
        val index = HashMap<String, Int>(countries.size * 2)
        countries.forEachIndexed { i, c ->
            index[c.code] = i
            val lon = c.anchorX / WorldMap.WIDTH * 360f - 180f
            val lat = 90f - c.anchorY / WorldMap.HEIGHT * 180f
            anchors[c.code] = unitOf(lat, lon)
        }
        return NoirGlobeDots(ox.copyOf(n), oy.copyOf(n), oz.copyOf(n), oc.copyOf(n), index, anchors)
    }

    private fun inside(x: Float, y: Float, rings: List<FloatArray>): Boolean {
        var hit = false
        for (r in rings) {
            val n = r.size / 2
            var j = n - 1
            for (i in 0 until n) {
                val xi = r[i * 2]
                val yi = r[i * 2 + 1]
                val xj = r[j * 2]
                val yj = r[j * 2 + 1]
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) hit = !hit
                j = i
            }
        }
        return hit
    }

    private fun unitOf(latDeg: Float, lonDeg: Float): FloatArray {
        val la = latDeg * PI.toFloat() / 180f
        val lo = lonDeg * PI.toFloat() / 180f
        return floatArrayOf(cos(la) * sin(lo), sin(la), cos(la) * cos(lo))
    }
}

internal class NoirFlagGrids(val cols: Int, val rows: Int, private val grids: Map<String, ByteArray>) {
    fun of(code: String?): ByteArray? = code?.trim()?.uppercase()?.let { grids[it] }
}

internal object NoirFlagData {
    private val lock = Mutex()
    private var cached: NoirFlagGrids? = null

    fun peek(): NoirFlagGrids? = cached

    suspend fun load(): NoirFlagGrids? {
        cached?.let { return it }
        return lock.withLock {
            cached ?: runCatching { parse(Res.readBytes("files/map/flaggrid.bin")) }.getOrNull()?.also { cached = it }
        }
    }

    private fun parse(b: ByteArray): NoirFlagGrids {
        require(b.size > 8 && b[0] == 'Z'.code.toByte() && b[1] == 'F'.code.toByte() && b[2] == 'G'.code.toByte() && b[3] == '1'.code.toByte())
        val cols = b[4].toInt() and 0xFF
        val rows = b[5].toInt() and 0xFF
        val count = (b[6].toInt() and 0xFF) or ((b[7].toInt() and 0xFF) shl 8)
        val cell = cols * rows * 3
        var o = 8
        val map = HashMap<String, ByteArray>(count * 2)
        repeat(count) {
            val code = "${b[o].toInt().toChar()}${b[o + 1].toInt().toChar()}"
            o += 2
            map[code] = b.copyOfRange(o, o + cell)
            o += cell
        }
        return NoirFlagGrids(cols, rows, map)
    }
}

@Composable
internal fun rememberNoirGlobeDots(): NoirGlobeDots? {
    val dots by produceState(NoirGlobeData.peek()) { if (value == null) value = NoirGlobeData.load() }
    return dots
}

@Composable
internal fun rememberNoirFlagGrids(): NoirFlagGrids? {
    val grids by produceState(NoirFlagData.peek()) { if (value == null) value = NoirFlagData.load() }
    return grids
}

internal class NoirSceneState {
    var last = -1.0
    var lon = 0.9f
    var lat = 0.38f
    var lit = 0f
    var arc = 0f
    var cur: FloatArray? = null
    var scramble: FloatArray? = null
    var lastScramble = -1.0
    var revealAt = 0.0
    var revealCode: String? = null
    private var seed = 11

    fun step(t: Double): Float {
        val d = if (last < 0.0) 0.0 else (t - last).coerceIn(0.0, 0.1)
        last = t
        return d.toFloat()
    }

    fun rnd(): Float {
        seed = ((seed.toLong() * 16807L) % 2147483647L).toInt()
        return seed / 2147483647f
    }
}

private const val FlagFloor = 0.2f

private val GlobeStars: FloatArray = run {
    var s = 7L
    FloatArray(70 * 3) {
        s = s * 16807L % 2147483647L
        s / 2147483647f
    }
}

private fun wrapAngle(a: Float): Float {
    var v = a
    val tau = (2.0 * PI).toFloat()
    while (v > PI) v -= tau
    while (v < -PI) v += tau
    return v
}

internal fun DrawScope.drawNoirGlobe(
    dots: NoirGlobeDots?,
    s: NoirSceneState,
    t: Double,
    live: Boolean,
    on: Boolean,
    connecting: Boolean,
    exitCode: String?,
    originCode: String?,
    accent: Color,
    ink: Color,
    stars: Boolean,
) {
    val dt = s.step(t)
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return
    if (stars) {
        for (i in 0 until 70) {
            val a = GlobeStars[i * 3 + 2] * (0.35f + 0.25f * sin(t.toFloat() * 1.3f + i))
            drawRect(ink.copy(alpha = a.coerceIn(0f, 1f)), Offset(GlobeStars[i * 3] * w, GlobeStars[i * 3 + 1] * h), Size(1.2f * density, 1.2f * density))
        }
    }
    val exit = exitCode?.uppercase()?.let { dots?.anchors?.get(it) }
    val origin = originCode?.uppercase()?.let { dots?.anchors?.get(it) }
    val ease = if (live) 1f - exp(-dt * 2.4f) else 1f
    if ((on || connecting) && exit != null) {
        val mx = (origin?.get(0) ?: 0f) + exit[0]
        val my = (origin?.get(1) ?: 0f) + exit[1]
        val mz = (origin?.get(2) ?: 0f) + exit[2]
        val len = max(1e-4f, sqrt(mx * mx + my * my + mz * mz))
        val sway = if (live) sin(t.toFloat() * 0.25f) * 0.06f else 0f
        val targetLon = atan2(mx, mz) + sway
        val targetLat = asin((my / len).coerceIn(-1f, 1f)).coerceIn(-0.3f, 0.75f)
        s.lon = wrapAngle(s.lon + wrapAngle(targetLon - s.lon) * ease)
        s.lat += (targetLat - s.lat) * ease
    } else {
        if (live) {
            s.lon = wrapAngle(s.lon + dt * 0.07f)
        } else if (origin != null) {
            s.lon = atan2(origin[0], origin[2])
        }
        s.lat += (0.38f - s.lat) * (if (live) 1f - exp(-dt * 1.5f) else 1f)
    }
    val litEase = if (live) 1f - exp(-dt * 3f) else 1f
    s.lit += ((if (on) 1f else 0f) - s.lit) * litEase
    val arcTarget = when {
        on -> 1f
        connecting -> 0.85f
        else -> 0f
    }
    val arcRate = when {
        !live -> 1f
        on -> 1f - exp(-dt * 4f)
        connecting -> 1f - exp(-dt * 0.9f)
        else -> 1f - exp(-dt * 6f)
    }
    s.arc += (arcTarget - s.arc) * arcRate

    val cx = w / 2f
    val cy = h * 0.55f
    val r = min(w, h) * 0.4f
    val cl = cos(s.lon)
    val sl = sin(s.lon)
    val ca = cos(s.lat)
    val sa = sin(s.lat)
    val lit = s.lit

    drawCircle(
        Brush.radialGradient(
            0.7f to lerp(ink, accent, lit).copy(alpha = 0.1f + 0.12f * lit),
            1f to Color.Transparent,
            center = Offset(cx, cy),
            radius = r * 1.35f,
        ),
        radius = r * 1.35f,
        center = Offset(cx, cy),
    )
    drawCircle(
        Brush.radialGradient(
            0f to Color(0xFF151515),
            1f to Color(0xFF070707),
            center = Offset(cx - r * 0.3f, cy - r * 0.35f),
            radius = r * 1.2f,
        ),
        radius = r,
        center = Offset(cx, cy),
    )

    if (dots != null) {
        val exitIdx = exitCode?.uppercase()?.let { dots.index[it] } ?: -1
        val homeIdx = originCode?.uppercase()?.let { dots.index[it] } ?: -1
        val dim = lerp(ink, Color(0xFF8A8A84), 0.4f)
        val unitPx = density
        for (i in dots.x.indices) {
            val x = dots.x[i]
            val y = dots.y[i]
            val z = dots.z[i]
            val x1 = x * cl - z * sl
            val z1 = x * sl + z * cl
            val y2 = y * ca - z1 * sa
            val z2 = y * sa + z1 * ca
            if (z2 <= 0f) continue
            val sx = cx + r * x1
            val sy = cy - r * y2
            val depth = z2.pow(0.8f)
            val a = 0.16f + 0.74f * depth
            val c = dots.country[i]
            if (c == exitIdx && lit > 0.02f) {
                val d = (1.6f + 0.9f * z2) * unitPx
                drawRect(accent.copy(alpha = (min(1f, a + 0.25f) * lit + a * 0.6f * (1f - lit)).coerceIn(0f, 1f)), Offset(sx - d / 2f, sy - d / 2f), Size(d, d))
            } else {
                val d = (1.1f + 0.6f * z2) * unitPx
                val color = if (c == homeIdx) ink else dim
                val alpha = if (c == homeIdx) a else a * 0.62f
                drawRect(color.copy(alpha = alpha.coerceIn(0f, 1f)), Offset(sx - d / 2f, sy - d / 2f), Size(d, d))
            }
        }
    }

    fun project(px: Float, py: Float, pz: Float, lift: Float): FloatArray {
        val x1 = px * cl - pz * sl
        val z1 = px * sl + pz * cl
        val y2 = py * ca - z1 * sa
        val z2 = py * sa + z1 * ca
        return floatArrayOf(cx + r * lift * x1, cy - r * lift * y2, z2)
    }

    if (origin != null && exit != null && s.arc > 0.01f) {
        val dot = (origin[0] * exit[0] + origin[1] * exit[1] + origin[2] * exit[2]).coerceIn(-1f, 1f)
        val om = acos(dot)
        val so = sin(om).takeIf { it > 1e-4f } ?: 1f
        val reach = min(0.32f, 0.12f + om * 0.18f)
        fun along(u: Float): FloatArray {
            val a = sin((1f - u) * om) / so
            val b = sin(u * om) / so
            val lift = 1f + sin(PI.toFloat() * u) * reach
            return project(a * origin[0] + b * exit[0], a * origin[1] + b * exit[1], a * origin[2] + b * exit[2], lift)
        }
        val steps = 48
        val stroke = 2f * density
        var prev = along(0f)
        for (k in 1..steps) {
            val u = k.toFloat() / steps
            if ((k - 1).toFloat() / steps > s.arc) break
            val next = along(min(u, s.arc))
            if (prev[2] > -0.15f || next[2] > -0.15f) {
                drawLine(
                    accent.copy(alpha = (0.35f + 0.55f * u) * (if (on) 1f else 0.7f)),
                    Offset(prev[0], prev[1]),
                    Offset(next[0], next[1]),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            prev = next
        }
        if (on && live) {
            val q = along(((t * 0.45) % 1.0).toFloat())
            val rr = 9f * density
            drawCircle(
                Brush.radialGradient(0f to Color.White.copy(alpha = 0.95f), 1f to accent.copy(alpha = 0f), center = Offset(q[0], q[1]), radius = rr),
                radius = rr,
                center = Offset(q[0], q[1]),
            )
        }
    }
    if (origin != null) {
        val p = project(origin[0], origin[1], origin[2], 1f)
        if (p[2] > 0f) {
            drawCircle(ink, radius = 3f * density, center = Offset(p[0], p[1]))
            drawCircle(ink.copy(alpha = 0.4f), radius = 7f * density, center = Offset(p[0], p[1]), style = Stroke(1f * density))
        }
    }
    if (exit != null && s.arc > 0.98f && on) {
        val p = project(exit[0], exit[1], exit[2], 1f)
        if (p[2] > 0f) {
            for (k in 0 until 2) {
                val ph = if (live) ((t * 0.6 + k * 0.5) % 1.0).toFloat() else 0.5f
                drawCircle(
                    accent.copy(alpha = 0.7f * (1f - ph)),
                    radius = (4f + ph * 18f) * density,
                    center = Offset(p[0], p[1]),
                    style = Stroke(1.5f * density),
                )
            }
            drawCircle(accent, radius = 3.6f * density, center = Offset(p[0], p[1]))
        }
    }
}

internal fun DrawScope.drawNoirFlag(
    grids: NoirFlagGrids?,
    s: NoirSceneState,
    t: Double,
    live: Boolean,
    on: Boolean,
    connecting: Boolean,
    exitCode: String?,
    accent: Color,
    flash: Boolean,
    topInset: Float,
) {
    val dt = s.step(t)
    val cols = grids?.cols ?: 24
    val rows = grids?.rows ?: 15
    val n = cols * rows
    val cur = s.cur?.takeIf { it.size == n * 3 } ?: FloatArray(n * 3) { 0.13f }.also { s.cur = it }
    val scr = s.scramble?.takeIf { it.size == n * 3 } ?: FloatArray(n * 3) { 0.13f }.also { s.scramble = it }
    val flag = if (on) grids?.of(exitCode) else null
    val code = exitCode?.uppercase()
    if (on && code != s.revealCode) {
        s.revealCode = code
        s.revealAt = t
    } else if (!on) {
        s.revealCode = null
    }
    if (connecting && t - s.lastScramble > 0.09) {
        s.lastScramble = t
        for (i in 0 until n) {
            val v = s.rnd()
            val lime = v > 0.86f
            scr[i * 3] = if (lime) accent.red else 0.1f + v * 0.35f
            scr[i * 3 + 1] = if (lime) accent.green else 0.1f + v * 0.35f
            scr[i * 3 + 2] = if (lime) accent.blue else 0.1f + v * 0.33f
        }
    }
    val w = size.width
    val h = size.height
    val padX = 20f * density
    val bottom = 18f * density
    val pitch = min((w - padX * 2f) / cols, (h - topInset - bottom) / rows)
    if (pitch <= 0f) return
    val gx = (w - pitch * cols) / 2f + pitch / 2f
    val gy = topInset + (h - topInset - bottom - pitch * rows) / 2f + pitch / 2f
    val k = if (live) 1f - exp(-dt * 9f) else 1f
    val amp = if (!live) 0f else if (on) pitch * 0.32f else if (connecting) pitch * 0.18f else pitch * 0.05f
    val tf = t.toFloat()
    val since = (t - s.revealAt).toFloat()
    for (j in 0 until rows) {
        for (i in 0 until cols) {
            val idx = j * cols + i
            val dx = i - (cols - 1) / 2f
            val dy = (j - (rows - 1) / 2f) * 1.4f
            val dist = hypot(dx, dy)
            val delay = if (live) dist * 0.035f else 0f
            var tr: Float
            var tg: Float
            var tb: Float
            if (on && since >= delay) {
                if (flash && live && since < delay + 0.12f) {
                    tr = 1f
                    tg = 1f
                    tb = 1f
                } else if (flag != null) {
                    tr = max((flag[idx * 3].toInt() and 0xFF) / 255f, FlagFloor)
                    tg = max((flag[idx * 3 + 1].toInt() and 0xFF) / 255f, FlagFloor)
                    tb = max((flag[idx * 3 + 2].toInt() and 0xFF) / 255f, FlagFloor)
                } else {
                    val f = 0.55f + 0.45f * ((i + j) % 2)
                    tr = accent.red * f
                    tg = accent.green * f
                    tb = accent.blue * f
                }
            } else if (connecting) {
                tr = scr[idx * 3]
                tg = scr[idx * 3 + 1]
                tb = scr[idx * 3 + 2]
            } else {
                val rip = if (live) max(0f, cos(dist * 0.55f - tf * 1.4f)) * 0.1f else 0f
                tr = 0.13f + rip
                tg = tr
                tb = tr
            }
            cur[idx * 3] += (tr - cur[idx * 3]) * k
            cur[idx * 3 + 1] += (tg - cur[idx * 3 + 1]) * k
            cur[idx * 3 + 2] += (tb - cur[idx * 3 + 2]) * k
            val ph = i * 0.42f + j * 0.1f - tf * 2.3f
            val wave = sin(ph)
            val shade = if (on) 0.8f + 0.2f * cos(ph) else 1f
            val x = gx + i * pitch
            val y = gy + j * pitch + wave * amp
            val rad = pitch * 0.36f * (if (on) 0.92f + 0.08f * cos(ph) else 1f)
            drawCircle(
                Color(
                    (cur[idx * 3] * shade).coerceIn(0f, 1f),
                    (cur[idx * 3 + 1] * shade).coerceIn(0f, 1f),
                    (cur[idx * 3 + 2] * shade).coerceIn(0f, 1f),
                ),
                radius = rad,
                center = Offset(x, y),
            )
        }
    }
}
