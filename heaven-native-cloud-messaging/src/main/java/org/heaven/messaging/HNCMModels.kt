package org.heaven.messaging

enum class HNCMAudienceType(val wireValue: String) {
    ALL_USERS("all_users"),
    SPECIFIC_USER("specific_user"),
    SPECIFIC_DEVICE("specific_device"),
    GROUP("group");

    companion object {
        fun fromWire(value: String?): HNCMAudienceType =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: SPECIFIC_USER
    }
}

enum class HNCMCategory(val wireValue: String, val defaultChannelId: String) {
    MATCHES("matches", HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS),
    TEAM("team", HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES),
    WALLET("wallet", HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES),
    ANNOUNCEMENT("announcement", HNCMConfiguration.CHANNEL_CLOUD_ANNOUNCEMENTS),
    SYSTEM("system", HNCMConfiguration.CHANNEL_CLOUD_ANNOUNCEMENTS);

    companion object {
        fun fromWire(value: String?): HNCMCategory =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: SYSTEM
    }
}

enum class HNCMMessageState(val wireValue: String) {
    CREATED("created"),
    PUBLISHED("published"),
    AVAILABLE("available"),
    PENDING_SYNC("pending_sync"),
    SYNCED("synced"),
    READ("read"),
    EXPIRED("expired");

    companion object {
        fun fromWire(value: String?): HNCMMessageState =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: AVAILABLE
    }
}

/**
 * Explicit local system-notification delivery lifecycle (kept strictly separate from Inbox read state).
 */
enum class HNCMProcessingState(val wireValue: String) {
    PENDING("PENDING"),
    RETRIEVED("RETRIEVED"),
    PROCESSING("PROCESSING"),
    DISPLAYED("DISPLAYED"),
    EXPIRED("EXPIRED"),
    FAILED_RETRY_PENDING("FAILED_RETRY_PENDING");

    companion object {
        fun fromWire(value: String?): HNCMProcessingState =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: PENDING
    }
}

/**
 * Explicit trigger sources recorded on every HNCM sync correlation ID.
 */
enum class HNCMSyncTrigger(val wireValue: String) {
    FIRST_LAUNCH("first_launch"),
    APP_LAUNCH("app_launch"),
    FOREGROUND("foreground"),
    AUTH_RESTORED("auth_restored"),
    ACCOUNT_SWITCHED("account_switched"),
    NETWORK_RESTORED("network_restored"),
    WORK_MANAGER("work_manager"),
    BOOT_RECOVERY("boot_recovery"),
    MANUAL_RETRY("manual_retry"),
    INBOX_REFRESH("inbox_refresh"),
    REALTIME_SIGNAL("realtime_signal")
}

/**
 * Structured outcome of attempting to post an Android System Notification.
 */
sealed interface HNCMRenderOutcome {
    data object Displayed : HNCMRenderOutcome
    data object BlockedPermissionDenied : HNCMRenderOutcome
    data object BlockedAppNotificationsDisabled : HNCMRenderOutcome
    data class BlockedChannelDisabled(val channelId: String) : HNCMRenderOutcome
    data object SkippedExpired : HNCMRenderOutcome
    data object SkippedRead : HNCMRenderOutcome
    data object SkippedPreferenceDisabled : HNCMRenderOutcome
    data class Failed(val reason: String, val throwable: Throwable? = null) : HNCMRenderOutcome
}

enum class HNCMConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    OFFLINE,
    UNAUTHORIZED
}

data class HNCMMessage(
    val id: String,
    val title: String,
    val description: String,
    val category: HNCMCategory,
    val audienceType: HNCMAudienceType = HNCMAudienceType.SPECIFIC_USER,
    val state: HNCMMessageState = HNCMMessageState.SYNCED,
    val deepLink: String? = null,
    val referenceType: String? = null,
    val referenceId: String? = null,
    val createdAtEpochMillis: Long = System.currentTimeMillis(),
    val createdAtIso: String? = null,
    val expiresAtEpochMillis: Long? = null,
    val syncedAtEpochMillis: Long? = null,
    val readAtEpochMillis: Long? = null,
    val displayedAtEpochMillis: Long? = null,
    val isRendered: Boolean = false,
    val processingState: HNCMProcessingState = if (isRendered) HNCMProcessingState.DISPLAYED else HNCMProcessingState.PENDING,
    val displayAttempts: Int = 0,
    val lastError: String? = null,
    val source: String = SOURCE_HNCM
) {
    val isRead: Boolean get() = state == HNCMMessageState.READ || readAtEpochMillis != null

    val isDisplayed: Boolean
        get() = isRendered || processingState == HNCMProcessingState.DISPLAYED || displayedAtEpochMillis != null

    fun isExpired(nowEpochMillis: Long = System.currentTimeMillis()): Boolean =
        state == HNCMMessageState.EXPIRED ||
            processingState == HNCMProcessingState.EXPIRED ||
            (expiresAtEpochMillis != null && expiresAtEpochMillis <= nowEpochMillis)

    companion object {
        const val SOURCE_HNCM = "hncm"
        const val SOURCE_NOTIFICATIONS = "notifications"
    }
}

data class HNCMDeviceRegistration(
    val deviceId: String,
    val userId: String,
    val applicationId: String,
    val installationId: String,
    val platform: String = "android",
    val sdkVersion: String = HNCMConfiguration.HNCM_SDK_VERSION,
    val appVersion: String,
    val notificationsEnabled: Boolean = true,
    val isActive: Boolean = true,
    val registeredAtEpochMillis: Long = System.currentTimeMillis(),
    val lastSyncAtEpochMillis: Long? = null
)

data class HNCMNotificationPreferences(
    val cloudNotificationsEnabled: Boolean = true,
    val matchReminders: Boolean = true,
    val roomCredentials: Boolean = true,
    val walletAlerts: Boolean = true,
    val teamInvites: Boolean = true,
    val cloudAnnouncements: Boolean = true
) {
    fun allows(category: HNCMCategory): Boolean {
        if (!cloudNotificationsEnabled) return false
        return when (category) {
            HNCMCategory.MATCHES -> matchReminders || roomCredentials
            HNCMCategory.TEAM -> teamInvites
            HNCMCategory.WALLET -> walletAlerts
            HNCMCategory.ANNOUNCEMENT, HNCMCategory.SYSTEM -> cloudAnnouncements
        }
    }
}

sealed interface HNCMSyncResult {
    data class Success(
        val fetchedCount: Int,
        val newlyRenderedCount: Int,
        val flushedAckCount: Int,
        val expiredCount: Int,
        val correlationId: String = "",
        val failedRenderCount: Int = 0,
        val blockedBySystemCount: Int = 0,
        val alreadyDisplayedCount: Int = 0,
        val filteredByPreferenceCount: Int = 0
    ) : HNCMSyncResult

    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val isTransientNetworkError: Boolean = false,
        val correlationId: String = ""
    ) : HNCMSyncResult
}
