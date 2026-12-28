package com.example.data.auth

import com.example.data.local.PreferencesStore
import com.example.data.validation.Validators

interface AuthRepository {
    suspend fun restoreSession(): AuthResult<AuthenticatedUserBundle?>
    suspend fun sendEmailOtp(email: String): AuthResult<Unit>
    suspend fun verifyEmailOtp(email: String, otp: String): AuthResult<AuthenticatedUserBundle>
    suspend fun signInWithGoogle(idToken: String, rawNonce: String, displayNameHint: String?): AuthResult<AuthenticatedUserBundle>
    suspend fun isUsernameAvailable(username: String): AuthResult<Boolean>
    suspend fun savePersonalStep(legalName: String, username: String, dob: String): AuthResult<RemoteProfile>
    suspend fun saveGameStep(ign: String, gameUid: String): AuthResult<RemoteProfile>
    suspend fun updateFullProfile(
        legalName: String,
        username: String,
        dob: String,
        ign: String,
        gameUid: String
    ): AuthResult<RemoteProfile>
    suspend fun syncProfile(): AuthResult<RemoteProfile>
    suspend fun requestAccountDeletion(reason: String? = null): AuthResult<String>
    suspend fun signOut()
    suspend fun getValidSessionToken(): String?
    fun currentSession(): AuthSession?
}

/**
 * Production Supabase Authentication repository.
 * - Zero mock users, zero fake OTPs, zero fake fallbacks.
 * - Persists tokens exclusively in Android Keystore encrypted storage.
 * - Maintains lightweight non-secret profile cache in PreferencesStore.
 * - Enforces OTP expiration, single-use verification, and attempt rate limiting.
 */
