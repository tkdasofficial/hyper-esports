package org.heaven.messaging

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HNCMUnitAndRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var nm: NotificationManager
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
        HNCMLogger.customSink = null
        app = ApplicationProvider.getApplicationContext()
        context = app
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        context.deleteDatabase(HNCMDatabaseHelper.DEFAULT_DB_NAME)
        context.getSharedPreferences("heaven_hncm_device_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("heaven_hncm_preferences", Context.MODE_PRIVATE).edit().clear().commit()

        nm = context.getSystemService(NotificationManager::class.java)
        nm.cancelAll()

        dbHelper = HNCMDatabaseHelper(context)
        fakeTransport = FakeHNCMTransport()
        authProvider = FakeAuthProvider(userId = "user-1", accessToken = "token-1")
        config = HNCMConfiguration(
            supabaseUrl = "https://example.supabase.co",
            supabasePublishableKey = "sb_publishable_test_key",
            applicationId = "com.heaven.hyperesports",
            appVersion = "1.0.0-alpha",
            smallIconRes = android.R.drawable.ic_dialog_info,
            enableRealtimeSignal = false,
            enableLegacyNotificationsFallback = true
        )
        deviceManager = HNCMDeviceRegistrationManager(context, config, fakeTransport, authProvider)
        inboxManager = HNCMMessageInboxManager(dbHelper, maxItems = 100)
        ackManager = HNCMAcknowledgementManager(dbHelper, fakeTransport, deviceManager, authProvider)
        prefsManager = HNCMPreferencesManager(context, fakeTransport, deviceManager, authProvider)
        renderer = HNCMNotificationRenderer(context, config)
        renderer.ensureChannelsCreated()
        syncManager = HNCMMessageSyncManager(
            transport = fakeTransport,
            authProvider = authProvider,
            deviceManager = deviceManager,
            inboxManager = inboxManager,
            ackManager = ackManager,
            preferencesManager = prefsManager,
            notificationRenderer = renderer,
            renderNotifications = true,
            maxPagesPerSync = 5,
            enableLegacyNotificationsFallback = true
        )
    }

    @After
    fun tearDown() {
        HNCMLogger.customSink = null
        HNCM.resetForTesting()
        dbHelper.close()
    }

    private fun grantPostNotifications() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun denyPostNotifications() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun initialize_usesNoPersistentRealtimeByDefault_andCreatesChannels() {
        assertFalse(config.enableRealtimeSignal)
        assertFalse(HNCM.isInitialized())
        HNCM.initialize(context, config, authProvider)
        assertTrue(HNCM.isInitialized())
        // Re-init is a safe no-op
        HNCM.initialize(context, config, authProvider)
        assertTrue(HNCM.isInitialized())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertNotNull(nm.getNotificationChannel(HNCMConfiguration.CHANNEL_CLOUD_ANNOUNCEMENTS))
            assertNotNull(nm.getNotificationChannel(HNCMConfiguration.CHANNEL_TOURNAMENT_REMINDERS))
            assertNotNull(nm.getNotificationChannel(HNCMConfiguration.CHANNEL_ACCOUNT_WALLET_UPDATES))
        }
    }

    @Test
    fun deviceRegistration_keepsStableUuid_andRefreshesOnAccountSwitch() = runTest {
        val installId1 = deviceManager.getOrCreateInstallationId()
        val installId2 = deviceManager.getOrCreateInstallationId()
        assertEquals(installId1, installId2)
        assertNotEquals("user-1", installId1)

        fakeTransport.registerDeviceId = "dev-u1"
        assertTrue(deviceManager.registerDevice(true) is HNCMTransportResult.Success)
        assertEquals("dev-u1", deviceManager.getRegisteredDeviceId("user-1"))
        assertNull(deviceManager.getRegisteredDeviceId("user-2"))

        // Switch account -> clears stale owner mapping and registers under user-2 with same installation UUID
        authProvider.userId = "user-2"
        fakeTransport.registerDeviceId = "dev-u2"
        assertTrue(deviceManager.registerDevice(true) is HNCMTransportResult.Success)
        assertEquals("dev-u2", deviceManager.getRegisteredDeviceId("user-2"))
        assertEquals(installId1, deviceManager.getOrCreateInstallationId())
    }

    @Test
    fun permissionDeniedThenGranted_recoversAndAcksOnlyAfterDisplay() = runTest {
        val now = 1_700_000_000_000L
        fakeTransport.syncArray = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "m-recover")
                    .put("title", "Server Announcement")
                    .put("description", "Grand finals start tonight")
                    .put("category", "announcement")
                    .put("created_at", "2023-11-14T22:00:00Z")
            )
        }

        // 1. Permission DENIED -> message saved locally as FAILED_RETRY_PENDING, NOT posted, NOT ACKed!
        denyPostNotifications()
        val deniedRes = syncManager.syncMessages(nowEpochMillis = now, trigger = HNCMSyncTrigger.FIRST_LAUNCH)
        assertTrue(deniedRes is HNCMSyncResult.Success)
        deniedRes as HNCMSyncResult.Success
        assertEquals(0, deniedRes.newlyRenderedCount)
        assertEquals(1, deniedRes.blockedBySystemCount)
        assertEquals(0, shadowOf(nm).size())
        assertTrue(fakeTransport.ackedDeliveredIds.isEmpty())

        val storedAfterDeny = inboxManager.messages.value.single { it.id == "m-recover" }
        assertEquals(HNCMProcessingState.FAILED_RETRY_PENDING, storedAfterDeny.processingState)
        assertEquals("POST_NOTIFICATIONS_DENIED", storedAfterDeny.lastError)

        // 2. Permission GRANTED -> subsequent sync RECOVERS the previously downloaded message, posts it, and ACKs!
        grantPostNotifications()
        fakeTransport.syncArray = JSONArray() // Even if server returns empty page on retry!
        val retryRes = syncManager.syncMessages(nowEpochMillis = now + 5000L, trigger = HNCMSyncTrigger.FOREGROUND)
        assertTrue(retryRes is HNCMSyncResult.Success)
        retryRes as HNCMSyncResult.Success
        assertEquals(1, retryRes.newlyRenderedCount)
        assertEquals(1, shadowOf(nm).size())
        assertEquals(listOf("m-recover"), fakeTransport.ackedDeliveredIds)

        val storedAfterGrant = inboxManager.messages.value.single { it.id == "m-recover" }
        assertEquals(HNCMProcessingState.DISPLAYED, storedAfterGrant.processingState)
        assertTrue(storedAfterGrant.isDisplayed)
        assertFalse(storedAfterGrant.isRead) // Displayed != Read!

        // 3. Repeated launch sync must NEVER re-post the already displayed notification
        val repeatRes = syncManager.syncMessages(nowEpochMillis = now + 10_000L, trigger = HNCMSyncTrigger.APP_LAUNCH)
        assertTrue(repeatRes is HNCMSyncResult.Success)
        assertEquals(0, (repeatRes as HNCMSyncResult.Success).newlyRenderedCount)
        assertEquals(1, shadowOf(nm).size())
    }

    @Test
    fun legacyNotificationsFallback_postsSystemNotificationWhenHncmRpcMissing() = runTest {
        grantPostNotifications()
        fakeTransport.missingFunctions = setOf("hncm_register_device", "hncm_sync_messages")
        fakeTransport.legacyNotificationsArray = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "notif-legacy-1")
                    .put("category", "system")
                    .put("title", "Admin Broadcast")
                    .put("description", "Maintenance completed")
                    .put("is_read", false)
                    .put("created_at", "2023-11-14T22:10:00Z")
            )
        }

        val res = syncManager.syncMessages(trigger = HNCMSyncTrigger.APP_LAUNCH)
        assertTrue(res is HNCMSyncResult.Success)
        res as HNCMSyncResult.Success
        assertEquals(1, res.newlyRenderedCount)
        assertEquals(1, shadowOf(nm).size())
        // Does NOT call hncm_ack_delivery for legacy notifications
        assertTrue(fakeTransport.ackedDeliveredIds.isEmpty())
    }

    @Test
    fun crossSourceDeduplication_preventsDuplicateNotificationFromHncmAndNotifications() = runTest {
        grantPostNotifications()
        val title = "Season Finals Live"
        val desc = "Join lobby before 7 PM"

        fakeTransport.syncArray = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "hncm-1")
                    .put("title", title)
                    .put("description", desc)
                    .put("category", "announcement")
                    .put("created_at", "2023-11-14T22:10:00Z")
            )
        }
        fakeTransport.legacyNotificationsArray = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "notif-mirror-1")
                    .put("title", title)
                    .put("description", desc)
                    .put("category", "announcement")
                    .put("is_read", false)
                    .put("created_at", "2023-11-14T22:10:00Z")
            )
        }

        val res = syncManager.syncMessages(trigger = HNCMSyncTrigger.FOREGROUND)
        assertTrue(res is HNCMSyncResult.Success)
        assertEquals(1, (res as HNCMSyncResult.Success).newlyRenderedCount)
        assertEquals(1, shadowOf(nm).size())
    }

    @Test
    fun channelDisabled_blocksRenderAndMarksRetryPendingWithoutAck() = runTest {
        grantPostNotifications()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val disabled = NotificationChannel(
                HNCMConfiguration.CHANNEL_CLOUD_ANNOUNCEMENTS,
                "Cloud Announcements",
                NotificationManager.IMPORTANCE_NONE
            )
            nm.createNotificationChannel(disabled)
        }

        fakeTransport.syncArray = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "m-ch-off")
                    .put("title", "Blocked Channel Test")
                    .put("description", "Should stay pending")
                    .put("category", "announcement")
                    .put("created_at", "2023-11-14T22:12:00Z")
            )
        }

        val res = syncManager.syncMessages(trigger = HNCMSyncTrigger.FOREGROUND)
        assertTrue(res is HNCMSyncResult.Success)
        res as HNCMSyncResult.Success
        assertEquals(0, res.newlyRenderedCount)
        assertEquals(1, res.blockedBySystemCount)
        assertEquals(0, shadowOf(nm).size())
        assertTrue(fakeTransport.ackedDeliveredIds.isEmpty())
    }

    @Test
    fun multiplePendingMessages_allPostWithUniqueTags() = runTest {
        grantPostNotifications()
        fakeTransport.syncArray = JSONArray().apply {
            repeat(5) { idx ->
                put(
                    JSONObject()
                        .put("id", "m-multi-$idx")
                        .put("title", "Notice #$idx")
                        .put("description", "Body #$idx")
                        .put("category", "announcement")
                        .put("created_at", "2023-11-14T22:0$idx:00Z")
                )
            }
        }

        val res = syncManager.syncMessages(trigger = HNCMSyncTrigger.FIRST_LAUNCH)
        assertTrue(res is HNCMSyncResult.Success)
        assertEquals(5, (res as HNCMSyncResult.Success).newlyRenderedCount)
        assertEquals(5, shadowOf(nm).size())
        assertEquals(5, fakeTransport.ackedDeliveredIds.size)
    }

    @Test
    fun expiredMessages_areSkippedWithoutPostingOrAcking() = runTest {
        grantPostNotifications()
        val now = 1_700_000_000_000L
        fakeTransport.syncArray = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "m-expired")
                    .put("title", "Old Alert")
                    .put("description", "Expired body")
                    .put("category", "announcement")
                    .put("created_at", "2023-11-14T22:00:00Z")
                    .put("expires_at", "2023-11-14T22:10:00Z")
            )
            put(
                JSONObject()
                    .put("id", "m-active")
                    .put("title", "Fresh Alert")
                    .put("description", "Valid body")
                    .put("category", "announcement")
                    .put("created_at", "2023-11-14T22:12:00Z")
            )
        }

        val res = syncManager.syncMessages(nowEpochMillis = now, trigger = HNCMSyncTrigger.APP_LAUNCH)
        assertTrue(res is HNCMSyncResult.Success)
        assertEquals(1, (res as HNCMSyncResult.Success).newlyRenderedCount)
        assertEquals(1, shadowOf(nm).size())
        assertEquals(listOf("m-active"), fakeTransport.ackedDeliveredIds)
    }

    @Test
    fun networkFailure_surfacesTransientRetryableFailure() = runTest {
        fakeTransport.failNextRpc = HNCMTransportResult.Failure(
            message = "Offline",
            isTransientNetworkError = true
        )
        val res = syncManager.syncMessages(trigger = HNCMSyncTrigger.NETWORK_RESTORED)
        assertTrue(res is HNCMSyncResult.Failure)
        assertTrue((res as HNCMSyncResult.Failure).isTransientNetworkError)
    }

    @Test
    fun structuredLogger_redactsTokensAndSecrets() {
        val captured = mutableListOf<String>()
        HNCMLogger.customSink = { _, _, _, details -> captured += details }

        HNCMLogger.info("test_event", correlationId = "abc12345", details = "Authorization Bearer eyJ123.abc apikey=secret123")
        assertTrue(captured.single().contains("[REDACTED]"))
        assertFalse(captured.single().contains("eyJ123.abc"))
        assertFalse(captured.single().contains("secret123"))
    }

    @Test
    fun readState_isMonotonicAndIndependentOfDisplayedState() = runTest {
        val now = 1_700_000_000_000L
        val msg = HNCMMessage(
            id = "m-read",
            title = "Match Ready",
            description = "Room credentials posted",
            category = HNCMCategory.MATCHES,
            createdAtEpochMillis = now
        )
        inboxManager.upsertMessages("user-1", listOf(msg), now)
        inboxManager.markRendered("user-1", "m-read", now + 1000L)
        inboxManager.markAsRead("user-1", "m-read", now + 2000L)

        // Redelivered as unread -> stays READ and stays DISPLAYED
        inboxManager.upsertMessages("user-1", listOf(msg.copy(state = HNCMMessageState.AVAILABLE, readAtEpochMillis = null)), now + 3000L)
        val stored = inboxManager.messages.value.single { it.id == "m-read" }
        assertTrue(stored.isRead)
        assertTrue(stored.isDisplayed)
        assertEquals(HNCMProcessingState.DISPLAYED, stored.processingState)
    }

    @Test
    fun ackQueue_persistsOfflineAndFlushesAfterReconnect() = runTest {
        fakeTransport.registerDeviceId = "dev-1"
        deviceManager.registerDevice(true)

        fakeTransport.failNextRpc = HNCMTransportResult.Failure(
            message = "Offline",
            isTransientNetworkError = true
        )
        ackManager.enqueueDeliveryAck("user-1", "m-offline")
        assertEquals(0, ackManager.flushPendingAcks())
        assertEquals(1, ackManager.pendingCount("user-1"))

        fakeTransport.failNextRpc = null
        assertEquals(1, ackManager.flushPendingAcks())
        assertEquals(0, ackManager.pendingCount("user-1"))
        assertTrue(fakeTransport.ackedDeliveredIds.contains("m-offline"))
    }

    @Test
    fun sync_returnsUnauthorizedWhenUserMissing() = runTest {
        authProvider.userId = null
        val res = syncManager.syncMessages(trigger = HNCMSyncTrigger.APP_LAUNCH)
        assertTrue(res is HNCMSyncResult.Failure)
        assertTrue((res as HNCMSyncResult.Failure).isUnauthorized)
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
        assertFalse(prefs.copy(cloudNotificationsEnabled = false).allows(HNCMCategory.ANNOUNCEMENT))
    }

    @Test
    fun databaseUpgrade_v1ToV2_migratesColumnsBackfillsDisplayedAndCreatesIndex() = runTest {
        val dbName = "upgrade_test_hncm.db"
        context.deleteDatabase(dbName)

        // Create an exact v1 database (without v2 columns, without idx_hncm_msg_user_proc, without hncm_sync_cursors).
        val v1Db = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        v1Db.execSQL(
            """
            CREATE TABLE hncm_messages (
                message_id TEXT NOT NULL,
                user_id TEXT NOT NULL,
                content_key TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT NOT NULL,
                category TEXT NOT NULL,
                audience_type TEXT NOT NULL,
                state TEXT NOT NULL,
                deep_link TEXT,
                reference_type TEXT,
                reference_id TEXT,
                created_at INTEGER NOT NULL,
                expires_at INTEGER,
                synced_at INTEGER,
                read_at INTEGER,
                is_rendered INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (user_id, message_id)
            )
            """.trimIndent()
        )
        v1Db.execSQL("CREATE INDEX idx_hncm_msg_user_created ON hncm_messages (user_id, created_at DESC)")
        v1Db.execSQL("CREATE INDEX idx_hncm_msg_user_content ON hncm_messages (user_id, content_key)")
        v1Db.execSQL(
            """
            CREATE TABLE hncm_pending_acks (
                ack_id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id TEXT NOT NULL,
                device_id TEXT NOT NULL,
                message_id TEXT NOT NULL,
                ack_type TEXT NOT NULL,
                attempts INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                UNIQUE(user_id, device_id, message_id, ack_type)
            )
            """.trimIndent()
        )
        v1Db.execSQL(
            """
            CREATE TABLE hncm_read_keys (
                user_id TEXT NOT NULL,
                content_key TEXT NOT NULL,
                read_at INTEGER NOT NULL,
                PRIMARY KEY (user_id, content_key)
            )
            """.trimIndent()
        )
        v1Db.execSQL(
            """
            INSERT INTO hncm_messages (
                message_id, user_id, content_key, title, description, category,
                audience_type, state, created_at, synced_at, is_rendered
            ) VALUES (
                'v1-shown', 'user-1', 'key-1', 'Old Shown', 'Already alerted', 'announcement',
                'all_users', 'synced', 1700000000000, 1700000005000, 1
            )
            """.trimIndent()
        )
        v1Db.execSQL(
            """
            INSERT INTO hncm_messages (
                message_id, user_id, content_key, title, description, category,
                audience_type, state, created_at, synced_at, is_rendered
            ) VALUES (
                'v1-pending', 'user-1', 'key-2', 'Old Pending', 'Not alerted yet', 'announcement',
                'all_users', 'synced', 1700000010000, NULL, 0
            )
            """.trimIndent()
        )
        v1Db.version = 1
        v1Db.close()

        val upgradedHelper = HNCMDatabaseHelper(context, dbName)
        try {
            val upgradedInbox = HNCMMessageInboxManager(upgradedHelper, maxItems = 100)
            val loaded = upgradedInbox.loadForUser("user-1")
            assertEquals(2, loaded.size)

            val shown = loaded.first { it.id == "v1-shown" }
            assertEquals(HNCMProcessingState.DISPLAYED, shown.processingState)
            assertEquals(1700000005000L, shown.displayedAtEpochMillis)
            assertTrue(shown.isRendered)

            val pending = loaded.first { it.id == "v1-pending" }
            assertEquals(HNCMProcessingState.PENDING, pending.processingState)
            assertNull(pending.displayedAtEpochMillis)
            assertFalse(pending.isRendered)

            val pendingList = upgradedInbox.getPendingDisplayMessages("user-1", nowEpochMillis = 1700000020000L)
            assertEquals(listOf("v1-pending"), pendingList.map { it.id })

            upgradedInbox.setSyncCursor("user-1", HNCMMessage.SOURCE_HNCM, "2026-12-27T00:00:00Z", "v1-pending")
            val cursor = upgradedInbox.getSyncCursor("user-1", HNCMMessage.SOURCE_HNCM)
            assertEquals("2026-12-27T00:00:00Z", cursor?.lastCreatedAtIso)
            assertEquals("v1-pending", cursor?.lastMessageId)

            val hasProcIndex = upgradedHelper.readableDatabase.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = 'idx_hncm_msg_user_proc'",
                null
            ).use { it.moveToFirst() }
            assertTrue(hasProcIndex)
        } finally {
            upgradedHelper.close()
            context.deleteDatabase(dbName)
        }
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
        var syncArray: JSONArray = JSONArray()
        var legacyNotificationsArray: JSONArray = JSONArray()
        var missingFunctions: Set<String> = emptySet()
        var failNextRpc: HNCMTransportResult.Failure? = null
        val ackedDeliveredIds = mutableListOf<String>()
        val ackedReadIds = mutableListOf<String>()

        override suspend fun rpc(functionName: String, params: JSONObject): HNCMTransportResult<String> {
            failNextRpc?.let { return it }
            if (functionName in missingFunctions) {
                return HNCMTransportResult.Failure("Missing function", httpStatusCode = 404, isNotFoundOrMissingFunction = true)
            }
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
            if (functionName in missingFunctions) {
                return HNCMTransportResult.Failure("Missing function", httpStatusCode = 404, isNotFoundOrMissingFunction = true)
            }
            return when (functionName) {
                "hncm_register_device" -> HNCMTransportResult.Success(
                    JSONObject()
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
            if (functionName in missingFunctions) {
                return HNCMTransportResult.Failure("Missing function", httpStatusCode = 404, isNotFoundOrMissingFunction = true)
            }
            return when (functionName) {
                "hncm_sync_messages" -> HNCMTransportResult.Success(syncArray)
                else -> HNCMTransportResult.Success(JSONArray())
            }
        }

        override suspend fun getArray(pathWithQuery: String): HNCMTransportResult<JSONArray> {
            failNextRpc?.let { return it }
            return if (pathWithQuery.startsWith("notifications")) {
                HNCMTransportResult.Success(legacyNotificationsArray)
            } else {
                HNCMTransportResult.Success(JSONArray())
            }
        }
    }
}
