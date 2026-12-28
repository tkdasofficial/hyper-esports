package com.example

import com.example.data.payment.HspvrsDecisionCode
import com.example.data.payment.PaymentAttempt
import com.example.data.payment.PaymentEntryConfig
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.hspvrs.AuthorizedPaymentApp
import com.example.data.payment.hspvrs.DefaultReceiptOcrProcessor
import com.example.data.payment.hspvrs.FieldStatus
import com.example.data.payment.hspvrs.PaymentOrderMatcher
import com.example.data.payment.hspvrs.PaymentSourceDetector
import com.example.data.payment.hspvrs.PaymentVerificationCoordinator
import com.example.data.payment.hspvrs.ReceiptAppFamily
import com.example.data.payment.hspvrs.ReceiptFieldExtractor
import com.example.data.payment.hspvrs.ReceiptIntegrityState
import com.example.data.payment.hspvrs.ReceiptPaymentStatus
import com.example.data.payment.hspvrs.ReceiptTextNormalizer
import com.example.data.payment.hspvrs.SourceVerificationState
import com.example.data.payment.hspvrs.TimestampVerificationEngine
import com.example.data.payment.hspvrs.TimestampVerificationState
import com.example.data.payment.hspvrs.IntegrityAnalysisResult
import com.example.data.payment.hspvrs.OcrOutput
import com.example.data.payment.hspvrs.TransactionDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exhaustive unit tests covering H-SPVRS Final Master Implementation rules:
 * - Exact 6 official UPI apps (zero invented com.jiopay)
 * - OCR extraction & normalization across all 6 apps + edge cases
 * - Source detection matrix (verified, unverified, unauthorized, unknown, chooser/no usage access, failed)
 * - Backend Case A / B / C decision matrix simulation, auto OFF, expiry guard, restart continuity, duplicates & idempotency
 */
class HspvrsFinalRulesUnitTest {

    private val expectedOfficialPackages = listOf(
        "in.org.npci.upiapp",
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "com.myairtelapp",
        "com.jio.myjio"
    )

    private val pinnedHash = "AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899"

    private fun testOrder(
        status: PaymentOrderStatus = PaymentOrderStatus.ACTIVE,
        amount: Double = 250.0,
        upiId: String = "merchant@okaxis",
        lastUpiPackage: String? = null,
        expiresAtEpochMs: Long = System.currentTimeMillis() + 120_000L,
        restartedFromAt: String? = null,
        attemptNumber: Int = 1
    ): PaymentOrder = PaymentOrder(
        id = "order-100",
        orderCode = "HYP-100",
        amount = amount,
        currency = "INR",
        receiverName = "Hyper Esports",
        upiId = upiId,
        status = status,
        attemptCount = attemptNumber,
        activeAttemptId = "att-$attemptNumber",
        activeAttemptCode = "HYP-100-A$attemptNumber",
        timeoutSeconds = 120,
        expiresAtIso = "2026-12-28T10:02:00Z",
        expiresAtEpochMs = expiresAtEpochMs,
        createdAtIso = "2026-12-28T10:00:00Z",
        createdAtLabel = "2026-12-28T10:00:00Z",
        restartedFromAt = restartedFromAt,
        lastUpiPackage = lastUpiPackage,
        attempts = listOf(
            PaymentAttempt(
                id = "att-$attemptNumber",
                attemptNumber = attemptNumber,
                attemptCode = "HYP-100-A$attemptNumber",
                selectedUpiPackage = lastUpiPackage,
                status = if (status == PaymentOrderStatus.EXPIRED) "expired" else "active",
                startedAt = "2026-12-28T10:00:00Z",
                expiresAt = "2026-12-28T10:02:00Z"
            )
        )
    )

    // ---------- 1. Official 6-App Registry ----------

    @Test
    fun fallbackRegistry_containsExactlyOfficialSixApps_andNoInventedJioPay() {
        val registry = PaymentSourceDetector.DEFAULT_FALLBACK_REGISTRY
        assertEquals(6, registry.size)
        assertEquals(expectedOfficialPackages.toSet(), registry.map { it.packageName }.toSet())
        assertEquals(6, registry.map { it.packageName }.distinct().size)
        assertFalse(registry.any { it.packageName == "com.jiopay" })
        assertEquals("Airtel Thanks / Payments", registry.first { it.packageName == "com.myairtelapp" }.displayName)
        assertEquals("MyJio / JioPay", registry.first { it.packageName == "com.jio.myjio" }.displayName)
    }

