package com.example.data.payment.hspvrs

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import java.security.MessageDigest
import java.util.Locale

/**
 * Verifies the origin app of an incoming payment receipt Share Intent against the
 * backend-driven authorized payment app registry.
 *
 * Security rules:
 * - Never trusts app display name alone.
 * - Prefers Activity referrer (`referrer` URI host) and calling package; uses UsageStats only
 *   as a supporting signal when referrer is absent (e.g., Android Sharesheet chooser).
 * - Checks APK signing certificate SHA-256 when pinned in the backend registry.
 * - Produces explicit states including SOURCE_NOT_DETECTABLE and SOURCE_VERIFICATION_FAILED
 *   rather than silently assuming authenticity.
 */
object PaymentSourceDetector {

    val DEFAULT_FALLBACK_REGISTRY: List<AuthorizedPaymentApp> = listOf(
        AuthorizedPaymentApp("in.org.npci.upiapp", "bhim", "BHIM", registryVersion = 2),
        AuthorizedPaymentApp("com.google.android.apps.nbu.paisa.user", "gpay", "Google Pay", registryVersion = 2),
        AuthorizedPaymentApp("com.phonepe.app", "phonepe", "PhonePe", registryVersion = 2),
        AuthorizedPaymentApp("net.one97.paytm", "paytm", "Paytm", registryVersion = 2),
        AuthorizedPaymentApp("com.myairtelapp", "airtel_payments", "Airtel Thanks / Payments", trustTier = "secondary", registryVersion = 2),
        AuthorizedPaymentApp("com.jio.myjio", "jiopay", "MyJio / JioPay", trustTier = "secondary", registryVersion = 2)
    )

