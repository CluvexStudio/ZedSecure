package dev.cluvex.zedsecure.domain.config

import dev.cluvex.zedsecure.domain.model.RulesetPresets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object LocalProxy {
    const val SOCKS_PORT = LocalPorts.XRAY_SOCKS
}

class UnsupportedTransportException(val transport: String) :
    Exception("Transport \"$transport\" was removed from this Xray core")

class UdpHopUnsupportedException(val member: String, val previous: String) :
    Exception("$member cannot be chained after $previous, which does not carry UDP")

class ServerlessHopException(val reason: Reason) : Exception(reason.message) {
    enum class Reason(val message: String) {
        NotFirst("A serverless config can only be the first link of a chain"),
        NoServer("Add a server after the serverless config"),
        NoDirectOutbound("The serverless config has no direct outbound to reach the next server through"),
    }
}

object XrayJsonBuilder {
    private val prettyJson = Json { prettyPrint = true }
    private val leanJson = Json { ignoreUnknownKeys = true; isLenient = true }

    private val REMOVED_NETWORKS = setOf("h2", "h3", "http", "quic")

    private val CORE_NETWORKS = setOf(
        "tcp", "raw", "ws", "websocket", "grpc", "httpupgrade", "xhttp", "splithttp",
        "kcp", "mkcp", "hysteria", "masque", "xdrive",
    )

    private val OWN_TRANSPORT = setOf(Protocol.WIREGUARD, Protocol.AMNEZIAWG, Protocol.HYSTERIA, Protocol.MASQUE)

    private val CORE_SS_METHODS = setOf(
        "aes-128-gcm", "aead_aes_128_gcm", "aes-256-gcm", "aead_aes_256_gcm",
        "chacha20-poly1305", "aead_chacha20_poly1305", "chacha20-ietf-poly1305",
        "xchacha20-poly1305", "aead_xchacha20_poly1305", "xchacha20-ietf-poly1305",
        "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305",
        "none", "plain",
    )

    private fun coreCanBuild(s: ServerConfig): Boolean {
        val net = s.transport.network.lowercase()
        if (s.protocol !in OWN_TRANSPORT && net !in CORE_NETWORKS) return false
        if (s.protocol != Protocol.SHADOWSOCKS) return true
        val method = s.shadowsocksMethod?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "aes-256-gcm"
        return method in CORE_SS_METHODS
    }

    private val PRESET_FINGERPRINTS = setOf(
        "chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq",
        "random", "randomized", "randomizednoalpn", "unsafe",
    )

    private val ALLOWED_VLESS_FLOWS = setOf("xtls-rprx-vision", "xtls-rprx-vision-udp443")


    private val MASQUE_TYPED_KEYS = setOf("host", "path", "user", "pass", "headers", "warp")

    private val BUILTIN_OUTBOUND_TAGS = setOf("proxy", "direct", "block")

    const val CHAIN_OUT_TAG = "chain-out"
    private const val FRAGMENT_TAG = "fragment"

    private const val TAG_DNS_MODULE = "dns-module"
    private const val TAG_DOMESTIC_DNS = "domestic-dns"

    private const val TAG_SOCKS_IN = "socks-in"

    private val LOCAL_INBOUND_PROTOCOLS = setOf("socks", "mixed")

    private val DIRECT_PROTOCOLS = setOf("freedom", "direct")

    const val SERVERLESS_DIALER_TAG = "serverless"

    private val DEAD_END_PROTOCOLS = setOf("blackhole", "block", "dns")

    private val UNPROBEABLE_RULE_KEYS = setOf(
        "domain", "domains", "inboundTag", "source", "sourceIP", "sourcePort", "localIP", "localPort",
        "user", "attrs", "process", "vlessRoute",
    )

    private const val TAG_DNS_OUT = "dns-out"

    private const val ONION_DOMAIN = "domain:onion"

    private const val ENGINE_HANDSHAKE_SEC = 60

    private const val FAKEDNS_POOL = "198.18.0.0/15"
    private val KNOWN_DNS_HOSTS = mapOf(
        "cloudflare-dns.com" to listOf("104.16.248.249", "104.16.249.249"),
        "dns.cloudflare.com" to listOf("162.159.61.8", "172.64.41.8"),
        "one.one.one.one" to listOf("1.1.1.1", "1.0.0.1"),
        "1dot1dot1dot1.cloudflare-dns.com" to listOf("1.1.1.1", "1.0.0.1"),
        "dns.google" to listOf("8.8.8.8", "8.8.4.4"),
        "dns.quad9.net" to listOf("9.9.9.9", "149.112.112.112"),
        "doh.opendns.com" to listOf("146.112.41.2"),
        "dns.adguard-dns.com" to listOf("94.140.14.14", "94.140.15.15"),
        "common.dot.dns.yandex.net" to listOf("77.88.8.8", "77.88.8.1"),
        "dns.alidns.com" to listOf("223.5.5.5", "223.6.6.6"),
        "doh.pub" to listOf("1.12.12.12", "120.53.53.53"),
        "dot.pub" to listOf("1.12.12.12", "120.53.53.53"),
        "dns.sb" to listOf("45.11.45.11", "185.222.222.222"),
    )
    private const val TUN_NOISE_PORTS = "135,137-139,5353"
    private val TUN_NOISE_IPS = listOf("224.0.0.0/3", "ff00::/8")
    private val REAL_ANSWER_DOMAINS = listOf("domain:msftconnecttest.com", "domain:msftncsi.com")
    private const val FAKEDNS_POOL_SIZE = 65535

    private data class EffectiveRule(
        val domains: List<String>,
        val ips: List<String>,
        val port: String,
        val network: String,
        val protocol: List<String>,
        val outboundTag: String,
    )

    private fun effectiveRules(
        rulesets: List<dev.cluvex.zedsecure.domain.model.RulesetItem>,
        geo: Boolean,
        networkType: String?,
        codes: GeoCodes?,
    ): List<EffectiveRule> = rulesets.filter { it.enabled && it.appliesOn(networkType) }.mapNotNull { r ->
        val domains = RuleValidation.usableDomains(r.domain, geo, codes)
        val ips = RuleValidation.usableIps(r.ip, geo, codes)

        if (r.domain.isNotEmpty() && domains.isEmpty()) return@mapNotNull null
        if (r.ip.isNotEmpty() && ips.isEmpty()) return@mapNotNull null
        val onlyNetworkType = domains.isEmpty() && ips.isEmpty() && r.port.isBlank() &&
            r.network.isBlank() && r.protocol.isEmpty()
        if (onlyNetworkType && r.networkType.isEmpty()) return@mapNotNull null
        if (!RuleValidation.isValidPort(r.port)) return@mapNotNull null
        val network = if (onlyNetworkType) "tcp,udp" else r.network
        EffectiveRule(domains, ips, r.port, network, r.protocol, r.outboundTag)
    }

    private fun emittedTagFor(ruleTag: String): String =
        "out-" + ruleTag.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

    fun build(
        server: ServerConfig,
        socksPort: Int = LocalProxy.SOCKS_PORT,
        options: BuildOptions = BuildOptions(),
        forSpeedtest: Boolean = false,
    ): String {
        val net = server.transport.network.lowercase()
        if (net in REMOVED_NETWORKS) throw UnsupportedTransportException(net)

        val configDns = server.dnsServers.mapNotNull(::dnsServerAddress)
        val withDns = if (configDns.isEmpty()) options else options.copy(serverDns = configDns)
        return assemble(socksPort, withDns, forSpeedtest) { add(proxyOutbound(server, withDns)) }
    }

    data class EngineFront(
        val port: Int,
        val onion: Boolean = false,
        val udp: Boolean = false,
        val egress: EngineEgress? = null,
    )

    data class EngineEgress(
        val port: Int,
        val user: String,
        val pass: String,
        val finalMask: String = "",
        val tcpUserTimeout: Int = 0,
    ) {
        val upstream: String get() = "socks5h://$user:$pass@127.0.0.1:$port"
    }

    fun aetherEgress(port: Int, profile: AetherProfile): EngineEgress = EngineEgress(
        port = port,
        user = "a" + dev.cluvex.zedsecure.platform.secureRandomToken(11),
        pass = dev.cluvex.zedsecure.platform.secureRandomToken(24),
        finalMask = profile.finalMask,
        tcpUserTimeout = profile.tcpUserTimeout.takeIf { profile.connectsOverTcp } ?: 0,
    )

    const val TAG_EGRESS_IN = "aether-egress"
    const val TAG_EGRESS_OUT = "aether-exit"

    private fun egressInbound(egress: EngineEgress) = buildJsonObject {
        put("tag", TAG_EGRESS_IN)
        put("listen", "127.0.0.1")
        put("port", egress.port)
        put("protocol", "socks")
        putJsonObject("settings") {
            put("auth", "password")
            putJsonArray("accounts") {
                addJsonObject {
                    put("user", egress.user)
                    put("pass", egress.pass)
                }
            }
            put("udp", true)
        }
    }

    private fun egressOutbound(egress: EngineEgress) = buildJsonObject {
        put("tag", TAG_EGRESS_OUT)
        put("protocol", "freedom")
        putJsonObject("settings") { put("domainStrategy", "AsIs") }
        val mask = runCatching { leanJson.parseToJsonElement(egress.finalMask.trim()) as? JsonObject }.getOrNull()
        if (mask != null || egress.tcpUserTimeout > 0) {
            putJsonObject("streamSettings") {
                mask?.let { put("finalmask", it) }
                if (egress.tcpUserTimeout > 0) putJsonObject("sockopt") { put("tcpUserTimeout", egress.tcpUserTimeout) }
            }
        }
    }

    fun buildEngineFront(
        front: EngineFront,
        socksPort: Int = LocalProxy.SOCKS_PORT,
        options: BuildOptions = BuildOptions(),
        remoteDns: String = ENGINE_REMOTE_DNS,
    ): String {
        val frontOptions = options.copy(
            carrier = false,
            localDns = true,
            dialerSocksPort = null,
            serverDns = emptyList(),
            remoteDns = streamDns(remoteDns),
            engineFront = front,
        )
        return assemble(socksPort, frontOptions, forSpeedtest = false) { add(engineOutbound(front.port)) }
    }

    const val ENGINE_REMOTE_DNS = "8.8.8.8"

    fun streamDns(address: String): String {
        val value = address.trim().ifEmpty { ENGINE_REMOTE_DNS }
        val scheme = value.substringBefore("://", "").lowercase()
        if (scheme.isNotEmpty() && scheme != "udp") return value
        val hostPort = value.substringAfter("://")
        if (hostPort.equals("localhost", ignoreCase = true)) return value
        val bracketed = hostPort.startsWith("[")
        val host = when {
            bracketed -> hostPort.substringAfter('[').substringBefore(']')
            hostPort.count { it == ':' } == 1 -> hostPort.substringBefore(':')
            else -> hostPort
        }
        val port = when {
            bracketed -> hostPort.substringAfter("]:", "").toIntOrNull()
            hostPort.count { it == ':' } == 1 -> hostPort.substringAfter(':').toIntOrNull()
            else -> null
        } ?: 53
        if (host.isEmpty()) return "tcp://$ENGINE_REMOTE_DNS:53"
        return if (':' in host) "tcp://[$host]:$port" else "tcp://$host:$port"
    }

