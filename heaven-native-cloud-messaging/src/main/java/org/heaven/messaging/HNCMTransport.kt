package org.heaven.messaging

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

sealed interface HNCMTransportResult<out T> {
    data class Success<T>(val data: T) : HNCMTransportResult<T>
    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val isTransientNetworkError: Boolean = false,
        val httpStatusCode: Int = 0,
        val isNotFoundOrMissingFunction: Boolean = false
    ) : HNCMTransportResult<Nothing>
}

interface HNCMTransport {
    suspend fun rpc(functionName: String, params: JSONObject = JSONObject()): HNCMTransportResult<String>
    suspend fun rpcObject(functionName: String, params: JSONObject = JSONObject()): HNCMTransportResult<JSONObject?>
    suspend fun rpcArray(functionName: String, params: JSONObject = JSONObject()): HNCMTransportResult<JSONArray>
    suspend fun getArray(pathWithQuery: String): HNCMTransportResult<JSONArray> =
        HNCMTransportResult.Failure("GET not supported by this transport.", isNotFoundOrMissingFunction = true)
}

/**
 * Authenticated Supabase PostgREST transport using OkHttp.
 * Refreshes an expired access token at most once on HTTP 401.
 * Never logs tokens, headers, or sensitive message payloads.
 */
class HNCMSupabaseTransport(
    private val baseUrl: String,
    private val publishableKey: String,
    private val authProvider: HNCMAuthProvider,
    private val httpClient: OkHttpClient = defaultHttpClient()
) : HNCMTransport {

    private val cleanBaseUrl = baseUrl.trimEnd('/')
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun rpc(
        functionName: String,
        params: JSONObject
    ): HNCMTransportResult<String> = withContext(Dispatchers.IO) {
        val token = authProvider.getAccessToken()?.takeIf { it.isNotBlank() }
            ?: return@withContext HNCMTransportResult.Failure(
                message = "Authentication required.",
                isUnauthorized = true,
                httpStatusCode = 401
            )
        val firstAttempt = executeRequest(buildRpcRequest(functionName, params, token))
        if (firstAttempt is HNCMTransportResult.Failure && firstAttempt.isUnauthorized) {
            val refreshed = authProvider.refreshAccessToken()?.takeIf { it.isNotBlank() }
            if (refreshed != null && refreshed != token) {
                return@withContext executeRequest(buildRpcRequest(functionName, params, refreshed))
            }
        }
        firstAttempt
    }

    override suspend fun rpcObject(
        functionName: String,
        params: JSONObject
    ): HNCMTransportResult<JSONObject?> = when (val res = rpc(functionName, params)) {
        is HNCMTransportResult.Failure -> res
        is HNCMTransportResult.Success -> runCatching {
            val trimmed = res.data.trim()
            if (trimmed.isEmpty() || trimmed == "null") null else JSONObject(trimmed)
        }.fold(
            onSuccess = { HNCMTransportResult.Success(it) },
            onFailure = { HNCMTransportResult.Failure("Unexpected HNCM server response format.") }
        )
    }

    override suspend fun rpcArray(
        functionName: String,
        params: JSONObject
    ): HNCMTransportResult<JSONArray> = when (val res = rpc(functionName, params)) {
        is HNCMTransportResult.Failure -> res
        is HNCMTransportResult.Success -> runCatching {
            val trimmed = res.data.trim()
            if (trimmed.isEmpty() || trimmed == "null") JSONArray() else JSONArray(trimmed)
        }.fold(
            onSuccess = { HNCMTransportResult.Success(it) },
            onFailure = { HNCMTransportResult.Failure("Unexpected HNCM server response format.") }
        )
    }

    override suspend fun getArray(pathWithQuery: String): HNCMTransportResult<JSONArray> =
        withContext(Dispatchers.IO) {
            val token = authProvider.getAccessToken()?.takeIf { it.isNotBlank() }
                ?: return@withContext HNCMTransportResult.Failure(
                    message = "Authentication required.",
                    isUnauthorized = true,
                    httpStatusCode = 401
                )
            val cleanPath = pathWithQuery.trimStart('/')
            val firstAttempt = executeRequest(buildGetRequest(cleanPath, token))
            val resolved = if (firstAttempt is HNCMTransportResult.Failure && firstAttempt.isUnauthorized) {
                val refreshed = authProvider.refreshAccessToken()?.takeIf { it.isNotBlank() }
                if (refreshed != null && refreshed != token) {
                    executeRequest(buildGetRequest(cleanPath, refreshed))
                } else {
                    firstAttempt
                }
            } else {
                firstAttempt
            }

            when (resolved) {
                is HNCMTransportResult.Failure -> resolved
                is HNCMTransportResult.Success -> runCatching {
                    val trimmed = resolved.data.trim()
                    if (trimmed.isEmpty() || trimmed == "null") JSONArray() else JSONArray(trimmed)
                }.fold(
                    onSuccess = { HNCMTransportResult.Success(it) },
                    onFailure = { HNCMTransportResult.Failure("Unexpected HNCM list response format.") }
                )
            }
        }

    private fun buildRpcRequest(functionName: String, params: JSONObject, accessToken: String): Request =
        Request.Builder()
            .url("$cleanBaseUrl/rest/v1/rpc/$functionName")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .post(params.toString().toRequestBody(jsonMediaType))
            .build()

    private fun buildGetRequest(cleanPath: String, accessToken: String): Request =
        Request.Builder()
            .url("$cleanBaseUrl/rest/v1/$cleanPath")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()

    private fun executeRequest(req: Request): HNCMTransportResult<String> {
        return try {
            httpClient.newCall(req).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    HNCMTransportResult.Success(raw)
                } else {
                    val code = response.code
                    val isMissingFn = code == 404 ||
                        raw.contains("PGRST202", ignoreCase = true) ||
                        raw.contains("Could not find the function", ignoreCase = true)
                    HNCMTransportResult.Failure(
                        message = parseErrorMessage(code, raw),
                        isUnauthorized = code == 401,
                        isTransientNetworkError = code == 408 || code == 429 || code >= 500,
                        httpStatusCode = code,
                        isNotFoundOrMissingFunction = isMissingFn
                    )
                }
            }
        } catch (_: IOException) {
            HNCMTransportResult.Failure(
                message = "Network unavailable while syncing HNCM messages.",
                isTransientNetworkError = true
            )
        } catch (ex: Exception) {
            HNCMTransportResult.Failure("Unexpected HNCM transport error (${ex::class.java.simpleName}).")
        }
    }

    private fun parseErrorMessage(code: Int, rawBody: String): String {
        if (code == 401) return "Session expired."
        val jsonMsg = runCatching {
            val obj = JSONObject(rawBody)
            obj.optString("message").ifBlank { obj.optString("error") }
        }.getOrDefault("")
        return if (jsonMsg.isNotBlank()) jsonMsg else "HNCM request failed ($code)."
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
