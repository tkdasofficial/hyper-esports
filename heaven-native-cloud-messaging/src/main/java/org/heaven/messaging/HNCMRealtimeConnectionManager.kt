package org.heaven.messaging

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Authenticated Supabase Realtime (Phoenix WebSocket) signal listener scoped strictly to
 * the signed-in user (`user_id=eq.<uid>`).
 *
 * Security & battery design:
 * - Realtime acts ONLY as an event signal; authoritative message content is fetched over
 *   authenticated PostgREST RPCs inside [HNCMMessageSyncManager].
 * - Prevents duplicate sockets and subscriptions.
 * - Disconnects cleanly on logout or background stop.
 * - Reconnects with bounded exponential backoff on transient failures.
 */
class HNCMRealtimeConnectionManager(
    private val configuration: HNCMConfiguration,
    private val authProvider: HNCMAuthProvider,
    private val okHttpClient: OkHttpClient = defaultWebSocketClient()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refCounter = AtomicInteger(1)

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var activeUserId: String? = null
    private var reconnectAttempt = 0

    @Volatile
    private var isStopped = true

    private val _connectionState = MutableStateFlow(HNCMConnectionState.DISCONNECTED)
    val connectionState: StateFlow<HNCMConnectionState> = _connectionState.asStateFlow()

    private val _syncSignals = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val syncSignals: SharedFlow<String> = _syncSignals.asSharedFlow()

    fun connect() {
        isStopped = false
        reconnectJob?.cancel()
        if (webSocket != null &&
            (_connectionState.value == HNCMConnectionState.CONNECTED ||
                _connectionState.value == HNCMConnectionState.CONNECTING)
        ) {
            return
        }
        scope.launch { openSocket() }
    }

    fun disconnect() {
        isStopped = true
        reconnectAttempt = 0
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        heartbeatJob = null
        activeUserId = null
        runCatching { webSocket?.close(NORMAL_CLOSURE_CODE, "client_disconnect") }
        webSocket = null
        _connectionState.value = HNCMConnectionState.DISCONNECTED
    }

    fun onNetworkRestored() {
        if (!isStopped && webSocket == null) {
            reconnectAttempt = 0
            reconnectJob?.cancel()
            scope.launch { openSocket() }
        }
    }

    private suspend fun openSocket() {
        if (isStopped) return
        val token = authProvider.getAccessToken()?.takeIf { it.isNotBlank() }
        val userId = authProvider.getUserId()?.takeIf { it.isNotBlank() }
        if (token == null || userId == null) {
            _connectionState.value = HNCMConnectionState.UNAUTHORIZED
            return
        }
        if (webSocket != null && activeUserId == userId) return

        runCatching { webSocket?.cancel() }
        webSocket = null
        activeUserId = userId
        _connectionState.value = HNCMConnectionState.CONNECTING

        val wsBase = configuration.supabaseUrl
            .trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val encodedKey = URLEncoder.encode(configuration.supabasePublishableKey, "UTF-8")
        val url = "$wsBase/realtime/v1/websocket?apikey=$encodedKey&vsn=1.0.0"

        val request = Request.Builder().url(url).build()
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                reconnectAttempt = 0
                sendJoin(ws, token, userId)
                startHeartbeat(ws)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleIncomingMessage(text)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(NORMAL_CLOSURE_CODE, null)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (webSocket === ws) {
                    webSocket = null
                    heartbeatJob?.cancel()
                    if (!isStopped) {
                        _connectionState.value = HNCMConnectionState.DISCONNECTED
                        scheduleReconnect()
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === ws) {
                    webSocket = null
                    heartbeatJob?.cancel()
                    if (!isStopped) {
                        val isAuthFailure = response?.code == 401 || response?.code == 403
                        _connectionState.value = if (isAuthFailure) {
                            HNCMConnectionState.UNAUTHORIZED
                        } else {
                            HNCMConnectionState.OFFLINE
                        }
                        if (!isAuthFailure) {
                            scheduleReconnect()
                        } else {
                            scope.launch {
                                val refreshed = authProvider.refreshAccessToken()
                                if (!refreshed.isNullOrBlank() && !isStopped) {
                                    openSocket()
                                }
                            }
                        }
                    }
                }
            }
        })
    }

    private fun sendJoin(ws: WebSocket, accessToken: String, userId: String) {
        val filter = "user_id=eq.$userId"
        val postgresChanges = JSONArray().apply {
            for (table in SUBSCRIBED_TABLES) {
                put(
                    JSONObject()
                        .put("event", "INSERT")
                        .put("schema", "public")
                        .put("table", table)
                        .put("filter", filter)
                )
                put(
                    JSONObject()
                        .put("event", "UPDATE")
                        .put("schema", "public")
                        .put("table", table)
                        .put("filter", filter)
                )
            }
        }
        val payload = JSONObject()
            .put("config", JSONObject().put("postgres_changes", postgresChanges))
            .put("access_token", accessToken)

        val joinMsg = JSONObject()
            .put("topic", CHANNEL_TOPIC)
            .put("event", "phx_join")
            .put("payload", payload)
            .put("ref", nextRef())

        ws.send(joinMsg.toString())
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && webSocket === ws && !isStopped) {
                delay(HEARTBEAT_INTERVAL_MS)
                val hb = JSONObject()
                    .put("topic", "phoenix")
                    .put("event", "heartbeat")
                    .put("payload", JSONObject())
                    .put("ref", nextRef())
                ws.send(hb.toString())
            }
        }
    }

    private fun handleIncomingMessage(raw: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val event = obj.optString("event")
        when (event) {
            "phx_reply" -> {
                val status = obj.optJSONObject("payload")?.optString("status")
                if (status == "ok" && obj.optString("topic") == CHANNEL_TOPIC) {
                    _connectionState.value = HNCMConnectionState.CONNECTED
                }
            }
            "postgres_changes" -> {
                val table = obj.optJSONObject("payload")
                    ?.optJSONObject("data")
                    ?.optString("table")
                    .orEmpty()
                if (table.isNotBlank()) {
                    _syncSignals.tryEmit(table)
                }
            }
            "phx_error" -> {
                _connectionState.value = HNCMConnectionState.OFFLINE
            }
        }
    }

    private fun scheduleReconnect() {
        if (isStopped || reconnectAttempt >= MAX_RECONNECT_ATTEMPTS) return
        val delayMs = minOf(
            MAX_BACKOFF_MS,
            BASE_BACKOFF_MS * (1L shl reconnectAttempt.coerceAtMost(5))
        )
        reconnectAttempt++
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!isStopped && webSocket == null) {
                openSocket()
            }
        }
    }

    private fun nextRef(): String = refCounter.getAndIncrement().toString()

    companion object {
        private const val CHANNEL_TOPIC = "realtime:hncm_user"
        private const val NORMAL_CLOSURE_CODE = 1000
        private const val HEARTBEAT_INTERVAL_MS = 25_000L
        private const val BASE_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val MAX_RECONNECT_ATTEMPTS = 8

        val SUBSCRIBED_TABLES = listOf("hncm_deliveries", "notifications")

        private fun defaultWebSocketClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }
}