    fun withSocksPort(config: String, from: Int, to: Int): String {
        if (from == to) return config
        val root = runCatching { leanJson.parseToJsonElement(Jsonc.strip(config)) as? JsonObject }.getOrNull() ?: return config
        val inbounds = root["inbounds"] as? JsonArray ?: return config
        val moved = JsonArray(
            inbounds.map { element ->
                val inbound = element as? JsonObject ?: return@map element
                if ((inbound["port"] as? JsonPrimitive)?.content?.toIntOrNull() == from) {
                    JsonObject(inbound + ("port" to JsonPrimitive(to)))
                } else {
                    inbound
                }
            },
        )
        return JsonObject(root + ("inbounds" to moved)).toString()
    }

    fun withLocalPorts(config: String, from: Int, to: Int): String =
        if (from == to) config else withSocksPort(withSocksPort(config, from + 1, to + 1), from, to)

    private fun engineOutbound(port: Int) = buildJsonObject {
        put("tag", "proxy")
        put("protocol", "socks")
        putJsonObject("settings") {
            putJsonArray("servers") {
                addJsonObject {
                    put("address", "127.0.0.1")
                    put("port", port)
                }
            }
        }
    }

    private fun onionFakeDns(options: BuildOptions): Boolean =
        options.engineFront?.onion == true && !fakeDnsActive(options)

    fun buildSingBox(
        fragment: String,
        carrier: String?,
        options: BuildOptions = BuildOptions(),
        forSpeedtest: Boolean = false,
        socksPort: Int = LocalProxy.SOCKS_PORT,
    ): String = assemble(socksPort, options, forSpeedtest) {
        add(singBoxOutbound(fragment, carrier, "proxy", entryDialer(options), options.singBox))
    }

    internal fun singBoxOutbound(
        fragment: String,
        carrier: String?,
        tag: String,
        dialerProxy: String?,
        tuning: SingBoxTuning = SingBoxTuning(),
    ): JsonObject {
        val tuned = SingBoxTuning.apply(SingBoxTuning.dropRejectedTls(fragment), tuning)
            .let { if (insideTunnel(dialerProxy)) SingBoxTuning.insideTunnel(it) else it }
        val parsed = leanJson.parseToJsonElement(Jsonc.strip(tuned)) as? JsonObject
            ?: throw IllegalArgumentException("sing-box fragment is not a JSON object")
        return buildJsonObject {
            put("tag", tag)
            put("protocol", "singbox")
            putJsonObject("settings") {
                put("config", parsed)
                if (!carrier.isNullOrBlank()) put("use", carrier)
                put("viaXray", true)
            }
            val sockopt = SingBoxTuning.dialSockopt(parsed, carrier)
            if (dialerProxy != null || sockopt.isNotEmpty()) {
                putJsonObject("streamSettings") {
                    putJsonObject("sockopt") {
                        sockopt.forEach { (key, value) -> put(key, value) }
                        if (dialerProxy != null) put("dialerProxy", dialerProxy)
                    }
                }
            }
        }
    }

    fun buildChain(
        servers: List<ServerConfig>,
        socksPort: Int = LocalProxy.SOCKS_PORT,
        options: BuildOptions = BuildOptions(),
        forSpeedtest: Boolean = false,
    ): String = buildChainHops(servers.map { ChainHop.Xray(it) }, socksPort, options, forSpeedtest)

    sealed interface ChainHop {
        val label: String
        val needsUdp: Boolean
        val carriesUdp: Boolean

        data class Xray(val server: ServerConfig) : ChainHop {
            override val label: String get() = server.protocol.label
            override val needsUdp: Boolean
                get() = server.protocol.isUdpBased
            override val carriesUdp: Boolean get() = server.protocol.carriesUdp
        }

        data class Serverless(val rawJson: String) : ChainHop {
            override val label: String get() = "Serverless"
            override val needsUdp: Boolean get() = false
            override val carriesUdp: Boolean get() = true
        }

        data class SingBox(val fragment: String, val carrier: String?, val server: SingBoxJson.Server) : ChainHop {
            override val label: String get() = server.label
            override val needsUdp: Boolean get() = server.udp

            override val carriesUdp: Boolean get() = server.type !in setOf("http", "naive", "ssh", "tor", "shadowtls")
        }
    }

    fun buildChainHops(
        hops: List<ChainHop>,
        socksPort: Int = LocalProxy.SOCKS_PORT,
        options: BuildOptions = BuildOptions(),
        forSpeedtest: Boolean = false,
    ): String {
        require(hops.isNotEmpty()) { "a proxy chain needs at least one member" }
        if (hops.drop(1).any { it is ChainHop.Serverless }) throw ServerlessHopException(ServerlessHopException.Reason.NotFirst)
        val entry = hops.first() as? ChainHop.Serverless
        val servers = if (entry != null) hops.drop(1) else hops
        if (servers.isEmpty()) throw ServerlessHopException(ServerlessHopException.Reason.NoServer)
        hops.forEach { hop ->
            if (hop is ChainHop.Xray) {
                val net = hop.server.transport.network.lowercase()
                if (net in REMOVED_NETWORKS) throw UnsupportedTransportException(net)
            }
        }

        hops.forEachIndexed { i, hop ->
            if (hop.needsUdp && i > 0 && !hops[i - 1].carriesUdp) {
                throw UdpHopUnsupportedException(member = hop.label, previous = hops[i - 1].label)
            }
        }
        val entryOutbounds = entry?.let { liftServerlessDialer(it.rawJson, udp = servers.first().needsUdp) }.orEmpty()
        val last = servers.lastIndex
        fun tagOf(i: Int) = if (i == last) "proxy" else "proxy-h$i"
        return assemble(socksPort, options, forSpeedtest) {
            for (i in last downTo 0) {
                val dialer = when {
                    i > 0 -> tagOf(i - 1)
                    entry != null -> SERVERLESS_DIALER_TAG
                    else -> entryDialer(options)
                }
                when (val hop = servers[i]) {
                    is ChainHop.Xray -> add(proxyOutbound(hop.server, options, tag = tagOf(i), dialerProxy = dialer))
                    is ChainHop.SingBox -> add(singBoxOutbound(hop.fragment, hop.carrier, tagOf(i), dialer, options.singBox))
                    is ChainHop.Serverless -> Unit
                }
            }
            entryOutbounds.forEach { add(it) }
        }
    }

    fun buildAutoSelect(
        members: List<AutoMember>,
        tuning: AutoSelectTuning,
        options: BuildOptions = BuildOptions(),
    ): AutoSelectBuild {
        val group = autoSelectGroup(AutoSelectTags.GROUP, AutoSelectTags::member, members, tuning, options)
        if (group.tags.isEmpty()) throw AutoSelectNoMembersException(group.skipped.size)
        val json = assemble(LocalProxy.SOCKS_PORT, options, forSpeedtest = false) {
            group.outbounds.forEach { add(it) }
        }
        return AutoSelectBuild(json = json, memberProfiles = group.tags, skipped = group.skipped)
    }

    private class GroupBuild(val outbounds: List<JsonObject>, val tags: Map<String, String>, val skipped: List<String>)

    private fun autoSelectGroup(
        groupTag: String,
        memberTag: (Int) -> String,
        members: List<AutoMember>,
        tuning: AutoSelectTuning,
        options: BuildOptions,
    ): GroupBuild {
        val memberOutbounds = mutableListOf<JsonObject>()
        val tags = LinkedHashMap<String, String>()
        val skipped = mutableListOf<String>()
        for (m in members) {
            val tag = memberTag(tags.size)
            val lifted = runCatching {
                when (m) {
                    is AutoMember.Server ->
                        if (!coreCanBuild(m.server)) null

                        else listOf(proxyOutbound(m.server, options, tag = tag))
                    is AutoMember.Custom -> liftCustomOutbounds(m.rawJson, tag)

                    is AutoMember.SingBox ->
                        listOf(singBoxOutbound(m.fragment, m.carrier, tag, entryDialer(options), options.singBox))
                }
            }.getOrNull()
            if (lifted.isNullOrEmpty()) {
                skipped += m.profileId
            } else {
                memberOutbounds += lifted
                tags[tag] = m.profileId
            }
        }
        if (tags.isEmpty()) return GroupBuild(emptyList(), tags, skipped)
        val initialTag = tuning.initialProfileId
            ?.let { id -> tags.entries.firstOrNull { it.value == id }?.key }
        val group = buildJsonObject {
            put("tag", groupTag)
            put("protocol", "autoselect")
            putJsonObject("settings") {
                putJsonArray("outbounds") { tags.keys.forEach { add(it) } }
                val probe = tuning.probeUrl.ifBlank { AUTO_PROBE_URL }
                put("probeURL", probe)

                if (probe != AUTO_FALLBACK_PROBE_URL) put("fallbackProbeURL", AUTO_FALLBACK_PROBE_URL)
                put("probeTimeout", "${tuning.probeTimeoutSec.coerceIn(2, 20)}s")
                put("activeInterval", "${tuning.activeIntervalSec.coerceIn(10, 600)}s")
                put("sweepInterval", "${tuning.sweepIntervalMin.coerceIn(1, 120)}m")
                put("switchRatio", tuning.switchMarginPercent.coerceIn(5, 90) / 100.0)
                put("retry", tuning.retry)
                if (initialTag != null) put("initial", initialTag)
            }
        }
        return GroupBuild(listOf(group) + memberOutbounds, tags, skipped)
    }

    private const val AUTO_PROBE_URL = "https://www.gstatic.com/generate_204"
    private const val AUTO_FALLBACK_PROBE_URL = "https://cp.cloudflare.com/generate_204"

    private val NON_PROXY_PROTOCOLS = setOf("freedom", "direct", "blackhole", "block", "dns", "loopback")

