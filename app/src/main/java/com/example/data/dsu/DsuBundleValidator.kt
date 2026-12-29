package com.example.data.dsu

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * Strict validator and parser for DSU v2.0 bundle envelopes and payloads.
 * Rejects oversized payloads, incompatible schema/app/API/capability versions,
 * unsafe URLs, script/SQL/shell strings, excessive tree depth, and excess nodes.
 */
object DsuBundleValidator {

    private val SUPPORTED_MAJOR_SCHEMAS = setOf("1", "2")
    private val UNSAFE_CONTENT_PATTERNS = listOf(
        Regex("<\\s*script\\b", RegexOption.IGNORE_CASE),
        Regex("javascript\\s*:", RegexOption.IGNORE_CASE),
        Regex("vbscript\\s*:", RegexOption.IGNORE_CASE),
        Regex("data\\s*:\\s*text/html", RegexOption.IGNORE_CASE),
        Regex("\\b(drop\\s+table|truncate\\s+table|delete\\s+from\\s+public\\.)", RegexOption.IGNORE_CASE)
    )

    fun parseEnvelope(json: JSONObject): DsuBundleEnvelope? {
        val rawText = json.toString()
        if (rawText.toByteArray(Charsets.UTF_8).size > DSU_MAX_PAYLOAD_BYTES * 2) return null

        val bundleId = json.optString("bundle_id", "").trim()
        val bundleVersion = json.optInt("bundle_version", -1)
        val payloadRaw = json.optString("payload_raw", "")
        val checksum = json.optString("integrity_checksum", "").trim()
        if (bundleId.isBlank() || bundleVersion < 1 || payloadRaw.isBlank() || checksum.isBlank()) {
            return null
        }

        return DsuBundleEnvelope(
            bundleId = bundleId,
            bundleVersion = bundleVersion,
            schemaVersion = json.optString("schema_version", DSU_BUNDLE_SCHEMA_VERSION).ifBlank { DSU_BUNDLE_SCHEMA_VERSION },
            minAppSchemaVersion = json.optString("min_app_schema_version", "1.0").ifBlank { "1.0" },
            minAppVersionCode = json.optInt("min_app_version_code", 100),
            maxAppVersionCode = if (json.isNull("max_app_version_code")) null else json.optInt("max_app_version_code"),
            minAndroidApi = json.optInt("min_android_api", 24),
            requiredCapabilities = readStringSet(json.optJSONArray("required_capabilities")),
            optionalCapabilities = readStringSet(json.optJSONArray("optional_capabilities")),
            issuedAt = optNullableString(json, "issued_at"),
            expiresAt = optNullableString(json, "expires_at"),
            publishedAt = optNullableString(json, "published_at"),
            rolloutPercentage = json.optInt("rollout_percentage", 100).coerceIn(0, 100),
            parentBundleVersion = if (json.isNull("parent_bundle_version")) null else json.optInt("parent_bundle_version"),
            rolledBackFromVersion = if (json.isNull("rolled_back_from_version")) null else json.optInt("rolled_back_from_version"),
            changeSummary = sanitizeText(json.optString("change_summary", ""), 300),
            integrityChecksum = checksum,
            signatureAlgorithm = json.optString("signature_algorithm", DsuCryptoVerifier.ALG_NONE).ifBlank { DsuCryptoVerifier.ALG_NONE },
            signingKeyId = optNullableString(json, "signing_key_id"),
            signingKeyStatus = json.optString("signing_key_status", "none").ifBlank { "none" },
            signingPublicKeyPem = optNullableString(json, "signing_public_key_pem"),
            signatureBase64 = optNullableString(json, "signature_base64"),
            payloadRaw = payloadRaw,
            liveEmergencyControls = parseEmergencyControls(json.optJSONArray("live_emergency_controls"))
        )
    }

    fun isCompatible(
        envelope: DsuBundleEnvelope,
        appVersionCode: Int,
        androidApi: Int,
        clientCapabilities: Set<String> = DSU_CLIENT_CAPABILITIES
    ): Boolean {
        val major = envelope.schemaVersion.substringBefore('.').trim()
        if (major !in SUPPORTED_MAJOR_SCHEMAS) return false
        if (appVersionCode < envelope.minAppVersionCode) return false
        if (envelope.maxAppVersionCode != null && appVersionCode > envelope.maxAppVersionCode) return false
        if (androidApi < envelope.minAndroidApi) return false
        if (!clientCapabilities.containsAll(envelope.requiredCapabilities)) return false
        return true
    }

