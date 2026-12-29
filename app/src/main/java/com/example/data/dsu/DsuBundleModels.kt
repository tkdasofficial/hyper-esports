package com.example.data.dsu

import androidx.compose.runtime.Immutable
import org.json.JSONObject

const val DSU_BUNDLE_SCHEMA_VERSION = "2.0"
const val DSU_MAX_TREE_DEPTH = 6
const val DSU_MAX_NODE_COUNT = 120
const val DSU_MAX_LKG_SNAPSHOTS = 5
const val DSU_MAX_CONDITION_DEPTH = 3
const val DSU_MAX_CONDITION_LEAVES = 16

val DSU_CLIENT_CAPABILITIES: Set<String> = setOf(
    "element_registry_v1",
    "timer_manager_v1",
    "visibility_rules_v1",
    "dynamic_ui_v1"
)

enum class DsuVerificationStatus(val wireValue: String) {
    SIGNATURE_VERIFIED("signature_verified"),
    CHECKSUM_VERIFIED("checksum_verified"),
    LEGACY_UNSIGNED_COMPAT("legacy_unsigned_compat"),
    REJECTED_CHECKSUM_MISMATCH("rejected_checksum_mismatch"),
    REJECTED_SIGNATURE_INVALID("rejected_signature_invalid"),
    REJECTED_KEY_REVOKED("rejected_key_revoked"),
    REJECTED_EXPIRED("rejected_expired"),
    REJECTED_DOWNGRADE("rejected_downgrade"),
    REJECTED_INCOMPATIBLE("rejected_incompatible"),
    REJECTED_INVALID_SCHEMA("rejected_invalid_schema"),
    DEFAULT_FALLBACK("default_fallback")
}

enum class DsuElementCategory(val wireValue: String) {
    PAGE("page"),
    SECTION("section"),
    CARD("card"),
    FIELD("field"),
    LABEL("label"),
    BUTTON("button"),
    TEXT("text"),
    ICON("icon"),
    IMAGE("image"),
    BADGE("badge"),
    COUNTER("counter"),
    TIMER("timer"),
    STATUS("status"),
    INFO_BLOCK("info_block"),
    HELPER_TEXT("helper_text"),
    BANNER("banner"),
    DIALOG("dialog"),
    NAVIGATION("navigation"),
    TAB("tab"),
    CHIP("chip"),
    LIST("list"),
    EMPTY_STATE("empty_state"),
    LOADING_STATE("loading_state"),
    ERROR_STATE("error_state"),
    SUCCESS_MESSAGE("success_message"),
    WARNING_MESSAGE("warning_message");

    companion object {
        fun fromWire(raw: String): DsuElementCategory =
            entries.firstOrNull { it.wireValue.equals(raw.trim(), ignoreCase = true) } ?: TEXT
    }
}

enum class DsuVisibilityMode(val wireValue: String) {
    VISIBLE("visible"),
    HIDDEN("hidden"),
    CONDITIONAL("conditional");

    companion object {
        fun fromWire(raw: String?): DsuVisibilityMode =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: VISIBLE
    }
}

enum class DsuAvailabilityState(val wireValue: String) {
    ENABLED("enabled"),
    DISABLED("disabled"),
    MAINTENANCE("maintenance"),
    LIMITED("limited");

    companion object {
        fun fromWire(raw: String?): DsuAvailabilityState =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: ENABLED
    }
}

enum class DsuVisibilitySupport(val wireValue: String) {
    CONFIGURABLE("configurable"),
    CONDITIONAL_ONLY("conditional_only"),
    NATIVE_ONLY("native_only")
}

enum class DsuRiskClass(val wireValue: String) {
    LOW("low"),
    MODERATE("moderate"),
    HIGH("high"),
    CRITICAL("critical")
}

enum class DsuFeatureState(val wireValue: String) {
    DRAFT("draft"),
    DISABLED("disabled"),
    ENABLED("enabled"),
    LIMITED("limited"),
    MAINTENANCE("maintenance"),
    DEPRECATED("deprecated"),
    BLOCKED("blocked");

