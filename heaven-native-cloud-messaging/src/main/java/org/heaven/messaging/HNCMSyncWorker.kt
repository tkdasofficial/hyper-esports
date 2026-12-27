package org.heaven.messaging

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Best-effort WorkManager worker executing a single incremental HNCM sync pass.
 * Enforces bounded retries so transient outages never loop indefinitely.
 */
class HNCMSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!HNCM.isInitialized()) return Result.success()
        val maxRetries = HNCM.maxSyncRetriesOrDefault()
        return when (val syncResult = HNCM.syncMessages()) {
            is HNCMSyncResult.Success -> Result.success()
            is HNCMSyncResult.Failure -> {
                when {
                    syncResult.isUnauthorized -> Result.success() // Wait for user sign-in.
                    syncResult.isTransientNetworkError && runAttemptCount < maxRetries -> Result.retry()
                    else -> Result.failure()
                }
            }
        }
    }
}
