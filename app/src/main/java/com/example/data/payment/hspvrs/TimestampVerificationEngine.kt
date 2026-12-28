package com.example.data.payment.hspvrs

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class ParsedTimestamp(
    val epochMs: Long,
    val timezoneLabel: String,
    val rawText: String
)

/**
 * Independent UTC-normalized timestamp verification layer.
 *
 * Keeps all five timestamps distinct:
 *   1. PAYMENT_ORDER_CREATED_AT
 *   2. PAYMENT_SESSION_EXPIRES_AT
 *   3. PAYMENT_TRANSACTION_AT
 *   4. EVIDENCE_SUBMITTED_AT
 *   5. SERVER_VERIFIED_AT (`server_time`, authoritative clock)
 *
 * A transaction completed before session expiry stays MATCHED even if evidence
 * processing finishes later. Delayed confirmation within the grace window is
 * marked WITHIN_ALLOWED_WINDOW; pre-order or future timestamps are flagged.
 */
object TimestampVerificationEngine {

    private const val PRE_ORDER_SKEW_TOLERANCE_MS = 60_000L // 1 minute clock skew allowance
    private const val FUTURE_SKEW_TOLERANCE_MS = 2 * 60_000L // 2 minutes clock skew allowance
    private const val DELAYED_SETTLEMENT_GRACE_MS = 5 * 60_000L // 5 min after order expiry
    private const val LATE_SUBMISSION_REVIEW_WINDOW_MS = 24 * 60 * 60_000L // 24 hours post-expiry -> manual review

    private val IST_TZ: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val UTC_TZ: TimeZone = TimeZone.getTimeZone("UTC")

