package org.heaven.messaging

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/**
 * Registers and maintains the current app installation's device record in Supabase (`hncm_devices`).
 *
 * Security & identity rules:
 * - Generates a random installation UUID once per install; never regenerated on normal launches.
 * - Never collects IMEI, MAC, phone number, or ANDROID_ID.
 * - Never uses userId as a device ID.
 * - Tracks `registered_user_id` separately so switching accounts immediately refreshes ownership.
 */
class HNCMDeviceRegistrationManager(
    context: Context,
    private val configuration: HNCMConfiguration,
    private val transport: HNCMTransport,
    private val authProvider: HNCMAuthProvider
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getOrCreateInstallationId(): String {
        val existing = prefs.getString(KEY_INSTALLATION_ID, null)?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALLATION_ID, generated).apply()
        HNCMLogger.info("device_installation_id_created", details = "installPrefix=${generated.take(8)}")
        return generated
    }

    fun getRegisteredDeviceId(userId: String?): String? {
        if (userId.isNullOrBlank()) return null
        val owner = prefs.getString(KEY_DEVICE_OWNER_USER_ID, null)
        return if (owner == userId) prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() } else null
    }

    fun getRegisteredOwnerUserId(): String? =
        prefs.getString(KEY_DEVICE_OWNER_USER_ID, null)?.takeIf { it.isNotBlank() }

    fun getLastSyncIso(userId: String? = null): String? {
        if (!userId.isNullOrBlank()) {
            return prefs.getString(userSyncKey(userId), null)?.takeIf { it.isNotBlank() }
        }
        return prefs.getString(KEY_LAST_SYNC_ISO, null)?.takeIf { it.isNotBlank() }
    }

    fun setLastSyncIso(iso: String?, userId: String? = null) {
        if (iso.isNullOrBlank()) return
        val editor = prefs.edit()
        if (!userId.isNullOrBlank()) {
            editor.putString(userSyncKey(userId), iso)
        } else {
            editor.putString(KEY_LAST_SYNC_ISO, iso)
        }
        editor.apply()
    }

    suspend fun registerDevice(
        notificationsEnabled: Boolean = true,
        correlationId: String? = null
    ): HNCMTransportResult<HNCMDeviceRegistration> = withContext(Dispatchers.IO) {
        val userId = authProvider.getUserId()?.takeIf { it.isNotBlank() }
            ?: return@withContext HNCMTransportResult.Failure(
                message = "Authentication required.",
                isUnauthorized = true,
                httpStatusCode = 401
            )
        val installationId = getOrCreateInstallationId()
        val previousOwner = getRegisteredOwnerUserId()
        if (previousOwner != null && previousOwner != userId) {
            HNCMLogger.info(
                event = "device_account_switch_detected",
                correlationId = correlationId,
                details = "clearing stale device owner mapping"
            )
            clearRegistrationLocally()
        }

        val params = JSONObject()
            .put("p_app_id", configuration.applicationId)
            .put("p_installation_id", installationId)
            .put("p_platform", "android")
            .put("p_sdk_version", configuration.sdkVersion)
            .put("p_app_version", configuration.appVersion)
            .put("p_notifications_enabled", notificationsEnabled)

        when (val res = transport.rpcObject("hncm_register_device", params)) {
            is HNCMTransportResult.Failure -> {
                HNCMLogger.warn(
                    event = "device_register_failed",
                    correlationId = correlationId,
                    details = "http=${res.httpStatusCode} missingFn=${res.isNotFoundOrMissingFunction} transient=${res.isTransientNetworkError}"
                )
                res
            }
            is HNCMTransportResult.Success -> {
                val obj = res.data
                    ?: return@withContext HNCMTransportResult.Failure("Device registration returned empty response.")
                val deviceId = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" }
                    ?: return@withContext HNCMTransportResult.Failure("Missing device id in registration response.")

                prefs.edit()
                    .putString(KEY_DEVICE_ID, deviceId)
                    .putString(KEY_DEVICE_OWNER_USER_ID, userId)
                    .apply()

                HNCMLogger.info(
                    event = "device_registered",
                    correlationId = correlationId,
                    details = "devicePrefix=${deviceId.take(8)} installPrefix=${installationId.take(8)}"
                )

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

        private fun userSyncKey(userId: String): String = "last_sync_iso_$userId"
    }
}
