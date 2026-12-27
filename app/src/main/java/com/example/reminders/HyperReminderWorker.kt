package com.example.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.auth.AuthResult
import com.example.data.auth.EncryptedSessionStore
import com.example.data.auth.SupabaseAuthService
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseResult
import org.heaven.messaging.HNCMConfiguration
import java.net.URLEncoder

/**
 * WorkManager worker backing Hyper Auto Reminders.
 * - For match countdown reminders: verifies Room state and posts once if AlarmManager didn't already.
 * - For withdrawal follow-ups: verifies live Supabase transaction status using the user's
 *   encrypted session; cancels silently if completed/rejected, or posts one gentle follow-up if still pending.
 */
class HyperReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val reminderId = inputData.getString(ReminderScheduler.KEY_REMINDER_ID)
            ?.takeIf { it.isNotBlank() } ?: return Result.success()

        val dao = ReminderDatabase.getInstance(applicationContext).reminderDao()
        val reminder = dao.getById(reminderId) ?: return Result.success()
        if (reminder.state != ReminderState.SCHEDULED) return Result.success()

        val now = System.currentTimeMillis()
        if (reminder.eventType == ReminderEventType.WITHDRAWAL_FOLLOWUP) {
            return handleWithdrawalFollowUp(dao, reminder, now)
        }

        // Match reminder safety path
        if (now - reminder.scheduledAtEpochMillis > HyperReminderReceiver.MAX_OVERDUE_FIRE_MS) {
            dao.updateState(reminderId, ReminderState.EXPIRED, now)
            return Result.success()
        }

        ReminderNotificationPoster.post(
            context = applicationContext,
            reminderId = reminder.reminderId,
            channelId = reminder.channelId,
            title = reminder.title,
            description = reminder.description,
            deepLinkUri = reminder.deepLinkUri
        )
        dao.updateState(reminderId, ReminderState.TRIGGERED, now)
        return Result.success()
    }

    private suspend fun handleWithdrawalFollowUp(
        dao: ReminderDao,
        reminder: ReminderEntity,
        now: Long
    ): Result {
        val statusResult = fetchRemoteWithdrawalStatus(reminder.relatedEntityId)
        if (statusResult is RemoteTxLookup.TransientError && runAttemptCount < 2) {
            return Result.retry()
        }

        when (statusResult) {
            is RemoteTxLookup.Resolved -> {
                val normalized = statusResult.status.lowercase()
                when (normalized) {
                    "completed", "success", "paid", "approved" -> {
                        dao.updateStateAndStatus(reminder.reminderId, ReminderState.CANCELLED, "SUCCESS", now)
                        val walletAlertId = HyperAutoRemindersEngine.walletStatusReminderId(
                            reminder.relatedEntityId,
                            "SUCCESS"
                        )
                        if (dao.getById(walletAlertId) == null) {
                            val title = "Withdrawal Completed"
                            val desc = "Your withdrawal request ${reminder.relatedEntityId} has been processed."
                            dao.upsert(
                                ReminderEntity(
                                    reminderId = walletAlertId,
                                    eventType = ReminderEventType.WALLET_UPDATE,
                                    relatedEntityId = reminder.relatedEntityId,
                                    scheduledAtEpochMillis = now,
                                    state = ReminderState.TRIGGERED,
                                    title = title,
                                    description = desc,
                                    channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                                    deepLinkUri = "com.heaven.hyperesports://notifications",
                                    lastKnownStatus = "SUCCESS",
                                    createdAtEpochMillis = now,
                                    updatedAtEpochMillis = now
                                )
                            )
                            ReminderNotificationPoster.post(
                                context = applicationContext,
                                reminderId = walletAlertId,
                                channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                                title = title,
                                description = desc,
                                deepLinkUri = "com.heaven.hyperesports://notifications"
                            )
                        }
                        return Result.success()
                    }
                    "failed", "rejected", "cancelled", "canceled" -> {
                        dao.updateStateAndStatus(reminder.reminderId, ReminderState.CANCELLED, "FAILED", now)
                        val walletAlertId = HyperAutoRemindersEngine.walletStatusReminderId(
                            reminder.relatedEntityId,
                            "FAILED"
                        )
                        if (dao.getById(walletAlertId) == null) {
                            val title = "Withdrawal Update"
                            val desc = "Your withdrawal request ${reminder.relatedEntityId} could not be completed. Check your wallet for details."
                            dao.upsert(
                                ReminderEntity(
                                    reminderId = walletAlertId,
                                    eventType = ReminderEventType.WALLET_UPDATE,
                                    relatedEntityId = reminder.relatedEntityId,
                                    scheduledAtEpochMillis = now,
                                    state = ReminderState.TRIGGERED,
                                    title = title,
                                    description = desc,
                                    channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                                    deepLinkUri = "com.heaven.hyperesports://notifications",
                                    lastKnownStatus = "FAILED",
                                    createdAtEpochMillis = now,
                                    updatedAtEpochMillis = now
                                )
                            )
                            ReminderNotificationPoster.post(
                                context = applicationContext,
                                reminderId = walletAlertId,
                                channelId = HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES,
                                title = title,
                                description = desc,
                                deepLinkUri = "com.heaven.hyperesports://notifications"
                            )
                        }
                        return Result.success()
                    }
                }
            }
            RemoteTxLookup.NotSignedIn -> {
                dao.updateState(reminder.reminderId, ReminderState.CANCELLED, now)
                return Result.success()
            }
            RemoteTxLookup.NotFound,
            RemoteTxLookup.TransientError -> Unit
        }

        // Still pending (or offline after retries): notify once and mark TRIGGERED so it does not spam
        ReminderNotificationPoster.post(
            context = applicationContext,
            reminderId = reminder.reminderId,
            channelId = reminder.channelId,
            title = reminder.title,
            description = reminder.description,
            deepLinkUri = reminder.deepLinkUri
        )
        dao.updateStateAndStatus(reminder.reminderId, ReminderState.TRIGGERED, "PENDING", now)
        return Result.success()
    }

    private suspend fun fetchRemoteWithdrawalStatus(referenceOrId: String): RemoteTxLookup {
        val store = EncryptedSessionStore(applicationContext)
        val session = store.load() ?: return RemoteTxLookup.NotSignedIn
        val authService = SupabaseAuthService()
        val token = if (session.isExpired(System.currentTimeMillis() / 1000L)) {
            when (val refreshed = authService.refreshSession(session.refreshToken)) {
                is AuthResult.Success -> {
                    store.save(refreshed.data)
                    refreshed.data.accessToken
                }
                is AuthResult.Failure -> return RemoteTxLookup.TransientError
            }
        } else {
            session.accessToken
        }

        val rest = SupabaseRestClient(tokenProvider = { token })
        val encodedRef = URLEncoder.encode(referenceOrId, "UTF-8")
        val query = "transactions?select=id,status,reference_id&or=(id.eq.$encodedRef,reference_id.eq.$encodedRef)&limit=1"
        return when (val res = rest.getArray(query)) {
            is SupabaseResult.Success -> {
                if (res.data.length() == 0) {
                    RemoteTxLookup.NotFound
                } else {
                    val status = res.data.getJSONObject(0).optString("status", "")
                    if (status.isBlank()) RemoteTxLookup.NotFound else RemoteTxLookup.Resolved(status)
                }
            }
            is SupabaseResult.Failure -> {
                if (res.isUnauthorized) RemoteTxLookup.NotSignedIn else RemoteTxLookup.TransientError
            }
        }
    }

    private sealed interface RemoteTxLookup {
        data class Resolved(val status: String) : RemoteTxLookup
        data object NotFound : RemoteTxLookup
        data object NotSignedIn : RemoteTxLookup
        data object TransientError : RemoteTxLookup
    }
}
