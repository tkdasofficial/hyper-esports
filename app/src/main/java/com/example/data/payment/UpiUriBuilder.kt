package com.example.data.payment

import java.net.URLEncoder
import java.util.Locale

/**
 * Builds and validates canonical NPCI-compliant `upi://pay` URIs so the dynamic QR code
 * and every direct UPI app launch carry the exact same receiver, amount, and transaction ref.
 *
 * Receiver details are ALWAYS supplied by the backend-created PaymentOrder — never hardcoded.
 */
object UpiUriBuilder {

    private val UPI_ID_REGEX = Regex("^[a-zA-Z0-9._\\-]{2,256}@[a-zA-Z][a-zA-Z0-9.\\-]{1,64}$")

    fun isValidUpiId(upiId: String?): Boolean {
        val clean = upiId?.trim().orEmpty()
        return clean.isNotEmpty() && UPI_ID_REGEX.matches(clean)
    }

    fun isValidPayUri(uri: String?): Boolean {
        val clean = uri?.trim().orEmpty()
        if (!clean.startsWith("upi://pay?", ignoreCase = true)) return false
        return clean.contains("pa=", ignoreCase = true) &&
            clean.contains("am=", ignoreCase = true) &&
            clean.contains("cu=INR", ignoreCase = true) &&
            !clean.contains('\n') &&
            !clean.contains('\r')
    }

    fun buildPayUri(
        upiId: String,
        receiverName: String,
        amount: Double,
        transactionRef: String,
        note: String = "Hyper eSports Wallet"
    ): String? {
        val cleanUpi = upiId.trim()
        val cleanName = receiverName.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(60)
        val cleanRef = transactionRef.trim().replace(Regex("[^A-Za-z0-9\\-_]"), "").take(35)
        if (!UPI_ID_REGEX.matches(cleanUpi)) return null
        if (cleanName.isBlank()) return null
        if (!amount.isFinite() || amount <= 0.0) return null
        if (cleanRef.isBlank()) return null

        val formattedAmount = String.format(Locale.US, "%.2f", amount)
        val cleanNote = note.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(50).ifBlank { "Hyper eSports" }

        return buildString {
            append("upi://pay?")
            append("pa=").append(encode(cleanUpi))
            append("&pn=").append(encode(cleanName))
            append("&am=").append(encode(formattedAmount))
            append("&cu=INR")
            append("&tr=").append(encode(cleanRef))
            append("&tn=").append(encode(cleanNote))
        }
    }

    /**
     * Best-effort extraction of a 12-digit numeric UTR/RRN hint from shared plain text.
     * NOTE: Only pre-fills the optional reference field for user review; NEVER auto-verifies.
     */
    fun extractUtrHint(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val labelled = Regex(
            "(?:utr|upi ref(?:erence)?|rrn|ref(?:erence)?\\s*(?:no|id|#)?)[\\s:=-]*([A-Za-z0-9]{10,22})",
            RegexOption.IGNORE_CASE
        ).find(text)?.groupValues?.getOrNull(1)
        if (!labelled.isNullOrBlank()) return labelled.uppercase(Locale.US)
        return Regex("\\b(\\d{12})\\b").find(text)?.groupValues?.getOrNull(1)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
