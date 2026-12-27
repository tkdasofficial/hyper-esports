package org.heaven.messaging

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes

/**
 * Auth credentials provider supplied by the host application.
 * The SDK never stores raw credentials or service-role keys.
 */
interface HNCMAuthProvider {
    suspend fun getAccessToken(): String?
    suspend fun getUserId(): String?
    suspend fun refreshAccessToken(): String? = null
}

/**
 * Optional hook allowing the host application to build a validated Intent
 * for notification tap destinations without coupling the SDK to app Activities.
 */
fun interface HNCMDeepLinkIntentFactory {
    fun createIntent(context: Context, message: HNCMMessage): Intent?
}

/**
 * Channel specification rendered natively by Android's NotificationManager.
 */
data class HNCMChannelSpec(
    val id: String,
    val name: String,
    val description: String,
    val importance: Int = HNCMNotificationImportance.DEFAULT
)

object HNCMNotificationImportance {
    const val NONE = 0
    const val LOW = 2
    const val DEFAULT = 3
    const val HIGH = 4
}

/**
 * Configuration passed to [HNCM.initialize].
 * Contains only public Supabase project identifiers and client app metadata.
 *
 * Scalability defaults:
 * - [enableRealtimeSignal] defaults to `false` so 10,000+ active installs never hold open
 *   10,000+ permanent Supabase Realtime WebSocket connections.
 * - [enableLegacyNotificationsFallback] defaults to `true` so announcements stored in
 *   `public.notifications` (existing Inbox table) are also processed and rendered as native
 *   Android system notifications with cross-source deduplication.
 */
data class HNCMConfiguration(
    val supabaseUrl: String,
    val supabasePublishableKey: String,
    val applicationId: String,
    val appVersion: String,
    @DrawableRes val smallIconRes: Int,
    val sdkVersion: String = HNCM_SDK_VERSION,
    val defaultChannels: List<HNCMChannelSpec> = defaultHNCMChannels(),
    val deepLinkIntentFactory: HNCMDeepLinkIntentFactory? = null,
    val periodicSyncIntervalMinutes: Long = 30L,
    val maxSyncRetries: Int = 3,
    val maxInboxItems: Int = 200,
    val maxPagesPerSync: Int = 5,
    val enableRealtimeSignal: Boolean = false,
    val enableLegacyNotificationsFallback: Boolean = true
) {
    init {
        require(supabaseUrl.startsWith("https://")) {
            "HNCM supabaseUrl must use HTTPS."
        }
        require(supabasePublishableKey.isNotBlank()) {
            "HNCM supabasePublishableKey must not be blank."
        }
        require(applicationId.isNotBlank()) {
            "HNCM applicationId must not be blank."
        }
        require(periodicSyncIntervalMinutes >= 15L) {
            "Android WorkManager requires periodic sync intervals of at least 15 minutes."
        }
    }

    companion object {
        const val HNCM_SDK_VERSION = "1.1.0"

        const val CHANNEL_TOURNAMENT_REMINDERS = "tournament_reminders"
        const val CHANNEL_ACCOUNT_WALLET_UPDATES = "account_wallet_updates"
        const val CHANNEL_CLOUD_ANNOUNCEMENTS = "cloud_announcements"

        fun defaultHNCMChannels(): List<HNCMChannelSpec> = listOf(
            HNCMChannelSpec(
                id = CHANNEL_TOURNAMENT_REMINDERS,
                name = "Tournament Reminders",
                description = "Upcoming match countdowns and tournament updates.",
                importance = HNCMNotificationImportance.HIGH
            ),
            HNCMChannelSpec(
                id = CHANNEL_ACCOUNT_WALLET_UPDATES,
                name = "Account and Wallet Updates",
                description = "Deposits, withdrawals, payouts, and team alerts.",
                importance = HNCMNotificationImportance.DEFAULT
            ),
            HNCMChannelSpec(
                id = CHANNEL_CLOUD_ANNOUNCEMENTS,
                name = "Cloud Announcements",
                description = "Official announcements from Hyper eSports.",
                importance = HNCMNotificationImportance.HIGH
            )
        )
    }
}
