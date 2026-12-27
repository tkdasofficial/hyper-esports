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
 * - Monochrome small icon on the left
 * - Plain-text title
 * - Plain-text description underneath
 * - VISIBILITY_PRIVATE on lock screen
 * - Unique (tag, id) pair so two distinct messages can NEVER collide or overwrite each other
 *
 * Strictly checks runtime permission, app-level notification toggle, AND target channel importance.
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
                enableVibration(true)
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

    fun isChannelEnabled(channelId: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val channel = notificationManager.getNotificationChannel(channelId) ?: return true
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !channel.group.isNullOrBlank()) {
            val group = notificationManager.getNotificationChannelGroup(channel.group)
            if (group != null && group.isBlocked) return false
        }
        return true
    }

    fun diagnosticsSummary(channelId: String): String {
        val appEnabled = NotificationManagerCompat.from(appContext).areNotificationsEnabled()
        val permGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val channelImportance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.getNotificationChannel(channelId)?.importance ?: -1
        } else {
            -1
        }
        return "appEnabled=$appEnabled permGranted=$permGranted channel=$channelId importance=$channelImportance"
    }

    /**
     * Backwards-compatible Boolean wrapper for callers that only need success/failure.
     */
    fun render(message: HNCMMessage): Boolean = renderDetailed(message) is HNCMRenderOutcome.Displayed

    fun renderDetailed(
        message: HNCMMessage,
        correlationId: String? = null
    ): HNCMRenderOutcome {
        if (message.isExpired()) return HNCMRenderOutcome.SkippedExpired
        if (message.isRead) return HNCMRenderOutcome.SkippedRead

        ensureChannelsCreated()
        val channelId = message.category.defaultChannelId

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                HNCMLogger.warn(
                    event = "render_blocked_permission",
                    correlationId = correlationId,
                    details = "msgId=${message.id} ${diagnosticsSummary(channelId)}"
                )
                return HNCMRenderOutcome.BlockedPermissionDenied
            }
        }

        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            HNCMLogger.warn(
                event = "render_blocked_app_disabled",
                correlationId = correlationId,
                details = "msgId=${message.id} ${diagnosticsSummary(channelId)}"
            )
            return HNCMRenderOutcome.BlockedAppNotificationsDisabled
        }

        if (!isChannelEnabled(channelId)) {
            HNCMLogger.warn(
                event = "render_blocked_channel_disabled",
                correlationId = correlationId,
                details = "msgId=${message.id} ${diagnosticsSummary(channelId)}"
            )
            return HNCMRenderOutcome.BlockedChannelDisabled(channelId)
        }

        val notificationId = stableNotificationId(message.id)
        val notificationTag = notificationTag(message.id)
        val priority = if (
            channelId == HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS ||
            channelId == HNCMConfiguration.CHANNEL_CLOUD_ANNOUNCEMENTS
        ) {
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

        return try {
            HNCMLogger.info(
                event = "render_started",
                correlationId = correlationId,
                details = "msgId=${message.id} channel=$channelId tag=$notificationTag id=$notificationId"
            )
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

            NotificationManagerCompat.from(appContext).notify(notificationTag, notificationId, notification)
            HNCMLogger.info(
                event = "render_posted",
                correlationId = correlationId,
                details = "msgId=${message.id} channel=$channelId"
            )
            HNCMRenderOutcome.Displayed
        } catch (se: SecurityException) {
            HNCMLogger.warn(
                event = "render_security_exception",
                correlationId = correlationId,
                details = "msgId=${message.id} reason=${se.message}"
            )
            HNCMRenderOutcome.BlockedPermissionDenied
        } catch (ex: Exception) {
            HNCMLogger.error(
                event = "render_failed",
                correlationId = correlationId,
                details = "msgId=${message.id} channel=$channelId",
                throwable = ex
            )
            HNCMRenderOutcome.Failed(ex.message ?: ex::class.java.simpleName, ex)
        }
    }

    fun cancel(messageId: String) {
        notificationManager.cancel(notificationTag(messageId), stableNotificationId(messageId))
    }

    companion object {
        fun notificationTag(messageId: String): String = "hncm_$messageId"

        fun stableNotificationId(stableKey: String): Int {
            // FNV-1a 32-bit hash for even distribution; combined with unique tag above so collisions never overwrite.
            var hash = 0x811c9dc5.toInt()
            for (ch in stableKey) {
                hash = hash xor ch.code
                hash *= 0x01000193
            }
            return if (hash == Int.MIN_VALUE) 1 else abs(hash)
        }
    }
}
