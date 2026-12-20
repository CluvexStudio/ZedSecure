package dev.cluvex.zedsecure.domain.config

object AetherCommand {
    const val LOOPBACK = "127.0.0.1"
    const val LOG_LEVEL = "info"

    private val OWNED = setOf("--bind", "--config", "--log-level")

    fun build(
        profile: AetherProfile,
        bindPort: Int,
        configPath: String,
        upstream: String? = null,
        handshakeVia: String? = null,
        tcpOnlyUpstream: Boolean = false,
        scan: Boolean = false,
        logLevel: String = LOG_LEVEL,
    ): List<String> {
        if (profile.hasCommand) return fromCommand(profile.command, bindPort, configPath, upstream, logLevel)
        val p = profile
        val http2 = p.overMasque && (p.onHttp2 || tcpOnlyUpstream)
        return buildList {
            addAll(listOf("--bind", "$LOOPBACK:$bindPort"))
            addAll(listOf("--config", configPath))
            addAll(listOf("--protocol", Aether.coreProtocol(p.protocol)))
            if (p.protocol == Aether.PROTOCOL_GOOL) add("--gool-classic")
            addAll(transportArguments(p, tcpOnlyUpstream))
            Aether.dnsList(p.dns)?.takeIf { it.isNotEmpty() }?.let { addAll(listOf("--dns", it.joinToString(","))) }
            val handshake = handshakeVia?.takeIf { p.overMasque && !http2 }
            val exitLoc = Aether.exitLocOf(p.exitLoc)?.takeIf { it.isNotEmpty() }
                ?: p.handshakeRegion?.takeIf { handshake != null && !namesNat64(p) }
            exitLoc?.let { addAll(listOf("--exit-loc", it)) }
            handshake?.let { addAll(listOf("--handshake-via", it)) }
            when {
                p.protocol == Aether.PROTOCOL_WG_OVER_MASQUE -> {
                    AetherEndpoint.parse(p.outer).takeUnless { scan }?.let { addAll(listOf("--peer", it.toString())) }
                    AetherEndpoint.parse(p.inner)?.let { addAll(listOf("--gool-peer", it.toString())) }
                    Aether.nat64Of(p.nat64)?.takeIf { it.isNotEmpty() }?.let { addAll(listOf("--nat64", it)) }
                }
                p.twoHops -> {
                    val hop = if (p.protocol == Aether.PROTOCOL_MIM) "--mim" else "--wiw"
                    val outer = AetherEndpoint.parse(p.outer).takeUnless { scan }
                    val inner = AetherEndpoint.parse(p.inner).takeUnless { scan }
                    outer?.let { addAll(listOf("$hop-outer", it.toString())) }
                    inner?.let { addAll(listOf("$hop-inner", it.toString())) }
                    if (outer == null && inner == null) add("$hop-scan")
                }
                !scan -> AetherEndpoint.parse(p.endpoint)?.let { addAll(listOf("--peer", it.toString())) }
            }
            add(if (scan) "--no-quick-reconnect" else "--quick-reconnect")
            upstream?.let { addAll(listOf("--upstream", it)) }
            addAll(listOf("--log-level", logLevel))
        }
    }

