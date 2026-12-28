package com.example

import com.example.data.dsu.BannerKind
import com.example.data.dsu.DSU_MAX_PAYLOAD_BYTES
import com.example.data.dsu.DsuBlock
import com.example.data.dsu.DsuValidator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DsuValidatorTest {

    @Test
    fun schemaCompatibility_acceptsEqualOrHigherAndRejectsNewerMin() {
        assertTrue(DsuValidator.isSchemaCompatible(minAppSchemaVersion = "1.0", clientSchemaVersion = "1.0"))
        assertTrue(DsuValidator.isSchemaCompatible(minAppSchemaVersion = "1.0", clientSchemaVersion = "1.2"))
        assertTrue(DsuValidator.isSchemaCompatible(minAppSchemaVersion = "1.0", clientSchemaVersion = "2.0"))
        assertFalse(DsuValidator.isSchemaCompatible(minAppSchemaVersion = "1.1", clientSchemaVersion = "1.0"))
        assertFalse(DsuValidator.isSchemaCompatible(minAppSchemaVersion = "2.0", clientSchemaVersion = "1.9"))
        assertFalse(DsuValidator.isSchemaCompatible(minAppSchemaVersion = "invalid", clientSchemaVersion = "1.0"))
    }

    @Test
    fun routeAllowlist_allowsSafeRoutesAndBlocksInjectionOrTraversal() {
        val sampleUuid = "123e4567-e89b-12d3-a456-426614174000"
        assertTrue(DsuValidator.isRouteAllowed("wallet"))
        assertTrue(DsuValidator.isRouteAllowed("player_details"))
        assertTrue(DsuValidator.isRouteAllowed("settings"))
        assertTrue(DsuValidator.isRouteAllowed("notifications"))
        assertTrue(DsuValidator.isRouteAllowed("tournament_details/$sampleUuid"))
        assertTrue(DsuValidator.isRouteAllowed("transaction_details/$sampleUuid"))
        assertTrue(DsuValidator.isRouteAllowed("team_details/$sampleUuid"))

        assertFalse(DsuValidator.isRouteAllowed(""))
        assertFalse(DsuValidator.isRouteAllowed("javascript:alert(1)"))
        assertFalse(DsuValidator.isRouteAllowed("wallet/../admin"))
        assertFalse(DsuValidator.isRouteAllowed("tournament_details/not-a-uuid"))
        assertFalse(DsuValidator.isRouteAllowed("unknown_internal_route"))
    }

    @Test
    fun externalUrlValidation_allowsOnlyHttps() {
        assertTrue(DsuValidator.isSafeExternalUrl("https://hyperesports.example/help"))
        assertTrue(DsuValidator.isSafeExternalUrl("https://example.com:8443/support"))
        assertFalse(DsuValidator.isSafeExternalUrl("http://insecure.example/help"))
        assertFalse(DsuValidator.isSafeExternalUrl("javascript:void(0)"))
        assertFalse(DsuValidator.isSafeExternalUrl("intent://foo"))
    }

    @Test
    fun parseEnvelope_rejectsOversizedPayload() {
        val huge = "a".repeat(DSU_MAX_PAYLOAD_BYTES + 10)
        val raw = """{"schema_version":"1.0","content":[{"type":"paragraph","text":"$huge"}]}"""
        assertNull(DsuValidator.parseEnvelope(raw))
    }

    @Test
    fun parseEnvelope_handlesUnknownComponentGracefully() {
        val raw = """
            {
              "schema_version": "1.0",
              "response_id": "r-1",
              "content": [
                {"type": "heading", "text": "Hello"},
                {"type": "future_widget_xyz", "text": "ignore"},
                {"type": "info_banner", "title": "Tip", "text": "Stay safe"}
              ]
            }
        """.trimIndent()

        val env = DsuValidator.parseEnvelope(raw)
        assertNotNull(env)
        assertEquals(3, env!!.content.size)
        assertTrue(env.content[0] is DsuBlock.Heading)
        assertTrue(env.content[1] is DsuBlock.UnsupportedFallback)
        assertEquals("future_widget_xyz", (env.content[1] as DsuBlock.UnsupportedFallback).rawType)
        val banner = env.content[2] as DsuBlock.Banner
        assertEquals(BannerKind.INFO, banner.kind)
        assertEquals("Tip", banner.title)
    }

    @Test
    fun parseEnvelope_parsesStructuredBlocksAndFiltersUnsafeActions() {
        val uuid = "123e4567-e89b-12d3-a456-426614174000"
        val raw = """
            {
              "schema_version": "1.0",
              "metadata": {"configuration_version": 4},
              "content": [
                {
                  "type": "match_list",
                  "items": [
                    {
                      "id": "$uuid",
                      "title": "Evening BR Solo",
                      "game_mode": "BR",
                      "team_format": "Solo",
                      "entry_fee": 20,
                      "prize_pool": 500,
                      "max_slots": 48,
                      "filled_slots": 12,
                      "available_slots": 36,
                      "registration_open": true,
                      "status": "upcoming"
                    }
                  ]
                },
                {
                  "type": "wallet_card",
                  "total_balance": 250.5,
                  "deposit_balance": 100.5,
                  "winning_balance": 150.0
                },
                {
                  "type": "payment_card",
                  "order_id": "$uuid",
                  "order_code": "HYP-1001",
                  "amount": 100,
                  "status": "expired",
                  "attempts": 2,
                  "sla_label": "15 mins"
                },
                {
                  "type": "table",
                  "headers": ["Mode", "Fee"],
                  "rows": [["BR", "₹20"], ["CS", "₹50"]]
                },
                {
                  "type": "checklist",
                  "items": [{"text": "Verify UID", "checked": true}, "Join room"]
                },
                {
                  "type": "workflow_card",
                  "workflow_key": "password_change",
                  "title": "Change Password",
                  "data": {"auth_provider": "google", "min_length": 8}
                }
              ],
              "actions": [
                {"label": "Open Wallet", "route": "wallet", "style": "primary"},
                {"label": "Bad Action", "route": "javascript:alert(1)", "style": "secondary"}
              ]
            }
        """.trimIndent()

        val env = DsuValidator.parseEnvelope(raw)
        assertNotNull(env)
        assertEquals(4, env!!.configurationVersion)
        assertEquals(6, env.content.size)

        val matchList = env.content[0] as DsuBlock.MatchList
        assertEquals(1, matchList.items.size)
        assertEquals("Evening BR Solo", matchList.items[0].title)
        assertEquals(36, matchList.items[0].availableSlots)

        val wallet = env.content[1] as DsuBlock.WalletCard
        assertEquals(250.5, wallet.totalBalance, 0.001)

        val payment = env.content[2] as DsuBlock.PaymentCard
        assertEquals("HYP-1001", payment.orderCode)
        assertEquals(2, payment.attempts)

        val table = env.content[3] as DsuBlock.Table
        assertEquals(listOf("Mode", "Fee"), table.headers)
        assertEquals(2, table.rows.size)

        val checklist = env.content[4] as DsuBlock.Checklist
        assertEquals("Verify UID" to true, checklist.items[0])
        assertEquals("Join room" to false, checklist.items[1])

        val workflow = env.content[5] as DsuBlock.WorkflowCard
        assertEquals("password_change", workflow.workflowKey)
        assertEquals("google", workflow.authProvider)
        assertEquals(8, workflow.minLength)

        assertEquals(1, env.actions.size)
        assertEquals("wallet", env.actions[0].route)
    }

    @Test
    fun parseClientConfig_rejectsIncompatibleVersionAndFiltersUntrustedRoutes() {
        val incompatible = JSONObject(
            """{"schema_version":"2.0","min_app_schema_version":"2.0","configuration_version":5}"""
        )
        assertNull(DsuValidator.parseClientConfig(incompatible))

        val valid = JSONObject(
            """
            {
              "schema_version": "1.0",
              "min_app_schema_version": "1.0",
              "configuration_version": 3,
              "config": {
                "assistant_title": "Support Assistant",
                "welcome_subtitle": "Ready to help",
                "composer_placeholder": "Ask anything...",
                "footer_caption": "Verified guides",
                "starter_cards": [
                  {"title": "Matches", "subtitle": "Find open slots", "prompt": "show matches"}
                ],
                "starter_prompts": ["show matches", "my wallet"],
                "allowed_routes": ["wallet", "evil_route", "player_details"]
              },
              "supported_components": ["paragraph", "unknown_x", "match_list"],
              "feature_flags": {"dus_enabled": true, "inline_feedback": false}
            }
            """.trimIndent()
        )
        val cfg = DsuValidator.parseClientConfig(valid, fromCache = true)
        assertNotNull(cfg)
        assertEquals(3, cfg!!.configurationVersion)
        assertTrue(cfg.isFromCache)
        assertEquals("Ready to help", cfg.welcomeSubtitle)
        assertEquals(1, cfg.starterCards.size)
        assertEquals(setOf("wallet", "player_details"), cfg.allowedRoutes)
        assertEquals(setOf("paragraph", "match_list"), cfg.supportedComponents)
        // Live backend feature flag key stays "dus_enabled" for compatibility
        assertTrue(cfg.isFlagEnabled("dus_enabled", false))
        assertFalse(cfg.isFlagEnabled("inline_feedback", true))
    }
}
