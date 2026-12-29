package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.dsu.DsuBundleStore
import com.example.data.dsu.DsuBundleValidator
import com.example.data.dsu.DsuCryptoVerifier
import com.example.data.dsu.DsuVerificationStatus
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DsuRuntimeRobolectricTest {

    private lateinit var context: Context
    private lateinit var store: DsuBundleStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = DsuBundleStore(context)
        store.clearAllForTesting()
    }

    @After
    fun tearDown() {
        store.clearAllForTesting()
    }

    private fun makeEnvelopeJson(version: Int): String {
        val payload = JSONObject()
            .put("schema_version", "2.0")
            .put("bundle_version", version)
            .put("elements", JSONObject())
            .toString()
        val sha = DsuCryptoVerifier.sha256Hex(payload)
        return JSONObject()
            .put("bundle_id", "hyper_dsu_bundle_v$version")
            .put("bundle_version", version)
            .put("schema_version", "2.0")
            .put("min_app_schema_version", "1.0")
            .put("min_app_version_code", 100)
            .put("min_android_api", 24)
            .put("required_capabilities", org.json.JSONArray().put("element_registry_v1"))
            .put("integrity_checksum", sha)
            .put("signature_algorithm", "NONE")
            .put("expires_at", "2099-01-01T00:00:00Z")
            .put("payload_raw", payload)
            .toString()
    }

    @Test
    fun store_savesAtomicallyAndPrunesToFiveSnapshots() {
        for (v in 1..7) {
            val raw = makeEnvelopeJson(v)
            val env = DsuBundleValidator.parseEnvelope(JSONObject(raw))!!
            assertTrue(store.saveVerifiedBundle(raw, env, DsuVerificationStatus.CHECKSUM_VERIFIED, v * 1000L))
        }
        val versions = store.listSnapshotVersions()
        assertEquals(listOf(7, 6, 5, 4, 3), versions)

        val loaded = store.loadActiveOrRecoverSnapshot(appVersionCode = 100, androidApi = 36)
        assertNotNull(loaded)
        assertEquals(7, loaded!!.first.bundleVersion)
    }

    @Test
    fun store_recoversFromCorruptedActiveFileUsingPreviousSnapshot() {
        val raw1 = makeEnvelopeJson(1)
        val raw2 = makeEnvelopeJson(2)
        store.saveVerifiedBundle(raw1, DsuBundleValidator.parseEnvelope(JSONObject(raw1))!!, DsuVerificationStatus.CHECKSUM_VERIFIED, 1000L)
        store.saveVerifiedBundle(raw2, DsuBundleValidator.parseEnvelope(JSONObject(raw2))!!, DsuVerificationStatus.CHECKSUM_VERIFIED, 2000L)

        // Simulate disk corruption of active_lkg.json
        val activeFile = File(context.filesDir, "dsu_bundles/active_lkg.json")
        activeFile.writeText("{corrupted-json")

        val recovered = store.loadActiveOrRecoverSnapshot(appVersionCode = 100, androidApi = 36)
        assertNotNull(recovered)
        assertEquals(2, recovered!!.first.bundleVersion)
    }

    @Test
    fun store_rollbackRestoresPreviousSnapshot() {
        val raw1 = makeEnvelopeJson(1)
        val raw2 = makeEnvelopeJson(2)
        store.saveVerifiedBundle(raw1, DsuBundleValidator.parseEnvelope(JSONObject(raw1))!!, DsuVerificationStatus.CHECKSUM_VERIFIED, 1000L)
        store.saveVerifiedBundle(raw2, DsuBundleValidator.parseEnvelope(JSONObject(raw2))!!, DsuVerificationStatus.CHECKSUM_VERIFIED, 2000L)

        val rolled = store.rollbackToPreviousSnapshot(currentVersion = 2, appVersionCode = 100, androidApi = 36)
        assertNotNull(rolled)
        assertEquals(1, rolled!!.first.bundleVersion)
    }

    @Test
    fun store_installHashIsStableSha256() {
        val h1 = store.getOrCreateAnonymousInstallHash()
        val h2 = store.getOrCreateAnonymousInstallHash()
        assertEquals(64, h1.length)
        assertEquals(h1, h2)
    }

    @Test
    fun store_savesAndLoadsLiveFilterCatalogAtomically() {
        val raw = JSONObject()
            .put(
                "home_quick_filters",
                JSONObject()
                    .put("group_id", "home_quick_filters")
                    .put("screen_id", "home")
                    .put("display_name", "Home Quick Filters")
                    .put(
                        "options",
                        org.json.JSONArray().put(
                            JSONObject()
                                .put("option_id", "FREE_ENTRY")
                                .put("label", "Free Entry")
                                .put("display_order", 1)
                                .put("rule", JSONObject().put("free_only", true))
                        )
                    )
            )
            .toString()

        assertTrue(store.saveLiveFilters(raw))
        val loaded = store.loadLiveFilters()
        assertEquals(1, loaded["home_quick_filters"]?.visibleOptions()?.size)
        assertEquals("Free Entry", loaded["home_quick_filters"]?.visibleOptions()?.first()?.label)
    }
}
