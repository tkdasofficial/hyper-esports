package com.example.data.payment.hspvrs

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Replaceable on-device character recognition boundary.
 * Swap implementations (e.g., ML Kit, custom model, test stub) without changing
 * the preprocessing pipeline or verification rules.
 */
interface TextRecognizerBackend {
    val engineId: String
    suspend fun recognize(bitmap: Bitmap): Result<String>
}

/**
 * Bundled offline Google ML Kit Latin script recognizer.
 * Runs 100% on-device with zero network calls or API keys.
 */
class MlKitLatinTextRecognizerBackend : TextRecognizerBackend {
    override val engineId: String = "mlkit_latin_offline"

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognize(bitmap: Bitmap): Result<String> =
        suspendCancellableCoroutine { cont ->
            runCatching {
                val input = InputImage.fromBitmap(bitmap, 0)
                recognizer.process(input)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) cont.resume(Result.success(visionText.text.orEmpty()))
                    }
                    .addOnFailureListener { err ->
                        if (cont.isActive) cont.resume(Result.failure(err))
                    }
            }.onFailure { err ->
                if (cont.isActive) cont.resume(Result.failure(err))
            }
        }
}

/**
 * Stage 11: Extracted text normalization.
 * Standardizes unicode symbols, whitespace, currency prefixes, and obvious OCR digit
 * confusions near explicit numeric labels without ever fabricating missing fields.
 */
object ReceiptTextNormalizer {

    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var text = raw
            .replace("\u00A0", " ")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('–', '-')
            .replace('—', '-')
            .replace('•', '*')
            .replace("INR.", "INR ")
            .replace("Rs.", "Rs ")
            .replace("rs.", "Rs ")

        // Repair common OCR 'O'/'I' -> '0'/'1' inside explicit 12-char UTR/RRN tokens ONLY
        text = Regex(
            "(?i)(utr|rrn|upi\\s*ref(?:erence)?)(?:\\s*(?:no|number|id))?([\\s:=-]+)([0-9OlI]{12})\\b"
        ).replace(text) { m ->
            val repaired = m.groupValues[3]
                .replace('O', '0')
                .replace('o', '0')
                .replace('I', '1')
                .replace('l', '1')
            "${m.groupValues[1]}${m.groupValues[2]}$repaired"
        }

        // Collapse redundant spaces per line while preserving line breaks for layout parsers
        return text.lines()
            .map { it.trim().replace(Regex("\\s{2,}"), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }
}
