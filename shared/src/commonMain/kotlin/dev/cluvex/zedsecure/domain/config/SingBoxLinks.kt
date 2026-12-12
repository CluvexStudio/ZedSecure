package dev.cluvex.zedsecure.domain.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.io.encoding.Base64

object SingBoxLinks {
    private val SCHEMES = setOf(
        "tuic", "anytls", "hysteria", "naive+https", "naive+quic", "socks4", "socks4a", "snell", "sudoku",
        "juicity", "shadowquic", "mierus", "tt",
    )

    private val FORM_TYPES = setOf(
        "tuic", "anytls", "hysteria", "naive", "socks", "snell", "sudoku", "juicity", "shadowquic", "mieru", "trusttunnel",
    )

    val MIERU_MULTIPLEXING = listOf("MULTIPLEXING_OFF", "MULTIPLEXING_LOW", "MULTIPLEXING_MIDDLE", "MULTIPLEXING_HIGH")
    val MIERU_HANDSHAKES = listOf("HANDSHAKE_STANDARD", "HANDSHAKE_NO_WAIT")

    val QUIC_CONGESTION = listOf("bbr", "cubic", "new_reno")

    val SUDOKU_AEAD = listOf("chacha20-poly1305", "aes-128-gcm", "none")
    val SUDOKU_TABLES = listOf("entropy", "ascii", "up_ascii_down_entropy", "up_entropy_down_ascii")
    val SUDOKU_MASK_MODES = listOf("stream", "poll", "auto", "ws")
    val SUDOKU_MULTIPLEX = listOf("auto", "on")

    private val SUDOKU_READ = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val SUDOKU_WRITE = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
    private val SUDOKU_FLAGS = setOf("x", "hd", "ht")

    val SNELL_OBFS = listOf("none", "http", "tls")
    val SNELL_MODES = listOf("default", "unshaped", "unsafe-raw")

    private const val ECH_BEGIN = "-----BEGIN ECH CONFIGS-----"
    private const val ECH_END = "-----END ECH CONFIGS-----"

    private enum class TlsKind { Tcp, Quic, Naive }

    fun handles(link: String): Boolean {
        val trimmed = link.trim()
        val scheme = trimmed.substringBefore("://", "").lowercase()
        if (scheme !in SCHEMES) return false
        if (scheme == "hysteria") return isHysteria1(trimmed)
        return true
    }

    private fun isHysteria1(link: String): Boolean {
        val rest = link.substringAfter("://")
        val authority = rest.substringBefore('?').substringBefore('#').substringBefore('/')
        val query = queryOf(rest)
        if ('@' in authority) return false
        return query.containsKey("auth") || query.containsKey("obfsParam") || query.containsKey("upmbps") ||
            query.containsKey("protocol") || query.containsKey("peer")
    }

    data class Parsed(val name: String, val outbound: JsonObject) {
        val fragment: String get() = SingBoxJson.encode(buildJsonObject { putJsonArray("outbounds") { add(outbound) } })
    }

