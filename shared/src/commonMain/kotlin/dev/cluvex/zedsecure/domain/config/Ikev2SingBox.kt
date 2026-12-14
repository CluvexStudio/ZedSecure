package dev.cluvex.zedsecure.domain.config

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject

object Ikev2SingBox {
    const val TAG = "ikev2"

    private val BLOCK_CIPHERS = setOf("aes", "aes128", "aes192", "aes256")

    private val AEAD_CIPHERS = buildSet {
        for (bits in listOf("128", "192", "256")) for (tag in listOf("gcm", "gcm16", "gcm128")) add("aes$bits$tag")
        add("chacha20poly1305")
    }

    private val INTEGRITY = mapOf(
        "sha" to "sha1", "sha1" to "sha1",
        "sha256" to "sha256", "sha2_256" to "sha256",
        "sha384" to "sha384", "sha2_384" to "sha384",
        "sha512" to "sha512", "sha2_512" to "sha512",
    )

    private val PRF = setOf("prfsha1", "prfsha256", "prfsha384", "prfsha512")

    private val GROUPS = setOf(
        "modp1024", "modp2048", "modp3072", "modp4096", "ecp256", "ecp384", "ecp521", "curve25519", "x25519",
    )

    private val EXTRA_GROUP = Regex("ke[1-7]_(modp\\d{4}|ecp\\d{3}|curve25519|x25519|mlkem768|mlkem1024|none)")

    private val DISTINGUISHED_NAME = Regex("^[A-Za-z]+\\s*=.+")

    fun source(profile: Ikev2Profile): ProfileSource.SingBox =
        ProfileSource.SingBox(json = fragment(profile), carrier = TAG)

    fun fragment(profile: Ikev2Profile): String = SingBoxJson.encode(
        buildJsonObject {
            putJsonArray("endpoints") {
                addJsonObject {
                    put("type", SingBoxJson.IKEV2_TYPE)
                    put("tag", TAG)
                    put("server", profile.server.trim().removePrefix("[").removeSuffix("]"))
                    identity(profile.localId)?.let { put("local_id", it) }
                    identity(profile.remoteId)?.let { put("remote_id", it) }
                    putPem("certificate", profile.caCertPem)
                    when (profile.effectiveAuth) {
                        Ikev2Auth.PSK -> put("pre_shared_key", profile.plainPsk())
                        Ikev2Auth.CERTIFICATE, Ikev2Auth.EAP_TLS -> {
                            putPem("client_certificate", profile.userCertPem)
                            putPem("client_key", profile.plainUserKey())
                        }
                        Ikev2Auth.EAP_MSCHAPV2 -> {
                            put("username", profile.username.trim())
                            put("password", profile.plainPassword())
                        }
                    }
                    proposals(profile.ikeProposal, child = false)?.takeIf { it.isNotEmpty() }
                        ?.let { list -> putJsonArray("ike_proposals") { list.forEach { add(it) } } }
                    proposals(profile.espProposal, child = true)?.takeIf { it.isNotEmpty() }
                        ?.let { list -> putJsonArray("esp_proposals") { list.forEach { add(it) } } }
                }
            }
        },
    )

    fun proposals(raw: String, child: Boolean): List<String>? {
        val wanted = raw.lowercase().split(',').map { it.trim().removeSuffix("!").trim() }.filter { it.isNotEmpty() }
        return wanted.map { one(it.split('-', ' ').filter(String::isNotEmpty), child) ?: return null }
    }

    private fun one(tokens: List<String>, child: Boolean): String? {
        val ciphers = mutableListOf<String>()
        val integrity = mutableListOf<String>()
        val prf = mutableListOf<String>()
        val groups = mutableListOf<String>()
        for (token in tokens) {
            when {
                token in BLOCK_CIPHERS || token in AEAD_CIPHERS -> ciphers += token
                token in INTEGRITY -> integrity += INTEGRITY.getValue(token)
                token in PRF -> if (!child) prf += token
                token in GROUPS || EXTRA_GROUP.matches(token) -> groups += token
                token == "noesn" && child -> Unit
                else -> return null
            }
        }
        if (ciphers.isEmpty()) return null
        val aead = ciphers.any { it in AEAD_CIPHERS }
        if (aead && ciphers.any { it in BLOCK_CIPHERS }) return null
        if (aead) {
            if (!child && prf.isEmpty()) prf += integrity.map { "prf$it" }.ifEmpty { listOf("prfsha256", "prfsha384") }
            integrity.clear()
        } else if (integrity.isEmpty()) {
            integrity += prf.map { it.removePrefix("prf") }.ifEmpty { listOf("sha256") }
        }
        if (!child && groups.none { it in GROUPS }) groups.addAll(0, listOf("modp2048", "ecp256", "curve25519"))
        return (ciphers + integrity + prf + groups).distinct().joinToString("-")
    }

    private fun identity(raw: String): String? {
        val id = raw.trim().takeIf { it.isNotEmpty() } ?: return null
        return if (DISTINGUISHED_NAME.matches(id)) "dn:$id" else id
    }

    private fun JsonObjectBuilder.putPem(key: String, pem: String) {
        val lines = pem.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isNotEmpty()) put(key, JsonArray(lines.map { JsonPrimitive(it) }))
    }
}
