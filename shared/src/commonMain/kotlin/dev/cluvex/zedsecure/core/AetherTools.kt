package dev.cluvex.zedsecure.core

import dev.cluvex.zedsecure.domain.config.Aether
import dev.cluvex.zedsecure.domain.config.AetherProfile

interface AetherTools {
    val supported: Boolean

    fun identities(): List<AetherIdentity>

    suspend fun register(kind: String, api: AetherApi, onLine: (String) -> Unit): Result<Unit>

    suspend fun scan(profile: AetherProfile, onLine: (String) -> Unit): Result<AetherScanResult>
}

data class AetherApi(val address: String = "", val sni: String = "", val host: String = "") {
    fun arguments(): List<String> = buildList {
        address.trim().takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let { addAll(listOf("--api-address", it)) }
        sni.trim().takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let { addAll(listOf("--api-sni", it)) }
        host.trim().takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let { addAll(listOf("--api-host", it)) }
    }
}

data class AetherIdentity(val file: String, val deviceId: String, val ipv4: String, val ipv6: String)

data class AetherScanResult(val endpoint: String = "", val outer: String = "", val inner: String = "", val sni: String = "") {
    val found: Boolean get() = endpoint.isNotEmpty() || outer.isNotEmpty()
}

object AetherKeys {
    const val ALL = "all"

    val KINDS = listOf(ALL, "wg", "masque", "gool-classic", "mim", "gool")

    val API_ADDRESSES = listOf("", "api.devices.cloudflare.com", "api.cloudflareclient.com")

    fun kindOf(protocol: String): String = when (protocol) {
        Aether.PROTOCOL_MASQUE -> "masque"
        Aether.PROTOCOL_GOOL -> "gool-classic"
        Aether.PROTOCOL_MIM -> "mim"
        Aether.PROTOCOL_WG_OVER_MASQUE -> "gool"
        else -> "wg"
    }

    fun filesOf(protocol: String): List<String> = when (protocol) {
        Aether.PROTOCOL_MASQUE -> listOf("aether-masque.toml")
        Aether.PROTOCOL_GOOL -> listOf("aether.toml", "aether-secondary.toml")
        Aether.PROTOCOL_MIM -> listOf("aether-masque.toml", "aether-masque-secondary.toml")
        Aether.PROTOCOL_WG_OVER_MASQUE -> listOf("aether-masque.toml", "aether-masque-gool.toml")
        else -> listOf("aether.toml")
    }

    val ALL_FILES = listOf(
        "aether.toml",
        "aether-secondary.toml",
        "aether-masque.toml",
        "aether-masque-secondary.toml",
        "aether-masque-gool.toml",
    )

    fun parseIdentity(file: String, text: String): AetherIdentity? {
        fun value(key: String) = Regex("""(?m)^\s*$key\s*=\s*"([^"]*)"""").find(text)?.groupValues?.get(1).orEmpty()
        val device = value("device_id")
        if (device.isEmpty()) return null
        return AetherIdentity(file, device, value("ipv4"), value("ipv6"))
    }
}

object AetherScanLines {
    private val masque = Regex("""selected MASQUE gateway (\S+)""")
    private val wireguard = Regex("""selected WireGuard endpoint (\S+)""")
    private val edges = Regex("""using cloudflare edge (\S+) \(outer\) and (\S+) \(inner\)""")
    private val mim = Regex("""masque-in-masque ready: (\S+) \(outer\) and (\S+) \(inner\)""")
    private val gool = Regex("""gool ready: masque (\S+) carries wireguard (\S+)""")
    private val sniSwitch = Regex("""reached gateways only with the server name \(([^)]+)\)""")
    private val accepted = Regex("""exit location \S+ accepted""")
    private val rejected = Regex("""exit location \S+ rejected""")

    class State(private val needsExit: Boolean) {
        var result = AetherScanResult()
            private set
        private var exitOk = !needsExit

        val done: Boolean get() = result.found && exitOk

        fun feed(line: String) {
            sniSwitch.find(line)?.let { result = result.copy(sni = it.groupValues[1].trim()) }
            masque.find(line)?.let { result = result.copy(endpoint = clean(it.groupValues[1])) }
            wireguard.find(line)?.let { result = result.copy(endpoint = clean(it.groupValues[1])) }
            (edges.find(line) ?: mim.find(line) ?: gool.find(line))?.let {
                result = result.copy(outer = clean(it.groupValues[1]), inner = clean(it.groupValues[2]))
            }
            if (needsExit) {
                if (accepted.containsMatchIn(line)) exitOk = true
                if (rejected.containsMatchIn(line)) exitOk = false
            }
        }

        private fun clean(text: String) = text.trim().trimEnd(',', ';', '.', ')')
    }
}
