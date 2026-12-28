package com.example.reminders

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [ReminderEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ReminderDatabase : RoomDatabase() {
    abstract fun reminderDao(): ReminderDao

    companion object {
        const val DATABASE_NAME = "hyper_auto_reminders.db"

        /**
         * Explicit non-destructive migrations registry.
         * Never attach fallbackToDestructiveMigration() — existing scheduled and historical
         * reminder records must always survive app upgrades intact.
         */
        val MIGRATIONS: Array<Migration> = emptyArray()

        @Volatile
        private var instance: ReminderDatabase? = null

        fun buildDatabase(
            context: Context,
            name: String = DATABASE_NAME,
            allowMainThreadQueries: Boolean = false
        ): ReminderDatabase {
            val builder = Room.databaseBuilder(
                context.applicationContext,
                ReminderDatabase::class.java,
                name
            ).addMigrations(*MIGRATIONS)
            if (allowMainThreadQueries) {
                builder.allowMainThreadQueries()
            }
            return builder.build()
        }

        fun getInstance(context: Context): ReminderDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context).also {
                    instance = it
                }
            }
        }
    }
}
