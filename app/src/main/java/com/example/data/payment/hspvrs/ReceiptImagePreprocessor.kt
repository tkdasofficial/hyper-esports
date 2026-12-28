package com.example.data.payment.hspvrs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TextRegionBox(
    val top: Int,
    val bottom: Int,
    val left: Int,
    val right: Int
)

data class PreprocessedReceiptResult(
    val bitmap: Bitmap,
    val originalWidth: Int,
    val originalHeight: Int,
    val processedWidth: Int,
    val processedHeight: Int,
    val appliedRotationDegrees: Float,
    val estimatedSkewDegrees: Float,
    val otsuThreshold: Int,
    val textRegions: List<TextRegionBox>,
    val blurScore: Double,
    val executedStages: List<String>
)

/**
 * Pure on-device 9-stage image preprocessing pipeline prior to text recognition.
 * Zero network transmission occurs during preprocessing.
 *
 * Stages implemented:
 *   1. Image decoding (sample-bounded against OOM)
 *   2. EXIF orientation correction
 *   3. Image resizing (capped edge length)
 *   4. Grayscale conversion
 *   5. Contrast enhancement (percentile histogram stretch)
 *   6. Noise reduction (3x3 box smoothing)
 *   7. Otsu global thresholding (binarization mask)
 *   8. Small-angle skew estimation & correction
 *   9. Horizontal/vertical projection text-region detection
 */
object ReceiptImagePreprocessor {

    const val MAX_EDGE_PX = 1600
    private const val SKEW_SAMPLE_MAX_EDGE = 320

