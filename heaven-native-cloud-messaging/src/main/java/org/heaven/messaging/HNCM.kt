package org.heaven.messaging

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * HEAVEN Native Cloud Messaging SDK (HNCM SDK) public entry point.
 *
 * Designed as a reusable, HEAVEN-owned native messaging SDK backed by Supabase
 * (PostgREST + RLS + Realtime + WorkManager) — zero FCM, Firebase, or third-party push SDKs.
 *
 * Delivery semantics (important Android constraint):
 * - Foreground: authenticated Supabase Realtime signal + immediate incremental RPC sync.
 * - Background: best-effort WorkManager sync with network constraints & exponential backoff.
 * - Force-stopped apps: Android blocks execution until the user reopens the app.
 */
object HNCM {

    private val lock = Any()
    private val sdkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var runtime: HNCMRuntime? = null

    private val _emptyMessages = MutableStateFlow<List<HNCMMessage>>(emptyList())
    private val _emptyUnread = MutableStateFlow(0)
    private val _emptyPrefs = MutableStateFlow(HNCMNotificationPreferences())
    private val _emptyConnection = MutableStateFlow(HNCMConnectionState.DISCONNECTED)

    @JvmStatic
    fun initialize(
        context: Context,
        configuration: HNCMConfiguration,
        authProvider: HNCMAuthProvider
    ) {
        synchronized(lock) {
            if (runtime != null) return
            val appContext = context.applicationContext
            val dbHelper = HNCMDatabaseHelper(appContext)
            val transport = HNCMSupabaseTransport(
                baseUrl = configuration.supabaseUrl,
                publishableKey = configuration.supabasePublishableKey,
                authProvider = authProvider
            )
            val deviceManager = HNCMDeviceRegistrationManager(
                context = appContext,
                configuration = configuration,
                transport = transport,
                authProvider = authProvider
            )
            val inboxManager = HNCMMessageInboxManager(
                dbHelper = dbHelper,
                maxItems = configuration.maxInboxItems
            )
            val ackManager = HNCMAcknowledgementManager(
                dbHelper = dbHelper,
                transport = transport,
                deviceManager = deviceManager,
                authProvider = authProvider
            )
            val preferencesManager = HNCMPreferencesManager(
                context = appContext,
                transport = transport,
                deviceManager = deviceManager,
                authProvider = authProvider
            )
            val notificationRenderer = HNCMNotificationRenderer(appContext, configuration)
            notificationRenderer.ensureChannelsCreated()

            val retryManager = HNCMRetryRecoveryManager(appContext, configuration)
            val syncManager = HNCMMessageSyncManager(
                transport = transport,
                authProvider = authProvider,
                deviceManager = deviceManager,
                inboxManager = inboxManager,
                ackManager = ackManager,
                preferencesManager = preferencesManager,
                notificationRenderer = notificationRenderer
            )
            val realtimeManager = HNCMRealtimeConnectionManager(
                configuration = configuration,
                authProvider = authProvider
            )
            var signalJob: Job? = null
            val connectivityManager = HNCMNetworkConnectivityManager(appContext) {
                realtimeManager.onNetworkRestored()
                retryManager.enqueueImmediateSync()
                sdkScope.launch { syncManager.syncMessages() }
            }

            signalJob = sdkScope.launch {
                var debounceJob: Job? = null
                realtimeManager.syncSignals.collect {
                    debounceJob?.cancel()
                    debounceJob = sdkScope.launch {
                        delay(350L)
                        syncManager.syncMessages()
                    }
                }
            }

            connectivityManager.start()

            runtime = HNCMRuntime(
                configuration = configuration,
                authProvider = authProvider,
                deviceManager = deviceManager,
                inboxManager = inboxManager,
                ackManager = ackManager,
                preferencesManager = preferencesManager,
                notificationRenderer = notificationRenderer,
                retryManager = retryManager,
                syncManager = syncManager,
                realtimeManager = realtimeManager,
                connectivityManager = connectivityManager,
                signalJob = signalJob
            )
        }
    }

    @JvmStatic
    fun isInitialized(): Boolean = runtime != null

    internal fun maxSyncRetriesOrDefault(): Int = runtime?.configuration?.maxSyncRetries ?: 3

