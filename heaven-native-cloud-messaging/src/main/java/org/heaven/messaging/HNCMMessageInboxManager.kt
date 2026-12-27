package org.heaven.messaging

import android.content.ContentValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

/**
 * Manages the user-scoped local HNCM message inbox with strict deduplication,
 * expiration pruning, and permanent monotonic read state (once read, never reverts to unread).
 */
class HNCMMessageInboxManager internal constructor(
    private val dbHelper: HNCMDatabaseHelper,
    private val maxItems: Int = 200
) {
    private val _messages = MutableStateFlow<List<HNCMMessage>>(emptyList())
    val messages: StateFlow<List<HNCMMessage>> = _messages.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    @Volatile
    private var activeUserId: String? = null

    data class UpsertOutcome(
        val stored: HNCMMessage,
        val isNewMessage: Boolean,
        val shouldRenderNotification: Boolean
    )

    suspend fun loadForUser(userId: String): List<HNCMMessage> = withContext(Dispatchers.IO) {
        activeUserId = userId
        val list = queryUserMessages(userId)
        publish(list)
        list
    }

    suspend fun upsertMessages(
        userId: String,
        incoming: List<HNCMMessage>,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): List<UpsertOutcome> = withContext(Dispatchers.IO) {
        if (incoming.isEmpty()) return@withContext emptyList()
        val db = dbHelper.writableDatabase
        val outcomes = mutableListOf<UpsertOutcome>()

        db.beginTransaction()
        try {
            for (msg in incoming) {
                val contentKey = computeContentKey(msg)
                val existingState = findExistingState(db, userId, msg.id)
                val alreadyReadByKey = isContentKeyRead(db, userId, contentKey)
                val isExpired = msg.isExpired(nowEpochMillis)

                val effectiveReadAt = when {
                    existingState?.readAt != null -> existingState.readAt
                    msg.readAtEpochMillis != null -> msg.readAtEpochMillis
                    alreadyReadByKey -> nowEpochMillis
                    else -> null
                }
                val effectiveState = when {
                    effectiveReadAt != null || existingState?.state == HNCMMessageState.READ || msg.state == HNCMMessageState.READ ->
                        HNCMMessageState.READ
                    isExpired -> HNCMMessageState.EXPIRED
                    else -> HNCMMessageState.SYNCED
                }
                val wasRendered = existingState?.isRendered == true || msg.isRendered
                val effectiveSyncedAt = existingState?.syncedAt ?: msg.syncedAtEpochMillis ?: nowEpochMillis

                val values = ContentValues().apply {
                    put("message_id", msg.id)
                    put("user_id", userId)
                    put("content_key", contentKey)
                    put("title", msg.title)
                    put("description", msg.description)
                    put("category", msg.category.wireValue)
                    put("audience_type", msg.audienceType.wireValue)
                    put("state", effectiveState.wireValue)
                    if (msg.deepLink != null) put("deep_link", msg.deepLink) else putNull("deep_link")
                    if (msg.referenceType != null) put("reference_type", msg.referenceType) else putNull("reference_type")
                    if (msg.referenceId != null) put("reference_id", msg.referenceId) else putNull("reference_id")
                    put("created_at", msg.createdAtEpochMillis)
                    if (msg.expiresAtEpochMillis != null) put("expires_at", msg.expiresAtEpochMillis) else putNull("expires_at")
                    put("synced_at", effectiveSyncedAt)
                    if (effectiveReadAt != null) put("read_at", effectiveReadAt) else putNull("read_at")
                    put("is_rendered", if (wasRendered) 1 else 0)
                }

                db.insertWithOnConflict(
                    HNCMDatabaseHelper.TABLE_MESSAGES,
                    null,
                    values,
                    android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
                )

                if (effectiveState == HNCMMessageState.READ) {
                    recordReadKey(db, userId, contentKey, effectiveReadAt ?: nowEpochMillis)
                }

                val isNew = existingState == null
                val shouldRender = isNew &&
                    !wasRendered &&
                    !isExpired &&
                    effectiveState != HNCMMessageState.READ

                outcomes += UpsertOutcome(
                    stored = msg.copy(
                        state = effectiveState,
                        syncedAtEpochMillis = effectiveSyncedAt,
                        readAtEpochMillis = effectiveReadAt,
                        isRendered = wasRendered
                    ),
                    isNewMessage = isNew,
                    shouldRenderNotification = shouldRender
                )
            }
            pruneOverflow(db, userId)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        if (activeUserId == null || activeUserId == userId) {
            activeUserId = userId
            publish(queryUserMessages(userId))
        }
        outcomes
    }

    suspend fun markRendered(userId: String, messageId: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply { put("is_rendered", 1) }
        db.update(
            HNCMDatabaseHelper.TABLE_MESSAGES,
            values,
            "user_id = ? AND message_id = ?",
            arrayOf(userId, messageId)
        )
        if (activeUserId == userId) {
            publish(queryUserMessages(userId))
        }
    }

    suspend fun markAsRead(
        userId: String,
        messageId: String,
        readAtEpochMillis: Long = System.currentTimeMillis()
    ): List<String> = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val matchedIds = mutableListOf<String>()
        db.beginTransaction()
        try {
            var contentKey: String? = null
            db.rawQuery(
                "SELECT content_key FROM ${HNCMDatabaseHelper.TABLE_MESSAGES} WHERE user_id = ? AND message_id = ?",
                arrayOf(userId, messageId)
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    contentKey = cursor.getString(0)
                }
            }

            if (contentKey != null) {
                val key = contentKey
                recordReadKey(db, userId, key, readAtEpochMillis)
                db.rawQuery(
                    "SELECT message_id FROM ${HNCMDatabaseHelper.TABLE_MESSAGES} WHERE user_id = ? AND content_key = ?",
                    arrayOf(userId, key)
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        matchedIds += cursor.getString(0)
                    }
                }
                val values = ContentValues().apply {
                    put("state", HNCMMessageState.READ.wireValue)
                    put("read_at", readAtEpochMillis)
                }
                db.update(
                    HNCMDatabaseHelper.TABLE_MESSAGES,
                    values,
                    "user_id = ? AND (message_id = ? OR content_key = ?) AND state != ?",
                    arrayOf(userId, messageId, key, HNCMMessageState.READ.wireValue)
                )
            } else {
                matchedIds += messageId
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        if (activeUserId == userId) {
            publish(queryUserMessages(userId))
        }
        matchedIds.distinct()
    }

    suspend fun expireStaleMessages(
        userId: String,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("state", HNCMMessageState.EXPIRED.wireValue)
        }
        val count = db.update(
            HNCMDatabaseHelper.TABLE_MESSAGES,
            values,
            "user_id = ? AND expires_at IS NOT NULL AND expires_at <= ? AND state NOT IN (?, ?)",
            arrayOf(
                userId,
                nowEpochMillis.toString(),
                HNCMMessageState.READ.wireValue,
                HNCMMessageState.EXPIRED.wireValue
            )
        )
        if (count > 0 && activeUserId == userId) {
            publish(queryUserMessages(userId))
        }
        count
    }

    suspend fun clearInMemory() = withContext(Dispatchers.IO) {
        activeUserId = null
        publish(emptyList())
    }

    suspend fun clearUser(userId: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete(HNCMDatabaseHelper.TABLE_MESSAGES, "user_id = ?", arrayOf(userId))
        db.delete(HNCMDatabaseHelper.TABLE_PENDING_ACKS, "user_id = ?", arrayOf(userId))
        if (activeUserId == userId) {
            activeUserId = null
            publish(emptyList())
        }
    }

    private fun queryUserMessages(userId: String): List<HNCMMessage> {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<HNCMMessage>()
        db.rawQuery(
            """
            SELECT message_id, title, description, category, audience_type, state,
                   deep_link, reference_type, reference_id, created_at, expires_at,
                   synced_at, read_at, is_rendered
            FROM ${HNCMDatabaseHelper.TABLE_MESSAGES}
            WHERE user_id = ?
            ORDER BY created_at DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(userId, maxItems.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += HNCMMessage(
                    id = c.getString(0),
                    title = c.getString(1),
                    description = c.getString(2),
                    category = HNCMCategory.fromWire(c.getString(3)),
                    audienceType = HNCMAudienceType.fromWire(c.getString(4)),
                    state = HNCMMessageState.fromWire(c.getString(5)),
                    deepLink = if (c.isNull(6)) null else c.getString(6),
                    referenceType = if (c.isNull(7)) null else c.getString(7),
                    referenceId = if (c.isNull(8)) null else c.getString(8),
                    createdAtEpochMillis = c.getLong(9),
                    expiresAtEpochMillis = if (c.isNull(10)) null else c.getLong(10),
                    syncedAtEpochMillis = if (c.isNull(11)) null else c.getLong(11),
                    readAtEpochMillis = if (c.isNull(12)) null else c.getLong(12),
                    isRendered = c.getInt(13) == 1
                )
            }
        }
        return out
    }

    private data class ExistingRow(
        val state: HNCMMessageState,
        val syncedAt: Long?,
        val readAt: Long?,
        val isRendered: Boolean
    )

    private fun findExistingState(
        db: android.database.sqlite.SQLiteDatabase,
        userId: String,
        messageId: String
    ): ExistingRow? {
        db.rawQuery(
            "SELECT state, synced_at, read_at, is_rendered FROM ${HNCMDatabaseHelper.TABLE_MESSAGES} WHERE user_id = ? AND message_id = ?",
            arrayOf(userId, messageId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return ExistingRow(
                state = HNCMMessageState.fromWire(c.getString(0)),
                syncedAt = if (c.isNull(1)) null else c.getLong(1),
                readAt = if (c.isNull(2)) null else c.getLong(2),
                isRendered = c.getInt(3) == 1
            )
        }
    }

    private fun isContentKeyRead(
        db: android.database.sqlite.SQLiteDatabase,
        userId: String,
        contentKey: String
    ): Boolean {
        db.rawQuery(
            "SELECT 1 FROM ${HNCMDatabaseHelper.TABLE_READ_KEYS} WHERE user_id = ? AND content_key = ? LIMIT 1",
            arrayOf(userId, contentKey)
        ).use { c ->
            return c.moveToFirst()
        }
    }

    private fun recordReadKey(
        db: android.database.sqlite.SQLiteDatabase,
        userId: String,
        contentKey: String,
        readAtEpochMillis: Long
    ) {
        val values = ContentValues().apply {
            put("user_id", userId)
            put("content_key", contentKey)
            put("read_at", readAtEpochMillis)
        }
        db.insertWithOnConflict(
            HNCMDatabaseHelper.TABLE_READ_KEYS,
            null,
            values,
            android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    private fun pruneOverflow(db: android.database.sqlite.SQLiteDatabase, userId: String) {
        db.execSQL(
            """
            DELETE FROM ${HNCMDatabaseHelper.TABLE_MESSAGES}
            WHERE user_id = ? AND message_id NOT IN (
                SELECT message_id FROM ${HNCMDatabaseHelper.TABLE_MESSAGES}
                WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT ?
            )
            """.trimIndent(),
            arrayOf(userId, userId, maxItems.toString())
        )
    }

    private fun publish(list: List<HNCMMessage>) {
        _messages.value = list
        _unreadCount.value = list.count { !it.isRead && !it.isExpired() }
    }

    companion object {
        fun computeContentKey(message: HNCMMessage): String {
            val raw = listOf(
                message.category.wireValue.lowercase(Locale.US),
                message.title.trim().lowercase(Locale.US),
                message.description.trim().lowercase(Locale.US),
                message.referenceType.orEmpty().trim(),
                message.referenceId.orEmpty().trim()
            ).joinToString("\u001F")
            return MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
