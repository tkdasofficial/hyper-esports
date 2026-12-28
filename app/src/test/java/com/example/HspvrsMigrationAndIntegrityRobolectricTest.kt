package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.payment.PaymentContinuityDatabase
import com.example.data.payment.hspvrs.AuthorizedPaymentApp
import com.example.data.payment.hspvrs.DefaultReceiptOcrProcessor
import com.example.data.payment.hspvrs.PaymentSourceDetector
import com.example.data.payment.hspvrs.PaymentVerificationCoordinator
import com.example.data.payment.hspvrs.ReceiptIntegrityAnalyzer
import com.example.data.payment.hspvrs.ReceiptIntegrityState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HspvrsMigrationAndIntegrityRobolectricTest {

    @Test
    fun roomMigration_1_to_2_preservesAllExistingRowsAndAddsNewTables() {
        runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_hspvrs_mig_1_2.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create authentic v1 schema & insert rows
        val v1 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        v1.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `cached_payment_orders` (
                `id` TEXT NOT NULL, `userId` TEXT NOT NULL, `orderCode` TEXT NOT NULL,
                `amount` REAL NOT NULL, `receiverName` TEXT NOT NULL, `status` TEXT NOT NULL,
                `attemptCount` INTEGER NOT NULL, `activeAttemptId` TEXT, `activeAttemptCode` TEXT,
                `expiresAtIso` TEXT NOT NULL, `expiresAtEpochMs` INTEGER NOT NULL,
                `timeoutSeconds` INTEGER NOT NULL, `slaLabel` TEXT, `rejectionReason` TEXT,
                `createdAtLabel` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        v1.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `cached_payment_attempts` (
                `id` TEXT NOT NULL, `userId` TEXT NOT NULL, `orderId` TEXT NOT NULL,
                `attemptNumber` INTEGER NOT NULL, `attemptCode` TEXT NOT NULL,
                `selectedUpiPackage` TEXT, `status` TEXT NOT NULL, `expiresAtEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        v1.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `pending_evidence_uploads` (
                `id` TEXT NOT NULL, `userId` TEXT NOT NULL, `orderId` TEXT,
                `localPath` TEXT NOT NULL, `displayName` TEXT NOT NULL, `mimeType` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL, `sha256Hex` TEXT NOT NULL, `textPayload` TEXT,
                `route` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        v1.execSQL(
            "INSERT INTO cached_payment_orders VALUES ('o1','u1','ORD-1',100.0,'Hyper','expired',1,'a1','ATT-1','2026-12-28T10:00:00Z',1700000000000,120,'24h',NULL,'Today',1000)"
        )
        v1.execSQL(
            "INSERT INTO pending_evidence_uploads VALUES ('p1','u1','o1','/tmp/r.png','r.png','image/png',2048,'abc123',NULL,'share_receipt',1000)"
        )
        v1.version = 1
        v1.close()

        // Open through Room with explicit MIGRATION_1_2 (no destructive fallback!)
        val migrated = Room.databaseBuilder(context, PaymentContinuityDatabase::class.java, dbName)
            .addMigrations(PaymentContinuityDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        val dao = migrated.dao()
        val order = dao.getOrderById("o1", "u1")
        assertNotNull(order)
        assertEquals("ORD-1", order!!.orderCode)
        assertEquals("expired", order.status)

        val pending = dao.getPendingEvidenceList("u1")
        assertEquals(1, pending.size)
        assertEquals("p1", pending.first().id)
        assertEquals(0, pending.first().retryCount)
        assertEquals("pending", pending.first().uploadState)

        // Ensure new tables are fully usable post-migration
        dao.upsertAppRegistry(
            listOf(
                com.example.data.payment.CachedPaymentAppEntity(
                    packageName = "in.org.npci.upiapp",
                    appKey = "bhim",
                    displayName = "BHIM",
                    signingCertSha256Csv = "",
                    trustTier = "primary",
                    supportsShareReceipt = true,
                    registryVersion = 1,
                    syncedAtMs = 1234L
                )
            )
        )
        assertEquals(1, dao.getCachedAppRegistry().size)

        migrated.close()
        context.deleteDatabase(dbName)
        }
    }

    @Test
    fun receiptIntegrity_handlesDuplicateHashMissingFileAndTextPayload() {
        val dup = ReceiptIntegrityAnalyzer.analyze(
            localFilePath = null,
            mimeType = null,
            sha256Hex = "ABCDEF",
            knownDuplicateHashes = setOf("abcdef")
        )
        assertEquals(ReceiptIntegrityState.DUPLICATE_EVIDENCE, dup.state)
        assertTrue(dup.isDuplicateHash)

        val missing = ReceiptIntegrityAnalyzer.analyze(
            localFilePath = File("/nonexistent/file_12345.png").absolutePath,
            mimeType = "image/png",
            sha256Hex = "123456"
        )
        assertEquals(ReceiptIntegrityState.STRUCTURE_INCONSISTENT, missing.state)
        assertFalse(missing.isDuplicateHash)
    }

    @Test
    fun coordinator_marksAnalysisStrictlyPreliminary() {
        val coordinator = PaymentVerificationCoordinator(DefaultReceiptOcrProcessor())
        val source = PaymentSourceDetector.evaluateSignals(
            referrerPackage = "com.phonepe.app",
            recentUsagePackage = null,
            usageAccessGranted = false,
            registry = listOf(AuthorizedPaymentApp("com.phonepe.app", "phonepe", "PhonePe")),
            installedChecker = { true },
            certHashLoader = { null }
        )
        val result = coordinator.analyzeEvidence(
            source = source,
            localFilePath = null,
            mimeType = null,
            sha256Hex = null,
            sharedTextPayload = "Transaction Successful Paid to Hyper Esports ₹100 UTR: 412345678901"
        )
        assertTrue(result.isClientPreliminary)
        assertTrue(result.risk.requiresManualReview)
        assertEquals("412345678901", result.extracted.utrNumber.value)
    }
}
