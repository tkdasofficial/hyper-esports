package com.example.data.auth

import android.app.Activity
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCustomException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.data.supabase.config.SupabaseConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException

data class NativeGoogleCredential(
    val idToken: String,
    val rawNonce: String,
    val displayName: String?
)

/**
 * Launches the native Android Google account chooser via Jetpack Credential Manager.
 * Never opens a fake/simulated login sheet or webview, and never logs tokens, emails, or nonces.
 */
object NativeGoogleSignInHelper {

    private const val TAG = "HyperGoogleAuth"

    suspend fun requestIdToken(
        activity: Activity,
        webClientId: String = SupabaseConfig.GOOGLE_WEB_CLIENT_ID
    ): AuthResult<NativeGoogleCredential> {
        if (webClientId.isBlank()) {
            return AuthResult.Failure(
                AuthError.GoogleConfigurationError("Google Web Client ID is not configured.")
            )
        }

        val noncePair = GoogleNonceHelper.generate()
        val googleOption = GetSignInWithGoogleOption.Builder(webClientId)
            .setNonce(noncePair.hashedNonce)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleOption)
            .build()

        val credentialManager = CredentialManager.create(activity)

        return try {
            val response = credentialManager.getCredential(
                context = activity,
                request = request
            )
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
                if (googleCred.idToken.isBlank()) {
                    return AuthResult.Failure(
                        AuthError.GoogleConfigurationError("Google returned an empty ID token. Please try again.")
                    )
                }
                AuthResult.Success(
                    NativeGoogleCredential(
                        idToken = googleCred.idToken,
                        rawNonce = noncePair.rawNonce,
                        displayName = googleCred.displayName
                    )
                )
            } else {
                Log.w(TAG, "Unexpected credential type: ${credential.type}")
                AuthResult.Failure(AuthError.GoogleConfigurationError("Unexpected Google credential type."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "CredentialManager cancelled: type=${e.type}, code=${extractErrorCode(e.message)}")
            classifyCredentialError(e.type, e.message, isCancellationException = true)
        } catch (_: NoCredentialException) {
            Log.w(TAG, "No Google credential available on device")
            AuthResult.Failure(AuthError.GoogleUnavailable())
        } catch (e: GetCredentialProviderConfigurationException) {
            Log.w(TAG, "Credential provider config error: type=${e.type}, code=${extractErrorCode(e.message)}")
            AuthResult.Failure(
                AuthError.GoogleConfigurationError(
                    "Google Play Services Credential Manager is unavailable or outdated on this device."
                )
            )
        } catch (e: GetCredentialUnsupportedException) {
            Log.w(TAG, "Credential Manager unsupported: type=${e.type}, code=${extractErrorCode(e.message)}")
            AuthResult.Failure(
                AuthError.GoogleConfigurationError(
                    "Google Sign-In is not supported on this device configuration. Continue with Email."
                )
            )
        } catch (e: GoogleIdTokenParsingException) {
            Log.w(TAG, "Google ID token parsing failed")
            AuthResult.Failure(AuthError.GoogleConfigurationError("Failed to parse Google ID token."))
        } catch (e: GetCredentialCustomException) {
            Log.w(TAG, "Custom credential error: type=${e.type}, code=${extractErrorCode(e.message)}")
            classifyCredentialError(e.type, e.message, isCancellationException = false)
        } catch (e: GetCredentialUnknownException) {
            Log.w(TAG, "Unknown credential error: type=${e.type}, code=${extractErrorCode(e.message)}")
            classifyCredentialError(e.type, e.message, isCancellationException = false)
        } catch (e: GetCredentialException) {
            Log.w(TAG, "GetCredentialException: type=${e.type}, code=${extractErrorCode(e.message)}")
            classifyCredentialError(e.type, e.message, isCancellationException = false)
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected Google sign-in error: ${e.javaClass.simpleName}")
            AuthResult.Failure(
                AuthError.GoogleConfigurationError("Google Sign-In failed unexpectedly. Please try again.")
            )
        }
    }

