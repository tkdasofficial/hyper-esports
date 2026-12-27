package org.heaven.messaging

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Coordinates best-effort background HNCM synchronization via Android WorkManager:
 * - Unique work prevents duplicate concurrent sync jobs.
 * - NetworkType.CONNECTED constraint conserves battery offline.
 * - Exponential backoff with bounded retries inside [HNCMSyncWorker].
 *
 * NOTE: WorkManager cannot wake a force-stopped Android app. Delivery resumes once
 * the user launches the app or the OS permits background execution.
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
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<HNCMSyncWorker>(
            configuration.periodicSyncIntervalMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_HNCM_SYNC)
            .build()

        wm.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_SYNC,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun enqueueImmediateSync(initialDelaySeconds: Long = 0L) {
        val wm = workManager ?: return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<HNCMSyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(initialDelaySeconds.coerceAtLeast(0L), TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag(TAG_HNCM_SYNC)
            .build()

        wm.enqueueUniqueWork(
            UNIQUE_IMMEDIATE_SYNC,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelAll() {
        val wm = workManager ?: return
        wm.cancelUniqueWork(UNIQUE_PERIODIC_SYNC)
        wm.cancelUniqueWork(UNIQUE_IMMEDIATE_SYNC)
    }

    companion object {
        const val UNIQUE_PERIODIC_SYNC = "heaven_hncm_periodic_sync"
        const val UNIQUE_IMMEDIATE_SYNC = "heaven_hncm_immediate_sync"
        const val TAG_HNCM_SYNC = "heaven_hncm_sync"
    }
}
