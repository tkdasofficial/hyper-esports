package com.example.data.ai

import com.example.data.dsu.DsuValidator
import com.example.data.payment.IncomingEvidenceItem
import com.example.data.payment.PaymentEvidenceStorage
import com.example.data.supabase.SupabaseDateFormatter
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseResult
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class AiChatLoadResult(
    val session: AiChatSession,
    val messages: List<AiChatMessage>,
    val usingLocalFallback: Boolean
)

data class BackendMatchResult(
    val sessionId: String,
    val userMessageId: String,
    val assistantMessageId: String,
    val reply: AiSupportReply
)

interface AiChatRepository {
    suspend fun loadOrCreateActiveSession(): AiChatLoadResult
    suspend fun fetchBootstrap(): SupportBootstrap
    suspend fun matchAssistant(
        sessionId: String?,
        query: String,
        orderId: String? = null,
        attachment: IncomingEvidenceItem? = null
    ): Result<BackendMatchResult>
    suspend fun uploadSupportImage(item: IncomingEvidenceItem): Result<String>
    suspend fun submitBugReport(
        title: String,
        description: String,
        steps: String?,
        deviceInfo: String,
        appVersion: String,
        attachmentPath: String?
    ): Result<String>
    suspend fun saveMessage(
        sessionId: String,
        role: AiChatRole,
        content: String,
        source: AiResponseSource,
        latencyMs: Int? = null,
        matchedTopic: String? = null,
        matchedKeywords: List<String> = emptyList()
    ): Pair<AiChatMessage, Boolean>
    suspend fun submitFeedback(
        messageId: String,
        rating: Int,
        comment: String? = null
    ): Result<Unit>
    suspend fun clearAndStartNewSession(currentSessionId: String?): AiChatLoadResult
    fun clearLocalCache()
}

