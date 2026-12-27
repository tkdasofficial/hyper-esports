package org.heaven.messaging

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * Renders minimal native Android system notifications:
 * - App icon on the left
 * - Plain-text title at the top-right
 * - Plain-text description underneath
 * - VISIBILITY_PRIVATE on lock screen to avoid exposing sensitive details
 * - Stable notification ID derived from message ID to prevent duplicate alerts
 */
class HNCMNotificationRenderer(
    private val context: Context,
    private val configuration: HNCMConfiguration
) {
    private val appContext = context.applicationContext
    private val notificationManager: NotificationManager =
        appContext.getSystemService(NotificationManager::class.java)

    fun ensureChannelsCreated() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channels = configuration.defaultChannels.map { spec ->
            NotificationChannel(spec.id, spec.name, spec.importance).apply {
                description = spec.description
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
        }
        notificationManager.createNotificationChannels(channels)
    }

    fun canPostNotifications(): Boolean {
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

    fun render(message: HNCMMessage): Boolean {
        if (message.isExpired() || message.isRead) return false
        if (!canPostNotifications()) return false
        ensureChannelsCreated()

        val channelId = message.category.defaultChannelId
        val notificationId = stableNotificationId(message.id)
        val priority = if (channelId == HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val tapIntent = configuration.deepLinkIntentFactory?.createIntent(appContext, message)
            ?: appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)

        val pendingIntent = tapIntent?.let { intent ->
            PendingIntent.getActivity(
                appContext,
                notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notification = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(configuration.smallIconRes)
            .setContentTitle(message.title)
            .setContentText(message.description)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.description))
            .setPriority(priority)
            .setCategory(
                if (channelId == HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS) {
                    NotificationCompat.CATEGORY_EVENT
                } else {
                    NotificationCompat.CATEGORY_MESSAGE
                }
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (pendingIntent != null) setContentIntent(pendingIntent)
            }
            .build()

        return try {
            NotificationManagerCompat.from(appContext).notify(notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancel(messageId: String) {
        notificationManager.cancel(stableNotificationId(messageId))
    }

    companion object {
        fun stableNotificationId(stableKey: String): Int {
            val hash = stableKey.hashCode()
            return if (hash == Int.MIN_VALUE) 1 else abs(hash)
        }
    }
}
