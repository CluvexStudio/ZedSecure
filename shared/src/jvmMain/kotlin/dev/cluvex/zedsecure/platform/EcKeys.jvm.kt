package dev.cluvex.zedsecure.platform

import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec

private val random by lazy { SecureRandom() }

internal actual fun generateP256KeyPair(): EcKeyPair {
    val keys = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"), random)
    }.generateKeyPair()
    return EcKeyPair(keys.public.encoded, keys.private.encoded)
}

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }
