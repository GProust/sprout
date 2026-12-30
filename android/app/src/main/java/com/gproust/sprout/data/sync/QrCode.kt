package com.gproust.sprout.data.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File

/**
 * Drawing a QR code, and finding one in a photo (ADR-0022).
 *
 * ZXing's core is arithmetic on pixels: plain Java, with no manifest, no
 * permission and nothing that opens a camera or a connection. The camera is the
 * phone's own app — see `ui/sync/InvitationQr.kt`.
 */
object QrCode {

    /** The code's modules, one cell each and without a margin; the screen draws its own. */
    fun encode(text: String): BitMatrix = QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 0,
        ),
    )

    /**
     * The text of the QR code in a photo, or null when there is none to read.
     *
     * Tried at several sizes. A camera's full resolution shows the other
     * screen's own pixels as noise, and a smaller copy blurs them away; a code
     * photographed from further off needs the larger one.
     */
    fun read(photo: File): String? {
        val bitmap = load(photo) ?: return null
        val largest = maxOf(bitmap.width, bitmap.height)
        val copies = PHOTO_SIZES.asSequence().filter { it < largest }.map { size ->
            val ratio = size.toFloat() / largest
            bitmap.scale(
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
            )
        }
        return (copies + bitmap).firstNotNullOfOrNull(::read)
    }

    internal fun read(bitmap: Bitmap): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return read(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
    }

    private fun read(source: LuminanceSource): String? =
        listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source)).firstNotNullOfOrNull {
            try {
                QRCodeReader().decode(BinaryBitmap(it), mapOf(DecodeHintType.TRY_HARDER to true)).text
            } catch (e: ReaderException) {
                null
            }
        }

    /** Halves the photo until it is under twice [MAX_PHOTO_PX], so a 50-megapixel one still fits in memory. */
    private fun load(photo: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_PHOTO_PX) sample *= 2
        return BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private const val MAX_PHOTO_PX = 1200
    private val PHOTO_SIZES = listOf(1600, 1000, 600)
}
