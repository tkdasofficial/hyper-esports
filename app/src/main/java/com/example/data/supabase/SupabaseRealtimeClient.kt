package com.example.data.supabase

import com.example.data.supabase.config.SupabaseConfig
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight OkHttp WebSocket client for Supabase Realtime (Phoenix v1 protocol).
 *
 * Subscribes to safe `postgres_changes` tables in `public` using the authenticated user's JWT
 * (RLS is still strictly enforced by Supabase Realtime). Never subscribes directly to `public.matches`
 * because room credentials are protected behind `get_tournament_matches()` / `get_my_registrations()`.
 */
class SupabaseRealtimeClient(
    private val tokenProvider: suspend () -> String?,
    private val baseUrl: String = SupabaseConfig.SUPABASE_URL.trimEnd('/'),
    private val publishableKey: String = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY,
    private val httpClient: OkHttpClient = defaultWebSocketClient()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refCounter = AtomicInteger(1)

    private val _changedTables = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val changedTables: SharedFlow<String> = _changedTables.asSharedFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    @Volatile
    private var desiredRunning = false
    @Volatile
    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var connectJob: Job? = null
    private var reconnectAttempt = 0

    fun start() {
        if (desiredRunning && webSocket != null) return
        desiredRunning = true
        reconnectAttempt = 0
        scheduleConnect(delayMs = 0L)
    }

    fun stop() {
        desiredRunning = false
        connectJob?.cancel()
        connectJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        val ws = webSocket
        webSocket = null
        runCatching { ws?.close(NORMAL_CLOSURE_CODE, "client_stop") }
        _isConnected.value = false
    }

    fun refreshAuth() {
        if (!desiredRunning) return
        val ws = webSocket ?: run {
            scheduleConnect(delayMs = 0L)
            return
        }
        scope.launch {
            val token = tokenProvider() ?: return@launch
            val msg = JSONObject()
                .put("topic", CHANNEL_TOPIC)
                .put("event", "access_token")
                .put("payload", JSONObject().put("access_token", token))
                .put("ref", nextRef())
            ws.send(msg.toString())
        }
    }

    fun shutdown() {
        stop()
        scope.coroutineContext[Job]?.cancel()
    }

    private fun scheduleConnect(delayMs: Long) {
        reconnectJob?.cancel()
        connectJob?.cancel()
        connectJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!desiredRunning || !isActive) return@launch
            val token = tokenProvider()
            if (token.isNullOrBlank()) {
                _isConnected.value = false
                scheduleReconnect()
                return@launch
            }
            openSocket(token)
        }
    }

    private fun openSocket(accessToken: String) {
        val previous = webSocket
        webSocket = null
        runCatching { previous?.cancel() }

        val wsBase = when {
            baseUrl.startsWith("https://") -> "wss://" + baseUrl.removePrefix("https://")
            baseUrl.startsWith("http://") -> "ws://" + baseUrl.removePrefix("http://")
            else -> "wss://$baseUrl"
        }
        val url = "$wsBase/realtime/v1/websocket?apikey=$publishableKey&vsn=1.0.0"
        val request = Request.Builder().url(url).build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!desiredRunning || this@SupabaseRealtimeClient.webSocket !== webSocket) {
                    webSocket.close(NORMAL_CLOSURE_CODE, "stale")
                    return
                }
                reconnectAttempt = 0
                sendJoin(webSocket, accessToken)
                startHeartbeat(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (this@SupabaseRealtimeClient.webSocket !== webSocket) return
                handleIncoming(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL_CLOSURE_CODE, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (this@SupabaseRealtimeClient.webSocket !== webSocket) return
                this@SupabaseRealtimeClient.webSocket = null
                heartbeatJob?.cancel()
                _isConnected.value = false
                if (desiredRunning) scheduleReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (this@SupabaseRealtimeClient.webSocket !== webSocket) return
                this@SupabaseRealtimeClient.webSocket = null
                heartbeatJob?.cancel()
                _isConnected.value = false
                if (desiredRunning) scheduleReconnect()
            }
        })
    }

    private fun sendJoin(ws: WebSocket, accessToken: String) {
        val changesArray = JSONArray()
        SUBSCRIBED_TABLES.forEach { table ->
            changesArray.put(
                JSONObject()
                    .put("event", "*")
                    .put("schema", "public")
                    .put("table", table)
            )
        }
        val config = JSONObject()
            .put("broadcast", JSONObject().put("self", false))
            .put("presence", JSONObject().put("key", ""))
            .put("postgres_changes", changesArray)

        val joinPayload = JSONObject()
            .put("config", config)
            .put("access_token", accessToken)

        val msg = JSONObject()
            .put("topic", CHANNEL_TOPIC)
            .put("event", "phx_join")
            .put("payload", joinPayload)
            .put("ref", nextRef())

        ws.send(msg.toString())
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && desiredRunning && webSocket === ws) {
                delay(HEARTBEAT_INTERVAL_MS)
                val hb = JSONObject()
                    .put("topic", "phoenix")
                    .put("event", "heartbeat")
                    .put("payload", JSONObject())
                    .put("ref", nextRef())
                val sent = runCatching { ws.send(hb.toString()) }.getOrDefault(false)
                if (!sent) {
                    _isConnected.value = false
                    break
                }
            }
        }
    }

    private fun scheduleReconnect() {
        if (!desiredRunning) return
        reconnectJob?.cancel()
        val backoffSec = (2L shl reconnectAttempt.coerceAtMost(4)).coerceAtMost(MAX_BACKOFF_SECONDS)
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(10)
        reconnectJob = scope.launch {
            delay(backoffSec * 1000L)
            if (desiredRunning) {
                scheduleConnect(delayMs = 0L)
            }
        }
    }

    private fun handleIncoming(raw: String) {
        runCatching {
            val obj = JSONObject(raw)
            val topic = obj.optString("topic")
            val event = obj.optString("event")
            when {
                event == "phx_reply" && topic == CHANNEL_TOPIC -> {
                    val status = obj.optJSONObject("payload")?.optString("status")
                    _isConnected.value = status == "ok"
                }
                event == "phx_error" && topic == CHANNEL_TOPIC -> {
                    _isConnected.value = false
                }
                event == "postgres_changes" -> {
                    val payload = obj.optJSONObject("payload")
                    val table = payload?.optJSONObject("data")?.optString("table")
                        ?.takeIf { it.isNotBlank() }
                        ?: payload?.optString("table")?.takeIf { it.isNotBlank() }
                    if (table != null) {
                        _changedTables.tryEmit(table)
                    }
                }
            }
        }
    }

    private fun nextRef(): String = refCounter.getAndIncrement().toString()

    companion object {
        private const val CHANNEL_TOPIC = "realtime:public"
        private const val NORMAL_CLOSURE_CODE = 1000
        private const val HEARTBEAT_INTERVAL_MS = 25_000L
        private const val MAX_BACKOFF_SECONDS = 30L

        val SUBSCRIBED_TABLES = listOf(
            "games",
            "tournaments",
            "tournament_registrations",
            "match_participants",
            "wallets",
            "transactions",
            "notifications",
            "teams",
            "team_members",
            "team_invitations",
            "team_join_requests",
            "support_tickets",
            "support_channels",
            "support_kb_rules",
            "ai_knowledge_articles",
            "payment_orders",
            "bug_reports",
            "faqs",
            "tournament_activity_logs",
            "dynamic_ui_configurations",
            "dynamic_feature_flags",
            "dynamic_workflows",
            "legal_pages",
            "dsu_config_bundles",
            "dsu_emergency_controls",
            "dsu_security_policies",
            "dsu_feature_definitions",
            "ui_element_configurations",
            "ui_timer_configurations",
            "dsu_navigation_items",
            "ui_filter_groups",
            "ui_filter_options"
        )

        private fun defaultWebSocketClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // Required for long-lived WebSockets
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }
}
