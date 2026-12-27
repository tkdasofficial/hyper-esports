package org.heaven.messaging

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Coordinates idempotent cloud-to-device message synchronization over authenticated RPCs.
 * - Uses a Mutex to guarantee at most one active sync pass at a time.
 * - Prunes expired messages before rendering.
 * - Renders native notifications only for genuinely new, unread, unexpired messages whose
 *   category is enabled in the user's preferences.
 * - Enqueues delivery acknowledgements persistently so offline periods never drop ACKs.
 */
class HNCMMessageSyncManager internal constructor(
    private val transport: HNCMTransport,
    private val authProvider: HNCMAuthProvider,
    private val deviceManager: HNCMDeviceRegistrationManager,
    private val inboxManager: HNCMMessageInboxManager,
    private val ackManager: HNCMAcknowledgementManager,
    private val preferencesManager: HNCMPreferencesManager,
    private val notificationRenderer: HNCMNotificationRenderer,
    private val renderNotifications: Boolean = true
) {
    private val syncMutex = Mutex()

    suspend fun syncMessages(
        limit: Int = 50,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): HNCMSyncResult = withContext(Dispatchers.IO) {
        if (!syncMutex.tryLock()) {
            return@withContext HNCMSyncResult.Success(
                fetchedCount = 0,
                newlyRenderedCount = 0,
                flushedAckCount = 0,
                expiredCount = 0
            )
        }
        try {
            val userId = authProvider.getUserId()?.takeIf { it.isNotBlank() }
                ?: return@withContext HNCMSyncResult.Failure(
                    message = "Authentication required.",
                    isUnauthorized = true
                )

            // Ensure local inbox is loaded for the current user before checking dedupe state
            inboxManager.loadForUser(userId)

            val expiredCount = inboxManager.expireStaleMessages(userId, nowEpochMillis)

            // Ensure device registration exists before calling sync
            val prefs = preferencesManager.getCurrent()
            var deviceId = deviceManager.getRegisteredDeviceId(userId)
            if (deviceId == null) {
                when (val regRes = deviceManager.registerDevice(prefs.cloudNotificationsEnabled)) {
                    is HNCMTransportResult.Success -> deviceId = regRes.data.deviceId
                    is HNCMTransportResult.Failure -> {
                        return@withContext HNCMSyncResult.Failure(
                            message = regRes.message,
                            isUnauthorized = regRes.isUnauthorized,
                            isTransientNetworkError = regRes.isTransientNetworkError
                        )
                    }
                }
            }

            // Flush any previously queued offline ACKs first
            val flushedAcksBefore = ackManager.flushPendingAcks()

            val params = JSONObject()
                .put("p_device_id", deviceId)
                .put("p_since", deviceManager.getLastSyncIso() ?: JSONObject.NULL)
                .put("p_limit", limit.coerceIn(1, 100))

            val res = transport.rpcArray("hncm_sync_messages", params)
            when (res) {
                is HNCMTransportResult.Failure -> HNCMSyncResult.Failure(
                    message = res.message,
                    isUnauthorized = res.isUnauthorized,
                    isTransientNetworkError = res.isTransientNetworkError
                )
                is HNCMTransportResult.Success -> {
                    val incoming = parseMessages(res.data, nowEpochMillis)
                    val outcomes = inboxManager.upsertMessages(userId, incoming, nowEpochMillis)

                    var renderedCount = 0
                    for (outcome in outcomes) {
                        val msg = outcome.stored
                        if (!msg.isExpired(nowEpochMillis)) {
                            ackManager.enqueueDeliveryAck(userId, msg.id)
                        }
                        if (renderNotifications &&
                            outcome.shouldRenderNotification &&
                            prefs.allows(msg.category)
                        ) {
                            if (notificationRenderer.render(msg)) {
                                inboxManager.markRendered(userId, msg.id)
                                renderedCount++
                            }
                        }
                    }

                    // Record cursor only after durable local commit succeeds
                    val newestCreatedIso = findNewestCreatedIso(res.data)
                    if (newestCreatedIso != null) {
                        deviceManager.setLastSyncIso(newestCreatedIso)
                    }

                    val flushedAcksAfter = ackManager.flushPendingAcks()
                    HNCMSyncResult.Success(
                        fetchedCount = incoming.size,
                        newlyRenderedCount = renderedCount,
                        flushedAckCount = flushedAcksBefore + flushedAcksAfter,
                        expiredCount = expiredCount
                    )
                }
            }
        } finally {
            syncMutex.unlock()
        }
    }

    private fun parseMessages(array: org.json.JSONArray, nowEpochMillis: Long): List<HNCMMessage> = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val title = obj.optString("title", "").trim().ifBlank { continue }
            val description = obj.optString("description", "").trim()
            val createdMs = parseIsoToMillis(obj.optString("created_at", "")) ?: nowEpochMillis
            val expiresMs = parseIsoToMillis(obj.optString("expires_at", ""))
            val readAtMs = parseIsoToMillis(obj.optString("read_at", ""))
            val syncedAtMs = parseIsoToMillis(obj.optString("synced_at", ""))
            val rawState = obj.optString("delivery_state", obj.optString("state", "available"))
            add(
                HNCMMessage(
                    id = id,
                    title = title,
                    description = description,
                    category = HNCMCategory.fromWire(obj.optString("category", "system")),
                    audienceType = HNCMAudienceType.fromWire(obj.optString("audience_type", "specific_user")),
                    state = HNCMMessageState.fromWire(rawState),
                    deepLink = obj.optString("deep_link", "").takeIf { it.isNotBlank() && it != "null" },
                    referenceType = obj.optString("reference_type", "").takeIf { it.isNotBlank() && it != "null" },
                    referenceId = obj.optString("reference_id", "").takeIf { it.isNotBlank() && it != "null" },
                    createdAtEpochMillis = createdMs,
                    expiresAtEpochMillis = expiresMs,
                    syncedAtEpochMillis = syncedAtMs,
                    readAtEpochMillis = readAtMs
                )
            )
        }
    }

    private fun findNewestCreatedIso(array: org.json.JSONArray): String? {
        var bestMs = Long.MIN_VALUE
        var bestRaw: String? = null
        for (i in 0 until array.length()) {
            val raw = array.optJSONObject(i)?.optString("created_at", null)
                ?.takeIf { it.isNotBlank() && it != "null" } ?: continue
            val ms = parseIsoToMillis(raw) ?: continue
            if (ms > bestMs) {
                bestMs = ms
                bestRaw = raw
            }
        }
        return bestRaw
    }

    companion object {
        internal fun parseIsoToMillis(raw: String?): Long? {
            if (raw.isNullOrBlank() || raw == "null") return null
            val cleaned = raw.trim()
                .replace(Regex("\\.(\\d{3})\\d+"), ".$1")
                .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
                .replace("Z", "+0000")
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
                "yyyy-MM-dd'T'HH:mm:ssZ",
                "yyyy-MM-dd'T'HH:mm:ss"
            )
            for (pattern in patterns) {
                val parsed = runCatching {
                    val sdf = SimpleDateFormat(pattern, Locale.US)
                    if (!pattern.endsWith("Z")) sdf.timeZone = TimeZone.getTimeZone("UTC")
                    sdf.parse(cleaned)?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }
    }
}
