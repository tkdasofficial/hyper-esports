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
    val expiresAtEpochMillis: Long? = null,
    val syncedAtEpochMillis: Long? = null,
    val readAtEpochMillis: Long? = null,
    val isRendered: Boolean = false
) {
    val isRead: Boolean get() = state == HNCMMessageState.READ || readAtEpochMillis != null

    fun isExpired(nowEpochMillis: Long = System.currentTimeMillis()): Boolean =
        state == HNCMMessageState.EXPIRED ||
            (expiresAtEpochMillis != null && expiresAtEpochMillis <= nowEpochMillis)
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
        val expiredCount: Int
    ) : HNCMSyncResult

    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val isTransientNetworkError: Boolean = false
    ) : HNCMSyncResult
}
