package com.example.data.payment.hspvrs

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * Safe helper for optional Android Usage Access (`PACKAGE_USAGE_STATS`).
 *
 * Usage Access is strictly used as a supporting signal during protected Wallet financial flows
 * and receipt-sharing checks — never for background tracking, screen reading, or as sole proof
 * of payment. Non-financial sections (Home, Tournaments, Matches, Leaderboard) remain usable
 * without Usage Access.
 */
object UsageAccessHelper {

    fun isUsageAccessGranted(context: Context): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    fun openUsageAccessSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Queries the most recent foreground app immediately before Hyper eSports within
     * [lookbackMs]. Returns null if Usage Access is not granted or unavailable.
     *
     * IMPORTANT: Treat the returned package strictly as a supporting signal, never as proof of
     * receipt authenticity or settlement.
     */
    fun detectRecentForegroundAppBeforeSelf(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        lookbackMs: Long = 120_000L
    ): String? {
        if (!isUsageAccessGranted(context)) return null
        return runCatching {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return null
            val events = usm.queryEvents((nowMs - lookbackMs).coerceAtLeast(0L), nowMs)
                ?: return null
            val event = UsageEvents.Event()
            var lastExternalPkg: String? = null
            val ownPkg = context.packageName
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForeground) {
                    val pkg = event.packageName
                    if (!pkg.isNullOrBlank() && pkg != ownPkg && pkg != "android" && !pkg.contains("launcher", ignoreCase = true)) {
                        lastExternalPkg = pkg
                    }
                }
            }
            lastExternalPkg
        }.getOrNull()
    }
}
