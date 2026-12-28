package com.example.data.payment.hspvrs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale

data class OcrOutput(
    val text: String?,
    val engineName: String,
    val status: FieldStatus,
    val note: String? = null,
    val blurScore: Double? = null,
    val executedStages: List<String> = emptyList(),
    val textRegionCount: Int = 0,
    val estimatedSkewDegrees: Float = 0f,
    val passUsed: String = "none"
)

/**
 * Pluggable offline OCR boundary for H-SPVRS receipt analysis.
 *
 * Strategy:
 * - Pass 1 (Primary): Runs Google ML Kit on the crisp EXIF-orientation-corrected RGB image
 *   (no destructive grayscale/box-blur smoothing that degrades small UTR digits on digital screenshots).
 * - Pass 2 (Adaptive Fallback): If Pass 1 fails, returns sparse text, or misses key receipt
 *   signals (amount or reference number), runs full contrast-enhanced preprocessing and picks
 *   whichever pass yields richer verified receipt fields.
 *
 * Strictly honest: never invents or fabricates receipt text, and OCR failure NEVER blocks
 * manual screenshot submission.
 */
interface ReceiptOcrProcessor {
    fun extractText(
        localFilePath: String?,
        mimeType: String?,
        sharedTextPayload: String?
    ): OcrOutput

    suspend fun extractTextAsync(
        localFilePath: String?,
        mimeType: String?,
        sharedTextPayload: String?
    ): OcrOutput = extractText(localFilePath, mimeType, sharedTextPayload)
}

