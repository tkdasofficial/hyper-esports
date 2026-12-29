package com.example.data.dsu

/**
 * Dedicated Timer Manager (Supplementary PRD §6).
 *
 * CRITICAL PAYMENT TIMER INVARIANT (§6.3):
 * Hiding `payment_order_expiry` ONLY hides the visual countdown.
 * Client configuration can NEVER pause, extend, disable verification, alter wallet
 * settlement, or reactivate an expired payment order.
 */
object DsuTimerManager {

    const val TIMER_PAYMENT_ORDER_EXPIRY = "payment_order_expiry"
    const val TIMER_OTP_RESEND_COOLDOWN = "otp_resend_cooldown"
    const val TIMER_MATCH_START_COUNTDOWN = "match_start_countdown"
    const val TIMER_DUO_PARTNER_INVITATION = "duo_partner_invitation_expiry"

    fun resolveTimer(
        timerId: String,
        remoteTimers: Map<String, DsuTimerConfig>,
        context: DsuEvalContext
    ): DsuTimerResolution {
        val spec = DsuElementRegistry.timerSpec(timerId)
        val remote = remoteTimers[timerId]

        if (spec == null) {
            return DsuTimerResolution(
                timerId = timerId,
                isVisible = true,
                effectiveDurationSeconds = 0,
                displayFormat = DsuTimerFormat.MM_SS,
                warningEnabled = false,
                warningThresholdSeconds = 0,
                warningMessage = "",
                expiryMessage = "",
                isServerAuthoritative = true,
                canClientPauseOrExtend = false
            )
        }

        val isServerAuth = spec.backendExpiryAuthority == DsuTimerAuthority.SERVER_AUTHORITATIVE
        val baseVisible = when (remote?.visibility) {
            DsuVisibilityMode.HIDDEN -> false
            DsuVisibilityMode.CONDITIONAL -> {
                val cond = remote.visibilityConditions
                if (cond != null && DsuConditionEvaluator.isValidGroup(cond)) {
                    runCatching { DsuConditionEvaluator.evaluateGroup(cond, context) }
                        .getOrDefault(remote.fallbackVisible)
                } else {
                    remote.fallbackVisible
                }
            }
            DsuVisibilityMode.VISIBLE, null -> true
        }

        // Strict duration guard: server-authoritative timers ignore any remote duration override
        val effectiveDuration = if (spec.allowDurationOverride && !isServerAuth && remote != null) {
            remote.durationSeconds.coerceIn(spec.minDurationSeconds, spec.maxDurationSeconds)
        } else {
            spec.defaultDurationSeconds
        }

        val warningThreshold = (remote?.warningThresholdSeconds ?: spec.defaultWarningThresholdSeconds)
            .coerceAtLeast(0)

        return DsuTimerResolution(
            timerId = spec.timerId,
            isVisible = baseVisible,
            effectiveDurationSeconds = effectiveDuration,
            displayFormat = remote?.displayFormat ?: spec.defaultDisplayFormat,
            warningEnabled = remote?.warningEnabled ?: true,
            warningThresholdSeconds = warningThreshold,
            warningMessage = remote?.warningMessage.orEmpty(),
            expiryMessage = remote?.expiryMessage.orEmpty(),
            isServerAuthoritative = isServerAuth,
            canClientPauseOrExtend = false
        )
    }

    /**
     * Formats remaining seconds according to the configured display format.
     */
    fun formatRemaining(remainingSeconds: Long, format: DsuTimerFormat): String {
        val safe = remainingSeconds.coerceAtLeast(0L)
        return when (format) {
            DsuTimerFormat.SECONDS -> "${safe}s"
            DsuTimerFormat.MM_SS -> {
                val mins = safe / 60L
                val secs = safe % 60L
                String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
            }
            DsuTimerFormat.HH_MM_SS -> {
                val hrs = safe / 3600L
                val mins = (safe % 3600L) / 60L
                val secs = safe % 60L
                String.format(java.util.Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
            }
            DsuTimerFormat.COMPACT -> {
                val hrs = safe / 3600L
                val mins = (safe % 3600L) / 60L
                val secs = safe % 60L
                when {
                    hrs > 0L -> "${hrs}h ${mins}m"
                    mins > 0L -> "${mins}m ${secs}s"
                    else -> "${secs}s"
                }
            }
        }
    }
}
