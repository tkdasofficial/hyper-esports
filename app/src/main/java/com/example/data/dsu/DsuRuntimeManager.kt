package com.example.data.dsu

import android.content.Context
import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.random.Random

/**
 * Central Android DSU v2.0 Runtime Manager.
 *
 * Responsibilities:
 * - Hydrates Last-Known-Good (LKG) bundle off the main thread on startup.
 * - Fetches `get_dsu_bundle` (with deterministic rollout seed + fallback to legacy `get_dus_client_config`).
 * - Verifies SHA-256 checksum, ECDSA P-256 signature (when present), expiry, monotonicity,
 *   schema/app/API compatibility, and payload bounds BEFORE atomic activation.
 * - Persists verified LKG + rollback ring buffer via [DsuBundleStore].
 * - Reports minimal pseudonymous sync telemetry via `report_dsu_client_sync` (no secrets/PII).
 * - Exposes ergonomic helpers consumed by Compose screens via [LocalDsuRuntime].
 */
class DsuRuntimeManager(
    context: Context,
    private val restClient: SupabaseRestClient,
    private val appVersionCode: Int = 100,
    private val appVersionName: String = "1.0.0",
    private val androidApi: Int = Build.VERSION.SDK_INT
) {
    private val store = DsuBundleStore(context.applicationContext)
    private val installHash = store.getOrCreateAnonymousInstallHash()

    private val _state = MutableStateFlow(DsuRuntimeState())
    val state: StateFlow<DsuRuntimeState> = _state.asStateFlow()

    @Volatile
    private var consecutiveFailures = 0

    @Volatile
    private var lastFetchAtMs = 0L

    /**
     * Loads the verified LKG bundle from disk (non-blocking IO) with automatic
     * recovery from prior snapshot if primary file is corrupted.
     */
    suspend fun hydrateFromCache(): DsuRuntimeState = withContext(Dispatchers.IO) {
        val cachedFilters = store.loadLiveFilters()
        val recovered = store.loadActiveOrRecoverSnapshot(appVersionCode, androidApi)
        if (recovered != null) {
            val (env, snap) = recovered
            val payload = DsuBundleValidator.parsePayload(env.payloadRaw)
            if (payload != null) {
                val next = DsuRuntimeState(
                    bundleId = env.bundleId,
                    bundleVersion = env.bundleVersion,
                    previousBundleVersion = env.parentBundleVersion,
                    schemaVersion = env.schemaVersion,
                    verificationStatus = snap.verificationStatus,
                    isFromCache = true,
                    lastSyncedAtEpochMs = snap.savedAtEpochMs,
                    payload = payload,
                    liveEmergencyControls = env.liveEmergencyControls,
                    liveFilters = cachedFilters,
                    snapshotVersions = store.listSnapshotVersions()
                )
                _state.value = next
                return@withContext next
            }
        }
        if (cachedFilters.isNotEmpty()) {
            val next = _state.value.copy(liveFilters = cachedFilters, isFromCache = true)
            _state.value = next
            return@withContext next
        }
        _state.value
    }

    /**
     * Fetches the live published filter catalog from Supabase (`get_dsu_filter_catalog`),
     * caches it atomically for offline startup, and updates [state] immediately.
     */
    suspend fun refreshFilterCatalog(): Map<String, DsuFilterGroup> = withContext(Dispatchers.IO) {
        val params = JSONObject()
            .put("p_screen_id", JSONObject.NULL)
            .put("p_app_version_code", appVersionCode)
        when (val result = restClient.rpcPublicObject("get_dsu_filter_catalog", params)) {
            is SupabaseResult.Success -> {
                val obj = result.data ?: return@withContext _state.value.effectiveFilters
                val parsed = DsuFilterCatalog.parseCatalog(obj)
                if (parsed.isNotEmpty()) {
                    store.saveLiveFilters(obj.toString())
                    _state.value = _state.value.copy(liveFilters = parsed)
                    return@withContext parsed
                }
                _state.value.effectiveFilters
            }
            is SupabaseResult.Failure -> _state.value.effectiveFilters
        }
    }

    /**
     * Fetches and validates the latest compatible published bundle from Supabase.
     * Uses backoff + jitter on repeated failures and never crashes startup.
     */
    suspend fun refreshBundle(force: Boolean = false): DsuRuntimeState = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && consecutiveFailures > 0) {
            val backoffMs = computeBackoffMs(consecutiveFailures)
            if (now - lastFetchAtMs < backoffMs) {
                return@withContext _state.value
            }
        }
        lastFetchAtMs = now

        val params = JSONObject()
            .put("p_client_schema_version", DSU_BUNDLE_SCHEMA_VERSION)
            .put("p_app_version_code", appVersionCode)
            .put("p_android_api", androidApi)
            .put("p_cohort_seed", installHash)

        when (val result = restClient.rpcPublicObject("get_dsu_bundle", params)) {
            is SupabaseResult.Success -> {
                val obj = result.data ?: return@withContext _state.value
                val env = DsuBundleValidator.parseEnvelope(obj)
                if (env == null) {
                    consecutiveFailures += 1
                    recordSyncOutcome("rejected", DsuVerificationStatus.REJECTED_INVALID_SCHEMA, "envelope_parse_failed")
                    return@withContext _state.value.copy(lastErrorCode = "envelope_parse_failed")
                }

                // Always refresh live emergency controls immediately even if bundle version is unchanged
                val liveEmergencies = env.liveEmergencyControls
                val current = _state.value

                if (!DsuBundleValidator.isCompatible(env, appVersionCode, androidApi)) {
                    consecutiveFailures += 1
                    recordSyncOutcome("incompatible", DsuVerificationStatus.REJECTED_INCOMPATIBLE, "client_incompatible")
                    return@withContext current.copy(
                        liveEmergencyControls = liveEmergencies,
                        lastErrorCode = "client_incompatible"
                    )
                }

                val allowUnsigned = current.payload.securityPolicies["client_compatibility_policy"]
                    ?.optBoolean("allow_legacy_unsigned_bundle", true) ?: true
                val verification = DsuCryptoVerifier.verifyBundleEnvelope(
                    envelope = env,
                    currentAppliedVersion = current.bundleVersion,
                    nowEpochMs = now,
                    allowUnsignedBaseline = allowUnsigned
                )
                if (!verification.accepted) {
                    consecutiveFailures += 1
                    recordSyncOutcome("rejected", verification.status, verification.errorCode)
                    return@withContext current.copy(
                        liveEmergencyControls = liveEmergencies,
                        lastErrorCode = verification.errorCode
                    )
                }

                val payload = DsuBundleValidator.parsePayload(env.payloadRaw)
                if (payload == null) {
                    consecutiveFailures += 1
                    recordSyncOutcome("rejected", DsuVerificationStatus.REJECTED_INVALID_SCHEMA, "payload_parse_failed")
                    return@withContext current.copy(
                        liveEmergencyControls = liveEmergencies,
                        lastErrorCode = "payload_parse_failed"
                    )
                }

                val previousVersion = current.bundleVersion.takeIf { it > 0 && it != env.bundleVersion }
                store.saveVerifiedBundle(obj.toString(), env, verification.status, now)
                consecutiveFailures = 0

                val next = DsuRuntimeState(
                    bundleId = env.bundleId,
                    bundleVersion = env.bundleVersion,
                    previousBundleVersion = previousVersion ?: current.previousBundleVersion,
                    schemaVersion = env.schemaVersion,
                    verificationStatus = verification.status,
                    isFromCache = false,
                    lastSyncedAtEpochMs = now,
                    lastErrorCode = null,
                    payload = payload,
                    liveEmergencyControls = liveEmergencies,
                    liveFilters = current.liveFilters,
                    snapshotVersions = store.listSnapshotVersions()
                )
                _state.value = next
                recordSyncOutcome("applied", verification.status, null, env.bundleVersion, previousVersion)
                refreshFilterCatalog()
                _state.value
            }
            is SupabaseResult.Failure -> {
                consecutiveFailures += 1
                refreshFilterCatalog()
                _state.value
            }
        }
    }

    /**
     * Rolls back locally to the newest compatible prior verified snapshot in the LKG ring buffer.
     */
    suspend fun rollbackToPreviousSnapshot(): Boolean = withContext(Dispatchers.IO) {
        val current = _state.value
        val restored = store.rollbackToPreviousSnapshot(current.bundleVersion, appVersionCode, androidApi)
            ?: return@withContext false
        val (env, snap) = restored
        val payload = DsuBundleValidator.parsePayload(env.payloadRaw) ?: return@withContext false
        val next = DsuRuntimeState(
            bundleId = env.bundleId,
            bundleVersion = env.bundleVersion,
            previousBundleVersion = current.bundleVersion,
            schemaVersion = env.schemaVersion,
            verificationStatus = snap.verificationStatus,
            isFromCache = true,
            lastSyncedAtEpochMs = System.currentTimeMillis(),
            payload = payload,
            liveEmergencyControls = current.liveEmergencyControls,
            snapshotVersions = store.listSnapshotVersions()
        )
        _state.value = next
        recordSyncOutcome("rolled_back", snap.verificationStatus, null, env.bundleVersion, current.bundleVersion)
        true
    }

    /**
     * Periodic recovery loop for missed Realtime events with jittered interval.
     */
    suspend fun runPeriodicSyncLoop(intervalMs: Long = 5 * 60 * 1000L) {
        while (true) {
            val jitter = Random.nextLong(5_000L, 25_000L)
            delay(intervalMs + jitter)
            refreshBundle(force = false)
        }
    }

    private fun computeBackoffMs(failures: Int): Long {
        val base = 5_000L * (1L shl failures.coerceAtMost(5))
        return base.coerceAtMost(120_000L) + Random.nextLong(500L, 2_500L)
    }

    private suspend fun recordSyncOutcome(
        syncStatus: String,
        signatureStatus: DsuVerificationStatus,
        errorCode: String?,
        appliedVersion: Int = _state.value.bundleVersion,
        previousVersion: Int? = _state.value.previousBundleVersion
    ) {
        if (appliedVersion <= 0 && syncStatus == "applied") return
        val params = JSONObject()
            .put("p_client_install_hash", installHash)
            .put("p_app_version_code", appVersionCode)
            .put("p_app_version_name", appVersionName)
            .put("p_android_api", androidApi)
            .put("p_schema_version", DSU_BUNDLE_SCHEMA_VERSION)
            .put("p_applied_bundle_version", appliedVersion.coerceAtLeast(0))
            .put("p_previous_bundle_version", previousVersion ?: JSONObject.NULL)
            .put("p_sync_status", syncStatus)
            .put("p_signature_status", signatureStatus.wireValue)
            .put("p_error_code", errorCode ?: JSONObject.NULL)
        runCatching {
            restClient.rpcPublicObject("report_dsu_client_sync", params)
        }
    }

    companion object {
        fun resolveElement(
            state: DsuRuntimeState,
            elementId: String,
            context: DsuEvalContext = DsuEvalContext()
        ): DsuResolvedElement {
            val spec = DsuElementRegistry.elementSpec(elementId)
            val remote = state.payload.elements[elementId]

            // Native-only elements can NEVER be hidden or disabled by remote configuration
            if (spec?.visibilitySupport == DsuVisibilitySupport.NATIVE_ONLY) {
                return DsuResolvedElement(
                    elementId = elementId,
                    isVisible = true,
                    isEnabled = true,
                    availability = DsuAvailabilityState.ENABLED,
                    content = spec.defaultContent,
                    presentation = emptyMap(),
                    order = spec.defaultOrder,
                    variantKey = null
                )
            }

            val baseVisibility = remote?.visibility ?: spec?.defaultVisibility ?: DsuVisibilityMode.VISIBLE
            val fallbackVisibility = remote?.fallbackVisibility ?: spec?.defaultVisibility ?: DsuVisibilityMode.VISIBLE
            val rules = state.payload.visibilityRules.filter { it.elementId == elementId }
            val eval = DsuConditionEvaluator.evaluateRulesForElement(
                rules = rules,
                baseVisibility = if (baseVisibility == DsuVisibilityMode.CONDITIONAL) fallbackVisibility else baseVisibility,
                fallbackVisibility = fallbackVisibility,
                context = context
            )

            val availability = remote?.availability ?: DsuAvailabilityState.ENABLED
            val mergedContent = buildMap {
                spec?.defaultContent?.let(::putAll)
                remote?.content?.let(::putAll)
                val lang = context.localeCode.lowercase()
                remote?.localizedContent?.get(lang)?.let(::putAll)
            }

            return DsuResolvedElement(
                elementId = elementId,
                isVisible = eval.visibility != DsuVisibilityMode.HIDDEN,
                isEnabled = availability == DsuAvailabilityState.ENABLED || availability == DsuAvailabilityState.LIMITED,
                availability = availability,
                content = mergedContent,
                presentation = remote?.presentation.orEmpty(),
                order = remote?.order ?: spec?.defaultOrder ?: 0,
                variantKey = remote?.variantKey,
                matchedRuleId = eval.matchedRuleId
            )
        }

        fun resolveTimer(
            state: DsuRuntimeState,
            timerId: String,
            context: DsuEvalContext = DsuEvalContext()
        ): DsuTimerResolution = DsuTimerManager.resolveTimer(timerId, state.payload.timers, context)

        fun resolveBottomNavItems(
            state: DsuRuntimeState,
            appVersionCode: Int = 100
        ): List<DsuNavigationItemConfig> {
            val source = state.payload.navigationItems
                .filter { it.navSurface == "bottom_bar" && it.minAppVersionCode <= appVersionCode }
                .ifEmpty { DsuElementRegistry.defaultNavigationItems.filter { it.navSurface == "bottom_bar" } }
            val visible = source.filter { it.isVisible }.sortedBy { it.displayOrder }
            // Safety fallback: never leave the user with zero bottom navigation tabs
            return visible.ifEmpty { DsuElementRegistry.defaultNavigationItems.filter { it.navSurface == "bottom_bar" } }
        }

        fun isFeatureOperational(state: DsuRuntimeState, featureId: String, default: Boolean = true): Boolean {
            val feature = state.payload.features[featureId] ?: return default
            return feature.isOperational
        }

        fun activeGlobalMaintenance(state: DsuRuntimeState): DsuEmergencyControl? =
            state.activeEmergencies.firstOrNull {
                it.controlType == "global_maintenance" || it.controlType == "security_lockdown"
            }

        fun activeEmergencyForScope(state: DsuRuntimeState, controlType: String): DsuEmergencyControl? =
            state.activeEmergencies.firstOrNull { it.controlType == controlType }
    }
}

