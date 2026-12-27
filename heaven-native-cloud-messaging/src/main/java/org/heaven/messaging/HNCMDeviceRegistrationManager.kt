package org.heaven.messaging

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/**
 * Registers and maintains the current app installation's device record in Supabase (`hncm_devices`).
 * Uses a randomly generated installation UUID — never collects IMEI, MAC, phone number, or ANDROID_ID.
 */
class HNCMDeviceRegistrationManager(
    context: Context,
    private val configuration: HNCMConfiguration,
    private val transport: HNCMTransport,
    private val authProvider: HNCMAuthProvider
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreateInstallationId(): String {
        val existing = prefs.getString(KEY_INSTALLATION_ID, null)?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALLATION_ID, generated).apply()
        return generated
    }

    fun getRegisteredDeviceId(userId: String?): String? {
        if (userId.isNullOrBlank()) return null
        val owner = prefs.getString(KEY_DEVICE_OWNER_USER_ID, null)
        return if (owner == userId) prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() } else null
    }

    fun getLastSyncIso(): String? = prefs.getString(KEY_LAST_SYNC_ISO, null)?.takeIf { it.isNotBlank() }

    fun setLastSyncIso(iso: String?) {
        if (iso.isNullOrBlank()) return
        prefs.edit().putString(KEY_LAST_SYNC_ISO, iso).apply()
    }

    suspend fun registerDevice(
        notificationsEnabled: Boolean = true
    ): HNCMTransportResult<HNCMDeviceRegistration> = withContext(Dispatchers.IO) {
        val userId = authProvider.getUserId()?.takeIf { it.isNotBlank() }
            ?: return@withContext HNCMTransportResult.Failure("Authentication required.", isUnauthorized = true)
        val installationId = getOrCreateInstallationId()
        val params = JSONObject()
            .put("p_app_id", configuration.applicationId)
            .put("p_installation_id", installationId)
            .put("p_platform", "android")
            .put("p_sdk_version", configuration.sdkVersion)
            .put("p_app_version", configuration.appVersion)
            .put("p_notifications_enabled", notificationsEnabled)

        when (val res = transport.rpcObject("hncm_register_device", params)) {
            is HNCMTransportResult.Failure -> res
            is HNCMTransportResult.Success -> {
                val obj = res.data
                    ?: return@withContext HNCMTransportResult.Failure("Device registration returned empty response.")
                val deviceId = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" }
                    ?: return@withContext HNCMTransportResult.Failure("Missing device id in registration response.")

                prefs.edit()
                    .putString(KEY_DEVICE_ID, deviceId)
                    .putString(KEY_DEVICE_OWNER_USER_ID, userId)
                    .apply()

                HNCMTransportResult.Success(
                    HNCMDeviceRegistration(
                        deviceId = deviceId,
                        userId = obj.optString("user_id", userId),
                        applicationId = obj.optString("app_id", configuration.applicationId),
                        installationId = obj.optString("installation_id", installationId),
                        platform = obj.optString("platform", "android"),
                        sdkVersion = obj.optString("sdk_version", configuration.sdkVersion),
                        appVersion = obj.optString("app_version", configuration.appVersion),
                        notificationsEnabled = obj.optBoolean("notifications_enabled", notificationsEnabled),
                        isActive = obj.optBoolean("is_active", true)
                    )
                )
            }
        }
    }

    suspend fun clearRegistrationLocally() = withContext(Dispatchers.IO) {
        prefs.edit()
            .remove(KEY_DEVICE_ID)
            .remove(KEY_DEVICE_OWNER_USER_ID)
            .remove(KEY_LAST_SYNC_ISO)
            .apply()
    }

    suspend fun deactivateDeviceRemote(): HNCMTransportResult<Unit> = withContext(Dispatchers.IO) {
        val userId = authProvider.getUserId()
        val deviceId = getRegisteredDeviceId(userId)
        if (deviceId == null) {
            clearRegistrationLocally()
            return@withContext HNCMTransportResult.Success(Unit)
        }
        val params = JSONObject().put("p_device_id", deviceId)
        val res = transport.rpc("hncm_deactivate_device", params)
        clearRegistrationLocally()
        when (res) {
            is HNCMTransportResult.Success -> HNCMTransportResult.Success(Unit)
            is HNCMTransportResult.Failure -> res
        }
    }

    companion object {
        private const val PREFS_NAME = "heaven_hncm_device_prefs"
        private const val KEY_INSTALLATION_ID = "installation_id"
        private const val KEY_DEVICE_ID = "registered_device_id"
        private const val KEY_DEVICE_OWNER_USER_ID = "registered_user_id"
        private const val KEY_LAST_SYNC_ISO = "last_sync_iso"
    }
}
