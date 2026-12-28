package com.example.data.supabase

import com.example.data.supabase.config.SupabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface SupabaseResult<out T> {
    data class Success<T>(val data: T) : SupabaseResult<T>
    data class Failure(val message: String, val isUnauthorized: Boolean = false) : SupabaseResult<Nothing>
}

/**
 * Shared OkHttp REST/RPC client for Supabase PostgREST.
 * Uses only public URL and publishable key from SupabaseConfig plus the authenticated user's Bearer JWT.
 * Never embeds service_role keys or logs sensitive payloads.
 */
class SupabaseRestClient(
    private val tokenProvider: suspend () -> String?,
    private val baseUrl: String = SupabaseConfig.SUPABASE_URL.trimEnd('/'),
    private val publishableKey: String = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY,
    private val httpClient: OkHttpClient = defaultClient()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun getArray(pathWithQuery: String): SupabaseResult<JSONArray> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
            ?: return@withContext SupabaseResult.Failure("Please sign in again.", isUnauthorized = true)
        val req = baseRequest("$baseUrl/rest/v1/$pathWithQuery", token).get().build()
        execute(req) { raw ->
            if (raw.isBlank()) JSONArray() else JSONArray(raw)
        }
    }

    suspend fun upsertObject(
        table: String,
        body: JSONObject,
        onConflict: String? = null
    ): SupabaseResult<Unit> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
            ?: return@withContext SupabaseResult.Failure("Please sign in again.", isUnauthorized = true)
        val url = if (onConflict.isNullOrBlank()) {
            "$baseUrl/rest/v1/$table"
        } else {
            "$baseUrl/rest/v1/$table?on_conflict=$onConflict"
        }
        val req = baseRequest(url, token)
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        execute(req) { Unit }
    }

    suspend fun postObject(
        table: String,
        body: JSONObject
    ): SupabaseResult<Unit> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
            ?: return@withContext SupabaseResult.Failure("Please sign in again.", isUnauthorized = true)
        val req = baseRequest("$baseUrl/rest/v1/$table", token)
            .header("Prefer", "return=minimal")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        execute(req) { Unit }
    }

    suspend fun rpc(
        functionName: String,
        params: JSONObject = JSONObject()
    ): SupabaseResult<String> = withContext(Dispatchers.IO) {
        val token = tokenProvider()
            ?: return@withContext SupabaseResult.Failure("Please sign in again.", isUnauthorized = true)
        val req = baseRequest("$baseUrl/rest/v1/rpc/$functionName", token)
            .post(params.toString().toRequestBody(jsonMediaType))
            .build()
        execute(req) { raw -> raw }
    }

    suspend fun rpcObject(
        functionName: String,
        params: JSONObject = JSONObject()
    ): SupabaseResult<JSONObject?> = when (val res = rpc(functionName, params)) {
        is SupabaseResult.Failure -> res
        is SupabaseResult.Success -> runCatching {
            val trimmed = res.data.trim()
            if (trimmed.isEmpty() || trimmed == "null") null else JSONObject(trimmed)
        }.fold(
            onSuccess = { SupabaseResult.Success(it) },
            onFailure = { SupabaseResult.Failure("Unexpected server response format.") }
        )
    }

    suspend fun rpcArray(
        functionName: String,
        params: JSONObject = JSONObject()
    ): SupabaseResult<JSONArray> = when (val res = rpc(functionName, params)) {
        is SupabaseResult.Failure -> res
        is SupabaseResult.Success -> runCatching {
            val trimmed = res.data.trim()
            if (trimmed.isEmpty() || trimmed == "null") JSONArray() else JSONArray(trimmed)
        }.fold(
            onSuccess = { SupabaseResult.Success(it) },
            onFailure = { SupabaseResult.Failure("Unexpected server response format.") }
        )
    }

    suspend fun rpcPublicObject(
        functionName: String,
        params: JSONObject = JSONObject()
    ): SupabaseResult<JSONObject?> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/rpc/$functionName")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $publishableKey")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .post(params.toString().toRequestBody(jsonMediaType))
            .build()
        execute(req) { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed == "null") null else JSONObject(trimmed)
        }
    }

    suspend fun uploadStorageObject(
        bucket: String,
        objectPath: String,
        bytes: ByteArray,
        contentType: String
    ): SupabaseResult<String> = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) {
            return@withContext SupabaseResult.Failure("Selected image is empty.")
        }
        if (bytes.size > MAX_TEAM_LOGO_BYTES) {
            return@withContext SupabaseResult.Failure("Team logo must be 100 KB or smaller.")
        }
        val safeMime = contentType.lowercase()
        if (safeMime !in ALLOWED_IMAGE_MIME_TYPES) {
            return@withContext SupabaseResult.Failure("Only PNG, JPEG, or WebP images are allowed.")
        }
        val token = tokenProvider()
            ?: return@withContext SupabaseResult.Failure("Please sign in again.", isUnauthorized = true)
        val cleanPath = objectPath.trimStart('/')
        val req = Request.Builder()
            .url("$baseUrl/storage/v1/object/$bucket/$cleanPath")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $token")
            .header("x-upsert", "true")
            .post(bytes.toRequestBody(safeMime.toMediaType()))
            .build()
        execute(req) { "$baseUrl/storage/v1/object/public/$bucket/$cleanPath" }
    }

    suspend fun uploadPrivateStorageObject(
        bucket: String,
        objectPath: String,
        bytes: ByteArray,
        contentType: String,
        maxBytes: Int,
        allowedMimeTypes: Set<String>
    ): SupabaseResult<String> = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) {
            return@withContext SupabaseResult.Failure("Selected file is empty.")
        }
        if (bytes.size > maxBytes) {
            val limitLabel = if (maxBytes >= 1024 * 1024) "${maxBytes / (1024 * 1024)} MB" else "${maxBytes / 1024} KB"
            return@withContext SupabaseResult.Failure("File must be $limitLabel or smaller.")
        }
        val safeMime = contentType.lowercase()
        if (safeMime !in allowedMimeTypes) {
            return@withContext SupabaseResult.Failure("Unsupported file type.")
        }
        val token = tokenProvider()
            ?: return@withContext SupabaseResult.Failure("Please sign in again.", isUnauthorized = true)
        val cleanPath = objectPath.trimStart('/')
        val req = Request.Builder()
            .url("$baseUrl/storage/v1/object/$bucket/$cleanPath")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $token")
            .header("x-upsert", "true")
            .post(bytes.toRequestBody(safeMime.toMediaType()))
            .build()
        execute(req) { cleanPath }
    }

    private fun baseRequest(url: String, accessToken: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")

    private fun <T> execute(request: Request, parse: (String) -> T): SupabaseResult<T> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    runCatching { parse(raw) }.fold(
                        onSuccess = { SupabaseResult.Success(it) },
                        onFailure = { SupabaseResult.Failure("Unable to parse server response.") }
                    )
                } else {
                    SupabaseResult.Failure(
                        message = extractErrorMessage(response.code, raw),
                        isUnauthorized = response.code == 401
                    )
                }
            }
        } catch (_: IOException) {
            SupabaseResult.Failure("Network error. Check your internet connection and retry.")
        } catch (_: Exception) {
            SupabaseResult.Failure("Something went wrong communicating with the server.")
        }
    }

    private fun extractErrorMessage(code: Int, rawBody: String): String {
        if (code == 401) return "Your session expired. Please sign in again."
        val jsonMsg = runCatching {
            val obj = JSONObject(rawBody)
            obj.optString("message").ifBlank {
                obj.optString("error_description").ifBlank { obj.optString("error") }
            }
        }.getOrDefault("")
        return when {
            jsonMsg.isNotBlank() -> jsonMsg
            code == 403 -> "You do not have permission to perform this action."
            code == 404 -> "Requested record was not found."
            code >= 500 -> "Server error ($code). Please try again shortly."
            else -> "Request failed ($code). Please try again."
        }
    }

    companion object {
        const val MAX_TEAM_LOGO_BYTES = 102400
        val ALLOWED_IMAGE_MIME_TYPES = setOf("image/png", "image/jpeg", "image/webp")

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
