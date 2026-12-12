package dev.cluvex.zedsecure.domain.config

import dev.cluvex.zedsecure.core.SshHostKeys
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object SshLink {
    private const val PREFIX = "ssh://"

    fun isSshLink(text: String): Boolean = text.trim().startsWith(PREFIX, ignoreCase = true)

    @OptIn(ExperimentalEncodingApi::class)
    fun parse(text: String): Pair<String, SshProfile>? {
        val trimmed = text.trim()
        if (!isSshLink(trimmed)) return null
        val body = trimmed.substring(PREFIX.length)
        if (body.isBlank()) return null

        val remark = body.substringAfter('#', "").let { ConfigParser.percentDecode(it) }
        val withoutRemark = body.substringBefore('#')
        val query = queryOf(withoutRemark.substringAfter('?', ""))
        val authority = withoutRemark.substringBefore('?').trimEnd('/')

        val userInfo = authority.substringBeforeLast('@', "")
        val endpoint = authority.substringAfterLast('@')
        if (endpoint.isBlank()) return null

        val host: String
        val port: Int
        if (endpoint.startsWith("[")) {
            host = endpoint.substringAfter('[').substringBefore(']')
            port = endpoint.substringAfterLast(':', "").toIntOrNull() ?: 22
        } else {
            host = endpoint.substringBeforeLast(':', endpoint)
            port = endpoint.substringAfterLast(':', "").toIntOrNull() ?: 22
        }
        if (host.isBlank()) return null

        val fields = ownFields(userInfo)
            ?: ownFields(runCatching { decodeBase64(userInfo) }.getOrNull().orEmpty())
            ?: standardFields(userInfo)

        val username = ConfigParser.percentDecode(query.pick("user", "username") ?: fields[0]).trim()
        val password = ConfigParser.percentDecode(query.pick("password", "pass", "pwd") ?: fields[1])
        if (username.isBlank()) return null

        val privateKey = (query.pick("pk", "private_key", "privatekey", "key") ?: fields[2])
            .takeIf { it.isNotBlank() }
            ?.let(::keyOf)
            .orEmpty()
        val passphrase = query.pick("pkp", "passphrase", "key_passphrase", "private_key_passphrase")
            ?.let { ConfigParser.percentDecode(it) }
            .orEmpty()
        val hostKey = query.pick("hostkey", "host_key", "host-key", "fingerprint")
            ?.let { SshHostKeys.pinsOf(ConfigParser.percentDecode(it)).joinToString(",") }
            .orEmpty()

        return (remark.ifBlank { "$username@$host" }) to SshProfile(
            host = host,
            port = port,
            username = username,
            authType = if (privateKey.isNotBlank()) SshProfile.AUTH_KEY else SshProfile.AUTH_PASSWORD,
            password = password,
            privateKey = privateKey,
            keyPassphrase = passphrase,
            hostKey = hostKey,
        )
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun build(name: String, profile: SshProfile): String {
        val key = profile.privateKey.takeIf { it.isNotBlank() }
            ?.let { Base64.encode(it.encodeToByteArray()) }
            .orEmpty()
        val userInfo = listOf(profile.username, profile.password, key).joinToString(",")
        val host = if (profile.host.contains(':') && !profile.host.startsWith("[")) {
            "[${profile.host}]"
        } else {
            profile.host
        }
        val hostKey = if (profile.hostKey.isBlank()) "" else "?hostkey=" + encodeFragment(profile.hostKey)
        val fragment = if (name.isBlank()) "" else "#" + encodeFragment(name)
        return "$PREFIX$userInfo@$host:${profile.port}$hostKey$fragment"
    }

    private fun ownFields(value: String): List<String>? {
        if (value.isBlank()) return null
        val parts = value.split(',')
        if (parts.size < 3 || parts.first().contains(':')) return null
        val key = parts.last().trim()
        if (key.isNotEmpty() && keyOf(key) == null) return null

        return listOf(
            parts.first().trim(),
            parts.subList(1, parts.size - 1).joinToString(",").trim(),
            key,
        )
    }

    private fun standardFields(value: String): List<String> {
        val colon = value.indexOf(':')
        if (colon >= 0) return listOf(value.substring(0, colon), value.substring(colon + 1), "")
        val parts = value.split(',')
        if (parts.size == 2) return listOf(parts[0].trim(), parts[1], "")
        return listOf(value, "", "")
    }

    private fun queryOf(raw: String): Map<String, String> = raw.split('&').mapNotNull { part ->
        val name = part.substringBefore('=').trim().lowercase()
        if (name.isEmpty()) null else name to part.substringAfter('=', "")
    }.toMap()

    private fun Map<String, String>.pick(vararg names: String): String? =
        names.firstNotNullOfOrNull { name -> this[name]?.takeIf { it.isNotBlank() } }

    private fun keyOf(raw: String): String? {
        val plain = ConfigParser.percentDecode(raw).trim()
        if (plain.contains("PRIVATE KEY")) return plain
        return listOf(raw.trim(), plain).firstNotNullOfOrNull { candidate ->
            runCatching { decodeBase64(candidate) }.getOrNull()?.takeIf { it.contains("PRIVATE KEY") }
        }
    }

    private const val HEX = "0123456789ABCDEF"

    private fun encodeFragment(value: String): String = buildString {
        value.encodeToByteArray().forEach { byte ->
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (b < 0x80 && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.~")) {
                append(c)
            } else {
                append('%').append(HEX[(b shr 4) and 0xF]).append(HEX[b and 0xF])
            }
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeBase64(value: String): String {
        val cleaned = value.trim().replace('-', '+').replace('_', '/').filterNot { it == '=' }
        val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
        return Base64.decode(padded).decodeToString()
    }
}
