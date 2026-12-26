package com.example.data.ai

import com.example.data.supabase.SupabaseDateFormatter
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseResult
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONObject

data class AiChatLoadResult(
    val session: AiChatSession,
    val messages: List<AiChatMessage>,
    val usingLocalFallback: Boolean
)

interface AiChatRepository {
    suspend fun loadOrCreateActiveSession(): AiChatLoadResult
    suspend fun saveMessage(
        sessionId: String,
        role: AiChatRole,
        content: String,
        source: AiResponseSource,
        latencyMs: Int? = null,
        matchedTopic: String? = null,
        matchedKeywords: List<String> = emptyList()
    ): Pair<AiChatMessage, Boolean>
    suspend fun clearAndStartNewSession(currentSessionId: String?): AiChatLoadResult
    fun clearLocalCache()
}

/**
 * Persists support chat sessions and messages in Supabase (`ai_support_sessions`
 * and `ai_support_messages` with strict user-scoped RLS). If the SQL migration has
 * not been pushed yet, gracefully falls back to an in-memory session cache and
 * reports `usingLocalFallback = true` so the UI stays transparent.
 */
class SupabaseAiChatRepository(
    private val client: SupabaseRestClient,
    private val currentUserIdProvider: () -> String?
) : AiChatRepository {

    private var cachedSession: AiChatSession? = null
    private val cachedMessages = mutableListOf<AiChatMessage>()

    override suspend fun loadOrCreateActiveSession(): AiChatLoadResult {
        val uid = currentUserIdProvider()
        if (uid.isNullOrBlank()) {
            val fallback = localSession("local-guest")
            return AiChatLoadResult(fallback, cachedMessages.toList(), usingLocalFallback = true)
        }

        val sessionRes = client.rpcObject("get_or_create_ai_chat_session", JSONObject())
        val sessionObj = (sessionRes as? SupabaseResult.Success)?.data
        if (sessionObj == null) {
            val fallback = cachedSession ?: localSession(uid).also { cachedSession = it }
            return AiChatLoadResult(fallback, cachedMessages.toList(), usingLocalFallback = true)
        }

        val session = parseSession(sessionObj)
        if (session == null) {
            val fallback = cachedSession ?: localSession(uid).also { cachedSession = it }
            return AiChatLoadResult(fallback, cachedMessages.toList(), usingLocalFallback = true)
        }

        cachedSession = session
        val encodedId = URLEncoder.encode(session.id, "UTF-8")
        val path = "ai_support_messages?session_id=eq.$encodedId&select=*&order=created_at.asc&limit=100"
        val messages = when (val msgRes = client.getArray(path)) {
            is SupabaseResult.Success -> buildList<AiChatMessage> {
                for (i in 0 until msgRes.data.length()) {
                    parseMessage(msgRes.data.optJSONObject(i))?.let { add(it) }
                }
            }
            is SupabaseResult.Failure -> {
                return AiChatLoadResult(session, cachedMessages.toList(), usingLocalFallback = true)
            }
        }
        cachedMessages.clear()
        cachedMessages.addAll(messages)
        return AiChatLoadResult(session, messages, usingLocalFallback = false)
    }

    override suspend fun saveMessage(
        sessionId: String,
        role: AiChatRole,
        content: String,
        source: AiResponseSource,
        latencyMs: Int?,
        matchedTopic: String?,
        matchedKeywords: List<String>
    ): Pair<AiChatMessage, Boolean> {
        val nowLabel = currentTimeLabel()
        val id = UUID.randomUUID().toString()
        val message = AiChatMessage(
            id = id,
            sessionId = sessionId,
            role = role,
            content = content,
            source = source,
            latencyMs = latencyMs,
            createdAt = nowLabel,
            matchedTopic = matchedTopic,
            matchedKeywords = matchedKeywords
        )
        cachedMessages.add(message)

        val uid = currentUserIdProvider()
        if (uid.isNullOrBlank() || sessionId.startsWith("local-")) {
            return message to true
        }

        val metadata = JSONObject().apply {
            if (!matchedTopic.isNullOrBlank()) put("matched_topic", matchedTopic)
            if (matchedKeywords.isNotEmpty()) put("matched_keywords", org.json.JSONArray(matchedKeywords))
        }

        val payload = JSONObject()
            .put("id", id)
            .put("session_id", sessionId)
            .put("user_id", uid)
            .put("role", role.wireValue)
            .put("content", content.take(4000))
            .put("response_source", source.wireValue)
            .put("metadata", metadata)
            .apply {
                if (latencyMs != null && latencyMs >= 0) put("latency_ms", latencyMs)
            }

        val result = client.upsertObject("ai_support_messages", payload)
        return message to (result is SupabaseResult.Failure)
    }

    override suspend fun clearAndStartNewSession(currentSessionId: String?): AiChatLoadResult {
        val uid = currentUserIdProvider()
        cachedMessages.clear()
        if (uid.isNullOrBlank()) {
            val fresh = localSession("local-guest")
            cachedSession = fresh
            return AiChatLoadResult(fresh, emptyList(), usingLocalFallback = true)
        }

        val params = JSONObject().apply {
            if (!currentSessionId.isNullOrBlank() && !currentSessionId.startsWith("local-")) {
                put("p_session_id", currentSessionId)
            }
        }
        val res = client.rpcObject("clear_ai_chat_session", params)
        val parsed = (res as? SupabaseResult.Success)?.data?.let(::parseSession)
        return if (parsed != null) {
            cachedSession = parsed
            AiChatLoadResult(parsed, emptyList(), usingLocalFallback = false)
        } else {
            val fresh = localSession(uid)
            cachedSession = fresh
            AiChatLoadResult(fresh, emptyList(), usingLocalFallback = true)
        }
    }

    override fun clearLocalCache() {
        cachedSession = null
        cachedMessages.clear()
    }

    private fun localSession(uid: String): AiChatSession = AiChatSession(
        id = "local-${UUID.randomUUID()}",
        userId = uid,
        title = "Support Chat",
        status = "active",
        messageCount = 0,
        createdAt = currentTimeLabel()
    )

    private fun parseSession(obj: JSONObject): AiChatSession? {
        val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: return null
        return AiChatSession(
            id = id,
            userId = obj.optString("user_id", ""),
            title = obj.optString("title", "Support Chat").ifBlank { "Support Chat" },
            status = obj.optString("status", "active").ifBlank { "active" },
            messageCount = obj.optInt("message_count", 0).coerceAtLeast(0),
            createdAt = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null))
        )
    }

    private fun parseMessage(obj: JSONObject?): AiChatMessage? {
        if (obj == null) return null
        val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val sessionId = obj.optString("session_id", "").takeIf { it.isNotBlank() } ?: return null
        val content = obj.optString("content", "").takeIf { it.isNotBlank() } ?: return null
        val createdRaw = obj.optString("created_at", "")
        val meta = obj.optJSONObject("metadata")
        val topic = meta?.optString("matched_topic", "")?.takeIf { it.isNotBlank() && it != "null" }
        val kwArr = meta?.optJSONArray("matched_keywords")
        val keywords = buildList<String> {
            if (kwArr != null) {
                for (i in 0 until kwArr.length()) {
                    val item = kwArr.optString(i, "")
                    if (item.isNotBlank()) add(item)
                }
            }
        }
        return AiChatMessage(
            id = id,
            sessionId = sessionId,
            role = AiChatRole.fromWire(obj.optString("role", "assistant")),
            content = content,
            source = AiResponseSource.fromWire(obj.optString("response_source", "template")),
            latencyMs = if (obj.isNull("latency_ms")) null else obj.optInt("latency_ms"),
            createdAt = if (createdRaw.isNotBlank() && createdRaw != "null") {
                SupabaseDateFormatter.formatDateTime(createdRaw)
            } else {
                ""
            },
            matchedTopic = topic,
            matchedKeywords = keywords
        )
    }

    private fun currentTimeLabel(): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
}
