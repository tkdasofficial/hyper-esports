package org.heaven.messaging

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Lightweight SQLite store internal to the HNCM SDK.
 * Avoids imposing KSP/Room annotation processors on host apps integrating this SDK.
 */
internal class HNCMDatabaseHelper(
    context: Context,
    dbName: String = DEFAULT_DB_NAME
) : SQLiteOpenHelper(context.applicationContext, dbName, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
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
                expires_at INTEGER,
                synced_at INTEGER,
                read_at INTEGER,
                is_rendered INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (user_id, message_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_hncm_msg_user_created ON $TABLE_MESSAGES (user_id, created_at DESC)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_hncm_msg_user_content ON $TABLE_MESSAGES (user_id, content_key)"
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Additive upgrades go here; version 1 is the initial schema.
        onCreate(db)
    }

    companion object {
        const val DEFAULT_DB_NAME = "heaven_hncm.db"
        const val DB_VERSION = 1

        const val TABLE_MESSAGES = "hncm_messages"
        const val TABLE_PENDING_ACKS = "hncm_pending_acks"
        const val TABLE_READ_KEYS = "hncm_read_keys"

        const val ACK_TYPE_DELIVERED = "delivered"
        const val ACK_TYPE_READ = "read"
    }
}
