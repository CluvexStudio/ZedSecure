package dev.cluvex.zedsecure.platform

internal class EcKeyPair(val publicDer: ByteArray, val privateDer: ByteArray)

internal expect fun generateP256KeyPair(): EcKeyPair

internal expect fun secureRandomBytes(size: Int): ByteArray
