package com.example.data.auth

import com.example.data.model.AuthProvider
import com.example.data.model.PlayerProfile

data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long,
    val userId: String,
    val email: String,
    val authProvider: AuthProvider
) {
    fun isExpired(nowEpochSec: Long = System.currentTimeMillis() / 1000L, skewSeconds: Long = 60L): Boolean =
        accessToken.isBlank() || expiresAtEpochSec <= nowEpochSec + skewSeconds
}

data class RemoteProfile(
    val id: String,
    val email: String,
    val authProvider: AuthProvider,
    val legalName: String,
    val username: String?,
    val dateOfBirth: String?,
    val ign: String?,
    val gameUid: String?,
    val avatarUrl: String?,
    val isVerified: Boolean,
    val registrationStep: Int,
    val createdAt: String,
    val updatedAt: String
) {
    fun toPlayerProfile(existing: PlayerProfile = PlayerProfile.empty()): PlayerProfile {
        return existing.copy(
            legalName = legalName,
            username = username.orEmpty(),
            dateOfBirth = dateOfBirth.orEmpty(),
            ign = ign.orEmpty(),
            gameUid = gameUid.orEmpty(),
            isVerified = isVerified,
            memberSince = formatMemberSince(createdAt).ifBlank { existing.memberSince }
        )
    }

    companion object {
        fun formatMemberSince(isoTimestamp: String): String {
            if (isoTimestamp.length < 7) return ""
            val year = isoTimestamp.substring(0, 4)
            val month = when (isoTimestamp.substring(5, 7)) {
                "01" -> "Jan"
                "02" -> "Feb"
                "03" -> "Mar"
                "04" -> "Apr"
                "05" -> "May"
                "06" -> "Jun"
                "07" -> "Jul"
                "08" -> "Aug"
                "09" -> "Sep"
                "10" -> "Oct"
                "11" -> "Nov"
                "12" -> "Dec"
                else -> return ""
            }
            return "$month $year"
        }
    }
}

sealed class AuthError(val userMessage: String) {
    data class InvalidEmail(val detail: String = "Enter a valid email address.") : AuthError(detail)
    data class InvalidOtp(val detail: String = "Invalid verification code. Check the 8-digit code and try again.") : AuthError(detail)
    data class ExpiredOtp(val detail: String = "This verification code has expired. Request a new code.") : AuthError(detail)
    data class RateLimited(val detail: String = "Too many requests. Please wait a moment before trying again.") : AuthError(detail)
    data class NetworkError(val detail: String = "Network unavailable. Check your connection and try again.") : AuthError(detail)
    data object Cancelled : AuthError("Sign-in cancelled.")
    data class GoogleUnavailable(val detail: String = "No Google account available on this device. Add a Google account in device settings or continue with Email.") : AuthError(detail)
    data class GoogleConfigurationError(val detail: String = "Google Sign-In could not be completed. Verify Google OAuth setup and try again.") : AuthError(detail)
    data class SessionExpired(val detail: String = "Your session has expired. Please sign in again.") : AuthError(detail)
    data class UsernameTaken(val detail: String = "Username is already taken.") : AuthError(detail)
    data class IdentityConflict(val detail: String = "This email is already linked to another sign-in identity. Sign in with the original verified method.") : AuthError(detail)
    data class AccountPendingDeletion(val detail: String = "This account is currently scheduled for deletion. Contact support if you wish to restore it.") : AuthError(detail)
    data class ServerError(val detail: String = "Authentication failed. Please try again.") : AuthError(detail)
}

sealed interface AuthResult<out T> {
    data class Success<T>(val data: T) : AuthResult<T>
    data class Failure(val error: AuthError) : AuthResult<Nothing>
}

data class AuthenticatedUserBundle(
    val session: AuthSession,
    val profile: RemoteProfile
)

object AuthConstants {
    const val OTP_LENGTH = 8
    const val OTP_EXPIRY_SECONDS = 600L // 10 minutes (matches Supabase mailer_otp_exp)
    const val OTP_RESEND_COOLDOWN_SECONDS = 60 // Matches Supabase smtp_max_frequency
    const val OTP_MAX_ATTEMPTS = 5
}
