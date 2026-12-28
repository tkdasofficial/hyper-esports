package com.example

import com.example.data.ai.SupportFormType
import com.example.data.payment.PaymentEvidenceStorage
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.QrCodeGenerator
import com.example.data.payment.UpiUriBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HspvrsAndSupportUnitTest {

    @Test
    fun upiUriBuilder_buildsCanonicalUriWithSanitizedRefAndExactAmount() {
        val uri = UpiUriBuilder.buildPayUri(
            upiId = "merchant.test@okbank",
            receiverName = "Test Merchant",
            amount = 250.0,
            transactionRef = "ORD-1234 ATT#2!"
        )
        assertNotNull(uri)
        assertTrue(uri!!.startsWith("upi://pay?"))
        assertTrue(uri.contains("pa=merchant.test%40okbank"))
        assertTrue(uri.contains("pn=Test%20Merchant"))
        assertTrue(uri.contains("am=250.00"))
        assertTrue(uri.contains("cu=INR"))
        assertTrue(uri.contains("tr=ORD-1234ATT2"))
        assertFalse(uri.contains(" "))
    }

    @Test
    fun upiUriBuilder_rejectsInvalidInputs() {
        assertNull(UpiUriBuilder.buildPayUri("invalid-upi", "Name", 100.0, "REF123"))
        assertNull(UpiUriBuilder.buildPayUri("valid@bank", "", 100.0, "REF123"))
        assertNull(UpiUriBuilder.buildPayUri("valid@bank", "Name", 0.0, "REF123"))
        assertNull(UpiUriBuilder.buildPayUri("valid@bank", "Name", -5.0, "REF123"))
        assertNull(UpiUriBuilder.buildPayUri("valid@bank", "Name", 50.0, "!!!"))
    }

    @Test
    fun upiUriBuilder_extractsUtrHintFromSharedText() {
        assertEquals("412345678901", UpiUriBuilder.extractUtrHint("Paid Rs 100. UTR: 412345678901"))
        assertEquals("987654321012", UpiUriBuilder.extractUtrHint("UPI transaction ref no 987654321012 done"))
        assertEquals("112233445566", UpiUriBuilder.extractUtrHint("Receipt 112233445566 confirmed"))
        assertNull(UpiUriBuilder.extractUtrHint("No reference number here"))
        assertNull(UpiUriBuilder.extractUtrHint(""))
    }

    @Test
    fun qrCodeGenerator_encodesSquareMatrixAndRejectsInvalidPayload() {
        val dims = QrCodeGenerator.encodeMatrix("upi://pay?pa=test@bank&pn=Test&am=10.00&cu=INR&tr=REF1", 256)
        assertNotNull(dims)
        assertEquals(dims!!.first, dims.second)
        assertEquals(256, dims.first)
        assertNull(QrCodeGenerator.encodeMatrix("", 256))
        assertNull(QrCodeGenerator.encodeMatrix("hello", 32))
    }

    @Test
    fun paymentEvidenceStorage_sniffsMagicBytesAccurately() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val webp = "RIFF1234WEBPxxxx".toByteArray()
        val pdf = "%PDF-1.7\n".toByteArray()
        val fake = "not an image file".toByteArray()

        assertEquals("image/png", PaymentEvidenceStorage.sniffMimeType(png))
        assertEquals("image/jpeg", PaymentEvidenceStorage.sniffMimeType(jpeg))
        assertEquals("image/webp", PaymentEvidenceStorage.sniffMimeType(webp))
        assertEquals("application/pdf", PaymentEvidenceStorage.sniffMimeType(pdf))
        assertNull(PaymentEvidenceStorage.sniffMimeType(fake))
        assertEquals(1 * 1024 * 1024, PaymentEvidenceStorage.MAX_SUPPORT_IMAGE_BYTES)
        assertEquals(setOf("image/jpeg", "image/png"), PaymentEvidenceStorage.SUPPORT_ALLOWED_MIMES)
    }

    @Test
    fun paymentEvidenceStorage_computesExpectedSha256Hex() {
        val hash = PaymentEvidenceStorage.sha256Hex("abc".toByteArray())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
    }

    @Test
    fun paymentOrderStatus_enforcesStrictRoutePermissions() {
        assertTrue(PaymentOrderStatus.ACTIVE.isPayableNow)
        assertFalse(PaymentOrderStatus.RESTARTED.isPayableNow)
        assertFalse(PaymentOrderStatus.EXPIRED.isPayableNow)

        assertTrue(PaymentOrderStatus.ACTIVE.canSubmitShareEvidence)
        assertFalse(PaymentOrderStatus.RESTARTED.canSubmitShareEvidence)
        assertFalse(PaymentOrderStatus.EXPIRED.canSubmitShareEvidence)
        assertFalse(PaymentOrderStatus.REJECTED.canSubmitShareEvidence)
        assertFalse(PaymentOrderStatus.CREDITED.canSubmitShareEvidence)

        assertTrue(PaymentOrderStatus.EXPIRED.canSubmitAiGalleryEvidence)
        assertFalse(PaymentOrderStatus.ACTIVE.canSubmitAiGalleryEvidence)
        assertFalse(PaymentOrderStatus.REJECTED.canSubmitAiGalleryEvidence)

        assertTrue(PaymentOrderStatus.MANUAL_REVIEW_PENDING.isInReview)
        assertTrue(PaymentOrderStatus.UNDER_REVIEW.isInReview)
        assertTrue(PaymentOrderStatus.CREDITED.isFinalSuccess)
        assertTrue(PaymentOrderStatus.VERIFIED.isFinalSuccess)
    }

    @Test
    fun paymentOrder_remainingSecondsHonorsServerOffsetAndMonotonicAnchor() {
        val now = 1_700_000_000_000L
        val activeOrder = PaymentOrder(
            id = "o1",
            orderCode = "ORD-1",
            amount = 100.0,
            receiverName = "Receiver",
            status = PaymentOrderStatus.ACTIVE,
            expiresAtIso = "",
            expiresAtEpochMs = now + 90_000L,
            serverOffsetMs = 30_000L // server clock 30s ahead -> only 60s remaining
        )
        assertEquals(60, activeOrder.remainingSeconds(nowLocalMs = now, nowElapsedRealtimeMs = null))
        assertFalse(activeOrder.isExpiredLocally(nowLocalMs = now, nowElapsedRealtimeMs = null))
        assertTrue(activeOrder.isExpiredLocally(nowLocalMs = now + 61_000L, nowElapsedRealtimeMs = null))

        // Monotonic uptime anchor resists device wall-clock rollback or forward jumps
        val anchored = activeOrder.copy(
            serverTimeAtFetchMs = now,
            fetchedAtElapsedRealtimeMs = 10_000L,
            expiresAtEpochMs = now + 120_000L
        )
        // Wall clock rolled back by 1 hour, but 30s of monotonic uptime elapsed -> 90s remain
        assertEquals(
            90,
            anchored.remainingSeconds(
                nowLocalMs = now - 3_600_000L,
                nowElapsedRealtimeMs = 40_000L
            )
        )
        // Wall clock pushed forward by 1 hour, but only 10s of monotonic uptime elapsed -> 110s remain
        assertEquals(
            110,
            anchored.remainingSeconds(
                nowLocalMs = now + 3_600_000L,
                nowElapsedRealtimeMs = 20_000L
            )
        )
        // Monotonic uptime crosses expiry -> expired even if device clock moved backwards
        assertTrue(
            anchored.isExpiredLocally(
                nowLocalMs = now - 3_600_000L,
                nowElapsedRealtimeMs = 131_000L
            )
        )
    }

    @Test
    fun paymentDisplayState_andDecisionCodeMapping_coverAllSixStates() {
        val now = 1_700_000_000_000L
        fun orderWith(status: PaymentOrderStatus, expiresAtMs: Long = now + 60_000L) = PaymentOrder(
            id = "o-${status.wireValue}",
            orderCode = "ORD-1",
            amount = 100.0,
            receiverName = "Receiver",
            status = status,
            expiresAtIso = "",
            expiresAtEpochMs = expiresAtMs
        )

        assertEquals(com.example.data.payment.PaymentDisplayState.ACTIVE, orderWith(PaymentOrderStatus.ACTIVE).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.EXPIRED, orderWith(PaymentOrderStatus.ACTIVE, now - 1_000L).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.EXPIRED, orderWith(PaymentOrderStatus.EXPIRED).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.EXPIRED, orderWith(PaymentOrderStatus.RESTARTED).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.PENDING, orderWith(PaymentOrderStatus.EVIDENCE_SUBMITTED).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.MANUAL_REVIEW, orderWith(PaymentOrderStatus.MANUAL_REVIEW_PENDING).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.MANUAL_REVIEW, orderWith(PaymentOrderStatus.UNDER_REVIEW).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.SUCCESS, orderWith(PaymentOrderStatus.VERIFIED).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.SUCCESS, orderWith(PaymentOrderStatus.CREDITED).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.REJECTED, orderWith(PaymentOrderStatus.REJECTED).displayState(now, null))
        assertEquals(com.example.data.payment.PaymentDisplayState.REJECTED, orderWith(PaymentOrderStatus.CANCELLED).displayState(now, null))

        assertEquals(
            com.example.data.payment.HspvrsDecisionCode.SESSION_EXPIRED,
            com.example.data.payment.HspvrsDecisionCode.fromWire("SESSION_EXPIRED")
        )
        assertEquals(
            com.example.data.payment.HspvrsDecisionCode.SESSION_EXPIRED,
            com.example.data.payment.HspvrsDecisionCode.fromWire("EXPIRED_RESTART_REQUIRED")
        )
    }

    @Test
    fun supportFormType_parsesWireValuesSafely() {
        assertEquals(SupportFormType.SUPPORT_TICKET, SupportFormType.fromWire("support_ticket"))
        assertEquals(SupportFormType.BUG_REPORT, SupportFormType.fromWire("BUG_REPORT"))
        assertEquals(SupportFormType.PAYMENT_EVIDENCE_REVIEW, SupportFormType.fromWire("payment_evidence_review"))
        assertEquals(SupportFormType.NONE, SupportFormType.fromWire("unknown"))
        assertEquals(SupportFormType.NONE, SupportFormType.fromWire(null))
    }
}
