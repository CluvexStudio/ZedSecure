package dev.cluvex.zedsecure.domain.config

import kotlinx.serialization.Serializable

@Serializable
data class AetherProfile(
    val protocol: String = Aether.PROTOCOL_WG,
    val transport: String = Aether.TRANSPORT_H3,
    val masqueSni: String = "",
    val fragment: Boolean = false,
    val fragmentSize: String = "",
    val fragmentDelay: String = "",
    val ech: Boolean = false,
    val echDns: String = "",
    val echDomain: String = "",
    val scanMode: String = Aether.SCAN_BALANCED,
    val obfuscation: String = Aether.AUTO,
    val fingerprint: String = AetherFingerprint.CHROME.id,
    val opener: String = Aether.AUTO,
    val ipVersion: String = Aether.IP_V4,
    val dns: String = "",
    val exitLoc: String = "",
    val endpoint: String = "",
    val outer: String = "",
    val inner: String = "",
    val nat64: String = "",
    val handshakeVia: String = "",
    val psiphon: String = Aether.OFF,
    val psiphonMode: String = PsiphonConfigBuilder.MODE_AUTO,
    val psiphonCdnIps: String = "",
    val psiphonCdnSni: String = "",
    val psiphonRegion: String = "",
    val tor: String = Aether.OFF,
    val exitProfileId: String = "",
    val finalMask: String = "",
    val tcpUserTimeout: Int = 0,
    val command: String = "",
) {
    val overMasque: Boolean get() = protocol in Aether.MASQUE_FAMILY

    val twoHops: Boolean get() = protocol in Aether.TWO_HOP

    val distinctHops: Boolean get() = protocol == Aether.PROTOCOL_GOOL || protocol == Aether.PROTOCOL_MIM

    val warpUsed: Boolean get() = psiphon != Aether.ONLY && tor != Aether.ONLY

    val reverse: Boolean get() = psiphon == Aether.REVERSE || tor == Aether.REVERSE

    val onHttp2: Boolean get() = overMasque && (transport == Aether.TRANSPORT_H2 || reverse)

    val handshakeRegion: String?
        get() = handshakeVia.trim().uppercase().takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }

    val takesHandshakeVia: Boolean
        get() = overMasque && psiphon == Aether.OFF && tor == Aether.OFF && !onHttp2

    val usesHandshakeVia: Boolean get() = takesHandshakeVia && handshakeRegion != null

    val connectsOverTcp: Boolean get() = !warpUsed || onHttp2

    val carrierIsHandshake: Boolean get() = usesHandshakeVia && psiphon == Aether.OFF && tor == Aether.OFF

    val readyBudgetMs: Long
        get() {
            if (hasCommand) return 300_000L
            if (!twoHops && AetherEndpoint.parse(endpoint) != null) return 90_000L
            val scan = when (scanMode) {
                Aether.SCAN_TURBO -> 45
                Aether.SCAN_VERIFIED -> 60
                Aether.SCAN_IRONCLAD -> 180
                Aether.SCAN_THOROUGH -> 300
                else -> 120
            }
            return (scan + 90) * 1_000L
        }

    val hasCommand: Boolean get() = command.isNotBlank()

    val label: String
        get() = when {
            psiphon == Aether.ONLY -> "Psiphon"
            tor == Aether.ONLY -> "Tor"
            else -> buildList {
                if (psiphon == Aether.REVERSE) add("Psiphon")
                if (tor == Aether.REVERSE) add("Tor")
                add(Aether.protocolLabel(protocol))
                if (psiphon == Aether.CHAIN) add("Psiphon")
                if (tor == Aether.CHAIN) add("Tor")
            }.joinToString(" → ")
        }

    fun pinnedEndpoint(): AetherEndpoint? = if (twoHops) AetherEndpoint.parse(outer) else AetherEndpoint.parse(endpoint)

    fun psiphonProfile(): PsiphonProfile =
        PsiphonProfile(country = psiphonRegion.trim().uppercase(), mode = psiphonMode, cdnIps = psiphonCdnIps, cdnSni = psiphonCdnSni)

    fun handshakePsiphonProfile(): PsiphonProfile =
        PsiphonProfile(country = handshakeRegion.orEmpty(), mode = psiphonMode, cdnIps = psiphonCdnIps, cdnSni = psiphonCdnSni)

    fun warpOnly(): AetherProfile = copy(psiphon = Aether.OFF, tor = Aether.OFF, handshakeVia = "", exitProfileId = "")

    fun problem(): AetherProblem? {
        if (hasCommand) return if (AetherCommand.words(command).isEmpty()) AetherProblem.Command else null
        if (psiphon != Aether.OFF && tor != Aether.OFF) return AetherProblem.TorAndPsiphon
        if (exitProfileId.isNotBlank() && (psiphon != Aether.OFF || tor != Aether.OFF || usesHandshakeVia)) {
            return AetherProblem.ExitWithCarrier
        }
        if (psiphon == Aether.REVERSE && !overMasque) return AetherProblem.PsiphonNeedsMasque
        if (tor == Aether.REVERSE && !overMasque) return AetherProblem.TorNeedsMasque
        if (!warpUsed) return null
        if (overMasque && masqueSni.isNotBlank() && Aether.masqueSniOf(masqueSni) == null) return AetherProblem.MasqueSni
        if (onHttp2 && fragment) {
            if (fragmentSize.isNotBlank() && AetherRange.parse(fragmentSize, AetherRange.FRAGMENT_SIZE) == null) return AetherProblem.Fragment
            if (fragmentDelay.isNotBlank() && AetherRange.parse(fragmentDelay, AetherRange.FRAGMENT_DELAY) == null) return AetherProblem.Fragment
        }
        if (usesHandshakeVia && (ipVersion == Aether.IP_V6 || pinnedEndpoint()?.host?.contains(':') == true)) {
            return AetherProblem.HandshakeIpv4
        }
        if (twoHops) {
            val o = outer.trim()
            val i = inner.trim()
            if (o.isNotEmpty() && AetherEndpoint.parse(o) == null) return AetherProblem.Hop
            if (i.isNotEmpty() && AetherEndpoint.parse(i) == null) return AetherProblem.Hop
            if (distinctHops && o.isNotEmpty() && i.isNotEmpty() && AetherEndpoint.parse(o)?.host == AetherEndpoint.parse(i)?.host) {
                return AetherProblem.SharedHop
            }
        } else if (endpoint.isNotBlank() && AetherEndpoint.parse(endpoint) == null) {
            return AetherProblem.Endpoint
        }
        if (Aether.dnsList(dns) == null) return AetherProblem.Dns
        if (exitLoc.isNotBlank() && Aether.exitLocOf(exitLoc) == null) return AetherProblem.ExitLoc
        if (protocol == Aether.PROTOCOL_WG_OVER_MASQUE && Aether.nat64Of(nat64) == null) return AetherProblem.Nat64
        if (overMasque && ech) {
            if (echDns.isNotBlank() && !Aether.isEchDns(echDns.trim())) return AetherProblem.EchDns
            if (echDomain.isNotBlank() && !Aether.isDomain(echDomain.trim())) return AetherProblem.EchDomain
        }
        if (finalMask.isNotBlank() && !finalMask.trim().startsWith("{")) return AetherProblem.FinalMask
        return null
    }

    fun normalized(): AetherProfile = copy(
        masqueSni = Aether.masqueSniOf(masqueSni)?.takeUnless { it == Aether.DEFAULT_MASQUE_SNI } ?: masqueSni.trim(),
        endpoint = AetherEndpoint.parse(endpoint)?.toString() ?: endpoint.trim(),
        outer = AetherEndpoint.parse(outer)?.toString() ?: outer.trim(),
        inner = AetherEndpoint.parse(inner)?.toString() ?: inner.trim(),
        dns = Aether.dnsList(dns)?.joinToString(",") ?: dns.trim(),
        exitLoc = Aether.exitLocOf(exitLoc) ?: exitLoc.trim(),
        nat64 = Aether.nat64Of(nat64) ?: nat64.trim(),
        echDns = echDns.trim().takeUnless { it == Aether.DEFAULT_ECH_DNS }.orEmpty(),
        echDomain = echDomain.trim().takeUnless { it == Aether.DEFAULT_ECH_DOMAIN }.orEmpty(),
        handshakeVia = handshakeRegion.orEmpty(),
        psiphonRegion = psiphonRegion.trim().uppercase(),
        command = command.trim(),
    )
}