/**
 * Lightweight immutable helper exposed via [LocalDsuRuntime] for clean Compose lookups.
 */
data class DsuRuntimeHandle(
    val state: DsuRuntimeState = DsuRuntimeState(),
    val context: DsuEvalContext = DsuEvalContext()
) {
    fun element(elementId: String): DsuResolvedElement =
        DsuRuntimeManager.resolveElement(state, elementId, context)

    fun isVisible(elementId: String): Boolean = element(elementId).isVisible

    fun isEnabled(elementId: String): Boolean = element(elementId).isEnabled

    fun text(elementId: String, key: String, fallback: String): String =
        element(elementId).text(key, fallback)

    fun timer(timerId: String): DsuTimerResolution =
        DsuRuntimeManager.resolveTimer(state, timerId, context)

    fun isFeatureEnabled(featureId: String, default: Boolean = true): Boolean =
        DsuRuntimeManager.isFeatureOperational(state, featureId, default)

    fun bottomNavItems(): List<DsuNavigationItemConfig> =
        DsuRuntimeManager.resolveBottomNavItems(state, context.appVersionCode)

    fun remotePage(pageId: String): DsuRemotePageDefinition? =
        state.payload.remotePages.firstOrNull { it.pageId == pageId }

    val globalMaintenance: DsuEmergencyControl?
        get() = DsuRuntimeManager.activeGlobalMaintenance(state)

    fun emergency(controlType: String): DsuEmergencyControl? =
        DsuRuntimeManager.activeEmergencyForScope(state, controlType)

    fun filterGroup(groupId: String): DsuFilterGroup =
        state.effectiveFilters[groupId]
            ?: DsuFilterCatalog.builtInDefaults[groupId]
            ?: DsuFilterGroup(groupId = groupId, screenId = "", displayName = groupId)

    fun filterOptions(groupId: String): List<DsuFilterOption> =
        filterGroup(groupId).visibleOptions(context.appVersionCode)
}

val LocalDsuRuntime = staticCompositionLocalOf { DsuRuntimeHandle() }
