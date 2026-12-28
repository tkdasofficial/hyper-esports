package com.example.data.payment

import androidx.compose.runtime.Immutable

enum class PaymentOrderStatus(
    val wireValue: String,
    val displayLabel: String
) {
    CREATED("created", "Created"),
    ACTIVE("active", "Active"),
    EXPIRED("expired", "Expired"),
    RESTARTED("restarted", "Restarted"),
    EVIDENCE_SUBMITTED("evidence_submitted", "Evidence Submitted"),
    MANUAL_REVIEW_PENDING("manual_review_pending", "Manual Review Pending"),
    UNDER_REVIEW("under_review", "Under Review"),
    VERIFIED("verified", "Verified"),
    REJECTED("rejected", "Rejected"),
    CANCELLED("cancelled", "Cancelled"),
    CREDITED("credited", "Successful");

    val isPayableNow: Boolean
        get() = this == ACTIVE || this == RESTARTED

    val canRestart: Boolean
        get() = this == EXPIRED

    val canSubmitShareEvidence: Boolean
        get() = this == ACTIVE || this == RESTARTED || this == EXPIRED

    val canSubmitAiGalleryEvidence: Boolean
        get() = this == EXPIRED

    val isInReview: Boolean
        get() = this == EVIDENCE_SUBMITTED || this == MANUAL_REVIEW_PENDING || this == UNDER_REVIEW

    val isFinalSuccess: Boolean
        get() = this == VERIFIED || this == CREDITED

    companion object {
        fun fromWire(value: String?): PaymentOrderStatus =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: CREATED
    }
}

enum class PaymentEvidenceRoute(val wireValue: String, val label: String) {
    SHARE_RECEIPT("share_receipt", "Shared from UPI App"),
    AI_ASSISTED_GALLERY("ai_assisted_gallery", "Support Assistant Upload");

    companion object {
        fun fromWire(value: String?): PaymentEvidenceRoute =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: SHARE_RECEIPT
    }
}

@Immutable
data class PaymentEntryConfig(
    val isConfigured: Boolean = false,
    val minAmount: Int = 10,
    val maxAmount: Int = 10000,
    val presetAmounts: List<Int> = listOf(20, 50, 100, 200, 500, 1000),
    val orderTimeoutSeconds: Int = 120,
    val allowedMethods: List<String> = listOf("bhim", "gpay", "phonepe", "paytm", "more"),
    val currency: String = "INR"
)

@Immutable
data class PaymentAttempt(
    val id: String,
    val attemptNumber: Int,
    val attemptCode: String,
    val selectedUpiPackage: String? = null,
    val status: String,
    val startedAt: String,
    val expiresAt: String,
    val endedAt: String? = null
)

@Immutable
data class PaymentEvidenceRecord(
    val id: String,
    val attemptId: String?,
    val route: PaymentEvidenceRoute,
    val mimeType: String?,
    val sizeBytes: Int?,
    val userUtr: String?,
    val userMessage: String?,
    val hasFile: Boolean,
    val createdAt: String
)

@Immutable
data class PaymentOrder(
    val id: String,
    val orderCode: String,
    val amount: Double,
    val currency: String = "INR",
    val receiverName: String,
    val upiId: String? = null,
    val status: PaymentOrderStatus,
    val attemptCount: Int = 1,
    val activeAttemptId: String? = null,
    val activeAttemptCode: String? = null,
    val timeoutSeconds: Int = 120,
    val expiresAtIso: String,
    val expiresAtEpochMs: Long,
    val serverOffsetMs: Long = 0L,
    val restartedFromAt: String? = null,
    val slaLabel: String? = null,
    val rejectionReason: String? = null,
    val verifiedAt: String? = null,
    val creditedTransactionId: String? = null,
    val supportTicketId: String? = null,
    val evidenceCount: Int = 0,
    val createdAtLabel: String = "",
    val updatedAtLabel: String = "",
    val attempts: List<PaymentAttempt> = emptyList(),
    val evidence: List<PaymentEvidenceRecord> = emptyList()
) {
    val amountInr: Int get() = amount.toInt()

    fun remainingSeconds(nowLocalMs: Long = System.currentTimeMillis()): Int {
        val estimatedServerNow = nowLocalMs + serverOffsetMs
        val diff = expiresAtEpochMs - estimatedServerNow
        return ((diff + 999L) / 1000L).toInt().coerceAtLeast(0)
    }

    fun isExpiredLocally(nowLocalMs: Long = System.currentTimeMillis()): Boolean =
        status == PaymentOrderStatus.EXPIRED || (status.isPayableNow && remainingSeconds(nowLocalMs) <= 0)
}

@Immutable
data class IncomingEvidenceItem(
    val localPath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Int,
    val sha256Hex: String
)

@Immutable
data class IncomingShareDraft(
    val items: List<IncomingEvidenceItem> = emptyList(),
    val textPayload: String? = null,
    val extractedUtrHint: String? = null,
    val receivedAtMs: Long = System.currentTimeMillis(),
    val rejectedReason: String? = null
) {
    val primaryFile: IncomingEvidenceItem? get() = items.firstOrNull()
    val hasValidContent: Boolean get() = items.isNotEmpty() || !textPayload.isNullOrBlank()
}
