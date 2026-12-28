package com.example.data.payment

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_payment_orders")
data class CachedPaymentOrderEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val orderCode: String,
    val amount: Double,
    val receiverName: String,
    val status: String,
    val attemptCount: Int,
    val activeAttemptId: String?,
    val activeAttemptCode: String?,
    val expiresAtIso: String,
    val expiresAtEpochMs: Long,
    val timeoutSeconds: Int,
    val slaLabel: String?,
    val rejectionReason: String?,
    val createdAtLabel: String,
    val updatedAtMs: Long
)

@Entity(tableName = "cached_payment_attempts")
data class CachedPaymentAttemptEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val orderId: String,
    val attemptNumber: Int,
    val attemptCode: String,
    val selectedUpiPackage: String?,
    val status: String,
    val expiresAtEpochMs: Long
)

@Entity(tableName = "pending_evidence_uploads")
data class PendingEvidenceEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val orderId: String?,
    val localPath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Int,
    val sha256Hex: String,
    val textPayload: String?,
    val route: String,
    val createdAtMs: Long,
    val attemptId: String? = null,
    val sourceAppPackage: String? = null,
    val sourceStatus: String? = null,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val uploadState: String = "pending"
)

@Entity(tableName = "cached_payment_app_registry")
data class CachedPaymentAppEntity(
    @PrimaryKey val packageName: String,
    val appKey: String,
    val displayName: String,
    val signingCertSha256Csv: String,
    val trustTier: String,
    val supportsShareReceipt: Boolean,
    val registryVersion: Int,
    val syncedAtMs: Long
)

@Entity(tableName = "cached_reconciliation_records")
data class CachedReconciliationEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val orderId: String,
    val attemptId: String?,
    val utrNumber: String?,
    val expectedAmount: Double,
    val confirmedAmount: Double?,
    val currency: String,
    val walletTransactionId: String?,
    val reconciliationStatus: String,
    val reconciledAt: String?,
    val updatedAt: String
)

@Dao
interface PaymentContinuityDao {
    @Query("SELECT * FROM cached_payment_orders WHERE userId = :userId ORDER BY updatedAtMs DESC")
    fun observeOrders(userId: String): Flow<List<CachedPaymentOrderEntity>>

    @Query("SELECT * FROM cached_payment_orders WHERE id = :orderId AND userId = :userId LIMIT 1")
    suspend fun getOrderById(orderId: String, userId: String): CachedPaymentOrderEntity?

