@file:OptIn(ExperimentalForeignApi::class)

package dev.cluvex.zedsecure.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceGray
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreImage.CIContext
import platform.CoreImage.CIFilter
import platform.CoreImage.createCGImage
import platform.CoreImage.filterWithName
import platform.Foundation.setValue

internal actual fun encodeQr(text: String): QrMatrix? = runCatching {
    if (text.isBlank()) return null
    val filter = CIFilter.filterWithName("CIQRCodeGenerator") ?: return null
    filter.setValue(text.encodeToByteArray().toNSData(), forKey = "inputMessage")
    filter.setValue("L", forKey = "inputCorrectionLevel")
    val image = filter.outputImage ?: return null
    val extent = image.extent
    val width = extent.useContents { size.width.toInt() }
    val height = extent.useContents { size.height.toInt() }
    if (width <= 0 || height != width) return null
    val cgImage = CIContext.contextWithOptions(null).createCGImage(image, fromRect = extent) ?: return null
    val pixels = ByteArray(width * height)
    try {
        val space = CGColorSpaceCreateDeviceGray()
        try {
            pixels.usePinned { pinned ->
                val context = CGBitmapContextCreate(
                    pinned.addressOf(0),
                    width.toULong(),
                    height.toULong(),
                    8u,
                    width.toULong(),
                    space,
                    CGImageAlphaInfo.kCGImageAlphaNone.value,
                ) ?: return null
                CGContextDrawImage(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), cgImage)
                CGContextRelease(context)
            }
        } finally {
            CGColorSpaceRelease(space)
        }
    } finally {
        CGImageRelease(cgImage)
    }
    symbolOf(BooleanArray(width * height) { (pixels[it].toInt() and 0xff) < 128 }, width)
}.getOrNull()

private fun symbolOf(dark: BooleanArray, size: Int): QrMatrix? {
    var top = size
    var left = size
    var bottom = -1
    var right = -1
    for (y in 0 until size) {
        for (x in 0 until size) {
            if (dark[y * size + x]) {
                if (y < top) top = y
                if (y > bottom) bottom = y
                if (x < left) left = x
                if (x > right) right = x
            }
        }
    }
    if (bottom < top || right < left) return null
    val modules = right - left + 1
    if (bottom - top + 1 != modules) return null
    fun at(x: Int, y: Int) = dark[(top + y) * size + left + x]
    fun finderAt(x0: Int, y0: Int) = (0 until 7).all { at(x0 + it, y0) && at(x0 + it, y0 + 6) && at(x0, y0 + it) && at(x0 + 6, y0 + it) }
    val flipped = !finderAt(modules - 7, 0) && finderAt(modules - 7, modules - 7)
    val withMargin = modules + 2
    val out = BooleanArray(withMargin * withMargin)
    for (y in 0 until modules) {
        for (x in 0 until modules) {
            val sourceY = if (flipped) modules - 1 - y else y
            out[(y + 1) * withMargin + x + 1] = at(x, sourceY)
        }
    }
    return QrMatrix(withMargin, out)
}
