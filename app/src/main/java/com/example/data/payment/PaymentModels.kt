package com.example.data.payment

import androidx.compose.runtime.Immutable
import com.example.data.payment.hspvrs.HspvrsPipelineResult
import com.example.data.payment.hspvrs.PaymentSourceResult
import com.example.data.payment.hspvrs.ReconciliationStatus

enum class PaymentDisplayState(
    val code: String,
    val title: String
) {
    ACTIVE("ACTIVE", "Active Payment Session"),
    EXPIRED("EXPIRED", "Payment Session Expired"),
    PENDING("PENDING", "Verification in Progress"),
    MANUAL_REVIEW("MANUAL_REVIEW", "Under Review"),
    SUCCESS("SUCCESS", "Successful Wallet Credit"),
    REJECTED("REJECTED", "Payment Rejected")
}

enum class PaymentOrderStatus(
    val wireValue: String,
    val displayLabel: String
) {
    CREATED("created", "Created"),
    ACTIVE("active", "Active"),
    EXPIRED("expired", "Payment Session Expired"),
    RESTARTED("restarted", "Legacy Restarted"),
    EVIDENCE_SUBMITTED("evidence_submitted", "Verification in Progress"),
    MANUAL_REVIEW_PENDING("manual_review_pending", "Under Review"),
    UNDER_REVIEW("under_review", "Under Review"),
    VERIFIED("verified", "Successful"),
    REJECTED("rejected", "Rejected"),
    CANCELLED("cancelled", "Cancelled"),
    CREDITED("credited", "Successful");

    val isPayableNow: Boolean
        get() = this == ACTIVE

    val canSubmitShareEvidence: Boolean
        get() = this == ACTIVE

    val canSubmitAiGalleryEvidence: Boolean
        get() = this == EXPIRED

    /** Gallery upload is supported on active orders (normal manual review) and expired orders (support ticket). */
    val canSubmitGalleryEvidence: Boolean
        get() = this == ACTIVE || this == EXPIRED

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
    AI_ASSISTED_GALLERY("ai_assisted_gallery", "Gallery / Support Upload");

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
    val currency: String = "INR",
    val autoVerificationEnabled: Boolean = false,
    val allowedSettlementGraceSeconds: Int = 300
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
    val serverTimeAtFetchMs: Long? = null,
    val fetchedAtElapsedRealtimeMs: Long? = null,
    val restartedFromAt: String? = null,
    val slaLabel: String? = null,
    val rejectionReason: String? = null,
    val verifiedAt: String? = null,
    val creditedTransactionId: String? = null,
    val supportTicketId: String? = null,
    val evidenceCount: Int = 0,
    val createdAtLabel: String = "",
    val updatedAtLabel: String = "",
    val createdAtIso: String? = null,
    val reconciliationStatus: ReconciliationStatus? = null,
    val walletRestricted: Boolean = false,
    val latestSourceStatus: String? = null,
    val latestTimestampStatus: String? = null,
    val lastUpiPackage: String? = null,
    val attempts: List<PaymentAttempt> = emptyList(),
    val evidence: List<PaymentEvidenceRecord> = emptyList()
) {
    /** Best-known UPI package used for this order (kept for audit and support context). */
    val effectiveLastUpiPackage: String?
        get() = lastUpiPackage?.takeIf { it.isNotBlank() }
            ?: attempts.firstOrNull { !it.selectedUpiPackage.isNullOrBlank() }?.selectedUpiPackage
    val amountInr: Int get() = amount.toInt()

    /**
     * Authoritative estimated server timestamp using a monotonic uptime anchor when available,
     * so device wall-clock changes cannot extend or shorten the payment session countdown.
     */
    fun currentServerEpochMs(
        nowLocalMs: Long = System.currentTimeMillis(),
        nowElapsedRealtimeMs: Long? = safeElapsedRealtimeMs()
    ): Long {
        val anchorServer = serverTimeAtFetchMs
        val anchorElapsed = fetchedAtElapsedRealtimeMs
        if (anchorServer != null && anchorElapsed != null && nowElapsedRealtimeMs != null && nowElapsedRealtimeMs >= anchorElapsed) {
            return anchorServer + (nowElapsedRealtimeMs - anchorElapsed)
        }
        return nowLocalMs + serverOffsetMs
    }

    fun remainingSeconds(
        nowLocalMs: Long = System.currentTimeMillis(),
        nowElapsedRealtimeMs: Long? = safeElapsedRealtimeMs()
    ): Int {
        val estimatedServerNow = currentServerEpochMs(nowLocalMs, nowElapsedRealtimeMs)
        val diff = expiresAtEpochMs - estimatedServerNow
        return ((diff + 999L) / 1000L).toInt().coerceAtLeast(0)
    }

    fun isExpiredLocally(
        nowLocalMs: Long = System.currentTimeMillis(),
        nowElapsedRealtimeMs: Long? = safeElapsedRealtimeMs()
    ): Boolean =
        status == PaymentOrderStatus.EXPIRED ||
            (status == PaymentOrderStatus.RESTARTED && remainingSeconds(nowLocalMs, nowElapsedRealtimeMs) <= 0) ||
            (status.isPayableNow && remainingSeconds(nowLocalMs, nowElapsedRealtimeMs) <= 0)

    fun displayState(
        nowLocalMs: Long = System.currentTimeMillis(),
        nowElapsedRealtimeMs: Long? = safeElapsedRealtimeMs()
    ): PaymentDisplayState = when {
        status.isFinalSuccess -> PaymentDisplayState.SUCCESS
        status == PaymentOrderStatus.REJECTED || status == PaymentOrderStatus.CANCELLED -> PaymentDisplayState.REJECTED
        status == PaymentOrderStatus.MANUAL_REVIEW_PENDING || status == PaymentOrderStatus.UNDER_REVIEW -> PaymentDisplayState.MANUAL_REVIEW
        status == PaymentOrderStatus.EVIDENCE_SUBMITTED -> PaymentDisplayState.PENDING
        isExpiredLocally(nowLocalMs, nowElapsedRealtimeMs) -> PaymentDisplayState.EXPIRED
        status == PaymentOrderStatus.RESTARTED -> PaymentDisplayState.EXPIRED
        else -> PaymentDisplayState.ACTIVE
    }

    private companion object {
        fun safeElapsedRealtimeMs(): Long? =
            runCatching { android.os.SystemClock.elapsedRealtime() }.getOrNull()?.takeIf { it > 0L }
    }
}

