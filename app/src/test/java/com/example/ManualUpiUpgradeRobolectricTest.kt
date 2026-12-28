package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.payment.ImageCompressionResult
import com.example.data.payment.IncomingEvidenceItem
import com.example.data.payment.PaymentEvidenceStorage
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.QrCodeGenerator
import com.example.data.payment.ReceiptImageCompressor
import com.example.data.payment.UpiAppDetector
import com.example.data.payment.UpiLaunchResult
import com.example.data.payment.UpiUriBuilder
import com.example.data.payment.hspvrs.FieldStatus
import com.example.data.payment.hspvrs.OcrOutput
import com.example.data.payment.hspvrs.OcrProcessingStatus
import com.example.data.payment.hspvrs.ReceiptAppFamily
import com.example.data.payment.hspvrs.ReceiptFieldExtractor
import com.example.data.payment.hspvrs.ReceiptPaymentStatus
import com.example.ui.screens.PaymentOrderScreen
import com.example.ui.theme.HyperEsportsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/**
 * Comprehensive verification suite for the 100% Manual QR + UPI Payment System Upgrade.
 *
 * NOTE: External UPI app handoff (Google Pay / PhonePe / Paytm / BHIM) cannot be executed
 * end-to-end inside Robolectric and still requires real-device validation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class ManualUpiUpgradeRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    // ------------------------------------------------------------------
    // 1. Order Lifecycle & Manual-Only Status Rules
    // ------------------------------------------------------------------

    @Test
    fun activeOrderAllowsBothGalleryAndShareWhileExpiredAllowsSupportGalleryOnly() {
        assertTrue(PaymentOrderStatus.ACTIVE.canSubmitGalleryEvidence)
        assertTrue(PaymentOrderStatus.ACTIVE.canSubmitShareEvidence)
        assertFalse(PaymentOrderStatus.ACTIVE.canSubmitAiGalleryEvidence)

        assertTrue(PaymentOrderStatus.EXPIRED.canSubmitGalleryEvidence)
        assertTrue(PaymentOrderStatus.EXPIRED.canSubmitAiGalleryEvidence)
        assertFalse(PaymentOrderStatus.EXPIRED.canSubmitShareEvidence)

        assertFalse(PaymentOrderStatus.REJECTED.canSubmitGalleryEvidence)
        assertFalse(PaymentOrderStatus.CREDITED.canSubmitGalleryEvidence)
        assertFalse(PaymentOrderStatus.MANUAL_REVIEW_PENDING.canSubmitGalleryEvidence)
    }

    // ------------------------------------------------------------------
    // 2. UPI URI Builder, Validator & Safe Launch Handling
    // ------------------------------------------------------------------

    @Test
    fun upiUriBuilderValidatesAndSanitizesInputs() {
        assertTrue(UpiUriBuilder.isValidUpiId("merchant.hyper@okaxis"))
        assertFalse(UpiUriBuilder.isValidUpiId("invalid-upi-id"))
        assertFalse(UpiUriBuilder.isValidUpiId("   "))

        val uri = UpiUriBuilder.buildPayUri(
            upiId = "hyper@icici",
            receiverName = "Hyper\neSports\tOfficial",
            amount = 250.0,
            transactionRef = "ATT_1001!",
            note = "Wallet\r\nDeposit"
        )
        assertNotNull(uri)
        assertTrue(UpiUriBuilder.isValidPayUri(uri))
        assertTrue(uri!!.contains("am=250.00"))
        assertTrue(uri.contains("cu=INR"))
        assertTrue(uri.contains("tr=ATT_1001"))
        assertFalse(uri.contains("\n"))
        assertFalse(uri.contains("\r"))

        assertNull(UpiUriBuilder.buildPayUri("bad", "Hyper", 100.0, "REF1"))
        assertNull(UpiUriBuilder.buildPayUri("hyper@icici", "Hyper", 0.0, "REF1"))
        assertNull(UpiUriBuilder.buildPayUri("hyper@icici", "", 100.0, "REF1"))
        assertFalse(UpiUriBuilder.isValidPayUri("https://evil.example/pay?pa=x&am=1&cu=INR"))
    }

    @Test
    fun qrCodeRoundTripMatchesGeneratedUpiUri() {
        val uri = UpiUriBuilder.buildPayUri("hyper@icici", "Hyper eSports", 150.0, "ORD991")!!
        val matrix = QrCodeGenerator.encodeBitMatrix(uri, size = 256)
        assertNotNull(matrix)
        val decoded = QrCodeGenerator.decodeBitMatrix(matrix!!)
        assertEquals(uri, decoded)
    }

    @Test
    fun upiLaunchDetailedReportsInvalidUriAndMissingAppGracefully() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        val invalidRes = UpiAppDetector.launchUpiPayDetailed(ctx, "not-a-upi-uri", null)
        assertTrue(invalidRes is UpiLaunchResult.InvalidUri)

        val validUri = UpiUriBuilder.buildPayUri("hyper@icici", "Hyper eSports", 100.0, "ORD123")!!
        val missingRes = UpiAppDetector.launchUpiPayDetailed(ctx, validUri, "com.example.nonexistent.upi")
        assertTrue(missingRes is UpiLaunchResult.AppNotInstalled)
        assertFalse(UpiAppDetector.launchUpiPay(ctx, validUri, "com.example.nonexistent.upi"))
    }

    @Test
    fun upiAppDetectorNeverUsesStartActivityForResult() {
        val codeOnly = File("src/main/java/com/example/data/payment/UpiAppDetector.kt")
            .readLines()
            .filterNot { line -> line.trimStart().startsWith("*") || line.trimStart().startsWith("//") || line.trimStart().startsWith("/*") }
            .joinToString("\n")
        assertFalse("Must never use startActivityForResult", codeOnly.contains("startActivityForResult"))
    }

    // ------------------------------------------------------------------
    // 3. ML Kit Receipt Extraction (Multi-App + Multiline + Honest Status)
    // ------------------------------------------------------------------

    @Test
    fun extractsGooglePayReceiptFieldsCleanly() {
        val sample = """
            Google Pay
            Paid ₹250.00
            To Hyper eSports
            hyper@okaxis
            28 Dec 2026, 3:08 PM
            UPI transaction ID
            612345678901
            Completed
            From: player@okicici
        """.trimIndent()
        val data = ReceiptFieldExtractor.extract(
            ocrOutput = OcrOutput(sample, "mlkit_latin_v2", FieldStatus.PRESENT),
            sourcePackage = "com.google.android.apps.nbu.paisa.user"
        )
        assertEquals(ReceiptAppFamily.GOOGLE_PAY, data.appFamily)
        assertEquals(OcrProcessingStatus.OCR_SUCCESS, data.ocrStatus)
        assertEquals(250.0, data.amount.value!!, 0.001)
        assertEquals("612345678901", data.bestReference)
        assertEquals("hyper@okaxis", data.beneficiaryUpiId.value)
        assertEquals("player@okicici", data.payerUpiId.value)
        assertEquals(ReceiptPaymentStatus.SUCCESS, data.paymentStatus.value)
        assertNotNull(data.transactionDate.value)
        assertNotNull(data.transactionTime.value)
    }

    @Test
    fun extractsPhonePePaytmBhimAirtelJioPayAndMultilineGenericReceipts() {
        val phonePe = ReceiptFieldExtractor.extract(
            OcrOutput("PhonePe\nTransaction Successful\nPaid to Hyper eSports\n₹500\nUTR: 432198765432\n28 Dec 2026 at 04:10 PM", "mlkit_latin_v2", FieldStatus.PRESENT)
        )
        assertEquals(ReceiptAppFamily.PHONEPE, phonePe.appFamily)
        assertEquals("432198765432", phonePe.utrNumber.value)
        assertEquals(500.0, phonePe.amount.value!!, 0.001)

        val paytm = ReceiptFieldExtractor.extract(
            OcrOutput("Paytm\nPayment Successful\nRs. 120.50\nUPI Ref No: 512345678912\nTo: hyper@paytm", "mlkit_latin_v2", FieldStatus.PRESENT)
        )
        assertEquals(ReceiptAppFamily.PAYTM, paytm.appFamily)
        assertEquals("512345678912", paytm.utrNumber.value)
        assertEquals(120.5, paytm.amount.value!!, 0.001)

        val bhim = ReceiptFieldExtractor.extract(
            OcrOutput("BHIM UPI\nMoney Sent\nINR 75\nRRN\n712345678912\nTo: hyper@upi", "mlkit_latin_v2", FieldStatus.PRESENT)
        )
        assertEquals(ReceiptAppFamily.BHIM, bhim.appFamily)
        assertEquals("712345678912", bhim.utrNumber.value)

        val airtel = ReceiptFieldExtractor.extract(
            OcrOutput("Airtel Payments Bank\nPayment Successful\n₹300\nBank Ref No: AB1234567890", "mlkit_latin_v2", FieldStatus.PRESENT)
        )
        assertEquals(ReceiptAppFamily.AIRTEL_PAYMENTS, airtel.appFamily)
        assertEquals("AB1234567890", airtel.bankReference.value)

        val jio = ReceiptFieldExtractor.extract(
            OcrOutput("JioPay\nSent ₹99\nTransaction ID: JIO123456789", "mlkit_latin_v2", FieldStatus.PRESENT)
        )
        assertEquals(ReceiptAppFamily.JIOPAY, jio.appFamily)
        assertEquals("JIO123456789", jio.upiTransactionId.value)
    }

    @Test
    fun ocrFailureAndPartialResultsNeverInventFields() {
        val failed = ReceiptFieldExtractor.extract(OcrOutput(null, "mlkit_latin_v2", FieldStatus.UNREADABLE))
        assertEquals(OcrProcessingStatus.OCR_FAILED, failed.ocrStatus)
        assertNull(failed.amount.value)
        assertNull(failed.bestReference)
        assertNull(failed.beneficiaryUpiId.value)

        val partial = ReceiptFieldExtractor.extract(OcrOutput("Paid ₹100", "mlkit_latin_v2", FieldStatus.PRESENT))
        assertEquals(OcrProcessingStatus.PARTIAL, partial.ocrStatus)
        assertEquals(100.0, partial.amount.value!!, 0.001)
        assertNull(partial.utrNumber.value)
        assertNull(partial.beneficiaryUpiId.value)
    }

    // ------------------------------------------------------------------
    // 4. Smart Adaptive Image Compressor & Storage Magic-Byte Sniffing
    // ------------------------------------------------------------------

    @Test
    fun compressorPlanSkipsSmallUprightScreenshotAndResizesLargeOrRotated() {
        val smallPlan = ReceiptImageCompressor.plan(
            originalWidth = 1080,
            originalHeight = 1920,
            originalSizeBytes = 220_000L,
            mimeType = "image/png",
            rotationDegrees = 0
        )
        assertTrue(smallPlan.shouldSkipRecompression)
        assertEquals(1, smallPlan.initialSampleSize)

        val rotatedPlan = ReceiptImageCompressor.plan(
            originalWidth = 1080,
            originalHeight = 1920,
            originalSizeBytes = 220_000L,
            mimeType = "image/jpeg",
            rotationDegrees = 90
        )
        assertFalse(rotatedPlan.shouldSkipRecompression)

        val largePlan = ReceiptImageCompressor.plan(
            originalWidth = 4000,
            originalHeight = 6000,
            originalSizeBytes = 6_500_000L,
            mimeType = "image/png",
            rotationDegrees = 0
        )
        assertFalse(largePlan.shouldSkipRecompression)
        assertTrue(largePlan.qualitySteps.last() >= 72)
        assertTrue(ReceiptImageCompressor.computeInSampleSize(8000, 6000, 3840) >= 2)
    }

    @Test
    fun compressorHandlesMissingCorruptUnsupportedAndPdfFilesSafely() {
        val tempDir = Files.createTempDirectory("comp_test").toFile()
        try {
            val missing = File(tempDir, "missing.jpg")
            assertTrue(ReceiptImageCompressor.compress(missing, "image/jpeg", tempDir) is ImageCompressionResult.Failed)

            val corrupt = File(tempDir, "corrupt.jpg").apply { writeBytes(byteArrayOf(0x01, 0x02, 0x03)) }
            assertTrue(ReceiptImageCompressor.compress(corrupt, "image/jpeg", tempDir) is ImageCompressionResult.Failed)

            val pdf = File(tempDir, "receipt.pdf").apply { writeBytes("%PDF-1.4\ntest".toByteArray()) }
            val pdfRes = ReceiptImageCompressor.compress(pdf, "application/pdf", tempDir)
            assertTrue(pdfRes is ImageCompressionResult.Success)
            assertEquals("application/pdf", (pdfRes as ImageCompressionResult.Success).metadata.outputMimeType)
            assertTrue(pdfRes.metadata.skippedAggressiveCompression)

            assertTrue(ReceiptImageCompressor.compress(pdf, "text/plain", tempDir) is ImageCompressionResult.Failed)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun storageSniffsHeicAndCleansUpBothUploadAndOcrTempFiles() {
        val heicHeader = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte())
        assertEquals("image/heic", PaymentEvidenceStorage.sniffMimeType(heicHeader))

        val dir = Files.createTempDirectory("cleanup_test").toFile()
        val upload = File(dir, "upload.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val ocr = File(dir, "orig.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val item = IncomingEvidenceItem(upload.absolutePath, "r.jpg", "image/jpeg", 3, "abc", ocrSourcePath = ocr.absolutePath)
        PaymentEvidenceStorage.cleanupItem(item)
        assertFalse(upload.exists())
        assertFalse(ocr.exists())
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------------
    // 5. Zero Automatic Wallet Credit Backend Migration Invariants
    // ------------------------------------------------------------------

    @Test
    fun backendMigrationDisablesAllAutoCreditPathways() {
        val sqlFile = File("../supabase/migrations/20261228000013_manual_upi_no_auto_credit.sql")
        assertTrue("Migration SQL must exist at ${sqlFile.path}", sqlFile.exists())
        val sql = sqlFile.readText()
        assertTrue(sql.contains("auto_verification_enabled = false"))
        assertTrue(sql.contains("payment_config_manual_only_check"))
        assertTrue(sql.contains("raw_ocr_text"))
        assertTrue(sql.contains("ocr_status"))
        assertFalse("Must never insert wallet transactions during evidence evaluation", sql.contains("INSERT INTO public.transactions", ignoreCase = true))
        assertFalse("Must never update wallets during evidence evaluation", sql.contains("UPDATE public.wallets", ignoreCase = true))
        assertFalse("Must never emit auto-credit status", sql.contains("'hspvrs_auto_verified_credited'", ignoreCase = true))
        assertFalse("Must never assign credited status inside evidence evaluation", Regex("SET\\s+status\\s*=\\s*'credited'", RegexOption.IGNORE_CASE).containsMatchIn(sql))
        assertFalse("Must never return credited status from evidence evaluation", Regex("'status',\\s*'credited'", RegexOption.IGNORE_CASE).containsMatchIn(sql))
    }

    // ------------------------------------------------------------------
    // 6. PaymentOrderScreen UI Verification (Active & Expired)
    // ------------------------------------------------------------------

    @Test
    fun activePaymentOrderScreenShowsUpiCopyDownloadQrUploadAndInstructions() {
        val now = System.currentTimeMillis()
        val order = PaymentOrder(
            id = "ord-1",
            orderCode = "HYP-1001",
            amount = 100.0,
            receiverName = "Hyper eSports",
            upiId = "hyper@icici",
            status = PaymentOrderStatus.ACTIVE,
            createdAtLabel = "Just now",
            expiresAtIso = "",
            expiresAtEpochMs = now + 180_000L,
            serverTimeAtFetchMs = now,
            attemptCount = 1,
            activeAttemptId = "att-1",
            activeAttemptCode = "ATT-1"
        )
        composeTestRule.setContent {
            HyperEsportsTheme(darkTheme = true) {
                PaymentOrderScreen(
                    order = order,
                    isBusy = false,
                    onBack = {},
                    onOpenHelp = {},
                    onOrderExpired = {},
                    onRecordUpiSelection = { _, _ -> },
                    onProcessGalleryEvidence = { _, _ -> Result.failure(Exception("unused")) },
                    onSubmitGalleryEvidence = { _, _, _, _ -> Result.failure(Exception("unused")) }
                )
            }
        }
        composeTestRule.onNodeWithTag("payment_order_receiver_upi").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_order_copy_upi_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_order_download_qr_button").assertExists()
        composeTestRule.onNodeWithText("Download QR Code", ignoreCase = true).assertExists()
        composeTestRule.onNodeWithTag("payment_order_upload_screenshot_button").assertExists()
        composeTestRule.onNodeWithText("Upload Screenshot", ignoreCase = true).assertExists()
    }

    @Test
    fun expiredPaymentOrderScreenDisablesUploadAndHasNoRestartButton() {
        val order = PaymentOrder(
            id = "ord-2",
            orderCode = "HYP-1002",
            amount = 200.0,
            receiverName = "Hyper eSports",
            upiId = "hyper@icici",
            status = PaymentOrderStatus.EXPIRED,
            createdAtLabel = "Earlier",
            expiresAtIso = "",
            expiresAtEpochMs = System.currentTimeMillis() - 60_000L,
            attemptCount = 1
        )
        composeTestRule.setContent {
            HyperEsportsTheme(darkTheme = true) {
                PaymentOrderScreen(
                    order = order,
                    isBusy = false,
                    onBack = {},
                    onOpenHelp = {},
                    onOrderExpired = {},
                    onRecordUpiSelection = { _, _ -> },
                    onProcessGalleryEvidence = { _, _ -> Result.failure(Exception("unused")) },
                    onSubmitGalleryEvidence = { _, _, _, _ -> Result.failure(Exception("unused")) }
                )
            }
        }
        composeTestRule.onNodeWithTag("payment_order_expired_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_order_contact_support_button").assertExists()
        composeTestRule.onNodeWithTag("payment_order_upload_screenshot_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("Restart Payment", ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Retry Payment", ignoreCase = true).assertDoesNotExist()
    }
}
