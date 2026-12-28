package com.example

import com.example.data.auth.AuthConstants
import com.example.data.auth.AuthError
import com.example.data.auth.AuthResult
import com.example.data.auth.AuthSession
import com.example.data.auth.GoogleNonceHelper
import com.example.data.auth.RemoteProfile
import com.example.data.auth.SessionStorage
import com.example.data.auth.SupabaseAuthApi
import com.example.data.auth.SupabaseAuthRepository
import com.example.data.model.AuthProvider
import com.example.data.validation.Validators
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseAuthUnitTest {

    private class FakeSessionStorage : SessionStorage {
        var saved: AuthSession? = null
        override fun save(session: AuthSession) { saved = session }
        override fun load(): AuthSession? = saved
        override fun clear() { saved = null }
    }

    private inner class FakeSupabaseApi : SupabaseAuthApi {
        var sendOtpResult: AuthResult<Unit> = AuthResult.Success(Unit)
        var verifyOtpResult: AuthResult<AuthSession>? = null
        var googleResult: AuthResult<AuthSession>? = null
        var refreshResult: AuthResult<AuthSession>? = null
        var profileResult: AuthResult<RemoteProfile>? = null
        var usernameAvailable: Boolean = true
        var lastEmailSent: String? = null
        var lastOtpVerified: String? = null
        var lastGoogleNonce: String? = null
        var signOutCalled: Boolean = false
        var refreshCalled: Boolean = false
        var deleteAccountResult: AuthResult<String> = AuthResult.Success("Account deletion request submitted.")
        var lastDeleteReason: String? = null

        override suspend fun sendEmailOtp(email: String): AuthResult<Unit> {
            lastEmailSent = email
            return sendOtpResult
        }

        override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> {
            lastEmailSent = email
            lastOtpVerified = token
            return verifyOtpResult ?: AuthResult.Failure(AuthError.InvalidOtp())
        }

        override suspend fun signInWithGoogleIdToken(idToken: String, rawNonce: String): AuthResult<AuthSession> {
            lastGoogleNonce = rawNonce
            return googleResult ?: AuthResult.Failure(AuthError.GoogleConfigurationError())
        }

        override suspend fun refreshSession(refreshToken: String): AuthResult<AuthSession> {
            refreshCalled = true
            return refreshResult ?: AuthResult.Failure(AuthError.SessionExpired())
        }

        override suspend fun signOut(accessToken: String): AuthResult<Unit> {
            signOutCalled = true
            return AuthResult.Success(Unit)
        }

        override suspend fun fetchOwnProfile(accessToken: String, userId: String): AuthResult<RemoteProfile> =
            profileResult ?: AuthResult.Failure(AuthError.ServerError("missing"))

        override suspend fun ensureProfileRow(session: AuthSession, legalNameHint: String?): AuthResult<RemoteProfile> =
            profileResult ?: AuthResult.Failure(AuthError.ServerError("missing"))

        override suspend fun updatePersonalProfile(
            accessToken: String,
            userId: String,
            legalName: String,
            username: String,
            dateOfBirth: String
        ): AuthResult<RemoteProfile> {
            val base = (profileResult as? AuthResult.Success)?.data
                ?: sampleProfile(userId, "test@example.com", AuthProvider.EMAIL, 1)
            val updated = base.copy(
                legalName = legalName,
                username = username,
                dateOfBirth = dateOfBirth,
                registrationStep = 2
            )
            profileResult = AuthResult.Success(updated)
            return AuthResult.Success(updated)
        }

        override suspend fun updateGameProfile(
            accessToken: String,
            userId: String,
            ign: String,
            gameUid: String
        ): AuthResult<RemoteProfile> {
            val base = (profileResult as? AuthResult.Success)?.data
                ?: sampleProfile(userId, "test@example.com", AuthProvider.EMAIL, 2)
            val updated = base.copy(ign = ign, gameUid = gameUid, registrationStep = 3)
            profileResult = AuthResult.Success(updated)
            return AuthResult.Success(updated)
        }

        override suspend fun updateFullProfile(
            accessToken: String,
            userId: String,
            legalName: String,
            username: String,
            dateOfBirth: String,
            ign: String,
            gameUid: String
        ): AuthResult<RemoteProfile> {
            val base = (profileResult as? AuthResult.Success)?.data
                ?: sampleProfile(userId, "test@example.com", AuthProvider.EMAIL, 3)
            val updated = base.copy(
                legalName = legalName,
                username = username,
                dateOfBirth = dateOfBirth,
                ign = ign,
                gameUid = gameUid
            )
            profileResult = AuthResult.Success(updated)
            return AuthResult.Success(updated)
        }

        override suspend fun isUsernameAvailable(accessToken: String, username: String): AuthResult<Boolean> =
            AuthResult.Success(usernameAvailable)

        override suspend fun requestAccountDeletion(accessToken: String, reason: String?): AuthResult<String> {
            lastDeleteReason = reason
            return deleteAccountResult
        }
    }

    private fun sampleSession(
        userId: String = "uuid-1",
        email: String = "player@hyper.gg",
        provider: AuthProvider = AuthProvider.EMAIL,
        expiresAt: Long = 2_000_000_000L
    ) = AuthSession(
        accessToken = "acc_tok",
        refreshToken = "ref_tok",
        expiresAtEpochSec = expiresAt,
        userId = userId,
        email = email,
        authProvider = provider
    )

    private fun sampleProfile(
        id: String,
        email: String,
        provider: AuthProvider,
        step: Int
    ) = RemoteProfile(
        id = id,
        email = email,
        authProvider = provider,
        legalName = if (step >= 2) "Aarav" else "",
        username = if (step >= 2) "hyper_ace" else null,
        dateOfBirth = if (step >= 2) "01/01/2002" else null,
        ign = if (step == 3) "HX_ACE" else null,
        gameUid = if (step == 3) "1234567890" else null,
        avatarUrl = null,
        isVerified = false,
        registrationStep = step,
        createdAt = "2026-12-24T10:00:00Z",
        updatedAt = "2026-12-24T10:00:00Z"
    )

    @Test
    fun otpValidation_requiresExactlyEightDigits() {
        assertNotNull(Validators.validateOtp(""))
        assertNotNull(Validators.validateOtp("123456"))
        assertNotNull(Validators.validateOtp("1234567a"))
        assertNotNull(Validators.validateOtp("123456789"))
        assertNull(Validators.validateOtp("87654321"))
        assertEquals(8, AuthConstants.OTP_LENGTH)
        assertEquals(60, AuthConstants.OTP_RESEND_COOLDOWN_SECONDS)
        assertEquals(600L, AuthConstants.OTP_EXPIRY_SECONDS)
    }

    @Test
    fun googleNonce_producesValidSha256Pair() {
        val pair = GoogleNonceHelper.generate()
        assertEquals(64, pair.rawNonce.length)
        assertEquals(64, pair.hashedNonce.length)
        assertEquals(pair.hashedNonce, GoogleNonceHelper.sha256Hex(pair.rawNonce))
    }

    @Test
    fun emailOtp_newUserRegistration_savesSessionAndCachesProfile() = runTest {
        val api = FakeSupabaseApi()
        val store = FakeSessionStorage()
        var cachedProfile: RemoteProfile? = null
        var cleared = false
        val repo = SupabaseAuthRepository(
            api = api,
            sessionStore = store,
            cacheProfile = { cachedProfile = it },
            clearCachedProfile = { cleared = true },
            nowEpochSec = { 1_000_000_000L }
        )

        val session = sampleSession()
        val profile = sampleProfile(session.userId, session.email, AuthProvider.EMAIL, step = 1)
        api.verifyOtpResult = AuthResult.Success(session)
        api.profileResult = AuthResult.Success(profile)

        val sendRes = repo.sendEmailOtp("  PLAYER@hyper.gg ")
        assertTrue(sendRes is AuthResult.Success)
        assertEquals("player@hyper.gg", api.lastEmailSent)

        val verifyRes = repo.verifyEmailOtp("player@hyper.gg", "48291034")
        assertTrue(verifyRes is AuthResult.Success)
        assertEquals("48291034", api.lastOtpVerified)
        assertEquals(session, store.saved)
        assertEquals(profile, cachedProfile)
        assertFalse(cleared)
    }

    @Test
    fun emailOtp_rejectsInvalidAndExpiredOtpWithoutSavingSession() = runTest {
        val api = FakeSupabaseApi()
        val store = FakeSessionStorage()
        val repo = SupabaseAuthRepository(
            api = api,
            sessionStore = store,
            cacheProfile = {},
            clearCachedProfile = {},
            nowEpochSec = { 1_000_000_000L }
        )

        // Invalid OTP
        api.verifyOtpResult = AuthResult.Failure(AuthError.InvalidOtp())
        val invalidRes = repo.verifyEmailOtp("player@hyper.gg", "11112222")
        assertTrue(invalidRes is AuthResult.Failure && invalidRes.error is AuthError.InvalidOtp)
        assertNull(store.saved)

        // Expired OTP
        api.verifyOtpResult = AuthResult.Failure(AuthError.ExpiredOtp())
        val expiredRes = repo.verifyEmailOtp("player@hyper.gg", "99998888")
        assertTrue(expiredRes is AuthResult.Failure && expiredRes.error is AuthError.ExpiredOtp)
        assertNull(store.saved)
    }

    @Test
    fun googleSignIn_passesRawNonceAndSyncsExistingProfile() = runTest {
        val api = FakeSupabaseApi()
        val store = FakeSessionStorage()
        var cachedProfile: RemoteProfile? = null
        val repo = SupabaseAuthRepository(
            api = api,
            sessionStore = store,
            cacheProfile = { cachedProfile = it },
            clearCachedProfile = {},
            nowEpochSec = { 1_000_000_000L }
        )

        val session = sampleSession(provider = AuthProvider.GOOGLE, email = "g@example.com")
        val existing = sampleProfile(session.userId, session.email, AuthProvider.GOOGLE, step = 3)
        api.googleResult = AuthResult.Success(session)
        api.profileResult = AuthResult.Success(existing)

        val res = repo.signInWithGoogle("id_token_jwt", "raw_nonce_123", "Aarav")
        assertTrue(res is AuthResult.Success)
        assertEquals("raw_nonce_123", api.lastGoogleNonce)
        assertEquals(3, cachedProfile?.registrationStep)
        assertEquals(session, store.saved)
    }

    @Test
    fun restoreSession_refreshesExpiredTokenAndHandlesLogoutCleanup() = runTest {
        val api = FakeSupabaseApi()
        val store = FakeSessionStorage()
        var cacheCleared = false
        val expiredSession = sampleSession(expiresAt = 999_999_999L)
        val refreshedSession = sampleSession(expiresAt = 2_000_000_000L).copy(accessToken = "new_tok")
        store.save(expiredSession)

        api.refreshResult = AuthResult.Success(refreshedSession)
        api.profileResult = AuthResult.Success(sampleProfile(refreshedSession.userId, refreshedSession.email, AuthProvider.EMAIL, 3))

        val repo = SupabaseAuthRepository(
            api = api,
            sessionStore = store,
            cacheProfile = {},
            clearCachedProfile = { cacheCleared = true },
            nowEpochSec = { 1_000_000_000L }
        )

        val restored = repo.restoreSession()
        assertTrue(restored is AuthResult.Success && restored.data != null)
        assertTrue(api.refreshCalled)
        assertEquals("new_tok", store.saved?.accessToken)

        repo.signOut()
        assertTrue(api.signOutCalled)
        assertTrue(cacheCleared)
        assertNull(store.saved)
    }

    @Test
    fun restoreSession_offlineFailurePreservesEncryptedSession() = runTest {
        val api = FakeSupabaseApi()
        val store = FakeSessionStorage()
        var cacheCleared = false
        val expired = sampleSession(expiresAt = 999_999_999L)
        store.save(expired)
        api.refreshResult = AuthResult.Failure(AuthError.NetworkError())

        val repo = SupabaseAuthRepository(
            api = api,
            sessionStore = store,
            cacheProfile = {},
            clearCachedProfile = { cacheCleared = true },
            nowEpochSec = { 1_000_000_000L }
        )

        val res = repo.restoreSession()
        assertTrue(res is AuthResult.Failure && res.error is AuthError.NetworkError)
        assertNotNull(store.saved)
        assertFalse(cacheCleared)
    }

    @Test
    fun restoreSession_serverExpiredClearsSessionAndCache() = runTest {
        val api = FakeSupabaseApi()
        val store = FakeSessionStorage()
        var cacheCleared = false
        store.save(sampleSession(expiresAt = 999_999_999L))
        api.refreshResult = AuthResult.Failure(AuthError.SessionExpired())

        val repo = SupabaseAuthRepository(
            api = api,
            sessionStore = store,
            cacheProfile = {},
            clearCachedProfile = { cacheCleared = true },
            nowEpochSec = { 1_000_000_000L }
        )

        val res = repo.restoreSession()
        assertTrue(res is AuthResult.Failure && res.error is AuthError.SessionExpired)
        assertNull(store.saved)
        assertTrue(cacheCleared)
    }

    @Test
    fun remoteProfile_memberSinceFormattingAndMapping() {
        val p = sampleProfile("u1", "a@b.com", AuthProvider.GOOGLE, 3).toPlayerProfile()
        assertEquals("Dec 2026", p.memberSince)
        assertEquals("hyper_ace", p.username)
        assertEquals("HX_ACE", p.ign)
    }

    @Test
    fun unifiedIdentity_emailOtpThenGoogle_andGoogleThenEmailOtp_resolveSameCanonicalUid() = runTest {
        val store = FakeSessionStorage()
        val api = FakeSupabaseApi()
        val canonicalUid = "canonical-uid-99"
        val email = "verified@hyper.gg"
        val canonicalProfile = sampleProfile(canonicalUid, email, AuthProvider.EMAIL, step = 3)
        val repo = SupabaseAuthRepository(api, store, {}, {}, { 1_000_000_000L })

        // Flow 1: Email/OTP signup -> Google login -> same canonical UID
        api.verifyOtpResult = AuthResult.Success(sampleSession(canonicalUid, email, AuthProvider.EMAIL))
        api.profileResult = AuthResult.Success(canonicalProfile)
        val otpBundle = repo.verifyEmailOtp(email, "12345678")
        assertTrue(otpBundle is AuthResult.Success)
        assertEquals(canonicalUid, (otpBundle as AuthResult.Success).data.session.userId)

        api.googleResult = AuthResult.Success(sampleSession(canonicalUid, email, AuthProvider.GOOGLE))
        val googleBundle = repo.signInWithGoogle("jwt", "nonce", "Aarav")
        assertTrue(googleBundle is AuthResult.Success)
        assertEquals(canonicalUid, (googleBundle as AuthResult.Success).data.session.userId)
        assertEquals(canonicalUid, googleBundle.data.profile.id)

        // Flow 2: Google signup -> Email/OTP login -> same canonical UID
        repo.signOut()
        val secondGoogle = repo.signInWithGoogle("jwt", "nonce", "Aarav")
        assertTrue(secondGoogle is AuthResult.Success)
        assertEquals(canonicalUid, (secondGoogle as AuthResult.Success).data.profile.id)

        val secondOtp = repo.verifyEmailOtp(email, "87654321")
        assertTrue(secondOtp is AuthResult.Success)
        assertEquals(canonicalUid, (secondOtp as AuthResult.Success).data.profile.id)
    }

    @Test
    fun requestAccountDeletion_returnsSuccess_andClearsSessionOnExpiredToken() = runTest {
        val store = FakeSessionStorage()
        val api = FakeSupabaseApi()
        val session = sampleSession("uid-del", "del@hyper.gg", AuthProvider.EMAIL)
        store.save(session)
        val repo = SupabaseAuthRepository(api, store, {}, {}, { 1_000_000_000L })

        val ok = repo.requestAccountDeletion("No longer playing")
        assertTrue(ok is AuthResult.Success)
        assertEquals("No longer playing", api.lastDeleteReason)

        api.deleteAccountResult = AuthResult.Failure(AuthError.SessionExpired())
        val expired = repo.requestAccountDeletion("Retry")
        assertTrue(expired is AuthResult.Failure && expired.error is AuthError.SessionExpired)
        assertNull(store.load())
    }
}