    // ---------- 2. OCR Extraction Across All 6 Apps & Normalization ----------

    @Test
    fun receiptExtractor_handlesAllSixOfficialApps() {
        val samples = listOf(
            Triple(
                "com.google.android.apps.nbu.paisa.user",
                ReceiptAppFamily.GOOGLE_PAY,
                "Google Pay\nPaid to Hyper Esports\n₹250.00\nCompleted\nUPI transaction ID: 600123456789\nTo: merchant@okaxis\n28 Dec 2026, 3:31 PM IST"
            ),
            Triple(
                "com.phonepe.app",
                ReceiptAppFamily.PHONEPE,
                "PhonePe\nTransaction Successful\nPaid to Hyper Esports\n₹250.00\nTo: merchant@okaxis\nUTR: 600123456790\n28 Dec 2026, 3:31 PM IST"
            ),
            Triple(
                "in.org.npci.upiapp",
                ReceiptAppFamily.BHIM,
                "BHIM NPCI\nMoney Sent\nPaid to Hyper Esports\nRs. 250.00\nTo: merchant@okaxis\nRRN: 600123456791\n28 Dec 2026, 3:31 PM IST"
            ),
            Triple(
                "net.one97.paytm",
                ReceiptAppFamily.PAYTM,
                "Paytm\nPaid Successfully\nPaid to Hyper Esports\n₹250.00\nTo: merchant@okaxis\nUPI Ref No: 600123456792\n28 Dec 2026, 3:31 PM IST"
            ),
            Triple(
                "com.myairtelapp",
                ReceiptAppFamily.AIRTEL_PAYMENTS,
                "Airtel Thanks\nPayment Successful\nPaid to Hyper Esports\nINR 250.00\nTo: merchant@okaxis\nUTR: 600123456793\n28 Dec 2026, 3:31 PM IST"
            ),
            Triple(
                "com.jio.myjio",
                ReceiptAppFamily.JIOPAY,
                "MyJio JioPay\nPayment Successful\nPaid to Hyper Esports\n₹250.00\nTo: merchant@okaxis\nUTR: 600123456794\n28 Dec 2026, 3:31 PM IST"
            )
        )

        samples.forEach { (pkg, expectedFamily, rawText) ->
            val normalized = ReceiptTextNormalizer.normalize(rawText)
            val ocr = OcrOutput(normalized, "test_ocr", FieldStatus.PRESENT)
            val extracted = ReceiptFieldExtractor.extract(ocr, sourcePackage = pkg)
            assertEquals("App family mismatch for $pkg", expectedFamily, extracted.appFamily)
            assertEquals("Direction mismatch for $pkg", TransactionDirection.OUTGOING_DEBIT, extracted.direction.value)
            assertEquals("Status mismatch for $pkg", ReceiptPaymentStatus.SUCCESS, extracted.paymentStatus.value)
            assertEquals("Amount mismatch for $pkg", 250.0, extracted.amount.value ?: -1.0, 0.001)
            assertEquals("UPI mismatch for $pkg", "merchant@okaxis", extracted.beneficiaryUpiId.value)
            assertEquals("Reference missing for $pkg", FieldStatus.PRESENT, extracted.bestReference?.let { FieldStatus.PRESENT })
        }
    }

    @Test
    fun textNormalizer_repairsOcrConfusionsOnlyInsideExplicitUtrToken() {
        val raw = "Google Pay\nPaid to Hyper\n₹250.00\nUTR: 6001O2I3l456\nORDER INFO"
        val normalized = ReceiptTextNormalizer.normalize(raw)
        assertTrue(normalized.contains("UTR: 600102131456"))
        // Non-UTR words must NOT be mangled
        assertTrue(normalized.contains("ORDER INFO"))
    }

