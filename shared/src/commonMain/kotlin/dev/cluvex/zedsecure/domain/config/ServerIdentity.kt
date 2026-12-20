package dev.cluvex.zedsecure.domain.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

object ServerIdentity {
    private val SCHEME_ALIASES = mapOf("hy2" to "hysteria2", "socks5" to "socks", "wg" to "wireguard")

    private val REMARK_KEYS = setOf("remark", "remarks")

    private val DEFAULT_PARAMS = setOf("encryption=none", "headertype=none", "security=none", "type=tcp")

    private val VMESS_SKIP = setOf("ps", "remark", "remarks", "v")

    private val VMESS_HOSTS = setOf("add", "host", "sni")

    private val USERINFO_BASE64 = setOf("ss", "socks", "http", "https")

    private val BASE64_CHARS = Regex("^[A-Za-z0-9+/=_-]+$")

    fun of(profile: VpnProfile): String? = when (val src = profile.source) {
        is ProfileSource.Link -> link(src.link)
        is ProfileSource.RawJson -> json(src.json, REMARK_KEYS)
        is ProfileSource.SingBox -> src.link?.let(::link) ?: json(src.json, setOf("tag"))
        is ProfileSource.SingBoxConfig -> json(src.json, emptySet())
        is ProfileSource.SniSpoof -> SniSpoofLink.build(src.settings, "")
        is ProfileSource.Aether -> AetherLink.build("", src.settings)
        is ProfileSource.Sealed,
        is ProfileSource.ProxyChain,
        is ProfileSource.CrossChain,
        is ProfileSource.AutoSelect,
        -> null
        else -> ZedLink.build("", src)
    }

    fun link(raw: String): String {
        val trimmed = raw.trim()
        val cut = trimmed.indexOf("://")
        if (cut <= 0) return trimmed
        val scheme = trimmed.substring(0, cut).lowercase().let { SCHEME_ALIASES[it] ?: it }
        val rest = trimmed.substring(cut + 3).substringBefore('#')
        if (scheme == "vmess") vmess(rest)?.let { return it }
        val params = rest.substringAfter('?', "").split('&').asSequence()
            .filter { it.isNotBlank() }
            .map { ConfigParser.percentDecode(it.substringBefore('=')).lowercase() to ConfigParser.percentDecode(it.substringAfter('=', "")) }
            .filter { (key, value) -> value.isNotEmpty() && key !in REMARK_KEYS && "$key=${value.lowercase()}" !in DEFAULT_PARAMS }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { (key, value) -> "$key=$value" }
        val authority = authority(scheme, rest.substringBefore('?').trimEnd('/'))
        return "$scheme://$authority" + if (params.isEmpty()) "" else "?$params"
    }

    private fun authority(scheme: String, value: String): String {
        val at = value.lastIndexOf('@')
        if (at < 0) {
            if (scheme == "ss") decoded(value)?.takeIf { '@' in it }?.let { return authority(scheme, it) }
            return value.lowercase()
        }
        var user = ConfigParser.percentDecode(value.substring(0, at))
        if (scheme in USERINFO_BASE64) decoded(user)?.takeIf { ':' in it }?.let { user = it }
        return user + "@" + value.substring(at + 1).lowercase()
    }

    private fun vmess(rest: String): String? {
        val text = decoded(rest.trim()) ?: return null
        val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val fields = obj.entries.asSequence()
            .filter { (key, _) -> key.lowercase() !in VMESS_SKIP }
            .mapNotNull { (key, value) ->
                val content = (value as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = key.lowercase()
                name to if (name in VMESS_HOSTS) content.lowercase() else content
            }
            .filterNot { (key, value) -> key == "aid" && value == "0" }
            .sortedBy { it.first }
            .joinToString("&") { (key, value) -> "$key=$value" }
        return "vmess://$fields"
    }

    private fun decoded(value: String): String? {
        if (value.isEmpty() || !BASE64_CHARS.matches(value)) return null
        val text = runCatching { ConfigParser.decodeBase64Utf8(value) }.getOrNull() ?: return null
        return text.takeIf { decodedText -> decodedText.isNotEmpty() && decodedText.none { it.isISOControl() } && '�' !in decodedText }
    }

    private fun json(text: String, drop: Set<String>): String {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return text.trim()
        val pruned = if (root is JsonObject && drop.isNotEmpty()) JsonObject(root.filterKeys { it !in drop }) else root
        return canonical(pruned)
    }

    private fun canonical(element: JsonElement): String = when (element) {
        is JsonObject -> element.entries.sortedBy { it.key }
            .joinToString(",", "{", "}") { (key, value) -> JsonPrimitive(key).toString() + ":" + canonical(value) }
        is JsonArray -> element.joinToString(",", "[", "]") { canonical(it) }
        else -> element.toString()
    }
}