    fun transportArguments(profile: AetherProfile, tcpOnly: Boolean): List<String> {
        val p = profile
        val http2 = p.overMasque && (p.onHttp2 || tcpOnly)
        return buildList {
            addAll(listOf("--scan", p.scanMode.takeIf { it in Aether.SCAN_MODES } ?: Aether.SCAN_BALANCED))
            p.obfuscation.takeIf { it in Aether.OBFUSCATIONS && it != Aether.AUTO && !http2 }
                ?.let { addAll(listOf("--noize", it)) }
            addAll(listOf("--ip", p.ipVersion.takeIf { it in Aether.IP_VERSIONS } ?: Aether.IP_V4))
            if (!p.overMasque) return@buildList
            addAll(listOf("--masque-sni", Aether.masqueSniOf(p.masqueSni) ?: Aether.DEFAULT_MASQUE_SNI))
            if (http2) {
                add("--h2")
                if (p.fragment) {
                    add("--fragment")
                    AetherRange.parse(p.fragmentSize, AetherRange.FRAGMENT_SIZE)
                        ?.let { addAll(listOf("--fragment-size", it.toString())) }
                    AetherRange.parse(p.fragmentDelay, AetherRange.FRAGMENT_DELAY)
                        ?.let { addAll(listOf("--fragment-delay", it.toString())) }
                }
            }
            if (p.ech) {
                addAll(listOf("--ech", "auto"))
                addAll(listOf("--ech-dns", p.echDns.trim().takeIf { Aether.isEchDns(it) } ?: Aether.DEFAULT_ECH_DNS))
                addAll(listOf("--ech-domain", p.echDomain.trim().takeIf { Aether.isDomain(it) } ?: Aether.DEFAULT_ECH_DOMAIN))
            }
            addAll(AetherFingerprint.of(p.fingerprint).arguments)
            if (!http2) {
                p.opener.takeIf { it in Aether.OPENERS && it != Aether.AUTO }?.let { addAll(listOf("--opener", it)) }
            }
        }
    }

    private fun namesNat64(p: AetherProfile): Boolean =
        p.protocol == Aether.PROTOCOL_WG_OVER_MASQUE && Aether.nat64Of(p.nat64).let { it != null && it.isNotEmpty() && it != Aether.OFF }

    fun preview(profile: AetherProfile): String =
        (listOf("aether") + build(profile.copy(command = ""), Aether.PREVIEW_PORT, "aether.toml")
            .let { args -> args.withoutPair("--config").withoutPair("--log-level") })
            .joinToString(" ") { quote(it) }

    fun words(command: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var started = false
        for (c in command) {
            when {
                quote != null && c == quote -> quote = null
                quote != null -> current.append(c)
                c == '"' || c == '\'' -> { quote = c; started = true }
                c.isWhitespace() -> {
                    if (started || current.isNotEmpty()) out += current.toString()
                    current.clear(); started = false
                }
                else -> current.append(c)
            }
        }
        if (started || current.isNotEmpty()) out += current.toString()
        val first = out.firstOrNull()
        return if (first != null && (first == "aether" || first.endsWith("/aether") || first.endsWith("libaether.so"))) out.drop(1) else out
    }

    private fun fromCommand(command: String, bindPort: Int, configPath: String, upstream: String?, logLevel: String): List<String> {
        val given = words(command)
        val kept = mutableListOf<String>()
        var i = 0
        while (i < given.size) {
            val word = given[i]
            val name = word.substringBefore('=')
            when {
                name in OWNED && '=' in word -> i++
                name in OWNED -> i += 2
                else -> { kept += word; i++ }
            }
        }
        return buildList {
            addAll(listOf("--bind", "$LOOPBACK:$bindPort"))
            addAll(listOf("--config", configPath))
            addAll(kept)
            if (upstream != null && kept.none { it == "--upstream" || it.startsWith("--upstream=") }) {
                addAll(listOf("--upstream", upstream))
            }
            addAll(listOf("--log-level", logLevel))
        }
    }

    private fun List<String>.withoutPair(name: String): List<String> {
        val i = indexOf(name)
        return if (i < 0) this else take(i) + drop(i + 2)
    }

    private fun quote(word: String): String =
        if (word.isNotEmpty() && word.none { it.isWhitespace() || it == '"' || it == '\'' }) word else "\"$word\""
}

object AetherLink {
    fun handles(link: String): Boolean = link.trim().startsWith(Aether.SCHEME, ignoreCase = true)