    fun parse(link: String): Parsed {
        val trimmed = link.trim()
        val scheme = trimmed.substringBefore("://", "").lowercase()
        if (scheme == "sudoku") return sudoku(sudokuFields(trimmed))
        if (scheme == "mierus") return mierus(trimmed)
        if (scheme == "tt") return trustTunnel(trimmed)
        val parts = LinkParts.of(trimmed.substringAfter("://"))
        if (parts.host.isBlank()) throw ConfigParseException("Invalid $scheme link")
        val name = parts.fragment.ifBlank { "${parts.host}:${parts.port ?: ""}".trimEnd(':') }
        val q = parts.query
        val outbound = when (scheme) {
            "tuic" -> buildJsonObject {
                put("type", "tuic")
                put("tag", name)
                server(parts, 443)
                val (uuid, password) = splitCredentials(parts.userInfo)
                if (uuid.isBlank()) throw ConfigParseException("Invalid tuic link: no uuid")
                put("uuid", uuid)
                (password.ifBlank { q["password"].orEmpty() }).takeIf { it.isNotBlank() }?.let { put("password", it) }
                q["congestion_control"]?.takeIf { it.isNotBlank() }?.let { put("congestion_control", it) }
                (q["udp_relay_mode"] ?: q["udp-relay-mode"])?.takeIf { it.isNotBlank() }?.let { put("udp_relay_mode", it) }
                if (q["udp_over_stream"]?.truthy() == true) put("udp_over_stream", true)
                if ((q["zero_rtt_handshake"] ?: q["reduce_rtt"])?.truthy() == true) put("zero_rtt_handshake", true)
                q["heartbeat"]?.takeIf { it.isNotBlank() }?.let { put("heartbeat", duration(it)) }
                tls(q, TlsKind.Quic, alpnDefault = "h3")
            }
            "anytls" -> buildJsonObject {
                put("type", "anytls")
                put("tag", name)
                server(parts, 443)
                val password = parts.userInfo.ifBlank { q["password"].orEmpty() }
                if (password.isBlank()) throw ConfigParseException("Invalid anytls link: no password")
                put("password", password)
                q["idle_session_check_interval"]?.takeIf { it.isNotBlank() }?.let { put("idle_session_check_interval", duration(it)) }
                q["idle_session_timeout"]?.takeIf { it.isNotBlank() }?.let { put("idle_session_timeout", duration(it)) }
                q["min_idle_session"]?.toIntOrNull()?.takeIf { it > 0 }?.let { put("min_idle_session", it) }
                tls(q, TlsKind.Tcp)
            }
            "hysteria" -> buildJsonObject {
                put("type", "hysteria")
                put("tag", name)
                server(parts, 443)
                q["mport"]?.takeIf { it.isNotBlank() }?.let { ports ->
                    putJsonArray("server_ports") {
                        (SingBoxConvert.portRangesOf(ports) ?: ports.split(',').map { it.trim().replace('-', ':') }).forEach { add(it) }
                    }
                }
                (q["hop_interval"] ?: q["hopInterval"])?.takeIf { it.isNotBlank() }?.let { put("hop_interval", duration(it)) }
                (q["auth"] ?: q["auth_str"])?.takeIf { it.isNotEmpty() }?.let { put("auth_str", it) }
                put("up_mbps", q["upmbps"]?.toIntOrNull() ?: 10)
                put("down_mbps", q["downmbps"]?.toIntOrNull() ?: 50)
                (q["obfsParam"] ?: q["obfs"])?.takeIf { it.isNotBlank() && it != "xplus" }?.let { put("obfs", it) }
                q["recv_window_conn"]?.toLongOrNull()?.takeIf { it > 0 }?.let { put("recv_window_conn", it) }
                q["recv_window"]?.toLongOrNull()?.takeIf { it > 0 }?.let { put("recv_window", it) }
                if (q["disable_mtu_discovery"]?.truthy() == true) put("disable_mtu_discovery", true)
                val tlsQuery = q.toMutableMap()
                q["peer"]?.let { tlsQuery["sni"] = it }
                tls(tlsQuery, TlsKind.Quic, alpnDefault = "hysteria")
            }
            "juicity" -> buildJsonObject {
                put("type", "juicity")
                put("tag", name)
                server(parts, 443)
                val (uuid, password) = splitCredentials(parts.userInfo)
                if (uuid.isBlank()) throw ConfigParseException("Invalid juicity link: no uuid")
                put("uuid", uuid)
                (password.ifBlank { q["password"].orEmpty() }).takeIf { it.isNotBlank() }?.let { put("password", it) }
                q["congestion_control"]?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { put("congestion_control", it) }
                q["pinned_certchain_sha256"]?.trim()?.takeIf { it.isNotBlank() }?.let { put("pinned_certchain_sha256", it) }
                val tq = q.toMutableMap()
                q["skipVerify"]?.let { tq.getOrPut("allow_insecure") { it } }
                tls(tq, TlsKind.Quic)
            }
            "shadowquic" -> buildJsonObject {
                put("type", "shadowquic")
                put("tag", name)
                server(parts, 443)
                val (user, password) = splitCredentials(parts.userInfo)
                if (user.isBlank() || password.isBlank()) throw ConfigParseException("Invalid shadowquic link: no username or password")
                put("username", user)
                put("password", password)
                (q["sni"] ?: q["server_name"] ?: q["peer"])?.trim()?.takeIf { it.isNotBlank() }?.let { put("server_name", it) }
                q["alpn"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
                    ?.let { alpn -> putJsonArray("alpn") { alpn.forEach { add(it) } } }
                if ((q["zero_rtt"] ?: q["zero-rtt"])?.truthy() == true) put("zero_rtt", true)
                if ((q["udp_over_stream"] ?: q["over_stream"] ?: q["over-stream"])?.truthy() == true) put("udp_over_stream", true)
                q["congestion_control"]?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { put("congestion_control", it) }
            }
            "naive+https", "naive+quic" -> buildJsonObject {
                put("type", "naive")
                put("tag", name)
                server(parts, 443)
                val (user, password) = splitCredentials(parts.userInfo)
                if (user.isNotBlank()) put("username", user)
                if (password.isNotBlank()) put("password", password)
                (q["insecure-concurrency"] ?: q["insecure_concurrency"])?.toIntOrNull()?.takeIf { it > 0 }
                    ?.let { put("insecure_concurrency", it) }
                (q["extra-headers"] ?: q["extra_headers"])?.let { headersOf(it) }?.takeIf { it.isNotEmpty() }?.let { headers ->
                    putJsonObject("extra_headers") { headers.forEach { (k, v) -> put(k, v) } }
                }
                if (scheme == "naive+quic") {
                    put("quic", true)
                    q["quic_congestion_control"]?.takeIf { it.isNotBlank() }?.let { put("quic_congestion_control", it) }
                }
                tls(q, TlsKind.Naive)
            }
            "socks4", "socks4a" -> buildJsonObject {
                put("type", "socks")
                put("tag", name)
                server(parts, 1080)
                put("version", if (scheme == "socks4a") "4a" else "4")
                parts.userInfo.substringBefore(':').takeIf { it.isNotBlank() }?.let { put("username", it) }
            }
            "snell" -> buildJsonObject {
                put("type", "snell")
                put("tag", name)
                server(parts, 443)
                val psk = parts.userInfo.ifBlank { q["psk"].orEmpty() }
                if (psk.isBlank()) throw ConfigParseException("Invalid snell link: no psk")
                val version = q["version"]?.trim()?.ifEmpty { null }?.let { it.toIntOrNull() ?: -1 } ?: 4
                if (version != 4 && version != 6) throw ConfigParseException("Snell version $version is not supported, use 4 or 6")
                put("version", version)
                put("psk", psk)
                q["userkey"]?.takeIf { it.isNotBlank() }?.let { put("userkey", it) }
                if (q["reuse"]?.truthy() == true) put("reuse", true)
                q["network"]?.lowercase()?.split(',')?.map { it.trim() }?.filter { it == "tcp" || it == "udp" }?.distinct()
                    ?.takeIf { it.isNotEmpty() }?.let { networks ->
                        if (networks.size == 1) put("network", networks.single()) else putJsonArray("network") { networks.forEach { add(it) } }
                    }
                if (version == 4) {
                    (q["obfs"] ?: q["obfs_mode"])?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { mode ->
                        if (mode !in SNELL_OBFS) throw ConfigParseException("Unknown snell obfs \"$mode\"")
                        put("obfs_mode", mode)
                    }
                    (q["obfs-host"] ?: q["obfs_host"])?.takeIf { it.isNotBlank() }?.let { put("obfs_host", it.trim()) }
                } else {
                    q["mode"]?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { mode ->
                        if (mode !in SNELL_MODES) throw ConfigParseException("Unknown snell mode \"$mode\"")
                        put("mode", mode)
                    }
                }
            }
            else -> throw ConfigParseException("Unsupported link scheme")
        }
        return Parsed(name, outbound)
    }

    fun formEditable(outbound: JsonObject): Boolean = formExtras(outbound) != null

    fun formExtras(outbound: JsonObject): JsonObject? {
        val type = outbound.str("type") ?: return null
        if (type !in FORM_TYPES) return null
        val name = outbound.str("tag") ?: "server"
        val link = build(outbound, name) ?: return null
        val back = runCatching { parse(link).outbound }.getOrNull() ?: return null
        return extrasOf(meaningful(JsonObject(outbound + ("tag" to JsonPrimitive(name)))), meaningful(back))
    }

    fun fragmentExtras(fragmentJson: String): JsonObject? {
        val outbound = singleOutbound(fragmentJson) ?: return null
        return formExtras(outbound)?.takeIf { it.isNotEmpty() }
    }

    fun withExtras(fragmentJson: String, extras: JsonObject): String {
        if (extras.isEmpty()) return fragmentJson
        val root = runCatching { Json.parseToJsonElement(Jsonc.strip(fragmentJson)) }.getOrNull() as? JsonObject ?: return fragmentJson
        val outbounds = root["outbounds"] as? JsonArray ?: return fragmentJson
        val outbound = outbounds.singleOrNull() as? JsonObject ?: return fragmentJson
        val merged = JsonObject(root + ("outbounds" to JsonArray(listOf(fillMissing(outbound, extras)))))
        return SingBoxJson.encode(merged)
    }

    private fun singleOutbound(fragmentJson: String): JsonObject? {
        val root = runCatching { Json.parseToJsonElement(Jsonc.strip(fragmentJson)) }.getOrNull() as? JsonObject ?: return null
        if (root.containsKey("endpoints")) return null
        return (root["outbounds"] as? JsonArray)?.singleOrNull() as? JsonObject
    }

    private fun fillMissing(target: JsonObject, extras: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(target)
        for ((key, value) in extras) {
            val have = out[key]
            out[key] = when {
                have == null -> value
                have is JsonObject && value is JsonObject -> fillMissing(have, value)
                else -> have
            }
        }
        return JsonObject(out)
    }

    private fun meaningful(element: JsonObject): JsonObject = JsonObject(
        element.mapNotNull { (key, value) ->
            val kept = when (value) {
                is JsonObject -> meaningful(value).takeIf { it.isNotEmpty() }
                is JsonArray -> value.takeIf { it.isNotEmpty() }
                is JsonNull -> null
                is JsonPrimitive -> value.takeUnless {
                    (!it.isString && it.booleanOrNull == false) || (it.isString && it.content.isEmpty())
                }
            }
            kept?.let { key to it }
        }.toMap(),
    )

    private fun extrasOf(original: JsonObject, back: JsonObject): JsonObject? {
        val extras = LinkedHashMap<String, JsonElement>()
        for ((key, value) in original) {
            val mirror = back[key]
            when {
                mirror == null -> extras[key] = value
                value is JsonObject && mirror is JsonObject -> {
                    val inner = extrasOf(value, mirror) ?: return null
                    if (inner.isNotEmpty()) extras[key] = inner
                }
                !sameValue(value, mirror) -> return null
            }
        }
        return JsonObject(extras)
    }

    private fun sameValue(a: JsonElement, b: JsonElement): Boolean = when {
        a is JsonPrimitive && b is JsonPrimitive -> a.content == b.content
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { sameValue(a[it], b[it]) }
        else -> a == b
    }

    fun build(outbound: JsonObject, name: String): String? {
        val type = outbound.str("type") ?: return null
        if (type == "mieru") return mierusLink(outbound, name)
        val server = outbound.str("server") ?: return null
        val port = outbound.int("server_port") ?: return null
        val host = if (':' in server && !server.startsWith("[")) "[$server]" else server
        val tls = outbound["tls"] as? JsonObject
        val fragment = "#" + encode(name)
        fun queryString(query: List<Pair<String, String>>) =
            if (query.isEmpty()) "" else "?" + query.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
        return when (type) {
            "tuic" -> {
                val uuid = outbound.str("uuid") ?: return null
                val password = outbound.str("password").orEmpty()
                val query = mutableListOf<Pair<String, String>>()
                outbound.str("congestion_control")?.let { query += "congestion_control" to it }
                outbound.str("udp_relay_mode")?.let { query += "udp_relay_mode" to it }
                if (outbound.bool("udp_over_stream") == true) query += "udp_over_stream" to "1"
                if (outbound.bool("zero_rtt_handshake") == true) query += "zero_rtt_handshake" to "1"
                outbound.str("heartbeat")?.let { query += "heartbeat" to it }
                tlsQuery(tls, query, TlsKind.Quic, sniKey = "sni")
                "tuic://${encode(uuid)}:${encode(password)}@$host:$port${queryString(query)}$fragment"
            }
            "anytls" -> {
                val password = outbound.str("password") ?: return null
                val query = mutableListOf<Pair<String, String>>()
                outbound.str("idle_session_check_interval")?.let { query += "idle_session_check_interval" to it }
                outbound.str("idle_session_timeout")?.let { query += "idle_session_timeout" to it }
                outbound.int("min_idle_session")?.let { query += "min_idle_session" to it.toString() }
                tlsQuery(tls, query, TlsKind.Tcp, sniKey = "sni")
                "anytls://${encode(password)}@$host:$port${queryString(query)}$fragment"
            }
            "hysteria" -> {
                val query = mutableListOf<Pair<String, String>>()
                outbound.str("auth_str")?.let { query += "auth" to it }
                outbound.int("up_mbps")?.let { query += "upmbps" to it.toString() }
                outbound.int("down_mbps")?.let { query += "downmbps" to it.toString() }
                outbound.str("obfs")?.let { query += "obfsParam" to it }
                (outbound["server_ports"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { ports -> query += "mport" to ports.joinToString(",") { p -> p.replace(':', '-').let { r -> if (r.substringBefore('-') == r.substringAfter('-')) r.substringBefore('-') else r } } }
                outbound.str("hop_interval")?.let { query += "hop_interval" to it }
                outbound.long("recv_window_conn")?.let { query += "recv_window_conn" to it.toString() }
                outbound.long("recv_window")?.let { query += "recv_window" to it.toString() }
                if (outbound.bool("disable_mtu_discovery") == true) query += "disable_mtu_discovery" to "1"
                tlsQuery(tls, query, TlsKind.Quic, sniKey = "peer")
                "hysteria://$host:$port${queryString(query)}$fragment"
            }
            "naive" -> {
                val quic = outbound.bool("quic") == true
                val scheme = if (quic) "naive+quic" else "naive+https"
                val user = outbound.str("username")
                val password = outbound.str("password")
                val credentials = when {
                    user != null && password != null -> "${encode(user)}:${encode(password)}@"
                    user != null -> "${encode(user)}@"
                    password != null -> ":${encode(password)}@"
                    else -> ""
                }
                val query = mutableListOf<Pair<String, String>>()
                outbound.int("insecure_concurrency")?.let { query += "insecure-concurrency" to it.toString() }
                (outbound["extra_headers"] as? JsonObject)?.takeIf { it.isNotEmpty() }?.let { headers ->
                    query += "extra-headers" to headers.entries.joinToString("\r\n") { (k, v) -> "$k: ${(v as? JsonPrimitive)?.contentOrNull.orEmpty()}" }
                }
                if (quic) outbound.str("quic_congestion_control")?.let { query += "quic_congestion_control" to it }
                tlsQuery(tls, query, TlsKind.Naive, sniKey = "sni")
                "$scheme://$credentials$host:$port${queryString(query)}$fragment"
            }
            "socks" -> {
                val version = outbound.str("version") ?: return null
                val scheme = when (version) {
                    "4" -> "socks4"
                    "4a" -> "socks4a"
                    else -> return null
                }
                val user = outbound.str("username")?.let { "${encode(it)}@" }.orEmpty()
                "$scheme://$user$host:$port$fragment"
            }
            "trusttunnel" -> {
                val lines = when (val cert = tls?.get("certificate")) {
                    is JsonArray -> cert.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    is JsonPrimitive -> cert.contentOrNull?.lines()
                    else -> null
                }
                TrustTunnelLink.encode(
                    TrustTunnelLink.Endpoint(
                        hostname = tls?.str("server_name") ?: server,
                        addresses = listOf("$host:$port"),
                        customSni = null,
                        username = outbound.str("username"),
                        password = outbound.str("password"),
                        skipVerification = tls?.bool("insecure") == true,
                        certificate = lines?.let { TrustTunnelLink.derOf(it) },
                        http3 = outbound.bool("quic") == true,
                        name = name,
                    ),
                )
            }
            "juicity" -> {
                val uuid = outbound.str("uuid") ?: return null
                val password = outbound.str("password").orEmpty()
                val query = mutableListOf<Pair<String, String>>()
                outbound.str("congestion_control")?.let { query += "congestion_control" to it }
                tls?.str("server_name")?.let { query += "sni" to it }
                if (tls?.bool("insecure") == true) query += "allow_insecure" to "1"
                outbound.str("pinned_certchain_sha256")?.let { query += "pinned_certchain_sha256" to it }
                "juicity://${encode(uuid)}:${encode(password)}@$host:$port${queryString(query)}$fragment"
            }
            "shadowquic" -> {
                val user = outbound.str("username") ?: return null
                val password = outbound.str("password") ?: return null
                val query = mutableListOf<Pair<String, String>>()
                outbound.str("server_name")?.let { query += "sni" to it }
                (outbound["alpn"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.takeIf { it.isNotEmpty() }?.let { query += "alpn" to it.joinToString(",") }
                if (outbound.bool("zero_rtt") == true) query += "zero_rtt" to "1"
                if (outbound.bool("udp_over_stream") == true) query += "udp_over_stream" to "1"
                outbound.str("congestion_control")?.let { query += "congestion_control" to it }
                "shadowquic://${encode(user)}:${encode(password)}@$host:$port${queryString(query)}$fragment"
            }
            "sudoku" -> {
                val key = outbound.str("key") ?: return null
                val mask = outbound["http_mask"] as? JsonObject
                val fields = linkedMapOf("n" to name, "h" to server, "p" to port.toString(), "k" to key)
                fields["a"] = when (val table = outbound.str("table_type")) {
                    null, "prefer_ascii" -> "ascii"
                    "prefer_entropy" -> "entropy"
                    else -> table
                }
                outbound.str("aead_method")?.let { fields["e"] = it }
                if (outbound.bool("enable_pure_downlink") == false) fields["x"] = "1"
                outbound.str("custom_table")?.let { fields["t"] = it }
                (outbound["custom_tables"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.takeIf { it.isNotEmpty() }?.let { fields["ts"] = it.joinToString(",") }
                (mask?.str("multiplex") ?: outbound.str("multiplex"))?.let { fields["hx"] = it }
                if (mask != null) {
                    if (mask.bool("enabled") == false) fields["hd"] = "1"
                    mask.str("mode")?.let { fields["hm"] = it }
                    mask.str("host")?.let { fields["hh"] = it }
                    mask.str("path_root")?.let { fields["hy"] = it }
                    if ((mask["tls"] as? JsonObject)?.bool("enabled") == true) fields["ht"] = "1"
                }
                sudokuLink(fields)
            }
            "snell" -> {
                val psk = outbound.str("psk") ?: return null
                val version = outbound.int("version") ?: return null
                if (version != 4 && version != 6) return null
                val query = mutableListOf("version" to version.toString())
                outbound.str("userkey")?.let { query += "userkey" to it }
                if (outbound.bool("reuse") == true) query += "reuse" to "1"
                when (val network = outbound["network"]) {
                    is JsonPrimitive -> network.contentOrNull?.takeIf { it.isNotBlank() }?.let { query += "network" to it }
                    is JsonArray -> network.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.takeIf { it.isNotEmpty() }
                        ?.let { query += "network" to it.joinToString(",") }
                    else -> Unit
                }
                if (version == 4) {
                    outbound.str("obfs_mode")?.let { query += "obfs" to it }
                    outbound.str("obfs_host")?.let { query += "obfs-host" to it }
                } else {
                    outbound.str("mode")?.let { query += "mode" to it }
                }
                "snell://${encode(psk)}@$host:$port${queryString(query)}$fragment"
            }
            else -> null
        }
    }

    private fun mierus(link: String): Parsed {
        val rest = link.substringAfter("://")
        val label = percentDecode(rest.substringAfter('#', "")).trim()
        val main = rest.substringBefore('#')
        val authority = main.substringBefore('?').substringBefore('/')
        val userInfo = if ('@' in authority) percentDecode(authority.substringBeforeLast('@')) else ""
        val hostPort = authority.substringAfterLast('@')
        val bracketed = hostPort.startsWith("[")
        val host = if (bracketed) hostPort.substringAfter('[').substringBefore(']') else hostPort.substringBefore(':')
        if (host.isBlank()) throw ConfigParseException("Invalid mierus link: no host")
        val authorityPort = (if (bracketed) hostPort.substringAfter("]:", "") else hostPort.substringAfter(':', "")).toIntOrNull()
        val user = userInfo.substringBefore(':')
        val password = userInfo.substringAfter(':', "")
        if (user.isBlank() || password.isBlank()) throw ConfigParseException("Invalid mierus link: no username or password")
        val pairs = main.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
            .map { percentDecode(it.substringBefore('=')) to percentDecode(it.substringAfter('=', "")).trim() }
        fun first(key: String) = pairs.firstOrNull { it.first == key }?.second?.takeIf { it.isNotEmpty() }
        val ports = pairs.filter { it.first == "port" }.map { it.second }
        val protocols = pairs.filter { it.first == "protocol" }.map { it.second.uppercase() }
        val bindings = ports.mapIndexed { i, port -> port to (protocols.getOrNull(i) ?: "TCP") }.filter { it.first.isNotEmpty() }
        val transport = if (bindings.isEmpty() || bindings.any { it.second == "TCP" }) "TCP" else "UDP"
        val chosen = bindings.filter { it.second == transport }.map { it.first }.ifEmpty { listOfNotNull(authorityPort?.toString()) }
        if (chosen.isEmpty()) throw ConfigParseException("Invalid mierus link: no port")
        val name = label.ifBlank { first("profile") ?: host }
        val outbound = buildJsonObject {
            put("type", "mieru")
            put("tag", name)
            put("server", host)
            val single = chosen.singleOrNull()?.toIntOrNull()?.takeIf { it in 1..65535 }
            if (single != null) {
                put("server_port", single)
            } else {
                putJsonArray("server_ports") { chosen.forEach { add(it) } }
            }
            put("transport", transport)
            put("username", user)
            put("password", password)
            first("multiplexing")?.let { put("multiplexing", it) }
            first("handshake-mode")?.let { put("handshake_mode", it) }
            first("traffic-pattern")?.let { put("traffic_pattern", it) }
            first("mtu")?.toIntOrNull()?.let { put("mtu", it) }
        }
        return Parsed(name, outbound)
    }

    private fun mierusLink(outbound: JsonObject, name: String): String? {
        val server = outbound.str("server") ?: return null
        val user = outbound.str("username") ?: return null
        val password = outbound.str("password") ?: return null
        val host = if (':' in server && !server.startsWith("[")) "[$server]" else server
        val transport = if (outbound.str("transport")?.uppercase() == "UDP") "UDP" else "TCP"
        val ports = buildList {
            outbound.int("server_port")?.let { add(it.toString()) }
            (outbound["server_ports"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                ?.filter { it.isNotEmpty() }?.forEach { add(it.replace(':', '-')) }
        }.distinct()
        if (ports.isEmpty()) return null
        val query = mutableListOf("profile" to name)
        outbound.int("mtu")?.let { query += "mtu" to it.toString() }
        outbound.str("multiplexing")?.let { query += "multiplexing" to it }
        outbound.str("handshake_mode")?.let { query += "handshake-mode" to it }
        outbound.str("traffic_pattern")?.let { query += "traffic-pattern" to it }
        ports.forEach {
            query += "port" to it
            query += "protocol" to transport
        }
        return "mierus://${encode(user)}:${encode(password)}@$host?" + query.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }

    private fun trustTunnel(link: String): Parsed {
        val endpoint = TrustTunnelLink.decode(link)
        val address = endpoint.addresses.firstOrNull()
            ?: throw ConfigParseException("This TrustTunnel link only has a subscription address, which is not supported")
        val bracketed = address.startsWith("[")
        val host = if (bracketed) address.substringAfter('[').substringBefore(']') else address.substringBeforeLast(':')
        val port = (if (bracketed) address.substringAfter("]:", "") else address.substringAfterLast(':', "")).toIntOrNull()
            ?.takeIf { it in 1..65535 } ?: 443
        if (host.isBlank()) throw ConfigParseException("Invalid tt link: no address")
        val name = endpoint.name ?: endpoint.hostname ?: host
        val outbound = buildJsonObject {
            put("type", "trusttunnel")
            put("tag", name)
            put("server", host)
            put("server_port", port)
            endpoint.username?.let { put("username", it) }
            endpoint.password?.let { put("password", it) }
            if (endpoint.http3) put("quic", true)
            putJsonObject("tls") {
                put("enabled", true)
                (endpoint.customSni ?: endpoint.hostname)?.takeIf { it != host }?.let { put("server_name", it) }
                if (endpoint.skipVerification) put("insecure", true)
                endpoint.certificate?.let { TrustTunnelLink.pemLines(it) }?.takeIf { it.isNotEmpty() }
                    ?.let { lines -> putJsonArray("certificate") { lines.forEach { add(it) } } }
            }
        }
        return Parsed(name, outbound)
    }

    fun mieruFields(link: String): Map<String, String> {
        val o = mierus(link).outbound
        val out = LinkedHashMap<String, String>()
        out["n"] = o.str("tag").orEmpty()
        out["h"] = o.str("server").orEmpty()
        val ranges = (o["server_ports"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        out["p"] = o.int("server_port")?.toString() ?: ranges.firstOrNull()?.substringBefore('-')?.substringBefore(':').orEmpty()
        if (ranges.isNotEmpty()) out["ports"] = ranges.joinToString(",")
        out["transport"] = o.str("transport") ?: "TCP"
        out["u"] = o.str("username").orEmpty()
        out["pw"] = o.str("password").orEmpty()
        o.str("multiplexing")?.let { out["multiplexing"] = it }
        o.str("handshake_mode")?.let { out["handshake_mode"] = it }
        o.int("mtu")?.let { out["mtu"] = it.toString() }
        o.str("traffic_pattern")?.let { out["traffic_pattern"] = it }
        return out
    }

    fun mieruLink(fields: Map<String, String>): String {
        fun f(key: String) = fields[key]?.trim()?.takeIf { it.isNotEmpty() }
        val outbound = buildJsonObject {
            put("type", "mieru")
            put("server", f("h").orEmpty())
            val ranges = f("ports")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            if (ranges.isEmpty()) put("server_port", f("p")?.toIntOrNull() ?: 0) else putJsonArray("server_ports") { ranges.forEach { add(it) } }
            put("transport", if (f("transport")?.uppercase() == "UDP") "UDP" else "TCP")
            put("username", f("u").orEmpty())
            put("password", fields["pw"].orEmpty())
            f("multiplexing")?.let { put("multiplexing", it) }
            f("handshake_mode")?.let { put("handshake_mode", it) }
            f("mtu")?.toIntOrNull()?.let { put("mtu", it) }
            f("traffic_pattern")?.let { put("traffic_pattern", it) }
        }
        return mierusLink(outbound, f("n") ?: f("h").orEmpty()).orEmpty()
    }

    fun trustTunnelFields(link: String): Map<String, String> {
        val endpoint = TrustTunnelLink.decode(link)
        val o = trustTunnel(link).outbound
        val tls = o["tls"] as? JsonObject
        val out = LinkedHashMap<String, String>()
        out["n"] = o.str("tag").orEmpty()
        out["h"] = o.str("server").orEmpty()
        out["p"] = o.int("server_port")?.toString() ?: "443"
        out["u"] = o.str("username").orEmpty()
        out["pw"] = o.str("password").orEmpty()
        tls?.str("server_name")?.let { out["sni"] = it }
        if (o.bool("quic") == true) out["quic"] = "1"
        if (tls?.bool("insecure") == true) out["insecure"] = "1"
        endpoint.certificate?.let { out["cert"] = Base64.Default.encode(it) }
        return out
    }

    fun trustTunnelLink(fields: Map<String, String>): String {
        fun f(key: String) = fields[key]?.trim()?.takeIf { it.isNotEmpty() }
        val host = f("h").orEmpty()
        val port = f("p")?.toIntOrNull() ?: 443
        val address = if (':' in host && !host.startsWith("[")) "[$host]:$port" else "$host:$port"
        return TrustTunnelLink.encode(
            TrustTunnelLink.Endpoint(
                hostname = f("sni") ?: host,
                addresses = listOf(address),
                customSni = null,
                username = f("u"),
                password = fields["pw"]?.takeIf { it.isNotEmpty() },
                skipVerification = f("insecure") == "1",
                certificate = f("cert")?.let { runCatching { Base64.Default.decode(it) }.getOrNull() },
                http3 = f("quic") == "1",
                name = f("n"),
            ),
        )
    }

    fun sudokuFields(link: String): Map<String, String> {
        val body = link.trim().substringAfter("://")
        val payload = body.substringBefore('#').trim().replace('+', '-').replace('/', '_').trimEnd('=')
        val text = runCatching { SUDOKU_READ.decode(payload).decodeToString() }.getOrNull()
            ?: throw ConfigParseException("Invalid sudoku link")
        val o = SingBoxJson.parse(text) as? JsonObject ?: throw ConfigParseException("Invalid sudoku link")
        val out = LinkedHashMap<String, String>()
        o.forEach { (key, value) ->
            val text2 = when (value) {
                is JsonPrimitive -> value.contentOrNull?.let { if (key in SUDOKU_FLAGS) (if (it == "true") "1" else "") else it }
                is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }.joinToString(",")
                else -> null
            }
            if (!text2.isNullOrBlank()) out[key] = text2.trim()
        }
        body.substringAfter('#', "").takeIf { it.isNotBlank() }?.let { out["n"] = percentDecode(it).trim() }
        return out
    }

    fun sudokuLink(fields: Map<String, String>): String {
        fun field(key: String) = fields[key]?.trim()?.takeIf { it.isNotEmpty() }
        val o = buildJsonObject {
            field("n")?.let { put("n", it) }
            put("h", field("h").orEmpty())
            put("p", field("p")?.toIntOrNull() ?: 443)
            put("k", field("k").orEmpty())
            field("a")?.let { put("a", it) }
            put("e", field("e") ?: SUDOKU_AEAD.first())
            if (field("x") == "1") put("x", true)
            field("t")?.let { put("t", it) }
            field("ts")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
                ?.let { tables -> putJsonArray("ts") { tables.forEach { add(it) } } }
            if (field("hd") == "1") put("hd", true)
            field("hm")?.takeIf { it != "legacy" }?.let { put("hm", it) }
            if (field("ht") == "1") put("ht", true)
            field("hh")?.let { put("hh", it) }
            field("hx")?.takeIf { it != "off" }?.let { put("hx", it) }
            field("hy")?.let { put("hy", it) }
        }
        return "sudoku://" + SUDOKU_WRITE.encode(o.toString().encodeToByteArray())
    }

    private fun sudoku(f: Map<String, String>): Parsed {
        val host = f["h"]?.removePrefix("[")?.removeSuffix("]")?.takeIf { it.isNotBlank() }
            ?: throw ConfigParseException("Invalid sudoku link: no host")
        val port = f["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: throw ConfigParseException("Invalid sudoku link: no port")
        val key = f["k"]?.takeIf { it.isNotBlank() } ?: throw ConfigParseException("Invalid sudoku link: no key")
        val name = f["n"]?.takeIf { it.isNotBlank() } ?: "$host:$port"
        val outbound = buildJsonObject {
            put("type", "sudoku")
            put("tag", name)
            put("server", host)
            put("server_port", port)
            put("key", key)
            put("aead_method", f["e"]?.takeIf { it in SUDOKU_AEAD } ?: "none")
            put("table_type", when (val table = f["a"]) {
                "ascii" -> "prefer_ascii"
                "up_ascii_down_entropy", "up_entropy_down_ascii" -> table
                else -> "prefer_entropy"
            })
            put("padding_min", 5)
            put("padding_max", 15)
            if (f["x"] == "1") put("enable_pure_downlink", false)
            f["t"]?.let { put("custom_table", it) }
            f["ts"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
                ?.let { tables -> putJsonArray("custom_tables") { tables.forEach { add(it) } } }
            f["hx"]?.takeIf { it in SUDOKU_MULTIPLEX }?.let { put("multiplex", it) }
            val disabled = f["hd"] == "1"
            val mode = f["hm"]?.takeIf { it in SUDOKU_MASK_MODES }
            val https = f["ht"] == "1"
            val maskHost = f["hh"]
            val root = f["hy"]
            if (disabled || mode != null || https || maskHost != null || root != null) {
                putJsonObject("http_mask") {
                    put("enabled", !disabled)
                    if (!disabled) {
                        mode?.let { put("mode", it) }
                        maskHost?.let { put("host", it) }
                        root?.let { put("path_root", it) }
                        if (https) {
                            putJsonObject("tls") {
                                put("enabled", true)
                                put("server_name", maskHost ?: host)
                            }
                        }
                    }
                }
            }
        }
        return Parsed(name, outbound)
    }

    private fun tlsQuery(tls: JsonObject?, query: MutableList<Pair<String, String>>, kind: TlsKind, sniKey: String) {
        if (tls == null) return
        tls.str("server_name")?.let { query += sniKey to it }
        if (kind == TlsKind.Naive) {
            echQuery(tls)?.let { query += "ech" to it }
            return
        }
        if (tls.bool("insecure") == true) query += "insecure" to "1"
        if (tls.bool("disable_sni") == true) query += "disable_sni" to "1"
        (tls["alpn"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.takeIf { it.isNotEmpty() }?.let { query += "alpn" to it.joinToString(",") }
        if (kind == TlsKind.Tcp) {
            (tls["utls"] as? JsonObject)?.takeIf { it.bool("enabled") == true }?.str("fingerprint")?.let { query += "fp" to it }
            (tls["reality"] as? JsonObject)?.takeIf { it.bool("enabled") == true }?.let { reality ->
                query += "security" to "reality"
                reality.str("public_key")?.let { query += "pbk" to it }
                reality.str("short_id")?.let { query += "sid" to it }
            }
        }
        echQuery(tls)?.let { query += "ech" to it }
    }

    private fun echQuery(tls: JsonObject): String? {
        val ech = tls["ech"] as? JsonObject ?: return null
        if (ech.bool("enabled") != true) return null
        val config = (ech["config"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.filterNot { it.startsWith("-----") }?.joinToString("")
        return config?.takeIf { it.isNotBlank() } ?: "1"
    }

    private fun JsonObjectBuilder.server(parts: LinkParts, defaultPort: Int) {
        put("server", parts.host)
        put("server_port", parts.port ?: defaultPort)
    }

    private fun JsonObjectBuilder.tls(q: Map<String, String>, kind: TlsKind, alpnDefault: String? = null) {
        val sni = (q["sni"] ?: q["peer"] ?: q["servername"])?.takeIf { it.isNotBlank() }
        val insecure = kind != TlsKind.Naive &&
            (q["insecure"] ?: q["allow_insecure"] ?: q["allowInsecure"] ?: q["skip-cert-verify"])?.truthy() == true
        val alpn = if (kind == TlsKind.Naive) emptyList() else
            (q["alpn"]?.takeIf { it.isNotBlank() } ?: alpnDefault)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val ech = q["ech"]?.trim()?.takeIf { it.isNotEmpty() && it != "0" && !it.equals("false", ignoreCase = true) }
        putJsonObject("tls") {
            put("enabled", true)
            sni?.let { put("server_name", it) }
            if (insecure) put("insecure", true)
            if (kind != TlsKind.Naive && q["disable_sni"]?.truthy() == true) put("disable_sni", true)
            if (alpn.isNotEmpty()) putJsonArray("alpn") { alpn.forEach { add(it) } }
            if (kind == TlsKind.Tcp) {
                val reality = q["security"]?.trim().equals("reality", ignoreCase = true) || !q["pbk"].isNullOrBlank()
                val fp = q["fp"]?.trim()?.lowercase()?.takeIf { it in SingBoxTuning.FINGERPRINTS }
                    ?: if (reality) "chrome" else null
                fp?.let {
                    putJsonObject("utls") {
                        put("enabled", true)
                        put("fingerprint", it)
                    }
                }
                if (reality) {
                    putJsonObject("reality") {
                        put("enabled", true)
                        q["pbk"]?.trim()?.takeIf { it.isNotEmpty() }?.let { put("public_key", it) }
                        q["sid"]?.trim()?.takeIf { it.isNotEmpty() }?.let { put("short_id", it) }
                    }
                }
            }
            if (ech != null) {
                putJsonObject("ech") {
                    put("enabled", true)
                    if (!ech.truthy()) putJsonArray("config") {
                        add(ECH_BEGIN)
                        add(ech)
                        add(ECH_END)
                    }
                }
            }
        }
    }

    private fun duration(value: String): String {
        val text = value.trim()
        return if (text.all { it.isDigit() }) "${text}s" else text
    }

    private fun headersOf(raw: String): Map<String, String> =
        raw.split("\r\n", "\n", ";").mapNotNull { line ->
            val name = line.substringBefore(':', "").trim()
            if (name.isEmpty()) null else name to line.substringAfter(':', "").trim()
        }.toMap()

    private fun splitCredentials(userInfo: String): Pair<String, String> =
        if (':' in userInfo) userInfo.substringBefore(':') to userInfo.substringAfter(':') else userInfo to ""

    private fun String.truthy(): Boolean = this == "1" || equals("true", ignoreCase = true)

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.let { it == "true" }

    private fun queryOf(rest: String): Map<String, String> =
        rest.substringAfter('?', "").substringBefore('#').split('&').mapNotNull {
            if (it.isEmpty()) null else percentDecode(it.substringBefore('=')) to percentDecode(it.substringAfter('=', ""))
        }.toMap()

    private fun encode(value: String): String = buildString {
        value.encodeToByteArray().forEach { byte ->
            val c = byte.toInt().toChar()
            if (c.isLetterOrDigit() && c.code < 128 || c in "-._~") append(c)
            else append('%').append(((byte.toInt() and 0xff) or 0x100).toString(16).substring(1).uppercase())
        }
    }

    internal fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = ArrayList<Byte>(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            val hex = if (c == '%' && i + 2 < value.length) value.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) {
                bytes += hex.toByte()
                i += 3
            } else {
                c.toString().encodeToByteArray().forEach { bytes += it }
                i++
            }
        }
        return bytes.toByteArray().decodeToString()
    }

    private data class LinkParts(
        val userInfo: String,
        val host: String,
        val port: Int?,
        val query: Map<String, String>,
        val fragment: String,
    ) {
        companion object {
            fun of(rest: String): LinkParts {
                val fragment = percentDecode(rest.substringAfter('#', ""))
                val beforeFragment = rest.substringBefore('#')
                val query = queryOf(beforeFragment)
                val authority = beforeFragment.substringBefore('?').substringBefore('/')
                val userInfo = if ('@' in authority) percentDecode(authority.substringBeforeLast('@')) else ""
                val hostPort = authority.substringAfterLast('@')
                val (host, port) = if (hostPort.startsWith("[")) {
                    hostPort.substringAfter('[').substringBefore(']') to
                        hostPort.substringAfter("]", "").removePrefix(":").toIntOrNull()
                } else if (hostPort.count { it == ':' } == 1) {
                    hostPort.substringBefore(':') to hostPort.substringAfter(':').toIntOrNull()
                } else {
                    hostPort to null
                }
                return LinkParts(userInfo, host, port, query, fragment)
            }
        }
    }
}