    /**
     * Extracts only known numeric Google Play Services / Credential Manager error codes
     * so diagnostics never leak emails, tokens, or nonces.
     */
    internal fun extractErrorCode(rawMessage: String?): String? {
        if (rawMessage.isNullOrBlank()) return null
        val bracketed = Regex("""\[(\d{1,5})]""").find(rawMessage)?.groupValues?.getOrNull(1)
        if (bracketed != null) return bracketed
        val prefixed = Regex("""(?:^|[\s:(])(\d{1,5}):\s""").find(rawMessage)?.groupValues?.getOrNull(1)
        return prefixed
    }

    /**
     * Maps Credential Manager errors accurately so Google Cloud / SHA-1 / OAuth mismatches
     * are NEVER silently swallowed as user cancellations.
     */
    internal fun classifyCredentialError(
        type: String?,
        rawMessage: String?,
        isCancellationException: Boolean
    ): AuthResult.Failure {
        val msg = rawMessage.orEmpty().lowercase()
        val lowerType = type.orEmpty().lowercase()
        val codeSuffix = extractErrorCode(rawMessage)?.let { " (code $it)" }.orEmpty()

        val isConfigError = msg.contains("28444") ||
            msg.contains("developer console") ||
            msg.contains("not set up") ||
            msg.contains("10:") ||
            msg.contains("developer_error") ||
            msg.contains("developer error") ||
            msg.contains("reauth") ||
            msg.contains("mismatch") ||
            msg.contains("sha-1") ||
            msg.contains("sha1") ||
            msg.contains("oauth") ||
            msg.contains("client id") ||
            msg.contains("not allowed") ||
            msg.contains("forbidden") ||
            msg.contains("unauthorized") ||
            msg.contains("access_blocked") ||
            msg.contains("access blocked") ||
            msg.contains("consent") ||
            msg.contains("invalid_audience") ||
            msg.contains("unregistered") ||
            lowerType.contains("configuration")

        if (isConfigError) {
            return AuthResult.Failure(
                AuthError.GoogleConfigurationError(
                    "Google OAuth configuration error$codeSuffix for com.heaven.hyperesports. Register the APK's SHA-1 fingerprint as an Android OAuth client in Google Cloud Console (project 242872713837) and ensure your account is allowed on the consent screen."
                )
            )
        }

        if (msg.contains("network") || msg.contains("offline") || msg.contains("timeout") || msg.contains("unavailable")) {
            return AuthResult.Failure(AuthError.NetworkError())
        }

        if (msg.contains("no credential") || msg.contains("no google account")) {
            return AuthResult.Failure(AuthError.GoogleUnavailable())
        }

        // Only treat as silent user cancel when Google explicitly reports a user-initiated dismissal
        // without any underlying developer/configuration/network error code.
        val isExplicitUserCancel = isCancellationException &&
            (msg.isBlank() ||
                msg.contains("cancelled by the user") ||
                msg.contains("canceled by the user") ||
                msg.contains("user canceled") ||
                msg.contains("user cancelled") ||
                msg.contains("dismissed"))

        if (isExplicitUserCancel) {
            return AuthResult.Failure(AuthError.Cancelled)
        }

        // If Play Services threw a cancellation without clear user-cancel text, surface a
        // helpful message instead of silently closing the picker and returning to Welcome.
        if (isCancellationException || msg.contains("cancel")) {
            return AuthResult.Failure(
                AuthError.GoogleConfigurationError(
                    "Google Sign-In ended before completion$codeSuffix. Check your Google account, Play Services, and OAuth SHA-1 setup for com.heaven.hyperesports, or continue with Email."
                )
            )
        }

        return AuthResult.Failure(
            AuthError.GoogleConfigurationError("Google Sign-In failed$codeSuffix. Please try again or continue with Email.")
        )
    }
}
