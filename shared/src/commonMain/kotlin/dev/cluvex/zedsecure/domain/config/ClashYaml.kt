package dev.cluvex.zedsecure.domain.config

import dev.cluvex.zedsecure.platform.parseYaml
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object ClashYaml {
    sealed interface Item {
        val name: String
    }

    data class Link(override val name: String, val link: String) : Item

    data class SingBox(override val name: String, val fragment: String) : Item

    private val PROXIES = Regex("(?m)^(proxies|Proxy)[ \\t]*:")

    private const val HEX = "0123456789ABCDEF"

    private val AWG_KEYS = listOf("jc", "jmin", "jmax", "s1", "s2", "h1", "h2", "h3", "h4")

    fun looksLike(text: String): Boolean {
        val body = text.removePrefix("\uFEFF")
        val head = body.trimStart()
        if (head.startsWith("{") || head.startsWith("[")) return false
        return PROXIES.containsMatchIn(body) && body.lineSequence().none { ConfigParser.isSupportedLink(it.trim()) }
    }

    fun parse(text: String): List<Item> {
        val root = try {
            parseYaml(text.removePrefix("\uFEFF"))
        } catch (e: Exception) {
            throw ConfigParseException("Invalid Clash config: ${e.message ?: e::class.simpleName}")
        }
        val proxies = (root as? Map<*, *>)?.let { it["proxies"] ?: it["Proxy"] } as? List<*> ?: return emptyList()
        return proxies.mapNotNull { entry ->
            (entry as? Map<*, *>)?.let { runCatching { convert(it) }.getOrNull() }
        }
    }

    fun convert(proxy: Map<*, *>): Item? {
        val type = proxy.str("type")?.lowercase() ?: return null
        val p = if ((type == "wireguard" || type == "wg") && proxy.str("server") == null) withFirstPeer(proxy) else proxy
        val server = p.str("server")?.removePrefix("[")?.removeSuffix("]") ?: return null
        val ports = (p.str("ports") ?: p.str("port-range"))?.replace(" ", "")
        val port = p.str("port")?.toIntOrNull()
            ?: ports?.split(',', '-')?.firstNotNullOfOrNull { it.trim().toIntOrNull() }
            ?: return null
        if (port !in 1..65535) return null
        val name = p.str("name") ?: "$server:$port"
        return when (type) {
            "vmess" -> vmess(p, name, server, port)
            "vless" -> vless(p, name, server, port)
            "trojan" -> trojan(p, name, server, port)
            "ss", "shadowsocks" -> shadowsocks(p, name, server, port)
            "hysteria2", "hy2" -> hysteria2(p, name, server, port, ports)
            "socks5", "socks" -> userPass("socks", p, name, server, port)
            "http" -> userPass("http", p, name, server, port)
            "wireguard", "wg" -> wireguard(p, name, server, port)
            "anytls" -> anytls(p, name, server, port)
            "tuic" -> tuic(p, name, server, port)
            "hysteria" -> hysteria(p, name, server, port)
            "snell" -> snell(p, name, server, port)
            "sudoku" -> sudoku(p, name, server, port)
            "shadowquic" -> shadowquic(p, name, server, port)
            "mieru" -> mieru(p, name, server, port)
            "trusttunnel" -> trusttunnel(p, name, server, port)
            "ssh" -> ssh(p, name, server, port)
            else -> null
        }
    }

    private data class Transport(
        val network: String,
        val headerType: String? = null,
        val host: String? = null,
        val path: String? = null,
        val serviceName: String? = null,
        val mode: String? = null,
    )

    private data class Tls(
        val security: String,
        val sni: String?,
        val fingerprint: String?,
        val alpn: String?,
        val insecure: Boolean,
        val publicKey: String?,
        val shortId: String?,
    )

    private fun transport(p: Map<*, *>): Transport? = when (p.str("network")?.lowercase() ?: "tcp") {
        "tcp" -> Transport("tcp")
        "ws" -> {
            val o = p.map("ws-opts")
            val base = o?.str("path") ?: p.str("ws-path") ?: "/"
            val early = o?.str("max-early-data")?.toIntOrNull()?.takeIf { it > 0 }
            val header = o?.str("early-data-header-name") ?: "Sec-WebSocket-Protocol"
            val path = if (early != null && header.equals("Sec-WebSocket-Protocol", ignoreCase = true) && !base.contains("ed=")) {
                base + (if (base.contains('?')) "&" else "?") + "ed=$early"
            } else {
                base
            }
            Transport("ws", host = o?.map("headers")?.str("Host", "host") ?: p.map("ws-headers")?.str("Host", "host"), path = path)
        }
        "grpc" -> Transport("grpc", serviceName = p.map("grpc-opts")?.str("grpc-service-name"))
        "h2" -> {
            val o = p.map("h2-opts")
            Transport("http", host = o?.list("host")?.joinToString(",")?.ifEmpty { null }, path = o?.str("path"))
        }
        "http" -> {
            val o = p.map("http-opts")
            val headers = o?.map("headers")
            Transport(
                "tcp",
                headerType = "http",
                host = (headers?.list("Host") ?: headers?.list("host"))?.joinToString(",")?.ifEmpty { null },
                path = o?.list("path")?.firstOrNull(),
            )
        }
        "httpupgrade" -> {
            val o = p.map("http-upgrade-opts") ?: p.map("ws-opts")
            Transport("httpupgrade", host = o?.map("headers")?.str("Host", "host"), path = o?.str("path"))
        }
        "xhttp" -> {
            val o = p.map("xhttp-opts")
            Transport("xhttp", host = o?.str("host"), path = o?.str("path"), mode = o?.str("mode"))
        }
        else -> null
    }

    private fun tls(p: Map<*, *>, sniKeys: Array<String>, defaultOn: Boolean): Tls {
        val reality = p.map("reality-opts")
        val on = reality != null || p.flag("tls") || defaultOn
        return Tls(
            security = when {
                reality != null -> "reality"
                on -> "tls"
                else -> "none"
            },
            sni = p.str(*sniKeys),
            fingerprint = p.str("client-fingerprint"),
            alpn = p.list("alpn").joinToString(",").ifEmpty { null },
            insecure = p.flag("skip-cert-verify"),
            publicKey = reality?.str("public-key"),
            shortId = reality?.str("short-id"),
        )
    }

    private fun streamQuery(t: Transport, s: Tls): List<Pair<String, String?>> = listOf(
        "security" to s.security,
        "sni" to s.sni,
        "fp" to s.fingerprint,
        "alpn" to s.alpn,
        "pbk" to s.publicKey,
        "sid" to s.shortId,
        "allowInsecure" to "1".takeIf { s.insecure && s.security == "tls" },
        "type" to t.network,
        "headerType" to t.headerType,
        "host" to t.host,
        "path" to t.path,
        "serviceName" to t.serviceName,
        "mode" to t.mode,
    )

    private fun vless(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val uuid = p.str("uuid") ?: return null
        val t = transport(p) ?: return null
        val s = tls(p, arrayOf("servername", "sni"), defaultOn = false)
        val q = listOf("encryption" to (p.str("encryption") ?: "none"), "flow" to p.str("flow")) + streamQuery(t, s)
        return Link(name, "vless://${enc(uuid)}@${host(server)}:$port${query(q)}#${enc(name)}")
    }

    private fun trojan(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val password = p.str("password") ?: return null
        val t = transport(p) ?: return null
        val s = tls(p, arrayOf("sni", "servername"), defaultOn = true)
        return Link(name, "trojan://${enc(password)}@${host(server)}:$port${query(streamQuery(t, s))}#${enc(name)}")
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun vmess(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val uuid = p.str("uuid") ?: return null
        val t = transport(p) ?: return null
        val s = tls(p, arrayOf("servername", "sni"), defaultOn = false)
        val grpc = t.network == "grpc"
        val body = buildJsonObject {
            put("v", "2")
            put("ps", name)
            put("add", server)
            put("port", port.toString())
            put("id", uuid)
            put("aid", p.str("alterId") ?: "0")
            put("scy", p.str("cipher") ?: "auto")
            put("net", t.network)
            put("type", if (grpc) "gun" else t.headerType ?: "none")
            t.host?.let { put("host", it) }
            (if (grpc) t.serviceName else t.path)?.let { put("path", it) }
            if (s.security == "tls") {
                put("tls", "tls")
                s.sni?.let { put("sni", it) }
                s.alpn?.let { put("alpn", it) }
                s.fingerprint?.let { put("fp", it) }
                if (s.insecure) put("allowInsecure", "1")
            } else {
                put("tls", "")
            }
        }
        return Link(name, "vmess://" + Base64.Default.encode(body.toString().encodeToByteArray()))
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun shadowsocks(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val cipher = p.str("cipher") ?: return null
        val password = p.str("password") ?: return null
        val opts = p.map("plugin-opts")
        val pluginName = p.str("plugin")?.lowercase()
        if ((pluginName == "obfs" || pluginName == "simple-obfs") && (opts?.str("mode")?.lowercase() ?: "http") == "tls") {
            return singBox(name, buildJsonObject {
                put("type", "shadowsocks")
                put("tag", name)
                put("server", server)
                put("server_port", port)
                put("method", cipher)
                put("password", password)
                put("plugin", "obfs-local")
                put("plugin_opts", listOfNotNull("obfs=tls", opts?.str("host")?.let { "obfs-host=$it" }).joinToString(";"))
            })
        }
        val plugin = when (pluginName) {
            null -> null
            "obfs", "simple-obfs" -> listOfNotNull(
                "obfs-local",
                "obfs=${opts?.str("mode") ?: "http"}",
                opts?.str("host")?.let { "obfs-host=$it" },
            ).joinToString(";")
            "v2ray-plugin" -> listOfNotNull(
                "v2ray-plugin",
                "mode=${opts?.str("mode") ?: "websocket"}",
                "tls".takeIf { opts?.flag("tls") == true },
                opts?.str("host")?.let { "host=$it" },
                opts?.str("path")?.let { "path=$it" },
            ).joinToString(";")
            else -> return null
        }
        val userInfo = Base64.UrlSafe.encode("$cipher:$password".encodeToByteArray()).trimEnd('=')
        val tail = if (plugin != null) "/" + query(listOf("plugin" to plugin)) else ""
        return Link(name, "ss://$userInfo@${host(server)}:$port$tail#${enc(name)}")
    }

    private fun hysteria2(p: Map<*, *>, name: String, server: String, port: Int, ports: String?): Item? {
        val password = p.str("password", "auth") ?: return null
        val s = tls(p, arrayOf("sni"), defaultOn = true)
        val obfs = p.str("obfs")
        val q = listOf(
            "sni" to s.sni,
            "alpn" to s.alpn,
            "insecure" to "1".takeIf { s.insecure },
            "obfs" to obfs,
            "obfs-password" to p.str("obfs-password").takeIf { obfs != null },
            "mport" to ports?.takeIf { it.any { c -> c == '-' || c == ',' } },
            "hopInterval" to p.str("hop-interval"),
            "upmbps" to mbps(p.str("up")),
            "downmbps" to mbps(p.str("down")),
        )
        return Link(name, "hysteria2://${enc(password)}@${host(server)}:$port/${query(q)}#${enc(name)}")
    }

    private fun userPass(scheme: String, p: Map<*, *>, name: String, server: String, port: Int): Item? {
        if (p.flag("tls")) return null
        val user = p.str("username")
        val auth = if (user != null) "${enc(user)}:${enc(p.str("password").orEmpty())}@" else ""
        return Link(name, "$scheme://$auth${host(server)}:$port#${enc(name)}")
    }

    private fun wireguard(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val key = p.str("private-key") ?: return null
        val peer = p.str("public-key") ?: return null
        val addresses = listOfNotNull(
            p.str("ip")?.let { if (it.contains('/')) it else "$it/32" },
            p.str("ipv6")?.let { if (it.contains('/')) it else "$it/128" },
        )
        val reserved = when (val r = p["reserved"]) {
            is List<*> -> r.mapNotNull { it?.toString()?.trim() }.joinToString(",")
            is String -> r.trim()
            else -> null
        }
        val q = mutableListOf<Pair<String, String?>>(
            "publickey" to peer,
            "presharedkey" to p.str("pre-shared-key"),
            "address" to addresses.joinToString(",").ifEmpty { null },
            "mtu" to p.str("mtu"),
            "reserved" to reserved?.ifEmpty { null },
            "allowedips" to p.list("allowed-ips").joinToString(",").ifEmpty { null },
            "keepalive" to p.str("persistent-keepalive"),
        )
        p.map("amnezia-wg-option")?.let { awg -> AWG_KEYS.forEach { k -> awg.str(k)?.let { q += k to it } } }
        return Link(name, "wireguard://${enc(key)}@${host(server)}:$port${query(q)}#${enc(name)}")
    }

    private fun anytls(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val password = p.str("password") ?: return null
        return singBox(name, buildJsonObject {
            put("type", "anytls")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            put("password", password)
            p.str("idle-session-check-interval")?.let { put("idle_session_check_interval", seconds(it)) }
            p.str("idle-session-timeout")?.let { put("idle_session_timeout", seconds(it)) }
            p.str("min-idle-session")?.toIntOrNull()?.takeIf { it > 0 }?.let { put("min_idle_session", it) }
            tlsBlock(p, arrayOf("sni", "servername"), utls = true, defaultAlpn = emptyList())
        })
    }

    private fun tuic(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val uuid = p.str("uuid") ?: return null
        return singBox(name, buildJsonObject {
            put("type", "tuic")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            put("uuid", uuid)
            p.str("password")?.let { put("password", it) }
            p.str("congestion-controller")?.let { put("congestion_control", it) }
            p.str("udp-relay-mode")?.let { put("udp_relay_mode", it) }
            if (p.flag("reduce-rtt")) put("zero_rtt_handshake", true)
            p.str("heartbeat-interval")?.toLongOrNull()?.takeIf { it > 0 }?.let { put("heartbeat", "${it}ms") }
            tlsBlock(p, arrayOf("sni", "servername"), utls = false, defaultAlpn = listOf("h3"))
        })
    }

    private fun hysteria(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val protocol = p.str("protocol")?.lowercase()
        if (protocol != null && protocol != "udp") return null
        return singBox(name, buildJsonObject {
            put("type", "hysteria")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            put("up_mbps", mbps(p.str("up"))?.toIntOrNull() ?: 10)
            put("down_mbps", mbps(p.str("down"))?.toIntOrNull() ?: 50)
            p.str("auth-str", "auth_str")?.let { put("auth_str", it) }
            if (p.str("auth-str", "auth_str") == null) p.str("auth")?.let { put("auth", it) }
            p.str("obfs")?.let { put("obfs", it) }
            p.str("recv-window-conn")?.toLongOrNull()?.takeIf { it > 0 }?.let { put("recv_window_conn", it) }
            p.str("recv-window")?.toLongOrNull()?.takeIf { it > 0 }?.let { put("recv_window", it) }
            if (p.flag("disable-mtu-discovery", "disable_mtu_discovery")) put("disable_mtu_discovery", true)
            tlsBlock(p, arrayOf("sni"), utls = false, defaultAlpn = emptyList())
        })
    }

    private fun snell(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val psk = p.str("psk") ?: return null
        val version = p.str("version")?.toIntOrNull() ?: 4
        if (version != 4 && version != 6) return null
        val obfs = p.map("obfs-opts")?.str("mode")?.lowercase()
        if (obfs != null && obfs != "none") return null
        return singBox(name, buildJsonObject {
            put("type", "snell")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            put("version", version)
            put("psk", psk)
        })
    }

    private fun mieru(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val user = p.str("username") ?: return null
        val password = p.str("password") ?: return null
        val range = p.str("port-range")?.replace(" ", "")?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        return singBox(name, buildJsonObject {
            put("type", "mieru")
            put("tag", name)
            put("server", server)
            if (p.str("port") != null || range.isEmpty()) put("server_port", port)
            if (range.isNotEmpty()) putJsonArray("server_ports") { range.forEach { add(it) } }
            put("transport", if (p.str("transport")?.uppercase() == "UDP") "UDP" else "TCP")
            put("username", user)
            put("password", password)
            p.str("multiplexing")?.let { put("multiplexing", it) }
            p.str("handshake-mode")?.let { put("handshake_mode", it) }
            p.str("traffic-pattern")?.let { put("traffic_pattern", it) }
        })
    }

    private fun trusttunnel(p: Map<*, *>, name: String, server: String, port: Int): Item? =
        singBox(name, buildJsonObject {
            put("type", "trusttunnel")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            p.str("username")?.let { put("username", it) }
            p.str("password")?.let { put("password", it) }
            if (p.flag("quic")) put("quic", true)
            p.str("congestion-controller")?.lowercase()?.let { put("congestion_controller", it) }
            if (p.flag("health-check")) put("health_check", true)
            val maxConnections = p.str("max-connections")?.toIntOrNull()
            val minStreams = p.str("min-streams")?.toIntOrNull()
            val maxStreams = p.str("max-streams")?.toIntOrNull()
            if (maxConnections != null || minStreams != null || maxStreams != null) {
                putJsonObject("multiplex") {
                    put("enabled", true)
                    maxConnections?.let { put("max_connections", it) }
                    minStreams?.let { put("min_streams", it) }
                    maxStreams?.let { put("max_streams", it) }
                }
            }
            putJsonObject("tls") {
                put("enabled", true)
                p.str("sni")?.let { put("server_name", it) }
                if (p.flag("skip-cert-verify")) put("insecure", true)
                p.list("alpn").takeIf { it.isNotEmpty() }?.let { alpn -> putJsonArray("alpn") { alpn.forEach { add(it) } } }
                p.str("client-fingerprint")?.lowercase()?.takeIf { it in SingBoxTuning.FINGERPRINTS }?.let { fp ->
                    putJsonObject("utls") {
                        put("enabled", true)
                        put("fingerprint", fp)
                    }
                }
                p.str("certificate")?.takeIf { "BEGIN CERTIFICATE" in it }?.let { cert ->
                    putJsonArray("certificate") { cert.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) } }
                }
            }
        })

    private fun shadowquic(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val user = p.str("username") ?: return null
        val password = p.str("password") ?: return null
        return singBox(name, buildJsonObject {
            put("type", "shadowquic")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            put("username", user)
            put("password", password)
            p.str("sni", "server-name")?.let { put("server_name", it) }
            p.list("alpn").takeIf { it.isNotEmpty() }?.let { alpn -> putJsonArray("alpn") { alpn.forEach { add(it) } } }
            if (p.flag("zero-rtt")) put("zero_rtt", true)
            if (p.flag("udp-over-stream", "over-stream")) put("udp_over_stream", true)
            p.str("congestion-control")?.lowercase()?.let { put("congestion_control", it) }
        })
    }

    private fun sudoku(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val key = p.str("key") ?: return null
        return singBox(name, buildJsonObject {
            put("type", "sudoku")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            put("key", key)
            p.str("aead-method")?.let { put("aead_method", it) }
            p.str("padding-min")?.toIntOrNull()?.let { put("padding_min", it) }
            p.str("padding-max")?.toIntOrNull()?.let { put("padding_max", it) }
            p.str("table-type")?.let { put("table_type", it) }
            p.str("custom-table")?.let { put("custom_table", it) }
            p.list("custom-tables").takeIf { it.isNotEmpty() }?.let { tables -> putJsonArray("custom_tables") { tables.forEach { add(it) } } }
            p.str("enable-pure-downlink")?.let { put("enable_pure_downlink", p.flag("enable-pure-downlink")) }
            p.map("httpmask")?.let { mask ->
                putJsonObject("http_mask") {
                    val disabled = mask.flag("disable")
                    put("enabled", !disabled)
                    if (!disabled) {
                        mask.str("mode")?.let { put("mode", it) }
                        mask.str("host")?.let { put("host", it) }
                        mask.str("path-root")?.let { put("path_root", it) }
                        mask.str("multiplex")?.let { put("multiplex", it) }
                        if (mask.flag("tls")) {
                            putJsonObject("tls") {
                                put("enabled", true)
                                put("server_name", mask.str("host") ?: server)
                            }
                        }
                    }
                }
            }
        })
    }

    private fun ssh(p: Map<*, *>, name: String, server: String, port: Int): Item? {
        val user = p.str("username") ?: return null
        return singBox(name, buildJsonObject {
            put("type", "ssh")
            put("tag", name)
            put("server", server)
            put("server_port", port)
            put("user", user)
            p.str("password")?.let { put("password", it) }
            p.str("private-key")?.let { put("private_key", it) }
            p.str("private-key-passphrase")?.let { put("private_key_passphrase", it) }
            p.list("host-key").takeIf { it.isNotEmpty() }?.let { keys -> putJsonArray("host_key") { keys.forEach { add(it) } } }
            p.list("host-key-algorithms").takeIf { it.isNotEmpty() }?.let { algs -> putJsonArray("host_key_algorithms") { algs.forEach { add(it) } } }
        })
    }

    private fun JsonObjectBuilder.tlsBlock(p: Map<*, *>, sniKeys: Array<String>, utls: Boolean, defaultAlpn: List<String>) {
        putJsonObject("tls") {
            put("enabled", true)
            p.str(*sniKeys)?.let { put("server_name", it) }
            if (p.flag("skip-cert-verify")) put("insecure", true)
            if (p.flag("disable-sni")) put("disable_sni", true)
            val alpn = p.list("alpn").ifEmpty { defaultAlpn }
            if (alpn.isNotEmpty()) putJsonArray("alpn") { alpn.forEach { add(it) } }
            if (utls) {
                p.str("client-fingerprint")?.lowercase()?.takeIf { it in SingBoxTuning.FINGERPRINTS }?.let { fp ->
                    putJsonObject("utls") {
                        put("enabled", true)
                        put("fingerprint", fp)
                    }
                }
            }
        }
    }

    private fun singBox(name: String, outbound: JsonObject): Item =
        SingBox(name, SingBoxJson.encode(buildJsonObject { putJsonArray("outbounds") { add(outbound) } }))

    private fun withFirstPeer(proxy: Map<*, *>): Map<*, *> {
        val peer = (proxy["peers"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return proxy
        val merged = LinkedHashMap<Any?, Any?>()
        proxy.forEach { (k, v) -> merged[k] = v }
        peer.forEach { (k, v) -> merged[k] = v }
        return merged
    }

    private fun seconds(value: String): String = value.trim().let { if (it.toLongOrNull() != null) "${it}s" else it }

    private fun mbps(value: String?): String? = value?.let { Regex("\\d+").find(it)?.value }

    private fun host(server: String): String = if (server.contains(':')) "[$server]" else server

    private fun query(pairs: List<Pair<String, String?>>): String {
        val kept = pairs.filter { !it.second.isNullOrEmpty() }
        if (kept.isEmpty()) return ""
        return "?" + kept.joinToString("&") { (k, v) -> "$k=${enc(v!!)}" }
    }

    private fun enc(value: String): String {
        val out = StringBuilder()
        for (byte in value.encodeToByteArray()) {
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '.' || c == '_' || c == '~') {
                out.append(c)
            } else {
                out.append('%').append(HEX[b shr 4]).append(HEX[b and 0xF])
            }
        }
        return out.toString()
    }

    private fun Map<*, *>.str(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
        when (val v = this[key]) {
            is String -> v.trim().takeIf { it.isNotEmpty() && it != "~" && !it.equals("null", ignoreCase = true) }
            is Number, is Boolean -> v.toString()
            else -> null
        }
    }

    private fun Map<*, *>.flag(vararg keys: String): Boolean = keys.any { key ->
        when (val v = this[key]) {
            is Boolean -> v
            is String -> v.trim().lowercase() in setOf("true", "1", "yes", "on")
            else -> false
        }
    }

    private fun Map<*, *>.map(key: String): Map<*, *>? = this[key] as? Map<*, *>

    private fun Map<*, *>.list(key: String): List<String> = when (val v = this[key]) {
        is List<*> -> v.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
        is String -> v.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        null -> emptyList()
        else -> listOf(v.toString())
    }
}
