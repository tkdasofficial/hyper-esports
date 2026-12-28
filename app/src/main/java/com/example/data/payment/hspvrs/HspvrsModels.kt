package com.example.data.payment.hspvrs

import androidx.compose.runtime.Immutable

enum class SourceVerificationState(val wireValue: String, val userLabel: String) {
    SOURCE_VERIFIED("SOURCE_VERIFIED", "Verified Payment App"),
    SOURCE_UNVERIFIED("SOURCE_UNVERIFIED", "App Identity Unverified"),
    SOURCE_UNAUTHORIZED("SOURCE_UNAUTHORIZED", "Unrecognized Source App"),
    SOURCE_UNKNOWN("SOURCE_UNKNOWN", "Source App Unknown"),
    SOURCE_NOT_DETECTABLE("SOURCE_NOT_DETECTABLE", "Source Not Detectable"),
    SOURCE_VERIFICATION_FAILED("SOURCE_VERIFICATION_FAILED", "Source Check Failed");

    val isEligibleForStandardSubmit: Boolean
        get() = this == SOURCE_VERIFIED || this == SOURCE_UNVERIFIED

    companion object {
        fun fromWire(value: String?): SourceVerificationState =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: SOURCE_UNKNOWN
    }
}

enum class FieldStatus {
    PRESENT,
    MISSING,
    NOT_SUPPORTED,
    UNREADABLE
}

enum class OcrProcessingStatus(val wireValue: String, val userLabel: String) {
    OCR_SUCCESS("OCR_SUCCESS", "Text Extracted"),
    PARTIAL("PARTIAL", "Partial Text Extracted"),
    OCR_FAILED("OCR_FAILED", "Text Unreadable"),
    NOT_RUN("NOT_RUN", "Not Run");

    companion object {
        fun fromWire(value: String?): OcrProcessingStatus =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: NOT_RUN
    }
}

@Immutable
data class ExtractedField<T>(
    val value: T? = null,
    val status: FieldStatus = if (value != null) FieldStatus.PRESENT else FieldStatus.MISSING,
    val rawText: String? = null
)

enum class ReceiptAppFamily(val displayName: String) {
    GOOGLE_PAY("Google Pay"),
    PHONEPE("PhonePe"),
    BHIM("BHIM"),
    PAYTM("Paytm"),
    AIRTEL_PAYMENTS("Airtel Payments"),
    JIOPAY("JioPay"),
    GENERIC("Generic UPI")
}

enum class ReceiptPaymentStatus {
    SUCCESS,
    PENDING,
    FAILED,
    REVERSED,
    UNKNOWN
}

enum class TransactionDirection {
    OUTGOING_DEBIT,
    INCOMING_CREDIT,
    UNKNOWN
}

enum class ReceiptIntegrityState(val wireValue: String) {
    INTEGRITY_NORMAL("INTEGRITY_NORMAL"),
    POTENTIAL_MODIFICATION("POTENTIAL_MODIFICATION"),
    STRUCTURE_INCONSISTENT("STRUCTURE_INCONSISTENT"),
    DUPLICATE_EVIDENCE("DUPLICATE_EVIDENCE"),
    INTEGRITY_UNCERTAIN("INTEGRITY_UNCERTAIN")
}

enum class TimestampVerificationState(val wireValue: String, val userLabel: String) {
    MATCHED("MATCHED", "Time Matched"),
    WITHIN_ALLOWED_WINDOW("WITHIN_ALLOWED_WINDOW", "Within Payment Window"),
    OUTSIDE_ALLOWED_WINDOW("OUTSIDE_ALLOWED_WINDOW", "Outside Payment Window"),
    TIMESTAMP_MISSING("TIMESTAMP_MISSING", "Transaction Time Missing"),
    TIMESTAMP_INCONSISTENT("TIMESTAMP_INCONSISTENT", "Time Needs Review"),
    FUTURE_TIMESTAMP("FUTURE_TIMESTAMP", "Clock Mismatch Detected"),
    MANUAL_REVIEW("MANUAL_REVIEW", "Manual Time Review");

