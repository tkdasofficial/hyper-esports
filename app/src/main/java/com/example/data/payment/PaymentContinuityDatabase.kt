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
    val createdAtMs: Long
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingEvidence(item: PendingEvidenceEntity)

    @Query("DELETE FROM pending_evidence_uploads WHERE id = :id")
    suspend fun deletePendingEvidence(id: String)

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
        PendingEvidenceEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PaymentContinuityDatabase : RoomDatabase() {
    abstract fun dao(): PaymentContinuityDao

    companion object {
        @Volatile
        private var instance: PaymentContinuityDatabase? = null

        fun getInstance(context: Context): PaymentContinuityDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PaymentContinuityDatabase::class.java,
                    "hyper_hspvrs_continuity.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also {
                    instance = it
                }
            }
        }
    }
}