    companion object {
        fun fromWire(raw: String?): DsuFeatureState =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: ENABLED
    }
}

enum class DsuTimerAuthority(val wireValue: String) {
    SERVER_AUTHORITATIVE("server_authoritative"),
    HYBRID("hybrid"),
    CLIENT_DISPLAY("client_display")
}

enum class DsuTimerFormat(val wireValue: String) {
    MM_SS("mm:ss"),
    HH_MM_SS("hh:mm:ss"),
    SECONDS("seconds"),
    COMPACT("compact");

    companion object {
        fun fromWire(raw: String?): DsuTimerFormat =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: MM_SS
    }
}

enum class DsuConflictPolicy(val wireValue: String) {
    HIGHEST_PRIORITY("highest_priority"),
    DENY_WINS("deny_wins"),
    ALLOW_WINS("allow_wins");

    companion object {
        fun fromWire(raw: String?): DsuConflictPolicy =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: HIGHEST_PRIORITY
    }
}

/**
 * Required 14-field Universal Element Registry definition (Supplementary PRD §3.1).
 */
@Immutable
data class DsuElementSpec(
    val elementId: String,
    val screenId: String,
    val parentId: String? = null,
    val category: DsuElementCategory,
    val capabilityVersion: Int = 1,
    val defaultVisibility: DsuVisibilityMode = DsuVisibilityMode.VISIBLE,
    val visibilitySupport: DsuVisibilitySupport = DsuVisibilitySupport.CONFIGURABLE,
    val contentSchema: Map<String, String> = emptyMap(),
    val presentationSchema: Map<String, String> = emptyMap(),
    val conditionsSchema: Set<String> = DEFAULT_CONDITION_FAMILIES,
    val actionId: String? = null,
    val riskClass: DsuRiskClass = DsuRiskClass.LOW,
    val dependencies: Set<String> = emptySet(),
    val owner: String = "MCD",
    val description: String = "",
    val schemaVersion: String = "1.0",
    val deprecated: Boolean = false,
    val nativeOnlyReason: String? = null,
    val defaultContent: Map<String, String> = emptyMap(),
    val defaultOrder: Int = 0
) {
    companion object {
        val DEFAULT_CONDITION_FAMILIES = setOf(
            "app", "feature", "account", "tournament", "payment", "team", "segment", "device"
        )
    }
}

@Immutable
data class DsuScreenSpec(
    val screenId: String,
    val route: String,
    val routePattern: String? = null,
    val displayName: String,
    val domainId: String,
    val isRemotePage: Boolean = false,
    val authRequired: Boolean = true,
    val visibilitySupport: DsuVisibilitySupport = DsuVisibilitySupport.CONFIGURABLE,
    val nativeOnlyReason: String? = null,
    val defaultVisible: Boolean = true
)

@Immutable
data class DsuTimerSpec(
    val timerId: String,
    val screenId: String,
    val featureId: String,
    val displayName: String,
    val shippedInAndroid: Boolean,
    val backendExpiryAuthority: DsuTimerAuthority,
    val allowDurationOverride: Boolean,
    val defaultDurationSeconds: Int,
    val minDurationSeconds: Int,
    val maxDurationSeconds: Int,
    val defaultDisplayFormat: DsuTimerFormat = DsuTimerFormat.MM_SS,
    val defaultWarningThresholdSeconds: Int = 30,
    val allowedExpiryActions: Set<String> = emptySet(),
    val riskClass: DsuRiskClass = DsuRiskClass.MODERATE
)

@Immutable
data class DsuElementConfig(
    val elementId: String,
    val screenId: String,
    val category: DsuElementCategory,
    val visibility: DsuVisibilityMode = DsuVisibilityMode.VISIBLE,
    val availability: DsuAvailabilityState = DsuAvailabilityState.ENABLED,
    val visibilitySupport: DsuVisibilitySupport = DsuVisibilitySupport.CONFIGURABLE,
    val content: Map<String, String> = emptyMap(),
    val localizedContent: Map<String, Map<String, String>> = emptyMap(),
    val presentation: Map<String, String> = emptyMap(),
    val order: Int = 0,
    val variantKey: String? = null,
    val fallbackVisibility: DsuVisibilityMode = DsuVisibilityMode.VISIBLE,
    val actionId: String? = null
)

