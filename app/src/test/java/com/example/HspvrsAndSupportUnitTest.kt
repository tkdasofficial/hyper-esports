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
        assertTrue(PaymentOrderStatus.RESTARTED.isPayableNow)
        assertFalse(PaymentOrderStatus.EXPIRED.isPayableNow)

        assertTrue(PaymentOrderStatus.EXPIRED.canRestart)
        assertFalse(PaymentOrderStatus.REJECTED.canRestart)
        assertFalse(PaymentOrderStatus.MANUAL_REVIEW_PENDING.canRestart)

        assertTrue(PaymentOrderStatus.ACTIVE.canSubmitShareEvidence)
        assertTrue(PaymentOrderStatus.RESTARTED.canSubmitShareEvidence)
        assertTrue(PaymentOrderStatus.EXPIRED.canSubmitShareEvidence)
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
    fun paymentOrder_remainingSecondsHonorsServerOffset() {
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
        assertEquals(60, activeOrder.remainingSeconds(nowLocalMs = now))
        assertFalse(activeOrder.isExpiredLocally(nowLocalMs = now))
        assertTrue(activeOrder.isExpiredLocally(nowLocalMs = now + 61_000L))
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
