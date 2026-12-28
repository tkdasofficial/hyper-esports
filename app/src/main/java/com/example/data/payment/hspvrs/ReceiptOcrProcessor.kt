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
    val estimatedSkewDegrees: Float = 0f
)

/**
 * Pluggable offline OCR boundary for H-SPVRS receipt analysis.
 *
 * Strictly honest: never invents or fabricates receipt text when an image is unreadable,
 * overly blurry, or when text recognition returns empty/fails.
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
                executedStages = listOf("text_normalization")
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
                    executedStages = listOf("pdf_text_stream", "text_normalization")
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
        // 1. Direct shared text payload takes priority when supplied verbatim
        if (!sharedTextPayload.isNullOrBlank()) {
            val normalized = ReceiptTextNormalizer.normalize(sharedTextPayload)
            return@withContext OcrOutput(
                text = normalized.ifBlank { sharedTextPayload.trim() },
                engineName = "shared_text_payload",
                status = FieldStatus.PRESENT,
                executedStages = listOf("text_normalization")
            )
        }

        val path = localFilePath ?: return@withContext OcrOutput(
            text = null,
            engineName = "none",
            status = FieldStatus.MISSING,
            note = "No receipt file or text supplied."
        )

        val file = File(path)
        if (!file.exists() || !file.canRead()) {
            return@withContext OcrOutput(
                text = null,
                engineName = "none",
                status = FieldStatus.UNREADABLE,
                note = "Receipt file could not be read from private cache."
            )
        }

        val lowerMime = mimeType?.lowercase(Locale.US).orEmpty()
        if (lowerMime == "application/pdf") {
            return@withContext extractText(localFilePath, mimeType, null)
        }

        if (lowerMime.isNotEmpty() && lowerMime !in SUPPORTED_IMAGE_MIMES) {
            return@withContext OcrOutput(
                text = null,
                engineName = "unsupported_mime",
                status = FieldStatus.NOT_SUPPORTED,
                note = "Unsupported receipt format ($lowerMime)."
            )
        }

        // Stages 1–9: Pure on-device image preprocessing
        val preprocessed = runCatching {
            ReceiptImagePreprocessor.preprocessFile(path)
        }.getOrNull() ?: return@withContext OcrOutput(
            text = null,
            engineName = "preprocess_failed",
            status = FieldStatus.UNREADABLE,
            note = "Image could not be decoded for offline OCR."
        )

        val stages = preprocessed.executedStages.toMutableList()

        // Stage 10: Replaceable offline character recognition
        val recogResult = textRecognizer.recognize(preprocessed.bitmap)
        stages.add("character_recognition:${textRecognizer.engineId}")

        val rawText = recogResult.getOrNull()?.trim().orEmpty()
        if (recogResult.isFailure) {
            val errMsg = recogResult.exceptionOrNull()?.message?.take(120) ?: "unknown error"
            return@withContext OcrOutput(
                text = null,
                engineName = textRecognizer.engineId,
                status = FieldStatus.UNREADABLE,
                note = "Offline text recognition failed ($errMsg).",
                blurScore = preprocessed.blurScore,
                executedStages = stages,
                textRegionCount = preprocessed.textRegions.size,
                estimatedSkewDegrees = preprocessed.estimatedSkewDegrees
            )
        }

        // Stage 11: Normalization (never fabricates missing fields)
        val normalized = ReceiptTextNormalizer.normalize(rawText)
        stages.add("text_normalization")

        if (normalized.isBlank()) {
            val note = if (preprocessed.blurScore < MIN_READABLE_BLUR_SCORE) {
                "Image appears too blurry or low contrast for reliable text extraction."
            } else {
                "No readable receipt text detected in the image."
            }
            return@withContext OcrOutput(
                text = null,
                engineName = textRecognizer.engineId,
                status = FieldStatus.UNREADABLE,
                note = note,
                blurScore = preprocessed.blurScore,
                executedStages = stages,
                textRegionCount = preprocessed.textRegions.size,
                estimatedSkewDegrees = preprocessed.estimatedSkewDegrees
            )
        }

        OcrOutput(
            text = normalized,
            engineName = textRecognizer.engineId,
            status = FieldStatus.PRESENT,
            blurScore = preprocessed.blurScore,
            executedStages = stages,
            textRegionCount = preprocessed.textRegions.size,
            estimatedSkewDegrees = preprocessed.estimatedSkewDegrees
        )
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