object AetherWarp {
    const val NAME = "Cloudflare WARP"

    fun fromServer(server: ServerConfig): AetherProfile = AetherProfile(
        protocol = Aether.PROTOCOL_MASQUE,
        transport = if (server.tls.alpn?.trim()?.lowercase() == "h2") Aether.TRANSPORT_H2 else Aether.TRANSPORT_H3,
        endpoint = AetherEndpoint.of(server.address, server.port.toString())?.toString().orEmpty(),
    )
}

enum class AetherProblem {
    TorAndPsiphon,
    ExitWithCarrier,
    PsiphonNeedsMasque,
    TorNeedsMasque,
    MasqueSni,
    Fragment,
    Endpoint,
    Hop,
    SharedHop,
    Dns,
    ExitLoc,
    Nat64,
    HandshakeIpv4,
    EchDns,
    EchDomain,
    FinalMask,
    Command,
}

object Aether {
    const val SCHEME = "aether://"
    const val PREVIEW_PORT = 10819

    const val PROTOCOL_MASQUE = "masque"
    const val PROTOCOL_WG = "wg"
    const val PROTOCOL_GOOL = "gool"
    const val PROTOCOL_MIM = "mim"
    const val PROTOCOL_WG_OVER_MASQUE = "wg-over-masque"

