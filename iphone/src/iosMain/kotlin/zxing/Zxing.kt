package com.google.zxing

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceGray
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.CoreImage.CIContext
import platform.CoreImage.CIFilter
import platform.CoreImage.createCGImage
import platform.CoreImage.filterWithName
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.dataUsingEncoding
import platform.Foundation.setValue

enum class BarcodeFormat { QR_CODE }
enum class EncodeHintType { MARGIN }

class BitMatrix(val width: Int, private val px: ByteArray) {
    fun get(x: Int, y: Int): Boolean = px[y * width + x].toInt() == 0
}

/** QR code calculé par iOS (Core Image), un pixel par case. */
internal fun qr(text: String): BitMatrix {
    @Suppress("CAST_NEVER_SUCCEEDS")
    val data = (text as NSString).dataUsingEncoding(NSUTF8StringEncoding)
    val filter = CIFilter.filterWithName("CIQRCodeGenerator") ?: error("QR indisponible")
    filter.setValue(data, forKey = "inputMessage")
    val image = filter.outputImage ?: error("QR indisponible")
    val n = image.extent.useContents { size.width.toInt() }
    val cg = CIContext().createCGImage(image, fromRect = image.extent) ?: error("QR indisponible")
    val px = ByteArray(n * n)
    px.usePinned {
        val ctx = CGBitmapContextCreate(
            it.addressOf(0), n.convert(), n.convert(), 8.convert(), n.convert(),
            CGColorSpaceCreateDeviceGray(), CGImageAlphaInfo.kCGImageAlphaNone.value,
        )
        CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, n.toDouble(), n.toDouble()), cg)
    }
    return BitMatrix(n, px)
}
