package org.heaven.messaging

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Coordinates scalable, battery-friendly background HNCM synchronization via WorkManager:
 * - Jittered periodic work (`flexInterval`) avoids thundering herds across 10,000+ installs.
 * - Unique work prevents duplicate overlapping jobs.
 * - Exponential backoff with bounded retries inside [HNCMSyncWorker].
 *
 * NOTE: Android blocks WorkManager when a user explicitly Force Stops the app.
 */
class HNCMRetryRecoveryManager(
    context: Context,
    private val configuration: HNCMConfiguration
) {
    private val workManager: WorkManager? = runCatching {
        WorkManager.getInstance(context.applicationContext)
    }.getOrNull()

    fun schedulePeriodicSync() {
        val wm = workManager ?: return
        val interval = configuration.periodicSyncIntervalMinutes.coerceAtLeast(15L)
        val flex = (interval / 3L).coerceAtLeast(5L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<HNCMSyncWorker>(
            interval, TimeUnit.MINUTES,
            flex, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_HNCM_SYNC)
            .build()

        runCatching {
            wm.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_SYNC,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }.onSuccess {
            HNCMLogger.info("workmanager_periodic_scheduled", details = "intervalMin=$interval flexMin=$flex")
        }.onFailure {
            HNCMLogger.warn("workmanager_periodic_schedule_failed", details = it::class.java.simpleName)
        }
    }

    fun enqueueImmediateSync(
        initialDelaySeconds: Long = 0L,
        trigger: HNCMSyncTrigger = HNCMSyncTrigger.WORK_MANAGER,
        replaceExisting: Boolean = false
    ) {
        val wm = workManager ?: return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val input = Data.Builder()
            .putString(KEY_TRIGGER, trigger.wireValue)
            .build()

        val request = OneTimeWorkRequestBuilder<HNCMSyncWorker>()
            .setInputData(input)
            .setConstraints(constraints)
            .setInitialDelay(initialDelaySeconds.coerceAtLeast(0L), TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag(TAG_HNCM_SYNC)
            .build()

        val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        runCatching {
            wm.enqueueUniqueWork(UNIQUE_IMMEDIATE_SYNC, policy, request)
        }.onSuccess {
            HNCMLogger.info(
                "workmanager_onetime_enqueued",
                details = "trigger=${trigger.wireValue} delaySec=$initialDelaySeconds replace=$replaceExisting"
            )
        }.onFailure {
            HNCMLogger.warn("workmanager_onetime_enqueue_failed", details = it::class.java.simpleName)
        }
    }

    fun cancelAll() {
        val wm = workManager ?: return
        runCatching {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_SYNC)
            wm.cancelUniqueWork(UNIQUE_IMMEDIATE_SYNC)
        }.onSuccess {
            HNCMLogger.info("workmanager_cancelled_all")
        }.onFailure {
            HNCMLogger.warn("workmanager_cancel_failed", details = it::class.java.simpleName)
        }
    }

    companion object {
        const val UNIQUE_PERIODIC_SYNC = "heaven_hncm_periodic_sync"
        const val UNIQUE_IMMEDIATE_SYNC = "heaven_hncm_immediate_sync"
        const val TAG_HNCM_SYNC = "heaven_hncm_sync"
        const val KEY_TRIGGER = "hncm_sync_trigger"
    }
}
