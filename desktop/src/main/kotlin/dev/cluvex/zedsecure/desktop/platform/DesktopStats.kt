package dev.cluvex.zedsecure.desktop.platform

import dev.cluvex.zedsecure.core.TrafficTags
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.net.HttpURLConnection
import java.net.URL

class DesktopStats(private val metricsPort: Int) {
    companion object {
        @Volatile
        var latestAutoSelect: String? = null
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val meter = DesktopMeter(totals = ::read)
    private val seen = HashMap<String, LongArray>()
    private var down = 0L
    private var up = 0L

    fun start() = meter.start()

    fun stop() = meter.stop()

    private fun read(): Pair<Long, Long>? = runCatching {
        val conn = (URL("http://127.0.0.1:$metricsPort/debug/vars").openConnection() as HttpURLConnection).apply {
            connectTimeout = 800; readTimeout = 800
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val vars = json.parseToJsonElement(body).jsonObject

        latestAutoSelect = vars["autoselect"]?.toString()
        if (dev.cluvex.zedsecure.core.AutoSelect.session.value != null) dev.cluvex.zedsecure.core.AutoSelect.poll()
        add(vars["stats"]?.jsonObject?.get("outbound")?.jsonObject.orEmpty())
    }.getOrNull()

    internal fun add(outbounds: Map<String, JsonElement>): Pair<Long, Long> {
        val moved = outbounds.mapValues { (tag, counters) ->
            val now = longArrayOf(counters.count("downlink"), counters.count("uplink"))
            val last = seen.put(tag, now)
            LongArray(2) { i -> if (last == null || now[i] < last[i]) now[i] else now[i] - last[i] }
        }
        val (newDown, newUp) = TrafficTags.pick(moved)
        down += newDown
        up += newUp
        return down to up
    }

    private fun JsonElement.count(name: String): Long =
        ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
}
