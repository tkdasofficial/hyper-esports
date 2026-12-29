package com.example

import com.example.data.dsu.DSU_CLIENT_CAPABILITIES
import com.example.data.dsu.DsuBundleEnvelope
import com.example.data.dsu.DsuBundleValidator
import com.example.data.dsu.DsuConditionEvaluator
import com.example.data.dsu.DsuConditionGroup
import com.example.data.dsu.DsuConditionLeaf
import com.example.data.dsu.DsuConflictPolicy
import com.example.data.dsu.DsuCryptoVerifier
import com.example.data.dsu.DsuElementRegistry
import com.example.data.dsu.DsuEvalContext
import com.example.data.dsu.DsuRuntimeManager
import com.example.data.dsu.DsuRuntimeState
import com.example.data.dsu.DsuTimerConfig
import com.example.data.dsu.DsuTimerFormat
import com.example.data.dsu.DsuTimerManager
import com.example.data.dsu.DsuVerificationStatus
import com.example.data.dsu.DsuVisibilityMode
import com.example.data.dsu.DsuVisibilityRule
import com.example.data.dsu.DsuWorkflowEngine
import com.example.data.dsu.DsuWorkflowSpec
import com.example.data.dsu.DsuWorkflowStep
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DsuFoundationUnitTest {

    private fun baseEnvelope(
        payloadRaw: String = """{"schema_version":"2.0","bundle_version":2,"elements":{}}""",
        bundleVersion: Int = 2,
        expiresAt: String? = "2099-01-01T00:00:00Z",
        algorithm: String = DsuCryptoVerifier.ALG_NONE,
        keyStatus: String = "none",
        keyPem: String? = null,
        signatureBase64: String? = null,
        checksum: String = DsuCryptoVerifier.sha256Hex(payloadRaw),
        minAppVersionCode: Int = 100,
        requiredCaps: Set<String> = DSU_CLIENT_CAPABILITIES
    ) = DsuBundleEnvelope(
        bundleId = "test_bundle_v$bundleVersion",
        bundleVersion = bundleVersion,
        schemaVersion = "2.0",
        minAppSchemaVersion = "1.0",
        minAppVersionCode = minAppVersionCode,
        maxAppVersionCode = null,
        minAndroidApi = 24,
        requiredCapabilities = requiredCaps,
        optionalCapabilities = emptySet(),
        issuedAt = "2026-12-29T00:00:00Z",
        expiresAt = expiresAt,
        publishedAt = "2026-12-29T00:00:00Z",
        rolloutPercentage = 100,
        parentBundleVersion = null,
        rolledBackFromVersion = null,
        changeSummary = "Unit test bundle",
        integrityChecksum = checksum,
        signatureAlgorithm = algorithm,
        signingKeyId = if (keyPem != null) "key_test_1" else null,
        signingKeyStatus = keyStatus,
        signingPublicKeyPem = keyPem,
        signatureBase64 = signatureBase64,
        payloadRaw = payloadRaw
    )

    @Test
    fun verify_rejectsTamperedChecksum() {
        val env = baseEnvelope(checksum = "0".repeat(64))
        val out = DsuCryptoVerifier.verifyBundleEnvelope(env, currentAppliedVersion = 1)
        assertFalse(out.accepted)
        assertEquals(DsuVerificationStatus.REJECTED_CHECKSUM_MISMATCH, out.status)
    }

    @Test
    fun verify_ecdsaP256_acceptsValidAndRejectsInvalidOrRevoked() {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()

        val payload = """{"schema_version":"2.0","bundle_version":3,"elements":{}}"""
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(kp.private)
        signer.update(payload.toByteArray(Charsets.UTF_8))
        val sigB64 = Base64.getEncoder().encodeToString(signer.sign())
        val pem = "-----BEGIN PUBLIC KEY-----\n${Base64.getEncoder().encodeToString(kp.public.encoded)}\n-----END PUBLIC KEY-----"
        val decoder: (String) -> ByteArray = { Base64.getDecoder().decode(it) }

        // Valid signature accepted
        val valid = DsuCryptoVerifier.verifyBundleEnvelope(
            envelope = baseEnvelope(
                payloadRaw = payload,
                bundleVersion = 3,
                algorithm = DsuCryptoVerifier.ALG_ECDSA_P256_SHA256,
                keyStatus = "active",
                keyPem = pem,
                signatureBase64 = sigB64
            ),
            currentAppliedVersion = 1,
            allowUnsignedBaseline = false,
            base64Decoder = decoder
        )
        assertTrue(valid.accepted)
        assertEquals(DsuVerificationStatus.SIGNATURE_VERIFIED, valid.status)

        // Forged/corrupted signature rejected
        val forged = DsuCryptoVerifier.verifyBundleEnvelope(
            envelope = baseEnvelope(
                payloadRaw = payload,
                bundleVersion = 3,
                algorithm = DsuCryptoVerifier.ALG_ECDSA_P256_SHA256,
                keyStatus = "active",
                keyPem = pem,
                signatureBase64 = Base64.getEncoder().encodeToString("forged".toByteArray())
            ),
            currentAppliedVersion = 1,
            allowUnsignedBaseline = false,
            base64Decoder = decoder
        )
        assertFalse(forged.accepted)
        assertEquals(DsuVerificationStatus.REJECTED_SIGNATURE_INVALID, forged.status)

        // Revoked key rejected
        val revoked = DsuCryptoVerifier.verifyBundleEnvelope(
            envelope = baseEnvelope(
                payloadRaw = payload,
                bundleVersion = 3,
                algorithm = DsuCryptoVerifier.ALG_ECDSA_P256_SHA256,
                keyStatus = "revoked",
                keyPem = pem,
                signatureBase64 = sigB64
            ),
            currentAppliedVersion = 1,
            allowUnsignedBaseline = false,
            base64Decoder = decoder
        )
        assertFalse(revoked.accepted)
        assertEquals(DsuVerificationStatus.REJECTED_KEY_REVOKED, revoked.status)
    }

    @Test
    fun verify_rejectsExpiredAndDowngradedBundles() {
        val expired = DsuCryptoVerifier.verifyBundleEnvelope(
            baseEnvelope(expiresAt = "2020-01-01T00:00:00Z"),
            currentAppliedVersion = 1
        )
        assertFalse(expired.accepted)
        assertEquals(DsuVerificationStatus.REJECTED_EXPIRED, expired.status)

        val downgrade = DsuCryptoVerifier.verifyBundleEnvelope(
            baseEnvelope(bundleVersion = 2),
            currentAppliedVersion = 5
        )
        assertFalse(downgrade.accepted)
        assertEquals(DsuVerificationStatus.REJECTED_DOWNGRADE, downgrade.status)
    }

    @Test
    fun validator_checksCompatibilityUrlsAndUnsafePatterns() {
        assertFalse(DsuBundleValidator.isCompatible(baseEnvelope(minAppVersionCode = 999), appVersionCode = 100, androidApi = 35))
        assertFalse(DsuBundleValidator.isCompatible(baseEnvelope(requiredCaps = setOf("future_unshipped_cap")), appVersionCode = 100, androidApi = 35))
        assertTrue(DsuBundleValidator.isCompatible(baseEnvelope(), appVersionCode = 100, androidApi = 35))

        assertTrue(DsuBundleValidator.isSafeHttpsUrl("https://example.supabase.co/storage/v1/object/public/banner.png"))
        assertFalse(DsuBundleValidator.isSafeHttpsUrl("http://insecure.example.com/a.png"))
        assertFalse(DsuBundleValidator.isSafeHttpsUrl("javascript:alert(1)"))

        assertTrue(DsuBundleValidator.containsUnsafeCodePattern("<script>alert(1)</script>"))
        assertTrue(DsuBundleValidator.containsUnsafeCodePattern("DROP TABLE public.wallets"))
        assertEquals("", DsuBundleValidator.sanitizeText("javascript:void(0)"))

        // Oversized tree rejected
        val deepTree = JSONArray().put(JSONObject().put("children", JSONArray().put(JSONObject().put("children", JSONArray().put(JSONObject().put("children", JSONArray().put(JSONObject().put("children", JSONArray().put(JSONObject().put("children", JSONArray().put(JSONObject().put("children", JSONArray()))))))))))))
        assertFalse(DsuBundleValidator.checkTreeBounds(deepTree, 1, intArrayOf(0)))
    }

    @Test
    fun validator_neverAllowsHidingNativeOnlyElements() {
        val raw = """
            {
              "schema_version": "2.0",
              "bundle_version": 2,
              "elements": {
                "auth.legal_links": {"visibility": "hidden", "availability": "disabled"},
                "home.title": {"visibility": "visible", "content": {"text": "Arena"}}
              }
            }
        """.trimIndent()
        val parsed = DsuBundleValidator.parsePayload(raw)
        assertNotNull(parsed)
        assertFalse(parsed!!.elements.containsKey("auth.legal_links"))
        assertEquals("Arena", parsed.elements["home.title"]?.content?.get("text"))

        val runtime = DsuRuntimeState(payload = parsed)
        val legalResolved = DsuRuntimeManager.resolveElement(runtime, "auth.legal_links")
        assertTrue(legalResolved.isVisible)
        assertTrue(legalResolved.isEnabled)
    }

    @Test
    fun conditionEvaluator_supportsAllAnyPriorityDenyWinsAndRejectsUnsafeFields() {
        val ruleHide = DsuVisibilityRule(
            ruleId = "r_hide_restricted",
            elementId = "wallet.add_funds_button",
            priority = 10,
            conditions = DsuConditionGroup(
                matchMode = "ALL",
                leaves = listOf(
                    DsuConditionLeaf("account.authenticated", "eq", "true"),
                    DsuConditionLeaf("account.status", "in", expectedValues = listOf("restricted", "frozen"))
                )
            ),
            outcomeVisibility = DsuVisibilityMode.HIDDEN,
            conflictPolicy = DsuConflictPolicy.DENY_WINS
        )
        val ruleAllow = ruleHide.copy(
            ruleId = "r_allow_beta",
            priority = 5,
            conditions = DsuConditionGroup("ANY", leaves = listOf(DsuConditionLeaf("segment.cohort", "in", expectedValues = listOf("beta")))),
            outcomeVisibility = DsuVisibilityMode.VISIBLE,
            conflictPolicy = DsuConflictPolicy.DENY_WINS
        )
        val res = DsuConditionEvaluator.evaluateRulesForElement(
            rules = listOf(ruleAllow, ruleHide),
            baseVisibility = DsuVisibilityMode.VISIBLE,
            fallbackVisibility = DsuVisibilityMode.VISIBLE,
            context = DsuEvalContext(isAuthenticated = true, accountStatus = "restricted", cohortTags = setOf("beta"))
        )
        assertEquals(DsuVisibilityMode.HIDDEN, res.visibility)
        assertEquals("r_hide_restricted", res.matchedRuleId)

        assertFalse(DsuConditionEvaluator.isSafeField("secret.api_key"))
        assertFalse(DsuConditionEvaluator.isSafeField("runtime.exec"))
        assertTrue(DsuConditionEvaluator.isSafeField("payment.status"))
    }

    @Test
    fun workflowEngine_detectsCyclesUnreachableStepsAndUnknownActions() {
        val valid = DsuWorkflowSpec(
            workflowKey = "test_ok",
            version = 1,
            authRequired = true,
            guestAllowed = false,
            startStepId = "s1",
            steps = listOf(
                DsuWorkflowStep("s1", "search_matches", listOf("s2")),
                DsuWorkflowStep("s2", null, emptyList(), isTerminal = true)
            )
        )
        assertTrue(DsuWorkflowEngine.validateWorkflow(valid).valid)

        val cyclic = valid.copy(
            steps = listOf(
                DsuWorkflowStep("s1", "search_matches", listOf("s2")),
                DsuWorkflowStep("s2", "unknown_shell_exec", listOf("s1")),
                DsuWorkflowStep("orphan", null, emptyList(), isTerminal = true)
            )
        )
        val res = DsuWorkflowEngine.validateWorkflow(cyclic)
        assertFalse(res.valid)
        assertTrue(res.errors.any { it.startsWith("cycle_detected:") })
        assertTrue(res.errors.any { it.startsWith("unknown_action:") })
        assertTrue(res.errors.any { it.startsWith("unreachable_step:orphan") })
    }

    @Test
    fun timerManager_enforcesPaymentTimerInvariantAndBounds() {
        val remoteTimers = mapOf(
            DsuTimerManager.TIMER_PAYMENT_ORDER_EXPIRY to DsuTimerConfig(
                timerId = DsuTimerManager.TIMER_PAYMENT_ORDER_EXPIRY,
                screenId = "payment_order",
                featureId = "hspvrs_manual_upi",
                visibility = DsuVisibilityMode.HIDDEN,
                durationSeconds = 9999, // MUST be ignored!
                displayFormat = DsuTimerFormat.SECONDS
            ),
            DsuTimerManager.TIMER_OTP_RESEND_COOLDOWN to DsuTimerConfig(
                timerId = DsuTimerManager.TIMER_OTP_RESEND_COOLDOWN,
                screenId = "auth",
                featureId = "auth_email_otp",
                visibility = DsuVisibilityMode.VISIBLE,
                durationSeconds = 5, // Below 30s min -> clamped to 30s
                displayFormat = DsuTimerFormat.SECONDS
            )
        )
        val pay = DsuTimerManager.resolveTimer(DsuTimerManager.TIMER_PAYMENT_ORDER_EXPIRY, remoteTimers, DsuEvalContext())
        assertFalse(pay.isVisible)
        assertTrue(pay.isServerAuthoritative)
        assertFalse(pay.canClientPauseOrExtend)
        assertEquals(120, pay.effectiveDurationSeconds)

        val otp = DsuTimerManager.resolveTimer(DsuTimerManager.TIMER_OTP_RESEND_COOLDOWN, remoteTimers, DsuEvalContext())
        assertEquals(30, otp.effectiveDurationSeconds)

        assertEquals("02:00", DsuTimerManager.formatRemaining(120, DsuTimerFormat.MM_SS))
        assertEquals("01:02:03", DsuTimerManager.formatRemaining(3723, DsuTimerFormat.HH_MM_SS))
        assertEquals("45s", DsuTimerManager.formatRemaining(45, DsuTimerFormat.SECONDS))
    }

    @Test
    fun elementRegistry_hasUniqueIdsAndCompleteCoverageReport() {
        assertEquals(DsuElementRegistry.screens.size, DsuElementRegistry.screens.map { it.screenId }.toSet().size)
        assertEquals(DsuElementRegistry.elements.size, DsuElementRegistry.elements.map { it.elementId }.toSet().size)
        assertEquals(DsuElementRegistry.timers.size, DsuElementRegistry.timers.map { it.timerId }.toSet().size)

        val report = DsuElementRegistry.exportCoverageReport()
        assertTrue(report.totalScreens >= 25)
        assertTrue(report.totalElements >= 70)
        assertTrue(report.nativeOnlyElements >= 5)
        assertEquals(3, report.shippedTimers)
        assertEquals(1, report.futureTimers)
    }

    @Test
    fun filterCatalog_parsesSanitizesAndMatchesRemoteRules() {
        val rawJson = JSONObject()
            .put(
                "home_quick_filters",
                JSONObject()
                    .put("group_id", "home_quick_filters")
                    .put("screen_id", "home")
                    .put("display_name", "Home Quick Filters")
                    .put("default_option_id", "ALL")
                    .put("is_visible", true)
                    .put("is_enabled", true)
                    .put(
                        "options",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("option_id", "ALL")
                                    .put("label", "All")
                                    .put("display_order", 1)
                                    .put("is_default", true)
                                    .put("rule", JSONObject().put("all", true))
                            )
                            .put(
                                JSONObject()
                                    .put("option_id", "UNDER_50")
                                    .put("label", "Under ₹50")
                                    .put("display_order", 2)
                                    .put("rule", JSONObject().put("max_entry_fee", 50).put("game_mode", "BR"))
                            )
                            .put(
                                JSONObject()
                                    .put("option_id", "BAD_SCRIPT")
                                    .put("label", "<script>alert(1)</script>")
                                    .put("display_order", 3)
                                    .put("rule", JSONObject().put("free_only", true))
                            )
                    )
            )

        val parsed = com.example.data.dsu.DsuFilterCatalog.parseCatalog(rawJson)
        val home = parsed["home_quick_filters"]
        assertNotNull(home)
        // Unsafe script label rejected cleanly
        assertEquals(listOf("ALL", "UNDER_50"), home!!.visibleOptions().map { it.optionId })

        val rule = home.visibleOptions().first { it.optionId == "UNDER_50" }.rule
        val cheapBr = com.example.data.model.Tournament(
            id = "t1", title = "Cheap BR", gameMode = com.example.data.model.GameMode.BR,
            matchType = com.example.data.model.MatchType.SQUAD, status = com.example.data.model.TournamentStatus.UPCOMING,
            entryFee = 30, prizePool = 500, totalSlots = 48, filledSlots = 10, scheduleText = "Today",
            mapName = "Bermuda", description = "", rules = emptyList(), prizeDistribution = emptyList()
        )
        val priceyBr = cheapBr.copy(id = "t2", entryFee = 100)
        val cheapCs = cheapBr.copy(id = "t3", gameMode = com.example.data.model.GameMode.CS)
        assertTrue(rule.matchesTournament(cheapBr))
        assertFalse(rule.matchesTournament(priceyBr))
        assertFalse(rule.matchesTournament(cheapCs))

        // Game-mode compatibility respected for Search filters
        val squadRule = com.example.data.dsu.DsuFilterCatalog.builtInDefaults["search_match_type_filters"]!!
            .options.first { it.optionId == "SQUAD" }.rule
        assertTrue(squadRule.isCompatibleWithGameMode(com.example.data.model.GameMode.BR))
        assertTrue(squadRule.isCompatibleWithGameMode(com.example.data.model.GameMode.CS))
        assertFalse(squadRule.isCompatibleWithGameMode(com.example.data.model.GameMode.LW))
    }
}
