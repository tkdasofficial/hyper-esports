package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppearanceMode
import com.example.data.model.AuthProvider
import com.example.data.model.NotificationPreferences
import com.example.data.model.SecurityPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "hyper_esports_preferences"
)

data class StoredSession(
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    val isAuthenticated: Boolean = false,
    val userId: String = "",
    val authEmail: String = "",
    val authProvider: AuthProvider = AuthProvider.EMAIL,
    val registrationStep: Int = 0, // 0 = not started, 1 = personal, 2 = game, 3 = complete
    val savedLegalName: String = "",
    val savedUsername: String = "",
    val savedDob: String = "",
    val savedIgn: String = "",
    val savedUid: String = "",
    val savedAvatarUrl: String = "",
    val savedIsVerified: Boolean = false,
    val savedMemberSince: String = "",
    val notificationPrefs: NotificationPreferences = NotificationPreferences(),
    val securityPrefs: SecurityPreferences = SecurityPreferences(),
    val teamStateJson: String = ""
)

class PreferencesStore(private val context: Context) {

    private object Keys {
        val APPEARANCE_MODE = stringPreferencesKey("appearance_mode")
        val IS_AUTHENTICATED = booleanPreferencesKey("is_authenticated")
        val USER_ID = stringPreferencesKey("user_id")
        val AUTH_EMAIL = stringPreferencesKey("auth_email")
        val AUTH_PROVIDER = stringPreferencesKey("auth_provider")
        val REGISTRATION_STEP = intPreferencesKey("registration_step")
        val LEGAL_NAME = stringPreferencesKey("legal_name")
        val USERNAME = stringPreferencesKey("username")
        val DOB = stringPreferencesKey("dob")
        val IGN = stringPreferencesKey("ign")
        val GAME_UID = stringPreferencesKey("game_uid")
        val AVATAR_URL = stringPreferencesKey("avatar_url")
        val IS_VERIFIED = booleanPreferencesKey("is_verified")
        val MEMBER_SINCE = stringPreferencesKey("member_since")
        val PREF_MATCH_REMINDERS = booleanPreferencesKey("pref_match_reminders")
        val PREF_ROOM_CREDS = booleanPreferencesKey("pref_room_creds")
        val PREF_WALLET_ALERTS = booleanPreferencesKey("pref_wallet_alerts")
        val PREF_TEAM_INVITES = booleanPreferencesKey("pref_team_invites")
        val PREF_LOGIN_ALERTS = booleanPreferencesKey("pref_login_alerts")
        val PREF_CONFIRM_WITHDRAW = booleanPreferencesKey("pref_confirm_withdraw")
        val TEAM_STATE_JSON = stringPreferencesKey("team_state_json")
    }

    val sessionFlow: Flow<StoredSession> = context.dataStore.data.map { prefs ->
        val mode = prefs[Keys.APPEARANCE_MODE]
            ?.let { runCatching { AppearanceMode.valueOf(it) }.getOrNull() }
            ?: AppearanceMode.SYSTEM
        val provider = prefs[Keys.AUTH_PROVIDER]
            ?.let { runCatching { AuthProvider.valueOf(it) }.getOrNull() }
            ?: AuthProvider.EMAIL

        StoredSession(
            appearanceMode = mode,
            isAuthenticated = prefs[Keys.IS_AUTHENTICATED] ?: false,
            userId = prefs[Keys.USER_ID] ?: "",
            authEmail = prefs[Keys.AUTH_EMAIL] ?: "",
            authProvider = provider,
            registrationStep = prefs[Keys.REGISTRATION_STEP] ?: 0,
            savedLegalName = prefs[Keys.LEGAL_NAME] ?: "",
            savedUsername = prefs[Keys.USERNAME] ?: "",
            savedDob = prefs[Keys.DOB] ?: "",
            savedIgn = prefs[Keys.IGN] ?: "",
            savedUid = prefs[Keys.GAME_UID] ?: "",
            savedAvatarUrl = prefs[Keys.AVATAR_URL] ?: "",
            savedIsVerified = prefs[Keys.IS_VERIFIED] ?: false,
            savedMemberSince = prefs[Keys.MEMBER_SINCE] ?: "",
            notificationPrefs = NotificationPreferences(
                matchReminders = prefs[Keys.PREF_MATCH_REMINDERS] ?: true,
                roomCredentials = prefs[Keys.PREF_ROOM_CREDS] ?: true,
                walletAlerts = prefs[Keys.PREF_WALLET_ALERTS] ?: true,
                teamInvites = prefs[Keys.PREF_TEAM_INVITES] ?: true
            ),
            securityPrefs = SecurityPreferences(
                loginAlerts = prefs[Keys.PREF_LOGIN_ALERTS] ?: true,
                confirmWithdrawals = prefs[Keys.PREF_CONFIRM_WITHDRAW] ?: true
            ),
            teamStateJson = prefs[Keys.TEAM_STATE_JSON] ?: ""
        )
    }

    suspend fun setAppearanceMode(mode: AppearanceMode) {
        context.dataStore.edit { it[Keys.APPEARANCE_MODE] = mode.name }
    }

    suspend fun cacheAuthenticatedProfile(
        userId: String,
        email: String,
        provider: AuthProvider,
        registrationStep: Int,
        legalName: String,
        username: String,
        dob: String,
        ign: String,
        uid: String,
        avatarUrl: String,
        isVerified: Boolean,
        memberSince: String
    ) {
        context.dataStore.edit {
            it[Keys.IS_AUTHENTICATED] = true
            it[Keys.USER_ID] = userId
            it[Keys.AUTH_EMAIL] = email
            it[Keys.AUTH_PROVIDER] = provider.name
            it[Keys.REGISTRATION_STEP] = registrationStep
            it[Keys.LEGAL_NAME] = legalName
            it[Keys.USERNAME] = username
            it[Keys.DOB] = dob
            it[Keys.IGN] = ign
            it[Keys.GAME_UID] = uid
            it[Keys.AVATAR_URL] = avatarUrl
            it[Keys.IS_VERIFIED] = isVerified
            it[Keys.MEMBER_SINCE] = memberSince
        }
    }

    suspend fun updateNotificationPrefs(prefs: NotificationPreferences) {
        context.dataStore.edit {
            it[Keys.PREF_MATCH_REMINDERS] = prefs.matchReminders
            it[Keys.PREF_ROOM_CREDS] = prefs.roomCredentials
            it[Keys.PREF_WALLET_ALERTS] = prefs.walletAlerts
            it[Keys.PREF_TEAM_INVITES] = prefs.teamInvites
        }
    }

    suspend fun updateSecurityPrefs(prefs: SecurityPreferences) {
        context.dataStore.edit {
            it[Keys.PREF_LOGIN_ALERTS] = prefs.loginAlerts
            it[Keys.PREF_CONFIRM_WITHDRAW] = prefs.confirmWithdrawals
        }
    }

    suspend fun saveTeamStateJson(json: String) {
        context.dataStore.edit { it[Keys.TEAM_STATE_JSON] = json }
    }

    suspend fun clearSession() {
        context.dataStore.edit {
            val savedMode = it[Keys.APPEARANCE_MODE]
            it.clear()
            if (savedMode != null) {
                it[Keys.APPEARANCE_MODE] = savedMode
            }
        }
    }
}
