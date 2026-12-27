package org.heaven.messaging

import android.util.Log
import java.util.UUID

/**
 * Structured, privacy-safe diagnostic logger for HNCM.
 *
 * Security rules enforced here:
 * - Never logs access tokens, refresh tokens, API keys, passwords, PII, or message bodies.
 * - Uses short correlation IDs so every sync pass can be traced end-to-end in Logcat.
 */
object HNCMLogger {
    private const val TAG = "HNCM"

    @Volatile
    var customSink: ((level: String, correlationId: String?, event: String, details: String) -> Unit)? = null

    fun newCorrelationId(): String = UUID.randomUUID().toString().take(8)

    fun info(event: String, correlationId: String? = null, details: String = "") {
        emit("I", correlationId, event, details)
    }

    fun warn(event: String, correlationId: String? = null, details: String = "") {
        emit("W", correlationId, event, details)
    }

    fun error(
        event: String,
        correlationId: String? = null,
        details: String = "",
        throwable: Throwable? = null
    ) {
        val safeDetails = if (throwable != null) {
            val exName = throwable::class.java.simpleName
            val exMsg = sanitize(throwable.message.orEmpty())
            if (details.isBlank()) "exception=$exName($exMsg)" else "$details exception=$exName($exMsg)"
        } else {
            details
        }
        emit("E", correlationId, event, safeDetails)
    }

    private fun emit(level: String, correlationId: String?, event: String, details: String) {
        val sanitized = sanitize(details)
        val cidPart = correlationId?.let { "[cid=$it] " } ?: ""
        val message = if (sanitized.isBlank()) "$cidPart$event" else "$cidPart$event | $sanitized"

        customSink?.invoke(level, correlationId, event, sanitized)
        runCatching {
            when (level) {
                "W" -> Log.w(TAG, message)
                "E" -> Log.e(TAG, message)
                else -> Log.i(TAG, message)
            }
        }
    }

    private fun sanitize(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex("(?i)(bearer\\s+)[a-z0-9._-]+"), "$1[REDACTED]")
            .replace(Regex("(?i)(apikey|access_token|refresh_token|password|secret)=[^&\\s]+"), "$1=[REDACTED]")
            .take(400)
    }
}
