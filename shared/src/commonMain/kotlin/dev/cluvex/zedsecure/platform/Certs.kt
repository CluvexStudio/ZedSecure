package dev.cluvex.zedsecure.platform

internal expect fun x509Der(source: ByteArray): ByteArray?

internal expect fun x509Label(der: ByteArray): String?

internal sealed interface Pkcs12Read {
    data object WrongPassword : Pkcs12Read

    data object NoKey : Pkcs12Read

    class Found(val chain: List<ByteArray>, val key: ByteArray) : Pkcs12Read
}

internal expect fun readPkcs12(bytes: ByteArray, password: String): Pkcs12Read