    companion object {
        fun fromWire(value: String?): TimestampVerificationState =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: TIMESTAMP_MISSING
    }
}

enum class FraudRiskClassification(val wireValue: String) {
    LOW_RISK("LOW_RISK"),
    MEDIUM_RISK("MEDIUM_RISK"),
    HIGH_RISK("HIGH_RISK"),
    CRITICAL_RISK("CRITICAL_RISK"),
    UNCERTAIN("UNCERTAIN")
}

enum class PreliminaryConfidence(val wireValue: String) {
    HIGH_CONFIDENCE("HIGH_CONFIDENCE"),
    MEDIUM_CONFIDENCE("MEDIUM_CONFIDENCE"),
    LOW_CONFIDENCE("LOW_CONFIDENCE"),
    FLAGGED("FLAGGED"),
    UNCERTAIN("UNCERTAIN")
}

enum class ReconciliationStatus(val wireValue: String, val userLabel: String) {
    RECONCILIATION_PENDING("reconciliation_pending", "Reconciliation Pending"),
    MATCHED("matched", "Matched"),
    MISMATCH("mismatch", "Needs Review"),
    DUPLICATE_REFERENCE("duplicate_reference", "Duplicate Reference"),
    UNMATCHED("unmatched", "Unmatched"),
    PROVIDER_CONFIRMED("provider_confirmed", "Confirmed"),
    PROVIDER_REJECTED("provider_rejected", "Declined"),
    MANUAL_REVIEW_REQUIRED("manual_review_required", "Manual Review Pending"),
    REVERSED("reversed", "Reversed");

    companion object {
        fun fromWire(value: String?): ReconciliationStatus =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: RECONCILIATION_PENDING
    }
}

enum class FraudRecoveryStatus(val wireValue: String, val userLabel: String) {
    FRAUD_SUSPECTED("fraud_suspected", "Under Review"),
    FRAUD_UNDER_REVIEW("fraud_under_review", "Under Verification"),
    FRAUD_CONFIRMED("fraud_confirmed", "Action Required"),
    FRAUD_NOT_CONFIRMED("fraud_not_confirmed", "Cleared"),
    RECOVERY_PENDING("recovery_pending", "Adjustment Pending"),
    RECOVERY_COMPLETED("recovery_completed", "Reversed"),
    RECOVERY_FAILED("recovery_failed", "Review Required"),
    ACCOUNT_RESTRICTED("account_restricted", "Temporarily Restricted");

    companion object {
        fun fromWire(value: String?): FraudRecoveryStatus =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: FRAUD_UNDER_REVIEW
    }
}

@Immutable
data class AuthorizedPaymentApp(
    val packageName: String,
    val appKey: String,
    val displayName: String,
    val signingCertSha256: List<String> = emptyList(),
    val trustTier: String = "primary",
    val supportsShareReceipt: Boolean = true,
    val registryVersion: Int = 1
)

@Immutable
data class PaymentSourceResult(
    val state: SourceVerificationState,
    val detectedPackage: String? = null,
    val matchedAppName: String? = null,
    val referrerPackage: String? = null,
    val recentUsagePackage: String? = null,
    val signatureVerified: Boolean = false,
    val signatureHashSha256: String? = null,
    val usageAccessGranted: Boolean = false,
    val signals: Map<String, String> = emptyMap(),
    val reason: String
)

