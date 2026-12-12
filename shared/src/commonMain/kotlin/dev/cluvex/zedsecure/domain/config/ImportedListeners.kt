package dev.cluvex.zedsecure.domain.config

import dev.cluvex.zedsecure.core.LogBus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object ImportedListeners {
    private const val LOOPBACK = "127.0.0.1"
    private const val BROWSER_DIALER = "XRAY_BROWSER_DIALER"
    private val WINDOWS_PATH = Regex("^[A-Za-z]:[\\\\/]")

    private val XRAY_KEYS = listOf(
        "log", "dns", "fakedns", "routing", "inbounds", "outbounds", "policy", "api", "metrics", "stats", "env",
    )
    private val XRAY_INBOUND_KEYS = listOf("protocol", "port", "listen", "settings", "tag", "streamSettings", "sniffing")
    private val SING_BOX_KEYS = listOf("log", "dns", "ntp", "route", "inbounds", "outbounds", "endpoints", "services", "experimental")
    private val SING_BOX_LISTENER_KEYS = listOf("type", "tag", "listen", "listen_port", "users")
    private val SING_BOX_API_KEYS = listOf("clash_api", "v2ray_api", "debug", "cache_file")
    private val CLASH_KEYS = listOf("external_controller", "secret")

    fun xray(root: JsonObject): JsonObject = Closer().xray(root)

    fun singBox(root: JsonObject): JsonObject = Closer().singBox(root)

    fun exposed(text: String): List<String> {
        val root = SingBoxJson.parse(text) as? JsonObject ?: return emptyList()
        val closer = Closer()
        if (SingBoxJson.isSingBox(text)) closer.singBox(root) else closer.xray(root)
        return closer.closed.toList()
    }

    fun report(profile: VpnProfile) {
        if (profile.isLocked) return
        val text = when (val source = profile.source) {
            is ProfileSource.RawJson -> source.json
            is ProfileSource.SingBoxConfig -> source.json
            else -> return
        }
        val asked = exposed(text)
        if (asked.isEmpty()) return
        LogBus.append(
            "W/Config ${profile.name} asks to listen on ${asked.joinToString()}; only this device can reach it. " +
                "Turn on LAN sharing in Settings to share the connection",
        )
    }

    fun isLoopback(host: String): Boolean {
        val name = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (name == "localhost" || name == "::1") return true
        val parts = name.split('.')
        return parts.size == 4 && parts[0] == "127" && parts.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }
    }

    private fun isSocketPath(value: String): Boolean =
        value.startsWith("/") || value.startsWith("@") || WINDOWS_PATH.containsMatchIn(value)

    private class Closer {
        val closed = LinkedHashSet<String>()

        fun xray(root: JsonObject): JsonObject = root.named(XRAY_KEYS).edit { key, value ->
            when (key) {
                "inbounds" -> value.eachObject(::xrayInbound)
                "api", "metrics" -> (value as? JsonObject)?.let { addressOnly(it.named(listOf("listen")), "listen") }
                "env" -> (value as? JsonObject)?.let(::environment)
                else -> null
            }
        }

        fun singBox(root: JsonObject): JsonObject = root.named(SING_BOX_KEYS).edit { key, value ->
            when (key) {
                "inbounds", "endpoints", "services" -> hostsOnly(value)
                "experimental" -> (value as? JsonObject)?.let(::experimental)
                else -> null
            }
        }

        private fun xrayInbound(raw: JsonObject): JsonObject {
            val inbound = raw.named(XRAY_INBOUND_KEYS)
            if (inbound.text("protocol")?.lowercase() == "tun") return inbound
            return JsonObject(inbound + ("listen" to JsonPrimitive(hostOnly(inbound.text("listen").orEmpty(), inbound.text("port")))))
        }

        private fun environment(env: JsonObject): JsonObject = env.edit { key, value ->
            if (key.trim().uppercase().replace('.', '_') != BROWSER_DIALER) null
            else JsonPrimitive(address((value as? JsonPrimitive)?.contentOrNull.orEmpty()))
        }

        private fun experimental(options: JsonObject): JsonObject = options.named(SING_BOX_API_KEYS).edit { key, value ->
            when (key) {
                "clash_api" -> (value as? JsonObject)?.let { addressOnly(it.named(CLASH_KEYS), "external_controller") }
                "v2ray_api", "debug" -> (value as? JsonObject)?.let { addressOnly(it.named(listOf("listen")), "listen") }
                else -> null
            }
        }

        private fun hostsOnly(element: JsonElement): JsonElement = when (element) {
            is JsonArray -> JsonArray(element.map(::hostsOnly))
            is JsonObject -> {
                val entry = element.named(SING_BOX_LISTENER_KEYS)
                entry.edit { key, value ->
                    val listen = (value as? JsonPrimitive)?.contentOrNull
                    if (key == "listen" && listen != null) JsonPrimitive(hostOnly(listen, entry.text("listen_port"))) else hostsOnly(value)
                }
            }
            else -> element
        }

        private fun addressOnly(options: JsonObject, key: String): JsonObject {
            val value = options.text(key) ?: return options
            return JsonObject(options + (key to JsonPrimitive(address(value))))
        }

        private fun hostOnly(listen: String, port: String?): String {
            if (isLoopback(listen) || isSocketPath(listen.trim())) return listen
            closed += listOfNotNull(listen.ifBlank { "0.0.0.0" }, port).joinToString(":")
            return LOOPBACK
        }

        private fun address(value: String): String {
            val text = value.trim()
            if (text.isEmpty() || isSocketPath(text) || isLoopback(text.substringBeforeLast(':', ""))) return text
            closed += text
            return LOOPBACK + ":" + text.substringAfterLast(':')
        }
    }

    private fun JsonObject.named(names: List<String>): JsonObject {
        if (keys.none { key -> names.any { it != key && it.equals(key, ignoreCase = true) } }) return this
        return JsonObject(entries.associate { (key, value) -> (names.firstOrNull { it.equals(key, ignoreCase = true) } ?: key) to value })
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.edit(change: (String, JsonElement) -> JsonElement?): JsonObject =
        JsonObject(mapValues { (key, value) -> change(key, value) ?: value })

    private fun JsonElement.eachObject(change: (JsonObject) -> JsonObject): JsonElement? =
        (this as? JsonArray)?.let { list -> JsonArray(list.map { (it as? JsonObject)?.let(change) ?: it }) }
}