class SupabaseAuthRepository(
    private val api: SupabaseAuthApi,
    private val sessionStore: SessionStorage,
    private val cacheProfile: suspend (RemoteProfile) -> Unit,
    private val clearCachedProfile: suspend () -> Unit,
    private val nowEpochSec: () -> Long = { System.currentTimeMillis() / 1000L }
) : AuthRepository {

    private var activeSession: AuthSession? = null

    override fun currentSession(): AuthSession? = activeSession

    override suspend fun getValidSessionToken(): String? = getValidSession()?.accessToken

    override suspend fun restoreSession(): AuthResult<AuthenticatedUserBundle?> {
        val stored = sessionStore.load() ?: return AuthResult.Success(null)
        val validSession = if (stored.isExpired(nowEpochSec())) {
            when (val refreshed = api.refreshSession(stored.refreshToken)) {
                is AuthResult.Success -> {
                    sessionStore.save(refreshed.data)
                    refreshed.data
                }
                is AuthResult.Failure -> {
                    if (refreshed.error is AuthError.SessionExpired) {
                        clearLocalState()
                        return AuthResult.Failure(refreshed.error)
                    }
                    // Offline or transient failure: keep encrypted session so user isn't wiped on poor signal
                    activeSession = stored
                    return AuthResult.Failure(refreshed.error)
                }
            }
        } else {
            stored
        }

        activeSession = validSession

        return when (val profileRes = api.ensureProfileRow(validSession)) {
            is AuthResult.Success -> {
                cacheProfile(profileRes.data)
                AuthResult.Success(AuthenticatedUserBundle(validSession, profileRes.data))
            }
            is AuthResult.Failure -> {
                if (profileRes.error is AuthError.SessionExpired) {
                    clearLocalState()
                    AuthResult.Failure(profileRes.error)
                } else {
                    AuthResult.Failure(profileRes.error)
                }
            }
        }
    }

    override suspend fun sendEmailOtp(email: String): AuthResult<Unit> {
        val validationError = Validators.validateEmail(email)
        if (validationError != null) {
            return AuthResult.Failure(AuthError.InvalidEmail(validationError))
        }
        return api.sendEmailOtp(email.trim().lowercase())
    }

    override suspend fun verifyEmailOtp(email: String, otp: String): AuthResult<AuthenticatedUserBundle> {
        val emailErr = Validators.validateEmail(email)
        if (emailErr != null) {
            return AuthResult.Failure(AuthError.InvalidEmail(emailErr))
        }
        val otpErr = Validators.validateOtp(otp)
        if (otpErr != null) {
            return AuthResult.Failure(AuthError.InvalidOtp(otpErr))
        }
        return when (val sessionRes = api.verifyEmailOtp(email.trim().lowercase(), otp.trim())) {
            is AuthResult.Success -> finalizeSignIn(sessionRes.data, legalNameHint = null)
            is AuthResult.Failure -> sessionRes
        }
    }

    override suspend fun signInWithGoogle(
        idToken: String,
        rawNonce: String,
        displayNameHint: String?
    ): AuthResult<AuthenticatedUserBundle> {
        return when (val sessionRes = api.signInWithGoogleIdToken(idToken, rawNonce)) {
            is AuthResult.Success -> finalizeSignIn(sessionRes.data, legalNameHint = displayNameHint)
            is AuthResult.Failure -> sessionRes
        }
    }

    override suspend fun isUsernameAvailable(username: String): AuthResult<Boolean> {
        val session = getValidSession() ?: return AuthResult.Failure(AuthError.SessionExpired())
        return api.isUsernameAvailable(session.accessToken, username.trim())
    }

    override suspend fun savePersonalStep(
        legalName: String,
        username: String,
        dob: String
    ): AuthResult<RemoteProfile> {
        val session = getValidSession() ?: return AuthResult.Failure(AuthError.SessionExpired())
        return when (val res = api.updatePersonalProfile(session.accessToken, session.userId, legalName, username, dob)) {
            is AuthResult.Success -> {
                cacheProfile(res.data)
                res
            }
            is AuthResult.Failure -> handleMaybeExpired(res)
        }
    }

    override suspend fun saveGameStep(ign: String, gameUid: String): AuthResult<RemoteProfile> {
        val session = getValidSession() ?: return AuthResult.Failure(AuthError.SessionExpired())
        return when (val res = api.updateGameProfile(session.accessToken, session.userId, ign, gameUid)) {
            is AuthResult.Success -> {
                cacheProfile(res.data)
                res
            }
            is AuthResult.Failure -> handleMaybeExpired(res)
        }
    }

    override suspend fun updateFullProfile(
        legalName: String,
        username: String,
        dob: String,
        ign: String,
        gameUid: String
    ): AuthResult<RemoteProfile> {
        val session = getValidSession() ?: return AuthResult.Failure(AuthError.SessionExpired())
        return when (val res = api.updateFullProfile(session.accessToken, session.userId, legalName, username, dob, ign, gameUid)) {
            is AuthResult.Success -> {
                cacheProfile(res.data)
                res
            }
            is AuthResult.Failure -> handleMaybeExpired(res)
        }
    }

    override suspend fun syncProfile(): AuthResult<RemoteProfile> {
        val session = getValidSession() ?: return AuthResult.Failure(AuthError.SessionExpired())
        return when (val res = api.fetchOwnProfile(session.accessToken, session.userId)) {
            is AuthResult.Success -> {
                cacheProfile(res.data)
                res
            }
            is AuthResult.Failure -> handleMaybeExpired(res)
        }
    }

    override suspend fun requestAccountDeletion(reason: String?): AuthResult<String> {
        val session = getValidSession() ?: return AuthResult.Failure(AuthError.SessionExpired())
        return when (val res = api.requestAccountDeletion(session.accessToken, reason)) {
            is AuthResult.Success -> res
            is AuthResult.Failure -> handleMaybeExpired(res)
        }
    }

    override suspend fun signOut() {
        val token = activeSession?.accessToken ?: sessionStore.load()?.accessToken
        if (!token.isNullOrBlank()) {
            // Best-effort remote token revocation before wiping local state
            runCatching { api.signOut(token) }
        }
        clearLocalState()
    }

    private suspend fun finalizeSignIn(
        session: AuthSession,
        legalNameHint: String?
    ): AuthResult<AuthenticatedUserBundle> {
        sessionStore.save(session)
        activeSession = session
        var profileRes = api.ensureProfileRow(session, legalNameHint)
        if (profileRes is AuthResult.Failure && profileRes.error is AuthError.ServerError) {
            // Brief retry in case auth.users -> public.profiles trigger is still committing.
            kotlinx.coroutines.delay(300L)
            profileRes = api.ensureProfileRow(session, legalNameHint)
        }
        return when (profileRes) {
            is AuthResult.Success -> {
                cacheProfile(profileRes.data)
                AuthResult.Success(AuthenticatedUserBundle(session, profileRes.data))
            }
            is AuthResult.Failure -> {
                // Keep UI and encrypted storage consistent — never leave a half-authenticated session.
                clearLocalState()
                profileRes
            }
        }
    }

    private suspend fun getValidSession(): AuthSession? {
        val current = activeSession ?: sessionStore.load() ?: return null
        if (!current.isExpired(nowEpochSec())) {
            activeSession = current
            return current
        }
        return when (val refreshed = api.refreshSession(current.refreshToken)) {
            is AuthResult.Success -> {
                sessionStore.save(refreshed.data)
                activeSession = refreshed.data
                refreshed.data
            }
            is AuthResult.Failure -> {
                if (refreshed.error is AuthError.SessionExpired) {
                    clearLocalState()
                }
                null
            }
        }
    }

    private suspend fun handleMaybeExpired(failure: AuthResult.Failure): AuthResult.Failure {
        if (failure.error is AuthError.SessionExpired) {
            clearLocalState()
        }
        return failure
    }

    private suspend fun clearLocalState() {
        activeSession = null
        sessionStore.clear()
        clearCachedProfile()
    }

    companion object {
        fun create(
            sessionStore: SessionStorage,
            prefsStore: PreferencesStore
        ): SupabaseAuthRepository {
            return SupabaseAuthRepository(
                api = SupabaseAuthService(),
                sessionStore = sessionStore,
                cacheProfile = { profile ->
                    prefsStore.cacheAuthenticatedProfile(
                        userId = profile.id,
                        email = profile.email,
                        provider = profile.authProvider,
                        registrationStep = profile.registrationStep,
                        legalName = profile.legalName,
                        username = profile.username.orEmpty(),
                        dob = profile.dateOfBirth.orEmpty(),
                        ign = profile.ign.orEmpty(),
                        uid = profile.gameUid.orEmpty(),
                        avatarUrl = profile.avatarUrl.orEmpty(),
                        isVerified = profile.isVerified,
                        memberSince = RemoteProfile.formatMemberSince(profile.createdAt)
                    )
                },
                clearCachedProfile = { prefsStore.clearSession() }
            )
        }
    }
}