@Immutable
data class DsuResolvedElement(
    val elementId: String,
    val isVisible: Boolean,
    val isEnabled: Boolean,
    val availability: DsuAvailabilityState,
    val content: Map<String, String>,
    val presentation: Map<String, String>,
    val order: Int,
    val variantKey: String?,
    val matchedRuleId: String? = null
) {
    fun text(key: String, fallback: String): String =
        content[key]?.takeIf { it.isNotBlank() } ?: fallback

    val label: String?
        get() = content["label"]?.takeIf { it.isNotBlank() }

    val title: String?
        get() = content["title"]?.takeIf { it.isNotBlank() }

    val description: String?
        get() = content["description"]?.takeIf { it.isNotBlank() }

    val messageText: String?
        get() = content["text"]?.takeIf { it.isNotBlank() }

    val placeholder: String?
        get() = content["placeholder"]?.takeIf { it.isNotBlank() }
}

@Immutable
data class DsuConditionLeaf(
    val field: String,
    val operator: String,
    val expectedValue: String? = null,
    val expectedValues: List<String> = emptyList()
)

@Immutable
data class DsuConditionGroup(
    val matchMode: String = "ALL", // ALL or ANY
    val leaves: List<DsuConditionLeaf> = emptyList(),
    val groups: List<DsuConditionGroup> = emptyList()
)

@Immutable
data class DsuVisibilityRule(
    val ruleId: String,
    val elementId: String,
    val priority: Int = 100,
    val matchMode: String = "ALL",
    val conditions: DsuConditionGroup,
    val outcomeVisibility: DsuVisibilityMode = DsuVisibilityMode.VISIBLE,
    val conflictPolicy: DsuConflictPolicy = DsuConflictPolicy.HIGHEST_PRIORITY,
    val fallbackVisibility: DsuVisibilityMode = DsuVisibilityMode.VISIBLE
)

@Immutable
data class DsuEvalContext(
    val appVersionCode: Int = 100,
    val androidApi: Int = 24,
    val isAuthenticated: Boolean = false,
    val accountStatus: String = "active",
    val isOffline: Boolean = false,
    val windowSizeClass: String = "compact",
    val localeCode: String = "en",
    val cohortTags: Set<String> = emptySet(),
    val hasTeam: Boolean = false,
    val isTeamLeader: Boolean = false,
    val tournamentStatus: String? = null,
    val registrationOpen: Boolean? = null,
    val paymentStatus: String? = null,
    val customAttributes: Map<String, String> = emptyMap()
) {
    fun resolveField(field: String): String? {
        return when (field.trim().lowercase()) {
            "app.version_code" -> appVersionCode.toString()
            "app.android_api" -> androidApi.toString()
            "account.authenticated" -> isAuthenticated.toString()
            "account.status" -> accountStatus
            "device.offline" -> isOffline.toString()
            "device.window_size_class" -> windowSizeClass
            "device.locale" -> localeCode
            "team.has_team" -> hasTeam.toString()
            "team.is_leader" -> isTeamLeader.toString()
            "tournament.status" -> tournamentStatus
            "tournament.registration_open" -> registrationOpen?.toString()
            "payment.status" -> paymentStatus
            "segment.cohort" -> cohortTags.joinToString(",")
            else -> customAttributes[field.trim().lowercase()]
        }
    }
}

@Immutable
data class DsuTimerConfig(
    val timerId: String,
    val screenId: String,
    val featureId: String,
    val shippedInAndroid: Boolean = true,
    val backendExpiryAuthority: DsuTimerAuthority = DsuTimerAuthority.CLIENT_DISPLAY,
    val allowDurationOverride: Boolean = false,
    val visibility: DsuVisibilityMode = DsuVisibilityMode.VISIBLE,
    val durationSeconds: Int = 0,
    val displayFormat: DsuTimerFormat = DsuTimerFormat.MM_SS,
    val warningEnabled: Boolean = true,
    val warningThresholdSeconds: Int = 30,
    val warningMessage: String = "",
    val expiryMessage: String = "",
    val expiryActionId: String? = null,
    val visibilityConditions: DsuConditionGroup? = null,
    val fallbackVisible: Boolean = true
)

