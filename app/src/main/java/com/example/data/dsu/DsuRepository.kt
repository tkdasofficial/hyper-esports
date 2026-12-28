package com.example.data.dsu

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
 * Manages backend-driven Dynamic System Updates (DSU) configuration caching,
 * version validation, and secure direct Auth workflows (passwords NEVER pass
 * through chat history or AI endpoints).
 */
class DsuRepository(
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

    fun loadCachedConfig(): DsuClientConfig {
        val raw = prefs.getString(KEY_CACHED_CONFIG, null) ?: return DsuClientConfig()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return DsuClientConfig()
        return DsuValidator.parseClientConfig(obj, fromCache = true) ?: DsuClientConfig()
    }

    suspend fun fetchLatestConfig(): DsuClientConfig {
        val params = JSONObject().put("p_client_schema_version", DSU_CLIENT_SCHEMA_VERSION)
        // Preserve existing live Supabase RPC name ("get_dus_client_config") for backend compatibility.
        return when (val res = restClient.rpcPublicObject("get_dus_client_config", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return loadCachedConfig()
                val parsed = DsuValidator.parseClientConfig(obj, fromCache = false)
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

    fun loadCachedLegalPage(pageType: String): com.example.data.model.LegalPage? {
        val normalized = normalizeLegalType(pageType) ?: return null
        val rawPrimary = prefs.getString(legalCacheKey(normalized), null) ?: return null
        val primary = parseCachedLegalPage(rawPrimary, normalized)
        if (primary != null) return primary
        // Recover from backup snapshot only when primary cache entry is present but corrupted
        return parseCachedLegalPage(prefs.getString(legalBackupKey(normalized), null), normalized)
    }

    fun loadBackupLegalPage(pageType: String): com.example.data.model.LegalPage? {
        val normalized = normalizeLegalType(pageType) ?: return null
        return parseCachedLegalPage(prefs.getString(legalBackupKey(normalized), null), normalized)
    }

    /**
     * Atomically caches a validated, non-empty published legal page and retains a
     * separate backup snapshot for recovery. Never stores blank or oversized payloads.
     */
    fun saveCachedLegalPage(page: com.example.data.model.LegalPage): Boolean {
        val normalized = normalizeLegalType(page.pageType) ?: return false
        val trimmedContent = page.content.trim()
        if (trimmedContent.isEmpty()) return false
        if (trimmedContent.toByteArray(Charsets.UTF_8).size > DSU_MAX_PAYLOAD_BYTES) return false

        val json = JSONObject()
            .put("page_type", normalized)
            .put("title", page.title.ifBlank { "Legal Document" })
            .put("content", trimmedContent)
            .put("version", page.version.ifBlank { "1.0" })
            .put("revision", page.revision.coerceAtLeast(1))
            .put("published_at", page.publishedAt ?: JSONObject.NULL)
            .put("updated_at", page.updatedAt ?: JSONObject.NULL)
            .toString()

        val editor = prefs.edit()
        // Before overwriting with a new revision, keep the previous valid copy as backup
        val currentRaw = prefs.getString(legalCacheKey(normalized), null)
        if (currentRaw != null && parseCachedLegalPage(currentRaw, normalized) != null) {
            val prevRev = parseCachedLegalPage(currentRaw, normalized)?.revision ?: 0
            if (prevRev != page.revision) {
                editor.putString(legalBackupKey(normalized), currentRaw)
            }
        } else {
            editor.putString(legalBackupKey(normalized), json)
        }
        editor.putString(legalCacheKey(normalized), json).apply()
        return true
    }

    /**
     * Removes the active published legal page cache ONLY when the backend explicitly
     * confirms the page is unpublished or has no published content. Retains the backup
     * snapshot separately for recovery/audit without exposing unpublished text in UI.
     */
    fun clearActiveCachedLegalPage(pageType: String) {
        val normalized = normalizeLegalType(pageType) ?: return
        prefs.edit().remove(legalCacheKey(normalized)).apply()
    }

    private fun parseCachedLegalPage(
        raw: String?,
        expectedType: String
    ): com.example.data.model.LegalPage? {
        if (raw.isNullOrBlank()) return null
        if (raw.toByteArray(Charsets.UTF_8).size > DSU_MAX_PAYLOAD_BYTES + 2048) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val content = obj.optString("content", "").trim()
        if (content.isEmpty()) return null
        return com.example.data.model.LegalPage(
            pageType = obj.optString("page_type", expectedType).ifBlank { expectedType },
            title = obj.optString("title", "Legal Document").ifBlank { "Legal Document" },
            content = content,
            version = obj.optString("version", "1.0").ifBlank { "1.0" },
            publishedAt = obj.optString("published_at", "").takeIf { it.isNotBlank() && it != "null" },
            revision = obj.optInt("revision", 1).coerceAtLeast(1),
            updatedAt = obj.optString("updated_at", "").takeIf { it.isNotBlank() && it != "null" },
            isFromCache = true
        )
    }

    private fun normalizeLegalType(raw: String?): String? {
        val upper = raw?.trim()?.uppercase().orEmpty()
        return if (upper == "TERMS_OF_SERVICE" || upper == "PRIVACY_POLICY") upper else null
    }

    private fun legalCacheKey(type: String): String = "legal_page_active_$type"
    private fun legalBackupKey(type: String): String = "legal_page_backup_$type"

    companion object {
        // Keep existing SharedPreferences file name so installed users retain cached DSU data.
        internal const val PREFS_NAME = "hyper_dus_cache"
        private const val KEY_CACHED_CONFIG = "published_config_json"
        private const val KEY_LAST_VERSION = "applied_config_version"
    }
}