    suspend fun registerDevice(): HNCMTransportResult<HNCMDeviceRegistration> {
        val rt = runtime ?: return HNCMTransportResult.Failure("HNCM SDK is not initialized.")
        return rt.deviceManager.registerDevice(rt.preferencesManager.getCurrent().cloudNotificationsEnabled)
    }

    suspend fun syncMessages(): HNCMSyncResult {
        val rt = runtime ?: return HNCMSyncResult.Failure("HNCM SDK is not initialized.")
        return rt.syncManager.syncMessages()
    }

    suspend fun updateNotificationPreferences(
        preferences: HNCMNotificationPreferences
    ): HNCMTransportResult<HNCMNotificationPreferences> {
        val rt = runtime ?: return HNCMTransportResult.Failure("HNCM SDK is not initialized.")
        return rt.preferencesManager.updatePreferences(preferences, syncToBackend = true)
    }

    suspend fun markAsRead(messageId: String): List<String> {
        val rt = runtime ?: return emptyList()
        val userId = rt.authProvider.getUserId()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val matchedIds = rt.inboxManager.markAsRead(userId, messageId)
        for (id in matchedIds) {
            rt.ackManager.enqueueReadAck(userId, id)
            rt.notificationRenderer.cancel(id)
        }
        rt.ackManager.flushPendingAcks()
        return matchedIds
    }

    fun startForegroundSession() {
        val rt = runtime ?: return
        rt.realtimeManager.connect()
        rt.retryManager.schedulePeriodicSync()
        sdkScope.launch {
            rt.authProvider.getUserId()?.takeIf { it.isNotBlank() }?.let { uid ->
                rt.inboxManager.loadForUser(uid)
            }
            rt.registerAndSyncQuietly()
        }
    }

    fun stopForegroundSession() {
        val rt = runtime ?: return
        rt.realtimeManager.disconnect()
    }

    fun enqueueBackgroundSync(delaySeconds: Long = 0L) {
        runtime?.retryManager?.enqueueImmediateSync(delaySeconds)
    }

    suspend fun onUserSignedOut() {
        val rt = runtime ?: return
        rt.realtimeManager.disconnect()
        rt.retryManager.cancelAll()
        runCatching { rt.deviceManager.deactivateDeviceRemote() }
        rt.inboxManager.clearInMemory()
    }

    fun canPostNotifications(): Boolean = runtime?.notificationRenderer?.canPostNotifications() ?: false

    fun observeInbox(): StateFlow<List<HNCMMessage>> = runtime?.inboxManager?.messages ?: _emptyMessages

    fun observeUnreadCount(): StateFlow<Int> = runtime?.inboxManager?.unreadCount ?: _emptyUnread

    fun observePreferences(): StateFlow<HNCMNotificationPreferences> =
        runtime?.preferencesManager?.preferences ?: _emptyPrefs

    fun observeConnectionState(): StateFlow<HNCMConnectionState> =
        runtime?.realtimeManager?.connectionState ?: _emptyConnection

    /**
     * Used exclusively by automated tests to reset singleton state between test cases.
     */
    internal fun resetForTesting() {
        synchronized(lock) {
            runtime?.let { rt ->
                rt.signalJob?.cancel()
                rt.connectivityManager.stop()
                rt.realtimeManager.disconnect()
            }
            runtime = null
        }
    }

    private class HNCMRuntime(
        val configuration: HNCMConfiguration,
        val authProvider: HNCMAuthProvider,
        val deviceManager: HNCMDeviceRegistrationManager,
        val inboxManager: HNCMMessageInboxManager,
        val ackManager: HNCMAcknowledgementManager,
        val preferencesManager: HNCMPreferencesManager,
        val notificationRenderer: HNCMNotificationRenderer,
        val retryManager: HNCMRetryRecoveryManager,
        val syncManager: HNCMMessageSyncManager,
        val realtimeManager: HNCMRealtimeConnectionManager,
        val connectivityManager: HNCMNetworkConnectivityManager,
        val signalJob: Job?
    ) {
        suspend fun registerAndSyncQuietly() {
            if (authProvider.getUserId().isNullOrBlank()) return
            deviceManager.registerDevice(preferencesManager.getCurrent().cloudNotificationsEnabled)
            syncManager.syncMessages()
        }
    }
}
