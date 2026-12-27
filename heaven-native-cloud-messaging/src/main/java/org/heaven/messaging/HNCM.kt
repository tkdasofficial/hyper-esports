package org.heaven.messaging

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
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
 * Scalable architecture for 10,000+ active installations:
 * - Zero FCM, Firebase, OneSignal, or third-party push SDKs.
 * - Does NOT maintain permanent per-device Supabase Realtime WebSockets by default.
 * - Runs incremental cursor-based synchronization on launch, auth restore, foreground resume,
 *   account switch, validated network restoration, WorkManager background windows, reboot recovery,
 *   and manual/inbox refresh.
 * - Force-stopped apps are blocked by Android until the user reopens the app.
 */
object HNCM {

    private val lock = Any()
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        HNCMLogger.error("sdk_coroutine_uncaught", throwable = throwable)
    }
    private val sdkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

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
            if (runtime != null) {
                HNCMLogger.info("hncm_init_skipped_already_initialized")
                return
            }
            HNCMLogger.info(
                "hncm_init_started",
                details = "sdk=${configuration.sdkVersion} app=${configuration.applicationId} realtime=${configuration.enableRealtimeSignal}"
            )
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
            // Guarantee installation UUID exists immediately at initialization.
            deviceManager.getOrCreateInstallationId()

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
                notificationRenderer = notificationRenderer,
                maxPagesPerSync = configuration.maxPagesPerSync,
                enableLegacyNotificationsFallback = configuration.enableLegacyNotificationsFallback
            )
            val realtimeManager = if (configuration.enableRealtimeSignal) {
                HNCMRealtimeConnectionManager(
                    configuration = configuration,
                    authProvider = authProvider
                )
            } else {
                null
            }

            val signalJob: Job? = realtimeManager?.let { rt ->
                sdkScope.launch {
                    var debounceJob: Job? = null
                    rt.syncSignals.collect {
                        debounceJob?.cancel()
                        debounceJob = sdkScope.launch {
                            delay(350L)
                            runSdkSafely("realtime_signal_sync") {
                                syncManager.syncMessages(trigger = HNCMSyncTrigger.REALTIME_SIGNAL)
                            }
                        }
                    }
                }
            }

            val connectivityManager = HNCMNetworkConnectivityManager(appContext) {
                HNCMLogger.info("network_validated_restored")
                realtimeManager?.onNetworkRestored()
                retryManager.enqueueImmediateSync(
                    initialDelaySeconds = 0L,
                    trigger = HNCMSyncTrigger.NETWORK_RESTORED,
                    replaceExisting = true
                )
                sdkScope.launch {
                    runSdkSafely("network_restored_sync") {
                        syncManager.syncMessages(trigger = HNCMSyncTrigger.NETWORK_RESTORED)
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
            HNCMLogger.info("hncm_init_completed", details = "channelsReady=true")
        }
    }

    @JvmStatic
    fun isInitialized(): Boolean = runtime != null

    internal fun maxSyncRetriesOrDefault(): Int = runtime?.configuration?.maxSyncRetries ?: 3

    suspend fun registerDevice(): HNCMTransportResult<HNCMDeviceRegistration> {
        val rt = runtime ?: return HNCMTransportResult.Failure("HNCM SDK is not initialized.")
        return rt.deviceManager.registerDevice(rt.preferencesManager.getCurrent().cloudNotificationsEnabled)
    }

    suspend fun syncMessages(trigger: HNCMSyncTrigger = HNCMSyncTrigger.MANUAL_RETRY): HNCMSyncResult {
        val rt = runtime ?: return HNCMSyncResult.Failure("HNCM SDK is not initialized.")
        return rt.syncManager.syncMessages(trigger = trigger)
    }

    fun triggerSyncAsync(trigger: HNCMSyncTrigger) {
        val rt = runtime ?: return
        sdkScope.launch {
            runSdkSafely("trigger_sync_${trigger.wireValue}") {
                rt.authProvider.getUserId()?.takeIf { it.isNotBlank() }?.let { uid ->
                    rt.inboxManager.loadForUser(uid)
                }
                rt.syncManager.syncMessages(trigger = trigger)
            }
        }
    }

    /**
     * Called when auth session is restored, user signs in, or account switches.
     * Refreshes device association and runs an immediate incremental sync plus schedules WorkManager recovery.
     */
    fun onAuthSessionReady(trigger: HNCMSyncTrigger = HNCMSyncTrigger.AUTH_RESTORED) {
        val rt = runtime ?: return
        rt.retryManager.schedulePeriodicSync()
        if (rt.configuration.enableRealtimeSignal) {
            rt.realtimeManager?.connect()
        }
        sdkScope.launch {
            runSdkSafely("auth_session_ready_${trigger.wireValue}") {
                val uid = rt.authProvider.getUserId()?.takeIf { it.isNotBlank() } ?: return@runSdkSafely
                val previousOwner = rt.deviceManager.getRegisteredOwnerUserId()
                val effectiveTrigger = if (previousOwner != null && previousOwner != uid) {
                    HNCMSyncTrigger.ACCOUNT_SWITCHED
                } else if (previousOwner == null) {
                    HNCMSyncTrigger.FIRST_LAUNCH
                } else {
                    trigger
                }
                rt.inboxManager.loadForUser(uid)
                rt.syncManager.syncMessages(trigger = effectiveTrigger)
            }
        }
    }

    private suspend inline fun runSdkSafely(event: String, block: () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            HNCMLogger.error("${event}_failed", throwable = t)
        }
    }

    fun scheduleRecoveryWork() {
        runtime?.retryManager?.schedulePeriodicSync()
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
        if (rt.configuration.enableRealtimeSignal) {
            rt.realtimeManager?.connect()
        }
        rt.retryManager.schedulePeriodicSync()
        triggerSyncAsync(HNCMSyncTrigger.FOREGROUND)
    }

    fun stopForegroundSession() {
        val rt = runtime ?: return
        rt.realtimeManager?.disconnect()
    }

    fun enqueueBackgroundSync(
        delaySeconds: Long = 0L,
        trigger: HNCMSyncTrigger = HNCMSyncTrigger.WORK_MANAGER,
        replaceExisting: Boolean = false
    ) {
        runtime?.retryManager?.enqueueImmediateSync(delaySeconds, trigger, replaceExisting)
    }

    suspend fun onUserSignedOut() {
        val rt = runtime ?: return
        HNCMLogger.info("hncm_sign_out_started")
        rt.realtimeManager?.disconnect()
        rt.retryManager.cancelAll()
        runCatching { rt.deviceManager.deactivateDeviceRemote() }
        rt.inboxManager.clearInMemory()
        HNCMLogger.info("hncm_sign_out_completed")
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
                rt.realtimeManager?.disconnect()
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
        val realtimeManager: HNCMRealtimeConnectionManager?,
        val connectivityManager: HNCMNetworkConnectivityManager,
        val signalJob: Job?
    )
}
