@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

internal fun CFDataRef.toByteArray(): ByteArray {
    val size = CFDataGetLength(this).toInt()
    if (size <= 0) return ByteArray(0)
    val pointer = CFDataGetBytePtr(this) ?: return ByteArray(0)
    return pointer.reinterpret<kotlinx.cinterop.ByteVar>().readBytes(size)
}