    internal fun liftCustomOutbounds(rawJson: String, tag: String): List<JsonObject>? {
        val root = leanJson.parseToJsonElement(Jsonc.strip(rawJson)) as? JsonObject ?: return null
        val outbounds = (root["outbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return null
        fun tagOf(o: JsonObject) = (o["tag"] as? JsonPrimitive)?.content
        fun protocolOf(o: JsonObject) = (o["protocol"] as? JsonPrimitive)?.content?.lowercase()

        val main = outbounds.firstOrNull { tagOf(it) == "proxy" && protocolOf(it) !in NON_PROXY_PROTOCOLS }
            ?: outbounds.firstOrNull { protocolOf(it).let { p -> p != null && p !in NON_PROXY_PROTOCOLS } }
            ?: return null
        return liftWithDependencies(outbounds, main, tag)
    }

    internal fun liftServerlessDialer(rawJson: String, udp: Boolean): List<JsonObject> {
        val root = leanJson.parseToJsonElement(Jsonc.strip(rawJson)) as? JsonObject
            ?: throw ServerlessHopException(ServerlessHopException.Reason.NoDirectOutbound)
        val outbounds = (root["outbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        fun tagOf(o: JsonObject) = (o["tag"] as? JsonPrimitive)?.content
        fun protocolOf(o: JsonObject) = (o["protocol"] as? JsonPrimitive)?.content?.lowercase()
        fun masked(o: JsonObject, kind: String) =
            (((o["streamSettings"] as? JsonObject)?.get("finalmask") as? JsonObject)?.get(kind) as? JsonArray)
                ?.isNotEmpty() == true
        val direct = outbounds.filter { protocolOf(it) in DIRECT_PROTOCOLS }
        val routed = if (udp) null else (root["routing"] as? JsonObject)?.let(::tlsRouteTag)
            ?.let { routeTag -> direct.firstOrNull { tagOf(it) == routeTag } }
        val chosen = routed
            ?: direct.firstOrNull { masked(it, if (udp) "udp" else "tcp") }
            ?: direct.firstOrNull()
            ?: throw ServerlessHopException(ServerlessHopException.Reason.NoDirectOutbound)
        return liftWithDependencies(outbounds, chosen, SERVERLESS_DIALER_TAG)
    }

    private fun liftWithDependencies(outbounds: List<JsonObject>, main: JsonObject, tag: String): List<JsonObject> {
        fun tagOf(o: JsonObject) = (o["tag"] as? JsonPrimitive)?.content
        fun dependenciesOf(o: JsonObject): List<String> = listOfNotNull(
            ((o["streamSettings"] as? JsonObject)?.get("sockopt") as? JsonObject)
                ?.let { (it["dialerProxy"] as? JsonPrimitive)?.content },
            (o["proxySettings"] as? JsonObject)?.let { (it["tag"] as? JsonPrimitive)?.content },
        ).filter { it.isNotBlank() }
        val byTag = outbounds.mapNotNull { o -> tagOf(o)?.let { it to o } }.toMap()

        val kept = mutableListOf(main to tag)
        var cursor = 0
        while (cursor < kept.size && kept.size <= outbounds.size) {
            val (o, _) = kept[cursor++]
            for (dependency in dependenciesOf(o)) {
                val target = byTag[dependency] ?: continue
                if (kept.any { it.first === target }) continue
                kept += target to "$tag/$dependency"
            }
        }
        val renamed = kept.associate { (o, newTag) -> tagOf(o) to newTag }
        return kept.map { (o, newTag) -> retagOutbound(sanitizeOutbound(o), newTag, renamed) }
    }

    private fun retagOutbound(o: JsonObject, newTag: String, renamed: Map<String?, String>): JsonObject {
        fun repoint(obj: JsonObject, key: String): JsonObject = buildJsonObject {
            obj.forEach { (k, v) ->
                val target = (v as? JsonPrimitive)?.content?.let { renamed[it] }
                if (k == key && target != null) put(k, target) else put(k, v)
            }
        }
        return buildJsonObject {
            put("tag", newTag)
            o.forEach { (k, v) ->
                when {
                    k == "tag" || k == "mux" -> Unit
                    k == "streamSettings" && v is JsonObject -> put(k, buildJsonObject {
                        v.forEach { (sk, sv) ->
                            if (sk == "sockopt" && sv is JsonObject) put(sk, repoint(sv, "dialerProxy")) else put(sk, sv)
                        }
                    })
                    k == "proxySettings" && v is JsonObject -> put(k, repoint(v, "tag"))
                    else -> put(k, v)
                }
            }
        }
    }

    private fun assemble(
        socksPort: Int,
        options: BuildOptions,
        forSpeedtest: Boolean,
        proxyOutbounds: JsonArrayBuilder.() -> Unit,
    ): String {
        val namedOutbounds: Map<String, ServerConfig> = if (forSpeedtest) emptyMap() else {
            options.ruleOutbounds
                .mapNotNull { (ruleTag, server) ->

                    if (!coreCanBuild(server)) null
                    else emittedTagFor(ruleTag) to server
                }
                .toMap()
        }
        val groupOutbounds: Map<String, List<JsonObject>> = if (forSpeedtest) emptyMap() else {
            options.ruleGroups.mapNotNull { (ruleTag, group) ->
                val tag = emittedTagFor(ruleTag)
                val built = autoSelectGroup(
                    groupTag = tag,
                    memberTag = { i -> "$tag@$i" },
                    members = group.members,
                    tuning = options.ruleGroupTuning.copy(initialProfileId = group.initialProfileId),
                    options = options,
                )
                built.outbounds.takeIf { it.isNotEmpty() }?.let { tag to it }
            }.toMap()
        }
        fun resolveOutboundTag(ruleTag: String): String = when {
            ruleTag in BUILTIN_OUTBOUND_TAGS -> ruleTag
            emittedTagFor(ruleTag) in namedOutbounds -> emittedTagFor(ruleTag)
            emittedTagFor(ruleTag) in groupOutbounds -> emittedTagFor(ruleTag)
            else -> "proxy"
        }
        val serverOutbounds: List<JsonElement> = buildJsonArray { proxyOutbounds() } +
            namedOutbounds.map { (tag, server) -> serverOutbound(server, options, tag) } +
            groupOutbounds.values.flatten()
        val endpointHosts = endpointHosts(serverOutbounds)
        val config = buildJsonObject {
            putJsonObject("log") {
                put("logLevel", options.logLevel)

                put("access", if (options.logLevel == "debug" || options.logLevel == "info") "" else "none")
            }
            if (!forSpeedtest) {
                putJsonArray("inbounds") {
                    add(socksInbound(socksPort, options))
                    options.engineFront?.egress?.let { add(egressInbound(it)) }
                    if (options.appendHttpProxy) add(httpInbound(socksPort + 1, options))

                    lanInbounds(options).forEach { add(it) }
                }
            } else {
                putJsonArray("inbounds") {}
            }

            if (!forSpeedtest && (fakeDnsActive(options) || onionFakeDns(options))) {
                putJsonArray("fakedns") {
                    addJsonObject {
                        put("ipPool", FAKEDNS_POOL)
                        put("poolSize", FAKEDNS_POOL_SIZE)
                    }
                }
            }
            putJsonArray("outbounds") {
                serverOutbounds.forEach { add(it) }
                add(directOutbound())
                add(blockOutbound())

                if (!forSpeedtest && localDnsActive(options)) add(dnsOutbound())

                if (options.fragmentEnabled && options.dialerSocksPort == null) {
                    add(fragmentOutbound(options))
                }

                options.dialerSocksPort?.let { add(chainOutOutbound(it)) }
                options.engineFront?.egress?.let { add(egressOutbound(it)) }
            }
            val geo = options.geoAssetsAvailable

            val rules = if (forSpeedtest) emptyList() else effectiveRules(options.rulesets, geo, options.networkType, options.geoCodes)

            val dnsSplit = if (forSpeedtest) DnsSplit() else dnsSplit(rules, options, endpointHosts)
            if (!forSpeedtest) put("dns", dns(options, dnsSplit))
            putJsonObject("routing") {
                put("domainStrategy", options.domainStrategy)
                putJsonArray("rules") {
                    if (forSpeedtest) return@putJsonArray

                    if (options.engineFront?.egress != null) {
                        addJsonObject {
                            put("type", "field")
                            putJsonArray("inboundTag") { add(TAG_EGRESS_IN) }
                            put("outboundTag", TAG_EGRESS_OUT)
                        }
                    }

                    if (options.tunTraffic && !options.carrier) tunNoiseRules(TAG_SOCKS_IN).forEach { add(it) }

                    if (localDnsActive(options)) {
                        addJsonObject {
                            put("type", "field")
                            putJsonArray("inboundTag") { add(TAG_SOCKS_IN) }
                            put("port", "53")
                            put("outboundTag", TAG_DNS_OUT)
                        }
                    }

                    dnsRoutingRules(dnsSplit).forEach { add(it) }

                    if (options.engineFront?.onion == true) {
                        addJsonObject {
                            put("type", "field")
                            put("outboundTag", "proxy")
                            putJsonArray("domain") { add(ONION_DOMAIN) }
                        }
                    }

                    if (options.rulesets.isNotEmpty()) {
                        rules.forEach { r ->
                            addJsonObject {
                                put("type", "field")
                                put("outboundTag", resolveOutboundTag(r.outboundTag))
                                if (r.domains.isNotEmpty()) putJsonArray("domain") { r.domains.forEach { add(it) } }
                                if (r.ips.isNotEmpty()) putJsonArray("ip") { r.ips.forEach { add(it) } }
                                if (r.port.isNotBlank()) put("port", r.port)
                                if (r.network.isNotBlank()) put("network", r.network)
                                if (r.protocol.isNotEmpty()) putJsonArray("protocol") { r.protocol.forEach { add(it) } }
                            }
                        }
                    } else {
                        customRule(options.customBlockRules, "block", geo, options.geoCodes).forEach { add(it) }
                        customRule(options.customDirectRules, "direct", geo, options.geoCodes).forEach { add(it) }
                        customRule(options.customProxyRules, "proxy", geo, options.geoCodes).forEach { add(it) }
                    }
                    if (options.blockAds && geoSite(options, "category-ads-all")) {
                        addJsonObject {
                            put("type", "field")
                            put("outboundTag", "block")
                            putJsonArray("domain") { add("geosite:category-ads-all") }
                        }
                    }
                    if (options.bypassLan) {
                        addJsonObject {
                            put("type", "field")
                            put("outboundTag", "direct")
                            putJsonArray("ip") {
                                if (geoIp(options, "private")) {
                                    add("geoip:private")
                                } else {
                                    PRIVATE_RANGES.forEach { add(it) }
                                }
                            }
                        }
                        addJsonObject {
                            put("type", "field")
                            put("outboundTag", "direct")
                            putJsonArray("domain") { lanDomains(options).forEach { add(it) } }
                        }
                    }

                    if (options.bypassIran && geoIp(options, "ir")) {
                        addJsonObject {
                            put("type", "field")
                            put("outboundTag", "direct")
                            putJsonArray("ip") { add("geoip:ir") }
                        }
                    }
                    if (options.bypassIran && geoSite(options, "category-ir")) {
                        addJsonObject {
                            put("type", "field")
                            put("outboundTag", "direct")
                            putJsonArray("domain") { add("geosite:category-ir") }
                        }
                    }

                    if (options.engineFront != null && !options.engineFront.udp) {
                        addJsonObject {
                            put("type", "field")
                            put("network", "udp")
                            put("outboundTag", "block")
                        }
                    }
                }
            }
            if (!forSpeedtest) {
                put("policy", statsPolicy(slowUpstream = options.engineFront != null))
                putJsonObject("stats") {}
            }
        }
        return prettyJson.encodeToString(JsonObject.serializer(), config)
    }

    data class BuildOptions(

        val singBox: SingBoxTuning = SingBoxTuning(),
        val logLevel: String = "warning",
        val domainStrategy: String = "AsIs",
        val sniffing: Boolean = true,
        val routeOnly: Boolean = false,

        val carrier: Boolean = false,

        val tunTraffic: Boolean = false,
        val bypassLan: Boolean = true,
        val bypassIran: Boolean = false,
        val blockAds: Boolean = false,

        val geoAssetsAvailable: Boolean = false,

        val geoCodes: GeoCodes? = null,
        val customProxyRules: List<String> = emptyList(),
        val customDirectRules: List<String> = emptyList(),
        val customBlockRules: List<String> = emptyList(),

        val rulesets: List<dev.cluvex.zedsecure.domain.model.RulesetItem> = emptyList(),

        val networkType: String? = null,

        val ruleOutbounds: Map<String, ServerConfig> = emptyMap(),

        val ruleGroups: Map<String, RuleGroup> = emptyMap(),

        val ruleGroupTuning: AutoSelectTuning = AutoSelectTuning(),
        val remoteDns: String = "https://1.1.1.1/dns-query",

        val serverDns: List<String> = emptyList(),
        val directDns: String = "1.1.1.1",
        val muxEnabled: Boolean = false,
        val muxConcurrency: Int = 8,
        val fragmentEnabled: Boolean = false,
        val fragmentPackets: String = "tlshello",
        val fragmentLength: String = "10-20",
        val fragmentInterval: String = "10-20",

        val fragmentMaxSplit: Int = 0,

        val lan: LanShare? = null,

        val appendHttpProxy: Boolean = false,

        val localDns: Boolean = false,

        val fakeDns: Boolean = false,

        val outboundDomainResolve: String = "1",

        val resolvedServerHosts: Map<String, List<String>> = emptyMap(),

        val dnsHosts: String = "",

        val preferIpv6: Boolean = false,

        val muxXudpConcurrency: Int = 16,
        val muxXudpQuic: String = "reject",

        val dialerSocksPort: Int? = null,

        val engineFront: EngineFront? = null,

        val useSystemCa: Boolean = false,
    )

    data class LanShare(
        val port: Int,
        val username: String,
        val password: String,
        val udp: Boolean,
        val auth: Boolean = true,
        val http: Boolean = false,
    ) {
        val isUsable: Boolean
            get() = (!auth || username.isNotBlank() && password.isNotBlank()) &&
                port in 1..65534 && !LocalPorts.isInternal(port) && !LocalPorts.isInternal(port + 1)
    }

    private fun lanInbounds(options: BuildOptions, taken: JsonElement? = null): List<JsonObject> {
        val lan = options.lan?.takeIf { it.isUsable } ?: return emptyList()
        val ports = (taken as? JsonArray).orEmpty().mapNotNull { ((it as? JsonObject)?.get("port") as? JsonPrimitive)?.content?.trim() }
        return buildList {
            if (lan.port.toString() !in ports) add(lanSocksInbound(lan, options))
            if (options.appendHttpProxy && (lan.port + 1).toString() !in ports) add(lanHttpInbound(lan))
        }
    }

    fun tunNoiseRules(inboundTag: String): List<JsonObject> = listOf(
        buildJsonObject {
            put("type", "field")
            putJsonArray("inboundTag") { add(inboundTag) }
            put("network", "udp")
            put("port", TUN_NOISE_PORTS)
            put("outboundTag", "block")
        },
        buildJsonObject {
            put("type", "field")
            putJsonArray("inboundTag") { add(inboundTag) }
            putJsonArray("ip") { TUN_NOISE_IPS.forEach { add(it) } }
            put("outboundTag", "block")
        },
    )

    private fun dnsServerHost(address: String): String? {
        val rest = address.trim().substringAfter("://", "")
        if (rest.isEmpty()) return null
        val hostPort = rest.substringBefore('/').substringBefore('?')
        if (hostPort.startsWith("[")) return null
        val host = hostPort.substringBefore(':').lowercase()
        return host.takeIf { it.isNotEmpty() && !isIpLiteral(it) }
    }

    private fun lanDomains(options: BuildOptions): List<String> =
        if (geoSite(options, "private")) listOf("geosite:private")
        else listOf("domain:localhost", "domain:local", "domain:lan")

    private fun geoSite(options: BuildOptions, code: String): Boolean =
        options.geoAssetsAvailable && options.geoCodes?.hasSite(code) != false

    private fun geoIp(options: BuildOptions, code: String): Boolean =
        options.geoAssetsAvailable && options.geoCodes?.hasIp(code) != false

    private fun localDnsActive(options: BuildOptions): Boolean = options.localDns && !options.carrier

    private fun fakeDnsActive(options: BuildOptions): Boolean = localDnsActive(options) && options.fakeDns

    private fun outboundResolveActive(options: BuildOptions): Boolean =

        options.dialerSocksPort == null && options.outboundDomainResolve != "0" &&
            options.resolvedServerHosts.isNotEmpty()

    private fun resolvedIps(host: String, options: BuildOptions): List<String>? {
        if (!outboundResolveActive(options) || isIpLiteral(host)) return null
        return options.resolvedServerHosts[host]
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && isIpLiteral(it) }
            ?.takeIf { it.isNotEmpty() }
    }

    private fun pinsServerHost(s: ServerConfig, options: BuildOptions): Boolean =
        options.outboundDomainResolve == "1" && resolvedIps(s.address, options) != null

    private fun dialAddress(s: ServerConfig, options: BuildOptions): String {
        if (options.outboundDomainResolve != "2") return s.address
        val ip = resolvedIps(s.address, options)?.firstOrNull() ?: return s.address
        val net = s.transport.network.lowercase()
        val hostHeader = s.transport.host?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val sni = s.tls.sni?.trim()?.takeIf { it.isNotEmpty() }
        val nameIsExplicit = when {
            s.protocol == Protocol.HYSTERIA || s.protocol == Protocol.MASQUE -> sni != null
            s.protocol.isWireguardFamily -> true
            else -> when (s.tls.security.lowercase()) {
                "tls" -> sni != null || hostHeader != null
                else -> true
            }
        }
        val hostHeaderSafe = net !in HOST_HEADER_TRANSPORTS || hostHeader != null
        return if (nameIsExplicit && hostHeaderSafe) ip else s.address
    }

    private val HOST_HEADER_TRANSPORTS = setOf("ws", "websocket", "httpupgrade", "xhttp", "splithttp")

    fun dnsServerAddress(entry: String): String? {
        val v = entry.trim()
        if (v.isEmpty() || v.contains('$')) return null
        if (v.contains("://")) return v
        val host = when {
            v.startsWith("[") -> v.substringAfter('[').substringBefore(']')
            v.count { it == ':' } == 1 -> v.substringBefore(':')
            else -> v
        }
        return host.takeIf { isIpLiteral(it) }
    }

    fun isIpLiteral(value: String): Boolean {
        val v = value.trim().removePrefix("[").removeSuffix("]")
        if (v.isEmpty()) return false
        val parts = v.split('.')
        if (parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() <= 255 }) {
            return true
        }
        return v.contains(':') && v.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putSockopt(
        s: ServerConfig,
        options: BuildOptions,
        dialerProxy: String?,
    ) {
        val pin = pinsServerHost(s, options)
        if (dialerProxy == null && !pin) return
        putJsonObject("sockopt") {
            if (dialerProxy != null) put("dialerProxy", dialerProxy)
            if (pin) {
                put("domainStrategy", "UseIP")
                putJsonObject("happyEyeballs") {
                    put("prioritizeIPv6", options.preferIpv6)
                    put("interleave", 2)
                }
            }
        }
    }

    private fun customRule(
        entries: List<String>,
        outboundTag: String,
        geoAssetsAvailable: Boolean = true,
        codes: GeoCodes? = null,
    ): List<JsonObject> {
        val clean = entries
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        if (clean.isEmpty()) return emptyList()

        val rawIps = clean.filter { RoutingMigration.looksLikeAddress(it) }
        val rawDomains = clean - rawIps.toSet()

        val ips = RuleValidation.usableIps(rawIps, geoAssetsAvailable, codes)
        val domains = RuleValidation.usableDomains(rawDomains, geoAssetsAvailable, codes)

        return buildList {
            if (domains.isNotEmpty()) add(
                buildJsonObject {
                    put("type", "field")
                    put("outboundTag", outboundTag)
                    putJsonArray("domain") { domains.forEach { add(it) } }
                },
            )
            if (ips.isNotEmpty()) add(
                buildJsonObject {
                    put("type", "field")
                    put("outboundTag", outboundTag)
                    putJsonArray("ip") { ips.forEach { add(it) } }
                },
            )
        }
    }

    private val PRIVATE_RANGES = RulesetPresets.PRIVATE_RANGES

    private data class DnsSplit(

        val domesticServers: List<Pair<String, List<String>>> = emptyList(),

        val proxyDomains: List<String> = emptyList(),

        val blockedDomains: List<String> = emptyList(),

        val enabled: Boolean = false,
    )

    private fun endpointHosts(outbounds: List<JsonElement>): List<String> = outbounds
        .mapNotNull { it as? JsonObject }
        .flatMap { outbound ->
            when ((outbound["protocol"] as? JsonPrimitive)?.content) {
                "wireguard" -> {
                    val peers = ((outbound["settings"] as? JsonObject)?.get("peers") as? JsonArray).orEmpty()
                    peers.mapNotNull { peer -> ((peer as? JsonObject)?.get("endpoint") as? JsonPrimitive)?.content }
                        .map { endpoint -> if (endpoint.startsWith("[")) "" else endpoint.substringBeforeLast(':', endpoint).trim() }
                }
                "singbox" -> singBoxServerHosts((outbound["settings"] as? JsonObject)?.get("config") as? JsonObject)
                else -> emptyList()
            }
        }
        .mapNotNull { host -> host.trim().takeIf { it.isNotEmpty() && !isIpLiteral(it) }?.let { "full:$it" } }
        .distinct()

    private fun singBoxServerHosts(config: JsonObject?): List<String> {
        if (config == null) return emptyList()
        val items = listOf("outbounds", "endpoints").flatMap { key -> (config[key] as? JsonArray).orEmpty() }
            .mapNotNull { it as? JsonObject }
        return items.flatMap { item ->
            val server = (item["server"] as? JsonPrimitive)?.contentOrNull
            val peers = (item["peers"] as? JsonArray).orEmpty().mapNotNull { peer ->
                ((peer as? JsonObject)?.get("address") as? JsonPrimitive)?.contentOrNull
            }
            listOfNotNull(server) + peers
        }
    }

    private fun dnsSplit(rules: List<EffectiveRule>, options: BuildOptions, endpointHosts: List<String> = emptyList()): DnsSplit {
        val domestic = mutableListOf<Pair<String, List<String>>>()
        val proxied = mutableListOf<String>()
        val blocked = mutableListOf<String>()

        domestic += "${TAG_DOMESTIC_DNS}-base" to (lanDomains(options) + endpointHosts).distinct()

        rules.forEachIndexed { index, r ->
            if (r.domains.isEmpty()) return@forEachIndexed
            when {
                r.outboundTag == "block" -> blocked += r.domains
                r.outboundTag == "direct" ->
                    domestic += "${TAG_DOMESTIC_DNS}-$index" to r.domains

                else -> proxied += r.domains
            }
        }
        return DnsSplit(
            domesticServers = domestic,
            proxyDomains = proxied.distinct(),
            blockedDomains = blocked.distinct(),
            enabled = true,
        )
    }

    private fun dnsRoutingRules(split: DnsSplit): List<JsonObject> {
        if (!split.enabled) return emptyList()
        return buildList {
            if (split.domesticServers.isNotEmpty()) add(
                buildJsonObject {
                    put("type", "field")
                    put("outboundTag", "direct")
                    putJsonArray("inboundTag") { split.domesticServers.forEach { add(it.first) } }
                },
            )

            add(
                buildJsonObject {
                    put("type", "field")
                    put("outboundTag", "proxy")
                    putJsonArray("inboundTag") { add(TAG_DNS_MODULE) }
                },
            )
        }
    }

    private fun dns(options: BuildOptions, split: DnsSplit) = buildJsonObject {
        val hosts = options.dnsHosts.split(',', '\n').mapNotNull {
            val e = it.trim()
            val i = e.lastIndexOf(':')
            if (i > 0) e.substring(0, i).trim() to e.substring(i + 1).trim() else null
        }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }

        val dnsServerHosts = (listOf(options.remoteDns, options.directDns) + options.serverDns)
            .mapNotNull { dnsServerHost(it) }
            .distinct()
            .mapNotNull { host -> KNOWN_DNS_HOSTS[host]?.let { host to it } }
            .filter { (host, _) -> hosts.none { it.first.equals(host, ignoreCase = true) } }

        val pinnedServers = if (options.outboundDomainResolve == "1") {
            options.resolvedServerHosts.keys.mapNotNull { host ->
                resolvedIps(host, options)?.let { host to it }
            }
        } else emptyList()
        if (hosts.isNotEmpty() || split.blockedDomains.isNotEmpty() || pinnedServers.isNotEmpty() || dnsServerHosts.isNotEmpty()) putJsonObject("hosts") {
            pinnedServers.forEach { (host, ips) ->
                if (ips.size == 1) put(host, ips[0]) else putJsonArray(host) { ips.forEach { add(it) } }
            }

            dnsServerHosts.forEach { (host, ips) -> putJsonArray(host) { ips.forEach { add(it) } } }

            split.blockedDomains.forEach { put(it, "127.0.0.1") }

            hosts.forEach { (d, a) -> put(d, a) }
        }
        putJsonArray("servers") {
            if (fakeDnsActive(options)) add("fakedns")
            if (onionFakeDns(options)) addJsonObject {
                put("address", "fakedns")
                putJsonArray("domains") { add(ONION_DOMAIN) }
                put("skipFallback", true)
            }
            options.serverDns.forEach { add(it) }
            add(options.remoteDns)
            if (fakeDnsActive(options)) addJsonObject {
                put("address", options.remoteDns)
                putJsonArray("domains") { REAL_ANSWER_DOMAINS.forEach { add(it) } }
                put("skipFallback", true)
            }
            if (split.proxyDomains.isNotEmpty()) addJsonObject {
                put("address", options.remoteDns)
                putJsonArray("domains") { split.proxyDomains.forEach { add(it) } }
            }
            split.domesticServers.forEach { (tag, domains) ->
                addJsonObject {
                    put("address", options.directDns)
                    putJsonArray("domains") { domains.forEach { add(it) } }

                    put("skipFallback", true)
                    put("tag", tag)
                }
            }
        }

        put("tag", TAG_DNS_MODULE)

        put("queryStrategy", if (options.preferIpv6) "UseIP" else "UseIPv4")
    }

    fun normalizeRawJson(
        rawJson: String,
        socksPort: Int = LocalProxy.SOCKS_PORT,
        forSpeedtest: Boolean = false,

        geoAssetsAvailable: Boolean = true,

        options: BuildOptions = BuildOptions(),
    ): String {
        val root = ImportedListeners.xray(leanJson.parseToJsonElement(Jsonc.strip(rawJson)) as JsonObject)

        val patched = buildJsonObject {
            root.forEach { (k, v) ->
                when (k) {
                    "inbounds" -> putJsonArray("inbounds") {
                        if (forSpeedtest) return@putJsonArray

                        var rewroteSocks = false
                        (v as? JsonArray)?.forEach { ib ->
                            if (!rewroteSocks && ib is JsonObject &&
                                (ib["protocol"] as? JsonPrimitive)?.content?.lowercase() in LOCAL_INBOUND_PROTOCOLS
                            ) {
                                add(buildJsonObject {
                                    ib.forEach { (key, x) -> if (key != "port" && key != "listen") put(key, x) }
                                    put("listen", "127.0.0.1")
                                    put("port", socksPort)
                                })
                                rewroteSocks = true
                            } else {
                                add(ib)
                            }
                        }
                        if (!rewroteSocks) add(socksInbound(socksPort))
                        lanInbounds(options, taken = v).forEach { add(it) }
                    }

                    "outbounds" -> putJsonArray("outbounds") {
                        val outbounds = (v as? JsonArray).orEmpty()
                        val ordered = if (forSpeedtest) probeFirst(outbounds, root["routing"] as? JsonObject) else outbounds
                        ordered.forEach { ob ->
                            add(if (ob is JsonObject) sanitizeOutbound(ob, forSpeedtest) else ob)
                        }
                    }

                    "routing" -> if (!forSpeedtest) put(
                        "routing",
                        if (geoAssetsAvailable || v !is JsonObject) v else stripGeoFromRouting(v),
                    )
                    "dns", "fakedns" -> if (!forSpeedtest) put(k, v)
                    "policy" -> if (!forSpeedtest) put("policy", withStatsPolicy(v as? JsonObject))
                    "stats" -> Unit
                    "api", "metrics" -> if (!forSpeedtest) put(k, v)

                    "log" -> put("log", quietAccessLog(v))
                    else -> put(k, v)
                }
            }
            if (!forSpeedtest && root["inbounds"] == null) {
                putJsonArray("inbounds") {
                    add(socksInbound(socksPort))
                    lanInbounds(options).forEach { add(it) }
                }
            }
            if (forSpeedtest && root["inbounds"] == null) {
                putJsonArray("inbounds") {}
            }

            if (!forSpeedtest) {
                if (root["policy"] !is JsonObject) put("policy", statsPolicy())
                putJsonObject("stats") {}
            }
        }

        return if (forSpeedtest) leanJson.encodeToString(JsonObject.serializer(), patched)
        else prettyJson.encodeToString(JsonObject.serializer(), patched)
    }

    private fun withStatsPolicy(policy: JsonObject?): JsonObject {
        val base = statsPolicy()
        if (policy == null) return base
        return buildJsonObject {
            policy.forEach { (k, v) -> if (k != "levels" && k != "system") put(k, v) }
            putJsonObject("levels") {
                (base["levels"] as? JsonObject)?.forEach { (k, v) -> put(k, v) }
                (policy["levels"] as? JsonObject)?.forEach { (k, v) -> put(k, v) }
            }
            putJsonObject("system") {
                (policy["system"] as? JsonObject)?.forEach { (k, v) -> put(k, v) }
                put("statsOutboundUplink", true)
                put("statsOutboundDownlink", true)
            }
        }
    }

    private fun probeFirst(outbounds: List<JsonElement>, routing: JsonObject?): List<JsonElement> {
        fun protocolOf(o: JsonObject) = (o["protocol"] as? JsonPrimitive)?.content?.lowercase()
        val first = outbounds.firstOrNull() as? JsonObject ?: return outbounds
        if (protocolOf(first) !in NON_PROXY_PROTOCOLS) return outbounds
        val tag = routing?.let(::tlsRouteTag) ?: return outbounds
        val target = outbounds.firstOrNull { (it as? JsonObject)?.get("tag")?.let { t -> (t as? JsonPrimitive)?.content } == tag }
            as? JsonObject ?: return outbounds
        if (protocolOf(target) in DEAD_END_PROTOCOLS) return outbounds
        return listOf(target) + outbounds.filter { it !== target }
    }

    private fun tlsRouteTag(routing: JsonObject): String? {
        val rules = routing["rules"] as? JsonArray ?: return null
        for (element in rules) {
            val rule = element as? JsonObject ?: continue
            if (rule.keys.any { it in UNPROBEABLE_RULE_KEYS }) continue
            val network = rule["network"]
            if (network != null && "tcp" !in listValues(network)) continue
            val port = rule["port"]
            if (port != null && !portCovers(port, 443)) continue
            val protocol = rule["protocol"]
            if (protocol != null && "tls" !in listValues(protocol)) continue
            val ips = rule["ip"]
            if (ips != null && listValues(ips).none { it == "0.0.0.0/0" || it.startsWith("geoip:!") }) continue
            return (rule["outboundTag"] as? JsonPrimitive)?.content
        }
        return null
    }

    private fun listValues(value: JsonElement): List<String> = when (value) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.content }
        is JsonPrimitive -> value.content.split(',')
        else -> emptyList()
    }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    private fun portCovers(value: JsonElement, port: Int): Boolean = listValues(value).any { part ->
        val bounds = part.split('-').mapNotNull { it.trim().toIntOrNull() }
        when (bounds.size) {
            1 -> bounds[0] == port
            2 -> port in bounds[0]..bounds[1]
            else -> false
        }
    }

