package com.example.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Coordinates AlarmManager (for timely user-facing tournament reminders) and WorkManager
 * (for battery-friendly recovery & withdrawal status follow-ups).
 *
 * Play Policy compliant: NEVER requires USE_EXACT_ALARM; calls setExactAndAllowWhileIdle only
 * if AlarmManager.canScheduleExactAlarms() is true, otherwise safely uses setAndAllowWhileIdle.
 */
class ReminderScheduler(context: Context) {

    private val appContext = context.applicationContext
    private val alarmManager: AlarmManager? =
        appContext.getSystemService(AlarmManager::class.java)
    private val workManager: WorkManager? = runCatching {
        WorkManager.getInstance(appContext)
    }.getOrNull()

    fun schedule(reminder: ReminderEntity, nowEpochMillis: Long = System.currentTimeMillis()) {
        val delayMs = (reminder.scheduledAtEpochMillis - nowEpochMillis).coerceAtLeast(0L)

        // Schedule AlarmManager backup for match countdown reminders
        if (reminder.eventType == ReminderEventType.TOURNAMENT_JOIN_30M ||
            reminder.eventType == ReminderEventType.TOURNAMENT_JOIN_10M
        ) {
            val pi = alarmPendingIntent(reminder.reminderId, createIfMissing = true)
            if (pi != null && alarmManager != null) {
                try {
                    val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        alarmManager.canScheduleExactAlarms()
                    } else {
                        true
                    }
                    if (canExact) {
                        alarmManager.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            reminder.scheduledAtEpochMillis,
                            pi
                        )
                    } else {
                        alarmManager.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            reminder.scheduledAtEpochMillis,
                            pi
                        )
                    }
                } catch (_: SecurityException) {
                    runCatching {
                        alarmManager?.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            reminder.scheduledAtEpochMillis,
                            pi
                        )
                    }
                }
            }
        }

        // Enqueue unique WorkManager backup / status follow-up job
        val wm = workManager ?: return
        val input = Data.Builder()
            .putString(KEY_REMINDER_ID, reminder.reminderId)
            .build()

        val reqBuilder = OneTimeWorkRequestBuilder<HyperReminderWorker>()
            .setInputData(input)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_HYPER_REMINDER)

        if (reminder.eventType == ReminderEventType.WITHDRAWAL_FOLLOWUP) {
            reqBuilder.setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
        }

        wm.enqueueUniqueWork(
            uniqueWorkName(reminder.reminderId),
            ExistingWorkPolicy.REPLACE,
            reqBuilder.build()
        )
    }

    fun cancel(reminderId: String) {
        val pi = alarmPendingIntent(reminderId, createIfMissing = false)
        if (pi != null && alarmManager != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
        workManager?.cancelUniqueWork(uniqueWorkName(reminderId))
        ReminderNotificationPoster.cancelNotification(appContext, reminderId)
    }

    fun cancelAll() {
        workManager?.cancelAllWorkByTag(TAG_HYPER_REMINDER)
    }

    private fun alarmPendingIntent(reminderId: String, createIfMissing: Boolean): PendingIntent? {
        val intent = Intent(appContext, HyperReminderReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            putExtra(KEY_REMINDER_ID, reminderId)
        }
        val requestCode = stableRequestCode(reminderId)
        val flags = if (createIfMissing) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(appContext, requestCode, intent, flags)
    }

    companion object {
        const val ACTION_FIRE_REMINDER = "com.heaven.hyperesports.action.FIRE_REMINDER"
        const val KEY_REMINDER_ID = "reminder_id"
        const val TAG_HYPER_REMINDER = "hyper_auto_reminder"

        fun uniqueWorkName(reminderId: String): String = "hyper_rem_$reminderId"

        fun stableRequestCode(reminderId: String): Int {
            val hash = ("alarm_$reminderId").hashCode()
            return if (hash == Int.MIN_VALUE) 3 else abs(hash)
        }
    }
}
