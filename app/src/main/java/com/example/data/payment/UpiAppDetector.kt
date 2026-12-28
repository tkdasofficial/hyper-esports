package com.example.data.payment

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build

data class InstalledUpiApp(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val isInstalled: Boolean
)

data class UpiAppSlot(
    val key: String,
    val label: String,
    val packageName: String?,
    val icon: Drawable?,
    val isInstalled: Boolean,
    val isMoreOverflow: Boolean = false
)

data class UpiAppDiscoveryResult(
    val primaryRow: List<UpiAppSlot>,
    val otherInstalledApps: List<InstalledUpiApp>,
    val allInstalledApps: List<InstalledUpiApp>
)

/**
 * Discovers genuinely installed UPI payment applications using PackageManager.
 *
 * Strictly uses official app icons returned by `PackageManager.getApplicationIcon(...)`.
 * Never substitutes fake, placeholder, or AI-generated brand logos.
 */
object UpiAppDetector {

    private data class CanonicalUpiApp(
        val key: String,
        val displayLabel: String,
        val packageName: String
    )

    // Exact requested horizontal order: BHIM, Google Pay, PhonePe, Paytm, More
    private val PRIMARY_ORDER = listOf(
        CanonicalUpiApp("bhim", "BHIM", "in.org.npci.upiapp"),
        CanonicalUpiApp("gpay", "Google Pay", "com.google.android.apps.nbu.paisa.user"),
        CanonicalUpiApp("phonepe", "PhonePe", "com.phonepe.app"),
        CanonicalUpiApp("paytm", "Paytm", "net.one97.paytm")
    )

    fun discover(context: Context): UpiAppDiscoveryResult {
        val pm = context.packageManager
        val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        val resolvedPackages = queryHandlers(pm, probeIntent)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()

        val primaryPackages = PRIMARY_ORDER.map { it.packageName }.toSet()

        val allAppsByPkg = linkedMapOf<String, InstalledUpiApp>()
        resolvedPackages.forEach { pkg ->
            val info = loadAppInfo(pm, pkg)
            if (info != null) {
                allAppsByPkg[pkg] = info
            }
        }

        // Also probe canonical primary packages directly in case `<queries>` returns them individually.
        PRIMARY_ORDER.forEach { canonical ->
            if (canonical.packageName !in allAppsByPkg) {
                loadAppInfo(pm, canonical.packageName)?.let { info ->
                    allAppsByPkg[canonical.packageName] = info
                }
            }
        }

        val primarySlots = buildList {
            PRIMARY_ORDER.forEach { canonical ->
                val installed = allAppsByPkg[canonical.packageName]
                add(
                    UpiAppSlot(
                        key = canonical.key,
                        label = canonical.displayLabel,
                        packageName = canonical.packageName,
                        icon = installed?.icon,
                        isInstalled = installed != null,
                        isMoreOverflow = false
                    )
                )
            }
            add(
                UpiAppSlot(
                    key = "more",
                    label = "More",
                    packageName = null,
                    icon = null,
                    isInstalled = true,
                    isMoreOverflow = true
                )
            )
        }

        val otherApps = allAppsByPkg.values
            .filter { it.packageName !in primaryPackages }
            .sortedBy { it.label.lowercase() }

        val allSorted = allAppsByPkg.values.sortedBy { it.label.lowercase() }

        return UpiAppDiscoveryResult(
            primaryRow = primarySlots,
            otherInstalledApps = otherApps,
            allInstalledApps = allSorted
        )
    }

    fun launchUpiPay(context: Context, upiUri: String, targetPackage: String?): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(upiUri)).apply {
                if (!targetPackage.isNullOrBlank()) {
                    setPackage(targetPackage)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val finalIntent = if (targetPackage.isNullOrBlank()) {
                Intent.createChooser(intent, "Pay with UPI").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                intent
            }
            context.startActivity(finalIntent)
            true
        }.getOrDefault(false)
    }

    /** Launches an installed UPI app directly so the user can locate & share their receipt. */
    fun launchAppHome(context: Context, packageName: String): Boolean {
        return runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun queryHandlers(pm: PackageManager, intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.queryIntentActivities(intent, 0)
        }

    @Suppress("DEPRECATION")
    private fun loadAppInfo(pm: PackageManager, packageName: String): InstalledUpiApp? {
        return runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                pm.getApplicationInfo(packageName, 0)
            }
            val label = pm.getApplicationLabel(appInfo).toString().ifBlank { packageName }
            val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
            InstalledUpiApp(
                packageName = packageName,
                label = label,
                icon = icon,
                isInstalled = true
            )
        }.getOrNull()
    }
}
