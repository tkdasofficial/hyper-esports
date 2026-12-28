package com.example.data.payment

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class ImageCompressionMetadata(
    val originalSizeBytes: Long,
    val compressedSizeBytes: Int,
    val originalWidth: Int,
    val originalHeight: Int,
    val compressedWidth: Int,
    val compressedHeight: Int,
    val outputMimeType: String,
    val jpegQualityUsed: Int?,
    val rotationDegreesApplied: Int,
    val skippedAggressiveCompression: Boolean
)

sealed interface ImageCompressionResult {
    data class Success(
        val outputFile: File,
        val metadata: ImageCompressionMetadata
    ) : ImageCompressionResult

    data class Failed(val reason: String) : ImageCompressionResult
}

data class CompressionPolicy(
    val targetMaxBytes: Int = 900 * 1024,          // 900 KB ideal ceiling for receipts
    val hardMaxBytes: Int = 4 * 1024 * 1024,       // 4 MB hard ceiling (< 5 MB backend limit)
    val smallFileSkipBytes: Int = 450 * 1024,      // Avoid degrading already-small screenshots
    val maxLongSidePx: Int = 1920,                 // Preserves fine UTR & timestamp typography
    val fallbackLongSides: List<Int> = listOf(1920, 1600, 1280, 1080),
    val minReadableQuality: Int = 72,              // Floor that keeps small digits sharp
    val initialQuality: Int = 88
)

data class CompressionPlan(
    val shouldSkipRecompression: Boolean,
    val targetMaxLongSidePx: Int,
    val initialSampleSize: Int,
    val qualitySteps: List<Int>
)

/**
 * Smart adaptive receipt image compressor built strictly on native Android APIs.
 *
 * Design goals:
 * - Preserves text readability for 12-digit UTRs, decimal amounts, UPI IDs, and timestamps.
 * - Handles EXIF orientation properly so rotated camera/shared receipts decode upright.
 * - Protects against OOM with `inJustDecodeBounds`, `inSampleSize`, and retry backoff.
 * - Skips aggressive recompression for already-small, appropriately-sized screenshots.
 * - Converts oversized PNG/WebP/JPEG images to optimized JPEG while respecting a readable
 *   quality floor (`minReadableQuality`).
 * - Leaves PDFs and unsupported/corrupted files cleanly handled without crashing.
 */
object ReceiptImageCompressor {

    val DEFAULT_POLICY = CompressionPolicy()

    /** Pure-Kotlin planner so sizing/skip decisions are exhaustively unit-testable. */
    fun plan(
        originalWidth: Int,
        originalHeight: Int,
        originalSizeBytes: Long,
        mimeType: String,
        rotationDegrees: Int = 0,
        policy: CompressionPolicy = DEFAULT_POLICY
    ): CompressionPlan {
        val longSide = max(originalWidth, originalHeight).coerceAtLeast(1)
        val alreadyOptimizedMime = mimeType.equals("image/jpeg", ignoreCase = true) ||
            mimeType.equals("image/png", ignoreCase = true) ||
            mimeType.equals("image/webp", ignoreCase = true)
        val skip = alreadyOptimizedMime &&
            rotationDegrees == 0 &&
            originalSizeBytes in 1L..policy.smallFileSkipBytes.toLong() &&
            longSide <= policy.maxLongSidePx

        val sample = computeInSampleSize(originalWidth, originalHeight, policy.maxLongSidePx * 2)
        val qualities = buildList {
            var q = policy.initialQuality
            while (q >= policy.minReadableQuality) {
                add(q)
                q -= 6
            }
            if (lastOrNull() != policy.minReadableQuality) {
                add(policy.minReadableQuality)
            }
        }
        return CompressionPlan(
            shouldSkipRecompression = skip,
            targetMaxLongSidePx = policy.maxLongSidePx,
            initialSampleSize = sample,
            qualitySteps = qualities
        )
    }

