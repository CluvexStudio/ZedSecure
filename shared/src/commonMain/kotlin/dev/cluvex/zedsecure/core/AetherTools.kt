package dev.cluvex.zedsecure.core

import dev.cluvex.zedsecure.domain.config.Aether
import dev.cluvex.zedsecure.domain.config.AetherCommand
import dev.cluvex.zedsecure.domain.config.AetherEndpoint
import dev.cluvex.zedsecure.domain.config.AetherProfile

interface AetherTools {
    val supported: Boolean

    fun identities(): List<AetherIdentity>

    suspend fun register(profile: AetherProfile, api: AetherApi, onLine: (String) -> Unit): Result<Unit>

    suspend fun scan(profile: AetherProfile, onLine: (String) -> Unit): Result<AetherScanResult>
}

data class AetherApi(val address: String = "", val sni: String = "", val host: String = "") {
    val isSet: Boolean get() = arguments().isNotEmpty()

    fun arguments(): List<String> = buildList {
        address.trim().takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let { addAll(listOf("--api-address", it)) }
        sni.trim().takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let { addAll(listOf("--api-sni", it)) }
        host.trim().takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let { addAll(listOf("--api-host", it)) }
    }
}

data class AetherIdentity(val file: String, val deviceId: String, val ipv4: String, val ipv6: String)

data class AetherScanResult(val endpoint: String = "", val inner: String = "", val sni: String = "") {
    fun applyTo(profile: AetherProfile): AetherProfile {
        val placed = when {
            profile.protocol == Aether.PROTOCOL_WG_OVER_MASQUE -> profile.copy(outer = endpoint)
            profile.twoHops -> profile.copy(outer = endpoint, inner = inner.ifEmpty { profile.inner })
            else -> profile.copy(endpoint = endpoint)
        }
        return if (sni.isEmpty() || !placed.overMasque) placed else placed.copy(masqueSni = Aether.withSniFirst(placed.masqueSni, sni))
    }
}

object AetherKeys {
    const val WIREGUARD = "aether.toml"
    const val WIREGUARD_INNER = "aether-secondary.toml"
    const val MASQUE = "aether-masque.toml"
    const val MASQUE_INNER = "aether-masque-secondary.toml"
    const val MASQUE_GOOL = "aether-masque-gool.toml"

    val ALL_FILES = listOf(WIREGUARD, WIREGUARD_INNER, MASQUE, MASQUE_INNER, MASQUE_GOOL)

    private val registered = Regex("""identities ready: \S""")

    fun kindOf(protocol: String): String = when (protocol) {
        Aether.PROTOCOL_MASQUE -> "masque"
        Aether.PROTOCOL_GOOL -> "gool-classic"
        Aether.PROTOCOL_MIM -> "mim"
        Aether.PROTOCOL_WG_OVER_MASQUE -> "gool"
        else -> "wg"
    }

    fun filesOf(protocol: String): List<String> = when (protocol) {
        Aether.PROTOCOL_MASQUE -> listOf(MASQUE)
        Aether.PROTOCOL_GOOL -> listOf(WIREGUARD, WIREGUARD_INNER)
        Aether.PROTOCOL_MIM -> listOf(MASQUE, MASQUE_INNER)
        Aether.PROTOCOL_WG_OVER_MASQUE -> listOf(MASQUE, MASQUE_GOOL)
        else -> listOf(WIREGUARD)
    }

    fun arguments(profile: AetherProfile, api: AetherApi): List<String> =
        listOf("--register", kindOf(profile.protocol)) + api.arguments() +
            AetherCommand.transportArguments(profile, tcpOnly = false) + listOf("--log-level", "info")

    fun isRegistered(line: String): Boolean = registered.containsMatchIn(line)