/**
 * Backend-driven Support Assistant repository backed by Supabase (powered by Friday AI / HEAVEN):
 * - `match_support_assistant` performs NLU normalization, hybrid retrieval over verified
 *   knowledge articles/chunks + live caller context + dynamic `support_channels`, and
 *   returns structured Markdown, native `action_cards`, and inline form triggers.
 * - `submit_ai_feedback` saves user thumbs up/down ratings.
 * - Images attached via `(+)` are uploaded strictly to private `support-attachments`
 *   (PNG/JPG/JPEG, <= 1 MB).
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
        val session = sessionObj?.let(::parseSession)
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
        val feedbackRatings = fetchSessionFeedbackRatings(encodedId)
        val hydrated = if (feedbackRatings.isEmpty()) messages else {
            messages.map { msg ->
                val rating = feedbackRatings[msg.id]
                if (rating != null) msg.copy(feedbackRating = rating) else msg
            }
        }
        cachedMessages.clear()
        cachedMessages.addAll(hydrated)
        return AiChatLoadResult(session, hydrated, usingLocalFallback = false)
    }

    private suspend fun fetchSessionFeedbackRatings(encodedSessionId: String): Map<String, Int> {
        val path = "ai_feedback?session_id=eq.$encodedSessionId&select=message_id,rating"
        return when (val res = client.getArray(path)) {
            is SupabaseResult.Success -> buildMap {
                for (i in 0 until res.data.length()) {
                    val row = res.data.optJSONObject(i) ?: continue
                    val msgId = row.optString("message_id", "").takeIf { it.isNotBlank() && it != "null" } ?: continue
                    val rating = row.optInt("rating", 0)
                    if (rating == -1 || rating == 1) put(msgId, rating)
                }
            }
            is SupabaseResult.Failure -> emptyMap()
        }
    }

    override suspend fun fetchBootstrap(): SupportBootstrap {
        val res = client.rpcObject("get_support_bootstrap", JSONObject())
        val obj = (res as? SupabaseResult.Success)?.data ?: return SupportBootstrap()
        val chArr = obj.optJSONArray("channels") ?: JSONArray()
        val channels = buildList {
            for (i in 0 until chArr.length()) {
                val c = chArr.optJSONObject(i) ?: continue
                add(
                    SupportChannel(
                        id = c.optString("id"),
                        channelKey = c.optString("channel_key"),
                        label = c.optString("label"),
                        channelType = c.optString("channel_type"),
                        value = c.optString("value")
                    )
                )
            }
        }
        val startersArr = obj.optJSONArray("starter_prompts") ?: JSONArray()
        val starters = buildList {
            for (i in 0 until startersArr.length()) {
                val s = startersArr.optString(i, "")
                if (s.isNotBlank()) add(s)
            }
        }
        return SupportBootstrap(
            channels = channels,
            starterPrompts = starters,
            faqCount = obj.optInt("faq_count", 0),
            assistantTitle = obj.optString("assistant_title", "Support Assistant").ifBlank { "Support Assistant" },
            engineBrand = obj.optString("engine_brand", "Friday").ifBlank { "Friday" },
            engineOwner = obj.optString("engine_owner", "HEAVEN").ifBlank { "HEAVEN" }
        )
    }

    override suspend fun uploadSupportImage(item: IncomingEvidenceItem): Result<String> {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Please sign in first."))
        if (item.mimeType !in PaymentEvidenceStorage.SUPPORT_ALLOWED_MIMES) {
            return Result.failure(IllegalStateException("Only PNG, JPG, or JPEG images are allowed."))
        }
        if (item.sizeBytes > PaymentEvidenceStorage.MAX_SUPPORT_IMAGE_BYTES) {
            return Result.failure(IllegalStateException("Image must be under 1 MB."))
        }
        val bytes = PaymentEvidenceStorage.readBytesIfExists(item.localPath)
            ?: return Result.failure(IllegalStateException("Selected image could not be read."))
        val ext = if (item.mimeType == "image/png") "png" else "jpg"
        val path = "$uid/chat/${UUID.randomUUID()}.$ext"
        return when (
            val up = client.uploadPrivateStorageObject(
                bucket = "support-attachments",
                objectPath = path,
                bytes = bytes,
                contentType = item.mimeType,
                maxBytes = PaymentEvidenceStorage.MAX_SUPPORT_IMAGE_BYTES,
                allowedMimeTypes = PaymentEvidenceStorage.SUPPORT_ALLOWED_MIMES
            )
        ) {
            is SupabaseResult.Success -> Result.success(up.data)
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(up.message))
        }
    }

    override suspend fun matchAssistant(
        sessionId: String?,
        query: String,
        orderId: String?,
        attachment: IncomingEvidenceItem?
    ): Result<BackendMatchResult> {
        var uploadedPath: String? = null
        if (attachment != null) {
            val uploadRes = uploadSupportImage(attachment)
            uploadedPath = uploadRes.getOrElse { return Result.failure(it) }
        }
        val params = JSONObject()
            .put("p_session_id", sessionId?.takeIf { !it.startsWith("local-") } ?: JSONObject.NULL)
            .put("p_query", query.trim().take(4000))
            .put("p_order_id", orderId?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            .put("p_attachment_path", uploadedPath ?: JSONObject.NULL)

        return when (val res = client.rpcObject("match_support_assistant", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return Result.failure(IllegalStateException("Empty assistant response."))
                val kwArr = obj.optJSONArray("matched_keywords") ?: JSONArray()
                val keywords = buildList {
                    for (i in 0 until kwArr.length()) {
                        kwArr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
                val sugArr = obj.optJSONArray("quick_suggestions") ?: JSONArray()
                val suggestions = buildList {
                    for (i in 0 until sugArr.length()) {
                        sugArr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
                val actionCards = parseActionCards(obj.optJSONArray("action_cards"))
                val detectedLang = obj.optString("detected_language", "en").ifBlank { "en" }
                // Preserve live backend JSON wire key "dus_envelope" for compatibility
                val dsuEnvelope = DsuValidator.parseEnvelope(obj.optJSONObject("dus_envelope"))
                val reply = AiSupportReply(
                    text = obj.optString("reply", ""),
                    source = AiResponseSource.fromWire(obj.optString("source", "ai")),
                    quickSuggestions = suggestions,
                    matchedTopic = obj.optString("matched_topic", "").takeIf { it.isNotBlank() && it != "null" },
                    matchedKeywords = keywords,
                    triggerFormType = SupportFormType.fromWire(obj.optString("trigger_form_type", "none")),
                    actionCards = actionCards,
                    detectedLanguage = detectedLang,
                    dsuEnvelope = dsuEnvelope
                )
                Result.success(
                    BackendMatchResult(
                        sessionId = obj.optString("session_id", sessionId.orEmpty()),
                        userMessageId = obj.optString("user_message_id", UUID.randomUUID().toString()),
                        assistantMessageId = obj.optString("assistant_message_id", UUID.randomUUID().toString()),
                        reply = reply
                    )
                )
            }
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
    }

    override suspend fun submitBugReport(
        title: String,
        description: String,
        steps: String?,
        deviceInfo: String,
        appVersion: String,
        attachmentPath: String?
    ): Result<String> {
        val params = JSONObject()
            .put("p_title", title.trim())
            .put("p_description", description.trim())
            .put("p_steps", steps?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            .put("p_device_info", deviceInfo.take(300))
            .put("p_app_version", appVersion.take(40))
            .put("p_attachment_path", attachmentPath ?: JSONObject.NULL)
        return when (val res = client.rpcObject("submit_bug_report", params)) {
            is SupabaseResult.Success -> {
                val code = res.data?.optString("report_code", "BUG") ?: "BUG"
                Result.success("Bug report $code submitted. Thank you!")
            }
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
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
            if (matchedKeywords.isNotEmpty()) put("matched_keywords", JSONArray(matchedKeywords))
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
        val result = client.postObject("ai_support_messages", payload)
        return message to (result is SupabaseResult.Failure)
    }

    override suspend fun submitFeedback(
        messageId: String,
        rating: Int,
        comment: String?
    ): Result<Unit> {
        if (rating != -1 && rating != 1) {
            return Result.failure(IllegalArgumentException("Invalid feedback rating"))
        }
        if (messageId.startsWith("local-") || messageId.startsWith("err-") || messageId.startsWith("streaming-")) {
            return Result.failure(IllegalStateException("Feedback is only available for saved replies."))
        }
        val params = JSONObject()
            .put("p_message_id", messageId)
            .put("p_rating", rating)
            .put("p_comment", comment?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
        return when (val res = client.rpcObject("submit_ai_feedback", params)) {
            is SupabaseResult.Success -> {
                val idx = cachedMessages.indexOfFirst { it.id == messageId }
                if (idx >= 0) cachedMessages[idx] = cachedMessages[idx].copy(feedbackRating = rating)
                Result.success(Unit)
            }
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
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
        title = "Support Assistant",
        status = "active",
        messageCount = 0,
        createdAt = currentTimeLabel()
    )

    private fun parseSession(obj: JSONObject): AiChatSession? {
        val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: return null
        return AiChatSession(
            id = id,
            userId = obj.optString("user_id", ""),
            title = obj.optString("title", "Support Assistant").ifBlank { "Support Assistant" },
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
        val attachPath = meta?.optString("attachment_path", "")?.takeIf { it.isNotBlank() && it != "null" }
        val formType = SupportFormType.fromWire(meta?.optString("trigger_form_type", "none"))
        val kwArr = meta?.optJSONArray("matched_keywords")
        val keywords = buildList {
            if (kwArr != null) {
                for (i in 0 until kwArr.length()) {
                    val item = kwArr.optString(i, "")
                    if (item.isNotBlank()) add(item)
                }
            }
        }
        val actionCards = parseActionCards(meta?.optJSONArray("action_cards"))
        val detectedLang = meta?.optString("detected_language", "en")?.ifBlank { "en" } ?: "en"
        // Preserve live backend JSON wire key "dus_envelope" for compatibility
        val dsuEnvelope = DsuValidator.parseEnvelope(meta?.optJSONObject("dus_envelope"))
        return AiChatMessage(
            id = id,
            sessionId = sessionId,
            role = AiChatRole.fromWire(obj.optString("role", "assistant")),
            content = content,
            source = AiResponseSource.fromWire(obj.optString("response_source", "ai")),
            latencyMs = if (obj.isNull("latency_ms")) null else obj.optInt("latency_ms"),
            createdAt = if (createdRaw.isNotBlank() && createdRaw != "null") {
                SupabaseDateFormatter.formatDateTime(createdRaw)
            } else "",
            matchedTopic = topic,
            matchedKeywords = keywords,
            triggerFormType = formType,
            attachmentPath = attachPath,
            attachmentLabel = if (attachPath != null) "Attached image" else null,
            actionCards = actionCards,
            detectedLanguage = detectedLang,
            dsuEnvelope = dsuEnvelope
        )
    }

    private fun parseActionCards(arr: JSONArray?): List<SupportActionCard> {
        if (arr == null || arr.length() == 0) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val label = obj.optString("label", "").trim()
                val route = obj.optString("route", "").trim()
                if (label.isNotEmpty() && route.isNotEmpty()) {
                    add(SupportActionCard(label = label, route = route))
                }
            }
        }
    }

    private fun currentTimeLabel(): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
}