    fun parsePayload(payloadRaw: String): DsuBundlePayload? {
        if (payloadRaw.toByteArray(Charsets.UTF_8).size > DSU_MAX_PAYLOAD_BYTES) return null
        val root = runCatching { JSONObject(payloadRaw) }.getOrNull() ?: return null
        val schemaVersion = root.optString("schema_version", DSU_BUNDLE_SCHEMA_VERSION)
        val major = schemaVersion.substringBefore('.').trim()
        if (major !in SUPPORTED_MAJOR_SCHEMAS) return null

        val legacyObj = JSONObject()
            .put("schema_version", "1.0")
            .put("min_app_schema_version", "1.0")
            .put("configuration_version", root.optInt("bundle_version", 1))
            .put("config", root.optJSONObject("assistant_config") ?: JSONObject())
            .put("feature_flags", root.optJSONObject("feature_flags") ?: JSONObject())
            .put("legal_pages", root.optJSONObject("legal_pages") ?: JSONObject())
            .put("supported_components", root.optJSONArray("supported_components") ?: JSONArray())
        val legacyConfig = DsuValidator.parseClientConfig(legacyObj, fromCache = false) ?: DsuClientConfig()

        val features = parseFeatures(root.optJSONObject("features"))
        val elements = parseElements(root.optJSONObject("elements"))
        val visRules = parseVisibilityRules(root.optJSONArray("visibility_rules"))
        val timers = parseTimers(root.optJSONObject("timers"))
        val navItems = parseNavigationItems(root.optJSONArray("navigation_items"))
        val remotePages = parseRemotePages(root.optJSONArray("remote_pages"))
        val policies = parseSecurityPolicies(root.optJSONObject("security_policies"))
        val emergencies = parseEmergencyControls(root.optJSONArray("emergency_controls"))
        val assets = parseAssets(root.optJSONObject("content_assets"))
        val workflows = parseWorkflows(root.optJSONArray("workflows"))
        val filters = DsuFilterCatalog.parseCatalog(root.optJSONObject("filters"))

        val capSet = mutableSetOf<String>()
        val capArr = root.optJSONArray("capabilities")
        if (capArr != null) {
            for (i in 0 until capArr.length()) {
                val item = capArr.opt(i)
                when (item) {
                    is JSONObject -> item.optString("capability_id").takeIf { it.isNotBlank() }?.let(capSet::add)
                    is String -> item.takeIf { it.isNotBlank() }?.let(capSet::add)
                }
            }
        }

        return DsuBundlePayload(
            schemaVersion = schemaVersion,
            bundleVersion = root.optInt("bundle_version", 1),
            legacyClientConfig = legacyConfig,
            features = features,
            elements = elements,
            visibilityRules = visRules,
            timers = timers,
            navigationItems = navItems,
            remotePages = remotePages,
            securityPolicies = policies,
            emergencyControls = emergencies,
            contentAssets = assets,
            workflows = workflows,
            supportedComponents = legacyConfig.supportedComponents,
            capabilityIds = capSet,
            filters = filters
        )
    }

    fun isSafeHttpsUrl(raw: String?): Boolean {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return false
        return runCatching {
            val uri = URI(value)
            uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun containsUnsafeCodePattern(text: String): Boolean =
        UNSAFE_CONTENT_PATTERNS.any { it.containsMatchIn(text) }

    fun sanitizeText(raw: String?, maxLength: Int = 500): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || containsUnsafeCodePattern(trimmed)) return ""
        return trimmed.take(maxLength)
    }

