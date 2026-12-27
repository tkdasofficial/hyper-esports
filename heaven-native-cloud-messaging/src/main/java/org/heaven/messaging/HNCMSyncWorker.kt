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
        if (!HNCM.isInitialized()) {
            HNCMLogger.warn("workmanager_skipped_uninitialized")
            return Result.success()
        }
        val rawTrigger = inputData.getString(HNCMRetryRecoveryManager.KEY_TRIGGER)
        val trigger = HNCMSyncTrigger.entries.firstOrNull { it.wireValue == rawTrigger }
            ?: HNCMSyncTrigger.WORK_MANAGER
        val maxRetries = HNCM.maxSyncRetriesOrDefault()

        HNCMLogger.info("workmanager_started", details = "trigger=${trigger.wireValue} attempt=$runAttemptCount")
        return when (val syncResult = HNCM.syncMessages(trigger = trigger)) {
            is HNCMSyncResult.Success -> {
                HNCMLogger.info(
                    "workmanager_finished",
                    correlationId = syncResult.correlationId,
                    details = "result=success displayed=${syncResult.newlyRenderedCount} failedRender=${syncResult.failedRenderCount}"
                )
                Result.success()
            }
            is HNCMSyncResult.Failure -> {
                val workerResult = when {
                    syncResult.isUnauthorized -> Result.success() // Wait for user sign-in.
                    syncResult.isTransientNetworkError && runAttemptCount < maxRetries -> Result.retry()
                    else -> Result.failure()
                }
                HNCMLogger.warn(
                    "workmanager_finished",
                    correlationId = syncResult.correlationId,
                    details = "result=${workerResult::class.java.simpleName} unauthorized=${syncResult.isUnauthorized} transient=${syncResult.isTransientNetworkError}"
                )
                workerResult
            }
        }
    }
}
