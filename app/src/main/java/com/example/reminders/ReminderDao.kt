package com.example.reminders

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {

    @Query("SELECT * FROM local_reminders ORDER BY scheduledAtEpochMillis ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM local_reminders WHERE reminderId = :reminderId LIMIT 1")
    suspend fun getById(reminderId: String): ReminderEntity?

    @Query("SELECT * FROM local_reminders WHERE relatedEntityId = :entityId")
    suspend fun getByEntityId(entityId: String): List<ReminderEntity>

    @Query("SELECT * FROM local_reminders WHERE eventType IN (:eventTypes)")
    suspend fun getByEventTypes(eventTypes: List<String>): List<ReminderEntity>

    @Query("SELECT * FROM local_reminders WHERE state = :state ORDER BY scheduledAtEpochMillis ASC")
    suspend fun getByState(state: String): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: ReminderEntity)

    @Query("UPDATE local_reminders SET state = :state, updatedAtEpochMillis = :updatedAt WHERE reminderId = :reminderId")
    suspend fun updateState(reminderId: String, state: String, updatedAt: Long)

    @Query("UPDATE local_reminders SET state = :state, lastKnownStatus = :lastStatus, updatedAtEpochMillis = :updatedAt WHERE reminderId = :reminderId")
    suspend fun updateStateAndStatus(
        reminderId: String,
        state: String,
        lastStatus: String?,
        updatedAt: Long
    )

    @Query("DELETE FROM local_reminders")
    suspend fun clearAll()
}