    @Test
    fun receiptExtractor_handlesMissingUtr_maskedUpi_wrongAmount_unreadableText() {
        val missingUtrText = "Paid to Hyper\n₹250.00\nCompleted\nTo: ****axis@okaxis"
        val extracted = ReceiptFieldExtractor.extract(
            OcrOutput(ReceiptTextNormalizer.normalize(missingUtrText), "test_ocr", FieldStatus.PRESENT)
        )
        assertEquals(FieldStatus.MISSING, extracted.utrNumber.status)
        assertEquals(FieldStatus.NOT_SUPPORTED, extracted.beneficiaryUpiId.status)
        assertEquals(FieldStatus.PRESENT, extracted.beneficiaryMaskedSuffix.status)
        assertNull(extracted.bestReference)

        val order = testOrder(amount = 500.0)
        val ts = TimestampVerificationEngine.verify(
            orderCreatedAtUtcMs = 1_000_000L,
            orderExpiresAtUtcMs = 1_120_000L,
            transactionAtUtcMs = null,
            evidenceSubmittedAtUtcMs = 1_060_000L
        )
        val match = PaymentOrderMatcher.match(
            order = order,
            extracted = extracted,
            timestampResult = ts,
            integrityResult = IntegrityAnalysisResult(ReceiptIntegrityState.INTEGRITY_NORMAL),
            knownUsedUtrs = emptySet(),
            userEnteredUtr = null
        )
        assertEquals(false, match.amountMatches)
        assertFalse(match.utrPresent)
        assertEquals(TimestampVerificationState.TIMESTAMP_MISSING, match.timestampState)

        val unreadable = ReceiptFieldExtractor.extract(
            OcrOutput(null, "mlkit_latin_offline", FieldStatus.UNREADABLE, note = "Image too blurry")
        )
        assertEquals(FieldStatus.UNREADABLE, unreadable.amount.status)
        assertEquals(FieldStatus.UNREADABLE, unreadable.utrNumber.status)
    }

    // ---------- 3. Source Detection Matrix ----------

    @Test
    fun sourceDetection_classifiesAllStatesAccurately() {
        val pinnedRegistry = listOf(
            AuthorizedPaymentApp(
                packageName = "com.google.android.apps.nbu.paisa.user",
                appKey = "gpay",
                displayName = "Google Pay",
                signingCertSha256 = listOf(pinnedHash)
            )
        )

        // Direct referrer + matching cert hash -> SOURCE_VERIFIED
        val verified = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.google.android.apps.nbu.paisa.user",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { pinnedHash }
        )
        assertEquals(SourceVerificationState.SOURCE_VERIFIED, verified.state)