    fun parse(link: String): Pair<String, AetherProfile>? {
        val text = link.trim()
        if (!handles(text)) return null
        val body = text.substring(Aether.SCHEME.length)
        val fragment = body.substringAfter('#', "")
        val beforeFragment = body.substringBefore('#')
        val authority = beforeFragment.substringBefore('?').trimEnd('/')
        val query = beforeFragment.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { pair ->
            ConfigParser.percentDecode(pair.substringBefore('=').replace('+', ' ')) to
                ConfigParser.percentDecode(pair.substringAfter('=', "").replace('+', ' '))
        }
        val protocol = query["protocol"]?.takeIf { it in Aether.PROTOCOLS } ?: Aether.PROTOCOL_WG
        val two = protocol in Aether.TWO_HOP
        val name = ConfigParser.percentDecode(fragment).trim().ifEmpty { "Aether" }
        val outer = AetherEndpoint.parse(query["outer"])
        val inner = AetherEndpoint.parse(query["inner"])
            ?.takeUnless { (protocol == Aether.PROTOCOL_GOOL || protocol == Aether.PROTOCOL_MIM) && it.host == outer?.host }
        val profile = AetherProfile(
            protocol = protocol,
            transport = query["transport"]?.takeIf { it in Aether.TRANSPORTS } ?: Aether.TRANSPORT_H3,
            masqueSni = query["sni"]?.let { Aether.masqueSniOf(it) }.orEmpty(),
            fragment = query["fragment"] == "1",
            fragmentSize = AetherRange.parse(query["fragment_size"], AetherRange.FRAGMENT_SIZE)?.toString().orEmpty(),
            fragmentDelay = AetherRange.parse(query["fragment_delay"], AetherRange.FRAGMENT_DELAY)?.toString().orEmpty(),
            ech = query["ech"] == "1",
            echDns = query["ech_dns"]?.trim()?.takeIf { Aether.isEchDns(it) }.orEmpty(),
            echDomain = query["ech_domain"]?.trim()?.takeIf { Aether.isDomain(it) }.orEmpty(),
            scanMode = when (val s = query["scan"]) {
                "stealth" -> Aether.SCAN_VERIFIED
                in Aether.SCAN_MODES -> s!!
                else -> Aether.SCAN_BALANCED
            },
            obfuscation = query["noize"]?.takeIf { it in Aether.OBFUSCATIONS } ?: Aether.AUTO,
            fingerprint = AetherFingerprint.of(query["fingerprint"]).id,
            opener = query["opener"]?.takeIf { it in Aether.OPENERS } ?: Aether.AUTO,
            ipVersion = query["ip"]?.takeIf { it in Aether.IP_VERSIONS } ?: Aether.IP_V4,
            dns = query["dns"].orEmpty(),
            exitLoc = query["exit_loc"].orEmpty(),
            endpoint = if (two) "" else AetherEndpoint.parse(authority)?.toString().orEmpty(),
            outer = if (two) outer?.toString().orEmpty() else "",
            inner = if (two) inner?.toString().orEmpty() else "",
            nat64 = query["nat64"]?.takeIf { protocol == Aether.PROTOCOL_WG_OVER_MASQUE }?.let { Aether.nat64Of(it) }.orEmpty(),
            handshakeVia = query["handshake_via"]?.trim()?.uppercase()?.takeIf { it.length == 2 && it.all(Char::isLetter) }.orEmpty(),
            psiphon = query["psiphon"]?.takeIf { it in Aether.CARRIER_MODES } ?: Aether.OFF,
            psiphonMode = query["psiphon_mode"]?.takeIf { it in PsiphonConfigBuilder.MODES } ?: PsiphonConfigBuilder.MODE_AUTO,
            psiphonCdnIps = query["cdn_ips"].orEmpty(),
            psiphonCdnSni = query["cdn_sni"].orEmpty(),
            psiphonRegion = query["region"].orEmpty().uppercase(),
            tor = query["tor"]?.takeIf { it in Aether.CARRIER_MODES } ?: Aether.OFF,
            finalMask = query["fm"].orEmpty(),
            tcpUserTimeout = query["tut"]?.toIntOrNull()?.takeIf { it > 0 } ?: 0,
        )
        return name to profile
    }