    fun parseIdentity(file: String, text: String): AetherIdentity? {
        val fields = mutableMapOf<String, String>()
        var insideMultiline = false
        val field = Regex("""^(device_id|ipv4|ipv6)\s*=\s*"([^"]*)"$""")
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (!insideMultiline) {
                field.matchEntire(line)?.let { match ->
                    val key = match.groupValues[1]
                    if (key !in fields) fields[key] = match.groupValues[2]
                }
            }
            if (Regex("\"\"\"|'''").findAll(line).count() % 2 == 1) insideMultiline = !insideMultiline
        }
        val device = fields["device_id"]?.takeIf { it.isNotBlank() } ?: return null
        return AetherIdentity(file, device, fields["ipv4"].orEmpty(), fields["ipv6"].orEmpty())
    }
}

object AetherLogLine {
    private val header = Regex("""^\[(\S+)\s+(ERROR|WARN|INFO|DEBUG|TRACE)\s+(\S+)]\s?(.*)$""")

    fun parse(line: String): Pair<Char, String> {
        val match = header.find(line)
        val level = when (match?.groupValues?.get(2)) {
            "ERROR" -> 'E'
            "WARN" -> 'W'
            "DEBUG", "TRACE" -> 'D'
            else -> if (line.startsWith("Error:")) 'E' else 'I'
        }
        return level to (match?.groupValues?.get(4) ?: line)
    }
}

object AetherScanLines {
    private val masque = Regex("""selected MASQUE gateway (\S+)""")
    private val wireguard = Regex("""selected WireGuard endpoint (\S+)""")
    private val warpInWarp = Regex("""using cloudflare edge (\S+) \(outer\) and (\S+) \(inner\)""")
    private val masqueInMasque = Regex("""masque-in-masque ready: (\S+) \(outer\) and (\S+) \(inner\)""")
    private val wireguardOverMasque = Regex("""gool ready: masque (\S+) carries wireguard (\S+)""")
    private val sniMove = Regex("""the scan reached gateways only with the server name ([^\s;]+); switching to it""")
    private val accepted = Regex("""exit location \S+ accepted""")
    private val rejected = Regex("""exit location \S+ rejected""")

    class State(private val protocol: String, exitRuled: Boolean) {
        private val waitsForExit = exitRuled && protocol != Aether.PROTOCOL_MIM && protocol != Aether.PROTOCOL_WG_OVER_MASQUE
        private var named: AetherScanResult? = null
        private var movedTo: String? = null

        var result: AetherScanResult? = null
            private set

        val done: Boolean get() = result != null

        fun feed(line: String): Boolean {
            if (result != null) return true
            sniMove.find(line)?.let { movedTo = it.groupValues[1] }
            val found = parse(protocol, line)
            when {
                found != null && !waitsForExit -> result = found
                found != null -> named = found
                waitsForExit && accepted.containsMatchIn(line) -> result = named
                waitsForExit && rejected.containsMatchIn(line) -> named = null
            }
            result = result?.let { r -> movedTo?.let { r.copy(sni = it) } ?: r }
            return result != null
        }
    }

    fun parse(protocol: String, line: String): AetherScanResult? = when (protocol) {
        Aether.PROTOCOL_GOOL -> hops(warpInWarp, line)
        Aether.PROTOCOL_MIM -> hops(masqueInMasque, line)
        Aether.PROTOCOL_MASQUE -> masque.find(line)?.let { endpointOf(it.groupValues[1]) }?.let { AetherScanResult(endpoint = it) }
        Aether.PROTOCOL_WG_OVER_MASQUE -> wireguardOverMasque.find(line)?.let { endpointOf(it.groupValues[1]) }?.let { AetherScanResult(endpoint = it) }
        else -> wireguard.find(line)?.let { endpointOf(it.groupValues[1]) }?.let { AetherScanResult(endpoint = it) }
    }

    private fun hops(regex: Regex, line: String): AetherScanResult? = regex.find(line)?.let { match ->
        val outer = endpointOf(match.groupValues[1]) ?: return null
        val inner = endpointOf(match.groupValues[2]) ?: return null
        AetherScanResult(endpoint = outer, inner = inner)
    }

    private fun endpointOf(text: String): String? = AetherEndpoint.parse(text.trim().trimEnd(',', ';', '.', ')'))?.toString()
}
