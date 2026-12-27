package com.example.reminders

import android.content.Context
import com.example.data.model.RegistrationStatus
import com.example.data.model.Tournament
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.data.model.Transaction
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.heaven.messaging.HNCMConfiguration

/**
 * Event-driven local reminder engine ("Hyper Auto Reminders").
 *
 * Operates completely independently of cloud messaging:
 * - Persists reminder state locally in Room (`local_reminders`).
 * - Schedules exact/inexact alarms + WorkManager fallbacks via [ReminderScheduler].
 * - Deduplicates alerts using deterministic reminder IDs.
 * - Cancels or reschedules pending reminders automatically when tournament times,
 *   registration status, withdrawal status, or user notification preferences change.
 */
class HyperAutoRemindersEngine(
    context: Context,
    private val dao: ReminderDao = ReminderDatabase.getInstance(context).reminderDao(),
    private val scheduler: ReminderScheduler = ReminderScheduler(context),
    private val notifier: (ReminderEntity) -> Boolean = { entity ->
        ReminderNotificationPoster.post(
            context = context,
            reminderId = entity.reminderId,
            channelId = entity.channelId,
            title = entity.title,
            description = entity.description,
            deepLinkUri = entity.deepLinkUri
        )
    },
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val appContext = context.applicationContext
    private val syncMutex = Mutex()
    private val txPrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun syncTournamentReminders(
        tournaments: List<Tournament>,
        registrations: List<TournamentRegistration>,
        matchRemindersEnabled: Boolean
    ) = syncMutex.withLock {
        val now = nowProvider()
        val existingMatchReminders = dao.getByEventTypes(
            listOf(ReminderEventType.TOURNAMENT_JOIN_30M, ReminderEventType.TOURNAMENT_JOIN_10M)
        )

        if (!matchRemindersEnabled) {
            for (rem in existingMatchReminders) {
                if (rem.state == ReminderState.SCHEDULED) {
                    scheduler.cancel(rem.reminderId)
                    dao.updateState(rem.reminderId, ReminderState.CANCELLED, now)
                }
            }
            return@withLock
        }

        val activeRegistrations = registrations.filter { reg ->
            reg.status == RegistrationStatus.CONFIRMED || reg.status == RegistrationStatus.CHECKED_IN
        }.associateBy { it.tournamentId }

        val tournamentMap = tournaments.associateBy { it.id }
        val desiredIds = mutableSetOf<String>()

        for ((tournamentId, _) in activeRegistrations) {
            val tournament = tournamentMap[tournamentId] ?: continue
            if (tournament.status != TournamentStatus.UPCOMING) continue
            val startsAt = tournament.startsAtEpochMillis ?: continue
            if (startsAt <= now) continue

            val offsets = listOf(
                Triple(
                    ReminderEventType.TOURNAMENT_JOIN_30M,
                    30L * 60L * 1000L,
                    "Match starts in 30 minutes"
                ),
                Triple(
                    ReminderEventType.TOURNAMENT_JOIN_10M,
                    10L * 60L * 1000L,
                    "Match starts in 10 minutes"
                )
            )

            for ((eventType, offsetMs, leadText) in offsets) {
                val triggerAt = startsAt - offsetMs
                if (triggerAt <= now) continue

                val remId = tournamentReminderId(tournament.id, eventType)
                desiredIds.add(remId)
                val existing = existingMatchReminders.firstOrNull { it.reminderId == remId }

                // Skip if already scheduled for the exact same time, or already triggered for the same start time
                if (existing != null &&
                    existing.scheduledAtEpochMillis == triggerAt &&
                    (existing.state == ReminderState.SCHEDULED || existing.state == ReminderState.TRIGGERED)
                ) {
                    continue
                }

                // Start time changed or newly joined -> cancel stale schedule & upsert fresh reminder
                if (existing != null && existing.state == ReminderState.SCHEDULED) {
                    scheduler.cancel(remId)
                }

                val entity = ReminderEntity(
                    reminderId = remId,
                    eventType = eventType,
                    relatedEntityId = tournament.id,
                    scheduledAtEpochMillis = triggerAt,
                    state = ReminderState.SCHEDULED,
                    title = tournament.title,
                    description = "$leadText. Open the app to check room details and slot info.",
                    channelId = HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS,
                    deepLinkUri = "com.heaven.hyperesports://tournament/${tournament.id}",
                    lastKnownStatus = tournament.status.name,
                    createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
                    updatedAtEpochMillis = now
                )
                dao.upsert(entity)
                scheduler.schedule(entity, now)
            }
        }

        // Cancel any previously scheduled match reminders that are no longer valid
        // (cancelled/completed/live tournament, rescheduled past now, or unregistered)
        for (rem in existingMatchReminders) {
            if (rem.state == ReminderState.SCHEDULED && rem.reminderId !in desiredIds) {
                scheduler.cancel(rem.reminderId)
                dao.updateState(rem.reminderId, ReminderState.CANCELLED, now)
            }
        }
    }

    suspend fun onWithdrawalSubmitted(
        referenceOrTxId: String,
        amount: Int,
        walletAlertsEnabled: Boolean,
        followUpDelayMs: Long = WITHDRAWAL_FOLLOWUP_DELAY_MS
    ) = syncMutex.withLock {
        if (!walletAlertsEnabled) return@withLock
        val cleanId = referenceOrTxId.trim()
        if (cleanId.isBlank()) return@withLock

        val now = nowProvider()
        val remId = withdrawalFollowUpReminderId(cleanId)
        val existing = dao.getById(remId)
        if (existing != null &&
            (existing.state == ReminderState.SCHEDULED || existing.state == ReminderState.TRIGGERED)
        ) {
            return@withLock
        }

        val entity = ReminderEntity(
            reminderId = remId,
            eventType = ReminderEventType.WITHDRAWAL_FOLLOWUP,
            relatedEntityId = cleanId,
            scheduledAtEpochMillis = now + followUpDelayMs,
            state = ReminderState.SCHEDULED,
            title = "Withdrawal Still Pending",
            description = "Your withdrawal request for ₹$amount is still under review. Check Wallet for updates.",
            channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
            deepLinkUri = "com.heaven.hyperesports://notifications",
            lastKnownStatus = TransactionStatus.PENDING.name,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now
        )
        dao.upsert(entity)
        scheduler.schedule(entity, now)
    }

    suspend fun syncTransactionReminders(
        transactions: List<Transaction>,
        walletAlertsEnabled: Boolean
    ) = syncMutex.withLock {
        val now = nowProvider()
        val baselineInitialized = txPrefs.getBoolean(KEY_TX_BASELINE_DONE, false)
        val seenWithdrawals = dao.getByEventTypes(listOf(ReminderEventType.WITHDRAWAL_FOLLOWUP))
            .associateBy { it.relatedEntityId }

        for (tx in transactions) {
            val entityKey = tx.referenceId.ifBlank { tx.id }

            if (tx.type == TransactionType.WITHDRAWAL) {
                val followUp = seenWithdrawals[entityKey] ?: dao.getById(withdrawalFollowUpReminderId(tx.id))
                when (tx.status) {
                    TransactionStatus.PENDING -> {
                        // Only schedule if we don't already have a follow-up for this withdrawal
                        if (walletAlertsEnabled && followUp == null) {
                            val remId = withdrawalFollowUpReminderId(entityKey)
                            val entity = ReminderEntity(
                                reminderId = remId,
                                eventType = ReminderEventType.WITHDRAWAL_FOLLOWUP,
                                relatedEntityId = entityKey,
                                scheduledAtEpochMillis = now + WITHDRAWAL_FOLLOWUP_DELAY_MS,
                                state = ReminderState.SCHEDULED,
                                title = "Withdrawal Still Pending",
                                description = "Your withdrawal request for ₹${tx.amount} is still under review. Check Wallet for updates.",
                                channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                                deepLinkUri = "com.heaven.hyperesports://notifications",
                                lastKnownStatus = TransactionStatus.PENDING.name,
                                createdAtEpochMillis = now,
                                updatedAtEpochMillis = now
                            )
                            dao.upsert(entity)
                            scheduler.schedule(entity, now)
                        }
                    }
                    TransactionStatus.SUCCESS, TransactionStatus.FAILED -> {
                        // Cancel pending follow-up immediately when withdrawal resolves
                        if (followUp != null && followUp.state == ReminderState.SCHEDULED) {
                            scheduler.cancel(followUp.reminderId)
                            dao.updateStateAndStatus(followUp.reminderId, ReminderState.CANCELLED, tx.status.name, now)
                        }
                        val statusAlertId = walletStatusReminderId(entityKey, tx.status.name)
                        if (dao.getById(statusAlertId) == null) {
                            val title = if (tx.status == TransactionStatus.SUCCESS) {
                                "Withdrawal Completed"
                            } else {
                                "Withdrawal Update"
                            }
                            val desc = if (tx.status == TransactionStatus.SUCCESS) {
                                "Your withdrawal of ₹${tx.amount} has been completed."
                            } else {
                                "Your withdrawal of ₹${tx.amount} was declined or cancelled. Check Wallet for details."
                            }
                            val record = ReminderEntity(
                                reminderId = statusAlertId,
                                eventType = ReminderEventType.WALLET_UPDATE,
                                relatedEntityId = entityKey,
                                scheduledAtEpochMillis = now,
                                state = ReminderState.TRIGGERED,
                                title = title,
                                description = desc,
                                channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                                deepLinkUri = "com.heaven.hyperesports://notifications",
                                lastKnownStatus = tx.status.name,
                                createdAtEpochMillis = now,
                                updatedAtEpochMillis = now
                            )
                            dao.upsert(record)
                            if (baselineInitialized && walletAlertsEnabled) {
                                notifier(record)
                            }
                        }
                    }
                }
            } else if (tx.type == TransactionType.DEPOSIT ||
                tx.type == TransactionType.WINNINGS ||
                tx.type == TransactionType.REFUND
            ) {
                if (tx.status == TransactionStatus.SUCCESS) {
                    val statusAlertId = walletStatusReminderId(entityKey, "${tx.type.name}_${tx.status.name}")
                    if (dao.getById(statusAlertId) == null) {
                        val title = when (tx.type) {
                            TransactionType.DEPOSIT -> "Deposit Credited"
                            TransactionType.WINNINGS -> "Winnings Credited"
                            else -> "Refund Processed"
                        }
                        val desc = "₹${tx.amount} has been credited to your Hyper eSports wallet."
                        val record = ReminderEntity(
                            reminderId = statusAlertId,
                            eventType = ReminderEventType.WALLET_UPDATE,
                            relatedEntityId = entityKey,
                            scheduledAtEpochMillis = now,
                            state = ReminderState.TRIGGERED,
                            title = title,
                            description = desc,
                            channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                            deepLinkUri = "com.heaven.hyperesports://notifications",
                            lastKnownStatus = tx.status.name,
                            createdAtEpochMillis = now,
                            updatedAtEpochMillis = now
                        )
                        dao.upsert(record)
                        if (baselineInitialized && walletAlertsEnabled) {
                            notifier(record)
                        }
                    }
                }
            }
        }

        if (!baselineInitialized) {
            txPrefs.edit().putBoolean(KEY_TX_BASELINE_DONE, true).apply()
        }
    }

    suspend fun recoverAfterBoot() = syncMutex.withLock {
        val now = nowProvider()
        val scheduled = dao.getByState(ReminderState.SCHEDULED)
        for (rem in scheduled) {
            when {
                rem.scheduledAtEpochMillis > now -> {
                    scheduler.schedule(rem, now)
                }
                now - rem.scheduledAtEpochMillis <= HyperReminderReceiver.MAX_OVERDUE_FIRE_MS -> {
                    notifier(rem)
                    dao.updateState(rem.reminderId, ReminderState.TRIGGERED, now)
                }
                else -> {
                    dao.updateState(rem.reminderId, ReminderState.EXPIRED, now)
                }
            }
        }
    }

    suspend fun onLogout() = syncMutex.withLock {
        val allScheduled = dao.getByState(ReminderState.SCHEDULED)
        for (rem in allScheduled) {
            scheduler.cancel(rem.reminderId)
        }
        scheduler.cancelAll()
        dao.clearAll()
        txPrefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "hyper_auto_reminders_state"
        private const val KEY_TX_BASELINE_DONE = "tx_baseline_done"
        const val WITHDRAWAL_FOLLOWUP_DELAY_MS = 2L * 60L * 60L * 1000L

        fun tournamentReminderId(tournamentId: String, eventType: String): String =
            "tour_${tournamentId}_$eventType"

        fun withdrawalFollowUpReminderId(referenceOrTxId: String): String =
            "wd_followup_$referenceOrTxId"

        fun walletStatusReminderId(referenceOrTxId: String, statusTag: String): String =
            "wallet_${referenceOrTxId}_$statusTag"
    }
}
