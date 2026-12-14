package dev.cluvex.zedsecure.domain.config

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class SingBoxTuning(
    val muxEnabled: Boolean = false,
    val muxProtocol: String = "h2mux",
    val muxMaxConnections: Int = 4,
    val muxPadding: Boolean = false,
    val brutalEnabled: Boolean = false,
    val brutalUpMbps: Int = 0,
    val brutalDownMbps: Int = 0,
    val tlsFragment: Boolean = false,
    val tlsRecordFragment: Boolean = false,
    val utlsFingerprint: String = "",
    val udpOverTcp: Boolean = false,
) {
    val isEmpty: Boolean
        get() = !muxEnabled && !tlsFragment && !tlsRecordFragment && utlsFingerprint.isBlank() && !udpOverTcp

    companion object {
        val MUX_PROTOCOLS = setOf("vmess", "vless", "trojan", "shadowsocks")

        val UDP_OVER_TCP_PROTOCOLS = setOf("shadowsocks", "socks")

        val QUIC_TYPES = setOf("tuic", "hysteria", "hysteria2")

        val FINGERPRINTS = listOf(
            "chrome", "firefox", "edge", "safari", "360", "qq", "ios", "android", "random", "randomized",
        )

        private val NAIVE_REJECTED_TLS = setOf(
            "utls", "fragment", "record_fragment", "insecure", "alpn", "disable_sni",
            "min_version", "max_version", "cipher_suites", "curve_preferences", "kernel_tx", "kernel_rx",
        )

        fun dialSockopt(config: JsonObject, carrier: String?): Map<String, JsonElement> {
            val entries = listOfNotNull(config["outbounds"] as? JsonArray, config["endpoints"] as? JsonArray)
                .flatten().mapNotNull { it as? JsonObject }
            fun tagOf(o: JsonObject) = (o["tag"] as? JsonPrimitive)?.content
            var hop = entries.firstOrNull { carrier != null && tagOf(it) == carrier } ?: entries.firstOrNull() ?: return emptyMap()
            val seen = mutableListOf<JsonObject>()
            while (seen.none { it === hop }) {
                seen += hop
                val detour = (hop["detour"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: break
                hop = entries.firstOrNull { tagOf(it) == detour } ?: return emptyMap()
            }
            if ((hop["type"] as? JsonPrimitive)?.content in SingBoxJson.GROUP_TYPES) return emptyMap()
            fun flag(key: String) = (hop[key] as? JsonPrimitive)?.content == "true"
            fun seconds(key: String) = (hop[key] as? JsonPrimitive)?.content?.let(::durationSeconds)?.takeIf { it > 0 }
            return buildMap {
                if (flag("tcp_fast_open")) put("tcpFastOpen", JsonPrimitive(true))
                if (flag("tcp_multi_path")) put("tcpMptcp", JsonPrimitive(true))
                if (flag("disable_tcp_keep_alive")) {
                    put("tcpKeepAliveIdle", JsonPrimitive(-1))
                } else {
                    seconds("tcp_keep_alive")?.let { put("tcpKeepAliveIdle", JsonPrimitive(it)) }
                    seconds("tcp_keep_alive_interval")?.let { put("tcpKeepAliveInterval", JsonPrimitive(it)) }
                }
            }
        }

        private val DURATION_PART = Regex("([0-9]+(?:\\.[0-9]+)?)(ns|us|µs|ms|s|m|h|d)")

        internal fun durationSeconds(text: String): Int? {
            val value = text.trim()
            if (value.isEmpty()) return null
            var total = 0.0
            var consumed = 0
            for (match in DURATION_PART.findAll(value)) {
                if (match.range.first != consumed) return null
                consumed = match.range.last + 1
                val amount = match.groupValues[1].toDouble()
                total += amount * when (match.groupValues[2]) {
                    "ns" -> 1e-9
                    "us", "µs" -> 1e-6
                    "ms" -> 1e-3
                    "s" -> 1.0
                    "m" -> 60.0
                    "h" -> 3600.0
                    else -> 86400.0
                }
            }
            if (consumed != value.length) return null
            return total.toInt()
        }

        private val QUIC_REJECTED_TLS = setOf("utls", "fragment", "record_fragment")

        fun dropRejectedTls(fragment: String): String {
            val root = SingBoxJson.parse(fragment) as? JsonObject ?: return fragment
            val outbounds = root["outbounds"] as? JsonArray ?: return fragment
            var changed = false
            val fixed = buildJsonArray {
                outbounds.forEach { element ->
                    val outbound = element as? JsonObject
                    val type = (outbound?.get("type") as? JsonPrimitive)?.content?.lowercase()
                    val rejected = when (type) {
                        "naive" -> NAIVE_REJECTED_TLS
                        in QUIC_TYPES -> QUIC_REJECTED_TLS
                        else -> emptySet()
                    }
                    val tls = outbound?.get("tls") as? JsonObject
                    if (outbound == null || tls == null || rejected.none { it in tls }) {
                        add(element)
                    } else {
                        changed = true
                        add(JsonObject(outbound + ("tls" to JsonObject(tls.filterKeys { it !in rejected }))))
                    }
                }
            }
            return if (changed) SingBoxJson.encode(JsonObject(root + ("outbounds" to fixed))) else fragment
        }

        private const val INNER_PACKET = 1360

        fun insideTunnel(fragment: String): String {
            val root = SingBoxJson.parse(fragment) as? JsonObject ?: return fragment
            val endpoints = root["endpoints"] as? JsonArray ?: return fragment
            val fitted = JsonArray(endpoints.map { (it as? JsonObject)?.let(::fitted) ?: it })
            return if (fitted == endpoints) fragment else SingBoxJson.encode(JsonObject(root + ("endpoints" to fitted)))
        }

        private fun fitted(endpoint: JsonObject): JsonObject {
            fun text(key: String) = (endpoint[key] as? JsonPrimitive)?.content
            return when (text("type")) {
                "wireguard", SingBoxJson.IKEV2_TYPE -> {
                    val mtu = text("mtu")?.toIntOrNull() ?: 0
                    if (mtu in 1..DEFAULT_WIREGUARD_MTU) endpoint else JsonObject(endpoint + ("mtu" to JsonPrimitive(DEFAULT_WIREGUARD_MTU)))
                }
                SingBoxJson.OPENVPN_TYPE ->
                    if ("mss_fix" in endpoint || text("mss_fix_disabled") == "true") endpoint
                    else JsonObject(endpoint + ("mss_fix" to JsonPrimitive(INNER_PACKET)))
                else -> endpoint
            }
        }

        fun apply(fragment: String, tuning: SingBoxTuning): String {
            if (tuning.isEmpty) return fragment
            val root = SingBoxJson.parse(fragment) as? JsonObject ?: return fragment
            val outbounds = root["outbounds"] as? JsonArray ?: return fragment
            val tuned = buildJsonArray {
                outbounds.forEach { element ->
                    val outbound = element as? JsonObject
                    add(if (outbound == null) element else tuning.applyTo(outbound))
                }
            }
            return SingBoxJson.encode(JsonObject(root + ("outbounds" to tuned)))
        }
    }

    private fun applyTo(outbound: JsonObject): JsonObject {
        val type = (outbound["type"] as? JsonPrimitive)?.content?.lowercase() ?: return outbound
        var result = outbound
        if (muxEnabled && type in MUX_PROTOCOLS && "multiplex" !in outbound) {
            result = JsonObject(result + ("multiplex" to multiplex()))
        }
        if (udpOverTcp && type in UDP_OVER_TCP_PROTOCOLS && "udp_over_tcp" !in outbound) {
            result = JsonObject(result + ("udp_over_tcp" to JsonPrimitive(true)))
        }
        tls(outbound)?.let { result = JsonObject(result + ("tls" to it)) }
        return result
    }

    private fun multiplex(): JsonObject = buildJsonObject {
        put("enabled", true)
        put("protocol", muxProtocol)
        if (muxMaxConnections > 0) put("max_connections", muxMaxConnections)
        if (muxPadding) put("padding", true)
        if (brutalEnabled && brutalUpMbps > 0 && brutalDownMbps > 0) {
            put(
                "brutal",
                buildJsonObject {
                    put("enabled", true)
                    put("up_mbps", brutalUpMbps)
                    put("down_mbps", brutalDownMbps)
                },
            )
        }
    }

    private fun tls(outbound: JsonObject): JsonElement? {
        val tls = outbound["tls"] as? JsonObject ?: return null
        if ((tls["enabled"] as? JsonPrimitive)?.content != "true") return null
        val type = (outbound["type"] as? JsonPrimitive)?.content?.lowercase()
        if (type == "naive") return null
        val quic = type in QUIC_TYPES
        var result = tls
        if (!quic && tlsFragment && "fragment" !in tls) result = JsonObject(result + ("fragment" to JsonPrimitive(true)))
        if (!quic && tlsRecordFragment && "record_fragment" !in tls) {
            result = JsonObject(result + ("record_fragment" to JsonPrimitive(true)))
        }
        if (!quic && utlsFingerprint.isNotBlank() && "utls" !in tls) {
            result = JsonObject(
                result + (
                    "utls" to buildJsonObject {
                        put("enabled", true)
                        put("fingerprint", utlsFingerprint)
                    }
                    ),
            )
        }
        return result.takeIf { it != tls }
    }
}
