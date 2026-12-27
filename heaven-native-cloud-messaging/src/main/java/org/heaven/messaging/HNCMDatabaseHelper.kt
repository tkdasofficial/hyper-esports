package org.heaven.messaging

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Lightweight SQLite store internal to the HNCM SDK.
 * Avoids imposing KSP/Room annotation processors on host apps integrating this SDK.
 *
 * Version 2 adds explicit system-notification lifecycle columns (kept strictly separate
 * from Inbox read state) and user-scoped incremental sync cursors.
 */
internal class HNCMDatabaseHelper(
    context: Context,
    dbName: String = DEFAULT_DB_NAME
) : SQLiteOpenHelper(context.applicationContext, dbName, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        createTables(db)
        createIndexes(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Create any brand-new tables first without touching indexes that depend on migrated columns.
        createTables(db)
        if (oldVersion < 2) {
            addColumnIfMissing(db, TABLE_MESSAGES, "created_at_iso", "TEXT")
            addColumnIfMissing(db, TABLE_MESSAGES, "processing_state", "TEXT NOT NULL DEFAULT 'PENDING'")
            addColumnIfMissing(db, TABLE_MESSAGES, "displayed_at", "INTEGER")
            addColumnIfMissing(db, TABLE_MESSAGES, "display_attempts", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, TABLE_MESSAGES, "last_error", "TEXT")
            addColumnIfMissing(db, TABLE_MESSAGES, "source", "TEXT NOT NULL DEFAULT 'hncm'")

            // Backfill existing v1 rendered rows so upgrading never re-posts already-shown alerts.
            db.execSQL(
                "UPDATE $TABLE_MESSAGES SET processing_state = 'DISPLAYED', displayed_at = coalesce(synced_at, created_at) WHERE is_rendered = 1"
            )
            db.execSQL(
                "UPDATE $TABLE_MESSAGES SET processing_state = 'EXPIRED' WHERE state = 'expired' AND is_rendered = 0"
            )
        }
        createIndexes(db)
    }

    private fun createTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_MESSAGES (
                message_id TEXT NOT NULL,
                user_id TEXT NOT NULL,
                content_key TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT NOT NULL,
                category TEXT NOT NULL,
                audience_type TEXT NOT NULL,
                state TEXT NOT NULL,
                deep_link TEXT,
                reference_type TEXT,
                reference_id TEXT,
                created_at INTEGER NOT NULL,
                created_at_iso TEXT,
                expires_at INTEGER,
                synced_at INTEGER,
                read_at INTEGER,
                is_rendered INTEGER NOT NULL DEFAULT 0,
                processing_state TEXT NOT NULL DEFAULT 'PENDING',
                displayed_at INTEGER,
                display_attempts INTEGER NOT NULL DEFAULT 0,
                last_error TEXT,
                source TEXT NOT NULL DEFAULT 'hncm',
                PRIMARY KEY (user_id, message_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PENDING_ACKS (
                ack_id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id TEXT NOT NULL,
                device_id TEXT NOT NULL,
                message_id TEXT NOT NULL,
                ack_type TEXT NOT NULL,
                attempts INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                UNIQUE(user_id, device_id, message_id, ack_type)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_READ_KEYS (
                user_id TEXT NOT NULL,
                content_key TEXT NOT NULL,
                read_at INTEGER NOT NULL,
                PRIMARY KEY (user_id, content_key)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SYNC_CURSORS (
                user_id TEXT NOT NULL,
                source TEXT NOT NULL,
                last_created_at_iso TEXT,
                last_message_id TEXT,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (user_id, source)
            )
            """.trimIndent()
        )
    }

    private fun createIndexes(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_hncm_msg_user_created ON $TABLE_MESSAGES (user_id, created_at DESC)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_hncm_msg_user_content ON $TABLE_MESSAGES (user_id, content_key)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_hncm_msg_user_proc ON $TABLE_MESSAGES (user_id, processing_state)"
        )
    }

    private fun addColumnIfMissing(
        db: SQLiteDatabase,
        table: String,
        column: String,
        definition: String
    ) {
        val exists = db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getString(1).equals(column, ignoreCase = true)) {
                    found = true
                    break
                }
            }
            found
        }
        if (!exists) {
            db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
        }
    }

    companion object {
        const val DEFAULT_DB_NAME = "heaven_hncm.db"
        const val DB_VERSION = 2

        const val TABLE_MESSAGES = "hncm_messages"
        const val TABLE_PENDING_ACKS = "hncm_pending_acks"
        const val TABLE_READ_KEYS = "hncm_read_keys"
        const val TABLE_SYNC_CURSORS = "hncm_sync_cursors"

        const val ACK_TYPE_DELIVERED = "delivered"
        const val ACK_TYPE_READ = "read"
    }
}
