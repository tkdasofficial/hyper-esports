package com.example.navigation

import android.net.Uri
import android.os.SystemClock

/**
 * Type-safe, validated representations of every Hyper eSports deep link.
 *
 * Security invariants:
 * - Never exposes or accepts private tournament room credentials (`room_id`, `room_password`, etc.).
 * - Never accepts injected authentication tokens (`access_token`, `refresh_token`, etc.) from external URIs.
 * - Never auto-registers for tournaments or auto-approves team invitations / join requests on open.
 * - Rejects malformed paths, path traversal, and invalid IDs safely.
 */
sealed interface AppDeepLink {
    val requiresAuth: Boolean

    data class AuthCallback(val hasError: Boolean = false) : AppDeepLink {
        override val requiresAuth: Boolean = false
    }

    data object EmailVerificationCallback : AppDeepLink {
        override val requiresAuth: Boolean = false
    }

    data object PasswordResetCallback : AppDeepLink {
        override val requiresAuth: Boolean = false
    }

    data class TournamentDetails(
        val tournamentId: String,
        val focusRegistration: Boolean = false
    ) : AppDeepLink {
        override val requiresAuth: Boolean = true
    }

    data class TeamInvite(val invitationId: String) : AppDeepLink {
        override val requiresAuth: Boolean = true
    }

    data class TeamJoinRequest(val teamId: String) : AppDeepLink {
        override val requiresAuth: Boolean = true
    }

    data class TeamDetails(val teamId: String) : AppDeepLink {
        override val requiresAuth: Boolean = true
    }

    data class Profile(val profileId: String? = null) : AppDeepLink {
        override val requiresAuth: Boolean = true
    }

    data class Support(val ticketId: String? = null) : AppDeepLink {
        override val requiresAuth: Boolean = true
    }

    data object Notifications : AppDeepLink {
        override val requiresAuth: Boolean = true
    }

    data object Terms : AppDeepLink {
        override val requiresAuth: Boolean = false
    }

    data object Privacy : AppDeepLink {
        override val requiresAuth: Boolean = false
    }

    data class Invalid(val reason: String = "This link could not be opened in Hyper eSports.") : AppDeepLink {
        override val requiresAuth: Boolean = false
    }
}

object DeepLinkConfig {
    const val CUSTOM_SCHEME: String = "com.heaven.hyperesports"

    /**
     * Replace with your verified official website domain once configured (without `https://`).
     * Keep in sync with `AndroidManifest.xml`, `public/.well-known/assetlinks.json`,
     * and Supabase Auth `site_url` / `uri_allow_list`.
     */
    const val OFFICIAL_HOST_PLACEHOLDER: String = "YOUR_OFFICIAL_DOMAIN"

    val ACCEPTED_HTTPS_HOSTS: Set<String> = setOf(
        OFFICIAL_HOST_PLACEHOLDER.lowercase()
    )

    val SENSITIVE_PARAMS: Set<String> = setOf(
        "access_token",
        "refresh_token",
        "id_token",
        "provider_token",
        "provider_refresh_token",
        "room_id",
        "room_password",
        "password",
        "token",
        "secret"
    )
}

object DeepLinkParser {

    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")

    fun parse(rawUri: String?): AppDeepLink? {
        if (rawUri.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(rawUri.trim()) }.getOrNull() ?: return AppDeepLink.Invalid()
        return parse(uri)
    }

    fun parse(uri: Uri?): AppDeepLink? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()

        val routeSegments: List<String> = when {
            scheme == DeepLinkConfig.CUSTOM_SCHEME -> {
                if (host.isBlank()) return AppDeepLink.Invalid("Unsupported link destination.")
                val pathSegs = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
                listOf(host) + pathSegs
            }
            scheme == "https" -> {
                if (!isAllowedHttpsHost(host)) {
                    return AppDeepLink.Invalid("This web link is not from a verified Hyper eSports domain.")
                }
                uri.pathSegments.orEmpty().filter { it.isNotBlank() }
            }
            else -> return AppDeepLink.Invalid("Unsupported link scheme.")
        }

        if (routeSegments.isEmpty()) return AppDeepLink.Invalid("Link path is missing.")

        // Reject path traversal attempts immediately.
        if (routeSegments.any { it == "." || it == ".." || it.contains('/') || it.contains('\\') }) {
            return AppDeepLink.Invalid("Invalid link format.")
        }

        // Reject external links attempting to inject room credentials via query or fragment.
        if (containsForbiddenCredentialParams(uri)) {
            return AppDeepLink.Invalid("For your security, credential parameters in external links are blocked.")
        }

        val first = routeSegments[0].lowercase()
        val second = routeSegments.getOrNull(1)
        val third = routeSegments.getOrNull(2)

