package com.example.data.auth

import com.example.data.supabase.config.SupabaseConfig
import com.example.data.model.AuthProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

interface SupabaseAuthApi {
    suspend fun sendEmailOtp(email: String): AuthResult<Unit>
    suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession>
    suspend fun signInWithGoogleIdToken(idToken: String, rawNonce: String): AuthResult<AuthSession>
    suspend fun refreshSession(refreshToken: String): AuthResult<AuthSession>
    suspend fun signOut(accessToken: String): AuthResult<Unit>
    suspend fun fetchOwnProfile(accessToken: String, userId: String): AuthResult<RemoteProfile>
    suspend fun ensureProfileRow(session: AuthSession, legalNameHint: String? = null): AuthResult<RemoteProfile>
    suspend fun updatePersonalProfile(
        accessToken: String,
        userId: String,
        legalName: String,
        username: String,
        dateOfBirth: String
    ): AuthResult<RemoteProfile>
    suspend fun updateGameProfile(
        accessToken: String,
        userId: String,
        ign: String,
        gameUid: String
    ): AuthResult<RemoteProfile>
    suspend fun updateFullProfile(
        accessToken: String,
        userId: String,
        legalName: String,
        username: String,
        dateOfBirth: String,
        ign: String,
        gameUid: String
    ): AuthResult<RemoteProfile>
    suspend fun isUsernameAvailable(accessToken: String, username: String): AuthResult<Boolean>
    suspend fun requestAccountDeletion(accessToken: String, reason: String? = null): AuthResult<String>
}

/**
 * Direct OkHttp REST client for Supabase Auth (GoTrue) and PostgREST (`public.profiles`).
 * Uses only the public project URL and publishable client key from SupabaseConfig.
 * Never logs OTPs, tokens, or response bodies.
 */
