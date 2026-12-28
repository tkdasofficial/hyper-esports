package com.example.data.payment

import android.app.Activity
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

sealed interface UpiLaunchResult {
    data class Launched(val targetPackage: String?) : UpiLaunchResult
    data object InvalidUri : UpiLaunchResult
    data class AppNotInstalled(val packageName: String) : UpiLaunchResult
    data class CannotHandleRequest(val message: String) : UpiLaunchResult
    data class LaunchFailed(val message: String) : UpiLaunchResult
}

/**
 * Discovers genuinely installed UPI payment applications using PackageManager and launches
 * standard fire-and-forget `ACTION_VIEW` intents.
 *
 * Critical guarantees:
 * - Strictly uses official app icons returned by `PackageManager.getApplicationIcon(...)`.
 * - Uses `startActivity(...)` (NEVER `startActivityForResult`) so external UPI apps do NOT
 *   auto-return, close the payment screen, submit evidence, or credit wallets.
 * - Verifies `resolveActivity(...)` against the actual `upi://pay` URI before launching.
 * - Avoids `FLAG_ACTIVITY_NEW_TASK` when launching from an Activity context.
 */
object UpiAppDetector {

    private data class CanonicalUpiApp(
        val key: String,
        val displayLabel: String,
        val packageName: String
    )

    // Exact horizontal order: BHIM, Google Pay, PhonePe, Paytm, More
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

        // Also check canonical primary packages directly in case `<queries>` returns them individually.
        PRIMARY_ORDER.forEach { canonical ->
            if (canonical.packageName !in allAppsByPkg) {
                val canHandle = runCatching {
                    val pkgProbe = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")).setPackage(canonical.packageName)
                    resolveHandler(pm, pkgProbe) != null
                }.getOrDefault(false)
                if (canHandle) {
                    loadAppInfo(pm, canonical.packageName)?.let { info ->
                        allAppsByPkg[canonical.packageName] = info
                    }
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

    fun launchUpiPayDetailed(
        context: Context,
        upiUri: String,
        targetPackage: String?
    ): UpiLaunchResult {
        if (!UpiUriBuilder.isValidPayUri(upiUri)) {
            return UpiLaunchResult.InvalidUri
        }
        val pm = context.packageManager
        val parsedUri = runCatching { Uri.parse(upiUri) }.getOrNull()
            ?: return UpiLaunchResult.InvalidUri

        val intent = Intent(Intent.ACTION_VIEW, parsedUri).apply {
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        if (!targetPackage.isNullOrBlank()) {
            if (loadAppInfo(pm, targetPackage) == null) {
                return UpiLaunchResult.AppNotInstalled(targetPackage)
            }
            if (resolveHandler(pm, intent) == null) {
                return UpiLaunchResult.CannotHandleRequest("This UPI app cannot handle direct payment links on this device. Scan or save the QR code instead.")
            }
        } else {
            val handlers = queryHandlers(pm, intent)
            if (handlers.isEmpty()) {
                return UpiLaunchResult.CannotHandleRequest("No UPI app is installed on this device. Download the QR code to pay from another device.")
            }
        }

        val finalIntent = if (targetPackage.isNullOrBlank()) {
            Intent.createChooser(intent, "Pay with UPI").apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        } else {
            intent
        }

        return runCatching {
            context.startActivity(finalIntent)
            UpiLaunchResult.Launched(targetPackage)
        }.getOrElse { err ->
            UpiLaunchResult.LaunchFailed(err.message ?: "Unable to open the selected UPI app.")
        }
    }

    fun launchUpiPay(context: Context, upiUri: String, targetPackage: String?): Boolean =
        launchUpiPayDetailed(context, upiUri, targetPackage) is UpiLaunchResult.Launched

    /** Launches an installed UPI app directly so the user can locate & share their receipt. */
    fun launchAppHome(context: Context, packageName: String): Boolean {
        return runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            if (context !is Activity) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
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
    private fun resolveHandler(pm: PackageManager, intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.resolveActivity(intent, 0)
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