    private val FORMAT_SPECS = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSX" to UTC_TZ,
        "yyyy-MM-dd'T'HH:mm:ssX" to UTC_TZ,
        "yyyy-MM-dd'T'HH:mmX" to UTC_TZ,
        "yyyy-MM-dd'T'HH:mm:ss" to UTC_TZ,
        "yyyy-MM-dd HH:mm:ss" to IST_TZ,
        "yyyy-MM-dd HH:mm" to IST_TZ,
        "dd MMM yyyy, hh:mm:ss a" to IST_TZ,
        "dd MMM yyyy, hh:mm a" to IST_TZ,
        "dd MMM yyyy hh:mm a" to IST_TZ,
        "dd MMMM yyyy, hh:mm a" to IST_TZ,
        "dd MMMM yyyy hh:mm a" to IST_TZ,
        "MMM dd, yyyy hh:mm:ss a" to IST_TZ,
        "MMM dd, yyyy hh:mm a" to IST_TZ,
        "MMM dd yyyy hh:mm a" to IST_TZ,
        "dd/MM/yyyy, hh:mm a" to IST_TZ,
        "dd/MM/yyyy hh:mm a" to IST_TZ,
        "dd/MM/yyyy HH:mm:ss" to IST_TZ,
        "dd/MM/yyyy HH:mm" to IST_TZ,
        "dd-MM-yyyy, hh:mm a" to IST_TZ,
        "dd-MM-yyyy hh:mm a" to IST_TZ,
        "dd-MM-yyyy HH:mm:ss" to IST_TZ,
        "dd-MM-yyyy HH:mm" to IST_TZ
    )

    fun parseToUtcMillis(raw: String?): ParsedTimestamp? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace(Regex("\\s+at\\s+", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
        val explicitUtc = Regex("\\b(UTC|GMT|Z)$", RegexOption.IGNORE_CASE).containsMatchIn(cleaned) ||
            cleaned.endsWith("Z", ignoreCase = true) ||
            Regex("[+-]\\d{2}:?\\d{2}$").containsMatchIn(cleaned)
        val explicitIst = Regex("\\bIST$", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)

        val stripped = cleaned
            .replace(Regex("\\s*(?:IST|UTC|GMT)$", RegexOption.IGNORE_CASE), "")
            .trim()

        val tzOverride = when {
            explicitIst -> IST_TZ
            explicitUtc -> UTC_TZ
            else -> null
        }
        val tzLabel = when {
            explicitIst -> "IST (+05:30)"
            explicitUtc -> "UTC"
            else -> "IST (assumed)"
        }

        for ((pattern, defaultTz) in FORMAT_SPECS) {
            val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = if (pattern.endsWith("X")) UTC_TZ else (tzOverride ?: defaultTz)
            }
            val pos = ParsePosition(0)
            val candidate = if (pattern.endsWith("X")) cleaned else stripped
            val parsed = runCatching { sdf.parse(candidate, pos) }.getOrNull()
            if (parsed != null && pos.index == candidate.length) {
                return ParsedTimestamp(
                    epochMs = parsed.time,
                    timezoneLabel = tzLabel,
                    rawText = raw.trim()
                )
            }
        }
        return null
    }

    fun verify(
        orderCreatedAtUtcMs: Long?,
        orderExpiresAtUtcMs: Long?,
        transactionAtUtcMs: Long?,
        evidenceSubmittedAtUtcMs: Long,
        serverTimeUtcMs: Long? = null,
        transactionTimeSource: String = if (transactionAtUtcMs != null) "receipt_text" else "missing"
    ): TimestampVerificationResult {
        val referenceNow = serverTimeUtcMs ?: evidenceSubmittedAtUtcMs

        if (transactionAtUtcMs == null) {
            return TimestampVerificationResult(
                state = TimestampVerificationState.TIMESTAMP_MISSING,
                reason = "Transaction date and time were not present or readable on the receipt.",
                orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                transactionAtUtcMs = null,
                evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                serverTimeUtcMs = serverTimeUtcMs,
                transactionTimeSource = transactionTimeSource
            )
        }

        // Future timestamp beyond clock-skew tolerance
        if (transactionAtUtcMs > referenceNow + FUTURE_SKEW_TOLERANCE_MS) {
            return TimestampVerificationResult(
                state = TimestampVerificationState.FUTURE_TIMESTAMP,
                reason = "Receipt timestamp is ahead of current server time beyond clock tolerance.",
                orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                transactionAtUtcMs = transactionAtUtcMs,
                evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                serverTimeUtcMs = serverTimeUtcMs,
                transactionTimeSource = transactionTimeSource
            )
        }

        // Transaction claims to happen after evidence submission (inconsistent ordering)
        if (transactionAtUtcMs > evidenceSubmittedAtUtcMs + FUTURE_SKEW_TOLERANCE_MS) {
            return TimestampVerificationResult(
                state = TimestampVerificationState.TIMESTAMP_INCONSISTENT,
                reason = "Transaction time appears later than evidence submission time.",
                orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                transactionAtUtcMs = transactionAtUtcMs,
                evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                serverTimeUtcMs = serverTimeUtcMs,
                transactionTimeSource = transactionTimeSource
            )
        }

        // Transaction occurred before order creation (old/reused receipt)
        if (orderCreatedAtUtcMs != null && transactionAtUtcMs < orderCreatedAtUtcMs - PRE_ORDER_SKEW_TOLERANCE_MS) {
            return TimestampVerificationResult(
                state = TimestampVerificationState.OUTSIDE_ALLOWED_WINDOW,
                reason = "Receipt timestamp is earlier than payment order creation time.",
                orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                transactionAtUtcMs = transactionAtUtcMs,
                evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                serverTimeUtcMs = serverTimeUtcMs,
                transactionTimeSource = transactionTimeSource
            )
        }

        // Compare against order expiry
        if (orderExpiresAtUtcMs != null) {
            return when {
                transactionAtUtcMs <= orderExpiresAtUtcMs -> {
                    TimestampVerificationResult(
                        state = TimestampVerificationState.MATCHED,
                        reason = "Transaction occurred within the active payment order window.",
                        orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                        orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                        transactionAtUtcMs = transactionAtUtcMs,
                        evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                        serverTimeUtcMs = serverTimeUtcMs,
                        transactionTimeSource = transactionTimeSource
                    )
                }
                transactionAtUtcMs <= orderExpiresAtUtcMs + DELAYED_SETTLEMENT_GRACE_MS -> {
                    TimestampVerificationResult(
                        state = TimestampVerificationState.WITHIN_ALLOWED_WINDOW,
                        reason = "Transaction settled shortly after expiry within the allowed confirmation window.",
                        orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                        orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                        transactionAtUtcMs = transactionAtUtcMs,
                        evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                        serverTimeUtcMs = serverTimeUtcMs,
                        transactionTimeSource = transactionTimeSource
                    )
                }
                transactionAtUtcMs <= orderExpiresAtUtcMs + LATE_SUBMISSION_REVIEW_WINDOW_MS -> {
                    TimestampVerificationResult(
                        state = TimestampVerificationState.MANUAL_REVIEW,
                        reason = "Transaction completed after the standard window and requires manual verification.",
                        orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                        orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                        transactionAtUtcMs = transactionAtUtcMs,
                        evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                        serverTimeUtcMs = serverTimeUtcMs,
                        transactionTimeSource = transactionTimeSource
                    )
                }
                else -> {
                    TimestampVerificationResult(
                        state = TimestampVerificationState.OUTSIDE_ALLOWED_WINDOW,
                        reason = "Transaction timestamp falls well outside the payment order window.",
                        orderCreatedAtUtcMs = orderCreatedAtUtcMs,
                        orderExpiresAtUtcMs = orderExpiresAtUtcMs,
                        transactionAtUtcMs = transactionAtUtcMs,
                        evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
                        serverTimeUtcMs = serverTimeUtcMs,
                        transactionTimeSource = transactionTimeSource
                    )
                }
            }
        }

        return TimestampVerificationResult(
            state = TimestampVerificationState.MANUAL_REVIEW,
            reason = "Order window unavailable for automatic timestamp comparison.",
            orderCreatedAtUtcMs = orderCreatedAtUtcMs,
            orderExpiresAtUtcMs = orderExpiresAtUtcMs,
            transactionAtUtcMs = transactionAtUtcMs,
            evidenceSubmittedAtUtcMs = evidenceSubmittedAtUtcMs,
            serverTimeUtcMs = serverTimeUtcMs,
            transactionTimeSource = transactionTimeSource
        )
    }
}