    val PROTOCOLS = listOf(PROTOCOL_MASQUE, PROTOCOL_WG, PROTOCOL_GOOL, PROTOCOL_MIM, PROTOCOL_WG_OVER_MASQUE)
    val MASQUE_FAMILY = setOf(PROTOCOL_MASQUE, PROTOCOL_MIM, PROTOCOL_WG_OVER_MASQUE)
    val TWO_HOP = setOf(PROTOCOL_GOOL, PROTOCOL_MIM, PROTOCOL_WG_OVER_MASQUE)

    const val TRANSPORT_H3 = "h3"
    const val TRANSPORT_H2 = "h2"
    val TRANSPORTS = listOf(TRANSPORT_H3, TRANSPORT_H2)

    const val SCAN_TURBO = "turbo"
    const val SCAN_BALANCED = "balanced"
    const val SCAN_THOROUGH = "thorough"
    const val SCAN_VERIFIED = "verified"
    const val SCAN_IRONCLAD = "ironclad"
    val SCAN_MODES = listOf(SCAN_TURBO, SCAN_BALANCED, SCAN_THOROUGH, SCAN_VERIFIED, SCAN_IRONCLAD)

    const val AUTO = "auto"
    const val OFF = "off"
    const val CHAIN = "chain"
    const val REVERSE = "reverse"
    const val ONLY = "only"

    val OBFUSCATIONS = listOf(AUTO, OFF, "light", "firewall", "balanced", "gfw", "aggressive")
    val OPENERS = listOf(AUTO, "stun", "quic-v2", OFF)
    val CARRIER_MODES = listOf(OFF, CHAIN, REVERSE, ONLY)

    const val IP_V4 = "v4"
    const val IP_V6 = "v6"
    const val IP_BOTH = "both"
    val IP_VERSIONS = listOf(IP_V4, IP_V6, IP_BOTH)

    const val DEFAULT_MASQUE_SNI = "www.chess.com"
    const val DEFAULT_ECH_DNS = "udp://1.1.1.1"
    const val DEFAULT_ECH_DOMAIN = "cloudflare-ech.com"

    val ECH_DNS_PRESETS = listOf(
        "udp://1.1.1.1",
        "udp://8.8.8.8",
        "https://1.1.1.1/dns-query@sni=www.microsoft.com",
        "https://doq.dns4all.eu/dns-query@address=194.0.5.3",
        "tcp://1.1.1.1",
        "tcp://8.8.8.8",
    )

    val ECH_DOMAIN_PRESETS = listOf(
        "cloudflare-ech.com",
        "crypto.cloudflare.com",
        "ip.gs",
        "api.cloudflareclient.com",
        "consumer-masque.cloudflareclient.com",
        "consumer-masque-proxy.cloudflareclient.com",
    )

    val NAT64_PRESETS = listOf("", OFF, "NL", "GB", "FI", "US")
    val FINAL_MASK_PRESETS = listOf(
        "{\"tcp\":[{\"type\":\"fragment\",\"settings\":{\"packets\":\"tlshello\",\"length\":\"0\"}}]}",
        "{\"tcp\":[{\"type\":\"fragment\",\"settings\":{\"packets\":\"tlshello\",\"length\":\"100-200\",\"interval\":\"10-20\"}}]}",
        "{\"udp\":[{\"type\":\"noise\",\"settings\":{\"noise\":[{\"type\":\"rand\",\"packet\":\"10-20\",\"delay\":\"10-16\"}]}}]}",
    )

