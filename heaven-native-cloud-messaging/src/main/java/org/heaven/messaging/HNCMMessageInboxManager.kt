package org.heaven.messaging

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

/**
 * Manages the user-scoped local HNCM message inbox with:
 * - Cross-source deduplication (message ID + normalized SHA-256 content key)
 * - Explicit system-notification processing lifecycle kept separate from Inbox read state
 * - Recoverable retry state (`FAILED_RETRY_PENDING` / `PENDING` / `RETRIEVED` are retried on next sync!)
 * - Permanent monotonic read state (once read, never reverts to unread)
 * - User-scoped incremental sync cursors (`hncm_sync_cursors`)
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

    data class SyncCursor(
        val lastCreatedAtIso: String?,
        val lastMessageId: String?
    )

    data class UpsertOutcome(
        val stored: HNCMMessage,
        val isNewMessage: Boolean,
        val shouldRenderNotification: Boolean,
        val skipReason: String? = null
    )

    suspend fun loadForUser(userId: String): List<HNCMMessage> = withContext(Dispatchers.IO) {
        activeUserId = userId
        val list = queryUserMessages(userId)
        publish(list)
        list
    }

    suspend fun getSyncCursor(userId: String, source: String): SyncCursor? = withContext(Dispatchers.IO) {
        dbHelper.readableDatabase.rawQuery(
            "SELECT last_created_at_iso, last_message_id FROM ${HNCMDatabaseHelper.TABLE_SYNC_CURSORS} WHERE user_id = ? AND source = ? LIMIT 1",
            arrayOf(userId, source)
        ).use { c ->
            if (!c.moveToFirst()) return@withContext null
            SyncCursor(
                lastCreatedAtIso = if (c.isNull(0)) null else c.getString(0),
                lastMessageId = if (c.isNull(1)) null else c.getString(1)
            )
        }
    }

    suspend fun setSyncCursor(
        userId: String,
        source: String,
        lastCreatedAtIso: String,
        lastMessageId: String?,
        nowEpochMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("user_id", userId)
            put("source", source)
            put("last_created_at_iso", lastCreatedAtIso)
            if (lastMessageId != null) put("last_message_id", lastMessageId) else putNull("last_message_id")
            put("updated_at", nowEpochMillis)
        }
        dbHelper.writableDatabase.insertWithOnConflict(
            HNCMDatabaseHelper.TABLE_SYNC_CURSORS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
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
                val existing = findExistingRow(db, userId, msg.id)
                val alreadyReadByKey = isContentKeyRead(db, userId, contentKey)
                val alreadyDisplayedByOtherId = hasDisplayedMatchingContentKey(db, userId, contentKey, msg.id)
                val isExpired = msg.isExpired(nowEpochMillis)

                val effectiveReadAt = when {
                    existing?.readAt != null -> existing.readAt
                    msg.readAtEpochMillis != null -> msg.readAtEpochMillis
                    alreadyReadByKey -> nowEpochMillis
                    else -> null
                }
                val effectiveState = when {
                    effectiveReadAt != null ||
                        existing?.state == HNCMMessageState.READ ||
                        msg.state == HNCMMessageState.READ -> HNCMMessageState.READ
                    isExpired -> HNCMMessageState.EXPIRED
                    else -> HNCMMessageState.SYNCED
                }

                // Preserve existing displayed status independently of read status
                val wasDisplayed = existing?.isRendered == true ||
                    existing?.processingState == HNCMProcessingState.DISPLAYED ||
                    existing?.displayedAt != null ||
                    msg.isRendered ||
                    alreadyDisplayedByOtherId

                val effectiveDisplayedAt = existing?.displayedAt
                    ?: msg.displayedAtEpochMillis
                    ?: if (alreadyDisplayedByOtherId) nowEpochMillis else null

                val effectiveProcessingState = when {
                    wasDisplayed -> HNCMProcessingState.DISPLAYED
                    isExpired -> HNCMProcessingState.EXPIRED
                    existing?.processingState == HNCMProcessingState.FAILED_RETRY_PENDING ->
                        HNCMProcessingState.FAILED_RETRY_PENDING
                    else -> HNCMProcessingState.RETRIEVED
                }

                val effectiveSyncedAt = existing?.syncedAt ?: msg.syncedAtEpochMillis ?: nowEpochMillis
                val effectiveAttempts = existing?.displayAttempts ?: 0
                val effectiveLastError = if (wasDisplayed) null else existing?.lastError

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
                    if (msg.createdAtIso != null) put("created_at_iso", msg.createdAtIso) else putNull("created_at_iso")
                    if (msg.expiresAtEpochMillis != null) put("expires_at", msg.expiresAtEpochMillis) else putNull("expires_at")
                    put("synced_at", effectiveSyncedAt)
                    if (effectiveReadAt != null) put("read_at", effectiveReadAt) else putNull("read_at")
                    put("is_rendered", if (wasDisplayed) 1 else 0)
                    put("processing_state", effectiveProcessingState.wireValue)
                    if (effectiveDisplayedAt != null) put("displayed_at", effectiveDisplayedAt) else putNull("displayed_at")
                    put("display_attempts", effectiveAttempts)
                    if (effectiveLastError != null) put("last_error", effectiveLastError) else putNull("last_error")
                    put("source", existing?.source ?: msg.source)
                }

                db.insertWithOnConflict(
                    HNCMDatabaseHelper.TABLE_MESSAGES,
                    null,
                    values,
                    SQLiteDatabase.CONFLICT_REPLACE
                )

                if (effectiveState == HNCMMessageState.READ) {
                    recordReadKey(db, userId, contentKey, effectiveReadAt ?: nowEpochMillis)
                }

                val isNew = existing == null
                val skipReason = when {
                    wasDisplayed -> if (alreadyDisplayedByOtherId) "duplicate_content_displayed" else "already_displayed"
                    isExpired -> "expired"
                    effectiveState == HNCMMessageState.READ -> "already_read"
                    else -> null
                }
                // KEY FIX: Retry any undisplayed, unread, unexpired message even if it was already retrieved before!
                val shouldRender = skipReason == null

                outcomes += UpsertOutcome(
                    stored = msg.copy(
                        state = effectiveState,
                        syncedAtEpochMillis = effectiveSyncedAt,
                        readAtEpochMillis = effectiveReadAt,
                        displayedAtEpochMillis = effectiveDisplayedAt,
                        isRendered = wasDisplayed,
                        processingState = effectiveProcessingState,
                        displayAttempts = effectiveAttempts,
                        lastError = effectiveLastError,
                        source = existing?.source ?: msg.source
                    ),
                    isNewMessage = isNew,
                    shouldRenderNotification = shouldRender,
                    skipReason = skipReason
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

    /**
     * Returns all locally stored messages that are still eligible to be displayed as system
     * notifications (e.g. previously blocked by permission/channel or interrupted before posting).
     */
    suspend fun getPendingDisplayMessages(
        userId: String,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): List<HNCMMessage> = withContext(Dispatchers.IO) {
        queryUserMessages(userId).filter { msg ->
            !msg.isDisplayed &&
                !msg.isRead &&
                !msg.isExpired(nowEpochMillis) &&
                msg.processingState != HNCMProcessingState.EXPIRED
        }
    }

    suspend fun markProcessing(userId: String, messageId: String) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("processing_state", HNCMProcessingState.PROCESSING.wireValue)
        }
        dbHelper.writableDatabase.update(
            HNCMDatabaseHelper.TABLE_MESSAGES,
            values,
            "user_id = ? AND message_id = ? AND processing_state != ?",
            arrayOf(userId, messageId, HNCMProcessingState.DISPLAYED.wireValue)
        )
    }

    suspend fun markRendered(
        userId: String,
        messageId: String,
        displayedAtEpochMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("is_rendered", 1)
            put("processing_state", HNCMProcessingState.DISPLAYED.wireValue)
            put("displayed_at", displayedAtEpochMillis)
            putNull("last_error")
        }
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

    suspend fun markRenderRetryPending(
        userId: String,
        messageId: String,
        reason: String
    ) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            UPDATE ${HNCMDatabaseHelper.TABLE_MESSAGES}
            SET processing_state = ?,
                display_attempts = display_attempts + 1,
                last_error = ?
            WHERE user_id = ? AND message_id = ? AND is_rendered = 0
            """.trimIndent(),
            arrayOf(
                HNCMProcessingState.FAILED_RETRY_PENDING.wireValue,
                reason.take(200),
                userId,
                messageId
            )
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
            put("processing_state", HNCMProcessingState.EXPIRED.wireValue)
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
        db.delete(HNCMDatabaseHelper.TABLE_SYNC_CURSORS, "user_id = ?", arrayOf(userId))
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
                   deep_link, reference_type, reference_id, created_at, created_at_iso,
                   expires_at, synced_at, read_at, displayed_at, is_rendered,
                   processing_state, display_attempts, last_error, source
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
                    createdAtIso = if (c.isNull(10)) null else c.getString(10),
                    expiresAtEpochMillis = if (c.isNull(11)) null else c.getLong(11),
                    syncedAtEpochMillis = if (c.isNull(12)) null else c.getLong(12),
                    readAtEpochMillis = if (c.isNull(13)) null else c.getLong(13),
                    displayedAtEpochMillis = if (c.isNull(14)) null else c.getLong(14),
                    isRendered = c.getInt(15) == 1,
                    processingState = HNCMProcessingState.fromWire(c.getString(16)),
                    displayAttempts = c.getInt(17),
                    lastError = if (c.isNull(18)) null else c.getString(18),
                    source = if (c.isNull(19)) HNCMMessage.SOURCE_HNCM else c.getString(19)
                )
            }
        }
        return out
    }

    private data class ExistingRow(
        val state: HNCMMessageState,
        val syncedAt: Long?,
        val readAt: Long?,
        val displayedAt: Long?,
        val isRendered: Boolean,
        val processingState: HNCMProcessingState,
        val displayAttempts: Int,
        val lastError: String?,
        val source: String
    )

    private fun findExistingRow(
        db: SQLiteDatabase,
        userId: String,
        messageId: String
    ): ExistingRow? {
        db.rawQuery(
            """
            SELECT state, synced_at, read_at, displayed_at, is_rendered,
                   processing_state, display_attempts, last_error, source
            FROM ${HNCMDatabaseHelper.TABLE_MESSAGES}
            WHERE user_id = ? AND message_id = ?
            """.trimIndent(),
            arrayOf(userId, messageId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return ExistingRow(
                state = HNCMMessageState.fromWire(c.getString(0)),
                syncedAt = if (c.isNull(1)) null else c.getLong(1),
                readAt = if (c.isNull(2)) null else c.getLong(2),
                displayedAt = if (c.isNull(3)) null else c.getLong(3),
                isRendered = c.getInt(4) == 1,
                processingState = HNCMProcessingState.fromWire(c.getString(5)),
                displayAttempts = c.getInt(6),
                lastError = if (c.isNull(7)) null else c.getString(7),
                source = if (c.isNull(8)) HNCMMessage.SOURCE_HNCM else c.getString(8)
            )
        }
    }

    private fun hasDisplayedMatchingContentKey(
        db: SQLiteDatabase,
        userId: String,
        contentKey: String,
        excludeMessageId: String
    ): Boolean {
        db.rawQuery(
            """
            SELECT 1 FROM ${HNCMDatabaseHelper.TABLE_MESSAGES}
            WHERE user_id = ? AND content_key = ? AND message_id != ?
              AND (is_rendered = 1 OR processing_state = ?)
            LIMIT 1
            """.trimIndent(),
            arrayOf(userId, contentKey, excludeMessageId, HNCMProcessingState.DISPLAYED.wireValue)
        ).use { c ->
            return c.moveToFirst()
        }
    }

    private fun isContentKeyRead(
        db: SQLiteDatabase,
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
        db: SQLiteDatabase,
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
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    private fun pruneOverflow(db: SQLiteDatabase, userId: String) {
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
