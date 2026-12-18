package dev.cluvex.zedsecure.platform

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

private fun x509(source: ByteArray): X509Certificate? = runCatching {
    CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(source)) as? X509Certificate
}.getOrNull()

internal actual fun x509Der(source: ByteArray): ByteArray? = x509(source)?.encoded

internal actual fun x509Label(der: ByteArray): String? {
    val name = x509(der)?.subjectX500Principal?.name ?: return null
    return name.split(',').map { it.trim() }.firstOrNull { it.startsWith("CN=", ignoreCase = true) }
        ?.substringAfter('=')?.trim()?.takeIf { it.isNotEmpty() } ?: name
}

internal actual fun readPkcs12(bytes: ByteArray, password: String): Pkcs12Read {
    val secret = password.toCharArray()
    val store = KeyStore.getInstance("PKCS12")
    runCatching { store.load(ByteArrayInputStream(bytes), secret) }.getOrElse { return Pkcs12Read.WrongPassword }
    val alias = store.aliases().toList().firstOrNull { store.isKeyEntry(it) } ?: return Pkcs12Read.NoKey
    val key = runCatching { store.getKey(alias, secret) }.getOrElse { return Pkcs12Read.WrongPassword }
    val chain = store.getCertificateChain(alias)?.filterIsInstance<X509Certificate>().orEmpty()
    val encoded = key?.encoded
    if (chain.isEmpty() || encoded == null) return Pkcs12Read.NoKey
    return Pkcs12Read.Found(chain.map { it.encoded }, encoded)
}
