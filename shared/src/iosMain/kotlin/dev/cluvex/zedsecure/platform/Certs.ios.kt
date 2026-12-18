@file:OptIn(ExperimentalForeignApi::class, ExperimentalEncodingApi::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFArrayRef
import platform.CoreFoundation.CFArrayRefVar
import platform.CoreFoundation.CFBridgingRelease
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreate
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFEqual
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Security.SecCertificateCopyData
import platform.Security.SecCertificateCopySubjectSummary
import platform.Security.SecCertificateCreateWithData
import platform.Security.SecCertificateRef
import platform.Security.SecIdentityCopyPrivateKey
import platform.Security.SecIdentityRef
import platform.Security.SecKeyCopyAttributes
import platform.Security.SecKeyCopyExternalRepresentation
import platform.Security.SecKeyRefVar
import platform.Security.SecPKCS12Import
import platform.Security.errSecSuccess
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeRSA
import platform.Security.kSecImportExportPassphrase
import platform.Security.kSecImportItemCertChain
import platform.Security.kSecImportItemIdentity
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal fun ByteArray.toCFData(): CFDataRef? =
    if (isEmpty()) {
        CFDataCreate(null, null, 0)
    } else {
        usePinned { CFDataCreate(null, it.addressOf(0).reinterpret(), size.toLong()) }
    }

private fun pemCertificate(source: ByteArray): ByteArray? {
    val text = source.decodeToString()
    val begin = text.indexOf(PEM_BEGIN)
    if (begin < 0) return null
    val end = text.indexOf(PEM_END, begin)
    if (end < 0) return null
    val body = text.substring(begin + PEM_BEGIN.length, end).filterNot { it.isWhitespace() }
    return runCatching { Base64.Default.decode(body) }.getOrNull()
}

private fun <T> withCertificate(der: ByteArray, use: (SecCertificateRef) -> T): T? {
    val data = der.toCFData() ?: return null
    try {
        val certificate = SecCertificateCreateWithData(null, data) ?: return null
        try {
            return use(certificate)
        } finally {
            CFRelease(certificate)
        }
    } finally {
        CFRelease(data)
    }
}

private fun derOf(certificate: SecCertificateRef): ByteArray? {
    val data = SecCertificateCopyData(certificate) ?: return null
    try {
        return data.toByteArray()
    } finally {
        CFRelease(data)
    }
}

internal actual fun x509Der(source: ByteArray): ByteArray? {
    val der = pemCertificate(source) ?: source
    return withCertificate(der) { derOf(it) }
}

internal actual fun x509Label(der: ByteArray): String? = withCertificate(der) { certificate ->
    SecCertificateCopySubjectSummary(certificate)?.let { CFBridgingRelease(it) as? String }
}

internal actual fun readPkcs12(bytes: ByteArray, password: String): Pkcs12Read = memScoped {
    val data = bytes.toCFData() ?: return@memScoped Pkcs12Read.WrongPassword
    val secret = CFStringCreateWithCString(null, password, kCFStringEncodingUTF8)
    val keys = allocArrayOf(kSecImportExportPassphrase)
    val values = allocArrayOf(secret)
    val options = CFDictionaryCreate(
        null,
        keys.reinterpret<COpaquePointerVar>(),
        values.reinterpret<COpaquePointerVar>(),
        1,
        kCFTypeDictionaryKeyCallBacks.ptr,
        kCFTypeDictionaryValueCallBacks.ptr,
    )
    val items = alloc<CFArrayRefVar>()
    try {
        val status = SecPKCS12Import(data, options, items.ptr)
        val list = items.value
        if (status != errSecSuccess || list == null) return@memScoped Pkcs12Read.WrongPassword
        try {
            if (CFArrayGetCount(list) < 1L) return@memScoped Pkcs12Read.NoKey
            val first: CFDictionaryRef = CFArrayGetValueAtIndex(list, 0)?.reinterpret()
                ?: return@memScoped Pkcs12Read.NoKey
            val identity: SecIdentityRef =
                CFDictionaryGetValue(first, kSecImportItemIdentity)?.reinterpret()
                    ?: return@memScoped Pkcs12Read.NoKey
            val chainArray: CFArrayRef? = CFDictionaryGetValue(first, kSecImportItemCertChain)?.reinterpret()
            val chain = buildList {
                if (chainArray != null) {
                    for (i in 0 until CFArrayGetCount(chainArray)) {
                        val certificate: SecCertificateRef = CFArrayGetValueAtIndex(chainArray, i)?.reinterpret() ?: continue
                        derOf(certificate)?.let(::add)
                    }
                }
            }
            val keyVar = alloc<SecKeyRefVar>()
            if (SecIdentityCopyPrivateKey(identity, keyVar.ptr) != errSecSuccess) return@memScoped Pkcs12Read.NoKey
            val key = keyVar.value ?: return@memScoped Pkcs12Read.NoKey
            val pkcs8 = try {
                val external = SecKeyCopyExternalRepresentation(key, null)
                val raw = external?.let { it.toByteArray().also { _ -> CFRelease(it) } }
                val attributes = SecKeyCopyAttributes(key)
                val rsa = attributes?.let { attrs ->
                    val type = CFDictionaryGetValue(attrs, kSecAttrKeyType)
                    (type != null && CFEqual(type, kSecAttrKeyTypeRSA)).also { CFRelease(attrs) }
                } ?: false
                when {
                    raw == null -> null
                    rsa -> Der.rsaPkcs8(raw)
                    else -> Der.ecPkcs8(raw)
                }
            } finally {
                CFRelease(key)
            }
            if (chain.isEmpty() || pkcs8 == null) Pkcs12Read.NoKey else Pkcs12Read.Found(chain, pkcs8)
        } finally {
            CFRelease(list)
        }
    } finally {
        options?.let { CFRelease(it) }
        secret?.let { CFRelease(it) }
        CFRelease(data)
    }
}

private const val PEM_BEGIN = "-----BEGIN CERTIFICATE-----"
private const val PEM_END = "-----END CERTIFICATE-----"