@Immutable
data class IncomingEvidenceItem(
    val localPath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Int,
    val sha256Hex: String,
    val ocrSourcePath: String? = null,
    val compressionMetadata: ImageCompressionMetadata? = null
)

@Immutable
data class IncomingShareDraft(
    val items: List<IncomingEvidenceItem> = emptyList(),
    val textPayload: String? = null,
    val extractedUtrHint: String? = null,
    val extractedAmountHint: Double? = null,
    val extractedStatusHint: String? = null,
    val sourceResult: PaymentSourceResult? = null,
    val preliminaryAnalysis: HspvrsPipelineResult? = null,
    val receivedAtMs: Long = System.currentTimeMillis(),
    val rejectedReason: String? = null
) {
    val primaryFile: IncomingEvidenceItem? get() = items.firstOrNull()
    val hasValidContent: Boolean get() = items.isNotEmpty() || !textPayload.isNullOrBlank()
}

enum class HspvrsDecisionCode(val wireValue: String) {
    REJECTED("REJECTED"),
    MANUAL_REVIEW_PENDING("MANUAL_REVIEW_PENDING"),
    SESSION_EXPIRED("SESSION_EXPIRED"),
    SUCCESSFUL("SUCCESSFUL");

    companion object {
        fun fromWire(value: String?): HspvrsDecisionCode {
            val normalized = value?.trim()
            if (normalized.equals("EXPIRED_RESTART_REQUIRED", ignoreCase = true)) {
                return SESSION_EXPIRED
            }
            return entries.firstOrNull { it.wireValue.equals(normalized, ignoreCase = true) }
                ?: MANUAL_REVIEW_PENDING
        }
    }
}

@Immutable
data class HspvrsFinalDecision(
    val decision: HspvrsDecisionCode,
    val orderStatus: PaymentOrderStatus,
    val message: String,
    val analysisId: String? = null,
    val walletTransactionId: String? = null,
    val idempotentReplay: Boolean = false
)

@Immutable
sealed class EvidenceProcessingState {
    data object Idle : EvidenceProcessingState()
    data class Processing(
        val stageLabel: String,
        val orderCode: String? = null,
        val attemptCode: String? = null
    ) : EvidenceProcessingState()
}