    fun extractReferrerPackage(referrer: Uri?): String? {
        if (referrer == null) return null
        return when (referrer.scheme?.lowercase(Locale.US)) {
            "android-app" -> referrer.host?.trim()?.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    fun detectSource(
        context: Context,
        referrerUri: Uri?,
        registry: List<AuthorizedPaymentApp> = DEFAULT_FALLBACK_REGISTRY,
        expectedUpiPackage: String? = null
    ): PaymentSourceResult {
        val referrerPkg = extractReferrerPackage(referrerUri)
        val usageGranted = UsageAccessHelper.isUsageAccessGranted(context)
        val recentUsagePkg = if (usageGranted) {
            UsageAccessHelper.detectRecentForegroundAppBeforeSelf(context)
        } else null

        val certHashLoader: (String) -> String? = { pkg -> getSigningCertSha256(context.packageManager, pkg) }
        val installedChecker: (String) -> Boolean = { pkg -> isPackageInstalled(context.packageManager, pkg) }

        return evaluateSignals(
            referrerPackage = referrerPkg,
            recentUsagePackage = recentUsagePkg,
            usageAccessGranted = usageGranted,
            registry = registry,
            expectedUpiPackage = expectedUpiPackage,
            installedChecker = installedChecker,
            certHashLoader = certHashLoader
        )
    }

    /** Pure-Kotlin evaluation entry point so source classification is exhaustively unit-testable. */
    fun evaluateSignals(
        referrerPackage: String?,
        recentUsagePackage: String?,
        usageAccessGranted: Boolean,
        registry: List<AuthorizedPaymentApp>,
        expectedUpiPackage: String? = null,
        installedChecker: (String) -> Boolean = { true },
        certHashLoader: (String) -> String? = { null }
    ): PaymentSourceResult {
        val activeRegistry = registry.ifEmpty { DEFAULT_FALLBACK_REGISTRY }
        val byPkg = activeRegistry.associateBy { it.packageName }

        val signals = linkedMapOf<String, String>()
        signals["usage_access_granted"] = usageAccessGranted.toString()
        if (!referrerPackage.isNullOrBlank()) signals["referrer_package"] = referrerPackage
        if (!recentUsagePackage.isNullOrBlank()) signals["recent_usage_package"] = recentUsagePackage
        if (!expectedUpiPackage.isNullOrBlank()) signals["selected_upi_package"] = expectedUpiPackage

        // Android system resolver packages (Sharesheet / intent chooser) obscure the true sender.
        val cleanReferrer = referrerPackage?.takeUnless { isSystemChooserPackage(it) }
        val primaryPkg = cleanReferrer ?: recentUsagePackage?.takeUnless { isSystemChooserPackage(it) }

        if (primaryPkg.isNullOrBlank()) {
            val state = if (!usageAccessGranted && !referrerPackage.isNullOrBlank()) {
                SourceVerificationState.SOURCE_NOT_DETECTABLE
            } else {
                SourceVerificationState.SOURCE_UNKNOWN
            }
            return PaymentSourceResult(
                state = state,
                referrerPackage = referrerPackage,
                recentUsagePackage = recentUsagePackage,
                usageAccessGranted = usageAccessGranted,
                signals = signals,
                reason = if (state == SourceVerificationState.SOURCE_NOT_DETECTABLE) {
                    "Source app was obscured by Android chooser and Usage Access is not granted."
                } else {
                    "Unable to identify which application shared this receipt."
                }
            )
        }

        val entry = byPkg[primaryPkg]
        if (entry == null) {
            return PaymentSourceResult(
                state = SourceVerificationState.SOURCE_UNAUTHORIZED,
                detectedPackage = primaryPkg,
                referrerPackage = referrerPackage,
                recentUsagePackage = recentUsagePackage,
                usageAccessGranted = usageAccessGranted,
                signals = signals,
                reason = "This receipt was not shared directly from an authorized payment app."
            )
        }

        if (!installedChecker(primaryPkg)) {
            return PaymentSourceResult(
                state = SourceVerificationState.SOURCE_VERIFICATION_FAILED,
                detectedPackage = primaryPkg,
                matchedAppName = entry.displayName,
                referrerPackage = referrerPackage,
                recentUsagePackage = recentUsagePackage,
                usageAccessGranted = usageAccessGranted,
                signals = signals,
                reason = "Detected payment package could not be verified on this device."
            )
        }

        val certHash = certHashLoader(primaryPkg)?.uppercase(Locale.US)
        if (!certHash.isNullOrBlank()) {
            signals["signing_cert_sha256"] = certHash.take(16) + "..."
        }
        val expectedHashes = entry.signingCertSha256.map { it.trim().replace(":", "").uppercase(Locale.US) }
            .filter { it.isNotEmpty() }

        val signatureMatches = when {
            expectedHashes.isEmpty() -> null // Registry has not pinned a hash yet
            certHash.isNullOrBlank() -> false
            else -> certHash.replace(":", "") in expectedHashes
        }

        val usedDirectReferrer = cleanReferrer != null && cleanReferrer == primaryPkg
        signals["used_direct_referrer"] = usedDirectReferrer.toString()
        signals["signature_pin_present"] = expectedHashes.isNotEmpty().toString()

        if (signatureMatches == false) {
            return PaymentSourceResult(
                state = SourceVerificationState.SOURCE_VERIFICATION_FAILED,
                detectedPackage = primaryPkg,
                matchedAppName = entry.displayName,
                referrerPackage = referrerPackage,
                recentUsagePackage = recentUsagePackage,
                signatureVerified = false,
                signatureHashSha256 = certHash,
                usageAccessGranted = usageAccessGranted,
                signals = signals,
                reason = "App signing certificate did not match the authorized payment registry."
            )
        }

        val matched = when {
            usedDirectReferrer && signatureMatches == true -> SourceVerificationState.SOURCE_VERIFIED
            usedDirectReferrer && signatureMatches == null -> SourceVerificationState.SOURCE_UNVERIFIED
            // Recent foreground app from UsageStats alone is supporting evidence only — never SOURCE_VERIFIED!
            else -> SourceVerificationState.SOURCE_UNVERIFIED
        }

        val reason = when {
            matched == SourceVerificationState.SOURCE_VERIFIED ->
                "Shared directly from verified ${entry.displayName}."
            usedDirectReferrer && signatureMatches == null ->
                "Shared from ${entry.displayName}; certificate fingerprint pinning not configured yet."
            else ->
                "Recent app signal indicates ${entry.displayName}, queued for standard manual verification."
        }

        return PaymentSourceResult(
            state = matched,
            detectedPackage = primaryPkg,
            matchedAppName = entry.displayName,
            referrerPackage = referrerPackage,
            recentUsagePackage = recentUsagePackage,
            signatureVerified = signatureMatches == true,
            signatureHashSha256 = certHash,
            usageAccessGranted = usageAccessGranted,
            signals = signals,
            reason = reason
        )
    }

    private fun isSystemChooserPackage(pkg: String): Boolean {
        val p = pkg.lowercase(Locale.US)
        return p == "android" || p == "com.android.intentresolver" || p.contains("intentresolver")
    }

    @Suppress("DEPRECATION")
    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)

    @Suppress("DEPRECATION")
    fun getSigningCertSha256(pm: PackageManager, packageName: String): String? {
        return runCatching {
            val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                } else {
                    pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signingInfo = info.signingInfo
                if (signingInfo == null) null
                else if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
                else signingInfo.signingCertificateHistory
            } else {
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                info.signatures
            }
            val first = signatures?.firstOrNull() ?: return null
            val digest = MessageDigest.getInstance("SHA-256").digest(first.toByteArray())
            digest.joinToString("") { "%02X".format(it) }
        }.getOrNull()
    }
}
