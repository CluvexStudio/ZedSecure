@file:OptIn(ExperimentalForeignApi::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Security.SecKeyCopyExternalRepresentation
import platform.Security.SecKeyCopyPublicKey
import platform.Security.SecKeyCreateRandomKey
import platform.Security.kSecAttrKeySizeInBits
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeECSECPrimeRandom

internal actual fun generateP256KeyPair(): EcKeyPair = memScoped {
    val attributes = CFDictionaryCreateMutable(null, 2, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        ?: error("could not prepare the key request")
    val size = alloc<IntVar>().apply { value = 256 }
    val bits = CFNumberCreate(null, kCFNumberIntType, size.ptr)
    try {
        CFDictionarySetValue(attributes, kSecAttrKeyType, kSecAttrKeyTypeECSECPrimeRandom)
        CFDictionarySetValue(attributes, kSecAttrKeySizeInBits, bits)
        val privateKey = SecKeyCreateRandomKey(attributes, null) ?: error("the system refused to make a P-256 key")
        try {
            val publicKey = SecKeyCopyPublicKey(privateKey) ?: error("the P-256 key has no public half")
            try {
                val privateRaw = SecKeyCopyExternalRepresentation(privateKey, null)
                    ?.let { it.toByteArray().also { _ -> CFRelease(it) } } ?: error("the P-256 key could not be exported")
                val publicRaw = SecKeyCopyExternalRepresentation(publicKey, null)
                    ?.let { it.toByteArray().also { _ -> CFRelease(it) } } ?: error("the P-256 public key could not be exported")
                EcKeyPair(
                    publicDer = Der.ecSpki(publicRaw) ?: error("unexpected P-256 public key"),
                    privateDer = Der.ecPkcs8(privateRaw) ?: error("unexpected P-256 private key"),
                )
            } finally {
                CFRelease(publicKey)
            }
        } finally {
            CFRelease(privateKey)
        }
    } finally {
        bits?.let { CFRelease(it) }
        CFRelease(attributes)
    }
}