    private val NAT64_COUNTRIES = setOf("NL", "GB", "FI", "US")

    fun protocolLabel(protocol: String): String = when (protocol) {
        PROTOCOL_MASQUE -> "MASQUE"
        PROTOCOL_GOOL -> "WARP-in-WARP"
        PROTOCOL_MIM -> "MASQUE-in-MASQUE"
        PROTOCOL_WG_OVER_MASQUE -> "WireGuard over MASQUE"
        else -> "WireGuard"
    }

    fun coreProtocol(protocol: String): String = when (protocol) {
        PROTOCOL_WG_OVER_MASQUE -> PROTOCOL_GOOL
        in PROTOCOLS -> protocol
        else -> PROTOCOL_WG
    }

    fun masqueSniOf(value: String): String? {
        val text = value.trim()
        if (text.isEmpty()) return null
        if (text.equals(AUTO, ignoreCase = true)) return AUTO
        val names = text.split(',').map { it.trim() }
        if (names.any { it.isEmpty() || it.equals(AUTO, ignoreCase = true) || !isDomain(it) || AetherEndpoint.isIpLiteral(it) }) return null
        return names.distinctBy { it.removeSuffix(".") }.joinToString(",")
    }

    fun withSniFirst(current: String, name: String): String {
        val names = current.split(',').map { it.trim() }.filter { it.isNotEmpty() && !it.equals(AUTO, ignoreCase = true) }
        return (listOf(name) + names.filterNot { it.removeSuffix(".") == name.removeSuffix(".") }).joinToString(",")
    }

    fun dnsList(value: String): List<String>? {
        val items = value.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }
        return items.map { item ->
            AetherEndpoint.parse(item)?.toString() ?: AetherEndpoint.of(item, "53")?.hostText ?: return null
        }
    }

    fun exitLocOf(value: String): String? {
        val rule = value.filterNot { it.isWhitespace() }.uppercase()
        if (rule.isEmpty()) return ""
        return rule.takeIf { Regex("!?[A-Z]{2}(,[A-Z]{2})*").matches(it) }
    }

    fun nat64Of(value: String): String? {
        val spec = value.trim()
        if (spec.isEmpty() || spec.equals(AUTO, ignoreCase = true)) return ""
        if (spec.equals(OFF, ignoreCase = true)) return OFF
        val items = spec.split(',').map { item ->
            val text = item.trim()
            if (text.length == 2 && text.all { it.isLetter() }) {
                text.uppercase().takeIf { it in NAT64_COUNTRIES } ?: return null
            } else {
                val prefix = text.substringAfter('/', "96").trim()
                val address = text.substringBefore('/').trim().trimStart('[').trimEnd(']')
                text.takeIf { prefix == "96" && AetherEndpoint.isIpv6(address) } ?: return null
            }
        }
        return items.distinct().joinToString(",")
    }

    fun isEchDns(value: String): Boolean {
        if (value.any { it.isWhitespace() || it == '"' || it == '\'' }) return false
        val scheme = value.substringBefore("://", "").lowercase()
        val rest = value.substringAfter("://", "")
        return when (scheme) {
            "https" -> {
                val pieces = rest.split('@')
                if (pieces.first().takeWhile { it !in "/?#" }.isEmpty()) return false
                val named = mutableSetOf<String>()
                pieces.drop(1).all { piece ->
                    val name = piece.substringBefore('=', "").lowercase()
                    val setting = piece.substringAfter('=', "")
                    val address = AetherEndpoint.of(setting, "443") != null
                    val fits = when (name) {
                        "address" -> address || isDomain(setting)
                        "sni" -> !address && isDomain(setting)
                        else -> false
                    }
                    fits && named.add(name)
                }
            }
            "udp", "tcp" -> rest.trimEnd('/').let { (AetherEndpoint.parse(it) ?: AetherEndpoint.of(it, "53")) != null }
            else -> false
        }
    }

    fun isDomain(value: String): Boolean {
        val name = value.removeSuffix(".")
        val label = Regex("[A-Za-z0-9_]([A-Za-z0-9_-]{0,61}[A-Za-z0-9_])?")
        return name.isNotEmpty() && name.length <= 253 && name.split('.').all { label.matches(it) }
    }
}

