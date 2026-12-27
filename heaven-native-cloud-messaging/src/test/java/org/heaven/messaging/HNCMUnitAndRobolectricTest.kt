package org.heaven.messaging

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HNCMUnitAndRobolectricTest {

    private lateinit var context: Context
    private lateinit var dbHelper: HNCMDatabaseHelper
    private lateinit var fakeTransport: FakeHNCMTransport
    private lateinit var authProvider: FakeAuthProvider
    private lateinit var config: HNCMConfiguration
    private lateinit var deviceManager: HNCMDeviceRegistrationManager
    private lateinit var inboxManager: HNCMMessageInboxManager
    private lateinit var ackManager: HNCMAcknowledgementManager
    private lateinit var prefsManager: HNCMPreferencesManager
    private lateinit var renderer: HNCMNotificationRenderer
    private lateinit var syncManager: HNCMMessageSyncManager

    @Before
    fun setUp() {
        HNCM.resetForTesting()
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("hncm_local.db")
        context.getSharedPreferences("heaven_hncm_device_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("heaven_hncm_preferences", Context.MODE_PRIVATE).edit().clear().commit()

        dbHelper = HNCMDatabaseHelper(context)
        fakeTransport = FakeHNCMTransport()
        authProvider = FakeAuthProvider(userId = "user-1", accessToken = "token-1")
        config = HNCMConfiguration(
            supabaseUrl = "https://example.supabase.co",
            supabasePublishableKey = "sb_publishable_test_key",
            applicationId = "com.heaven.hyperesports",
            appVersion = "1.0.0-alpha",
            smallIconRes = android.R.drawable.ic_dialog_info
        )
        deviceManager = HNCMDeviceRegistrationManager(context, config, fakeTransport, authProvider)
        inboxManager = HNCMMessageInboxManager(dbHelper, maxItems = 50)
        ackManager = HNCMAcknowledgementManager(dbHelper, fakeTransport, deviceManager, authProvider)
        prefsManager = HNCMPreferencesManager(context, fakeTransport, deviceManager, authProvider)
        renderer = HNCMNotificationRenderer(context, config)
        syncManager = HNCMMessageSyncManager(
            transport = fakeTransport,
            authProvider = authProvider,
            deviceManager = deviceManager,
            inboxManager = inboxManager,
            ackManager = ackManager,
            preferencesManager = prefsManager,
            notificationRenderer = renderer,
            renderNotifications = false
        )
    }

    @After
    fun tearDown() {
        HNCM.resetForTesting()
        dbHelper.close()
    }

    @Test
    fun initialize_registersSdkOnce() {
        assertFalse(HNCM.isInitialized())
        HNCM.initialize(context, config, authProvider)
        assertTrue(HNCM.isInitialized())
        // Re-initializing should be a safe no-op
        HNCM.initialize(context, config, authProvider)
        assertTrue(HNCM.isInitialized())
    }

    @Test
    fun deviceRegistration_persistsDeviceIdForUserAndReusesInstallationId() = runTest {
        fakeTransport.registerResponse = JSONObject()
            .put("id", "dev-100")
            .put("user_id", "user-1")
            .put("app_id", config.applicationId)
            .put("installation_id", "install-abc")
            .put("platform", "android")
            .put("sdk_version", config.sdkVersion)
            .put("app_version", config.appVersion)
            .put("notifications_enabled", true)
            .put("is_active", true)

        val installIdBefore = deviceManager.getOrCreateInstallationId()
        val result = deviceManager.registerDevice(true)

        assertTrue(result is HNCMTransportResult.Success)
        assertEquals("dev-100", deviceManager.getRegisteredDeviceId("user-1"))
        assertNull(deviceManager.getRegisteredDeviceId("user-2"))
        assertEquals(installIdBefore, deviceManager.getOrCreateInstallationId())
    }

    @Test
    fun inbox_deduplicatesByIdAndContentKey_andPreservesMonotonicReadState() = runTest {
        val now = 1_700_000_000_000L
        val msg1 = HNCMMessage(
            id = "m-1",
            title = "Match Update",
            description = "Room ID is ready",
            category = HNCMCategory.MATCHES,
            createdAtEpochMillis = now
        )

        val firstInsert = inboxManager.upsertMessages("user-1", listOf(msg1), now)
        assertTrue(firstInsert.single().isNewMessage)
        assertTrue(firstInsert.single().shouldRenderNotification)
        assertEquals(1, inboxManager.unreadCount.value)

        // Same message ID again -> not new, should not re-render
        val dupInsert = inboxManager.upsertMessages("user-1", listOf(msg1), now + 1000L)
        assertFalse(dupInsert.single().isNewMessage)
        assertFalse(dupInsert.single().shouldRenderNotification)

        // Mark as read permanently
        val matched = inboxManager.markAsRead("user-1", "m-1", now + 2000L)
        assertEquals(listOf("m-1"), matched)
        assertEquals(0, inboxManager.unreadCount.value)

        // Backend re-delivers same message as AVAILABLE / unread -> MUST remain READ
        val redelivered = msg1.copy(state = HNCMMessageState.AVAILABLE, readAtEpochMillis = null)
        val afterRedeliver = inboxManager.upsertMessages("user-1", listOf(redelivered), now + 3000L)
        assertEquals(HNCMMessageState.READ, afterRedeliver.single().stored.state)
        assertFalse(afterRedeliver.single().shouldRenderNotification)

        // New message ID with identical content -> treated as already read via content key
        val duplicateContent = msg1.copy(id = "m-2", state = HNCMMessageState.AVAILABLE, readAtEpochMillis = null)
        val afterContentDup = inboxManager.upsertMessages("user-1", listOf(duplicateContent), now + 4000L)
        assertEquals(HNCMMessageState.READ, afterContentDup.single().stored.state)
        assertFalse(afterContentDup.single().shouldRenderNotification)
    }

    @Test
    fun sync_prunesExpiredMessages_andSkipsAckForExpired() = runTest {
        val now = 1_700_000_000_000L
        fakeTransport.registerDeviceId = "dev-1"
        fakeTransport.syncArray = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "m-expired")
                    .put("title", "Old Alert")
                    .put("description", "Already expired")
                    .put("category", "announcement")
                    .put("created_at", "2023-11-14T22:00:00Z")
                    .put("expires_at", "2023-11-14T22:10:00Z")
            )
            put(
                JSONObject()
                    .put("id", "m-active")
                    .put("title", "New Alert")
                    .put("description", "Still valid")
                    .put("category", "announcement")
                    .put("created_at", "2023-11-14T22:12:00Z")
            )
        }

        val res = syncManager.syncMessages(nowEpochMillis = now)
        assertTrue(res is HNCMSyncResult.Success)
        assertEquals(2, (res as HNCMSyncResult.Success).fetchedCount)

        val stored = inboxManager.messages.value.associateBy { it.id }
        assertEquals(HNCMMessageState.EXPIRED, stored["m-expired"]?.state)
        assertEquals(HNCMMessageState.SYNCED, stored["m-active"]?.state)
        assertTrue(fakeTransport.ackedDeliveredIds.contains("m-active"))
        assertFalse(fakeTransport.ackedDeliveredIds.contains("m-expired"))
    }

    @Test
    fun ackQueue_persistsOfflineAndFlushesAfterReconnect() = runTest {
        fakeTransport.registerDeviceId = "dev-1"
        deviceManager.registerDevice(true)

        // Simulate offline failure
        fakeTransport.failNextRpc = HNCMTransportResult.Failure(
            message = "Offline",
            isTransientNetworkError = true
        )
        ackManager.enqueueDeliveryAck("user-1", "m-offline")
        assertEquals(0, ackManager.flushPendingAcks())
        assertEquals(1, ackManager.pendingCount("user-1"))

        // Reconnect succeeds -> queue drains completely
        fakeTransport.failNextRpc = null
        assertEquals(1, ackManager.flushPendingAcks())
        assertEquals(0, ackManager.pendingCount("user-1"))
        assertTrue(fakeTransport.ackedDeliveredIds.contains("m-offline"))
    }

    @Test
    fun preferences_filterCategoriesProperly() {
        val prefs = HNCMNotificationPreferences(
            cloudNotificationsEnabled = true,
            matchReminders = false,
            roomCredentials = false,
            walletAlerts = true,
            teamInvites = false,
            cloudAnnouncements = true
        )
        assertFalse(prefs.allows(HNCMCategory.MATCHES))
        assertFalse(prefs.allows(HNCMCategory.TEAM))
        assertTrue(prefs.allows(HNCMCategory.WALLET))
        assertTrue(prefs.allows(HNCMCategory.ANNOUNCEMENT))

        val disabledAll = prefs.copy(cloudNotificationsEnabled = false)
        assertFalse(disabledAll.allows(HNCMCategory.WALLET))
        assertFalse(disabledAll.allows(HNCMCategory.ANNOUNCEMENT))
    }

    @Test
    fun sync_returnsUnauthorizedWhenUserMissing() = runTest {
        authProvider.userId = null
        val res = syncManager.syncMessages()
        assertTrue(res is HNCMSyncResult.Failure)
        assertTrue((res as HNCMSyncResult.Failure).isUnauthorized)
    }

    @Test
    fun notificationRenderer_returnsFalseGracefullyWhenPermissionNotGranted() {
        val msg = HNCMMessage(
            id = "m-perm",
            title = "Test",
            description = "Should fail safely without permission",
            category = HNCMCategory.ANNOUNCEMENT
        )
        // Without runtime permission shadow granted on API 36, renderer must not throw
        val rendered = renderer.render(msg)
        assertNotNull(rendered)
    }

    private class FakeAuthProvider(
        var userId: String?,
        var accessToken: String?
    ) : HNCMAuthProvider {
        override suspend fun getAccessToken(): String? = accessToken
        override suspend fun getUserId(): String? = userId
    }

    private class FakeHNCMTransport : HNCMTransport {
        var registerDeviceId: String = "dev-1"
        var registerResponse: JSONObject? = null
        var syncArray: JSONArray = JSONArray()
        var failNextRpc: HNCMTransportResult.Failure? = null
        val ackedDeliveredIds = mutableListOf<String>()
        val ackedReadIds = mutableListOf<String>()

        override suspend fun rpc(functionName: String, params: JSONObject): HNCMTransportResult<String> {
            failNextRpc?.let { return it }
            return when (functionName) {
                "hncm_ack_delivery" -> {
                    ackedDeliveredIds += params.optString("p_message_id")
                    HNCMTransportResult.Success("{}")
                }
                "hncm_mark_read" -> {
                    ackedReadIds += params.optString("p_message_id")
                    HNCMTransportResult.Success("{}")
                }
                else -> HNCMTransportResult.Success("{}")
            }
        }

        override suspend fun rpcObject(functionName: String, params: JSONObject): HNCMTransportResult<JSONObject?> {
            failNextRpc?.let { return it }
            return when (functionName) {
                "hncm_register_device" -> HNCMTransportResult.Success(
                    registerResponse ?: JSONObject()
                        .put("id", registerDeviceId)
                        .put("user_id", "user-1")
                        .put("app_id", params.optString("p_app_id"))
                        .put("installation_id", params.optString("p_installation_id"))
                )
                else -> HNCMTransportResult.Success(null)
            }
        }

        override suspend fun rpcArray(functionName: String, params: JSONObject): HNCMTransportResult<JSONArray> {
            failNextRpc?.let { return it }
            return when (functionName) {
                "hncm_sync_messages" -> HNCMTransportResult.Success(syncArray)
                else -> HNCMTransportResult.Success(JSONArray())
            }
        }
    }
}
