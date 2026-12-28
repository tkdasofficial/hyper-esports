package com.example.data.payment.hspvrs

import com.example.data.payment.PaymentOrder
import com.example.data.supabase.SupabaseDateFormatter

/**
 * Coordinates the client-side preliminary H-SPVRS verification pipeline.
 *
 * Financial authority boundary:
 * - Client runs source check -> OCR/text extraction -> field parsing -> integrity analysis ->
 *   independent timestamp validation -> order matching -> risk classification.
 * - Result is marked `isClientPreliminary = true` and sent to Supabase for storage & review.
 * - Wallet credit, reconciliation confirmation, and fraud recovery happen EXCLUSIVELY on Supabase.
 */
class PaymentVerificationCoordinator(
    private val ocrProcessor: ReceiptOcrProcessor = DefaultReceiptOcrProcessor()
) {

    fun analyzeEvidence(
        source: PaymentSourceResult,
        localFilePath: String?,
        mimeType: String?,
        sha256Hex: String?,
        sharedTextPayload: String?,
        targetOrder: PaymentOrder? = null,
        knownDuplicateHashes: Set<String> = emptySet(),
        knownUsedUtrs: Set<String> = emptySet(),
        userEnteredUtr: String? = null,
        evidenceSubmittedAtUtcMs: Long = System.currentTimeMillis(),
        ocrFilePath: String? = localFilePath
    ): HspvrsPipelineResult {
        val ocrOutput = ocrProcessor.extractText(
            localFilePath = ocrFilePath ?: localFilePath,
            mimeType = mimeType,
            sharedTextPayload = sharedTextPayload
        )
        return runPipelineWithOcr(
            source = source,
            ocrOutput = ocrOutput,
            localFilePath = localFilePath,
            mimeType = mimeType,
            sha256Hex = sha256Hex,
            targetOrder = targetOrder,
            knownDuplicateHashes = knownDuplicateHashes,
            knownUsedUtrs = knownUsedUtrs,
            userEnteredUtr = userEnteredUtr,
            evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs
        )
    }

    suspend fun analyzeEvidenceAsync(
        source: PaymentSourceResult,
        localFilePath: String?,
        mimeType: String?,
        sha256Hex: String?,
        sharedTextPayload: String?,
        targetOrder: PaymentOrder? = null,
        knownDuplicateHashes: Set<String> = emptySet(),
        knownUsedUtrs: Set<String> = emptySet(),
        userEnteredUtr: String? = null,
        evidenceSubmittedAtUtcMs: Long = System.currentTimeMillis(),
        ocrFilePath: String? = localFilePath
    ): HspvrsPipelineResult {
        val ocrOutput = ocrProcessor.extractTextAsync(
            localFilePath = ocrFilePath ?: localFilePath,
            mimeType = mimeType,
            sharedTextPayload = sharedTextPayload
        )
        return runPipelineWithOcr(
            source = source,
            ocrOutput = ocrOutput,
            localFilePath = localFilePath,
            mimeType = mimeType,
            sha256Hex = sha256Hex,
            targetOrder = targetOrder,
            knownDuplicateHashes = knownDuplicateHashes,
            knownUsedUtrs = knownUsedUtrs,
            userEnteredUtr = userEnteredUtr,
            evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs
        )
    }

    private fun runPipelineWithOcr(
        source: PaymentSourceResult,
        ocrOutput: OcrOutput,
        localFilePath: String?,
        mimeType: String?,
        sha256Hex: String?,
        targetOrder: PaymentOrder?,
        knownDuplicateHashes: Set<String>,
        knownUsedUtrs: Set<String>,
        userEnteredUtr: String?,
        evidenceSubmittedAtUtcMs: Long
    ): HspvrsPipelineResult {
        val extracted = ReceiptFieldExtractor.extract(
            ocrOutput = ocrOutput,
            sourcePackage = source.detectedPackage,
            nowUtcMs = evidenceSubmittedAtUtcMs
        )
        val integrity = ReceiptIntegrityAnalyzer.analyze(
            localFilePath = localFilePath,
            mimeType = mimeType,
            sha256Hex = sha256Hex,
            knownDuplicateHashes = knownDuplicateHashes,
            extracted = extracted
        )

        val orderCreatedMs = (targetOrder?.createdAtIso ?: targetOrder?.createdAtLabel)
            ?.let { SupabaseDateFormatter.parseIsoToMillis(it) }
        val orderExpiresMs = targetOrder?.expiresAtEpochMs?.takeIf { it > 0L }
        val serverTimeMs = targetOrder?.currentServerEpochMs(nowLocalMs = evidenceSubmittedAtUtcMs)

        val timestamp = TimestampVerificationEngine.verify(
            orderCreatedAtUtcMs = orderCreatedMs,
            orderExpiresAtUtcMs = orderExpiresMs,
            transactionAtUtcMs = extracted.transactionTimeUtcMs.value,
            evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
            serverTimeUtcMs = serverTimeMs,
            transactionTimeSource = when {
                extracted.transactionTimeUtcMs.status == FieldStatus.PRESENT -> extracted.ocrEngine
                extracted.transactionTimeRaw.status == FieldStatus.PRESENT -> "unparseable_text"
                else -> "missing"
            }
        )

        val match = targetOrder?.let { order ->
            PaymentOrderMatcher.match(
                order = order,
                extracted = extracted,
                timestampResult = timestamp,
                integrityResult = integrity,
                knownUsedUtrs = knownUsedUtrs,
                userEnteredUtr = userEnteredUtr
            )
        }

        val risk = FraudRiskAnalyzer.evaluate(
            source = source,
            extracted = extracted,
            integrity = integrity,
            timestamp = timestamp,
            match = match
        )

        return HspvrsPipelineResult(
            source = source,
            extracted = extracted,
            integrity = integrity,
            timestamp = timestamp,
            match = match,
            risk = risk,
            isClientPreliminary = true
        )
    }
}

/**
 * Contract representing independent backend/provider confirmation.
 * Android NEVER implements a fake/local confirmation path.
 */
interface BackendPaymentConfirmationService {
    suspend fun fetchOrderReconciliation(orderId: String): ReconciliationRecord?
    suspend fun refreshWalletRestrictions(): WalletRestrictionSummary
}
