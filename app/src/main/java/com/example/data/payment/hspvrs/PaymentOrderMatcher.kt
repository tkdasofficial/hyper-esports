package com.example.data.payment.hspvrs

import com.example.data.payment.PaymentOrder
import java.util.Locale
import kotlin.math.abs

/**
 * 10-step priority matcher comparing extracted receipt fields against an explicit PaymentOrder:
 *   1. Transaction direction (must not be incoming credit/refund)
 *   2. Beneficiary UPI ID exact match (masked suffix treated as weaker evidence)
 *   3. Beneficiary name similarity
 *   4. Exact expected amount match
 *   5. Transaction reference / UTR presence
 *   6. Payment status heading (success vs pending/failed/reversed)
 *   7. Independent UTC timestamp verification
 *   8. Duplicate UTR / file hash check
 */
object PaymentOrderMatcher {

    fun match(
        order: PaymentOrder,
        extracted: ExtractedReceiptData,
        timestampResult: TimestampVerificationResult,
        integrityResult: IntegrityAnalysisResult,
        knownUsedUtrs: Set<String> = emptySet(),
        userEnteredUtr: String? = null
    ): OrderMatchResult {
        val reasons = mutableListOf<String>()

        val directionMatches = when (extracted.direction.value) {
            TransactionDirection.OUTGOING_DEBIT -> true
            TransactionDirection.INCOMING_CREDIT -> {
                reasons.add("Receipt shows an incoming credit/refund rather than an outgoing payment.")
                false
            }
            TransactionDirection.UNKNOWN, null -> null
        }

        val expectedUpi = order.upiId?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        val extractedUpi = extracted.beneficiaryUpiId.value?.trim()?.lowercase(Locale.US)
        val exactUpiMatches = when {
            expectedUpi == null || extractedUpi == null -> null
            expectedUpi == extractedUpi -> true
            else -> {
                reasons.add("Beneficiary UPI ID does not match the order destination.")
                false
            }
        }

        val masked = extracted.beneficiaryMaskedSuffix.value?.trim()?.lowercase(Locale.US)
        val maskedSuffixMatches = when {
            expectedUpi == null || masked == null -> null
            exactUpiMatches != null -> null
            else -> {
                val cleanTail = masked.substringBefore("@").trimStart('*', 'x', 'X', '•')
                val maskedDomain = masked.substringAfter("@", "")
                val expectedUser = expectedUpi.substringBefore("@")
                val expectedDomain = expectedUpi.substringAfter("@", "")
                val ok = maskedDomain == expectedDomain && cleanTail.isNotEmpty() && expectedUser.endsWith(cleanTail)
                if (!ok) reasons.add("Masked beneficiary UPI suffix did not match destination.")
                else reasons.add("Masked UPI matched suffix only (weaker evidence; requires full verification).")
                ok
            }
        }

        val expectedName = order.receiverName.trim().lowercase(Locale.US)
        val extractedName = extracted.beneficiaryName.value?.trim()?.lowercase(Locale.US)
        val beneficiaryNameMatches = when {
            expectedName.isEmpty() || extractedName == null -> null
            extractedName == expectedName || extractedName.contains(expectedName) || expectedName.contains(extractedName) -> true
            tokenOverlap(expectedName, extractedName) >= 0.5 -> true
            else -> {
                reasons.add("Beneficiary name does not match expected receiver.")
                false
            }
        }

        val amountMatches = extracted.amount.value?.let { amt ->
            val ok = abs(amt - order.amount) <= 0.01
            if (!ok) reasons.add("Receipt amount (₹$amt) differs from expected order amount (₹${order.amount}).")
            ok
        }

        val effectiveUtr = (userEnteredUtr?.trim()?.takeIf { it.isNotEmpty() } ?: extracted.bestReference)
            ?.uppercase(Locale.US)
        val utrPresent = !effectiveUtr.isNullOrBlank()
        val isDuplicateUtr = utrPresent && knownUsedUtrs.any { it.equals(effectiveUtr, ignoreCase = true) }
        if (isDuplicateUtr) {
            reasons.add("Transaction reference/UTR was already submitted on another order.")
        }

        val statusIsSuccess = when (extracted.paymentStatus.value) {
            ReceiptPaymentStatus.SUCCESS -> true
            ReceiptPaymentStatus.PENDING -> {
                reasons.add("Receipt shows transaction is still pending.")
                false
            }
            ReceiptPaymentStatus.FAILED -> {
                reasons.add("Receipt shows transaction failed or was declined.")
                false
            }
            ReceiptPaymentStatus.REVERSED -> {
                reasons.add("Receipt shows transaction was reversed or refunded.")
                false
            }
            ReceiptPaymentStatus.UNKNOWN, null -> null
        }

        if (timestampResult.state in setOf(
                TimestampVerificationState.OUTSIDE_ALLOWED_WINDOW,
                TimestampVerificationState.FUTURE_TIMESTAMP,
                TimestampVerificationState.TIMESTAMP_INCONSISTENT
            )
        ) {
            reasons.add(timestampResult.reason)
        }

        return OrderMatchResult(
            directionMatches = directionMatches,
            exactUpiMatches = exactUpiMatches,
            maskedUpiSuffixMatches = maskedSuffixMatches,
            beneficiaryNameMatches = beneficiaryNameMatches,
            amountMatches = amountMatches,
            utrPresent = utrPresent,
            statusIsSuccess = statusIsSuccess,
            timestampState = timestampResult.state,
            isDuplicateUtr = isDuplicateUtr,
            isDuplicateHash = integrityResult.isDuplicateHash,
            reasons = reasons
        )
    }

    private fun tokenOverlap(a: String, b: String): Double {
        val ta = a.split(Regex("\\s+")).filter { it.length >= 2 }.toSet()
        val tb = b.split(Regex("\\s+")).filter { it.length >= 2 }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val overlap = ta.intersect(tb).size.toDouble()
        return overlap / minOf(ta.size, tb.size).toDouble()
    }
}
