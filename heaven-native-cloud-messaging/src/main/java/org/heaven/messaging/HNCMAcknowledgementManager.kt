package org.heaven.messaging

import android.content.ContentValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Records delivery and read acknowledgements idempotently in a persistent offline queue
 * inside the HNCM SQLite store and flushes them to Supabase when connectivity permits.
 */
class HNCMAcknowledgementManager internal constructor(
    private val dbHelper: HNCMDatabaseHelper,
    private val transport: HNCMTransport,
    private val deviceManager: HNCMDeviceRegistrationManager,
    private val authProvider: HNCMAuthProvider
) {
    suspend fun enqueueDeliveryAck(userId: String, messageId: String) =
        enqueue(userId, messageId, HNCMDatabaseHelper.ACK_TYPE_DELIVERED)

    suspend fun enqueueReadAck(userId: String, messageId: String) =
        enqueue(userId, messageId, HNCMDatabaseHelper.ACK_TYPE_READ)

    suspend fun enqueue(
        userId: String,
        messageId: String,
        ackType: String
    ) = withContext(Dispatchers.IO) {
        val deviceId = deviceManager.getRegisteredDeviceId(userId) ?: return@withContext
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("user_id", userId)
            put("device_id", deviceId)
            put("message_id", messageId)
            put("ack_type", ackType)
            put("attempts", 0)
            put("created_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict(
            HNCMDatabaseHelper.TABLE_PENDING_ACKS,
            null,
            values,
            android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    suspend fun flushPendingAcks(maxAttempts: Int = MAX_ACK_ATTEMPTS): Int = withContext(Dispatchers.IO) {
        val userId = authProvider.getUserId()?.takeIf { it.isNotBlank() } ?: return@withContext 0
        val db = dbHelper.writableDatabase

        data class PendingAck(val ackId: Long, val deviceId: String, val messageId: String, val ackType: String, val attempts: Int)
        val pending = mutableListOf<PendingAck>()
        db.rawQuery(
            """
            SELECT ack_id, device_id, message_id, ack_type, attempts
            FROM ${HNCMDatabaseHelper.TABLE_PENDING_ACKS}
            WHERE user_id = ? AND attempts < ?
            ORDER BY created_at ASC
            LIMIT 50
            """.trimIndent(),
            arrayOf(userId, maxAttempts.toString())
        ).use { c ->
            while (c.moveToNext()) {
                pending += PendingAck(
                    ackId = c.getLong(0),
                    deviceId = c.getString(1),
                    messageId = c.getString(2),
                    ackType = c.getString(3),
                    attempts = c.getInt(4)
                )
            }
        }

        var flushedCount = 0
        for (item in pending) {
            val rpcName = if (item.ackType == HNCMDatabaseHelper.ACK_TYPE_READ) {
                "hncm_mark_read"
            } else {
                "hncm_ack_delivery"
            }
            val params = JSONObject()
                .put("p_message_id", item.messageId)
                .put("p_device_id", item.deviceId)

            when (val res = transport.rpc(rpcName, params)) {
                is HNCMTransportResult.Success -> {
                    db.delete(
                        HNCMDatabaseHelper.TABLE_PENDING_ACKS,
                        "ack_id = ?",
                        arrayOf(item.ackId.toString())
                    )
                    flushedCount++
                }
                is HNCMTransportResult.Failure -> {
                    if (res.isUnauthorized) {
                        break // Preserve queue until user signs back in.
                    }
                    val values = ContentValues().apply { put("attempts", item.attempts + 1) }
                    db.update(
                        HNCMDatabaseHelper.TABLE_PENDING_ACKS,
                        values,
                        "ack_id = ?",
                        arrayOf(item.ackId.toString())
                    )
                    if (res.isTransientNetworkError) {
                        break
                    }
                }
            }
        }
        flushedCount
    }

    suspend fun pendingCount(userId: String): Int = withContext(Dispatchers.IO) {
        dbHelper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM ${HNCMDatabaseHelper.TABLE_PENDING_ACKS} WHERE user_id = ?",
            arrayOf(userId)
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    companion object {
        const val MAX_ACK_ATTEMPTS = 5
    }
}
