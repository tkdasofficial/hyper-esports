package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.dus.DUS_MAX_PAYLOAD_BYTES
import com.example.data.dus.DusRepository
import com.example.data.dus.DusValidator
import com.example.data.model.LegalPage
import com.example.data.supabase.SupabaseRealtimeClient
import com.example.data.supabase.SupabaseRestClient
import com.example.ui.components.SafeMarkdownParser
import com.example.ui.screens.LegalUiState
import com.example.ui.screens.PrivacyPolicyScreen
import com.example.ui.screens.TermsScreen
import com.example.ui.theme.HyperEsportsTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LegalPagesDsuRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun termsScreen_keepsStaticHeaderUnchangedRegardlessOfBackendTitle() {
        var backClicked = false
        var supportClicked = false
        val published = LegalPage(
            pageType = "TERMS_OF_SERVICE",
            title = "Remote Override Title Should Be Ignored",
            content = "## Eligibility\nPlayers must be **18+**.\n\n- Play fair\n- Respect rules\n\nSee [Help Center](https://hyperesports.example/help) or mailto:support@hyperesports.example\n<script>alert('xss')</script>",
            version = "2.1",
            publishedAt = "28 Dec 2026",
            revision = 3
        )

        composeRule.setContent {
            HyperEsportsTheme {
                TermsScreen(
                    staticStateOverride = LegalUiState.Published(published),
                    onBack = { backClicked = true },
                    onOpenSupport = { supportClicked = true }
                )
            }
        }

        // Static header stays exact & independent of DUS backend title
        composeRule.onNodeWithTag("legal_static_header").assertIsDisplayed()
        composeRule.onNodeWithTag("legal_header_title").assertTextEquals("Terms of Service")
        composeRule.onNodeWithText("Remote Override Title Should Be Ignored").assertDoesNotExist()

        // Both header actions work
        composeRule.onNodeWithTag("topbar_back_button").performClick()
        composeRule.onNodeWithTag("topbar_support_button").performClick()
        assertTrue(backClicked)
        assertTrue(supportClicked)

        // Content renders formatted Markdown without raw symbols or script text
        composeRule.onNodeWithText("VERSION 2.1").assertIsDisplayed()
        composeRule.onNodeWithText("Eligibility").assertIsDisplayed()
        composeRule.onNodeWithText("Play fair").assertIsDisplayed()
        composeRule.onNodeWithText("## Eligibility").assertDoesNotExist()
        composeRule.onNodeWithText("alert('xss')", substring = true).assertDoesNotExist()
    }

    @Test
    fun privacyScreen_emptyStateDisplaysStaticHeaderAndNoContentAvailable() {
        composeRule.setContent {
            HyperEsportsTheme {
                PrivacyPolicyScreen(
                    staticStateOverride = LegalUiState.Empty,
                    onBack = {},
                    onOpenSupport = {}
                )
            }
        }

        composeRule.onNodeWithTag("legal_header_title").assertTextEquals("Privacy Policy")
        composeRule.onNodeWithTag("legal_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("No content available").assertIsDisplayed()
        composeRule.onNodeWithTag("legal_refresh_button").assertIsDisplayed()
    }

    @Test
    fun termsScreen_offlineFallbackShowsSavedCopyAndBanner() {
        val cached = LegalPage(
            pageType = "TERMS_OF_SERVICE",
            title = "Terms of Service",
            content = "## Cached Section\nSaved offline copy remains readable.",
            version = "1.4",
            publishedAt = "27 Dec 2026",
            revision = 2,
            isFromCache = true
        )

        composeRule.setContent {
            HyperEsportsTheme {
                TermsScreen(
                    staticStateOverride = LegalUiState.Published(
                        page = cached,
                        isOfflineFallback = true,
                        syncError = "No internet connection"
                    ),
                    onBack = {},
                    onOpenSupport = {}
                )
            }
        }

        composeRule.onNodeWithTag("legal_header_title").assertTextEquals("Terms of Service")
        composeRule.onNodeWithTag("legal_offline_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Saved offline copy remains readable.").assertIsDisplayed()
    }

    @Test
    fun privacyScreen_errorWithoutCacheDisplaysRetryButton() {
        var retried = false
        composeRule.setContent {
            HyperEsportsTheme {
                PrivacyPolicyScreen(
                    staticStateOverride = LegalUiState.Error("Unable to reach server"),
                    onRefresh = { retried = true },
                    onBack = {},
                    onOpenSupport = {}
                )
            }
        }

        composeRule.onNodeWithTag("legal_header_title").assertTextEquals("Privacy Policy")
        composeRule.onNodeWithTag("legal_error_state").assertIsDisplayed()
        composeRule.onNodeWithText("Unable to reach server").assertIsDisplayed()
        composeRule.onNodeWithTag("legal_retry_button").performScrollTo().performClick()
        assertTrue(retried)
    }

    @Test
    fun dusRepository_cachesVersionsRecoversBackupAndIsolatesBothPages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("hyper_dus_cache", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val repo = DusRepository(
            context = context,
            restClient = SupabaseRestClient(tokenProvider = { null }),
            tokenProvider = { null }
        )

        val tosV1 = LegalPage(
            pageType = "TERMS_OF_SERVICE",
            title = "Terms",
            content = "## Terms v1\nOriginal content.",
            version = "1.0",
            publishedAt = "27 Dec 2026",
            revision = 1
        )
        val tosV2 = tosV1.copy(content = "## Terms v2\nUpdated content.", version = "2.0", revision = 2)
        val privacyV1 = LegalPage(
            pageType = "PRIVACY_POLICY",
            title = "Privacy",
            content = "## Privacy v1\nWe protect your data.",
            version = "1.0",
            publishedAt = "27 Dec 2026",
            revision = 1
        )

        assertTrue(repo.saveCachedLegalPage(tosV1))
        assertTrue(repo.saveCachedLegalPage(privacyV1))
        assertTrue(repo.saveCachedLegalPage(tosV2))

        // Active cache has v2; backup snapshot retains v1
        assertEquals("2.0", repo.loadCachedLegalPage("TERMS_OF_SERVICE")?.version)
        assertEquals("1.0", repo.loadBackupLegalPage("TERMS_OF_SERVICE")?.version)

        // Blank or oversized payloads are rejected without overwriting valid cache
        assertFalse(repo.saveCachedLegalPage(tosV2.copy(content = "   ", revision = 3)))
        assertFalse(repo.saveCachedLegalPage(tosV2.copy(content = "x".repeat(DUS_MAX_PAYLOAD_BYTES + 1), revision = 3)))
        assertEquals("2.0", repo.loadCachedLegalPage("TERMS_OF_SERVICE")?.version)

        // Corrupt primary entry recovers automatically from valid backup snapshot
        prefs.edit().putString("legal_page_active_TERMS_OF_SERVICE", "{corrupted_json").commit()
        val recovered = repo.loadCachedLegalPage("TERMS_OF_SERVICE")
        assertNotNull(recovered)
        assertEquals("1.0", recovered?.version)
        assertTrue(recovered?.isFromCache == true)

        // Confirmed unpublish clears active Terms cache WITHOUT touching Privacy cache or leaking backup
        repo.clearActiveCachedLegalPage("TERMS_OF_SERVICE")
        assertNull(repo.loadCachedLegalPage("TERMS_OF_SERVICE"))
        assertEquals("1.0", repo.loadCachedLegalPage("PRIVACY_POLICY")?.version)
        assertEquals("1.0", repo.loadBackupLegalPage("TERMS_OF_SERVICE")?.version)
    }

    @Test
    fun dusValidator_parsesLegalPagesMetadataSafely() {
        val raw = JSONObject(
            """
            {
              "schema_version": "1.0",
              "min_app_schema_version": "1.0",
              "configuration_version": 2,
              "legal_pages": {
                "TERMS_OF_SERVICE": {"version": "2.0", "revision": 4, "is_published": true, "updated_at": "2026-12-28T10:00:00Z"},
                "PRIVACY_POLICY": {"version": "1.0", "revision": 1, "is_published": false},
                "UNEXPECTED_TYPE": {"version": "9.9", "revision": 99, "is_published": true}
              }
            }
            """.trimIndent()
        )

        val cfg = DusValidator.parseClientConfig(raw)
        assertNotNull(cfg)
        assertEquals(2, cfg!!.legalPages.size)
        assertEquals(4, cfg.legalPages["TERMS_OF_SERVICE"]?.revision)
        assertTrue(cfg.legalPages["TERMS_OF_SERVICE"]?.isPublished == true)
        assertFalse(cfg.legalPages["PRIVACY_POLICY"]?.isPublished == true)
        assertNull(cfg.legalPages["UNEXPECTED_TYPE"])
    }

    @Test
    fun safeMarkdownParser_supportsSafeLinksAndBlocksDangerousSchemes() {
        val spans = SafeMarkdownParser.parseInline(
            "Visit [Portal](https://hyperesports.example/terms), [Bad](javascript:alert(1)), [Http](http://insecure.test), or mailto:help@hyperesports.example."
        )
        assertTrue(spans.any { it.text == "Portal" && it.linkUrl == "https://hyperesports.example/terms" })
        assertTrue(spans.any { it.text == "Bad" && it.linkUrl == null })
        assertTrue(spans.any { it.text == "Http" && it.linkUrl == null })
        assertTrue(spans.any { it.text == "mailto:help@hyperesports.example" && it.linkUrl == "mailto:help@hyperesports.example" })
        assertFalse(spans.any { it.text.contains("javascript:") })
    }

    @Test
    fun realtimeClient_subscribesToLegalPagesTable() {
        assertTrue("legal_pages" in SupabaseRealtimeClient.SUBSCRIBED_TABLES)
        assertTrue("dynamic_ui_configurations" in SupabaseRealtimeClient.SUBSCRIBED_TABLES)
    }
}
