package org.heaven.messaging

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Manages HNCM cloud notification preferences locally and synchronizes them to Supabase.
 */
class HNCMPreferencesManager(
    context: Context,
    private val transport: HNCMTransport,
    private val deviceManager: HNCMDeviceRegistrationManager,
    private val authProvider: HNCMAuthProvider
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(loadLocal())
    val preferences: StateFlow<HNCMNotificationPreferences> = _preferences.asStateFlow()

    fun getCurrent(): HNCMNotificationPreferences = _preferences.value

    suspend fun updatePreferences(
        updated: HNCMNotificationPreferences,
        syncToBackend: Boolean = true
    ): HNCMTransportResult<HNCMNotificationPreferences> = withContext(Dispatchers.IO) {
        saveLocal(updated)
        _preferences.value = updated

        if (!syncToBackend) return@withContext HNCMTransportResult.Success(updated)
        val userId = authProvider.getUserId()?.takeIf { it.isNotBlank() }
            ?: return@withContext HNCMTransportResult.Success(updated)
        val params = JSONObject()
            .put("p_device_id", deviceManager.getRegisteredDeviceId(userId) ?: JSONObject.NULL)
            .put("p_cloud_enabled", updated.cloudNotificationsEnabled)
            .put("p_match_reminders", updated.matchReminders)
            .put("p_room_credentials", updated.roomCredentials)
            .put("p_wallet_alerts", updated.walletAlerts)
            .put("p_team_invites", updated.teamInvites)
            .put("p_cloud_announcements", updated.cloudAnnouncements)

        when (val res = transport.rpc("hncm_update_preferences", params)) {
            is HNCMTransportResult.Success -> HNCMTransportResult.Success(updated)
            is HNCMTransportResult.Failure -> res
        }
    }

    private fun loadLocal(): HNCMNotificationPreferences = HNCMNotificationPreferences(
        cloudNotificationsEnabled = prefs.getBoolean(KEY_CLOUD_ENABLED, true),
        matchReminders = prefs.getBoolean(KEY_MATCH_REMINDERS, true),
        roomCredentials = prefs.getBoolean(KEY_ROOM_CREDS, true),
        walletAlerts = prefs.getBoolean(KEY_WALLET_ALERTS, true),
        teamInvites = prefs.getBoolean(KEY_TEAM_INVITES, true),
        cloudAnnouncements = prefs.getBoolean(KEY_CLOUD_ANNOUNCEMENTS, true)
    )

    private fun saveLocal(value: HNCMNotificationPreferences) {
        prefs.edit()
            .putBoolean(KEY_CLOUD_ENABLED, value.cloudNotificationsEnabled)
            .putBoolean(KEY_MATCH_REMINDERS, value.matchReminders)
            .putBoolean(KEY_ROOM_CREDS, value.roomCredentials)
            .putBoolean(KEY_WALLET_ALERTS, value.walletAlerts)
            .putBoolean(KEY_TEAM_INVITES, value.teamInvites)
            .putBoolean(KEY_CLOUD_ANNOUNCEMENTS, value.cloudAnnouncements)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "heaven_hncm_preferences"
        private const val KEY_CLOUD_ENABLED = "cloud_enabled"
        private const val KEY_MATCH_REMINDERS = "match_reminders"
        private const val KEY_ROOM_CREDS = "room_credentials"
        private const val KEY_WALLET_ALERTS = "wallet_alerts"
        private const val KEY_TEAM_INVITES = "team_invites"
        private const val KEY_CLOUD_ANNOUNCEMENTS = "cloud_announcements"
    }
}