    /**
     * Decodes a receipt image upright with EXIF orientation correction while preserving crisp RGB
     * typography (no grayscale conversion or 3x3 blur) for primary ML Kit Latin recognition.
     */
    fun decodeOrientedCrispFile(localFilePath: String, maxEdge: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(localFilePath, bounds) }.getOrNull()
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        var decoded: Bitmap? = null
        while (sampleSize <= 16 && decoded == null) {
            decoded = try {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(localFilePath, opts)
            } catch (_: OutOfMemoryError) {
                sampleSize *= 2
                null
            }
        }
        val base = decoded ?: return null
        val exifDegrees = readExifRotationDegrees(localFilePath)
        val exifFlip = readExifFlipHorizontal(localFilePath)
        val oriented = if (exifDegrees != 0f || exifFlip) {
            transformBitmap(base, exifDegrees, exifFlip)
        } else base
        val resized = resizeToMaxEdge(oriented, maxEdge)
        if (oriented !== base && oriented !== resized) base.recycle()
        if (resized !== oriented && oriented !== base) oriented.recycle()
        return resized
    }

    fun preprocessFile(localFilePath: String): PreprocessedReceiptResult? {
        val executed = mutableListOf<String>()

        // Stage 1: Sample-bounded decoding
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(localFilePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var current = BitmapFactory.decodeFile(localFilePath, decodeOpts) ?: return null
        executed.add("decode")

        // Stage 2: EXIF orientation correction
        val exifDegrees = readExifRotationDegrees(localFilePath)
        val exifFlip = readExifFlipHorizontal(localFilePath)
        if (exifDegrees != 0f || exifFlip) {
            current = transformBitmap(current, exifDegrees, exifFlip)
        }
        executed.add("orientation_correction")

        // Stage 3: Resize to crisp OCR-friendly bounds
        current = resizeToMaxEdge(current, MAX_EDGE_PX)
        executed.add("resize")

        return preprocessBitmap(
            source = current,
            appliedRotationDegrees = exifDegrees,
            originalWidth = bounds.outWidth,
            originalHeight = bounds.outHeight,
            initialStages = executed
        )
    }

    fun preprocessBitmap(
        source: Bitmap,
        appliedRotationDegrees: Float = 0f,
        originalWidth: Int = source.width,
        originalHeight: Int = source.height,
        initialStages: List<String> = listOf("decode", "orientation_correction", "resize")
    ): PreprocessedReceiptResult {
        val executed = initialStages.toMutableList()
        val resized = resizeToMaxEdge(source, MAX_EDGE_PX)
        val w = resized.width
        val h = resized.height
        val pixels = IntArray(w * h)
        resized.getPixels(pixels, 0, w, 0, 0, w, h)

        // Stage 4: Grayscale luminance conversion
        val gray = IntArray(w * h) { i ->
            val p = pixels[i]
            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)
            (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255)
        }
        executed.add("grayscale")

        // Stage 5: Contrast enhancement (2%–98% histogram stretch)
        val stretched = stretchContrast(gray)
        executed.add("contrast_enhancement")

        // Stage 6: Noise reduction (3x3 smoothing filter)
        val denoised = smoothBox3x3(stretched, w, h)
        executed.add("noise_reduction")

        // Quality metric: Laplacian-like edge energy (low score indicates blur)
        val blurScore = estimateSharpnessScore(denoised, w, h)

        // Stage 7: Otsu thresholding (skip binarization on flat uniform images with no contrast)
        val hasMeaningfulContrast = hasContrastSpan(denoised, minSpan = 12)
        val threshold = if (hasMeaningfulContrast) computeOtsuThreshold(denoised) else 0
        val binary = if (hasMeaningfulContrast) {
            IntArray(w * h) { i -> if (denoised[i] < threshold) 1 else 0 } // 1 = dark ink
        } else {
            IntArray(w * h) // uniform image: zero ink pixels
        }
        executed.add("thresholding")

        // Stage 8: Skew estimation & correction (bounded small angles)
        val skew = if (hasMeaningfulContrast) estimateSkewAngle(binary, w, h) else 0f
        var enhancedBitmap = buildEnhancedBitmap(denoised, w, h)
        if (abs(skew) >= 1.5f) {
            enhancedBitmap = transformBitmap(enhancedBitmap, -skew, flipHorizontal = false)
        }
        executed.add("skew_correction")

        // Stage 9: Text-region detection via horizontal/vertical ink projections
        val regions = detectTextRegions(binary, w, h)
        executed.add("text_region_detection")

        return PreprocessedReceiptResult(
            bitmap = enhancedBitmap,
            originalWidth = originalWidth,
            originalHeight = originalHeight,
            processedWidth = enhancedBitmap.width,
            processedHeight = enhancedBitmap.height,
            appliedRotationDegrees = appliedRotationDegrees,
            estimatedSkewDegrees = skew,
            otsuThreshold = threshold,
            textRegions = regions,
            blurScore = blurScore,
            executedStages = executed
        )
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        while ((width / sample) > maxEdge * 2 || (height / sample) > maxEdge * 2) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    internal fun stretchContrast(gray: IntArray): IntArray {
        if (gray.isEmpty()) return gray
        val hist = IntArray(256)
        gray.forEach { hist[it.coerceIn(0, 255)]++ }
        val total = gray.size
        val lowTarget = (total * 0.02).toInt()
        val highTarget = (total * 0.98).toInt()
        var cum = 0
        var lowVal = 0
        var highVal = 255
        var foundLow = false
        for (i in 0..255) {
            cum += hist[i]
            if (!foundLow && cum >= lowTarget) {
                lowVal = i
                foundLow = true
            }
            if (cum >= highTarget) {
                highVal = i
                break
            }
        }
        val span = (highVal - lowVal).coerceAtLeast(1)
        if (span < 12 || span >= 240) return gray
        return IntArray(gray.size) { i ->
            (((gray[i] - lowVal) * 255) / span).coerceIn(0, 255)
        }
    }

    private fun hasContrastSpan(gray: IntArray, minSpan: Int): Boolean {
        if (gray.isEmpty()) return false
        var lo = 255
        var hi = 0
        for (v in gray) {
            if (v < lo) lo = v
            if (v > hi) hi = v
            if (hi - lo >= minSpan) return true
        }
        return false
    }

    internal fun smoothBox3x3(src: IntArray, w: Int, h: Int): IntArray {
        if (w < 3 || h < 3) return src.copyOf()
        val out = src.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val sum = src[row - w + x - 1] + src[row - w + x] + src[row - w + x + 1] +
                    src[row + x - 1] + src[row + x] + src[row + x + 1] +
                    src[row + w + x - 1] + src[row + w + x] + src[row + w + x + 1]
                out[row + x] = sum / 9
            }
        }
        return out
    }

    internal fun computeOtsuThreshold(gray: IntArray): Int {
        if (gray.isEmpty()) return 128
        val hist = IntArray(256)
        gray.forEach { hist[it.coerceIn(0, 255)]++ }
        val total = gray.size.toDouble()
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i]
        var sumB = 0.0
        var wB = 0.0
        var maxVar = -1.0
        var threshold = 128
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF)
            if (between > maxVar) {
                maxVar = between
                threshold = t
            }
        }
        return threshold
    }

    internal fun estimateSharpnessScore(gray: IntArray, w: Int, h: Int): Double {
        if (w < 3 || h < 3) return 0.0
        var sum = 0.0
        var count = 0
        val step = max(1, min(w, h) / 180)
        var y = 1
        while (y < h - 1) {
            var x = 1
            while (x < w - 1) {
                val c = gray[y * w + x]
                val lap = abs(4 * c - gray[(y - 1) * w + x] - gray[(y + 1) * w + x] - gray[y * w + x - 1] - gray[y * w + x + 1])
                sum += lap
                count++
                x += step
            }
            y += step
        }
        return if (count == 0) 0.0 else sum / count
    }

    internal fun estimateSkewAngle(binary: IntArray, w: Int, h: Int): Float {
        // Subsample for fast angle variance sweep on low-end devices
        val step = max(1, max(w, h) / SKEW_SAMPLE_MAX_EDGE)
        val sw = (w / step).coerceAtLeast(1)
        val sh = (h / step).coerceAtLeast(1)
        val angles = listOf(0f, -2f, 2f, -4f, 4f, -6f, 6f)
        var bestAngle = 0f
        var bestVariance = -1.0
        val cx = sw / 2.0
        val cy = sh / 2.0

        for (deg in angles) {
            val rad = Math.toRadians(deg.toDouble())
            val sin = Math.sin(rad)
            val cos = Math.cos(rad)
            val proj = IntArray(sh)
            for (sy in 0 until sh) {
                val y = (sy * step).coerceAtMost(h - 1)
                for (sx in 0 until sw) {
                    val x = (sx * step).coerceAtMost(w - 1)
                    if (binary[y * w + x] == 1) {
                        val ry = ((sx - cx) * sin + (sy - cy) * cos + cy).roundToInt()
                        if (ry in 0 until sh) proj[ry]++
                    }
                }
            }
            val mean = proj.average()
            var variance = 0.0
            for (v in proj) {
                val d = v - mean
                variance += d * d
            }
            if (deg == 0f) {
                bestVariance = variance
                bestAngle = 0f
            } else if (variance > bestVariance * 1.03) {
                bestVariance = variance
                bestAngle = deg
            }
        }
        return bestAngle
    }

    internal fun detectTextRegions(binary: IntArray, w: Int, h: Int): List<TextRegionBox> {
        if (w <= 0 || h <= 0) return emptyList()
        val rowCounts = IntArray(h)
        for (y in 0 until h) {
            var count = 0
            val base = y * w
            for (x in 0 until w) {
                if (binary[base + x] == 1) count++
            }
            rowCounts[y] = count
        }
        val minInk = max(2, (w * 0.015).toInt())
        val regions = mutableListOf<TextRegionBox>()
        var inBand = false
        var startY = 0
        for (y in 0 until h) {
            if (rowCounts[y] >= minInk && !inBand) {
                inBand = true
                startY = y
            } else if (rowCounts[y] < minInk && inBand) {
                inBand = false
                if (y - startY >= 6) {
                    regions.add(tightHorizontalBox(binary, w, startY, y - 1))
                }
            }
        }
        if (inBand && h - startY >= 6) {
            regions.add(tightHorizontalBox(binary, w, startY, h - 1))
        }
        return regions.take(64)
    }

    private fun tightHorizontalBox(binary: IntArray, w: Int, top: Int, bottom: Int): TextRegionBox {
        var left = w - 1
        var right = 0
        for (y in top..bottom) {
            val base = y * w
            for (x in 0 until w) {
                if (binary[base + x] == 1) {
                    if (x < left) left = x
                    if (x > right) right = x
                }
            }
        }
        return if (left <= right) TextRegionBox(top, bottom, left, right)
        else TextRegionBox(top, bottom, 0, w - 1)
    }

    private fun buildEnhancedBitmap(gray: IntArray, w: Int, h: Int): Bitmap {
        val pixels = IntArray(w * h) { i ->
            val v = gray[i].coerceIn(0, 255)
            Color.rgb(v, v, v)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun resizeToMaxEdge(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / maxSide.toFloat()
        val nw = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val nh = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
    }

    private fun transformBitmap(bitmap: Bitmap, degrees: Float, flipHorizontal: Boolean): Bitmap {
        val matrix = Matrix().apply {
            if (flipHorizontal) postScale(-1f, 1f)
            if (degrees != 0f) postRotate(degrees)
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun readExifRotationDegrees(path: String): Float = runCatching {
        when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90f
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)

    private fun readExifFlipHorizontal(path: String): Boolean = runCatching {
        when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifInterface.ORIENTATION_FLIP_VERTICAL,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE -> true
            else -> false
        }
    }.getOrDefault(false)
}
