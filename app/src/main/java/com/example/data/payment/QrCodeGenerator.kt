package com.example.data.payment

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates real, scannable square 1:1 QR code bitmaps using ZXing core with an explicit
 * quiet zone for reliable scanning across BHIM, Google Pay, PhonePe, Paytm, and camera scanners.
 */
object QrCodeGenerator {

    private fun encodeHints(): Map<EncodeHintType, Any> = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 2
    )

    suspend fun generateQrBitmap(
        payload: String,
        sizePx: Int = 640
    ): Bitmap? = withContext(Dispatchers.Default) {
        if (payload.isBlank() || sizePx < 128) return@withContext null
        runCatching {
            val matrix = encodeBitMatrix(payload, sizePx) ?: return@withContext null
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        }.getOrNull()
    }

    /** Encodes a payload into a ZXing BitMatrix for rendering and JVM verification. */
    fun encodeBitMatrix(payload: String, size: Int = 256): BitMatrix? {
        if (payload.isBlank() || size < 64) return null
        return runCatching {
            QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, encodeHints())
        }.getOrNull()
    }

    /** Pure matrix dimension helper for fast JVM unit tests without requiring Android Canvas. */
    fun encodeMatrix(payload: String, size: Int = 256): Pair<Int, Int>? {
        val matrix = encodeBitMatrix(payload, size) ?: return null
        return matrix.width to matrix.height
    }

    /** Decodes a ZXing BitMatrix back into its exact string payload for round-trip verification. */
    fun decodeBitMatrix(matrix: BitMatrix): String? {
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return decodePixels(pixels, width, height)
    }

    /** Decodes ARGB pixel data into its exact QR string payload via ZXing QRCodeReader. */
    fun decodePixels(pixels: IntArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || pixels.size != width * height) return null
        return runCatching {
            val source = RGBLuminanceSource(width, height, pixels)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            QRCodeReader().decode(bitmap).text
        }.getOrNull()
    }

    /**
     * Saves the order's UPI QR code bitmap to the user's Pictures/Hyper eSports folder using
     * zero-permission MediaStore (API 29+) or app-specific external Pictures fallback.
     */
    suspend fun saveQrToGallery(
        context: android.content.Context,
        bitmap: Bitmap,
        orderCode: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val safeCode = orderCode.replace(Regex("[^A-Za-z0-9\\-_]"), "").ifBlank { "ORDER" }
        val fileName = "HyperEsports_QR_${safeCode}_${System.currentTimeMillis() / 1000L}.png"
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_PICTURES + "/Hyper eSports"
                    )
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Unable to create gallery entry for QR code.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            error("Failed to encode QR image.")
                        }
                    } ?: error("Unable to open gallery output stream.")
                    values.clear()
                    values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (err: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw err
                }
                "Pictures/Hyper eSports/$fileName"
            } else {
                val baseDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)
                    ?: context.filesDir
                val dir = java.io.File(baseDir, "Hyper eSports").apply { mkdirs() }
                val outFile = java.io.File(dir, fileName)
                outFile.outputStream().use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        error("Failed to encode QR image.")
                    }
                }
                outFile.absolutePath
            }
        }
    }
}
