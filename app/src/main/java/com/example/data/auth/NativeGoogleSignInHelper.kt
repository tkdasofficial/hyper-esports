package com.example.data.auth

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.data.supabase.config.SupabaseConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

data class NativeGoogleCredential(
    val idToken: String,
    val rawNonce: String,
    val displayName: String?
)

/**
 * Launches the native Android Google account chooser via Jetpack Credential Manager.
 * Never opens a fake/simulated login sheet or webview.
 */
object NativeGoogleSignInHelper {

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
                AuthResult.Success(
                    NativeGoogleCredential(
                        idToken = googleCred.idToken,
                        rawNonce = noncePair.rawNonce,
                        displayName = googleCred.displayName
                    )
                )
            } else {
                AuthResult.Failure(AuthError.GoogleConfigurationError("Unexpected Google credential type."))
            }
        } catch (_: GetCredentialCancellationException) {
            AuthResult.Failure(AuthError.Cancelled)
        } catch (_: NoCredentialException) {
            AuthResult.Failure(AuthError.GoogleUnavailable())
        } catch (_: GetCredentialProviderConfigurationException) {
            AuthResult.Failure(
                AuthError.GoogleConfigurationError(
                    "Google Play Services Credential Manager is unavailable on this device."
                )
            )
        } catch (_: GoogleIdTokenParsingException) {
            AuthResult.Failure(AuthError.GoogleConfigurationError("Failed to parse Google ID token."))
        } catch (e: GetCredentialException) {
            val msg = e.message.orEmpty().lowercase()
            when {
                msg.contains("cancel") -> AuthResult.Failure(AuthError.Cancelled)
                msg.contains("10:") || msg.contains("developer") || msg.contains("reauth") ->
                    AuthResult.Failure(
                        AuthError.GoogleConfigurationError(
                            "Android OAuth client/SHA-1 mismatch. Register package com.heaven.hyperesports and SHA-1 in Google Cloud Console."
                        )
                    )
                msg.contains("network") -> AuthResult.Failure(AuthError.NetworkError())
                else -> AuthResult.Failure(
                    AuthError.GoogleConfigurationError("Google Sign-In failed. Please try again.")
                )
            }
        } catch (_: Exception) {
            AuthResult.Failure(AuthError.GoogleConfigurationError())
        }
    }
}