        return when (first) {
            "auth" -> when (second?.lowercase()) {
                "callback" -> {
                    val hasError = !uri.getQueryParameter("error").isNullOrBlank() ||
                        uri.fragment?.lowercase()?.contains("error=") == true
                    AppDeepLink.AuthCallback(hasError = hasError)
                }
                "verify", "confirm" -> AppDeepLink.EmailVerificationCallback
                "reset-password", "recovery" -> AppDeepLink.PasswordResetCallback
                else -> AppDeepLink.Invalid("Unsupported authentication link.")
            }

            "tournament", "tournaments" -> {
                val id = second?.takeIf { isValidId(it) }
                    ?: return AppDeepLink.Invalid("Invalid tournament link.")
                when {
                    third == null -> AppDeepLink.TournamentDetails(tournamentId = id, focusRegistration = false)
                    third.equals("register", ignoreCase = true) ->
                        AppDeepLink.TournamentDetails(tournamentId = id, focusRegistration = true)
                    else -> AppDeepLink.Invalid("Unsupported tournament action link.")
                }
            }

            "team", "teams" -> when (second?.lowercase()) {
                "invite", "invites", "invitation" -> {
                    val invId = third?.takeIf { isValidId(it) }
                        ?: return AppDeepLink.Invalid("Invalid team invitation link.")
                    AppDeepLink.TeamInvite(invitationId = invId)
                }
                "join", "request" -> {
                    val teamId = third?.takeIf { isValidId(it) }
                        ?: return AppDeepLink.Invalid("Invalid team join link.")
                    AppDeepLink.TeamJoinRequest(teamId = teamId)
                }
                null -> AppDeepLink.Invalid("Team ID is missing.")
                else -> {
                    val teamId = second.takeIf { isValidId(it) }
                        ?: return AppDeepLink.Invalid("Invalid team link.")
                    AppDeepLink.TeamDetails(teamId = teamId)
                }
            }

            "profile", "player" -> {
                if (second == null) {
                    AppDeepLink.Profile(profileId = null)
                } else {
                    val profileId = second.takeIf { isValidId(it) }
                        ?: return AppDeepLink.Invalid("Invalid profile link.")
                    AppDeepLink.Profile(profileId = profileId)
                }
            }

            "support", "help" -> {
                if (second == null) {
                    AppDeepLink.Support(ticketId = null)
                } else {
                    val ticketId = second.takeIf { isValidId(it) }
                        ?: return AppDeepLink.Invalid("Invalid support ticket link.")
                    AppDeepLink.Support(ticketId = ticketId)
                }
            }

            "notifications", "notification" -> AppDeepLink.Notifications

            "legal" -> when (second?.lowercase()) {
                "terms" -> AppDeepLink.Terms
                "privacy" -> AppDeepLink.Privacy
                else -> AppDeepLink.Invalid("Unsupported legal link.")
            }

            "terms" -> AppDeepLink.Terms
            "privacy" -> AppDeepLink.Privacy

            else -> AppDeepLink.Invalid("This link destination is not supported.")
        }
    }

    /**
     * Produces a redacted key safe for duplicate-event suppression without retaining sensitive
     * query parameters or fragments in memory.
     */
    fun canonicalDedupKey(uri: Uri?): String? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path.orEmpty().trimEnd('/')
        if (scheme.isBlank() || host.isBlank()) return null
        return "$scheme://$host$path"
    }

    internal fun isValidId(candidate: String): Boolean = SAFE_ID_REGEX.matches(candidate)

    private fun isAllowedHttpsHost(host: String): Boolean {
        if (host.isBlank()) return false
        return host in DeepLinkConfig.ACCEPTED_HTTPS_HOSTS
    }

    private fun containsForbiddenCredentialParams(uri: Uri): Boolean {
        val queryNames = runCatching { uri.queryParameterNames }.getOrNull().orEmpty()
        if (queryNames.any { it.lowercase() in setOf("room_id", "room_password", "password") }) {
            return true
        }
        val lowerFragment = uri.fragment.orEmpty().lowercase()
        return lowerFragment.contains("room_id=") || lowerFragment.contains("room_password=")
    }
}

/**
 * Prevents duplicate navigation caused by rapid repeated intents or Activity recreation.
 */
class DeepLinkDeduplicator(
    private val windowMs: Long = 2_000L,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private var lastKey: String? = null
    private var lastTimestampMs: Long = 0L

    fun shouldHandle(key: String?): Boolean {
        if (key.isNullOrBlank()) return true
        val now = clockMs()
        if (key == lastKey && (now - lastTimestampMs) in 0L..windowMs) {
            return false
        }
        lastKey = key
        lastTimestampMs = now
        return true
    }

    fun reset() {
        lastKey = null
        lastTimestampMs = 0L
    }
}