    fun build(name: String, profile: AetherProfile): String {
        val p = profile
        val query = linkedMapOf("protocol" to p.protocol, "scan" to p.scanMode)
        if (p.obfuscation != Aether.AUTO && !p.onHttp2) query["noize"] = p.obfuscation
        query["ip"] = p.ipVersion
        p.dns.takeIf { it.isNotBlank() }?.let { query["dns"] = it }
        p.exitLoc.takeIf { it.isNotBlank() }?.let { query["exit_loc"] = it }
        if (p.overMasque) {
            query["transport"] = p.transport
            Aether.masqueSniOf(p.masqueSni)?.takeIf { it != Aether.DEFAULT_MASQUE_SNI }?.let { query["sni"] = it }
            if (p.fragment) {
                query["fragment"] = "1"
                AetherRange.parse(p.fragmentSize, AetherRange.FRAGMENT_SIZE)?.let { query["fragment_size"] = it.toString() }
                AetherRange.parse(p.fragmentDelay, AetherRange.FRAGMENT_DELAY)?.let { query["fragment_delay"] = it.toString() }
            }
            if (p.ech && p.warpUsed) {
                query["ech"] = "1"
                p.echDns.trim().takeIf { it.isNotEmpty() && Aether.isEchDns(it) }?.let { query["ech_dns"] = it }
                p.echDomain.trim().takeIf { it.isNotEmpty() && Aether.isDomain(it) }?.let { query["ech_domain"] = it }
            }
            if (p.fingerprint != AetherFingerprint.CHROME.id) query["fingerprint"] = p.fingerprint
            if (p.opener != Aether.AUTO && !p.onHttp2) query["opener"] = p.opener
        }
        p.handshakeRegion?.takeIf { p.takesHandshakeVia }?.let { query["handshake_via"] = it }
        if (p.twoHops) {
            AetherEndpoint.parse(p.outer)?.let { query["outer"] = it.toString() }
            AetherEndpoint.parse(p.inner)?.let { query["inner"] = it.toString() }
        }
        if (p.protocol == Aether.PROTOCOL_WG_OVER_MASQUE) Aether.nat64Of(p.nat64)?.takeIf { it.isNotEmpty() }?.let { query["nat64"] = it }
        if (p.psiphon != Aether.OFF || p.usesHandshakeVia) {
            if (p.psiphon != Aether.OFF) query["psiphon"] = p.psiphon
            query["psiphon_mode"] = p.psiphonMode
            p.psiphonCdnIps.takeIf { it.isNotBlank() }?.let { query["cdn_ips"] = it }
            p.psiphonCdnSni.takeIf { it.isNotBlank() }?.let { query["cdn_sni"] = it }
            if (p.psiphon != Aether.OFF) p.psiphonRegion.takeIf { it.isNotBlank() }?.let { query["region"] = it }
        }
        if (p.tor != Aether.OFF) query["tor"] = p.tor
        p.finalMask.takeIf { it.isNotBlank() }?.let { query["fm"] = it }
        p.tcpUserTimeout.takeIf { it > 0 && p.connectsOverTcp }?.let { query["tut"] = it.toString() }
        val endpoint = if (p.twoHops) "" else AetherEndpoint.parse(p.endpoint)?.toString().orEmpty()
        val text = query.entries.joinToString("&") { "${it.key}=${encode(it.value)}" }
        return "${Aether.SCHEME}$endpoint?$text#${encode(name)}"
    }

    private fun encode(value: String): String = buildString {
        value.encodeToByteArray().forEach { byte ->
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (b < 0x80 && (c.isLetterOrDigit() || c in "-._~:,!")) append(c) else {
                append('%')
                append("0123456789ABCDEF"[b shr 4])
                append("0123456789ABCDEF"[b and 0xF])
            }
        }
    }
}
