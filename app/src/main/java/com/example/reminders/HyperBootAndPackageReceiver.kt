package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.heaven.messaging.HNCM
import org.heaven.messaging.HNCMLogger
import org.heaven.messaging.HNCMSyncTrigger

/**
 * Restores scheduled local reminders after device reboot or app update, and requests
 * a best-effort HNCM background sync once the system is ready.
 *
 * Note: Android blocks this receiver if the user has explicitly force-stopped the app.
 */
class HyperBootAndPackageReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val engine = HyperAutoRemindersEngine(appContext)
                engine.recoverAfterBoot()
                if (HNCM.isInitialized()) {
                    HNCM.scheduleRecoveryWork()
                    HNCM.enqueueBackgroundSync(
                        delaySeconds = 15L,
                        trigger = HNCMSyncTrigger.BOOT_RECOVERY,
                        replaceExisting = true
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                HNCMLogger.error("boot_recovery_failed", throwable = t)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