    fun computeInSampleSize(width: Int, height: Int, maxTargetSide: Int): Int {
        var inSampleSize = 1
        val longSide = max(width, height)
        if (longSide <= maxTargetSide) return 1
        while (longSide / (inSampleSize * 2) >= maxTargetSide && inSampleSize < 16) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    fun compress(
        sourceFile: File,
        sourceMimeType: String,
        outputDir: File,
        outputBaseName: String = sourceFile.nameWithoutExtension + "_compressed",
        policy: CompressionPolicy = DEFAULT_POLICY
    ): ImageCompressionResult {
        if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) {
            return ImageCompressionResult.Failed("Source receipt image is missing or empty.")
        }
        if (sourceMimeType.equals("application/pdf", ignoreCase = true)) {
            return ImageCompressionResult.Success(
                outputFile = sourceFile,
                metadata = ImageCompressionMetadata(
                    originalSizeBytes = sourceFile.length(),
                    compressedSizeBytes = sourceFile.length().toInt(),
                    originalWidth = 0,
                    originalHeight = 0,
                    compressedWidth = 0,
                    compressedHeight = 0,
                    outputMimeType = "application/pdf",
                    jpegQualityUsed = null,
                    rotationDegreesApplied = 0,
                    skippedAggressiveCompression = true
                )
            )
        }
        if (!sourceMimeType.startsWith("image/", ignoreCase = true)) {
            return ImageCompressionResult.Failed("Unsupported image format for compression.")
        }

        val headerBytes = runCatching {
            sourceFile.inputStream().use { input ->
                val buf = ByteArray(16)
                val read = input.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
        val detectedHeaderMime = PaymentEvidenceStorage.sniffMimeType(headerBytes)
        if (detectedHeaderMime == null || !detectedHeaderMime.startsWith("image/")) {
            return ImageCompressionResult.Failed("The selected image appears corrupted or unsupported.")
        }

        val originalSize = sourceFile.length()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(sourceFile.absolutePath, bounds) }.getOrNull()
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) {
            return ImageCompressionResult.Failed("The selected image appears corrupted or unreadable.")
        }

        val exifInfo = readExifTransform(sourceFile.absolutePath, sourceMimeType)
        val compressionPlan = plan(
            originalWidth = rawW,
            originalHeight = rawH,
            originalSizeBytes = originalSize,
            mimeType = sourceMimeType,
            rotationDegrees = exifInfo.rotationDegrees,
            policy = policy
        )

        // Small, crisp, upright screenshots need zero lossy recompression.
        if (compressionPlan.shouldSkipRecompression) {
            return ImageCompressionResult.Success(
                outputFile = sourceFile,
                metadata = ImageCompressionMetadata(
                    originalSizeBytes = originalSize,
                    compressedSizeBytes = originalSize.toInt(),
                    originalWidth = rawW,
                    originalHeight = rawH,
                    compressedWidth = rawW,
                    compressedHeight = rawH,
                    outputMimeType = sourceMimeType.lowercase(Locale.US),
                    jpegQualityUsed = null,
                    rotationDegreesApplied = 0,
                    skippedAggressiveCompression = true
                )
            )
        }

        var decoded = decodeWithOomBackoff(sourceFile.absolutePath, compressionPlan.initialSampleSize)
            ?: return ImageCompressionResult.Failed("Unable to decode receipt image safely.")

        val oriented = try {
            applyExifTransform(decoded, exifInfo)
        } catch (_: OutOfMemoryError) {
            decoded
        }
        if (oriented !== decoded) {
            decoded.recycle()
            decoded = oriented
        }

        // Flatten transparency onto white background so JPEG receipts stay clean and legible.
        val opaque = if (decoded.hasAlpha()) {
            flattenOntoWhite(decoded).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        return try {
            val best = encodeAdaptively(opaque, policy, compressionPlan.qualitySteps)
                ?: return ImageCompressionResult.Failed("Failed to optimize receipt image.")

            // Only keep recompressed JPEG if it is smaller, rotated, or source was oversized / non-JPEG.
            val mustUseCompressed = exifInfo.rotationDegrees != 0 ||
                originalSize > policy.hardMaxBytes ||
                max(rawW, rawH) > policy.maxLongSidePx ||
                (!sourceMimeType.equals("image/jpeg", ignoreCase = true) && best.bytes.size < originalSize)

            if (!mustUseCompressed && best.bytes.size >= originalSize && originalSize <= policy.hardMaxBytes) {
                return ImageCompressionResult.Success(
                    outputFile = sourceFile,
                    metadata = ImageCompressionMetadata(
                        originalSizeBytes = originalSize,
                        compressedSizeBytes = originalSize.toInt(),
                        originalWidth = rawW,
                        originalHeight = rawH,
                        compressedWidth = rawW,
                        compressedHeight = rawH,
                        outputMimeType = sourceMimeType.lowercase(Locale.US),
                        jpegQualityUsed = null,
                        rotationDegreesApplied = 0,
                        skippedAggressiveCompression = true
                    )
                )
            }

            if (best.bytes.size > policy.hardMaxBytes) {
                return ImageCompressionResult.Failed("Receipt image is still too large after optimization. Please select a clearer cropped screenshot.")
            }

            outputDir.mkdirs()
            val outFile = File(outputDir, "$outputBaseName.jpg")
            outFile.writeBytes(best.bytes)

            ImageCompressionResult.Success(
                outputFile = outFile,
                metadata = ImageCompressionMetadata(
                    originalSizeBytes = originalSize,
                    compressedSizeBytes = best.bytes.size,
                    originalWidth = rawW,
                    originalHeight = rawH,
                    compressedWidth = best.width,
                    compressedHeight = best.height,
                    outputMimeType = "image/jpeg",
                    jpegQualityUsed = best.quality,
                    rotationDegreesApplied = exifInfo.rotationDegrees,
                    skippedAggressiveCompression = false
                )
            )
        } finally {
            if (!opaque.isRecycled) opaque.recycle()
        }
    }

    private data class EncodedCandidate(
        val bytes: ByteArray,
        val width: Int,
        val height: Int,
        val quality: Int
    )

    private fun encodeAdaptively(
        base: Bitmap,
        policy: CompressionPolicy,
        qualitySteps: List<Int>
    ): EncodedCandidate? {
        var smallestCandidate: EncodedCandidate? = null
        val longSide = max(base.width, base.height)
        val dimLadder = policy.fallbackLongSides
            .filter { it <= longSide || it == policy.fallbackLongSides.first() }
            .distinct()
            .ifEmpty { listOf(longSide) }

        for (targetLong in dimLadder) {
            val scaled = scaleDownIfNeeded(base, targetLong)
            try {
                for (quality in qualitySteps) {
                    val bytes = compressJpeg(scaled, quality) ?: continue
                    val candidate = EncodedCandidate(bytes, scaled.width, scaled.height, quality)
                    if (smallestCandidate == null || bytes.size < smallestCandidate.bytes.size) {
                        smallestCandidate = candidate
                    }
                    if (bytes.size <= policy.targetMaxBytes) {
                        return candidate
                    }
                }
            } finally {
                if (scaled !== base && !scaled.isRecycled) {
                    scaled.recycle()
                }
            }
        }
        return smallestCandidate
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxLongSide: Int): Bitmap {
        val longSide = max(bitmap.width, bitmap.height)
        if (longSide <= maxLongSide || maxLongSide <= 0) return bitmap
        val ratio = maxLongSide.toFloat() / longSide.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray? = runCatching {
        ByteArrayOutputStream().use { baos ->
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)) baos.toByteArray() else null
        }
    }.getOrNull()

