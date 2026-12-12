package dev.cluvex.zedsecure.core

import dev.cluvex.zedsecure.platform.KeyValueStore
import dev.cluvex.zedsecure.platform.sha256
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object SshHostKeys {
    @Serializable
    data class Key(val type: String, val fingerprint: String)

    private const val STORED = "trusted"
    private const val PREFIX = "SHA256:"
    private const val DIGEST_SIZE = 32
    private const val KEYS_PER_SERVER = 8
    private val KEY_TYPES = listOf("ssh-", "ecdsa-", "sk-")

    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), ListSerializer(Key.serializer()))

    private val _trusted = MutableStateFlow<Map<String, List<Key>>>(emptyMap())
    val trusted: StateFlow<Map<String, List<Key>>> = _trusted.asStateFlow()

    private val _refused = MutableStateFlow<Map<String, Key>>(emptyMap())
    val refused: StateFlow<Map<String, Key>> = _refused.asStateFlow()

    @Volatile
    private var store: KeyValueStore? = null

    fun attach(store: KeyValueStore) {
        this.store = store
        val saved = store.getString(STORED)
            ?.let { text -> runCatching { json.decodeFromString(serializer, text) }.getOrNull() }
            .orEmpty()
        _trusted.update { saved + it }
    }

    fun placeOf(host: String, port: Int, through: String = ""): String {
        val name = host.trim().removePrefix("[").removeSuffix("]").trimEnd('.').lowercase()
        val server = (if (':' in name) "[$name]" else name) + ":$port"
        val tunnel = through.trim().trimEnd('.').lowercase()
        return if (tunnel.isEmpty()) server else "$server via $tunnel"
    }

    fun trust(place: String, key: Key) {
        change { all ->
            val kept = all[place].orEmpty().filterNot { it.fingerprint == key.fingerprint }
            all + (place to (kept + key).takeLast(KEYS_PER_SERVER))
        }
        _refused.update { it - place }
    }

    fun refuse(place: String, key: Key) {
        _refused.update { it + (place to key) }
    }

    fun forget(place: String) {
        change { it - place }
        _refused.update { it - place }
    }

    fun forgetAll() {
        change { emptyMap() }
        _refused.value = emptyMap()
    }

    private fun change(edit: (Map<String, List<Key>>) -> Map<String, List<Key>>) {
        val next = _trusted.updateAndGet(edit)
        store?.putString(STORED, json.encodeToString(serializer, next))
    }

    fun keyOf(blob: ByteArray): Key = Key(typeOf(blob), fingerprintOf(sha256(blob)))

    fun isFingerprint(text: String): Boolean = entries(text).all { pinOf(it) != null }

    fun pinsOf(text: String): List<String> = entries(text).mapNotNull(::pinOf).distinct()

    private fun entries(text: String): List<String> =
        text.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    private fun pinOf(entry: String): String? {
        if (entry.startsWith(PREFIX, ignoreCase = true)) {
            return decode(entry.substring(PREFIX.length))?.takeIf { it.size == DIGEST_SIZE }?.let(::fingerprintOf)
        }
        hexDigest(entry)?.let { return fingerprintOf(it) }
        for (word in entry.split(' ', '\t')) {
            val bytes = decode(word) ?: continue
            if (KEY_TYPES.any { typeOf(bytes).startsWith(it) }) return keyOf(bytes).fingerprint
            if (bytes.size == DIGEST_SIZE) return fingerprintOf(bytes)
        }
        return null
    }

    private fun hexDigest(text: String): ByteArray? {
        val digits = text.filterNot { it == ':' }
        if (digits.length != DIGEST_SIZE * 2) return null
        val bytes = digits.chunked(2).map { it.toIntOrNull(16) ?: return null }
        return ByteArray(DIGEST_SIZE) { bytes[it].toByte() }
    }

    private fun typeOf(blob: ByteArray): String {
        if (blob.size < LENGTH_SIZE) return ""
        val length = (0 until LENGTH_SIZE).fold(0) { total, i -> (total shl 8) or (blob[i].toInt() and 0xFF) }
        if (length !in 1..blob.size - LENGTH_SIZE) return ""
        return blob.decodeToString(LENGTH_SIZE, LENGTH_SIZE + length)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun fingerprintOf(digest: ByteArray): String =
        PREFIX + Base64.withPadding(Base64.PaddingOption.ABSENT).encode(digest)

    @OptIn(ExperimentalEncodingApi::class)
    private fun decode(text: String): ByteArray? {
        val cleaned = text.trim().trimEnd('=').replace('-', '+').replace('_', '/')
        if (cleaned.isEmpty()) return null
        return runCatching { Base64.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(cleaned) }.getOrNull()
    }

    private const val LENGTH_SIZE = 4
}