@Immutable
data class ExtractedReceiptData(
    val appFamily: ReceiptAppFamily = ReceiptAppFamily.GENERIC,
    val ocrEngine: String = "none",
    val ocrStatus: OcrProcessingStatus = OcrProcessingStatus.NOT_RUN,
    val rawText: String? = null,
    val direction: ExtractedField<TransactionDirection> = ExtractedField(status = FieldStatus.MISSING),
    val amount: ExtractedField<Double> = ExtractedField(status = FieldStatus.MISSING),
    val currency: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val utrNumber: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val upiTransactionId: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val bankReference: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val extraReferences: List<String> = emptyList(),
    val transactionDate: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val transactionTime: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val transactionTimeRaw: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val transactionTimeUtcMs: ExtractedField<Long> = ExtractedField(status = FieldStatus.MISSING),
    val timezoneHint: String? = null,
    val payerName: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val payerUpiId: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val beneficiaryName: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val beneficiaryUpiId: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val beneficiaryMaskedSuffix: ExtractedField<String> = ExtractedField(status = FieldStatus.MISSING),
    val paymentStatus: ExtractedField<ReceiptPaymentStatus> = ExtractedField(status = FieldStatus.MISSING),
    val statusHeading: String? = null
) {
    val bestReference: String?
        get() = utrNumber.value?.takeIf { it.isNotBlank() }
            ?: upiTransactionId.value?.takeIf { it.isNotBlank() }
            ?: bankReference.value?.takeIf { it.isNotBlank() }

    fun missingFieldNames(): List<String> = buildList {
        if (amount.status != FieldStatus.PRESENT) add("amount")
        if (utrNumber.status != FieldStatus.PRESENT && upiTransactionId.status != FieldStatus.PRESENT) add("utr_or_upi_tx_id")
        if (beneficiaryUpiId.status != FieldStatus.PRESENT && beneficiaryMaskedSuffix.status != FieldStatus.PRESENT) add("beneficiary_upi")
        if (beneficiaryName.status != FieldStatus.PRESENT) add("beneficiary_name")
        if (transactionTimeUtcMs.status != FieldStatus.PRESENT) add("transaction_timestamp")
        if (paymentStatus.status != FieldStatus.PRESENT) add("payment_status")
    }
}

@Immutable
data class IntegrityAnalysisResult(
    val state: ReceiptIntegrityState,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val exifSoftware: String? = null,
    val exifDateTime: String? = null,
    val isDuplicateHash: Boolean = false,
    val findings: List<String> = emptyList()
)

@Immutable
data class TimestampVerificationResult(
    val state: TimestampVerificationState,
    val reason: String,
    val orderCreatedAtUtcMs: Long? = null,
    val orderExpiresAtUtcMs: Long? = null,
    val transactionAtUtcMs: Long? = null,
    val evidenceSubmittedAtUtcMs: Long,
    val serverTimeUtcMs: Long? = null,
    val transactionTimeSource: String = "missing"
)

@Immutable
data class OrderMatchResult(
    val directionMatches: Boolean?,
    val exactUpiMatches: Boolean?,
    val maskedUpiSuffixMatches: Boolean?,
    val beneficiaryNameMatches: Boolean?,
    val amountMatches: Boolean?,
    val utrPresent: Boolean,
    val statusIsSuccess: Boolean?,
    val timestampState: TimestampVerificationState,
    val isDuplicateUtr: Boolean,
    val isDuplicateHash: Boolean,
    val reasons: List<String> = emptyList()
)

@Immutable
data class FraudRiskResult(
    val riskScore: Int,
    val classification: FraudRiskClassification,
    val confidence: PreliminaryConfidence,
    val indicators: List<String>,
    val requiresManualReview: Boolean
)

@Immutable
data class HspvrsPipelineResult(
    val source: PaymentSourceResult,
    val extracted: ExtractedReceiptData,
    val integrity: IntegrityAnalysisResult,
    val timestamp: TimestampVerificationResult,
    val match: OrderMatchResult? = null,
    val risk: FraudRiskResult,
    val isClientPreliminary: Boolean = true
)

@Immutable
data class ReconciliationRecord(
    val id: String,
    val orderId: String,
    val attemptId: String? = null,
    val utrNumber: String? = null,
    val expectedAmount: Double,
    val confirmedAmount: Double? = null,
    val currency: String = "INR",
    val walletTransactionId: String? = null,
    val status: ReconciliationStatus = ReconciliationStatus.RECONCILIATION_PENDING,
    val reconciledAt: String? = null,
    val updatedAt: String = ""
)

@Immutable
data class WalletRestrictionSummary(
    val isRestricted: Boolean = false,
    val walletStatus: String = "active",
    val restrictionReason: String? = null,
    val recoveryPendingCount: Int = 0,
    val affectedOrderIds: List<String> = emptyList()
)