@Immutable
data class DsuTimerResolution(
    val timerId: String,
    val isVisible: Boolean,
    val effectiveDurationSeconds: Int,
    val displayFormat: DsuTimerFormat,
    val warningEnabled: Boolean,
    val warningThresholdSeconds: Int,
    val warningMessage: String,
    val expiryMessage: String,
    val isServerAuthoritative: Boolean,
    val canClientPauseOrExtend: Boolean = false
)

@Immutable
data class DsuNavigationItemConfig(
    val navId: String,
    val screenId: String,
    val navSurface: String,
    val route: String,
    val iconKey: String,
    val label: String,
    val displayOrder: Int,
    val isVisible: Boolean = true,
    val availability: DsuAvailabilityState = DsuAvailabilityState.ENABLED,
    val authRequired: Boolean = true,
    val minAppVersionCode: Int = 100,
    val fallbackRoute: String = "home"
)

@Immutable
data class DsuRemotePageDefinition(
    val pageId: String,
    val schemaVersion: String,
    val capabilityVersion: Int,
    val route: String,
    val title: String,
    val accessPolicyRef: String,
    val blocks: List<DsuBlock> = emptyList(),
    val dataBindings: Map<String, String> = emptyMap(),
    val visibilityRules: List<DsuVisibilityRule> = emptyList(),
    val fallbackPolicy: String = "hide_safely",
    val minAppVersionCode: Int = 100,
    val version: Int = 1
)

@Immutable
data class DsuFeatureConfig(
    val featureId: String,
    val state: DsuFeatureState = DsuFeatureState.ENABLED,
    val domainId: String = "",
    val riskClass: DsuRiskClass = DsuRiskClass.LOW,
    val minAppVersionCode: Int = 100,
    val dependencies: List<String> = emptyList(),
    val killSwitchReason: String? = null,
    val killSwitchExpiresAt: String? = null
) {
    val isOperational: Boolean
        get() = state == DsuFeatureState.ENABLED ||
            state == DsuFeatureState.LIMITED ||
            state == DsuFeatureState.DEPRECATED
}

@Immutable
data class DsuSecurityPolicy(
    val policyId: String,
    val domainId: String,
    val riskClass: DsuRiskClass,
    val revision: Int,
    val failClosedOnExpiry: Boolean,
    val issuedAt: String? = null,
    val expiresAt: String? = null,
    val rawPolicyJson: String = "{}"
) {
    fun optBoolean(key: String, default: Boolean): Boolean =
        runCatching { JSONObject(rawPolicyJson).optBoolean(key, default) }.getOrDefault(default)

    fun optInt(key: String, default: Int): Int =
        runCatching { JSONObject(rawPolicyJson).optInt(key, default) }.getOrDefault(default)
}

@Immutable
data class DsuEmergencyControl(
    val controlId: String,
    val controlType: String,
    val scopeType: String,
    val scopeId: String,
    val isActive: Boolean,
    val title: String,
    val message: String,
    val startsAt: String? = null,
    val expiresAt: String? = null
)

@Immutable
data class DsuContentAsset(
    val assetId: String,
    val publicUrl: String,
    val mimeType: String,
    val byteSize: Long,
    val sha256Hash: String,
    val altText: String
)

