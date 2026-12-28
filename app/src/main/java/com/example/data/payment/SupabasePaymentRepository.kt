package com.example.data.payment

import android.content.Context
import com.example.data.supabase.SupabaseDateFormatter
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class EvidenceSubmissionResult(
    val orderId: String,
    val orderCode: String,
    val status: PaymentOrderStatus,
    val evidenceId: String,
    val supportTicketCode: String?,
    val slaLabel: String,
    val message: String
)

class SupabasePaymentRepository(
    private val context: Context,
    private val client: SupabaseRestClient,
    private val currentUserIdProvider: () -> String?
) {
    private val dao by lazy { PaymentContinuityDatabase.getInstance(context).dao() }
    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingCreateKeys = ConcurrentHashMap<Int, String>()
    private val pendingRestartKeys = ConcurrentHashMap<String, String>()

    private val _entryConfig = MutableStateFlow(PaymentEntryConfig())
    val entryConfig: StateFlow<PaymentEntryConfig> = _entryConfig.asStateFlow()

    private val _orders = MutableStateFlow<List<PaymentOrder>>(emptyList())
    val orders: StateFlow<List<PaymentOrder>> = _orders.asStateFlow()

    private val _activeOrder = MutableStateFlow<PaymentOrder?>(null)
    val activeOrder: StateFlow<PaymentOrder?> = _activeOrder.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    suspend fun loadEntryConfig(): PaymentEntryConfig {
        val res = client.rpcObject("get_payment_entry_config", JSONObject())
        if (res is SupabaseResult.Success && res.data != null) {
            val obj = res.data
            val presetsArr = obj.optJSONArray("preset_amounts")
            val presets = buildList {
                if (presetsArr != null) {
                    for (i in 0 until presetsArr.length()) {
                        val v = presetsArr.optInt(i, -1)
                        if (v > 0) add(v)
                    }
                }
            }.ifEmpty { listOf(20, 50, 100, 200, 500, 1000) }
            val methodsArr = obj.optJSONArray("allowed_methods")
            val methods = buildList {
                if (methodsArr != null) {
                    for (i in 0 until methodsArr.length()) {
                        val m = methodsArr.optString(i, "")
                        if (m.isNotBlank()) add(m)
                    }
                }
            }.ifEmpty { listOf("bhim", "gpay", "phonepe", "paytm", "more") }

            val cfg = PaymentEntryConfig(
                isConfigured = obj.optBoolean("is_configured", false),
                minAmount = obj.optDouble("min_amount", 10.0).toInt().coerceAtLeast(1),
                maxAmount = obj.optDouble("max_amount", 10000.0).toInt().coerceAtLeast(10),
                presetAmounts = presets,
                orderTimeoutSeconds = obj.optInt("order_timeout_seconds", 120).coerceIn(60, 900),
                allowedMethods = methods,
                currency = obj.optString("currency", "INR").ifBlank { "INR" }
            )
            _entryConfig.value = cfg
            return cfg
        }
        return _entryConfig.value
    }

    suspend fun refreshOrders() {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() } ?: return
        _isLoading.value = true
        _error.value = null
        // Hydrate from Room cache immediately if memory list is empty
        if (_orders.value.isEmpty()) {
            val cached = runCatching { dao.observeOrders(uid).firstOrNull() }.getOrNull().orEmpty()
            if (cached.isNotEmpty()) {
                val hydrated = cached.map { entity ->
                    val cachedAttempts = runCatching {
                        dao.getAttemptsForOrder(entity.id, uid).map { it.toAttemptModel() }
                    }.getOrNull().orEmpty()
                    entity.toModel(attempts = cachedAttempts)
                }
                _orders.value = hydrated
            }
        }
        when (val res = client.rpcArray("get_my_payment_orders", JSONObject())) {
            is SupabaseResult.Success -> {
                val parsed = buildList {
                    for (i in 0 until res.data.length()) {
                        parseOrder(res.data.optJSONObject(i))?.let { add(it) }
                    }
                }
                _orders.value = parsed
                // Keep active order in sync if open
                _activeOrder.value?.let { curr ->
                    parsed.find { it.id == curr.id }?.let { updated ->
                        _activeOrder.value = if (updated.upiId.isNullOrBlank() && updated.status.isPayableNow) {
                            updated.copy(
                                upiId = curr.upiId,
                                activeAttemptCode = updated.activeAttemptCode ?: curr.activeAttemptCode,
                                attempts = updated.attempts.ifEmpty { curr.attempts },
                                evidence = updated.evidence.ifEmpty { curr.evidence }
                            )
                        } else updated
                    }
                }
                runCatching { dao.upsertOrders(parsed.map { it.toEntity(uid) }) }
            }
            is SupabaseResult.Failure -> _error.value = res.message
        }
        _isLoading.value = false
    }

    suspend fun createOrder(amount: Int, idempotencyKey: String? = null): Result<PaymentOrder> {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Please sign in to add funds."))
        val effectiveKey = idempotencyKey ?: pendingCreateKeys.getOrPut(amount) { UUID.randomUUID().toString() }
        val params = JSONObject()
            .put("p_amount", amount)
            .put("p_idempotency_key", effectiveKey)
        return when (val res = client.rpcObject("create_payment_order", params)) {
            is SupabaseResult.Success -> {
                pendingCreateKeys.remove(amount)
                val obj = res.data ?: return Result.failure(IllegalStateException("Empty order response."))
                val order = parseOrder(obj) ?: return Result.failure(IllegalStateException("Unable to read payment order."))
                _activeOrder.value = order
                _orders.value = listOf(order) + _orders.value.filterNot { it.id == order.id }
                persistOrderAndAttempts(uid, order)
                Result.success(order)
            }
            is SupabaseResult.Failure -> {
                if (!isTransientFailure(res.message)) {
                    pendingCreateKeys.remove(amount)
                }
                Result.failure(IllegalStateException(res.message))
            }
        }
    }

    suspend fun fetchOrderDetails(orderId: String): Result<PaymentOrder> {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Please sign in."))
        val params = JSONObject().put("p_order_id", orderId)
        return when (val res = client.rpcObject("get_payment_order_details", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return Result.failure(IllegalStateException("Order not found."))
                val order = parseOrder(obj) ?: return Result.failure(IllegalStateException("Invalid order payload."))
                _activeOrder.value = order
                _orders.value = _orders.value.map { if (it.id == order.id) order else it }
                    .let { list -> if (list.any { it.id == order.id }) list else listOf(order) + list }
                persistOrderAndAttempts(uid, order)
                Result.success(order)
            }
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
    }

    suspend fun restartExpiredOrder(
        orderId: String,
        idempotencyKey: String? = null
    ): Result<PaymentOrder> {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Please sign in."))
        val effectiveKey = idempotencyKey ?: pendingRestartKeys.getOrPut(orderId) { UUID.randomUUID().toString() }
        val params = JSONObject()
            .put("p_order_id", orderId)
            .put("p_idempotency_key", effectiveKey)
        return when (val res = client.rpcObject("restart_payment_order", params)) {
            is SupabaseResult.Success -> {
                pendingRestartKeys.remove(orderId)
                val obj = res.data ?: return Result.failure(IllegalStateException("Empty restart response."))
                val order = parseOrder(obj) ?: return Result.failure(IllegalStateException("Invalid restart response."))
                _activeOrder.value = order
                _orders.value = listOf(order) + _orders.value.filterNot { it.id == order.id }
                persistOrderAndAttempts(uid, order)
                Result.success(order)
            }
            is SupabaseResult.Failure -> {
                if (!isTransientFailure(res.message)) {
                    pendingRestartKeys.remove(orderId)
                }
                Result.failure(IllegalStateException(res.message))
            }
        }
    }

    suspend fun recordSelectedUpiApp(attemptId: String, packageName: String) {
        val params = JSONObject()
            .put("p_attempt_id", attemptId)
            .put("p_upi_package", packageName)
        client.rpc("record_payment_attempt_upi_app", params)
    }

    suspend fun submitEvidence(
        order: PaymentOrder,
        route: PaymentEvidenceRoute,
        evidenceItem: IncomingEvidenceItem? = null,
        textPayload: String? = null,
        userUtr: String? = null,
        userMessage: String? = null
    ): Result<EvidenceSubmissionResult> = withContext(Dispatchers.IO) {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(IllegalStateException("Please sign in first."))

        var uploadedPath: String? = null
        if (evidenceItem != null) {
            val bytes = PaymentEvidenceStorage.readBytesIfExists(evidenceItem.localPath)
                ?: return@withContext Result.failure(IllegalStateException("Receipt file is no longer available on device."))
            val ext = when (evidenceItem.mimeType) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "application/pdf" -> "pdf"
                else -> "jpg"
            }
            val path = "$uid/${order.id}/${UUID.randomUUID()}.$ext"
            when (
                val up = client.uploadPrivateStorageObject(
                    bucket = "payment-evidence",
                    objectPath = path,
                    bytes = bytes,
                    contentType = evidenceItem.mimeType,
                    maxBytes = PaymentEvidenceStorage.MAX_PAYMENT_EVIDENCE_BYTES,
                    allowedMimeTypes = PaymentEvidenceStorage.PAYMENT_ALLOWED_MIMES
                )
            ) {
                is SupabaseResult.Success -> uploadedPath = up.data
                is SupabaseResult.Failure -> return@withContext Result.failure(IllegalStateException(up.message))
            }
        }

        val params = JSONObject()
            .put("p_order_id", order.id)
            .put("p_attempt_id", order.activeAttemptId ?: JSONObject.NULL)
            .put("p_route", route.wireValue)
            .put("p_storage_path", uploadedPath ?: JSONObject.NULL)
            .put("p_mime_type", evidenceItem?.mimeType ?: if (!textPayload.isNullOrBlank()) "text/plain" else JSONObject.NULL)
            .put("p_size_bytes", evidenceItem?.sizeBytes ?: JSONObject.NULL)
            .put("p_sha256_hash", evidenceItem?.sha256Hex ?: JSONObject.NULL)
            .put("p_text_payload", textPayload?.trim()?.take(2000)?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            .put("p_user_utr", userUtr?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            .put("p_user_message", userMessage?.trim()?.take(1000)?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)

        val pendingId = evidenceItem?.let { "${order.id}_${it.sha256Hex.take(16)}" }
        when (val res = client.rpcObject("submit_payment_evidence", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return@withContext Result.failure(IllegalStateException("Empty submission response."))
                if (evidenceItem != null) {
                    PaymentEvidenceStorage.deleteFile(evidenceItem.localPath)
                    if (pendingId != null) runCatching { dao.deletePendingEvidence(pendingId) }
                }
                refreshOrders()
                Result.success(
                    EvidenceSubmissionResult(
                        orderId = obj.optString("order_id", order.id),
                        orderCode = obj.optString("order_code", order.orderCode),
                        status = PaymentOrderStatus.fromWire(obj.optString("status", "manual_review_pending")),
                        evidenceId = obj.optString("evidence_id", ""),
                        supportTicketCode = obj.optString("support_ticket_code", "")
                            .takeIf { it.isNotBlank() && it != "null" },
                        slaLabel = obj.optString("sla_label", if (route == PaymentEvidenceRoute.AI_ASSISTED_GALLERY) "24–48 hours" else "24 hours"),
                        message = obj.optString("message", "Submitted for manual verification.")
                    )
                )
            }
            is SupabaseResult.Failure -> {
                if (evidenceItem != null && pendingId != null) {
                    runCatching {
                        dao.upsertPendingEvidence(
                            PendingEvidenceEntity(
                                id = pendingId,
                                userId = uid,
                                orderId = order.id,
                                localPath = evidenceItem.localPath,
                                displayName = evidenceItem.displayName,
                                mimeType = evidenceItem.mimeType,
                                sizeBytes = evidenceItem.sizeBytes,
                                sha256Hex = evidenceItem.sha256Hex,
                                textPayload = textPayload,
                                route = route.wireValue,
                                createdAtMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
                Result.failure(IllegalStateException(res.message))
            }
        }
    }

    suspend fun clearForLogout() {
        val uid = currentUserIdProvider()
        pendingCreateKeys.clear()
        pendingRestartKeys.clear()
        _orders.value = emptyList()
        _activeOrder.value = null
        _error.value = null
        _isLoading.value = false
        withContext(Dispatchers.IO) {
            runCatching {
                if (!uid.isNullOrBlank()) {
                    dao.clearOrdersForUser(uid)
                    dao.clearAttemptsForUser(uid)
                    dao.clearEvidenceForUser(uid)
                } else {
                    dao.clearAllOrders()
                    dao.clearAllAttempts()
                    dao.clearAllEvidence()
                }
            }
            PaymentEvidenceStorage.clearCache(context)
        }
    }

    fun selectActiveOrder(order: PaymentOrder?) {
        _activeOrder.value = order
    }

    fun markOrderExpiredLocally(orderId: String) {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() }
        var transitioned = false
        _orders.value = _orders.value.map {
            if (it.id == orderId && it.status.isPayableNow) {
                transitioned = true
                it.copy(status = PaymentOrderStatus.EXPIRED, upiId = null)
            } else it
        }
        _activeOrder.value?.let { curr ->
            if (curr.id == orderId && curr.status.isPayableNow) {
                transitioned = true
                _activeOrder.value = curr.copy(status = PaymentOrderStatus.EXPIRED, upiId = null)
            }
        }
        if (transitioned && uid != null) {
            dbScope.launch {
                runCatching {
                    dao.updateOrderStatus(
                        orderId = orderId,
                        userId = uid,
                        status = PaymentOrderStatus.EXPIRED.wireValue,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    private fun isTransientFailure(message: String): Boolean {
        val m = message.lowercase()
        return "timeout" in m || "timed out" in m || "network" in m ||
            "connection" in m || "unreachable" in m || "unavailable" in m ||
            "resolve host" in m || "reset" in m || "502" in m || "503" in m || "504" in m
    }

    private suspend fun persistOrderAndAttempts(userId: String, order: PaymentOrder) {
        runCatching {
            dao.upsertOrder(order.toEntity(userId))
            if (order.attempts.isNotEmpty()) {
                dao.upsertAttempts(order.attempts.map { it.toEntity(userId, order.id) })
            }
        }
    }

    private fun parseOrder(obj: JSONObject?): PaymentOrder? {
        if (obj == null) return null
        val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val expiresRaw = obj.optString("expires_at", "")
        val expiresEpoch = SupabaseDateFormatter.parseIsoToMillis(expiresRaw) ?: System.currentTimeMillis()
        val serverTimeRaw = obj.optString("server_time", "")
        val serverEpoch = SupabaseDateFormatter.parseIsoToMillis(serverTimeRaw)
        val serverOffset = if (serverEpoch != null) serverEpoch - System.currentTimeMillis() else 0L

        val attemptsArr = obj.optJSONArray("attempts") ?: JSONArray()
        val attempts = buildList {
            for (i in 0 until attemptsArr.length()) {
                val a = attemptsArr.optJSONObject(i) ?: continue
                val aid = a.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                add(
                    PaymentAttempt(
                        id = aid,
                        attemptNumber = a.optInt("attempt_number", i + 1),
                        attemptCode = a.optString("attempt_code", ""),
                        selectedUpiPackage = a.optString("selected_upi_package", "").takeIf { it.isNotBlank() && it != "null" },
                        status = a.optString("status", "active"),
                        startedAt = SupabaseDateFormatter.formatDateTime(a.optString("started_at", null)),
                        expiresAt = SupabaseDateFormatter.formatDateTime(a.optString("expires_at", null)),
                        endedAt = a.optString("ended_at", "").takeIf { it.isNotBlank() && it != "null" }
                            ?.let { SupabaseDateFormatter.formatDateTime(it) }
                    )
                )
            }
        }

        val evidenceArr = obj.optJSONArray("evidence") ?: JSONArray()
        val evidence = buildList {
            for (i in 0 until evidenceArr.length()) {
                val e = evidenceArr.optJSONObject(i) ?: continue
                val eid = e.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                add(
                    PaymentEvidenceRecord(
                        id = eid,
                        attemptId = e.optString("attempt_id", "").takeIf { it.isNotBlank() && it != "null" },
                        route = PaymentEvidenceRoute.fromWire(e.optString("route")),
                        mimeType = e.optString("mime_type", "").takeIf { it.isNotBlank() && it != "null" },
                        sizeBytes = if (e.isNull("size_bytes")) null else e.optInt("size_bytes"),
                        userUtr = e.optString("user_utr", "").takeIf { it.isNotBlank() && it != "null" },
                        userMessage = e.optString("user_message", "").takeIf { it.isNotBlank() && it != "null" },
                        hasFile = e.optBoolean("has_file", false),
                        createdAt = SupabaseDateFormatter.formatDateTime(e.optString("created_at", null))
                    )
                )
            }
        }

        val activeAttemptId = obj.optString("active_attempt_id", "").takeIf { it.isNotBlank() && it != "null" }
        val explicitAttemptCode = obj.optString("active_attempt_code", "").takeIf { it.isNotBlank() && it != "null" }
        val derivedAttemptCode = explicitAttemptCode
            ?: activeAttemptId?.let { aid -> attempts.firstOrNull { it.id == aid }?.attemptCode }
                ?.takeIf { it.isNotBlank() }

        return PaymentOrder(
            id = id,
            orderCode = obj.optString("order_code", id.take(8).uppercase()),
            amount = obj.optDouble("amount", 0.0),
            currency = obj.optString("currency", "INR").ifBlank { "INR" },
            receiverName = obj.optString("receiver_name", ""),
            upiId = obj.optString("upi_id", "").takeIf { it.isNotBlank() && it != "null" },
            status = PaymentOrderStatus.fromWire(obj.optString("status", "created")),
            attemptCount = obj.optInt("attempt_count", 1).coerceAtLeast(1),
            activeAttemptId = activeAttemptId,
            activeAttemptCode = derivedAttemptCode,
            timeoutSeconds = obj.optInt("timeout_seconds", 120).coerceIn(60, 900),
            expiresAtIso = expiresRaw,
            expiresAtEpochMs = expiresEpoch,
            serverOffsetMs = serverOffset,
            restartedFromAt = obj.optString("restarted_from_at", "").takeIf { it.isNotBlank() && it != "null" }
                ?.let { SupabaseDateFormatter.formatDateTime(it) },
            slaLabel = obj.optString("sla_label", "").takeIf { it.isNotBlank() && it != "null" },
            rejectionReason = obj.optString("rejection_reason", "").takeIf { it.isNotBlank() && it != "null" },
            verifiedAt = obj.optString("verified_at", "").takeIf { it.isNotBlank() && it != "null" }
                ?.let { SupabaseDateFormatter.formatDateTime(it) },
            creditedTransactionId = obj.optString("credited_transaction_id", "").takeIf { it.isNotBlank() && it != "null" },
            supportTicketId = obj.optString("support_ticket_id", "").takeIf { it.isNotBlank() && it != "null" },
            evidenceCount = obj.optInt("evidence_count", evidence.size).coerceAtLeast(evidence.size),
            createdAtLabel = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null), "Just now"),
            updatedAtLabel = SupabaseDateFormatter.formatDateTime(obj.optString("updated_at", null), "Just now"),
            attempts = attempts,
            evidence = evidence
        )
    }

    private fun PaymentOrder.toEntity(userId: String): CachedPaymentOrderEntity =
        CachedPaymentOrderEntity(
            id = id,
            userId = userId,
            orderCode = orderCode,
            amount = amount,
            receiverName = receiverName,
            status = status.wireValue,
            attemptCount = attemptCount,
            activeAttemptId = activeAttemptId,
            activeAttemptCode = activeAttemptCode,
            expiresAtIso = expiresAtIso,
            expiresAtEpochMs = expiresAtEpochMs,
            timeoutSeconds = timeoutSeconds,
            slaLabel = slaLabel,
            rejectionReason = rejectionReason,
            createdAtLabel = createdAtLabel,
            updatedAtMs = System.currentTimeMillis()
        )

    private fun PaymentAttempt.toEntity(userId: String, orderId: String): CachedPaymentAttemptEntity =
        CachedPaymentAttemptEntity(
            id = id,
            userId = userId,
            orderId = orderId,
            attemptNumber = attemptNumber,
            attemptCode = attemptCode,
            selectedUpiPackage = selectedUpiPackage,
            status = status,
            expiresAtEpochMs = SupabaseDateFormatter.parseIsoToMillis(expiresAt) ?: 0L
        )

    private fun CachedPaymentAttemptEntity.toAttemptModel(): PaymentAttempt =
        PaymentAttempt(
            id = id,
            attemptNumber = attemptNumber,
            attemptCode = attemptCode,
            selectedUpiPackage = selectedUpiPackage,
            status = status,
            startedAt = "",
            expiresAt = "",
            endedAt = null
        )

    private fun CachedPaymentOrderEntity.toModel(attempts: List<PaymentAttempt> = emptyList()): PaymentOrder =
        PaymentOrder(
            id = id,
            orderCode = orderCode,
            amount = amount,
            receiverName = receiverName,
            upiId = null, // Never cache raw receiver UPI ID unencrypted on disk
            status = PaymentOrderStatus.fromWire(status),
            attemptCount = attemptCount,
            activeAttemptId = activeAttemptId,
            activeAttemptCode = activeAttemptCode,
            timeoutSeconds = timeoutSeconds,
            expiresAtIso = expiresAtIso,
            expiresAtEpochMs = expiresAtEpochMs,
            slaLabel = slaLabel,
            rejectionReason = rejectionReason,
            createdAtLabel = createdAtLabel,
            updatedAtLabel = createdAtLabel,
            attempts = attempts
        )
}
