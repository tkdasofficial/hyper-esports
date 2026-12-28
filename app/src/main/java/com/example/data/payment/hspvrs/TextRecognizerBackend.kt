package com.example.data.payment.hspvrs

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max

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
 *
 * Reconstructs natural reading order across multi-column UPI receipts so label/value
 * pairs remain grouped on the same or adjacent lines (e.g. "UTR    412345678901").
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
                        val ordered = reconstructReadingOrder(visionText)
                        if (cont.isActive) cont.resume(Result.success(ordered))
                    }
                    .addOnFailureListener { err ->
                        if (cont.isActive) cont.resume(Result.failure(err))
                    }
            }.onFailure { err ->
                if (cont.isActive) cont.resume(Result.failure(err))
            }
        }

    private fun reconstructReadingOrder(visionText: Text): String {
        data class PositionedLine(val top: Int, val centerY: Int, val left: Int, val height: Int, val text: String)

        val lines = visionText.textBlocks
            .flatMap { it.lines }
            .mapNotNull { line ->
                val text = line.text.trim()
                if (text.isEmpty()) return@mapNotNull null
                val box = line.boundingBox
                if (box != null) {
                    val h = max(1, box.height())
                    PositionedLine(box.top, box.centerY(), box.left, h, text)
                } else {
                    null
                }
            }

        if (lines.isEmpty()) {
            return visionText.text.orEmpty()
        }

        val sorted = lines.sortedWith(compareBy<PositionedLine> { it.centerY }.thenBy { it.left })
        val rows = mutableListOf<MutableList<PositionedLine>>()

        for (line in sorted) {
            val matchingRow = rows.lastOrNull { row ->
                val ref = row.first()
                val tolerance = max(10, (max(ref.height, line.height) * 0.55f).toInt())
                abs(ref.centerY - line.centerY) <= tolerance
            }
            if (matchingRow != null) {
                matchingRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.left }.joinToString("  ") { it.text }
        }
    }
}

/**
 * Extracted text normalization.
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
            .replace("₹ ", "₹")
            .replace("₹:", "₹")

        // Repair common OCR 'O'/'o'/'I'/'l' -> '0'/'1' inside explicit 12-char UTR/RRN tokens ONLY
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