    private fun decodeWithOomBackoff(path: String, initialSample: Int): Bitmap? {
        var sample = initialSample.coerceAtLeast(1)
        while (sample <= 16) {
            try {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bmp = BitmapFactory.decodeFile(path, opts)
                if (bmp != null) return bmp
                return null
            } catch (_: OutOfMemoryError) {
                sample *= 2
            }
        }
        return null
    }

    private data class ExifTransform(
        val rotationDegrees: Int,
        val flipHorizontal: Boolean,
        val flipVertical: Boolean
    )

    private fun readExifTransform(path: String, mimeType: String): ExifTransform {
        if (!mimeType.equals("image/jpeg", ignoreCase = true) &&
            !mimeType.equals("image/jpg", ignoreCase = true) &&
            !mimeType.equals("image/webp", ignoreCase = true) &&
            !mimeType.equals("image/heic", ignoreCase = true) &&
            !mimeType.equals("image/heif", ignoreCase = true)
        ) {
            return ExifTransform(0, false, false)
        }
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> ExifTransform(90, false, false)
            ExifInterface.ORIENTATION_ROTATE_180 -> ExifTransform(180, false, false)
            ExifInterface.ORIENTATION_ROTATE_270 -> ExifTransform(270, false, false)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransform(0, true, false)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifTransform(0, false, true)
            ExifInterface.ORIENTATION_TRANSPOSE -> ExifTransform(90, true, false)
            ExifInterface.ORIENTATION_TRANSVERSE -> ExifTransform(270, true, false)
            else -> ExifTransform(0, false, false)
        }
    }

    private fun applyExifTransform(bitmap: Bitmap, transform: ExifTransform): Bitmap {
        if (transform.rotationDegrees == 0 && !transform.flipHorizontal && !transform.flipVertical) {
            return bitmap
        }
        val matrix = Matrix().apply {
            if (transform.flipHorizontal) postScale(-1f, 1f)
            if (transform.flipVertical) postScale(1f, -1f)
            if (transform.rotationDegrees != 0) postRotate(transform.rotationDegrees.toFloat())
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun flattenOntoWhite(src: Bitmap): Bitmap = runCatching {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        out
    }.getOrDefault(src)
}
