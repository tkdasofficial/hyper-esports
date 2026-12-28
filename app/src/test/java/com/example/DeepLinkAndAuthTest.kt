package com.example

import com.example.data.auth.AuthError
import com.example.data.auth.AuthResult
import com.example.data.auth.AuthSession
import com.example.data.auth.NativeGoogleSignInHelper
import com.example.data.auth.RemoteProfile
import com.example.data.auth.SessionStorage
import com.example.data.auth.SupabaseAuthApi
import com.example.data.auth.SupabaseAuthRepository
import com.example.data.auth.SupabaseAuthService
import com.example.data.model.AuthProvider
import com.example.navigation.AppDeepLink
import com.example.navigation.DeepLinkConfig
import com.example.navigation.DeepLinkDeduplicator
import com.example.navigation.DeepLinkParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DeepLinkAndAuthTest {

    // --- Google Sign-In Error Classification Tests ---

    @Test
    fun credentialCancellation_withDeveloperConsoleError_isNotSilentlySwallowed() {
        val result = NativeGoogleSignInHelper.classifyCredentialError(
            type = "android.credentials.GetCredentialException.TYPE_USER_CANCELED",
            rawMessage = "[28444] Developer console is not set up correctly.",
            isCancellationException = true
        )
        assertTrue(result.error is AuthError.GoogleConfigurationError)
        assertTrue(result.error.userMessage.contains("SHA-1"))
    }

    @Test
    fun credentialCancellation_withSha1MismatchCode10_surfacesConfigError() {
        val result = NativeGoogleSignInHelper.classifyCredentialError(
            type = "android.credentials.GetCredentialException.TYPE_USER_CANCELED",
            rawMessage = "10: DEVELOPER_ERROR",
            isCancellationException = true
        )
        assertTrue(result.error is AuthError.GoogleConfigurationError)
    }

    @Test
    fun credentialCancellation_explicitUserDismiss_mapsToCancelled() {
        val result = NativeGoogleSignInHelper.classifyCredentialError(
            type = "android.credentials.GetCredentialException.TYPE_USER_CANCELED",
            rawMessage = "activity is cancelled by the user.",
            isCancellationException = true
        )
        assertEquals(AuthError.Cancelled, result.error)
    }

    @Test
    fun credentialCancellation_emptyMessage_mapsToCancelled() {
        val result = NativeGoogleSignInHelper.classifyCredentialError(
            type = "android.credentials.GetCredentialException.TYPE_USER_CANCELED",
            rawMessage = "",
            isCancellationException = true
        )
        assertEquals(AuthError.Cancelled, result.error)
    }

    @Test
    fun credentialCancellation_unknownReason_surfacesHelpfulErrorInsteadOfSilentClose() {
        val result = NativeGoogleSignInHelper.classifyCredentialError(
            type = "android.credentials.GetCredentialException.TYPE_USER_CANCELED",
            rawMessage = "unexpected play services close",
            isCancellationException = true
        )
        assertTrue(result.error is AuthError.GoogleConfigurationError)
    }

    @Test
    fun credentialError_networkFailure_mapsToNetworkError() {
        val result = NativeGoogleSignInHelper.classifyCredentialError(
            type = "unknown",
            rawMessage = "A network error occurred",
            isCancellationException = false
        )
        assertTrue(result.error is AuthError.NetworkError)
    }

    // --- Supabase Auth Error Mapping Tests ---

    @Test
    fun supabaseMapAuthError_mapsGoogleAndAudienceErrorsClearly() {
        val svc = SupabaseAuthService()
        val badToken = svc.mapAuthError(400, """{"error":"invalid request","error_description":"Bad ID token"}""", false)
        assertTrue(badToken is AuthError.GoogleConfigurationError)

        val audience = svc.mapAuthError(400, """{"msg":"Unacceptable audience in id_token"}""", false)
        assertTrue(audience is AuthError.GoogleConfigurationError)
        assertTrue(audience.userMessage.contains("Client ID"))

        val disabled = svc.mapAuthError(400, """{"msg":"Unsupported provider: provider is not enabled"}""", false)
        assertTrue(disabled is AuthError.GoogleConfigurationError)

        val nonce = svc.mapAuthError(400, """{"msg":"Passed nonce and nonce in id_token should either both exist or not"}""", false)
        assertTrue(nonce is AuthError.GoogleConfigurationError)
        assertTrue(nonce.userMessage.contains("nonce"))

        val expiredOtp = svc.mapAuthError(403, """{"error_code":"otp_expired","msg":"Token has expired or is invalid"}""", true)
        assertTrue(expiredOtp is AuthError.ExpiredOtp)

        val conflict = svc.mapAuthError(422, """{"error_code":"identity_already_exists","msg":"Identity is already linked"}""", false)
        assertTrue(conflict is AuthError.IdentityConflict)

        val manualLinking = svc.mapAuthError(422, """{"error_code":"manual_linking_disabled","msg":"Manual linking disabled"}""", false)
        assertTrue(manualLinking is AuthError.IdentityConflict)

        val unconfirmed = svc.mapAuthError(400, """{"error_code":"email_not_confirmed","msg":"Email not confirmed"}""", false)
        assertTrue(unconfirmed is AuthError.IdentityConflict)
    }

    // --- Profile Sync Retry & Rollback Tests ---

    @Test
    fun finalizeSignIn_retriesOnceOnTransientTriggerDelay_thenSucceeds() = runTest {
        var stored: AuthSession? = null
        val store = object : SessionStorage {
            override fun save(session: AuthSession) { stored = session }
            override fun load(): AuthSession? = stored
            override fun clear() { stored = null }
        }
        var profileAttempts = 0
        val sampleSession = AuthSession("tok", "ref", 2_000_000_000L, "u1", "g@example.com", AuthProvider.GOOGLE)
        val sampleProfile = RemoteProfile("u1", "g@example.com", AuthProvider.GOOGLE, "Player", null, null, null, null, null, false, 1, "2026-12-26T00:00:00Z", "2026-12-26T00:00:00Z")

        val api = object : SupabaseAuthApi {
            override suspend fun sendEmailOtp(email: String) = AuthResult.Success(Unit)
            override suspend fun verifyEmailOtp(email: String, token: String) = AuthResult.Failure(AuthError.InvalidOtp())
            override suspend fun signInWithGoogleIdToken(idToken: String, rawNonce: String) = AuthResult.Success(sampleSession)
            override suspend fun refreshSession(refreshToken: String) = AuthResult.Failure(AuthError.SessionExpired())
            override suspend fun signOut(accessToken: String) = AuthResult.Success(Unit)
            override suspend fun fetchOwnProfile(accessToken: String, userId: String) = AuthResult.Failure(AuthError.ServerError())
            override suspend fun ensureProfileRow(session: AuthSession, legalNameHint: String?): AuthResult<RemoteProfile> {
                profileAttempts++
                return if (profileAttempts == 1) {
                    AuthResult.Failure(AuthError.ServerError("Profile record not found."))
                } else {
                    AuthResult.Success(sampleProfile)
                }
            }
            override suspend fun updatePersonalProfile(accessToken: String, userId: String, legalName: String, username: String, dateOfBirth: String) = AuthResult.Success(sampleProfile)
            override suspend fun updateGameProfile(accessToken: String, userId: String, ign: String, gameUid: String) = AuthResult.Success(sampleProfile)
            override suspend fun updateFullProfile(accessToken: String, userId: String, legalName: String, username: String, dateOfBirth: String, ign: String, gameUid: String) = AuthResult.Success(sampleProfile)
            override suspend fun isUsernameAvailable(accessToken: String, username: String) = AuthResult.Success(true)
            override suspend fun requestAccountDeletion(accessToken: String, reason: String?) = AuthResult.Success("ok")
        }

        val repo = SupabaseAuthRepository(api, store, {}, {}, { 1_000_000_000L })
        val res = repo.signInWithGoogle("valid_jwt", "raw_nonce", "Player")
        assertTrue(res is AuthResult.Success)
        assertEquals(2, profileAttempts)
        assertEquals(sampleSession, stored)
    }

    @Test
    fun finalizeSignIn_clearsPartialSessionWhenProfilePersistentlyFails() = runTest {
        var stored: AuthSession? = null
        var cleared = false
        val store = object : SessionStorage {
            override fun save(session: AuthSession) { stored = session }
            override fun load(): AuthSession? = stored
            override fun clear() { stored = null }
        }
        val sampleSession = AuthSession("tok", "ref", 2_000_000_000L, "u1", "g@example.com", AuthProvider.GOOGLE)

        val api = object : SupabaseAuthApi {
            override suspend fun sendEmailOtp(email: String) = AuthResult.Success(Unit)
            override suspend fun verifyEmailOtp(email: String, token: String) = AuthResult.Failure(AuthError.InvalidOtp())
            override suspend fun signInWithGoogleIdToken(idToken: String, rawNonce: String) = AuthResult.Success(sampleSession)
            override suspend fun refreshSession(refreshToken: String) = AuthResult.Failure(AuthError.SessionExpired())
            override suspend fun signOut(accessToken: String) = AuthResult.Success(Unit)
            override suspend fun fetchOwnProfile(accessToken: String, userId: String) = AuthResult.Failure(AuthError.ServerError())
            override suspend fun ensureProfileRow(session: AuthSession, legalNameHint: String?) = AuthResult.Failure(AuthError.ServerError("DB unavailable"))
            override suspend fun updatePersonalProfile(accessToken: String, userId: String, legalName: String, username: String, dateOfBirth: String) = AuthResult.Failure(AuthError.ServerError())
            override suspend fun updateGameProfile(accessToken: String, userId: String, ign: String, gameUid: String) = AuthResult.Failure(AuthError.ServerError())
            override suspend fun updateFullProfile(accessToken: String, userId: String, legalName: String, username: String, dateOfBirth: String, ign: String, gameUid: String) = AuthResult.Failure(AuthError.ServerError())
            override suspend fun isUsernameAvailable(accessToken: String, username: String) = AuthResult.Success(true)
            override suspend fun requestAccountDeletion(accessToken: String, reason: String?) = AuthResult.Success("ok")
        }

        val repo = SupabaseAuthRepository(api, store, {}, { cleared = true }, { 1_000_000_000L })
        val res = repo.signInWithGoogle("valid_jwt", "raw_nonce", "Player")
        assertTrue(res is AuthResult.Failure)
        assertNull(stored)
        assertNull(repo.currentSession())
        assertTrue(cleared)
    }

    // --- Deep Link Parser & Security Tests ---

    @Test
    fun deepLinks_parseCustomSchemeRoutesAccurately() {
        val authOk = DeepLinkParser.parse("com.heaven.hyperesports://auth/callback")
        assertEquals(AppDeepLink.AuthCallback(hasError = false), authOk)

        val authErr = DeepLinkParser.parse("com.heaven.hyperesports://auth/callback?error=access_denied")
        assertEquals(AppDeepLink.AuthCallback(hasError = true), authErr)

        val reset = DeepLinkParser.parse("com.heaven.hyperesports://auth/reset-password")
        assertEquals(AppDeepLink.PasswordResetCallback, reset)

        val verify = DeepLinkParser.parse("com.heaven.hyperesports://auth/verify")
        assertEquals(AppDeepLink.EmailVerificationCallback, verify)

        val tour = DeepLinkParser.parse("com.heaven.hyperesports://tournament/abc_123-xyz")
        assertEquals(AppDeepLink.TournamentDetails("abc_123-xyz", focusRegistration = false), tour)

        val tourReg = DeepLinkParser.parse("com.heaven.hyperesports://tournament/abc_123/register")
        assertEquals(AppDeepLink.TournamentDetails("abc_123", focusRegistration = true), tourReg)

        val invite = DeepLinkParser.parse("com.heaven.hyperesports://team/invite/inv-999")
        assertEquals(AppDeepLink.TeamInvite("inv-999"), invite)

        val join = DeepLinkParser.parse("com.heaven.hyperesports://team/join/team_42")
        assertEquals(AppDeepLink.TeamJoinRequest("team_42"), join)

        val profile = DeepLinkParser.parse("com.heaven.hyperesports://profile")
        assertEquals(AppDeepLink.Profile(null), profile)

        val support = DeepLinkParser.parse("com.heaven.hyperesports://support/tkt_10")
        assertEquals(AppDeepLink.Support("tkt_10"), support)

        assertEquals(AppDeepLink.Notifications, DeepLinkParser.parse("com.heaven.hyperesports://notifications"))
        assertEquals(AppDeepLink.Terms, DeepLinkParser.parse("com.heaven.hyperesports://legal/terms"))
        assertEquals(AppDeepLink.Privacy, DeepLinkParser.parse("com.heaven.hyperesports://legal/privacy"))
    }

    @Test
    fun deepLinks_parseHttpsAppLinksOnConfiguredHost() {
        val host = DeepLinkConfig.OFFICIAL_HOST_PLACEHOLDER
        val tour = DeepLinkParser.parse("https://$host/tournament/tour_101")
        assertEquals(AppDeepLink.TournamentDetails("tour_101"), tour)

        val invite = DeepLinkParser.parse("https://$host/team/invite/inv_77")
        assertEquals(AppDeepLink.TeamInvite("inv_77"), invite)

        val terms = DeepLinkParser.parse("https://$host/terms")
        assertEquals(AppDeepLink.Terms, terms)
    }

    @Test
    fun deepLinks_rejectUntrustedHostsInvalidIdsAndCredentialParams() {
        val host = DeepLinkConfig.OFFICIAL_HOST_PLACEHOLDER
        assertTrue(DeepLinkParser.parse("https://evil.example.com/tournament/t1") is AppDeepLink.Invalid)
        assertTrue(DeepLinkParser.parse("http://$host/tournament/t1") is AppDeepLink.Invalid)
        assertTrue(DeepLinkParser.parse("com.heaven.hyperesports://tournament/../secret") is AppDeepLink.Invalid)
        assertTrue(DeepLinkParser.parse("com.heaven.hyperesports://tournament/bad id!") is AppDeepLink.Invalid)
        assertTrue(DeepLinkParser.parse("com.heaven.hyperesports://tournament/t1?room_id=123&room_password=abc") is AppDeepLink.Invalid)
        assertTrue(DeepLinkParser.parse("com.heaven.hyperesports://tournament/t1#room_password=abc") is AppDeepLink.Invalid)
        assertTrue(DeepLinkParser.parse("com.heaven.hyperesports://unknown/route") is AppDeepLink.Invalid)
    }

    @Test
    fun deepLinkDeduplicator_suppressesRapidDuplicatesWithinWindow() {
        var now = 1_000L
        val dedup = DeepLinkDeduplicator(windowMs = 2_000L, clockMs = { now })

        assertTrue(dedup.shouldHandle("com.heaven.hyperesports://tournament/t1"))
        now = 1_500L
        assertFalse(dedup.shouldHandle("com.heaven.hyperesports://tournament/t1"))
        now = 3_100L
        assertTrue(dedup.shouldHandle("com.heaven.hyperesports://tournament/t1"))
        assertTrue(dedup.shouldHandle("com.heaven.hyperesports://team/invite/i1"))
    }
}
