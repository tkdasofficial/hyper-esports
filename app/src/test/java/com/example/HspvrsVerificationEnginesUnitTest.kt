package com.example

import com.example.data.ai.AiSupportContext
import com.example.data.ai.LocalTemplateSupportEngine
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.hspvrs.AuthorizedPaymentApp
import com.example.data.payment.hspvrs.DefaultReceiptOcrProcessor
import com.example.data.payment.hspvrs.FieldStatus
import com.example.data.payment.hspvrs.FraudRiskAnalyzer
import com.example.data.payment.hspvrs.FraudRiskClassification
import com.example.data.payment.hspvrs.IntegrityAnalysisResult
import com.example.data.payment.hspvrs.OcrOutput
import com.example.data.payment.hspvrs.PaymentOrderMatcher
import com.example.data.payment.hspvrs.PaymentSourceDetector
import com.example.data.payment.hspvrs.PreliminaryConfidence
import com.example.data.payment.hspvrs.ReceiptAppFamily
import com.example.data.payment.hspvrs.ReceiptFieldExtractor
import com.example.data.payment.hspvrs.ReceiptIntegrityState
import com.example.data.payment.hspvrs.ReceiptPaymentStatus
import com.example.data.payment.hspvrs.SourceVerificationState
import com.example.data.payment.hspvrs.TimestampVerificationEngine
import com.example.data.payment.hspvrs.TimestampVerificationState
import com.example.data.payment.hspvrs.TransactionDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HspvrsVerificationEnginesUnitTest {

    private val pinnedRegistry = listOf(
        AuthorizedPaymentApp(
            packageName = "com.phonepe.app",
            appKey = "phonepe",
            displayName = "PhonePe",
            signingCertSha256 = listOf("AABBCCDD11223344")
        ),
        AuthorizedPaymentApp(
            packageName = "com.google.android.apps.nbu.paisa.user",
            appKey = "gpay",
            displayName = "Google Pay",
            signingCertSha256 = emptyList() // unpinned
        )
    )

    // --- Source Verification Tests ---

    @Test
    fun sourceDetector_verifiesAuthorizedDirectReferrerWithMatchingCert() {
        val result = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.phonepe.app",
            recentUsagePackage = null,
            usageAccessGranted = true,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { "AABBCCDD11223344" }
        )
        assertEquals(SourceVerificationState.SOURCE_VERIFIED, result.state)
        assertTrue(result.signatureVerified)
        assertEquals("PhonePe", result.matchedAppName)
    }

    @Test
    fun sourceDetector_marksUnverifiedWhenCertNotPinnedOrOnlyUsageSignal() {
        val unpinned = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.google.android.apps.nbu.paisa.user",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { "DEADBEEF" }
        )
        assertEquals(SourceVerificationState.SOURCE_UNVERIFIED, unpinned.state)
        assertFalse(unpinned.signatureVerified)

        // UsageStats alone (chooser obscured referrer) must NEVER produce SOURCE_VERIFIED
        val usageOnly = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.android.intentresolver",
            recentUsagePackage = "com.phonepe.app",
            usageAccessGranted = true,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { "AABBCCDD11223344" }
        )
        assertEquals(SourceVerificationState.SOURCE_UNVERIFIED, usageOnly.state)
    }

    @Test
    fun sourceDetector_failsWhenCertMismatchOrUnauthorizedApp() {
        val badCert = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.phonepe.app",
            recentUsagePackage = null,
            usageAccessGranted = true,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { "0000000000000000" }
        )
        assertEquals(SourceVerificationState.SOURCE_VERIFICATION_FAILED, badCert.state)

        val gallery = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.google.android.apps.photos",
            recentUsagePackage = null,
            usageAccessGranted = true,
            registry = pinnedRegistry
        )
        assertEquals(SourceVerificationState.SOURCE_UNAUTHORIZED, gallery.state)
        assertFalse(gallery.state.isEligibleForStandardSubmit)
    }

    @Test
    fun sourceDetector_distinguishesNotDetectableVsUnknown() {
        val obscured = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.android.intentresolver",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry
        )
        assertEquals(SourceVerificationState.SOURCE_NOT_DETECTABLE, obscured.state)

        val unknown = PaymentSourceDetector.evaluateSignals(
            referrerPackage = null,
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = pinnedRegistry
        )
        assertEquals(SourceVerificationState.SOURCE_UNKNOWN, unknown.state)
    }

    // --- OCR & Field Extraction Tests ---

    @Test
    fun ocrProcessor_isHonestWhenNoTextPayloadOrPdfTextAvailable() {
        val proc = DefaultReceiptOcrProcessor()
        val textOut = proc.extractText(null, null, "Paid ₹100 via PhonePe")
        assertEquals(FieldStatus.PRESENT, textOut.status)
        assertEquals("shared_text_payload", textOut.engineName)

        val missing = proc.extractText(null, null, null)
        assertEquals(FieldStatus.MISSING, missing.status)
    }

    @Test
    fun receiptExtractor_parsesPhonePeGpayBhimPaytmAndNeverFabricatesMissingFields() {
        val phonePe = ReceiptFieldExtractor.extract(
            OcrOutput(
                text = "Transaction Successful\nPaid to Hyper Esports\nmerchant.test@okaxis\n₹250.00\nUTR: 412345678901\n28 Dec 2026, 03:08 PM IST",
                engineName = "shared_text_payload",
                status = FieldStatus.PRESENT
            ),
            sourcePackage = "com.phonepe.app"
        )
        assertEquals(ReceiptAppFamily.PHONEPE, phonePe.appFamily)
        assertEquals(TransactionDirection.OUTGOING_DEBIT, phonePe.direction.value)
        assertEquals(ReceiptPaymentStatus.SUCCESS, phonePe.paymentStatus.value)
        assertEquals(250.0, phonePe.amount.value!!, 0.001)
        assertEquals("412345678901", phonePe.utrNumber.value)
        assertEquals("merchant.test@okaxis", phonePe.beneficiaryUpiId.value)
        assertEquals(FieldStatus.PRESENT, phonePe.transactionTimeUtcMs.status)

        val gpay = ReceiptFieldExtractor.extract(
            OcrOutput(
                text = "Google Pay\nPaid to: Hyper Esports\n****test@okaxis\nRs 100\nUPI transaction ID: TXN99887766",
                engineName = "shared_text_payload",
                status = FieldStatus.PRESENT
            ),
            sourcePackage = "com.google.android.apps.nbu.paisa.user"
        )
        assertEquals(ReceiptAppFamily.GOOGLE_PAY, gpay.appFamily)
        assertEquals(FieldStatus.NOT_SUPPORTED, gpay.beneficiaryUpiId.status)
        assertEquals("****test@okaxis", gpay.beneficiaryMaskedSuffix.value)
        assertEquals(FieldStatus.MISSING, gpay.transactionTimeUtcMs.status)
        assertNull(gpay.utrNumber.value)
        assertEquals("TXN99887766", gpay.upiTransactionId.value)

        val bhim = ReceiptFieldExtractor.extract(
            OcrOutput("BHIM\nMoney Sent\n₹50\nRRN: 123456789012\nFailed", "shared_text_payload", FieldStatus.PRESENT),
            sourcePackage = "in.org.npci.upiapp"
        )
        assertEquals(ReceiptAppFamily.BHIM, bhim.appFamily)
        assertEquals(ReceiptPaymentStatus.FAILED, bhim.paymentStatus.value)

        val paytm = ReceiptFieldExtractor.extract(
            OcrOutput("Paytm\nReceived from Friend\n₹500\nReversed", "shared_text_payload", FieldStatus.PRESENT),
            sourcePackage = "net.one97.paytm"
        )
        assertEquals(ReceiptAppFamily.PAYTM, paytm.appFamily)
        assertEquals(TransactionDirection.INCOMING_CREDIT, paytm.direction.value)
        assertEquals(ReceiptPaymentStatus.REVERSED, paytm.paymentStatus.value)
    }

    // --- Timestamp Verification Tests ---

    @Test
    fun timestampVerifier_coversAllCriticalWindowsAndClockSkew() {
        val created = TimestampVerificationEngine.parseToUtcMillis("2026-12-28T10:00:00Z")!!.epochMs
        val expires = created + 120_000L // 10:02:00Z
        val submitted = created + 180_000L // 10:03:00Z

        // 1. Valid in window
        val matched = TimestampVerificationEngine.verify(
            created, expires, created + 60_000L, submitted, serverTimeUtcMs = submitted
        )
        assertEquals(TimestampVerificationState.MATCHED, matched.state)

        // 2. Delayed settlement within 5-minute grace
        val delayed = TimestampVerificationEngine.verify(
            created, expires, expires + 120_000L, expires + 180_000L, serverTimeUtcMs = expires + 180_000L
        )
        assertEquals(TimestampVerificationState.WITHIN_ALLOWED_WINDOW, delayed.state)

        // 3. Before order creation
        val preOrder = TimestampVerificationEngine.verify(
            created, expires, created - 180_000L, submitted, serverTimeUtcMs = submitted
        )
        assertEquals(TimestampVerificationState.OUTSIDE_ALLOWED_WINDOW, preOrder.state)

        // 4. Future timestamp beyond clock-skew tolerance
        val future = TimestampVerificationEngine.verify(
            created, expires, submitted + 10 * 60_000L, submitted, serverTimeUtcMs = submitted
        )
        assertEquals(TimestampVerificationState.FUTURE_TIMESTAMP, future.state)

        // 5. Missing timestamp
        val missing = TimestampVerificationEngine.verify(
            created, expires, null, submitted, serverTimeUtcMs = submitted
        )
        assertEquals(TimestampVerificationState.TIMESTAMP_MISSING, missing.state)

        // 6. Late (>5 min, <=24h) -> manual review
        val lateReview = TimestampVerificationEngine.verify(
            created, expires, expires + 30 * 60_000L, expires + 31 * 60_000L, serverTimeUtcMs = expires + 31 * 60_000L
        )
        assertEquals(TimestampVerificationState.MANUAL_REVIEW, lateReview.state)

        // 7. IST timezone conversion sanity (+05:30)
        val ist = TimestampVerificationEngine.parseToUtcMillis("28 Dec 2026, 03:30 PM IST")
        val utc = TimestampVerificationEngine.parseToUtcMillis("2026-12-28T10:00:00Z")
        assertNotNull(ist)
        assertNotNull(utc)
        assertEquals(utc!!.epochMs, ist!!.epochMs)
    }

    // --- Order Matching & Fraud Risk Tests ---

    @Test
    fun matcherAndRisk_distinguishesCleanMatchFromFraudIndicators() {
        val createdIso = "2026-12-28T10:00:00Z"
        val createdMs = TimestampVerificationEngine.parseToUtcMillis(createdIso)!!.epochMs
        val order = PaymentOrder(
            id = "o1",
            orderCode = "ORD-1001",
            amount = 250.0,
            receiverName = "Hyper Esports",
            upiId = "merchant.test@okaxis",
            status = PaymentOrderStatus.ACTIVE,
            expiresAtIso = "2026-12-28T10:02:00Z",
            expiresAtEpochMs = createdMs + 120_000L,
            createdAtIso = createdIso
        )

        val verifiedSource = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.phonepe.app",
            recentUsagePackage = null,
            usageAccessGranted = true,
            registry = pinnedRegistry,
            installedChecker = { true },
            certHashLoader = { "AABBCCDD11223344" }
        )

        val cleanReceipt = ReceiptFieldExtractor.extract(
            OcrOutput(
                "Transaction Successful\nPaid to Hyper Esports\nmerchant.test@okaxis\n₹250.00\nUTR: 412345678901\n2026-12-28T10:01:00Z",
                "shared_text_payload",
                FieldStatus.PRESENT
            ),
            sourcePackage = "com.phonepe.app"
        )
        val cleanTs = TimestampVerificationEngine.verify(
            createdMs, createdMs + 120_000L, cleanReceipt.transactionTimeUtcMs.value, createdMs + 90_000L, createdMs + 90_000L
        )
        val cleanIntegrity = IntegrityAnalysisResult(ReceiptIntegrityState.INTEGRITY_NORMAL)
        val cleanMatch = PaymentOrderMatcher.match(order, cleanReceipt, cleanTs, cleanIntegrity)
        val cleanRisk = FraudRiskAnalyzer.evaluate(verifiedSource, cleanReceipt, cleanIntegrity, cleanTs, cleanMatch)

        assertEquals(FraudRiskClassification.LOW_RISK, cleanRisk.classification)
        assertEquals(PreliminaryConfidence.HIGH_CONFIDENCE, cleanRisk.confidence)
        // Mandatory: client analysis never bypasses server/manual review
        assertTrue(cleanRisk.requiresManualReview)

        // Duplicate UTR + wrong amount -> CRITICAL_RISK & FLAGGED
        val dupMatch = PaymentOrderMatcher.match(
            order.copy(amount = 500.0),
            cleanReceipt,
            cleanTs,
            IntegrityAnalysisResult(ReceiptIntegrityState.DUPLICATE_EVIDENCE, isDuplicateHash = true),
            knownUsedUtrs = setOf("412345678901")
        )
        val dupRisk = FraudRiskAnalyzer.evaluate(verifiedSource, cleanReceipt, IntegrityAnalysisResult(ReceiptIntegrityState.DUPLICATE_EVIDENCE, isDuplicateHash = true), cleanTs, dupMatch)
        assertEquals(FraudRiskClassification.CRITICAL_RISK, dupRisk.classification)
        assertEquals(PreliminaryConfidence.FLAGGED, dupRisk.confidence)
        assertTrue(dupRisk.indicators.contains("duplicate_utr_reference"))
        assertTrue(dupRisk.indicators.contains("amount_mismatch"))
    }

    // --- Friday Support Guardrail Tests ---

    @Test
    fun fridaySupport_explainsVerificationStatesAndNeverAutoCredits() {
        val engine = LocalTemplateSupportEngine()
        val ctx = AiSupportContext(
            playerName = "Test Player",
            ign = "TestIGN",
            walletTotalInr = 0,
            walletDepositInr = 0,
            walletWinningInr = 0,
            joinedMatchCount = 0,
            teamName = null,
            faqCount = 0,
            faqAnswers = emptyList()
        )
        val reply = engine.reply("duplicate utr and reconciliation pending on my receipt", ctx, emptyList())
        assertEquals("Payment Verification", reply.matchedTopic)
        assertTrue(reply.text.contains("cannot approve, credit, reverse", ignoreCase = true))
        assertTrue(reply.text.contains("Reconciliation Pending", ignoreCase = true))
    }
}
