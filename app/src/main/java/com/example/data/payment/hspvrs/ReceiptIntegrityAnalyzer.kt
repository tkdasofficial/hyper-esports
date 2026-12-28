package com.example.data.payment.hspvrs

import android.graphics.BitmapFactory
import android.media.ExifInterface
import java.io.File
import java.util.Locale

/**
 * Performs preliminary structural & metadata integrity checks on submitted receipt files.
 *
 * Security & fairness invariant:
 * - Missing EXIF metadata is normal for Android screenshots and app-exported receipts;
 *   NEVER flags or rejects a receipt solely because EXIF is absent.
 * - Flags suspicious editing-tool signatures (Photoshop, Snapseed, Canva, PicsArt, GIMP, etc.),
 *   abnormal dimensions, or duplicate SHA-256 hashes.
 */
object ReceiptIntegrityAnalyzer {

    private val EDITING_SOFTWARE_TOKENS = listOf(
        "photoshop", "snapseed", "canva", "picsart", "gimp", "pixellab",
        "lightroom", "facetune", "inshot", "polish", "fotor", "figma",
        "illustrator", "paint.net", "editor"
    )

    fun analyze(
        localFilePath: String?,
        mimeType: String?,
        sha256Hex: String?,
        knownDuplicateHashes: Set<String> = emptySet(),
        extracted: ExtractedReceiptData? = null
    ): IntegrityAnalysisResult {
        val findings = mutableListOf<String>()
        val isDuplicate = !sha256Hex.isNullOrBlank() &&
            knownDuplicateHashes.any { it.equals(sha256Hex, ignoreCase = true) }

        if (isDuplicate) {
            findings.add("Exact receipt file hash matches a previous submission.")
        }

        if (localFilePath.isNullOrBlank()) {
            return IntegrityAnalysisResult(
                state = if (isDuplicate) ReceiptIntegrityState.DUPLICATE_EVIDENCE else ReceiptIntegrityState.INTEGRITY_UNCERTAIN,
                isDuplicateHash = isDuplicate,
                findings = findings + if (extracted?.rawText != null) "Text-only receipt payload; image integrity not applicable." else "No file provided."
            )
        }

        val file = File(localFilePath)
        if (!file.exists() || !file.canRead()) {
            return IntegrityAnalysisResult(
                state = ReceiptIntegrityState.STRUCTURE_INCONSISTENT,
                isDuplicateHash = isDuplicate,
                findings = findings + "File unavailable for integrity inspection."
            )
        }

        var width: Int? = null
        var height: Int? = null
        var exifSoftware: String? = null
        var exifDateTime: String? = null
        var suspiciousEditor = false

        if (mimeType?.startsWith("image/", ignoreCase = true) == true) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(localFilePath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    width = opts.outWidth
                    height = opts.outHeight
                }
            }

            if (width == null || height == null) {
                findings.add("Image dimensions could not be decoded cleanly.")
            } else {
                val minSide = minOf(width, height)
                val maxSide = maxOf(width, height)
                if (minSide < 200) {
                    findings.add("Very low image resolution (${width}x${height}).")
                }
                if (maxSide.toFloat() / minSide.toFloat() > 5.0f) {
                    findings.add("Unusual image aspect ratio (${width}x${height}).")
                }
            }

            if (mimeType.equals("image/jpeg", ignoreCase = true) || mimeType.equals("image/jpg", ignoreCase = true)) {
                runCatching {
                    val exif = ExifInterface(localFilePath)
                    exifSoftware = exif.getAttribute(ExifInterface.TAG_SOFTWARE)?.trim()?.takeIf { it.isNotEmpty() }
                    exifDateTime = exif.getAttribute(ExifInterface.TAG_DATETIME)?.trim()?.takeIf { it.isNotEmpty() }
                }
                val swLower = exifSoftware?.lowercase(Locale.US).orEmpty()
                if (swLower.isNotEmpty() && EDITING_SOFTWARE_TOKENS.any { it in swLower }) {
                    suspiciousEditor = true
                    findings.add("Image metadata references editing software ($exifSoftware).")
                }
            }
        }

        val state = when {
            isDuplicate -> ReceiptIntegrityState.DUPLICATE_EVIDENCE
            suspiciousEditor -> ReceiptIntegrityState.POTENTIAL_MODIFICATION
            mimeType?.startsWith("image/", ignoreCase = true) == true && (width == null || height == null) ->
                ReceiptIntegrityState.STRUCTURE_INCONSISTENT
            findings.any { it.startsWith("Unusual image aspect ratio") } ->
                ReceiptIntegrityState.STRUCTURE_INCONSISTENT
            extracted != null && extracted.paymentStatus.value == ReceiptPaymentStatus.SUCCESS &&
                extracted.amount.status != FieldStatus.PRESENT &&
                extracted.bestReference == null &&
                extracted.ocrEngine != "ocr_engine_not_bundled" ->
                ReceiptIntegrityState.STRUCTURE_INCONSISTENT
            extracted?.ocrEngine == "ocr_engine_not_bundled" ->
                ReceiptIntegrityState.INTEGRITY_UNCERTAIN
            else -> ReceiptIntegrityState.INTEGRITY_NORMAL
        }

        return IntegrityAnalysisResult(
            state = state,
            imageWidth = width,
            imageHeight = height,
            exifSoftware = exifSoftware,
            exifDateTime = exifDateTime,
            isDuplicateHash = isDuplicate,
            findings = findings
        )
    }
}
