package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * AlarmManager BroadcastReceiver for timely Hyper Auto Reminders.
 * Always verifies authoritative Room state before posting a native notification so
 * cancelled, expired, or already-triggered reminders never fire twice.
 */
class HyperReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderScheduler.ACTION_FIRE_REMINDER) return
        val reminderId = intent.getStringExtra(ReminderScheduler.KEY_REMINDER_ID)
            ?.takeIf { it.isNotBlank() } ?: return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dao = ReminderDatabase.getInstance(appContext).reminderDao()
                val reminder = dao.getById(reminderId) ?: return@launch
                if (reminder.state != ReminderState.SCHEDULED) return@launch

                val now = System.currentTimeMillis()
                // Avoid firing stale match alarms that are more than 15 minutes overdue
                if (now - reminder.scheduledAtEpochMillis > MAX_OVERDUE_FIRE_MS) {
                    dao.updateState(reminderId, ReminderState.EXPIRED, now)
                    return@launch
                }

                ReminderNotificationPoster.post(
                    context = appContext,
                    reminderId = reminder.reminderId,
                    channelId = reminder.channelId,
                    title = reminder.title,
                    description = reminder.description,
                    deepLinkUri = reminder.deepLinkUri
                )
                dao.updateState(reminderId, ReminderState.TRIGGERED, now)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val MAX_OVERDUE_FIRE_MS = 15L * 60L * 1000L
    }
}