data class AetherRange(val min: Int, val max: Int) {
    override fun toString(): String = if (min == max) "$min" else "$min-$max"

    companion object {
        val FRAGMENT_SIZE = 1..4096
        val FRAGMENT_DELAY = 0..1000

        fun parse(text: String?, bounds: IntRange): AetherRange? {
            val parts = text?.trim()?.split('-') ?: return null
            if (parts.size !in 1..2) return null
            val values = parts.map { part -> part.trim().toIntOrNull()?.takeIf { it in bounds } ?: return null }
            return AetherRange(values.min(), values.max())
        }
    }
}

data class AetherEndpoint(val host: String, val port: Int) {
    val hostText: String get() = if (':' in host) "[$host]" else host

    override fun toString(): String = "$hostText:$port"

    companion object {
        fun of(host: String?, port: String?): AetherEndpoint? {
            val address = host?.trim()?.removeSurrounding("[", "]")?.takeIf { isIpLiteral(it) } ?: return null
            val number = port?.trim()?.takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isDigit) }?.toInt()
                ?.takeIf { it in 1..65535 } ?: return null
            return AetherEndpoint(address.lowercase(), number)
        }

        fun parse(value: String?): AetherEndpoint? {
            val text = value?.trim().orEmpty()
            val separator = text.lastIndexOf(':')
            if (separator <= 0) return null
            val host = text.substring(0, separator)
            if (':' in host && !(host.startsWith('[') && host.endsWith(']'))) return null
            return of(host, text.substring(separator + 1))
        }

        fun isIpLiteral(value: String): Boolean = isIpv4(value) || isIpv6(value)

        fun isIpv4(value: String): Boolean {
            val parts = value.split('.')
            return parts.size == 4 && parts.all { p ->
                p.length in 1..3 && p.all(Char::isDigit) && !(p.length > 1 && p[0] == '0') && p.toInt() <= 255
            }
        }

        fun isIpv6(value: String): Boolean {
            if ('%' in value || ':' !in value) return false
            val halves = value.split("::")
            if (halves.size > 2) return false
            fun groups(section: String, tailV4: Boolean): Int? {
                if (section.isEmpty()) return 0
                val pieces = section.split(':')
                var count = 0
                pieces.forEachIndexed { i, piece ->
                    if (tailV4 && i == pieces.lastIndex && '.' in piece) {
                        if (!isIpv4(piece)) return null
                        count += 2
                    } else {
                        if (piece.length !in 1..4 || !piece.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
                        count++
                    }
                }
                return count
            }
            val compressed = halves.size == 2
            val head = groups(halves[0], !compressed) ?: return false
            val tail = if (compressed) groups(halves[1], true) ?: return false else 0
            val missing = 8 - head - tail
            return if (compressed) missing >= 1 else missing == 0
        }
    }
}

