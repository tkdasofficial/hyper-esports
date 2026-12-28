package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.payment.CachedPaymentAttemptEntity
import com.example.data.payment.CachedPaymentOrderEntity
import com.example.data.payment.PaymentContinuityDatabase
import com.example.data.payment.hspvrs.DefaultReceiptOcrProcessor
import com.example.data.payment.hspvrs.FieldStatus
import com.example.data.payment.hspvrs.ReceiptImagePreprocessor
import com.example.data.payment.hspvrs.TextRecognizerBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * Robolectric tests for:
 * - 9-stage on-device bitmap OCR preprocessing (crisp, blurry, rotated, cropped synthetic receipts)
 * - Replaceable TextRecognizerBackend inside DefaultReceiptOcrProcessor.extractTextAsync()
 * - Room v2 continuity preserving Order ID & last selected UPI package across DB close/reopen
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HspvrsOcrAndOverlayRobolectricTest {

    private fun makeCrispReceiptBitmap(width: Int = 600, height: Int = 900): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height) { Color.WHITE }
        // Draw 6 high-contrast horizontal glyph-stroke bands (simulating 6 receipt lines)
        val lineCount = 6
        val lineHeight = 20
        val spacing = (height - 120) / lineCount
        for (idx in 0 until lineCount) {
            val top = (60 + idx * spacing).coerceAtMost(height - lineHeight - 1)
            val rightLimit = (width - 60).coerceAtLeast(100)
            for (y in top until (top + lineHeight).coerceAtMost(height)) {
                val row = y * width
                var x = 40
                while (x + 10 < rightLimit) {
                    for (dx in 0 until 10) {
                        pixels[row + x + dx] = Color.BLACK
                    }
                    x += 16
                }
            }
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun makeBlankOrBlurryBitmap(width: Int = 400, height: Int = 600): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val flat = Color.rgb(210, 210, 210)
        bmp.setPixels(IntArray(width * height) { flat }, 0, width, 0, 0, width, height)
        return bmp
    }

    @Test
    fun preprocessor_executesAllNineStagesOnCrispReceipt() {
        val crisp = makeCrispReceiptBitmap()
        val result = ReceiptImagePreprocessor.preprocessBitmap(crisp)
        val expectedStages = listOf(
            "decode",
            "orientation_correction",
            "resize",
            "grayscale",
            "contrast_enhancement",
            "noise_reduction",
            "thresholding",
            "skew_correction",
            "text_region_detection"
        )
        assertEquals(expectedStages, result.executedStages)
        assertTrue("Expected non-zero sharpness score on crisp bitmap", result.blurScore > 0.0)
        assertTrue("Expected text regions detected", result.textRegions.isNotEmpty())
        assertEquals(crisp.width, result.processedWidth)
        assertEquals(crisp.height, result.processedHeight)
    }

    @Test
    fun preprocessor_reportsLowSharpnessOnBlurryFlatBitmap() {
        val blurry = makeBlankOrBlurryBitmap()
        val result = ReceiptImagePreprocessor.preprocessBitmap(blurry)
        assertTrue(result.blurScore < DefaultReceiptOcrProcessor.MIN_READABLE_BLUR_SCORE)
        assertTrue(result.textRegions.isEmpty())
    }

    @Test
    fun preprocessor_handlesRotatedAndCroppedBitmapsWithoutFailure() {
        val rotated = makeCrispReceiptBitmap(width = 900, height = 500)
        val rotResult = ReceiptImagePreprocessor.preprocessBitmap(rotated, appliedRotationDegrees = 90f)
        assertEquals(90f, rotResult.appliedRotationDegrees, 0.01f)
        assertTrue(rotResult.processedWidth <= ReceiptImagePreprocessor.MAX_EDGE_PX)

        val cropped = makeCrispReceiptBitmap(width = 240, height = 120)
        val cropResult = ReceiptImagePreprocessor.preprocessBitmap(cropped)
        assertTrue(cropResult.processedWidth == 240 && cropResult.processedHeight == 120)
    }

    @Test
    fun defaultOcrProcessor_usesReplaceableBackendAndNormalizesOcrOutput() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File.createTempFile("hspvrs_crisp_", ".png", context.cacheDir)
        try {
            FileOutputStream(tempFile).use { out ->
                makeCrispReceiptBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val fakeBackend = object : TextRecognizerBackend {
                override val engineId: String = "fake_stub_ocr"
                override suspend fun recognize(bitmap: Bitmap): Result<String> =
                    Result.success("Google Pay\nPaid to Hyper Esports\n₹250.00\nCompleted\nUTR: 6001O2I3l456")
            }
            val processor = DefaultReceiptOcrProcessor(textRecognizer = fakeBackend)
            val output = processor.extractTextAsync(
                localFilePath = tempFile.absolutePath,
                mimeType = "image/png",
                sharedTextPayload = null
            )
            assertEquals(FieldStatus.PRESENT, output.status)
            assertEquals("fake_stub_ocr", output.engineName)
            assertTrue(output.text.orEmpty().contains("UTR: 600102131456"))
            assertTrue(output.executedStages.contains("character_recognition:fake_stub_ocr"))
            assertTrue(output.executedStages.contains("text_normalization"))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun defaultOcrProcessor_returnsUnreadableOnEmptyOrFailedRecognitionWithoutFabricating() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File.createTempFile("hspvrs_blur_", ".png", context.cacheDir)
        try {
            FileOutputStream(tempFile).use { out ->
                makeBlankOrBlurryBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val emptyBackend = object : TextRecognizerBackend {
                override val engineId: String = "empty_ocr"
                override suspend fun recognize(bitmap: Bitmap): Result<String> = Result.success("")
            }
            val emptyOut = DefaultReceiptOcrProcessor(emptyBackend)
                .extractTextAsync(tempFile.absolutePath, "image/png", null)
            assertEquals(FieldStatus.UNREADABLE, emptyOut.status)
            assertNull(emptyOut.text)
            assertTrue(emptyOut.note.orEmpty().contains("blurry", ignoreCase = true))

            val failingBackend = object : TextRecognizerBackend {
                override val engineId: String = "failing_ocr"
                override suspend fun recognize(bitmap: Bitmap): Result<String> =
                    Result.failure(IllegalStateException("engine unavailable"))
            }
            val failOut = DefaultReceiptOcrProcessor(failingBackend)
                .extractTextAsync(tempFile.absolutePath, "image/png", null)
            assertEquals(FieldStatus.UNREADABLE, failOut.status)
            assertNull(failOut.text)
            assertTrue(failOut.note.orEmpty().contains("engine unavailable"))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun roomV2_preservesLegacyHistoricalOrderAndLastUpiPackageAcrossReopen() {
        // Verifies pre-existing historical rows (including legacy "restarted" status) remain readable for audit continuity.
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val dbName = "hspvrs_legacy_continuity_test.db"
            context.deleteDatabase(dbName)

            val db1 = Room.databaseBuilder(context, PaymentContinuityDatabase::class.java, dbName)
                .addMigrations(PaymentContinuityDatabase.MIGRATION_1_2)
                .allowMainThreadQueries()
                .build()
            db1.dao().upsertOrder(
                CachedPaymentOrderEntity(
                    id = "ord-restart-1",
                    userId = "user-1",
                    orderCode = "HYP-900",
                    amount = 250.0,
                    receiverName = "Hyper Esports",
                    status = "restarted",
                    attemptCount = 2,
                    activeAttemptId = "att-2",
                    activeAttemptCode = "HYP-900-A2",
                    expiresAtIso = "2026-12-28T10:10:00Z",
                    expiresAtEpochMs = 1_800_000_000_000L,
                    timeoutSeconds = 120,
                    slaLabel = "24 hours",
                    rejectionReason = null,
                    createdAtLabel = "Just now",
                    updatedAtMs = 1_700_000_000_000L
                )
            )
            db1.dao().upsertAttempt(
                CachedPaymentAttemptEntity(
                    id = "att-2",
                    userId = "user-1",
                    orderId = "ord-restart-1",
                    attemptNumber = 2,
                    attemptCode = "HYP-900-A2",
                    selectedUpiPackage = "com.phonepe.app",
                    status = "active",
                    expiresAtEpochMs = 1_800_000_000_000L
                )
            )
            db1.close()

            val db2 = Room.databaseBuilder(context, PaymentContinuityDatabase::class.java, dbName)
                .addMigrations(PaymentContinuityDatabase.MIGRATION_1_2)
                .allowMainThreadQueries()
                .build()
            val reloadedOrder = db2.dao().getOrderById("ord-restart-1", "user-1")
            val reloadedAttempts = db2.dao().getAttemptsForOrder("ord-restart-1", "user-1")
            db2.close()
            context.deleteDatabase(dbName)

            assertNotNull(reloadedOrder)
            assertEquals("HYP-900", reloadedOrder?.orderCode)
            assertEquals("att-2", reloadedOrder?.activeAttemptId)
            assertEquals("HYP-900-A2", reloadedOrder?.activeAttemptCode)
            assertEquals(1, reloadedAttempts.size)
            assertEquals("com.phonepe.app", reloadedAttempts.first().selectedUpiPackage)
        }
    }
}
