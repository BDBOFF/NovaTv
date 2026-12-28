package com.google.zxing.qrcode

import com.google.zxing.BarcodeFormat
import com.google.zxing.BitMatrix
import com.google.zxing.EncodeHintType
import com.google.zxing.qr

class QRCodeWriter {
    fun encode(text: String, format: BarcodeFormat, w: Int, h: Int, hints: Map<EncodeHintType, *>): BitMatrix = qr(text)
}
