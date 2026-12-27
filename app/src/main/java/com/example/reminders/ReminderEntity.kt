package com.example.reminders

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object ReminderEventType {
    const val TOURNAMENT_JOIN_30M = "TOURNAMENT_JOIN_30M"
    const val TOURNAMENT_JOIN_10M = "TOURNAMENT_JOIN_10M"
    const val WITHDRAWAL_FOLLOWUP = "WITHDRAWAL_FOLLOWUP"
    const val WALLET_UPDATE = "WALLET_UPDATE"
}

object ReminderState {
    const val CREATED = "CREATED"
    const val SCHEDULED = "SCHEDULED"
    const val TRIGGERED = "TRIGGERED"
    const val DISMISSED = "DISMISSED"
    const val CANCELLED = "CANCELLED"
    const val EXPIRED = "EXPIRED"
}

@Entity(
    tableName = "local_reminders",
    indices = [
        Index(value = ["relatedEntityId"]),
        Index(value = ["state", "scheduledAtEpochMillis"])
    ]
)
data class ReminderEntity(
    @PrimaryKey val reminderId: String,
    val eventType: String,
    val relatedEntityId: String,
    val scheduledAtEpochMillis: Long,
    val state: String,
    val title: String,
    val description: String,
    val channelId: String,
    val deepLinkUri: String? = null,
    val lastKnownStatus: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long
)
