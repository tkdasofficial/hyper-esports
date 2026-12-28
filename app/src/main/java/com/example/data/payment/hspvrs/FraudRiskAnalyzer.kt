package com.example.data.payment.hspvrs

/**
 * Centralized preliminary fraud-risk and confidence evaluator.
 *
 * Security invariants:
 * - Output is strictly preliminary for backend/staff review — NEVER credits a wallet or
 *   substitutes for independent bank/provider settlement confirmation.
 * - Never exposes internal scores, rules, or thresholds to end-user screens.
 * - Never claims unmeasured accuracy percentages.
 */
object FraudRiskAnalyzer {

    fun evaluate(
        source: PaymentSourceResult,
        extracted: ExtractedReceiptData,
        integrity: IntegrityAnalysisResult,
        timestamp: TimestampVerificationResult,
        match: OrderMatchResult?
    ): FraudRiskResult {
        var score = 0
        val indicators = mutableListOf<String>()

        // Source signals
        when (source.state) {
            SourceVerificationState.SOURCE_VERIFIED -> Unit
            SourceVerificationState.SOURCE_UNVERIFIED -> {
                score += 10
                indicators.add("source_unverified")
            }
            SourceVerificationState.SOURCE_UNAUTHORIZED -> {
                score += 40
                indicators.add("source_unauthorized")
            }
            SourceVerificationState.SOURCE_VERIFICATION_FAILED -> {
                score += 55
                indicators.add("source_signature_or_package_failed")
            }
            SourceVerificationState.SOURCE_UNKNOWN -> {
                score += 25
                indicators.add("source_unknown")
            }
            SourceVerificationState.SOURCE_NOT_DETECTABLE -> {
                score += 20
                indicators.add("source_not_detectable")
            }
        }

        // Integrity signals
        when (integrity.state) {
            ReceiptIntegrityState.INTEGRITY_NORMAL -> Unit
            ReceiptIntegrityState.INTEGRITY_UNCERTAIN -> {
                score += 10
                indicators.add("integrity_uncertain")
            }
            ReceiptIntegrityState.POTENTIAL_MODIFICATION -> {
                score += 45
                indicators.add("editing_metadata_detected")
            }
            ReceiptIntegrityState.STRUCTURE_INCONSISTENT -> {
                score += 30
                indicators.add("structure_inconsistent")
            }
            ReceiptIntegrityState.DUPLICATE_EVIDENCE -> {
                score += 60
                indicators.add("duplicate_evidence_hash")
            }
        }

        // Timestamp signals
        when (timestamp.state) {
            TimestampVerificationState.MATCHED -> Unit
            TimestampVerificationState.WITHIN_ALLOWED_WINDOW -> {
                score += 5
                indicators.add("delayed_settlement_window")
            }
            TimestampVerificationState.MANUAL_REVIEW -> {
                score += 20
                indicators.add("timestamp_late_manual_review")
            }
            TimestampVerificationState.TIMESTAMP_MISSING -> {
                score += 15
                indicators.add("timestamp_missing")
            }
            TimestampVerificationState.OUTSIDE_ALLOWED_WINDOW -> {
                score += 45
                indicators.add("timestamp_outside_window")
            }
            TimestampVerificationState.TIMESTAMP_INCONSISTENT -> {
                score += 50
                indicators.add("timestamp_inconsistent")
            }
            TimestampVerificationState.FUTURE_TIMESTAMP -> {
                score += 50
                indicators.add("timestamp_future")
            }
        }

        // Order match signals
        if (match != null) {
            if (match.directionMatches == false) {
                score += 55
                indicators.add("wrong_transaction_direction")
            }
            if (match.exactUpiMatches == false) {
                score += 55
                indicators.add("beneficiary_upi_mismatch")
            }
            if (match.maskedUpiSuffixMatches == false) {
                score += 40
                indicators.add("masked_upi_mismatch")
            } else if (match.maskedUpiSuffixMatches == true) {
                score += 10
                indicators.add("masked_upi_only")
            }
            if (match.beneficiaryNameMatches == false) {
                score += 25
                indicators.add("beneficiary_name_mismatch")
            }
            if (match.amountMatches == false) {
                score += 50
                indicators.add("amount_mismatch")
            }
            if (match.statusIsSuccess == false) {
                score += 45
                indicators.add("non_success_receipt_status")
            }
            if (match.isDuplicateUtr) {
                score += 70
                indicators.add("duplicate_utr_reference")
            }
            if (!match.utrPresent && extracted.ocrEngine != "ocr_engine_not_bundled") {
                score += 20
                indicators.add("missing_utr_reference")
            }
        }

        val cappedScore = score.coerceIn(0, 100)
        val classification = when {
            cappedScore >= 75 -> FraudRiskClassification.CRITICAL_RISK
            cappedScore >= 50 -> FraudRiskClassification.HIGH_RISK
            cappedScore >= 25 -> FraudRiskClassification.MEDIUM_RISK
            extracted.ocrEngine == "ocr_engine_not_bundled" && match?.isDuplicateHash != true && match?.isDuplicateUtr != true ->
                FraudRiskClassification.UNCERTAIN
            else -> FraudRiskClassification.LOW_RISK
        }

        val hasCriticalFlag = classification == FraudRiskClassification.CRITICAL_RISK ||
            classification == FraudRiskClassification.HIGH_RISK ||
            match?.isDuplicateUtr == true ||
            integrity.isDuplicateHash

        val confidence = when {
            hasCriticalFlag -> PreliminaryConfidence.FLAGGED
            classification == FraudRiskClassification.UNCERTAIN -> PreliminaryConfidence.UNCERTAIN
            classification == FraudRiskClassification.LOW_RISK &&
                source.state == SourceVerificationState.SOURCE_VERIFIED &&
                match?.amountMatches == true &&
                match.exactUpiMatches == true &&
                match.statusIsSuccess == true &&
                timestamp.state == TimestampVerificationState.MATCHED ->
                PreliminaryConfidence.HIGH_CONFIDENCE
            classification == FraudRiskClassification.LOW_RISK -> PreliminaryConfidence.MEDIUM_CONFIDENCE
            else -> PreliminaryConfidence.LOW_CONFIDENCE
        }

        return FraudRiskResult(
            riskScore = cappedScore,
            classification = classification,
            confidence = confidence,
            indicators = indicators.distinct(),
            // Mandatory invariant: client analysis ALWAYS requires server/manual verification.
            requiresManualReview = true
        )
    }
}
