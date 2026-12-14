package dev.cluvex.zedsecure.domain.config

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64

object CertFiles {
    data class Identity(val chainPem: String, val keyPem: String, val label: String)

    sealed interface Opened {
        data class Ready(val identity: Identity) : Opened

        data object PasswordNeeded : Opened

        data object NoKey : Opened
    }

    private val PRIVATE_KEY = Regex("-----BEGIN ([A-Z0-9 ]*PRIVATE KEY)-----[\\s\\S]*?-----END \\1-----")

    fun certificates(bytes: ByteArray): List<X509Certificate> {
        val blocks = certificateBlocks(bytes)
        val factory = CertificateFactory.getInstance("X.509")
        val sources = blocks.ifEmpty { listOf(bytes) }
        return sources.mapNotNull {
            runCatching { factory.generateCertificate(ByteArrayInputStream(it)) as? X509Certificate }.getOrNull()
        }
    }

    fun certificatesPem(bytes: ByteArray): String? =
        certificates(bytes).takeIf { it.isNotEmpty() }?.joinToString("") { pem("CERTIFICATE", it.encoded) }

    fun labelOf(certificate: X509Certificate): String {
        val name = certificate.subjectX500Principal.name
        return name.split(',').map { it.trim() }.firstOrNull { it.startsWith("CN=", ignoreCase = true) }
            ?.substringAfter('=')?.trim()?.takeIf { it.isNotEmpty() } ?: name
    }

    fun labelOfPem(pem: String): String? = certificates(pem.encodeToByteArray()).firstOrNull()?.let(::labelOf)

    fun open(bytes: ByteArray, password: String): Opened {
        val text = bytes.decodeToString()
        if ("-----BEGIN" in text) {
            val chain = certificates(bytes)
            val key = PRIVATE_KEY.find(text)?.value
            if (chain.isEmpty() || key == null || "ENCRYPTED" in key) return Opened.NoKey
            return Opened.Ready(Identity(chain.joinToString("") { pem("CERTIFICATE", it.encoded) }, key + "\n", labelOf(chain.first())))
        }
        if (bytes.isEmpty() || bytes[0] != 0x30.toByte() || certificates(bytes).isNotEmpty()) return Opened.NoKey
        val secret = password.toCharArray()
        val store = KeyStore.getInstance("PKCS12")
        runCatching { store.load(ByteArrayInputStream(bytes), secret) }.getOrElse { return Opened.PasswordNeeded }
        val alias = store.aliases().toList().firstOrNull { store.isKeyEntry(it) } ?: return Opened.NoKey
        val key = runCatching { store.getKey(alias, secret) }.getOrElse { return Opened.PasswordNeeded }
        val chain = store.getCertificateChain(alias)?.filterIsInstance<X509Certificate>().orEmpty()
        val encoded = key?.encoded
        if (chain.isEmpty() || encoded == null) return Opened.NoKey
        return Opened.Ready(
            Identity(chain.joinToString("") { pem("CERTIFICATE", it.encoded) }, pem("PRIVATE KEY", encoded), labelOf(chain.first())),
        )
    }

    private fun certificateBlocks(bytes: ByteArray): List<ByteArray> =
        Regex("-----BEGIN CERTIFICATE-----[\\s\\S]*?-----END CERTIFICATE-----")
            .findAll(bytes.decodeToString()).map { (it.value + "\n").encodeToByteArray() }.toList()

    private fun pem(type: String, der: ByteArray): String =
        "-----BEGIN $type-----\n" +
            Base64.getMimeEncoder(64, "\n".encodeToByteArray()).encodeToString(der) +
            "\n-----END $type-----\n"
}