    private fun parseFeatures(obj: JSONObject?): Map<String, DsuFeatureConfig> {
        if (obj == null) return emptyMap()
        val out = mutableMapOf<String, DsuFeatureConfig>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val v = obj.optJSONObject(id) ?: continue
            val deps = mutableListOf<String>()
            val depArr = v.optJSONArray("dependencies")
            if (depArr != null) {
                for (i in 0 until depArr.length()) {
                    depArr.optString(i).takeIf { it.isNotBlank() }?.let(deps::add)
                }
            }
            out[id] = DsuFeatureConfig(
                featureId = id,
                state = DsuFeatureState.fromWire(v.optString("state", "enabled")),
                domainId = v.optString("domain_id", ""),
                riskClass = runCatching { DsuRiskClass.valueOf(v.optString("risk_class", "low").uppercase()) }.getOrDefault(DsuRiskClass.LOW),
                minAppVersionCode = v.optInt("min_app_version_code", 100),
                dependencies = deps,
                killSwitchReason = optNullableString(v, "kill_switch_reason"),
                killSwitchExpiresAt = optNullableString(v, "kill_switch_expires_at")
            )
        }
        return out
    }

    private fun parseElements(obj: JSONObject?): Map<String, DsuElementConfig> {
        if (obj == null) return emptyMap()
        val out = mutableMapOf<String, DsuElementConfig>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val spec = DsuElementRegistry.elementSpec(id)
            // Never allow remote config to override native_only elements
            if (spec?.visibilitySupport == DsuVisibilitySupport.NATIVE_ONLY) continue
            val v = obj.optJSONObject(id) ?: continue
            val content = readSafeStringMap(v.optJSONObject("content"))
            val localized = mutableMapOf<String, Map<String, String>>()
            val locObj = v.optJSONObject("localized_content")
            if (locObj != null) {
                val locKeys = locObj.keys()
                while (locKeys.hasNext()) {
                    val lang = locKeys.next()
                    localized[lang.lowercase()] = readSafeStringMap(locObj.optJSONObject(lang))
                }
            }
            val presentation = readSafeStringMap(v.optJSONObject("presentation"))
            out[id] = DsuElementConfig(
                elementId = id,
                screenId = v.optString("screen_id", spec?.screenId.orEmpty()),
                category = DsuElementCategory.fromWire(v.optString("category", spec?.category?.wireValue ?: "text")),
                visibility = DsuVisibilityMode.fromWire(v.optString("visibility", "visible")),
                availability = DsuAvailabilityState.fromWire(v.optString("availability", "enabled")),
                visibilitySupport = spec?.visibilitySupport ?: DsuVisibilitySupport.CONFIGURABLE,
                content = content,
                localizedContent = localized,
                presentation = presentation,
                order = v.optInt("order", spec?.defaultOrder ?: 0),
                variantKey = optNullableString(v, "variant_key"),
                fallbackVisibility = DsuVisibilityMode.fromWire(v.optString("fallback_visibility", "visible")),
                actionId = optNullableString(v, "action_id")?.takeIf { it in DsuElementRegistry.ALLOWED_ACTION_IDS }
            )
        }
        return out
    }

    private fun parseVisibilityRules(arr: JSONArray?): List<DsuVisibilityRule> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DsuVisibilityRule>()
        for (i in 0 until arr.length().coerceAtMost(200)) {
            val v = arr.optJSONObject(i) ?: continue
            val elementId = v.optString("element_id", "").trim()
            val ruleId = v.optString("rule_id", "").trim()
            if (elementId.isBlank() || ruleId.isBlank()) continue
            val spec = DsuElementRegistry.elementSpec(elementId)
            if (spec?.visibilitySupport == DsuVisibilitySupport.NATIVE_ONLY) continue
            val condObj = v.optJSONObject("conditions") ?: continue
            val group = parseConditionGroup(condObj, v.optString("match_mode", "ALL"), 1) ?: continue
            if (!DsuConditionEvaluator.isValidGroup(group)) continue
            out.add(
                DsuVisibilityRule(
                    ruleId = ruleId,
                    elementId = elementId,
                    priority = v.optInt("priority", 100),
                    matchMode = v.optString("match_mode", "ALL"),
                    conditions = group,
                    outcomeVisibility = DsuVisibilityMode.fromWire(v.optString("outcome_visibility", "visible")),
                    conflictPolicy = DsuConflictPolicy.fromWire(v.optString("conflict_policy", "highest_priority")),
                    fallbackVisibility = DsuVisibilityMode.fromWire(v.optString("fallback_visibility", "visible"))
                )
            )
        }
        return out
    }

    internal fun parseConditionGroup(obj: JSONObject, defaultMatchMode: String, depth: Int): DsuConditionGroup? {
        if (depth > DSU_MAX_CONDITION_DEPTH) return null
        val mode = obj.optString("match_mode", defaultMatchMode).uppercase()
        val leaves = mutableListOf<DsuConditionLeaf>()
        val groups = mutableListOf<DsuConditionGroup>()

        val leafArr = obj.optJSONArray("leaves")
        if (leafArr != null) {
            for (i in 0 until leafArr.length().coerceAtMost(DSU_MAX_CONDITION_LEAVES)) {
                val l = leafArr.optJSONObject(i) ?: continue
                val field = l.optString("field", "").trim()
                val op = l.optString("operator", "").trim()
                if (!DsuConditionEvaluator.isSafeField(field) || op.lowercase() !in DsuConditionEvaluator.ALLOWED_OPERATORS) {
                    return null
                }
                val expectedValues = mutableListOf<String>()
                val valsArr = l.optJSONArray("values")
                if (valsArr != null) {
                    for (j in 0 until valsArr.length().coerceAtMost(20)) {
                        valsArr.optString(j).takeIf { it.isNotBlank() }?.let(expectedValues::add)
                    }
                }
                leaves.add(
                    DsuConditionLeaf(
                        field = field,
                        operator = op,
                        expectedValue = optNullableString(l, "value"),
                        expectedValues = expectedValues
                    )
                )
            }
        }
        val groupArr = obj.optJSONArray("groups")
        if (groupArr != null) {
            for (i in 0 until groupArr.length().coerceAtMost(8)) {
                val g = groupArr.optJSONObject(i) ?: continue
                val parsed = parseConditionGroup(g, "ALL", depth + 1) ?: return null
                groups.add(parsed)
            }
        }
        return DsuConditionGroup(matchMode = mode, leaves = leaves, groups = groups)
    }

    private fun parseTimers(obj: JSONObject?): Map<String, DsuTimerConfig> {
        if (obj == null) return emptyMap()
        val out = mutableMapOf<String, DsuTimerConfig>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val v = obj.optJSONObject(id) ?: continue
            val spec = DsuElementRegistry.timerSpec(id) ?: continue
            if (!spec.shippedInAndroid) continue
            val visCondObj = v.optJSONObject("visibility_conditions")
            val visCond = if (visCondObj != null && visCondObj.length() > 0) {
                parseConditionGroup(visCondObj, "ALL", 1)
            } else null

            val rawDuration = v.optInt("duration_seconds", spec.defaultDurationSeconds)
            val safeDuration = if (spec.allowDurationOverride && spec.backendExpiryAuthority != DsuTimerAuthority.SERVER_AUTHORITATIVE) {
                rawDuration.coerceIn(spec.minDurationSeconds, spec.maxDurationSeconds)
            } else {
                spec.defaultDurationSeconds
            }

            out[id] = DsuTimerConfig(
                timerId = id,
                screenId = spec.screenId,
                featureId = spec.featureId,
                shippedInAndroid = true,
                backendExpiryAuthority = spec.backendExpiryAuthority,
                allowDurationOverride = spec.allowDurationOverride,
                visibility = DsuVisibilityMode.fromWire(v.optString("visibility", "visible")),
                durationSeconds = safeDuration,
                displayFormat = DsuTimerFormat.fromWire(v.optString("display_format", spec.defaultDisplayFormat.wireValue)),
                warningEnabled = v.optBoolean("warning_enabled", true),
                warningThresholdSeconds = v.optInt("warning_threshold_seconds", spec.defaultWarningThresholdSeconds).coerceAtLeast(0),
                warningMessage = sanitizeText(v.optString("warning_message", ""), 180),
                expiryMessage = sanitizeText(v.optString("expiry_message", ""), 180),
                expiryActionId = optNullableString(v, "expiry_action_id")?.takeIf { it in spec.allowedExpiryActions },
                visibilityConditions = visCond,
                fallbackVisible = v.optBoolean("fallback_visible", true)
            )
        }
        return out
    }

    private fun parseNavigationItems(arr: JSONArray?): List<DsuNavigationItemConfig> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DsuNavigationItemConfig>()
        for (i in 0 until arr.length().coerceAtMost(24)) {
            val v = arr.optJSONObject(i) ?: continue
            val route = v.optString("route", "").trim()
            if (!DsuElementRegistry.isAllowedRoute(route)) continue
            val navId = v.optString("nav_id", "").trim()
            if (navId.isBlank()) continue
            out.add(
                DsuNavigationItemConfig(
                    navId = navId,
                    screenId = v.optString("screen_id", route),
                    navSurface = v.optString("nav_surface", "bottom_bar"),
                    route = route,
                    iconKey = v.optString("icon_key", "home"),
                    label = sanitizeText(v.optString("label", route), 28).ifBlank { route },
                    displayOrder = v.optInt("display_order", i),
                    isVisible = v.optBoolean("is_visible", true),
                    availability = DsuAvailabilityState.fromWire(v.optString("availability", "enabled")),
                    authRequired = v.optBoolean("auth_required", true),
                    minAppVersionCode = v.optInt("min_app_version_code", 100),
                    fallbackRoute = v.optString("fallback_route", "home").takeIf { DsuElementRegistry.isAllowedRoute(it) } ?: "home"
                )
            )
        }
        return out.sortedBy { it.displayOrder }
    }

    private fun parseRemotePages(arr: JSONArray?): List<DsuRemotePageDefinition> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DsuRemotePageDefinition>()
        for (i in 0 until arr.length().coerceAtMost(20)) {
            val v = arr.optJSONObject(i) ?: continue
            val pageId = v.optString("page_id", "").trim()
            val route = v.optString("route", "").trim()
            if (pageId.isBlank() || !DsuElementRegistry.isAllowedRoute(route)) continue
            val treeArr = v.optJSONArray("component_tree") ?: JSONArray()
            if (!checkTreeBounds(treeArr, 1, intArrayOf(0))) continue

            val envelopeObj = JSONObject()
                .put("schema_version", "1.0")
                .put("response_id", "page_$pageId")
                .put("content", treeArr)
                .put("actions", JSONArray())
            val blocks = DsuValidator.parseEnvelope(envelopeObj)?.content ?: emptyList()

            out.add(
                DsuRemotePageDefinition(
                    pageId = pageId,
                    schemaVersion = v.optString("schema_version", "2.0"),
                    capabilityVersion = v.optInt("capability_version", 1),
                    route = route,
                    title = sanitizeText(v.optString("title", pageId), 64).ifBlank { pageId },
                    accessPolicyRef = v.optString("access_policy_ref", "authenticated"),
                    blocks = blocks,
                    dataBindings = readSafeStringMap(v.optJSONObject("data_bindings")),
                    visibilityRules = parseVisibilityRules(v.optJSONArray("visibility_rules")),
                    fallbackPolicy = v.optString("fallback_policy", "hide_safely"),
                    minAppVersionCode = v.optInt("min_app_version_code", 100),
                    version = v.optInt("version", 1)
                )
            )
        }
        return out
    }

    internal fun checkTreeBounds(arr: JSONArray, depth: Int, nodeCounter: IntArray): Boolean {
        if (depth > DSU_MAX_TREE_DEPTH) return false
        for (i in 0 until arr.length()) {
            nodeCounter[0] += 1
            if (nodeCounter[0] > DSU_MAX_NODE_COUNT) return false
            val obj = arr.optJSONObject(i) ?: continue
            val children = obj.optJSONArray("children")
            if (children != null && !checkTreeBounds(children, depth + 1, nodeCounter)) return false
        }
        return true
    }

    private fun parseSecurityPolicies(obj: JSONObject?): Map<String, DsuSecurityPolicy> {
        if (obj == null) return emptyMap()
        val out = mutableMapOf<String, DsuSecurityPolicy>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val v = obj.optJSONObject(id) ?: continue
            out[id] = DsuSecurityPolicy(
                policyId = id,
                domainId = v.optString("domain_id", "security_policies"),
                riskClass = runCatching { DsuRiskClass.valueOf(v.optString("risk_class", "high").uppercase()) }.getOrDefault(DsuRiskClass.HIGH),
                revision = v.optInt("revision", 1),
                failClosedOnExpiry = v.optBoolean("fail_closed_on_expiry", false),
                issuedAt = optNullableString(v, "issued_at"),
                expiresAt = optNullableString(v, "expires_at"),
                rawPolicyJson = (v.optJSONObject("policy") ?: JSONObject()).toString()
            )
        }
        return out
    }

    private fun parseEmergencyControls(arr: JSONArray?): List<DsuEmergencyControl> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DsuEmergencyControl>()
        for (i in 0 until arr.length().coerceAtMost(25)) {
            val v = arr.optJSONObject(i) ?: continue
            val id = v.optString("control_id", "").trim()
            if (id.isBlank()) continue
            out.add(
                DsuEmergencyControl(
                    controlId = id,
                    controlType = v.optString("control_type", "global_maintenance"),
                    scopeType = v.optString("scope_type", "global"),
                    scopeId = v.optString("scope_id", "*"),
                    isActive = v.optBoolean("is_active", false),
                    title = sanitizeText(v.optString("title", "Maintenance Notice"), 80),
                    message = sanitizeText(v.optString("message", ""), 280),
                    startsAt = optNullableString(v, "starts_at"),
                    expiresAt = optNullableString(v, "expires_at")
                )
            )
        }
        return out
    }

    private fun parseAssets(obj: JSONObject?): Map<String, DsuContentAsset> {
        if (obj == null) return emptyMap()
        val out = mutableMapOf<String, DsuContentAsset>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val v = obj.optJSONObject(id) ?: continue
            val url = v.optString("public_url", "").trim()
            if (!isSafeHttpsUrl(url)) continue
            out[id] = DsuContentAsset(
                assetId = id,
                publicUrl = url,
                mimeType = v.optString("mime_type", "image/png"),
                byteSize = v.optLong("byte_size", 0L),
                sha256Hash = v.optString("sha256_hash", ""),
                altText = sanitizeText(v.optString("alt_text", ""), 120)
            )
        }
        return out
    }

    private fun parseWorkflows(arr: JSONArray?): List<DsuWorkflowSpec> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DsuWorkflowSpec>()
        for (i in 0 until arr.length().coerceAtMost(40)) {
            val v = arr.optJSONObject(i) ?: continue
            val key = v.optString("workflow_key", "").trim()
            if (key.isBlank()) continue
            val def = v.optJSONObject("definition") ?: JSONObject()
            val stepsArr = def.optJSONArray("steps") ?: JSONArray()
            val steps = mutableListOf<DsuWorkflowStep>()
            for (s in 0 until stepsArr.length().coerceAtMost(32)) {
                val st = stepsArr.optJSONObject(s) ?: continue
                val stepId = st.optString("step_id", st.optString("id", "step_$s"))
                val nextIds = mutableListOf<String>()
                val nextArr = st.optJSONArray("next")
                if (nextArr != null) {
                    for (n in 0 until nextArr.length()) {
                        nextArr.optString(n).takeIf { it.isNotBlank() }?.let(nextIds::add)
                    }
                }
                steps.add(
                    DsuWorkflowStep(
                        stepId = stepId,
                        actionId = optNullableString(st, "action_id"),
                        nextStepIds = nextIds,
                        timeoutMs = st.optInt("timeout_ms", 10_000).coerceIn(DsuWorkflowEngine.MIN_TIMEOUT_MS, DsuWorkflowEngine.MAX_TIMEOUT_MS),
                        maxRetries = st.optInt("max_retries", 2).coerceIn(0, DsuWorkflowEngine.MAX_RETRIES),
                        isTerminal = st.optBoolean("is_terminal", nextIds.isEmpty())
                    )
                )
            }
            val startId = def.optString("start_step_id", steps.firstOrNull()?.stepId.orEmpty())
            val spec = DsuWorkflowSpec(
                workflowKey = key,
                version = v.optInt("version", 1),
                authRequired = v.optBoolean("auth_required", true),
                guestAllowed = v.optBoolean("guest_allowed", false),
                startStepId = startId,
                steps = steps
            )
            // Keep workflows even if legacy simplified JSON omits step links; explicit step graphs are validated strictly
            if (steps.isEmpty() || DsuWorkflowEngine.validateWorkflow(spec).valid) {
                out.add(spec)
            }
        }
        return out
    }

    private fun readSafeStringMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.opt(k)
            if (v is String) {
                val safe = sanitizeText(v, 400)
                if (safe.isNotEmpty()) out[k] = safe
            }
        }
        return out
    }

    private fun readStringSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            arr.optString(i).trim().takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out
    }

    private fun optNullableString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key, "").takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }
}