    @Query("UPDATE cached_payment_orders SET status = :status, updatedAtMs = :updatedAtMs WHERE id = :orderId AND userId = :userId")
    suspend fun updateOrderStatus(orderId: String, userId: String, status: String, updatedAtMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrders(orders: List<CachedPaymentOrderEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrder(order: CachedPaymentOrderEntity)

    @Query("SELECT * FROM cached_payment_attempts WHERE orderId = :orderId AND userId = :userId ORDER BY attemptNumber DESC")
    suspend fun getAttemptsForOrder(orderId: String, userId: String): List<CachedPaymentAttemptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempt(attempt: CachedPaymentAttemptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempts(attempts: List<CachedPaymentAttemptEntity>)

    @Query("SELECT * FROM pending_evidence_uploads WHERE userId = :userId ORDER BY createdAtMs DESC")
    fun observePendingEvidence(userId: String): Flow<List<PendingEvidenceEntity>>

    @Query("SELECT * FROM pending_evidence_uploads WHERE userId = :userId ORDER BY createdAtMs DESC")
    suspend fun getPendingEvidenceList(userId: String): List<PendingEvidenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingEvidence(item: PendingEvidenceEntity)

    @Query("UPDATE pending_evidence_uploads SET retryCount = :retryCount, lastError = :lastError, uploadState = :uploadState WHERE id = :id")
    suspend fun updatePendingEvidenceStatus(id: String, retryCount: Int, lastError: String?, uploadState: String)

    @Query("DELETE FROM pending_evidence_uploads WHERE id = :id")
    suspend fun deletePendingEvidence(id: String)

    // Authorized Payment App Registry cache
    @Query("SELECT * FROM cached_payment_app_registry ORDER BY trustTier ASC, displayName ASC")
    suspend fun getCachedAppRegistry(): List<CachedPaymentAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppRegistry(apps: List<CachedPaymentAppEntity>)

    @Query("DELETE FROM cached_payment_app_registry")
    suspend fun clearAppRegistry()

    // Reconciliation status cache
    @Query("SELECT * FROM cached_reconciliation_records WHERE userId = :userId ORDER BY updatedAt DESC")
    suspend fun getReconciliationsForUser(userId: String): List<CachedReconciliationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReconciliations(records: List<CachedReconciliationEntity>)

    @Query("DELETE FROM cached_reconciliation_records WHERE userId = :userId")
    suspend fun clearReconciliationsForUser(userId: String)

    @Query("DELETE FROM cached_reconciliation_records")
    suspend fun clearAllReconciliations()

    @Query("DELETE FROM cached_payment_orders WHERE userId = :userId")
    suspend fun clearOrdersForUser(userId: String)

    @Query("DELETE FROM cached_payment_attempts WHERE userId = :userId")
    suspend fun clearAttemptsForUser(userId: String)

    @Query("DELETE FROM pending_evidence_uploads WHERE userId = :userId")
    suspend fun clearEvidenceForUser(userId: String)

    @Query("DELETE FROM cached_payment_orders")
    suspend fun clearAllOrders()

    @Query("DELETE FROM cached_payment_attempts")
    suspend fun clearAllAttempts()

    @Query("DELETE FROM pending_evidence_uploads")
    suspend fun clearAllEvidence()
}

@Database(
    entities = [
        CachedPaymentOrderEntity::class,
        CachedPaymentAttemptEntity::class,
        PendingEvidenceEntity::class,
        CachedPaymentAppEntity::class,
        CachedReconciliationEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PaymentContinuityDatabase : RoomDatabase() {
    abstract fun dao(): PaymentContinuityDao

    companion object {
        @Volatile
        private var instance: PaymentContinuityDatabase? = null

        /**
         * Explicit non-destructive v1 -> v2 migration.
         * Preserves all existing cached orders, attempts, and pending evidence rows.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending_evidence_uploads` ADD COLUMN `attemptId` TEXT")
                db.execSQL("ALTER TABLE `pending_evidence_uploads` ADD COLUMN `sourceAppPackage` TEXT")
                db.execSQL("ALTER TABLE `pending_evidence_uploads` ADD COLUMN `sourceStatus` TEXT")
                db.execSQL("ALTER TABLE `pending_evidence_uploads` ADD COLUMN `retryCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `pending_evidence_uploads` ADD COLUMN `lastError` TEXT")
                db.execSQL("ALTER TABLE `pending_evidence_uploads` ADD COLUMN `uploadState` TEXT NOT NULL DEFAULT 'pending'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_payment_app_registry` (
                        `packageName` TEXT NOT NULL,
                        `appKey` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `signingCertSha256Csv` TEXT NOT NULL,
                        `trustTier` TEXT NOT NULL,
                        `supportsShareReceipt` INTEGER NOT NULL,
                        `registryVersion` INTEGER NOT NULL,
                        `syncedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`packageName`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_reconciliation_records` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `orderId` TEXT NOT NULL,
                        `attemptId` TEXT,
                        `utrNumber` TEXT,
                        `expectedAmount` REAL NOT NULL,
                        `confirmedAmount` REAL,
                        `currency` TEXT NOT NULL,
                        `walletTransactionId` TEXT,
                        `reconciliationStatus` TEXT NOT NULL,
                        `reconciledAt` TEXT,
                        `updatedAt` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): PaymentContinuityDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PaymentContinuityDatabase::class.java,
                    "hyper_hspvrs_continuity.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
