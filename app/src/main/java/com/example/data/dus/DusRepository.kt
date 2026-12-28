package com.example.data.dus

import android.content.Context
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseResult
import com.example.data.supabase.config.SupabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Manages backend-driven Dynamic Update System (DUS) configuration caching,
 * version validation, and secure direct Auth workflows (passwords NEVER pass
 * through chat history or AI endpoints).
 */
class DusRepository(
    context: Context,
    private val restClient: SupabaseRestClient,
    private val tokenProvider: suspend () -> String?,
    private val baseUrl: String = SupabaseConfig.SUPABASE_URL.trimEnd('/'),
    private val publishableKey: String = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun loadCachedConfig(): DusClientConfig {
        val raw = prefs.getString(KEY_CACHED_CONFIG, null) ?: return DusClientConfig()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return DusClientConfig()
        return DusValidator.parseClientConfig(obj, fromCache = true) ?: DusClientConfig()
    }

    suspend fun fetchLatestConfig(): DusClientConfig {
        val params = JSONObject().put("p_client_schema_version", DUS_CLIENT_SCHEMA_VERSION)
        return when (val res = restClient.rpcPublicObject("get_dus_client_config", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return loadCachedConfig()
                val parsed = DusValidator.parseClientConfig(obj, fromCache = false)
                if (parsed != null) {
                    // Atomically persist only validated & compatible configs
                    prefs.edit()
                        .putString(KEY_CACHED_CONFIG, obj.toString())
                        .putInt(KEY_LAST_VERSION, parsed.configurationVersion)
                        .apply()
                    parsed
                } else {
                    loadCachedConfig()
                }
            }
            is SupabaseResult.Failure -> loadCachedConfig()
        }
    }

    /**
     * Securely updates the signed-in user's password directly against Supabase Auth
     * (`PUT /auth/v1/user`). Plaintext password is NEVER logged or stored in chat.
     */
    suspend fun updatePasswordDirect(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (newPassword.length < 6) {
            return@withContext Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }
        val token = tokenProvider()?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(IllegalStateException("Please sign in again to change your password."))

        val body = JSONObject().put("password", newPassword).toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val req = Request.Builder()
            .url("$baseUrl/auth/v1/user")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .put(body)
            .build()

        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Result.success(Unit)
                } else {
                    val raw = resp.body?.string().orEmpty()
                    val msg = runCatching {
                        val j = JSONObject(raw)
                        j.optString("msg").ifBlank { j.optString("error_description") }
                    }.getOrNull().orEmpty().ifBlank { "Unable to update password right now. Please try again." }
                    Result.failure(IllegalStateException(msg))
                }
            }
        }.getOrElse {
            Result.failure(IllegalStateException("Network error while updating password. Please try again."))
        }
    }

    companion object {
        private const val PREFS_NAME = "hyper_dus_cache"
        private const val KEY_CACHED_CONFIG = "published_config_json"
        private const val KEY_LAST_VERSION = "applied_config_version"
    }
}
