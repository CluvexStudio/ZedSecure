package dev.cluvex.zedsecure.crypto

import dev.cluvex.zedsecure.crypto.soft.Argon2id
import dev.cluvex.zedsecure.crypto.soft.GcmTagException
import dev.cluvex.zedsecure.crypto.soft.SoftAesGcm
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.platform.secureRandomBytes
import dev.cluvex.zedsecure.platform.sha256
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
actual object ZsxCrypto {
    private val MAGIC = "ZSX1".encodeToByteArray()
    private const val LEGACY_VERSION: Byte = 1
    private const val VERSION: Byte = 2
    private const val NONCE_LEN = 12
    private const val KEY_LEN = 32

    private const val ARGON_MEM_KIB = 65_536
    private const val ARGON_ITERATIONS = 3
    private const val ARGON_PARALLELISM = 1

    private const val CFG_AAD = "zsx-cfg-v1"

    private val openKey: ByteArray by lazy { sha256("ZedSecure .zsx v2".encodeToByteArray()) }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    actual fun seal(request: ZsxSealRequest): ByteArray {
        val cfgNonce = secureRandomBytes(NONCE_LEN)
        val mode: Int
        val kdf: ZsxKdf?
        val configKey: ByteArray
        if (request.password.isNullOrEmpty()) {
            mode = 0
            kdf = null
            configKey = openKey
        } else {
            mode = 1
            val salt = secureRandomBytes(16)
            configKey = argon2(request.password, salt)
            kdf = ZsxKdf(Base64.encode(salt), ARGON_MEM_KIB, ARGON_ITERATIONS, ARGON_PARALLELISM)
        }
        val cfgCipher = SoftAesGcm.encrypt(configKey, cfgNonce, CFG_AAD.encodeToByteArray(), request.configPayload.encodeToByteArray())
        val inner = ZsxInner(
            mode = mode,
            nameEn = request.nameEn,
            nameFa = request.nameFa,
            note = request.note,
            createdAt = currentTimeMillis(),
            expiresAt = request.expiresAt,
            kdf = kdf,
            cfgNonce = Base64.encode(cfgNonce),
            cfgCipher = Base64.encode(cfgCipher),
        )
        val innerBytes = json.encodeToString(ZsxInner.serializer(), inner).encodeToByteArray()
        val outerNonce = secureRandomBytes(NONCE_LEN)
        val outerCipher = SoftAesGcm.encrypt(openKey, outerNonce, aad(), innerBytes)
        return MAGIC + byteArrayOf(VERSION) + outerNonce + outerCipher
    }

    actual fun peek(bytes: ByteArray): ZsxMetadata = readInner(bytes).let { inner ->
        ZsxMetadata(
            passwordProtected = inner.mode == 1,
            nameEn = inner.nameEn,
            nameFa = inner.nameFa,
            note = inner.note,
            createdAt = inner.createdAt,
            expiresAt = inner.expiresAt,
        )
    }

    actual fun open(bytes: ByteArray, password: String?): String {
        val inner = readInner(bytes)
        if (inner.expiresAt != null && currentTimeMillis() > inner.expiresAt) throw ZsxExpiredException()
        val configKey: ByteArray = if (inner.mode == 1) {
            if (password.isNullOrEmpty()) throw ZsxPasswordRequiredException()
            val kdf = inner.kdf ?: throw ZsxTamperException()
            argon2(password, Base64.decode(kdf.salt))
        } else {
            openKey
        }
        return try {
            SoftAesGcm.decrypt(
                configKey,
                Base64.decode(inner.cfgNonce),
                CFG_AAD.encodeToByteArray(),
                Base64.decode(inner.cfgCipher),
            ).decodeToString()
        } catch (e: GcmTagException) {
            if (inner.mode == 1) throw ZsxWrongPasswordException() else throw ZsxTamperException()
        }
    }

    private fun readInner(bytes: ByteArray): ZsxInner {
        if (bytes.size < MAGIC.size + 1) throw ZsxTamperException()
        if (!bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw ZsxTamperException()
        when (bytes[MAGIC.size]) {
            VERSION -> Unit
            LEGACY_VERSION -> throw ZsxLegacyException()
            else -> throw ZsxVersionException()
        }
        if (bytes.size < MAGIC.size + 1 + NONCE_LEN + 16) throw ZsxTamperException()
        val nonceStart = MAGIC.size + 1
        val outerNonce = bytes.copyOfRange(nonceStart, nonceStart + NONCE_LEN)
        val outerCipher = bytes.copyOfRange(nonceStart + NONCE_LEN, bytes.size)
        val innerBytes = try {
            SoftAesGcm.decrypt(openKey, outerNonce, aad(), outerCipher)
        } catch (e: GcmTagException) {
            throw ZsxTamperException()
        }
        return try {
            json.decodeFromString(ZsxInner.serializer(), innerBytes.decodeToString())
        } catch (e: Exception) {
            throw ZsxTamperException()
        }
    }

    private fun aad(): ByteArray = MAGIC + byteArrayOf(VERSION)

    private fun argon2(password: String, salt: ByteArray): ByteArray =
        Argon2id.hash(password.encodeToByteArray(), salt, ARGON_MEM_KIB, ARGON_ITERATIONS, ARGON_PARALLELISM, KEY_LEN)
}

@Serializable
private data class ZsxInner(
    val mode: Int,
    val nameEn: String,
    val nameFa: String,
    val note: String,
    val createdAt: Long,
    val expiresAt: Long? = null,
    val kdf: ZsxKdf? = null,
    val cfgNonce: String,
    val cfgCipher: String,
)

@Serializable
private data class ZsxKdf(
    val salt: String,
    val memKiB: Int,
    val iterations: Int,
    val parallelism: Int,
)