    fun referencesGeoData(rawJson: String): Boolean = runCatching {
        val root = leanJson.parseToJsonElement(Jsonc.strip(rawJson)) as JsonObject
        val rules = (root["routing"] as? JsonObject)?.get("rules") as? JsonArray ?: return false
        rules.any { rule ->
            val o = rule as? JsonObject ?: return@any false
            val domains = (o["domain"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
            val ips = (o["ip"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
            domains.any { RuleValidation.isGeoDomain(it) } || ips.any { RuleValidation.isGeoIp(it) }
        }
    }.getOrDefault(false)

    private fun stripGeoFromRouting(routing: JsonObject): JsonObject = buildJsonObject {
        routing.forEach { (k, v) ->
            if (k != "rules" || v !is JsonArray) {
                put(k, v)
                return@forEach
            }
            putJsonArray("rules") {
                v.forEach inner@{ rule ->
                    val o = rule as? JsonObject ?: run { add(rule); return@inner }
                    val rawDomains = (o["domain"] as? JsonArray).orEmpty()
                        .mapNotNull { (it as? JsonPrimitive)?.content }
                    val rawIps = (o["ip"] as? JsonArray).orEmpty()
                        .mapNotNull { (it as? JsonPrimitive)?.content }
                    if (rawDomains.none { RuleValidation.isGeoDomain(it) } &&
                        rawIps.none { RuleValidation.isGeoIp(it) }
                    ) {
                        add(o)
                        return@inner
                    }
                    val domains = rawDomains.filterNot { RuleValidation.isGeoDomain(it) }
                    val ips = rawIps.filterNot { RuleValidation.isGeoIp(it) }
                    if (rawDomains.isNotEmpty() && domains.isEmpty()) return@inner
                    if (rawIps.isNotEmpty() && ips.isEmpty()) return@inner
                    add(
                        buildJsonObject {
                            o.forEach { (key, value) ->
                                when (key) {
                                    "domain" -> if (domains.isNotEmpty()) {
                                        putJsonArray("domain") { domains.forEach { add(it) } }
                                    }
                                    "ip" -> if (ips.isNotEmpty()) {
                                        putJsonArray("ip") { ips.forEach { add(it) } }
                                    }
                                    else -> put(key, value)
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    private fun sanitizeOutbound(ob: JsonObject, forSpeedtest: Boolean = false): JsonObject = buildJsonObject {
        val protocol = (ob["protocol"] as? JsonPrimitive)?.content?.lowercase()
        ob.forEach { (k, v) ->
            when {
                k == "mux" && forSpeedtest -> Unit
                k == "streamSettings" && v is JsonObject -> put("streamSettings", sanitizeStreamSettings(v))
                k == "settings" && v is JsonObject -> put("settings", sanitizeSettings(protocol, v))
                else -> put(k, v)
            }
        }
    }

    private fun sanitizeSettings(protocol: String?, settings: JsonObject): JsonObject = buildJsonObject {
        settings.forEach { (k, v) ->
            if (k != "servers" || v !is JsonArray) {
                put(k, v); return@forEach
            }
            putJsonArray("servers") {
                v.forEach { entry ->
                    val server = entry as? JsonObject
                    if (server == null) {
                        add(entry); return@forEach
                    }
                    if (protocol == "shadowsocks") {
                        val method = (server["method"] as? JsonPrimitive)?.content?.trim()?.lowercase()
                        if (method != null && method in UNSUPPORTED_SS_CIPHERS) {
                            throw ConfigParseException(
                                "This config uses the Shadowsocks cipher \"$method\", which this core removed",
                                ConfigParseException.Reason.UnsupportedSsCipher,
                            )
                        }
                    }
                    addJsonObject {
                        server.forEach { (sk, sv) ->

                            val dropFlow = protocol == "trojan" && sk == "flow" &&
                                (sv as? JsonPrimitive)?.content.orEmpty().isNotBlank()
                            if (!dropFlow) put(sk, sv)
                        }
                    }
                }
            }
        }
    }

    private fun sanitizeStreamSettings(ss: JsonObject): JsonObject = buildJsonObject {
        val network = (ss["network"] as? JsonPrimitive)?.content?.lowercase()

        if (network != null && network in REMOVED_NETWORKS) throw UnsupportedTransportException(network)
        ss.forEach { (k, v) ->
            if (k == "tlsSettings" && v is JsonObject) put("tlsSettings", sanitizeTlsSettings(v))
            else put(k, v)
        }
    }

    private fun sanitizeTlsSettings(tls: JsonObject): JsonObject = buildJsonObject {
        val insecure = (tls["allowInsecure"] as? JsonPrimitive)?.content == "true"
        val pinned = (tls["pinnedPeerCertSha256"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        val serverName = (tls["serverName"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        val hasVcn = (tls["verifyPeerCertByName"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } != null
        tls.forEach { (k, v) ->
            if (k == "allowInsecure") return@forEach
            put(k, v)
        }
        if (insecure && pinned == null && !hasVcn && serverName != null) {
            put("verifyPeerCertByName", serverName)
        }
    }

    private val UNSUPPORTED_SS_CIPHERS = setOf("none", "plain")

    private fun socksInbound(port: Int, options: BuildOptions = BuildOptions()) = buildJsonObject {
        put("tag", TAG_SOCKS_IN)
        put("port", port)
        put("protocol", "socks")

        put("listen", "127.0.0.1")
        putJsonObject("settings") {
            put("auth", "noauth")
            put("udp", true)
            put("userLevel", 8)
        }
        put("sniffing", sniffingBlock(options))
    }

    private fun sniffingBlock(options: BuildOptions): JsonObject = buildJsonObject {
        val fake = fakeDnsActive(options) || onionFakeDns(options)
        put("enabled", (options.sniffing || fake) && !options.carrier)
        putJsonArray("destOverride") {
            if (options.sniffing) { add("http"); add("tls"); add("quic") }
            if (fake) add("fakedns")
        }
        put("routeOnly", options.routeOnly)
    }

    private fun httpInbound(port: Int, options: BuildOptions = BuildOptions()) = buildJsonObject {
        put("tag", "http-in")
        put("port", port)
        put("protocol", "http")
        put("listen", "127.0.0.1")
        putJsonObject("settings") { put("userLevel", 8) }
    }

    private fun lanSocksInbound(lan: LanShare, options: BuildOptions) = buildJsonObject {
        put("tag", "socks-lan")
        put("port", lan.port)
        put("protocol", "socks")
        put("listen", "0.0.0.0")
        putJsonObject("settings") {
            if (lan.auth) {
                put("auth", "password")
                putJsonArray("accounts") {
                    addJsonObject {
                        put("user", lan.username)
                        put("pass", lan.password)
                    }
                }
            } else {
                put("auth", "noauth")
            }
            put("udp", lan.udp)
            put("userLevel", 8)
        }
        put("sniffing", sniffingBlock(options))
    }

    private fun lanHttpInbound(lan: LanShare) = buildJsonObject {
        put("tag", "http-lan")
        put("port", lan.port + 1)
        put("protocol", "http")
        put("listen", "0.0.0.0")
        putJsonObject("settings") {
            if (lan.auth) {
                putJsonArray("accounts") {
                    addJsonObject {
                        put("user", lan.username)
                        put("pass", lan.password)
                    }
                }
            }
            put("userLevel", 8)
        }
    }

    private fun dnsOutbound() = buildJsonObject {
        put("tag", TAG_DNS_OUT)
        put("protocol", "dns")
    }

    private fun directOutbound() = buildJsonObject {
        put("tag", "direct")
        put("protocol", "freedom")
        putJsonObject("streamSettings") {
            putJsonObject("sockopt") { put("domainStrategy", "UseIP") }
        }
    }

    private fun blockOutbound() = buildJsonObject {
        put("tag", "block")
        put("protocol", "blackhole")
    }

private fun quietAccessLog(value: JsonElement): JsonElement {
    val log = value as? JsonObject ?: return value
    val level = (log.entries.firstOrNull { it.key.equals("loglevel", ignoreCase = true) }?.value as? JsonPrimitive)?.content
    if (level == "debug" || level == "info") return log
    return JsonObject(log + ("access" to JsonPrimitive("none")))
}

private fun statsPolicy(slowUpstream: Boolean = false) = buildJsonObject {
        putJsonObject("levels") {
            if (slowUpstream) putJsonObject("0") { put("handshake", ENGINE_HANDSHAKE_SEC) }
            putJsonObject("8") {
                put("connIdle", 300)
                put("downlinkOnly", 1)
                put("handshake", 4)
                put("uplinkOnly", 1)
                put("statsUserUplink", false)
                put("statsUserDownlink", false)
            }
        }
        putJsonObject("system") {
            put("statsOutboundUplink", true)
            put("statsOutboundDownlink", true)
        }
    }

    private fun serverOutbound(s: ServerConfig, options: BuildOptions, tag: String): JsonObject =
        if (s.runOnSingBox && SingBoxConvert.canRun(s)) {
            val carrier = SingBoxConvert.tagOf(s)
            singBoxOutbound(SingBoxConvert.fragment(s, carrier), carrier, tag, entryDialer(options), options.singBox)
        } else {
            proxyOutbound(s, options, tag = tag)
        }

    private fun proxyOutbound(
        s: ServerConfig,
        options: BuildOptions = BuildOptions(),
        tag: String = "proxy",

        dialerProxy: String? = entryDialer(options),
    ) = buildJsonObject {
        val address = dialAddress(s, options)
        put("tag", tag)
        put("protocol", s.protocol.id)
        putJsonObject("settings") {
            when (s.protocol) {
                Protocol.VLESS -> putJsonArray("vnext") {
                    addJsonObject {
                        put("address", address)
                        put("port", s.port)
                        putJsonArray("users") {
                            addJsonObject {
                                put("id", s.userId)
                                put("encryption", s.encryption.ifBlank { "none" })
                                put("level", 8)
                                val flow = s.flow?.lowercase()
                                if (flow != null && flow in ALLOWED_VLESS_FLOWS) put("flow", flow)
                            }
                        }
                    }
                }
                Protocol.VMESS -> putJsonArray("vnext") {
                    addJsonObject {
                        put("address", address)
                        put("port", s.port)
                        putJsonArray("users") {
                            addJsonObject {
                                put("id", s.userId)
                                put("alterId", s.alterId ?: 0)
                                put("security", s.vmessSecurity.ifBlank { "auto" })
                                put("level", 8)
                            }
                        }
                    }
                }

                Protocol.TROJAN -> putJsonArray("servers") {
                    addJsonObject {
                        put("address", address)
                        put("password", s.userId)
                        put("port", s.port)
                        put("level", 8)
                    }
                }
                Protocol.SHADOWSOCKS -> putJsonArray("servers") {
                    addJsonObject {
                        put("address", address)

                        put("method", s.shadowsocksMethod?.takeIf { it.isNotBlank() } ?: "aes-256-gcm")
                        put("password", s.userId)
                        put("port", s.port)
                        put("level", 8)
                    }
                }

                Protocol.SOCKS, Protocol.HTTP -> {
                    putJsonArray("servers") {
                        addJsonObject {
                            put("address", address)
                            put("port", s.port)
                            if (s.username.isNotBlank() || s.userId.isNotBlank()) {
                                putJsonArray("users") {
                                    addJsonObject {
                                        put("user", s.username)
                                        put("pass", s.userId)
                                        put("level", 8)
                                    }
                                }
                            }
                        }
                    }
                    if (s.protocol == Protocol.HTTP) masqueHeaders(s.transport.headers)?.let { put("headers", it) }
                }
                Protocol.WIREGUARD, Protocol.AMNEZIAWG -> {
                    put("secretKey", s.secretKey)
                    putJsonArray("address") {
                        val addresses = s.localAddresses.ifEmpty { listOf("172.16.0.2/32") }
                        addresses.forEach { add(it) }
                    }
                    val mtu = s.wireguardMtu ?: DEFAULT_WIREGUARD_MTU
                    put("mtu", if (insideTunnel(dialerProxy)) minOf(mtu, DEFAULT_WIREGUARD_MTU) else mtu)

                    s.reserved
                        ?.takeIf { it.isNotBlank() }
                        ?.let { SingBoxConvert.reservedOf(it) }
                        ?.takeIf { it.any { b -> b != 0 } }
                        ?.let { bytes -> putJsonArray("reserved") { bytes.forEach { add(it) } } }
                    putJsonArray("peers") {
                        addJsonObject {
                            put("publicKey", s.peerPublicKey)
                            s.preSharedKey?.takeIf { it.isNotBlank() }?.let { put("preSharedKey", it) }

                            val endpointHost =
                                if (address.contains(":") && !address.startsWith("[")) "[$address]" else address
                            put("endpoint", "$endpointHost:${s.port}")

                            s.wireguardKeepalive?.let { put("keepAlive", it) }
                            putJsonArray("allowedIPs") {
                                s.allowedIps.ifEmpty { listOf("0.0.0.0/0", "::/0") }.forEach { add(it) }
                            }
                        }
                    }

                    val wgDns = s.dnsServers.mapNotNull(::dnsServerAddress).filter { !it.contains("://") }
                    if (wgDns.isNotEmpty()) putJsonArray("remoteDNS") { wgDns.forEach { add(it) } }

                    val awgEntries = s.awg.entries
                    if (awgEntries.isNotEmpty()) {
                        putJsonObject("awg") {
                            awgEntries.forEach { (k, v) -> put(AwgConfig.CONF_NAME[k] ?: k, v) }
                        }
                    }
                }

                Protocol.HYSTERIA -> {
                    put("address", address)
                    put("port", s.port)
                    put("version", 2)
                }

                Protocol.MASQUE -> {
                    put("address", address)
                    put("port", s.port)
                    val dns = s.dnsServers.mapNotNull(::dnsServerAddress).filter { !it.contains("://") }
                    if (dns.isNotEmpty()) putJsonArray("remoteDNS") { dns.forEach { add(it) } }
                }
            }
        }

        if (s.protocol.supportsTransport || s.protocol == Protocol.SOCKS || s.protocol == Protocol.HTTP) {
            put("streamSettings", streamSettings(s, options, dialerProxy))

            val xdrive = s.transport.network.equals("xdrive", ignoreCase = true)
            if (tag == "proxy" || xdrive) {
                putJsonObject("mux") {
                    put("enabled", xdrive || options.muxEnabled && s.protocol.supportsMux)
                    put("concurrency", if (xdrive) options.muxConcurrency.coerceAtLeast(1) else options.muxConcurrency)
                    put("xudpConcurrency", if (xdrive) options.muxXudpConcurrency.coerceAtLeast(1) else options.muxXudpConcurrency)
                    put("xudpProxyUDP443", if (xdrive && options.muxXudpQuic == "skip") "reject" else options.muxXudpQuic)
                }
            }
        } else if (s.protocol == Protocol.HYSTERIA) {
            put("streamSettings", applyFinalMask(hysteriaStreamSettings(s, options, dialerProxy), s.transport.finalMask))
        } else if (s.protocol == Protocol.MASQUE) {
            put("streamSettings", applyFinalMask(masqueStreamSettings(s, options, dialerProxy), s.transport.finalMask))
        } else if (s.protocol.isWireguardFamily) {
            val stream = applyFinalMask(buildJsonObject { putSockopt(s, options, dialerProxy) }, s.transport.finalMask)
            if (stream.isNotEmpty()) put("streamSettings", stream)
        }
    }

    private fun hysteriaStreamSettings(
        s: ServerConfig,
        options: BuildOptions = BuildOptions(),
        dialerProxy: String? = null,
    ) = buildJsonObject {
        put("network", "hysteria")
        put("security", "tls")
        val alpn = s.tls.alpn?.split(",")?.map(String::trim)?.filter(String::isNotEmpty)?.takeIf { it.isNotEmpty() }
        put("tlsSettings", tlsSettingsOf(s, s.tls.sni?.takeIf { it.isNotBlank() }, options, alpnOverride = alpn ?: listOf("h3"), fingerprint = false))
        putJsonObject("hysteriaSettings") {
            put("version", 2)
            val auth = s.secretKey.ifBlank { s.userId }
            if (auth.isNotBlank()) put("auth", auth)
        }
        val obfs = s.obfsPassword?.takeIf { it.isNotBlank() }
        val hop = s.portHopping?.takeIf { it.isNotBlank() }
        val up = s.bandwidthUp?.takeIf { it.isNotBlank() }
        val down = s.bandwidthDown?.takeIf { it.isNotBlank() }
        if (obfs != null || hop != null || up != null || down != null) {
            putJsonObject("finalmask") {
                if (obfs != null || hop != null) putJsonArray("udp") {
                    if (obfs != null) addJsonObject {
                        put("type", "salamander")
                        putJsonObject("settings") { put("password", obfs) }
                    }
                    if (hop != null) addJsonObject {
                        put("type", "udphop")
                        putJsonObject("settings") {
                            put("mode", "intervalLocal,intervalRemote")
                            put("interval", hopIntervalOf(s.hopInterval))
                            put("remotePorts", hop.replace(':', '-').replace(" ", ""))
                        }
                    }
                }
                if (up != null || down != null) putJsonObject("quicParams") {
                    put("congestion", "brutal")

                    up?.let { put("brutalUp", if (it.all(Char::isDigit)) "${it}mbps" else it) }
                    down?.let { put("brutalDown", if (it.all(Char::isDigit)) "${it}mbps" else it) }
                }
            }
        }

        putSockopt(s, options, dialerProxy)
    }

    fun hopIntervalOf(raw: String?): String {
        val text = raw?.trim()?.removeSuffix("s")?.takeIf { it.isNotEmpty() } ?: return "30"
        text.toIntOrNull()?.let { return if (it < 5) "30" else it.toString() }
        val parts = text.split('-').map { it.trim().toIntOrNull() }
        if (parts.size == 2 && parts[0] != null && parts[1] != null) {
            val from = maxOf(5, parts[0]!!)
            return "$from-${maxOf(from, parts[1]!!)}"
        }
        return "30"
    }

    private fun masqueStreamSettings(
        s: ServerConfig,
        options: BuildOptions,
        dialerProxy: String?,
    ) = buildJsonObject {
        put("network", "masque")
        put("security", "tls")
        val alpn = s.tls.alpn?.split(",")?.map(String::trim)?.filter(String::isNotEmpty)
            ?.firstOrNull { it == "h3" || it == "h2" } ?: "h3"
        val sni = s.tls.sni?.takeIf { it.isNotBlank() }
            ?: s.transport.host?.takeIf { it.isNotBlank() }
        put("tlsSettings", tlsSettingsOf(s, sni, options, alpnOverride = listOf(alpn), fingerprint = alpn == "h2"))
        putJsonObject("masqueSettings") {
            (runCatching { Json.parseToJsonElement(s.transport.xhttpExtra.orEmpty()) }.getOrNull() as? JsonObject)
                ?.forEach { (k, v) -> if (k !in MASQUE_TYPED_KEYS) put(k, v) }
            s.transport.host?.takeIf { it.isNotBlank() }?.let { put("host", it) }
            s.transport.path?.takeIf { it.isNotBlank() }?.let { put("path", it) }
            masqueHeaders(s.transport.headers)?.let { put("headers", it) }
            if (s.username.isNotBlank()) put("user", s.username)
            if (s.userId.isNotBlank()) put("pass", s.userId)
        }
        putSockopt(s, options, dialerProxy)
    }

    fun masqueHeaders(raw: String?): JsonObject? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        (runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject)?.let { obj ->
            return JsonObject(obj.filterValues { it is JsonPrimitive })
        }
        val pairs = text.split('\n', ';').mapNotNull { line ->
            val name = line.substringBefore(':', "").trim()
            val value = line.substringAfter(':', "").trim()
            if (name.isEmpty() || name.equals("host", ignoreCase = true)) null else name to value
        }
        if (pairs.isEmpty()) return null
        return buildJsonObject { pairs.forEach { (k, v) -> put(k, v) } }
    }

    private fun tlsSettingsOf(
        s: ServerConfig,
        serverName: String?,
        options: BuildOptions,
        alpnOverride: List<String>? = null,
        fingerprint: Boolean = true,
    ) = buildJsonObject {
        if (serverName != null) put("serverName", serverName)
        if (fingerprint) {
            s.tls.fingerprint?.lowercase()?.takeIf { fp -> fp == "unsafe" || fp in PRESET_FINGERPRINTS || fp.startsWith("hello") }
                ?.let { put("fingerprint", it) }
        }
        val pinned = s.pinnedCertSha256?.takeIf { it.isNotBlank() }
        if (pinned != null) put("pinnedPeerCertSha256", pinned)
        val vcn = s.tls.verifyPeerCertByName?.takeIf { it.isNotBlank() }
        if (vcn != null) put("verifyPeerCertByName", vcn)
        else if (pinned == null && s.tls.allowInsecure && serverName != null) put("verifyPeerCertByName", serverName)
        s.tls.cipherSuites?.takeIf { it.isNotBlank() }?.let { put("cipherSuites", it) }
        val alpn = alpnOverride ?: s.tls.alpn?.split(",")?.map(String::trim)?.filter(String::isNotEmpty)
        if (!alpn.isNullOrEmpty()) putJsonArray("alpn") { alpn.forEach { add(it) } }
        s.tls.echConfigList?.takeIf { it.isNotBlank() }?.let { put("echConfigList", it) }
        if (options.useSystemCa) put("useSystemCA", true)
    }

    private fun streamSettings(
        s: ServerConfig,
        options: BuildOptions = BuildOptions(),
        dialerProxy: String? = entryDialer(options),
    ): JsonObject = applyFinalMask(streamSettingsBase(s, options, dialerProxy), s.transport.finalMask)

    private fun applyFinalMask(stream: JsonObject, raw: String?): JsonObject {
        val user = finalMaskOf(raw) ?: return stream
        val merged = mergeFinalMask(stream["finalmask"] as? JsonObject, user)
        return buildJsonObject {
            stream.forEach { (k, v) -> if (k != "finalmask") put(k, v) }
            put("finalmask", merged)
        }
    }

    fun finalMaskOf(raw: String?): JsonObject? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { Json.parseToJsonElement(Jsonc.strip(text)) as? JsonObject }.getOrNull()
    }

    private val DIAL_MASKS = setOf("udphop", "xicmp")

    private fun maskType(mask: JsonElement): String? =
        ((mask as? JsonObject)?.get("type") as? JsonPrimitive)?.content?.lowercase()

    fun mergeFinalMask(base: JsonObject?, user: JsonObject): JsonObject {
        fun masks(value: JsonElement?): List<JsonElement> = (value as? JsonArray)?.toList().orEmpty()
        fun dialLast(list: List<JsonElement>): List<JsonElement> =
            list.filterNot { maskType(it) in DIAL_MASKS } + list.filter { maskType(it) in DIAL_MASKS }
        val userUdp = masks(user["udp"])
        val userTypes = userUdp.mapNotNull { maskType(it) }.toSet()
        val baseUdp = masks(base?.get("udp")).filterNot { mask ->
            val type = maskType(mask)
            type in userTypes && type == "salamander" || type in DIAL_MASKS && userTypes.any { it in DIAL_MASKS }
        }
        val tcp = masks(base?.get("tcp")) + masks(user["tcp"])
        val udp = dialLast(baseUdp + userUdp)
        val baseQuic = base?.get("quicParams") as? JsonObject
        val userQuic = user["quicParams"] as? JsonObject
        return buildJsonObject {
            base?.forEach { (k, v) -> if (k !in setOf("tcp", "udp", "quicParams")) put(k, v) }
            user.forEach { (k, v) -> if (k !in setOf("tcp", "udp", "quicParams")) put(k, v) }
            if (tcp.isNotEmpty()) put("tcp", JsonArray(tcp))
            if (udp.isNotEmpty()) put("udp", JsonArray(udp))
            if (baseQuic != null || userQuic != null) put("quicParams", JsonObject(baseQuic.orEmpty() + userQuic.orEmpty()))
        }
    }

    private fun streamSettingsBase(
        s: ServerConfig,
        options: BuildOptions = BuildOptions(),
        dialerProxy: String? = entryDialer(options),
    ) = buildJsonObject {
        val t = s.transport
        val net = t.network.lowercase()
        val hostHeader = t.host?.takeIf { it.isNotBlank() }
        val path = t.path?.takeIf { it.isNotBlank() } ?: "/"

        put("network", net)

        when (net) {
            "tcp", "raw" -> putJsonObject(if (net == "raw") "rawSettings" else "tcpSettings") {
                putJsonObject("header") {
                    if (t.headerType == "http") {
                        put("type", "http")
                        putJsonObject("request") {
                            putJsonArray("path") { path.split(",").forEach { add(it) } }
                            putJsonObject("headers") {
                                putJsonArray("Host") {
                                    (hostHeader ?: "").split(",").forEach { add(it) }
                                }
                            }
                        }
                    } else {
                        put("type", "none")
                    }
                }
            }

            "kcp", "mkcp" -> putJsonObject("kcpSettings") {
                put("mtu", t.kcpMtu ?: 1350)
                put("tti", t.kcpTti ?: 50)
                put("uplinkCapacity", 12)
                put("downlinkCapacity", 100)
            }
            "ws", "websocket" -> putJsonObject("wsSettings") {
                put("path", path)
                if (hostHeader != null) put("host", hostHeader)
            }
            "httpupgrade" -> putJsonObject("httpupgradeSettings") {
                put("path", path)
                if (hostHeader != null) put("host", hostHeader)
            }
            "xhttp", "splithttp" -> putJsonObject("xhttpSettings") {
                put("path", path)
                if (hostHeader != null) put("host", hostHeader)
                put("mode", t.mode?.takeIf { it.isNotBlank() } ?: "auto")

                t.xhttpExtra?.takeIf { it.isNotBlank() }?.let { raw ->
                    (runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonObject)
                        ?.let { put("extra", it) }
                }
            }
            "grpc" -> putJsonObject("grpcSettings") {
                put("serviceName", t.serviceName.orEmpty())
                put("multiMode", t.mode == "multi")
                (t.authority ?: hostHeader)?.let { put("authority", it) }
            }
            "xdrive" -> put(
                "xdriveSettings",
                runCatching { Json.parseToJsonElement(t.xdriveSettings.orEmpty()) }.getOrNull() as? JsonObject
                    ?: buildJsonObject {},
            )
        }

        if (net == "kcp" || net == "mkcp") {
            val header = t.headerType?.takeIf { it.isNotBlank() && it != "none" }
            val seed = t.seed?.takeIf { it.isNotBlank() }
            putJsonObject("finalmask") {
                putJsonArray("udp") {
                    addJsonObject {
                        put("type", "mkcp-legacy")
                        if (seed != null) putJsonObject("settings") { put("value", seed) }
                    }
                    if (header != null) addJsonObject {
                        put("type", "mkcp-legacy")
                        putJsonObject("settings") {
                            put("header", if (header == "wechat-video") "wechat" else header)
                            if (header == "dns" && hostHeader != null) put("value", hostHeader)
                        }
                    }
                }
            }
        }

        val sec = s.tls.security.lowercase()
        if (sec == "tls" || sec == "reality") {
            put("security", sec)
            val serverName = s.tls.sni?.takeIf { it.isNotBlank() }
                ?: hostHeader?.split(",")?.firstOrNull()?.takeIf { it.isNotBlank() }

            val fingerprint = s.tls.fingerprint?.lowercase()?.takeIf { fp ->
                if (sec == "reality") {
                    fp != "unsafe" && fp != "hellogolang" && (fp in PRESET_FINGERPRINTS || fp.startsWith("hello"))
                } else {
                    fp == "unsafe" || fp in PRESET_FINGERPRINTS || fp.startsWith("hello")
                }
            }
            val pinned = s.pinnedCertSha256?.takeIf { it.isNotBlank() }

            val settings = buildJsonObject {
                if (serverName != null) put("serverName", serverName)
                if (fingerprint != null) put("fingerprint", fingerprint)
                if (sec == "tls") {
                    if (pinned != null) put("pinnedPeerCertSha256", pinned)

                    val vcn = s.tls.verifyPeerCertByName?.takeIf { it.isNotBlank() }
                    if (vcn != null) put("verifyPeerCertByName", vcn)
                    else if (pinned == null && s.tls.allowInsecure && serverName != null) {
                        put("verifyPeerCertByName", serverName)
                    }

                    s.tls.cipherSuites?.takeIf { it.isNotBlank() }?.let { put("cipherSuites", it) }
                    s.tls.alpn?.takeIf { it.isNotBlank() }?.let { alpn ->
                        putJsonArray("alpn") {
                            alpn.split(",").map(String::trim).filter(String::isNotEmpty)
                                .forEach { add(it) }
                        }
                    }

                    s.tls.echConfigList?.takeIf { it.isNotBlank() }?.let { put("echConfigList", it) }
                    if (options.useSystemCa) put("useSystemCA", true)
                } else {
                    s.tls.publicKey?.takeIf { it.isNotBlank() }?.let { put("publicKey", it) }
                    s.tls.shortId?.takeIf { it.isNotBlank() }?.let { put("shortId", it) }
                    s.tls.spiderX?.takeIf { it.isNotBlank() }?.let { put("spiderX", it) }

                    s.tls.mldsa65Verify?.takeIf { it.isNotBlank() }?.let { put("mldsa65Verify", it) }
                }
            }
            put(if (sec == "reality") "realitySettings" else "tlsSettings", settings)
        }

        putSockopt(s, options, dialerProxy)
    }

    fun withCarrierProxy(configJson: String, carrierPort: Int): String {
        val root = leanJson.parseToJsonElement(Jsonc.strip(configJson)) as JsonObject

        val outbounds = root["outbounds"] as? JsonArray
            ?: throw IllegalArgumentException("config has no outbounds; cannot attach a carrier")
        if (outbounds.isEmpty()) {
            throw IllegalArgumentException("config has an empty outbounds list; cannot attach a carrier")
        }
        val byTag = outbounds.mapNotNull { ob ->
            val o = ob as? JsonObject ?: return@mapNotNull null
            val t = o["tag"]?.jsonPrimitiveOrNull()?.content ?: return@mapNotNull null
            t to o
        }.toMap()
        fun dialerTagOf(o: JsonObject): String? =
            (o["streamSettings"] as? JsonObject)?.let { it["sockopt"] as? JsonObject }
                ?.get("dialerProxy")?.jsonPrimitiveOrNull()?.content
        var entry = outbounds.first() as? JsonObject ?: return configJson

        var steps = 0
        while (steps++ < outbounds.size) {
            val next = dialerTagOf(entry)?.takeIf { it != "fragment" }?.let { byTag[it] } ?: break
            entry = next
        }

        val patched = buildJsonObject {
            root.forEach { (k, v) ->
                if (k != "outbounds") { put(k, v); return@forEach }
                putJsonArray("outbounds") {
                    outbounds.forEach { element ->
                        val ob = element as? JsonObject
                        val tag = ob?.get("tag")?.jsonPrimitiveOrNull()?.content

                        if (tag == "fragment") return@forEach

                        if (ob == null || ob !== entry) { add(element); return@forEach }
                        add(withCarrierDialer(ob))
                    }
                    add(chainOutOutbound(carrierPort))
                }
            }
        }
        return prettyJson.encodeToString(JsonObject.serializer(), patched)
    }

    private fun withCarrierDialer(outbound: JsonObject): JsonObject {
        val stream = outbound["streamSettings"] as? JsonObject
        val sockopt = stream?.get("sockopt") as? JsonObject
        val newSockopt = buildJsonObject {
            var replaced = false
            sockopt?.forEach { (k, v) ->
                if (k == "dialerProxy") { put(k, JsonPrimitive(CHAIN_OUT_TAG)); replaced = true } else put(k, v)
            }
            if (!replaced) put("dialerProxy", CHAIN_OUT_TAG)
        }
        val newStream = buildJsonObject {
            var replaced = false
            stream?.forEach { (k, v) ->
                if (k == "sockopt") { put(k, newSockopt); replaced = true } else put(k, v)
            }
            if (!replaced) put("sockopt", newSockopt)
        }
        return buildJsonObject {
            var replaced = false
            outbound.forEach { (k, v) ->
                if (k == "streamSettings") { put(k, newStream); replaced = true } else put(k, v)
            }
            if (!replaced) put("streamSettings", newStream)
        }
    }

    private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? =
        this as? JsonPrimitive

    private fun insideTunnel(dialerProxy: String?): Boolean = dialerProxy != null && dialerProxy != FRAGMENT_TAG

    private fun entryDialer(options: BuildOptions): String? = when {
        options.dialerSocksPort != null -> CHAIN_OUT_TAG
        options.fragmentEnabled -> FRAGMENT_TAG
        else -> null
    }

    private fun chainOutOutbound(port: Int) = buildJsonObject {
        put("tag", CHAIN_OUT_TAG)
        put("protocol", "socks")
        putJsonObject("settings") {
            putJsonArray("servers") {
                addJsonObject {
                    put("address", "127.0.0.1")
                    put("port", port)
                }
            }
        }
    }

    private fun fragmentOutbound(options: BuildOptions) = buildJsonObject {
        put("tag", "fragment")
        put("protocol", "freedom")
        putJsonObject("settings") {
            putJsonObject("fragment") {
                put("packets", options.fragmentPackets)
                put("length", options.fragmentLength)
                put("interval", options.fragmentInterval)

                if (options.fragmentMaxSplit > 0) put("maxSplit", options.fragmentMaxSplit)
            }
        }
    }
}
