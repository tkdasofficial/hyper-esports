package org.heaven.messaging

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Single authoritative HNCM message processing and synchronization pipeline.
 *
 * Key reliability fixes:
 * - User-scoped cursor stored in SQLite (`hncm_sync_cursors`) with bounded pagination.
 * - Retries any locally stored undisplayed message (`PENDING` / `RETRIEVED` / `FAILED_RETRY_PENDING`)
 *   so temporary permission, channel, or render failures NEVER permanently skip a notification.
 * - Enqueues `hncm_ack_delivery` ONLY after `NotificationManager.notify()` succeeds.
 * - Compatible dual-source support: syncs `hncm_sync_messages` (primary) AND `public.notifications`
 *   (fallback/bridge when enabled) with cross-source SHA-256 deduplication so announcements visible
 *   in the Inbox always post an Android System Notification exactly once.
 * - Full correlation-ID diagnostic logging without exposing tokens or private message contents.
 */
class HNCMMessageSyncManager internal constructor(
    private val transport: HNCMTransport,
    private val authProvider: HNCMAuthProvider,
    private val deviceManager: HNCMDeviceRegistrationManager,
    private val inboxManager: HNCMMessageInboxManager,
    private val ackManager: HNCMAcknowledgementManager,
    private val preferencesManager: HNCMPreferencesManager,
    private val notificationRenderer: HNCMNotificationRenderer,
    private val renderNotifications: Boolean = true,
    private val maxPagesPerSync: Int = 5,
    private val enableLegacyNotificationsFallback: Boolean = true
) {
    private val syncMutex = Mutex()

    suspend fun syncMessages(
        limit: Int = 50,
        nowEpochMillis: Long = System.currentTimeMillis(),
        trigger: HNCMSyncTrigger = HNCMSyncTrigger.MANUAL_RETRY
    ): HNCMSyncResult = withContext(Dispatchers.IO) {
        val cid = HNCMLogger.newCorrelationId()
        if (!syncMutex.tryLock()) {
            HNCMLogger.info("sync_skipped_already_running", cid, "trigger=${trigger.wireValue}")
            return@withContext HNCMSyncResult.Success(
                fetchedCount = 0,
                newlyRenderedCount = 0,
                flushedAckCount = 0,
                expiredCount = 0,
                correlationId = cid
            )
        }
        try {
            HNCMLogger.info("sync_started", cid, "trigger=${trigger.wireValue}")
            val userId = authProvider.getUserId()?.takeIf { it.isNotBlank() }
                ?: run {
                    HNCMLogger.warn("sync_aborted_unauthenticated", cid, "trigger=${trigger.wireValue}")
                    return@withContext HNCMSyncResult.Failure(
                        message = "Authentication required.",
                        isUnauthorized = true,
                        correlationId = cid
                    )
                }

            inboxManager.loadForUser(userId)
            val expiredCount = inboxManager.expireStaleMessages(userId, nowEpochMillis)
            val prefs = preferencesManager.getCurrent()

            var fetchedCount = 0
            var primaryError: HNCMTransportResult.Failure? = null
            var primaryMissingFn = false
            var primarySucceeded = false

            // 1. Register / refresh device association when user changes or not yet registered
            var deviceId = deviceManager.getRegisteredDeviceId(userId)
            if (deviceId == null || trigger == HNCMSyncTrigger.FIRST_LAUNCH || trigger == HNCMSyncTrigger.ACCOUNT_SWITCHED || trigger == HNCMSyncTrigger.AUTH_RESTORED) {
                when (val regRes = deviceManager.registerDevice(prefs.cloudNotificationsEnabled, cid)) {
                    is HNCMTransportResult.Success -> deviceId = regRes.data.deviceId
                    is HNCMTransportResult.Failure -> {
                        if (regRes.isUnauthorized) {
                            return@withContext HNCMSyncResult.Failure(
                                message = regRes.message,
                                isUnauthorized = true,
                                correlationId = cid
                            )
                        }
                        if (regRes.isNotFoundOrMissingFunction) {
                            primaryMissingFn = true
                            HNCMLogger.warn("hncm_register_device_missing_fallback", cid)
                        } else {
                            primaryError = regRes
                        }
                    }
                }
            }

            // Flush any previously queued offline ACKs (only for messages that actually displayed/read)
            val flushedAcksBefore = if (deviceId != null) ackManager.flushPendingAcks() else 0

            // 2. Primary source: paginated `hncm_sync_messages` RPC
            if (deviceId != null && !primaryMissingFn) {
                val pageLimit = limit.coerceIn(1, 100)
                var cursorIso = inboxManager.getSyncCursor(userId, HNCMMessage.SOURCE_HNCM)?.lastCreatedAtIso
                    ?: deviceManager.getLastSyncIso(userId)
                var page = 0
                var seenAnyFailure = false

                while (page < maxPagesPerSync.coerceAtLeast(1)) {
                    page++
                    val params = JSONObject()
                        .put("p_device_id", deviceId)
                        .put("p_since", cursorIso ?: JSONObject.NULL)
                        .put("p_limit", pageLimit)

                    when (val res = transport.rpcArray("hncm_sync_messages", params)) {
                        is HNCMTransportResult.Failure -> {
                            seenAnyFailure = true
                            if (res.isNotFoundOrMissingFunction) {
                                primaryMissingFn = true
                                HNCMLogger.warn("hncm_sync_messages_missing_fallback", cid)
                            } else {
                                primaryError = res
                                HNCMLogger.warn(
                                    "hncm_rpc_failed",
                                    cid,
                                    "page=$page http=${res.httpStatusCode} transient=${res.isTransientNetworkError}"
                                )
                            }
                            break
                        }
                        is HNCMTransportResult.Success -> {
                            primarySucceeded = true
                            val incoming = parseMessages(res.data, nowEpochMillis, HNCMMessage.SOURCE_HNCM)
                            fetchedCount += incoming.size
                            if (incoming.isNotEmpty()) {
                                inboxManager.upsertMessages(userId, incoming, nowEpochMillis)
                                val newest = findNewestMessage(incoming)
                                if (newest?.createdAtIso != null) {
                                    cursorIso = newest.createdAtIso
                                    // Commit cursor ONLY after durable local upsert succeeds
                                    inboxManager.setSyncCursor(
                                        userId = userId,
                                        source = HNCMMessage.SOURCE_HNCM,
                                        lastCreatedAtIso = newest.createdAtIso,
                                        lastMessageId = newest.id,
                                        nowEpochMillis = nowEpochMillis
                                    )
                                    deviceManager.setLastSyncIso(newest.createdAtIso, userId)
                                }
                            }
                            HNCMLogger.info("hncm_rpc_page_ok", cid, "page=$page retrieved=${incoming.size}")
                            if (incoming.size < pageLimit) break
                        }
                    }
                }
                val err = primaryError
                if (seenAnyFailure && err?.isUnauthorized == true) {
                    return@withContext HNCMSyncResult.Failure(
                        message = err.message,
                        isUnauthorized = true,
                        correlationId = cid
                    )
                }
            }

            // 3. Compatible fallback/bridge source: `public.notifications` (the Inbox table)
            //    Ensures announcements inserted directly into `public.notifications` also post
            //    native Android system notifications via this exact same pipeline (deduped by content_key).
            var fallbackSucceeded = false
            var fallbackError: HNCMTransportResult.Failure? = null
            if (enableLegacyNotificationsFallback) {
                val encodedUid = URLEncoder.encode(userId, "UTF-8")
                val safeLimit = limit.coerceIn(1, 100)
                val query = "notifications?user_id=eq.$encodedUid&select=id,category,title,description,is_read,created_at,reference_type,reference_id,read_at&order=created_at.desc&limit=$safeLimit"
                when (val fbRes = transport.getArray(query)) {
                    is HNCMTransportResult.Success -> {
                        fallbackSucceeded = true
                        val incoming = parseLegacyNotifications(fbRes.data, nowEpochMillis)
                        fetchedCount += incoming.size
                        if (incoming.isNotEmpty()) {
                            inboxManager.upsertMessages(userId, incoming, nowEpochMillis)
                            val newest = findNewestMessage(incoming)
                            if (newest?.createdAtIso != null) {
                                inboxManager.setSyncCursor(
                                    userId = userId,
                                    source = HNCMMessage.SOURCE_NOTIFICATIONS,
                                    lastCreatedAtIso = newest.createdAtIso,
                                    lastMessageId = newest.id,
                                    nowEpochMillis = nowEpochMillis
                                )
                            }
                        }
                        HNCMLogger.info("notifications_fallback_ok", cid, "retrieved=${incoming.size}")
                    }
                    is HNCMTransportResult.Failure -> {
                        fallbackError = fbRes
                        HNCMLogger.warn(
                            "notifications_fallback_failed",
                            cid,
                            "http=${fbRes.httpStatusCode} transient=${fbRes.isTransientNetworkError}"
                        )
                        if (fbRes.isUnauthorized) {
                            return@withContext HNCMSyncResult.Failure(
                                message = fbRes.message,
                                isUnauthorized = true,
                                correlationId = cid
                            )
                        }
                    }
                }
            }

            // 4. Unified local processing pipeline: render ALL undisplayed eligible messages
            //    (includes newly fetched AND previously blocked/failed messages!).
            val pendingToDisplay = inboxManager.getPendingDisplayMessages(userId, nowEpochMillis)
            val allLoaded = inboxManager.messages.value
            val alreadyDisplayedCount = allLoaded.count { it.isDisplayed }

            val displayedContentKeys = allLoaded
                .filter { it.isDisplayed }
                .mapTo(mutableSetOf()) { HNCMMessageInboxManager.computeContentKey(it) }

            var renderedCount = 0
            var failedRenderCount = 0
            var blockedBySystemCount = 0
            var filteredByPrefCount = 0

            // Render oldest-first; prefer SOURCE_HNCM on identical timestamps so the authoritative row gets ACKed
            val orderedCandidates = pendingToDisplay.sortedWith(
                compareBy<HNCMMessage> { it.createdAtEpochMillis }
                    .thenBy { if (it.source == HNCMMessage.SOURCE_HNCM) 0 else 1 }
            )
            for (msg in orderedCandidates) {
                if (!prefs.allows(msg.category)) {
                    filteredByPrefCount++
                    HNCMLogger.info("msg_filtered_preference", cid, "msgId=${msg.id} cat=${msg.category.wireValue}")
                    continue
                }
                val contentKey = HNCMMessageInboxManager.computeContentKey(msg)
                if (contentKey in displayedContentKeys) {
                    inboxManager.markRendered(userId, msg.id, nowEpochMillis)
                    HNCMLogger.info("msg_deduped_cross_source", cid, "msgId=${msg.id} src=${msg.source}")
                    continue
                }
                if (!renderNotifications) continue

                inboxManager.markProcessing(userId, msg.id)
                when (val outcome = notificationRenderer.renderDetailed(msg, cid)) {
                    is HNCMRenderOutcome.Displayed -> {
                        inboxManager.markRendered(userId, msg.id, nowEpochMillis)
                        displayedContentKeys.add(contentKey)
                        renderedCount++
                        // ONLY acknowledge delivery to Supabase AFTER system notification posting succeeded!
                        if (msg.source == HNCMMessage.SOURCE_HNCM && deviceId != null) {
                            ackManager.enqueueDeliveryAck(userId, msg.id)
                        }
                    }
                    is HNCMRenderOutcome.BlockedPermissionDenied -> {
                        blockedBySystemCount++
                        inboxManager.markRenderRetryPending(userId, msg.id, "POST_NOTIFICATIONS_DENIED")
                    }
                    is HNCMRenderOutcome.BlockedAppNotificationsDisabled -> {
                        blockedBySystemCount++
                        inboxManager.markRenderRetryPending(userId, msg.id, "APP_NOTIFICATIONS_DISABLED")
                    }
                    is HNCMRenderOutcome.BlockedChannelDisabled -> {
                        blockedBySystemCount++
                        inboxManager.markRenderRetryPending(userId, msg.id, "CHANNEL_DISABLED:${outcome.channelId}")
                    }
                    is HNCMRenderOutcome.SkippedExpired -> {
                        inboxManager.expireStaleMessages(userId, nowEpochMillis)
                    }
                    is HNCMRenderOutcome.SkippedRead,
                    is HNCMRenderOutcome.SkippedPreferenceDisabled -> Unit
                    is HNCMRenderOutcome.Failed -> {
                        failedRenderCount++
                        inboxManager.markRenderRetryPending(userId, msg.id, outcome.reason)
                    }
                }
            }

            val flushedAcksAfter = if (deviceId != null) ackManager.flushPendingAcks() else 0

            // If BOTH network sources failed and neither succeeded, surface retryable Failure to WorkManager!
            if (!primarySucceeded && !fallbackSucceeded && (primaryError != null || fallbackError != null)) {
                val err = primaryError ?: fallbackError!!
                HNCMLogger.warn(
                    "sync_completed_with_network_failure",
                    cid,
                    "trigger=${trigger.wireValue} transient=${err.isTransientNetworkError}"
                )
                return@withContext HNCMSyncResult.Failure(
                    message = err.message,
                    isUnauthorized = err.isUnauthorized,
                    isTransientNetworkError = err.isTransientNetworkError,
                    correlationId = cid
                )
            }

            HNCMLogger.info(
                "sync_completed",
                cid,
                "trigger=${trigger.wireValue} fetched=$fetchedCount pending=${pendingToDisplay.size} " +
                    "displayed=$renderedCount alreadyDisplayed=$alreadyDisplayedCount " +
                    "blocked=$blockedBySystemCount failedRender=$failedRenderCount " +
                    "filteredPref=$filteredByPrefCount expired=$expiredCount acks=${flushedAcksBefore + flushedAcksAfter}"
            )

            HNCMSyncResult.Success(
                fetchedCount = fetchedCount,
                newlyRenderedCount = renderedCount,
                flushedAckCount = flushedAcksBefore + flushedAcksAfter,
                expiredCount = expiredCount,
                correlationId = cid,
                failedRenderCount = failedRenderCount,
                blockedBySystemCount = blockedBySystemCount,
                alreadyDisplayedCount = alreadyDisplayedCount,
                filteredByPreferenceCount = filteredByPrefCount
            )
        } finally {
            syncMutex.unlock()
        }
    }

    private fun parseMessages(
        array: JSONArray,
        nowEpochMillis: Long,
        source: String
    ): List<HNCMMessage> = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val title = obj.optString("title", "").trim().ifBlank { continue }
            val description = obj.optString("description", "").trim()
            val createdIso = obj.optString("created_at", "").takeIf { it.isNotBlank() && it != "null" }
            val createdMs = parseIsoToMillis(createdIso) ?: nowEpochMillis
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
                    createdAtIso = createdIso,
                    expiresAtEpochMillis = expiresMs,
                    syncedAtEpochMillis = syncedAtMs,
                    readAtEpochMillis = readAtMs,
                    source = source
                )
            )
        }
    }

    private fun parseLegacyNotifications(
        array: JSONArray,
        nowEpochMillis: Long
    ): List<HNCMMessage> = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val title = obj.optString("title", "").trim().ifBlank { continue }
            val description = obj.optString("description", "").trim()
            val createdIso = obj.optString("created_at", "").takeIf { it.isNotBlank() && it != "null" }
            val createdMs = parseIsoToMillis(createdIso) ?: nowEpochMillis
            val isRead = obj.optBoolean("is_read", false)
            val readAtMs = parseIsoToMillis(obj.optString("read_at", ""))
                ?: if (isRead) nowEpochMillis else null
            add(
                HNCMMessage(
                    id = id,
                    title = title,
                    description = description,
                    category = HNCMCategory.fromWire(obj.optString("category", "system")),
                    audienceType = HNCMAudienceType.SPECIFIC_USER,
                    state = if (isRead) HNCMMessageState.READ else HNCMMessageState.AVAILABLE,
                    deepLink = "com.heaven.hyperesports://notifications",
                    referenceType = obj.optString("reference_type", "").takeIf { it.isNotBlank() && it != "null" },
                    referenceId = obj.optString("reference_id", "").takeIf { it.isNotBlank() && it != "null" },
                    createdAtEpochMillis = createdMs,
                    createdAtIso = createdIso,
                    readAtEpochMillis = readAtMs,
                    source = HNCMMessage.SOURCE_NOTIFICATIONS
                )
            )
        }
    }

    private fun findNewestMessage(list: List<HNCMMessage>): HNCMMessage? =
        list.maxWithOrNull(compareBy<HNCMMessage> { it.createdAtEpochMillis }.thenBy { it.id })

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
