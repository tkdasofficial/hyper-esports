package com.example.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import org.heaven.messaging.HNCMConfiguration
import kotlin.math.abs

/**
 * Minimal native Android notification poster for Hyper Auto Reminders.
 * Uses the Hyper eSports launcher icon, plain-text title & description, private lockscreen
 * visibility, and stable notification IDs to prevent duplicate alerts.
 */
object ReminderNotificationPoster {

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
        val channels = listOf(
            NotificationChannel(
                HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS,
                "Tournament Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Upcoming match countdowns and tournament updates."
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            },
            NotificationChannel(
                HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                "Account and Wallet Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Deposits, withdrawals, payouts, and team alerts."
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
        )
        nm.createNotificationChannels(channels)
    }

    fun canPost(context: Context): Boolean {
        val appContext = context.applicationContext
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun post(
        context: Context,
        reminderId: String,
        channelId: String,
        title: String,
        description: String,
        deepLinkUri: String? = null
    ): Boolean {
        val appContext = context.applicationContext
        if (!canPost(appContext)) return false
        ensureChannels(appContext)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appContext.getSystemService(NotificationManager::class.java)
            val ch = nm.getNotificationChannel(channelId)
            if (ch != null && ch.importance == NotificationManager.IMPORTANCE_NONE) {
                return false
            }
        }

        val notificationId = stableNotificationId(reminderId)
        val tag = notificationTag(reminderId)
        val launchIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (!deepLinkUri.isNullOrBlank()) {
                action = Intent.ACTION_VIEW
                data = Uri.parse(deepLinkUri)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val priority = if (channelId == HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val notification = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(description)
            .setStyle(NotificationCompat.BigTextStyle().bigText(description))
            .setPriority(priority)
            .setCategory(
                if (channelId == HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS) {
                    NotificationCompat.CATEGORY_EVENT
                } else {
                    NotificationCompat.CATEGORY_STATUS
                }
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(appContext).notify(tag, notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancelNotification(context: Context, reminderId: String) {
        val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
        nm.cancel(notificationTag(reminderId), stableNotificationId(reminderId))
    }

    fun notificationTag(reminderId: String): String = "hyper_rem_$reminderId"

    fun stableNotificationId(reminderId: String): Int {
        val hash = reminderId.hashCode()
        return if (hash == Int.MIN_VALUE) 2 else abs(hash)
    }
}
