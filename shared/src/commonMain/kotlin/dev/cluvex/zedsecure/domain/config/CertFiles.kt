package dev.cluvex.zedsecure.domain.config

import dev.cluvex.zedsecure.platform.Pkcs12Read
import dev.cluvex.zedsecure.platform.readPkcs12
import dev.cluvex.zedsecure.platform.x509Der
import dev.cluvex.zedsecure.platform.x509Label
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object CertFiles {
    data class Identity(val chainPem: String, val keyPem: String, val label: String)

    sealed interface Opened {
        data class Ready(val identity: Identity) : Opened

        data object PasswordNeeded : Opened

        data object NoKey : Opened
    }

    private val PRIVATE_KEY = Regex("-----BEGIN ([A-Z0-9 ]*PRIVATE KEY)-----[\\s\\S]*?-----END \\1-----")

    private fun certificates(bytes: ByteArray): List<ByteArray> {
        val blocks = certificateBlocks(bytes)
        val sources = blocks.ifEmpty { listOf(bytes) }
        return sources.mapNotNull { x509Der(it) }
    }

    fun certificatesPem(bytes: ByteArray): String? =
        certificates(bytes).takeIf { it.isNotEmpty() }?.joinToString("") { pem("CERTIFICATE", it) }

    fun labelOfPem(pem: String): String? = certificates(pem.encodeToByteArray()).firstOrNull()?.let(::x509Label)

    fun open(bytes: ByteArray, password: String): Opened {
        val text = bytes.decodeToString()
        if ("-----BEGIN" in text) {
            val chain = certificates(bytes)
            val key = PRIVATE_KEY.find(text)?.value
            if (chain.isEmpty() || key == null || "ENCRYPTED" in key) return Opened.NoKey
            return Opened.Ready(
                Identity(chain.joinToString("") { pem("CERTIFICATE", it) }, key + "\n", x509Label(chain.first()).orEmpty()),
            )
        }
        if (bytes.isEmpty() || bytes[0] != 0x30.toByte() || certificates(bytes).isNotEmpty()) return Opened.NoKey
        return when (val read = readPkcs12(bytes, password)) {
            Pkcs12Read.WrongPassword -> Opened.PasswordNeeded
            Pkcs12Read.NoKey -> Opened.NoKey
            is Pkcs12Read.Found -> Opened.Ready(
                Identity(
                    read.chain.joinToString("") { pem("CERTIFICATE", it) },
                    pem("PRIVATE KEY", read.key),
                    x509Label(read.chain.first()).orEmpty(),
                ),
            )
        }
    }

    private fun certificateBlocks(bytes: ByteArray): List<ByteArray> =
        Regex("-----BEGIN CERTIFICATE-----[\\s\\S]*?-----END CERTIFICATE-----")
            .findAll(bytes.decodeToString()).map { (it.value + "\n").encodeToByteArray() }.toList()

    @OptIn(ExperimentalEncodingApi::class)
    private fun pem(type: String, der: ByteArray): String =
        "-----BEGIN $type-----\n" +
            Base64.Default.encode(der).chunked(64).joinToString("\n") +
            "\n-----END $type-----\n"
}