@Immutable
data class DsuBundleEnvelope(
    val bundleId: String,
    val bundleVersion: Int,
    val schemaVersion: String,
    val minAppSchemaVersion: String,
    val minAppVersionCode: Int,
    val maxAppVersionCode: Int?,
    val minAndroidApi: Int,
    val requiredCapabilities: Set<String>,
    val optionalCapabilities: Set<String>,
    val issuedAt: String?,
    val expiresAt: String?,
    val publishedAt: String?,
    val rolloutPercentage: Int,
    val parentBundleVersion: Int?,
    val rolledBackFromVersion: Int?,
    val changeSummary: String,
    val integrityChecksum: String,
    val signatureAlgorithm: String,
    val signingKeyId: String?,
    val signingKeyStatus: String,
    val signingPublicKeyPem: String?,
    val signatureBase64: String?,
    val payloadRaw: String,
    val liveEmergencyControls: List<DsuEmergencyControl> = emptyList()
)

@Immutable
data class DsuBundlePayload(
    val schemaVersion: String = DSU_BUNDLE_SCHEMA_VERSION,
    val bundleVersion: Int = 0,
    val legacyClientConfig: DsuClientConfig = DsuClientConfig(),
    val features: Map<String, DsuFeatureConfig> = emptyMap(),
    val elements: Map<String, DsuElementConfig> = emptyMap(),
    val visibilityRules: List<DsuVisibilityRule> = emptyList(),
    val timers: Map<String, DsuTimerConfig> = emptyMap(),
    val navigationItems: List<DsuNavigationItemConfig> = emptyList(),
    val remotePages: List<DsuRemotePageDefinition> = emptyList(),
    val securityPolicies: Map<String, DsuSecurityPolicy> = emptyMap(),
    val emergencyControls: List<DsuEmergencyControl> = emptyList(),
    val contentAssets: Map<String, DsuContentAsset> = emptyMap(),
    val workflows: List<DsuWorkflowSpec> = emptyList(),
    val supportedComponents: Set<String> = DsuValidator.SUPPORTED_COMPONENTS,
    val capabilityIds: Set<String> = emptySet(),
    val filters: Map<String, DsuFilterGroup> = emptyMap()
)

@Immutable
data class DsuWorkflowSpec(
    val workflowKey: String,
    val version: Int,
    val authRequired: Boolean,
    val guestAllowed: Boolean,
    val startStepId: String,
    val steps: List<DsuWorkflowStep> = emptyList()
)

@Immutable
data class DsuWorkflowStep(
    val stepId: String,
    val actionId: String? = null,
    val nextStepIds: List<String> = emptyList(),
    val timeoutMs: Int = 10_000,
    val maxRetries: Int = 2,
    val isTerminal: Boolean = false
)

@Immutable
data class DsuRuntimeState(
    val bundleId: String = "builtin_defaults",
    val bundleVersion: Int = 0,
    val previousBundleVersion: Int? = null,
    val schemaVersion: String = DSU_BUNDLE_SCHEMA_VERSION,
    val verificationStatus: DsuVerificationStatus = DsuVerificationStatus.DEFAULT_FALLBACK,
    val isFromCache: Boolean = false,
    val lastSyncedAtEpochMs: Long = 0L,
    val lastErrorCode: String? = null,
    val payload: DsuBundlePayload = DsuBundlePayload(),
    val liveEmergencyControls: List<DsuEmergencyControl> = emptyList(),
    val liveFilters: Map<String, DsuFilterGroup> = emptyMap(),
    val snapshotVersions: List<Int> = emptyList()
) {
    val activeEmergencies: List<DsuEmergencyControl>
        get() = (if (liveEmergencyControls.isNotEmpty()) liveEmergencyControls else payload.emergencyControls)
            .filter { it.isActive }

    val effectiveFilters: Map<String, DsuFilterGroup>
        get() = when {
            liveFilters.isNotEmpty() -> liveFilters
            payload.filters.isNotEmpty() -> payload.filters
            else -> DsuFilterCatalog.builtInDefaults
        }
}

@Immutable
data class DsuCoverageReport(
    val totalScreens: Int,
    val configurableScreens: Int,
    val nativeOnlyScreens: Int,
    val totalElements: Int,
    val configurableElements: Int,
    val conditionalOnlyElements: Int,
    val nativeOnlyElements: Int,
    val totalTimers: Int,
    val shippedTimers: Int,
    val futureTimers: Int,
    val totalNavItems: Int,
    val totalFeatures: Int
)