enum class AetherFingerprint(
    val id: String,
    private val ciphers: String,
    private val grease: Boolean,
    private val groups: String,
    private val sigalgs: String,
    private val tls13Ciphers: String? = null,
    private val keyShares: String? = null,
    private val greaseSigalgs: Boolean = false,
    private val certCompression: String? = null,
    private val alps: String? = null,
    private val trustAnchors: String? = null,
    private val serverPadding: Int? = null,
    private val echGrease: Boolean = false,
    private val ocspStapling: Boolean = true,
    private val sct: Boolean = true,
    private val sessionTicket: Boolean = true,
    private val permuteExtensions: Boolean = true,
) {
    CHROME(
        "chrome",
        "ALL:!aPSK:!ECDSA+SHA1:!3DES",
        true,
        "X25519MLKEM768:X25519:P-256:P-384",
        sigalgs = "mldsa44:mldsa65:mldsa87:$CHROME_SIGALGS",
        greaseSigalgs = true,
        certCompression = "brotli",
        alps = "new",
        trustAnchors = CHROME_TRUST_ANCHORS,
        echGrease = true,
    ),
    CHROME_120(
        "chrome-120",
        "ALL:!aPSK:!ECDSA+SHA1:!3DES",
        true,
        "X25519:P-256:P-384",
        sigalgs = CHROME_SIGALGS,
        certCompression = "brotli",
        alps = "old",
        echGrease = true,
    ),
    FIREFOX(
        "firefox",
        "ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:" +
            "ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-RSA-AES128-SHA:ECDHE-RSA-AES256-SHA:" +
            "AES128-GCM-SHA256:AES256-GCM-SHA384:AES128-SHA:AES256-SHA",
        false,
        "X25519MLKEM768:X25519:P-256:P-384:P-521",
        sigalgs = "ecdsa_secp256r1_sha256:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512:rsa_pss_rsae_sha256:" +
            "rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512:ecdsa_sha1:" +
            "rsa_pkcs1_sha1",
        tls13Ciphers = "TLS_AES_128_GCM_SHA256:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_256_GCM_SHA384",
        keyShares = "X25519MLKEM768:X25519:P-256",
        certCompression = "zlib:brotli:zstd",
        echGrease = true,
        sessionTicket = false,
        permuteExtensions = false,
    ),
    SEMI_PYTHON(
        "semi-python",
        "ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:" +
            "ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES256-SHA:ECDHE-RSA-AES256-SHA:" +
            "ECDHE-ECDSA-AES128-SHA256:ECDHE-RSA-AES128-SHA256",
        false,
        "X25519MLKEM768:X25519:P-256:P-384:P-521",
        sigalgs = "mldsa65:mldsa87:mldsa44:ecdsa_secp256r1_sha256:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512:" +
            "ed25519:rsa_pss_rsae_sha256:rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:" +
            "rsa_pkcs1_sha512",
        tls13Ciphers = "TLS_AES_256_GCM_SHA384:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_128_GCM_SHA256",
        ocspStapling = false,
        sct = false,
        permuteExtensions = false,
    ),
    GO(
        "go",
        "ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:" +
            "ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES128-SHA:ECDHE-RSA-AES128-SHA:" +
            "ECDHE-ECDSA-AES256-SHA:ECDHE-RSA-AES256-SHA",
        false,
        "X25519MLKEM768:X25519:P-256:P-384:P-521",
        sigalgs = "mldsa44:mldsa65:mldsa87:rsa_pss_rsae_sha256:ecdsa_secp256r1_sha256:ed25519:rsa_pss_rsae_sha384:" +
            "rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512:ecdsa_secp384r1_sha384:" +
            "ecdsa_secp521r1_sha512",
        sessionTicket = false,
        permuteExtensions = false,
    );

    val arguments: List<String>
        get() = buildList {
            addAll(listOf("--tls-ciphers", ciphers))
            tls13Ciphers?.let { addAll(listOf("--tls13-ciphers", it)) }
            addAll(listOf("--tls-groups", groups))
            keyShares?.let { addAll(listOf("--tls-key-shares", it)) }
            addAll(listOf("--tls-sigalgs", sigalgs))
            certCompression?.let { addAll(listOf("--tls-cert-compression", it)) }
            alps?.let { addAll(listOf("--tls-alps", it)) }
            trustAnchors?.let { addAll(listOf("--tls-trust-anchors", it)) }
            serverPadding?.let { addAll(listOf("--tls-server-padding", it.toString())) }
            if (!grease) add("--disable-grease")
            if (greaseSigalgs) add("--enable-grease-sigalgs")
            if (echGrease) add("--enable-ech-grease")
            if (!ocspStapling) add("--disable-ocsp-stapling")
            if (!sct) add("--disable-sct")
            if (!sessionTicket) add("--disable-session-ticket")
            if (!permuteExtensions) add("--disable-extension-permutation")
        }

    companion object {
        fun of(id: String?): AetherFingerprint = entries.firstOrNull { it.id == id } ?: CHROME
    }
}

private const val CHROME_SIGALGS = "ecdsa_secp256r1_sha256:rsa_pss_rsae_sha256:rsa_pkcs1_sha256:" +
    "ecdsa_secp384r1_sha384:rsa_pss_rsae_sha384:rsa_pkcs1_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha512"

private const val CHROME_TRUST_ANCHORS = "44947.2.1:44947.2.6:44947.2.13:44947.2.14:44947.2.15:44947.2.18:44947.2.19:" +
    "44947.2.20:52580.200109.1.7:52580.200109.1.8:52580.200109.1.9:52580.200109.1.10:52580.200109.1.11:" +
    "52580.200109.1.12:52580.200109.1.13:52580.200109.1.18:52580.200109.1.19:11129.9.1:11129.9.4:11129.9.5:" +
    "11129.9.6:11129.9.7:11129.9.8:11129.9.10:11129.9.11:11129.9.12:11129.9.13:11129.9.15"