class SupabaseAuthService(
    private val baseUrl: String = SupabaseConfig.SUPABASE_URL.trimEnd('/'),
    private val publishableKey: String = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY,
    private val httpClient: OkHttpClient = defaultHttpClient()
) : SupabaseAuthApi {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun sendEmailOtp(email: String): AuthResult<Unit> = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        val body = JSONObject()
            .put("email", cleanEmail)
            .put("create_user", true)
            .toString()
            .toRequestBody(jsonMediaType)

        val request = baseRequest("$baseUrl/auth/v1/otp")
            .post(body)
            .build()

        execute(request) { code, rawBody ->
            if (code in 200..299) {
                AuthResult.Success(Unit)
            } else {
                AuthResult.Failure(mapAuthError(code, rawBody, isOtpVerify = false))
            }
        }
    }

    override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> =
        withContext(Dispatchers.IO) {
            val cleanEmail = email.trim().lowercase()
            val cleanToken = token.trim()
            if (cleanToken.length != AuthConstants.OTP_LENGTH || !cleanToken.all { it.isDigit() }) {
                return@withContext AuthResult.Failure(
                    AuthError.InvalidOtp("Enter all 8 numeric digits.")
                )
            }
            val body = JSONObject()
                .put("email", cleanEmail)
                .put("token", cleanToken)
                .put("type", "email")
                .toString()
                .toRequestBody(jsonMediaType)

            val request = baseRequest("$baseUrl/auth/v1/verify")
                .post(body)
                .build()

            execute(request) { code, rawBody ->
                if (code in 200..299) {
                    parseSession(rawBody, fallbackEmail = cleanEmail, fallbackProvider = AuthProvider.EMAIL)
                } else {
                    AuthResult.Failure(mapAuthError(code, rawBody, isOtpVerify = true))
                }
            }
        }

    override suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String
    ): AuthResult<AuthSession> = withContext(Dispatchers.IO) {
        if (idToken.isBlank()) {
            return@withContext AuthResult.Failure(
                AuthError.GoogleConfigurationError("Google ID token was empty. Please try again.")
            )
        }
        val body = JSONObject()
            .put("provider", "google")
            .put("id_token", idToken)
            .apply {
                if (rawNonce.isNotBlank()) put("nonce", rawNonce)
            }
            .toString()
            .toRequestBody(jsonMediaType)

        val request = baseRequest("$baseUrl/auth/v1/token?grant_type=id_token")
            .post(body)
            .build()

        execute(request) { code, rawBody ->
            if (code in 200..299) {
                parseSession(rawBody, fallbackEmail = "", fallbackProvider = AuthProvider.GOOGLE)
            } else {
                AuthResult.Failure(mapAuthError(code, rawBody, isOtpVerify = false))
            }
        }
    }

    override suspend fun refreshSession(refreshToken: String): AuthResult<AuthSession> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("refresh_token", refreshToken)
                .toString()
                .toRequestBody(jsonMediaType)

            val request = baseRequest("$baseUrl/auth/v1/token?grant_type=refresh_token")
                .post(body)
                .build()

            execute(request) { code, rawBody ->
                if (code in 200..299) {
                    parseSession(rawBody, fallbackEmail = "", fallbackProvider = AuthProvider.EMAIL)
                } else if (code == 400 || code == 401 || code == 403) {
                    AuthResult.Failure(AuthError.SessionExpired())
                } else {
                    AuthResult.Failure(mapAuthError(code, rawBody, isOtpVerify = false))
                }
            }
        }

    override suspend fun signOut(accessToken: String): AuthResult<Unit> = withContext(Dispatchers.IO) {
        val emptyBody = "{}".toRequestBody(jsonMediaType)
        val request = baseRequest("$baseUrl/auth/v1/logout")
            .header("Authorization", "Bearer $accessToken")
            .post(emptyBody)
            .build()

        execute(request) { code, _ ->
            if (code in 200..299 || code == 401 || code == 404) {
                AuthResult.Success(Unit)
            } else {
                AuthResult.Failure(AuthError.ServerError("Could not revoke remote session."))
            }
        }
    }

    override suspend fun fetchOwnProfile(accessToken: String, userId: String): AuthResult<RemoteProfile> =
        withContext(Dispatchers.IO) {
            val encodedId = URLEncoder.encode(userId, "UTF-8")
            val request = baseRequest("$baseUrl/rest/v1/profiles?id=eq.$encodedId&select=*&limit=1")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            execute(request) { code, rawBody ->
                when {
                    code == 401 -> AuthResult.Failure(AuthError.SessionExpired())
                    code in 200..299 -> parseSingleProfileArray(rawBody)
                    else -> AuthResult.Failure(mapProfileError(code, rawBody))
                }
            }
        }

    override suspend fun ensureProfileRow(
        session: AuthSession,
        legalNameHint: String?
    ): AuthResult<RemoteProfile> = withContext(Dispatchers.IO) {
        when (val existing = fetchOwnProfile(session.accessToken, session.userId)) {
            is AuthResult.Success -> existing
            is AuthResult.Failure -> {
                if (existing.error !is AuthError.ServerError) return@withContext existing
                val payload = JSONObject()
                    .put("id", session.userId)
                    .put("email", session.email.trim().lowercase())
                    .put("auth_provider", if (session.authProvider == AuthProvider.GOOGLE) "google" else "email")
                    .put("legal_name", legalNameHint?.trim().orEmpty())
                    .put("registration_step", 1)
                val request = baseRequest("$baseUrl/rest/v1/profiles?on_conflict=id")
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .header("Prefer", "resolution=ignore-duplicates,return=representation")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()

                val insertResult = execute(request) { code, rawBody ->
                    if (code in 200..299) {
                        parseSingleProfileArray(rawBody)
                    } else {
                        AuthResult.Failure(mapProfileError(code, rawBody))
                    }
                }
                if (insertResult is AuthResult.Success) {
                    insertResult
                } else {
                    fetchOwnProfile(session.accessToken, session.userId)
                }
            }
        }
    }

    override suspend fun updatePersonalProfile(
        accessToken: String,
        userId: String,
        legalName: String,
        username: String,
        dateOfBirth: String
    ): AuthResult<RemoteProfile> = patchProfile(
        accessToken = accessToken,
        userId = userId,
        payload = JSONObject()
            .put("legal_name", legalName.trim())
            .put("username", username.trim())
            .put("date_of_birth", dateOfBirth.trim())
            .put("registration_step", 2)
    )

    override suspend fun updateGameProfile(
        accessToken: String,
        userId: String,
        ign: String,
        gameUid: String
    ): AuthResult<RemoteProfile> = patchProfile(
        accessToken = accessToken,
        userId = userId,
        payload = JSONObject()
            .put("ign", ign.trim())
            .put("game_uid", gameUid.trim())
            .put("registration_step", 3)
    )

    override suspend fun updateFullProfile(
        accessToken: String,
        userId: String,
        legalName: String,
        username: String,
        dateOfBirth: String,
        ign: String,
        gameUid: String
    ): AuthResult<RemoteProfile> = patchProfile(
        accessToken = accessToken,
        userId = userId,
        payload = JSONObject()
            .put("legal_name", legalName.trim())
            .put("username", username.trim())
            .put("date_of_birth", dateOfBirth.trim())
            .put("ign", ign.trim())
            .put("game_uid", gameUid.trim())
    )

    override suspend fun isUsernameAvailable(accessToken: String, username: String): AuthResult<Boolean> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("p_username", username.trim())
                .toString()
                .toRequestBody(jsonMediaType)

            val request = baseRequest("$baseUrl/rest/v1/rpc/is_username_available")
                .header("Authorization", "Bearer $accessToken")
                .post(payload)
                .build()

            execute(request) { code, rawBody ->
                when {
                    code == 401 -> AuthResult.Failure(AuthError.SessionExpired())
                    code in 200..299 -> {
                        val trimmed = rawBody.trim()
                        AuthResult.Success(trimmed.equals("true", ignoreCase = true))
                    }
                    else -> AuthResult.Failure(mapProfileError(code, rawBody))
                }
            }
        }

    override suspend fun requestAccountDeletion(
        accessToken: String,
        reason: String?
    ): AuthResult<String> = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("p_reason", reason?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            .toString()
            .toRequestBody(jsonMediaType)

        val request = baseRequest("$baseUrl/rest/v1/rpc/request_account_deletion")
            .header("Authorization", "Bearer $accessToken")
            .post(payload)
            .build()

        execute(request) { code, rawBody ->
            when {
                code == 401 -> AuthResult.Failure(AuthError.SessionExpired())
                code in 200..299 -> {
                    val msg = runCatching {
                        JSONObject(rawBody).optString("message", "").takeIf { it.isNotBlank() }
                    }.getOrNull() ?: "Account deletion request submitted."
                    AuthResult.Success(msg)
                }
                else -> {
                    val serverMsg = runCatching {
                        JSONObject(rawBody).optString("message", "").takeIf { it.isNotBlank() }
                    }.getOrNull()
                    AuthResult.Failure(
                        AuthError.ServerError(serverMsg ?: "Could not submit account deletion request. Please try again.")
                    )
                }
            }
        }
    }

    private suspend fun patchProfile(
        accessToken: String,
        userId: String,
        payload: JSONObject
    ): AuthResult<RemoteProfile> = withContext(Dispatchers.IO) {
        val encodedId = URLEncoder.encode(userId, "UTF-8")
        val request = baseRequest("$baseUrl/rest/v1/profiles?id=eq.$encodedId")
            .header("Authorization", "Bearer $accessToken")
            .header("Prefer", "return=representation")
            .patch(payload.toString().toRequestBody(jsonMediaType))
            .build()

        execute(request) { code, rawBody ->
            when {
                code == 401 -> AuthResult.Failure(AuthError.SessionExpired())
                code in 200..299 -> parseSingleProfileArray(rawBody)
                else -> AuthResult.Failure(mapProfileError(code, rawBody))
            }
        }
    }

    private fun baseRequest(url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("apikey", publishableKey)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")

    private fun <T> execute(
        request: Request,
        parser: (code: Int, body: String) -> AuthResult<T>
    ): AuthResult<T> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                parser(response.code, rawBody)
            }
        } catch (_: IOException) {
            AuthResult.Failure(AuthError.NetworkError())
        } catch (_: Exception) {
            AuthResult.Failure(AuthError.ServerError())
        }
    }

    private fun parseSession(
        rawBody: String,
        fallbackEmail: String,
        fallbackProvider: AuthProvider
    ): AuthResult<AuthSession> {
        return runCatching {
            val obj = JSONObject(rawBody)
            val accessToken = obj.optString("access_token", "")
            val refreshToken = obj.optString("refresh_token", "")
            val expiresAt = obj.optLong("expires_at", 0L).let { existing ->
                if (existing > 0L) existing
                else (System.currentTimeMillis() / 1000L) + obj.optLong("expires_in", 3600L)
            }
            val userObj = obj.optJSONObject("user")
            val userId = userObj?.optString("id", "").orEmpty()
            val email = userObj?.optString("email", "").orEmpty().ifBlank { fallbackEmail }
            val providerStr = userObj?.optJSONObject("app_metadata")?.optString("provider", "").orEmpty()
            val provider = when {
                providerStr.equals("google", ignoreCase = true) -> AuthProvider.GOOGLE
                providerStr.equals("email", ignoreCase = true) -> AuthProvider.EMAIL
                else -> fallbackProvider
            }

            if (accessToken.isBlank() || refreshToken.isBlank() || userId.isBlank()) {
                AuthResult.Failure(AuthError.ServerError("Invalid session response from server."))
            } else {
                AuthResult.Success(
                    AuthSession(
                        accessToken = accessToken,
                        refreshToken = refreshToken,
                        expiresAtEpochSec = expiresAt,
                        userId = userId,
                        email = email,
                        authProvider = provider
                    )
                )
            }
        }.getOrElse {
            AuthResult.Failure(AuthError.ServerError("Could not parse authentication response."))
        }
    }

    private fun parseSingleProfileArray(rawBody: String): AuthResult<RemoteProfile> {
        return runCatching {
            val arr = JSONArray(rawBody)
            if (arr.length() == 0) {
                return AuthResult.Failure(AuthError.ServerError("Profile record not found."))
            }
            val obj = arr.getJSONObject(0)
            val provider = if (obj.optString("auth_provider").equals("google", ignoreCase = true)) {
                AuthProvider.GOOGLE
            } else {
                AuthProvider.EMAIL
            }
            AuthResult.Success(
                RemoteProfile(
                    id = obj.getString("id"),
                    email = obj.optString("email", ""),
                    authProvider = provider,
                    legalName = obj.optString("legal_name", ""),
                    username = obj.optNullableString("username"),
                    dateOfBirth = obj.optNullableString("date_of_birth"),
                    ign = obj.optNullableString("ign"),
                    gameUid = obj.optNullableString("game_uid"),
                    avatarUrl = obj.optNullableString("avatar_url"),
                    isVerified = obj.optBoolean("is_verified", false),
                    registrationStep = obj.optInt("registration_step", 1).coerceIn(1, 3),
                    createdAt = obj.optString("created_at", ""),
                    updatedAt = obj.optString("updated_at", "")
                )
            )
        }.getOrElse {
            AuthResult.Failure(AuthError.ServerError("Could not read profile data."))
        }
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    internal fun mapAuthError(code: Int, rawBody: String, isOtpVerify: Boolean): AuthError {
        val errorCode = runCatching {
            val obj = JSONObject(rawBody)
            obj.optString("error_code", obj.optString("code", ""))
        }.getOrDefault("").lowercase()

        val msg = runCatching {
            val obj = JSONObject(rawBody)
            obj.optString("msg", obj.optString("error_description", obj.optString("message", "")))
        }.getOrDefault("").lowercase()

        return when {
            code == 429 || errorCode.contains("rate_limit") || msg.contains("rate limit") ||
                msg.contains("security purposes") || msg.contains("after") && msg.contains("second") ->
                AuthError.RateLimited()

            isOtpVerify && (errorCode == "otp_expired" || msg.contains("expired")) ->
                AuthError.ExpiredOtp()

            isOtpVerify && (errorCode == "otp_disabled" || msg.contains("invalid") || code in listOf(400, 401, 403)) ->
                AuthError.InvalidOtp()

            errorCode == "email_address_invalid" || msg.contains("valid email") ->
                AuthError.InvalidEmail()

            msg.contains("provider is not enabled") ->
                AuthError.GoogleConfigurationError("Google Sign-In is not enabled in Supabase Auth.")

            msg.contains("unacceptable audience") || msg.contains("audience") ->
                AuthError.GoogleConfigurationError("Google Web Client ID mismatch between Android app and Supabase Auth settings.")

            msg.contains("bad id token") || msg.contains("invalid id token") ->
                AuthError.GoogleConfigurationError("Supabase rejected the Google ID token. Verify the Google Web Client ID in Supabase Auth.")

            msg.contains("email") && msg.contains("missing") ->
                AuthError.GoogleConfigurationError("Google did not share an email address. Select a Google account with a verified email.")

            msg.contains("nonce") ->
                AuthError.GoogleConfigurationError("Google sign-in security check failed (nonce mismatch). Please try again.")

            errorCode in setOf("identity_already_exists", "email_exists", "user_already_exists") ||
                msg.contains("already linked") || msg.contains("different identity") ->
                AuthError.IdentityConflict()

            errorCode == "manual_linking_disabled" ->
                AuthError.IdentityConflict("Sign in using the verified method originally registered for this email.")

            errorCode == "email_not_confirmed" || msg.contains("email not confirmed") ->
                AuthError.IdentityConflict("Please verify your email address using the 8-digit code before signing in.")

            msg.contains("signup") && msg.contains("disabled") ->
                AuthError.ServerError("New account sign-ups are currently disabled.")

            else -> AuthError.ServerError()
        }
    }

    private fun mapProfileError(code: Int, rawBody: String): AuthError {
        val lower = rawBody.lowercase()
        return when {
            code == 409 || lower.contains("23505") || lower.contains("username") && lower.contains("duplicate") ->
                AuthError.UsernameTaken()
            code == 401 -> AuthError.SessionExpired()
            code == 400 && lower.contains("profiles_username_format_chk") ->
                AuthError.ServerError("Username must be 3–16 characters: letters, numbers, underscores.")
            code == 400 && lower.contains("profiles_game_uid_format_chk") ->
                AuthError.ServerError("Game UID must be 8–12 digits.")
            else -> AuthError.ServerError("Could not update your profile. Please try again.")
        }
    }

    companion object {
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
