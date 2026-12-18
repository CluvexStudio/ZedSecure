@file:OptIn(ExperimentalForeignApi::class)

package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.platform.toByteArray
import dev.cluvex.zedsecure.platform.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile

internal object IosFiles {
    private val manager get() = NSFileManager.defaultManager

    val supportDir: String by lazy {
        val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
            .firstOrNull() as? String ?: NSTemporaryDirectory()
        "$base/ZedSecure".also { mkdirs(it) }
    }

    val tempDir: String get() = NSTemporaryDirectory().trimEnd('/')

    fun read(path: String): ByteArray? = NSData.dataWithContentsOfFile(path)?.toByteArray()

    fun readText(path: String): String? = read(path)?.decodeToString()

    fun write(path: String, bytes: ByteArray): Boolean {
        mkdirs(path.substringBeforeLast('/'))
        return bytes.toNSData().writeToFile(path, atomically = true)
    }

    fun writeText(path: String, text: String): Boolean = write(path, text.encodeToByteArray())

    fun delete(path: String) {
        if (exists(path)) manager.removeItemAtPath(path, null)
    }

    fun exists(path: String): Boolean = manager.fileExistsAtPath(path)

    fun mkdirs(path: String) {
        if (!exists(path)) manager.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
    }

    fun move(from: String, to: String): Boolean {
        delete(to)
        return manager.moveItemAtPath(from, toPath = to, error = null)
    }

    fun size(path: String): Long {
        val value = manager.attributesOfItemAtPath(path, null)?.get(NSFileSize) ?: return 0L
        return (value as? NSNumber)?.longLongValue ?: (value as? Number)?.toLong() ?: 0L
    }

    fun modified(path: String): Long {
        val date = manager.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate ?: return 0L
        return (date.timeIntervalSince1970 * 1000.0).toLong()
    }
}