        // Direct referrer + unpinned registry -> SOURCE_UNVERIFIED (safe manual review)
        val unpinned = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.phonepe.app",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = PaymentSourceDetector.DEFAULT_FALLBACK_REGISTRY,
            installedChecker = { true },
            certHashLoader = { null }
        )
        assertEquals(SourceVerificationState.SOURCE_UNVERIFIED, unpinned.state)

        // Unauthorized app (e.g., WhatsApp / Gallery) -> SOURCE_UNAUTHORIZED
        val unauthorized = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.whatsapp",
            recentUsagePackage = null,
            usageAccessGranted = true,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { pinnedHash }
        )
        assertEquals(SourceVerificationState.SOURCE_UNAUTHORIZED, unauthorized.state)

        // Missing referrer & missing usage -> SOURCE_UNKNOWN
        val unknown = PaymentSourceDetector.evaluateSignals(
            referrerPackage = null,
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry
        )
        assertEquals(SourceVerificationState.SOURCE_UNKNOWN, unknown.state)

        // Chooser obscured referrer & Usage Access denied -> SOURCE_NOT_DETECTABLE
        val chooserDenied = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.android.intentresolver",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry
        )
        assertEquals(SourceVerificationState.SOURCE_NOT_DETECTABLE, chooserDenied.state)

        // Wrong signing cert -> SOURCE_VERIFICATION_FAILED
        val badCert = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.google.android.apps.nbu.paisa.user",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { "0000000000000000000000000000000000000000000000000000000000000000" }
        )
        assertEquals(SourceVerificationState.SOURCE_VERIFICATION_FAILED, badCert.state)

        // Package not installed -> SOURCE_VERIFICATION_FAILED
        val notInstalled = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.google.android.apps.nbu.paisa.user",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry,
            installedChecker = { false },
            certHashLoader = { pinnedHash }
        )
        assertEquals(SourceVerificationState.SOURCE_VERIFICATION_FAILED, notInstalled.state)
    }

    // ---------- 4. Decision Matrix Contract (Case A / B / C / Single-Session Expiry / Duplicates / Idempotency) ----------

    private fun evaluateDecisionContract(
        order: PaymentOrder,
        sourceState: SourceVerificationState,
        sourceInActiveRegistry: Boolean,
        autoVerificationEnabled: Boolean,
        detailsAllMatch: Boolean,
        duplicateUtr: Boolean = false,
        duplicateHash: Boolean = false,
        walletRestricted: Boolean = false,
        alreadyCredited: Boolean = false,
        evidenceRoute: com.example.data.payment.PaymentEvidenceRoute = com.example.data.payment.PaymentEvidenceRoute.SHARE_RECEIPT,
        evidenceSubmittedBeforeExpiry: Boolean = false,
        txCompletedBeforeExpiry: Boolean = false
    ): HspvrsDecisionCode {
        if (alreadyCredited) return HspvrsDecisionCode.SUCCESSFUL
        if (!sourceInActiveRegistry || sourceState in setOf(
                SourceVerificationState.SOURCE_UNAUTHORIZED,
                SourceVerificationState.SOURCE_VERIFICATION_FAILED,
                SourceVerificationState.SOURCE_UNKNOWN,
                SourceVerificationState.SOURCE_NOT_DETECTABLE
            )
        ) {
            return HspvrsDecisionCode.REJECTED
        }
        val sessionExpired = order.status == PaymentOrderStatus.EXPIRED || order.isExpiredLocally()
        if (sessionExpired) {
            if (evidenceRoute == com.example.data.payment.PaymentEvidenceRoute.AI_ASSISTED_GALLERY) {
                return HspvrsDecisionCode.MANUAL_REVIEW_PENDING
            }
            if (!evidenceSubmittedBeforeExpiry && !txCompletedBeforeExpiry) {
                return HspvrsDecisionCode.SESSION_EXPIRED
            }
        }
        if (sourceState != SourceVerificationState.SOURCE_VERIFIED ||
            !autoVerificationEnabled ||
            !detailsAllMatch ||
            duplicateUtr ||
            duplicateHash ||
            walletRestricted
        ) {
            return HspvrsDecisionCode.MANUAL_REVIEW_PENDING
        }
        return HspvrsDecisionCode.SUCCESSFUL
    }

    @Test
    fun decisionMatrix_enforcesCaseA_CaseB_CaseC_SingleSessionExpiry_Duplicates_And_Idempotency() {
        val activeOrder = testOrder(status = PaymentOrderStatus.ACTIVE)
        val expiredOrder = testOrder(status = PaymentOrderStatus.EXPIRED, expiresAtEpochMs = System.currentTimeMillis() - 5_000L)

        // Case A: Source mismatch -> immediate REJECTED (even if auto is ON & details match)
        assertEquals(
            HspvrsDecisionCode.REJECTED,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_UNAUTHORIZED, false, true, true)
        )

        // New share_receipt evidence after expiry without pre-expiry tx/submission -> SESSION_EXPIRED (no restart)
        assertEquals(
            HspvrsDecisionCode.SESSION_EXPIRED,
            evaluateDecisionContract(expiredOrder, SourceVerificationState.SOURCE_VERIFIED, true, true, true)
        )

        // Evidence submitted before expiry, processed after expiry -> continues processing (not rejected as expired)
        assertEquals(
            HspvrsDecisionCode.SUCCESSFUL,
            evaluateDecisionContract(
                expiredOrder,
                SourceVerificationState.SOURCE_VERIFIED,
                true,
                true,
                true,
                evidenceSubmittedBeforeExpiry = true
            )
        )

        // UPI transaction completed before expiry, verified after expiry -> continues processing
        assertEquals(
            HspvrsDecisionCode.SUCCESSFUL,
            evaluateDecisionContract(
                expiredOrder,
                SourceVerificationState.SOURCE_VERIFIED,
                true,
                true,
                true,
                txCompletedBeforeExpiry = true
            )
        )

        // Friday escalation (ai_assisted_gallery) on expired order -> MANUAL_REVIEW_PENDING (never auto-credited)
        assertEquals(
            HspvrsDecisionCode.MANUAL_REVIEW_PENDING,
            evaluateDecisionContract(
                expiredOrder,
                SourceVerificationState.SOURCE_VERIFIED,
                true,
                true,
                true,
                evidenceRoute = com.example.data.payment.PaymentEvidenceRoute.AI_ASSISTED_GALLERY
            )
        )

        // Case B1: Auto OFF -> MANUAL_REVIEW_PENDING
        assertEquals(
            HspvrsDecisionCode.MANUAL_REVIEW_PENDING,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_VERIFIED, true, false, true)
        )

        // Case B2: Unpinned SOURCE_UNVERIFIED -> MANUAL_REVIEW_PENDING (never auto-credited)
        assertEquals(
            HspvrsDecisionCode.MANUAL_REVIEW_PENDING,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_UNVERIFIED, true, true, true)
        )

        // Case B3: Detail mismatch -> MANUAL_REVIEW_PENDING
        assertEquals(
            HspvrsDecisionCode.MANUAL_REVIEW_PENDING,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_VERIFIED, true, true, false)
        )

        // Case B4: Duplicate UTR / Duplicate hash / Restricted wallet -> MANUAL_REVIEW_PENDING
        assertEquals(
            HspvrsDecisionCode.MANUAL_REVIEW_PENDING,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_VERIFIED, true, true, true, duplicateUtr = true)
        )
        assertEquals(
            HspvrsDecisionCode.MANUAL_REVIEW_PENDING,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_VERIFIED, true, true, true, duplicateHash = true)
        )
        assertEquals(
            HspvrsDecisionCode.MANUAL_REVIEW_PENDING,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_VERIFIED, true, true, true, walletRestricted = true)
        )

        // Case C: Source verified + all matched + auto ON -> SUCCESSFUL
        assertEquals(
            HspvrsDecisionCode.SUCCESSFUL,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_VERIFIED, true, true, true)
        )

        // Idempotent replay -> SUCCESSFUL (never double credit)
        assertEquals(
            HspvrsDecisionCode.SUCCESSFUL,
            evaluateDecisionContract(activeOrder, SourceVerificationState.SOURCE_VERIFIED, true, true, false, alreadyCredited = true)
        )
    }

    @Test
    fun timestampEngine_keepsPreExpiryTransactionMatchedWhenVerifiedAfterExpiry() {
        val created = 1_750_000_000_000L
        val expires = created + 120_000L
        val txAt = created + 90_000L // paid before session expiry
        val evidenceSubmittedAt = expires + 60_000L // submitted 1 min after expiry
        val serverVerifiedAt = expires + 300_000L // verified 5 min after expiry

        val res = TimestampVerificationEngine.verify(
            orderCreatedAtUtcMs = created,
            orderExpiresAtUtcMs = expires,
            transactionAtUtcMs = txAt,
            evidenceSubmittedAtUtcMs = evidenceSubmittedAt,
            serverTimeUtcMs = serverVerifiedAt
        )
        assertEquals(TimestampVerificationState.MATCHED, res.state)
    }

    @Test
    fun legacyRestartedOrder_isNotPayableAndDisplaysExpiredWhilePreservingAuditFields() {
        val legacy = testOrder(
            status = PaymentOrderStatus.RESTARTED,
            lastUpiPackage = "com.phonepe.app",
            restartedFromAt = "2026-12-28T10:05:00Z",
            attemptNumber = 2
        )
        assertEquals("HYP-100", legacy.orderCode)
        assertEquals("HYP-100-A2", legacy.activeAttemptCode)
        assertEquals("com.phonepe.app", legacy.effectiveLastUpiPackage)
        assertFalse(legacy.status.isPayableNow)
        assertFalse(legacy.status.canSubmitShareEvidence)
        assertEquals(com.example.data.payment.PaymentDisplayState.EXPIRED, legacy.displayState())
    }

    @Test
    fun configDefaults_autoVerificationIsDisabledByDefault() {
        val cfg = PaymentEntryConfig()
        assertFalse(cfg.autoVerificationEnabled)
        assertEquals(300, cfg.allowedSettlementGraceSeconds)
    }

    @Test
    fun syncCoordinator_sharedTextPayloadRunsThroughNormalizer() {
        val source = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.google.android.apps.nbu.paisa.user",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = PaymentSourceDetector.DEFAULT_FALLBACK_REGISTRY
        )
        val result = PaymentVerificationCoordinator(DefaultReceiptOcrProcessor()).analyzeEvidence(
            source = source,
            localFilePath = null,
            mimeType = null,
            sha256Hex = null,
            sharedTextPayload = "Google Pay\nPaid to Hyper Esports\n₹250.00\nCompleted\nUTR: 6001O2I3l456\nTo: merchant@okaxis",
            targetOrder = testOrder()
        )
        assertEquals("600102131456", result.extracted.utrNumber.value)
        assertEquals(250.0, result.extracted.amount.value ?: -1.0, 0.001)
    }
}