class DefaultReceiptOcrProcessor(
    private val textRecognizer: TextRecognizerBackend = MlKitLatinTextRecognizerBackend()
) : ReceiptOcrProcessor {

    companion object {
        private val SUPPORTED_IMAGE_MIMES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
        const val MIN_READABLE_BLUR_SCORE = 6.0
        private const val MIN_PRIMARY_TEXT_CHARS = 35
    }

    override fun extractText(
        localFilePath: String?,
        mimeType: String?,
        sharedTextPayload: String?
    ): OcrOutput {
        // 1. Direct shared text payload (highest fidelity when provided by payment apps)
        if (!sharedTextPayload.isNullOrBlank()) {
            val normalized = ReceiptTextNormalizer.normalize(sharedTextPayload)
            return OcrOutput(
                text = normalized.ifBlank { sharedTextPayload.trim() },
                engineName = "shared_text_payload",
                status = FieldStatus.PRESENT,
                executedStages = listOf("text_normalization"),
                passUsed = "shared_text"
            )
        }

        val path = localFilePath ?: return OcrOutput(
            text = null,
            engineName = "none",
            status = FieldStatus.MISSING,
            note = "No receipt file or text supplied."
        )

        val file = File(path)
        if (!file.exists() || !file.canRead()) {
            return OcrOutput(
                text = null,
                engineName = "none",
                status = FieldStatus.UNREADABLE,
                note = "Receipt file could not be read from private cache."
            )
        }

        // 2. Best-effort printable text extraction for uncompressed PDF text streams
        if (mimeType.equals("application/pdf", ignoreCase = true)) {
            val extracted = extractReadablePdfText(file)
            return if (!extracted.isNullOrBlank()) {
                val normalized = ReceiptTextNormalizer.normalize(extracted)
                OcrOutput(
                    text = normalized.ifBlank { extracted },
                    engineName = "pdf_text_stream",
                    status = FieldStatus.PRESENT,
                    executedStages = listOf("pdf_text_stream", "text_normalization"),
                    passUsed = "pdf_text"
                )
            } else {
                OcrOutput(
                    text = null,
                    engineName = "pdf_no_plain_text",
                    status = FieldStatus.UNREADABLE,
                    note = "PDF uses compressed streams; no plain text could be extracted."
                )
            }
        }

        // 3. Bitmap images require async extractTextAsync() so preprocessing & ML Kit stay off main thread.
        return OcrOutput(
            text = null,
            engineName = "async_ocr_required",
            status = FieldStatus.NOT_SUPPORTED,
            note = "Use extractTextAsync() to run offline preprocessing and bitmap text recognition."
        )
    }

    override suspend fun extractTextAsync(
        localFilePath: String?,
        mimeType: String?,
        sharedTextPayload: String?
    ): OcrOutput = withContext(Dispatchers.Default) {
        val path = localFilePath
        val lowerMime = mimeType?.lowercase(Locale.US).orEmpty()

        // Run image OCR even if shared text exists ONLY when shared text looks thin/generic
        val hasSubstantialSharedText = !sharedTextPayload.isNullOrBlank() &&
            sharedTextPayload.trim().length >= 30 &&
            (sharedTextPayload.contains("@") || Regex("\\d{12}").containsMatchIn(sharedTextPayload))

        if (hasSubstantialSharedText) {
            val normalized = ReceiptTextNormalizer.normalize(sharedTextPayload)
            return@withContext OcrOutput(
                text = normalized.ifBlank { sharedTextPayload!!.trim() },
                engineName = "shared_text_payload",
                status = FieldStatus.PRESENT,
                executedStages = listOf("text_normalization"),
                passUsed = "shared_text"
            )
        }

        if (path == null) {
            return@withContext if (!sharedTextPayload.isNullOrBlank()) {
                val normalized = ReceiptTextNormalizer.normalize(sharedTextPayload)
                OcrOutput(
                    text = normalized.ifBlank { sharedTextPayload.trim() },
                    engineName = "shared_text_payload",
                    status = FieldStatus.PRESENT,
                    executedStages = listOf("text_normalization"),
                    passUsed = "shared_text"
                )
            } else {
                OcrOutput(
                    text = null,
                    engineName = "none",
                    status = FieldStatus.MISSING,
                    note = "No receipt file or text supplied."
                )
            }
        }

        val file = File(path)
        if (!file.exists() || !file.canRead()) {
            return@withContext fallbackToSharedOrError(
                sharedTextPayload,
                OcrOutput(
                    text = null,
                    engineName = "none",
                    status = FieldStatus.UNREADABLE,
                    note = "Receipt file could not be read from private cache."
                )
            )
        }

        if (lowerMime == "application/pdf") {
            return@withContext extractText(localFilePath, mimeType, sharedTextPayload)
        }

        if (lowerMime.isNotEmpty() && lowerMime !in SUPPORTED_IMAGE_MIMES) {
            return@withContext fallbackToSharedOrError(
                sharedTextPayload,
                OcrOutput(
                    text = null,
                    engineName = "unsupported_mime",
                    status = FieldStatus.NOT_SUPPORTED,
                    note = "Unsupported receipt format ($lowerMime)."
                )
            )
        }

        val stages = mutableListOf<String>()

        // Pass 1: Crisp EXIF-oriented RGB bitmap (ideal for digital GPay/PhonePe/Paytm/BHIM screenshots)
        var primaryNormalized: String? = null
        var primaryError: String? = null
        val crispBitmap = runCatching {
            ReceiptImagePreprocessor.decodeOrientedCrispFile(path)
        }.getOrNull()
        if (crispBitmap != null) {
            stages.add("crisp_oriented_decode")
            try {
                val res = textRecognizer.recognize(crispBitmap)
                stages.add("mlkit_pass1_crisp")
                if (res.isSuccess) {
                    val norm = ReceiptTextNormalizer.normalize(res.getOrNull())
                    if (norm.isNotBlank()) primaryNormalized = norm
                } else {
                    primaryError = res.exceptionOrNull()?.message?.take(120)
                }
            } finally {
                if (!crispBitmap.isRecycled) crispBitmap.recycle()
            }
        }

        val primaryScore = primaryNormalized?.let { scoreExtractedCompleteness(it) } ?: -1
        val needsEnhancedFallback = primaryNormalized == null ||
            primaryNormalized.length < MIN_PRIMARY_TEXT_CHARS ||
            primaryScore < 3

        if (!needsEnhancedFallback && primaryNormalized != null) {
            stages.add("character_recognition:${textRecognizer.engineId}")
            stages.add("text_normalization")
            val combined = mergeWithSharedText(sharedTextPayload, primaryNormalized)
            return@withContext OcrOutput(
                text = combined,
                engineName = textRecognizer.engineId,
                status = FieldStatus.PRESENT,
                executedStages = stages,
                passUsed = "crisp_rgb"
            )
        }

        // Pass 2: Full contrast/skew-enhanced fallback for blurry, dark, or photographed receipts
        val preprocessed = runCatching {
            ReceiptImagePreprocessor.preprocessFile(path)
        }.getOrNull()

        var fallbackNormalized: String? = null
        var fallbackError: String? = null
        if (preprocessed != null) {
            stages.addAll(preprocessed.executedStages)
            try {
                val res = textRecognizer.recognize(preprocessed.bitmap)
                stages.add("mlkit_pass2_enhanced")
                if (res.isSuccess) {
                    val norm = ReceiptTextNormalizer.normalize(res.getOrNull())
                    if (norm.isNotBlank()) fallbackNormalized = norm
                } else {
                    fallbackError = res.exceptionOrNull()?.message?.take(120)
                }
            } finally {
                if (!preprocessed.bitmap.isRecycled) preprocessed.bitmap.recycle()
            }
        }

        val fallbackScore = fallbackNormalized?.let { scoreExtractedCompleteness(it) } ?: -1
        val chosen = when {
            primaryNormalized == null && fallbackNormalized == null -> null
            primaryNormalized != null && fallbackNormalized == null -> primaryNormalized to "crisp_rgb"
            fallbackNormalized != null && primaryNormalized == null -> fallbackNormalized to "enhanced_fallback"
            fallbackScore > primaryScore -> fallbackNormalized!! to "enhanced_fallback"
            fallbackScore == primaryScore && (fallbackNormalized!!.length > primaryNormalized!!.length) ->
                fallbackNormalized to "enhanced_fallback"
            else -> primaryNormalized!! to "crisp_rgb"
        }

        stages.add("text_normalization")

        if (chosen == null) {
            val errDetail = fallbackError ?: primaryError
            val note = when {
                errDetail != null -> "Offline text recognition could not read this image ($errDetail). You can still submit the screenshot for manual review."
                preprocessed != null && preprocessed.blurScore < MIN_READABLE_BLUR_SCORE ->
                    "Image appears blurry or low contrast. You can still submit it for manual review."
                else -> "No readable receipt text detected. You can still submit the screenshot for manual review."
            }
            return@withContext fallbackToSharedOrError(
                sharedTextPayload,
                OcrOutput(
                    text = null,
                    engineName = if (preprocessed == null && crispBitmap == null) "preprocess_failed" else textRecognizer.engineId,
                    status = FieldStatus.UNREADABLE,
                    note = note,
                    blurScore = preprocessed?.blurScore,
                    executedStages = stages,
                    textRegionCount = preprocessed?.textRegions?.size ?: 0,
                    estimatedSkewDegrees = preprocessed?.estimatedSkewDegrees ?: 0f,
                    passUsed = "failed"
                )
            )
        }

        val combined = mergeWithSharedText(sharedTextPayload, chosen.first)
        OcrOutput(
            text = combined,
            engineName = textRecognizer.engineId,
            status = FieldStatus.PRESENT,
            blurScore = preprocessed?.blurScore,
            executedStages = stages,
            textRegionCount = preprocessed?.textRegions?.size ?: 0,
            estimatedSkewDegrees = preprocessed?.estimatedSkewDegrees ?: 0f,
            passUsed = chosen.second
        )
    }

    private fun scoreExtractedCompleteness(normalizedText: String): Int {
        val probe = ReceiptFieldExtractor.extract(
            OcrOutput(
                text = normalizedText,
                engineName = "probe",
                status = FieldStatus.PRESENT
            )
        )
        var score = 0
        if (probe.amount.status == FieldStatus.PRESENT) score += 2
        if (probe.bestReference != null) score += 2
        if (probe.beneficiaryUpiId.status == FieldStatus.PRESENT || probe.beneficiaryMaskedSuffix.status == FieldStatus.PRESENT) score += 1
        if (probe.transactionTimeUtcMs.status == FieldStatus.PRESENT || probe.transactionDate.status == FieldStatus.PRESENT) score += 1
        if (probe.paymentStatus.status == FieldStatus.PRESENT) score += 1
        return score
    }

    private fun mergeWithSharedText(sharedTextPayload: String?, ocrText: String): String {
        val shared = ReceiptTextNormalizer.normalize(sharedTextPayload)
        return when {
            shared.isBlank() -> ocrText
            ocrText.contains(shared, ignoreCase = true) -> ocrText
            shared.contains(ocrText, ignoreCase = true) -> shared
            else -> "$shared\n\n$ocrText"
        }
    }

    private fun fallbackToSharedOrError(sharedTextPayload: String?, errorOutput: OcrOutput): OcrOutput {
        val shared = ReceiptTextNormalizer.normalize(sharedTextPayload)
        return if (shared.isNotBlank()) {
            OcrOutput(
                text = shared,
                engineName = "shared_text_payload",
                status = FieldStatus.PRESENT,
                executedStages = listOf("text_normalization"),
                passUsed = "shared_text_fallback"
            )
        } else {
            errorOutput
        }
    }

    private fun extractReadablePdfText(file: File): String? {
        return runCatching {
            val bytes = file.readBytes().take(256 * 1024).toByteArray()
            val latin = String(bytes, StandardCharsets.ISO_8859_1)
            val literals = Regex("\\(([^()\\\\]{3,200})\\)\\s*Tj")
                .findAll(latin)
                .map { it.groupValues[1].trim() }
                .filter { it.any { ch -> ch.isLetterOrDigit() } }
                .joinToString("\n")
                .trim()
            literals.takeIf { it.length >= 6 }
        }.getOrNull()
    }
}
