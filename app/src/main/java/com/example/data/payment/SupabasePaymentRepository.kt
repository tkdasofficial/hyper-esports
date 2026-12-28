package com.example.data.payment

import android.content.Context
import com.example.data.payment.hspvrs.AuthorizedPaymentApp
import com.example.data.payment.hspvrs.BackendPaymentConfirmationService
import com.example.data.payment.hspvrs.HspvrsPipelineResult
import com.example.data.payment.hspvrs.PaymentSourceDetector
import com.example.data.payment.hspvrs.ReconciliationRecord
import com.example.data.payment.hspvrs.ReconciliationStatus
import com.example.data.payment.hspvrs.WalletRestrictionSummary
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
    val message: String,
    val finalDecision: HspvrsFinalDecision? = null
)

class SupabasePaymentRepository(
    private val context: Context,
    private val client: SupabaseRestClient,
    private val currentUserIdProvider: () -> String?
) : BackendPaymentConfirmationService {
    private val dao by lazy { PaymentContinuityDatabase.getInstance(context).dao() }
    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingCreateKeys = ConcurrentHashMap<Int, String>()

    private val _entryConfig = MutableStateFlow(PaymentEntryConfig())
    val entryConfig: StateFlow<PaymentEntryConfig> = _entryConfig.asStateFlow()

    private val _orders = MutableStateFlow<List<PaymentOrder>>(emptyList())
    val orders: StateFlow<List<PaymentOrder>> = _orders.asStateFlow()

    private val _activeOrder = MutableStateFlow<PaymentOrder?>(null)
    val activeOrder: StateFlow<PaymentOrder?> = _activeOrder.asStateFlow()

    private val _authorizedApps = MutableStateFlow(PaymentSourceDetector.DEFAULT_FALLBACK_REGISTRY)
    val authorizedApps: StateFlow<List<AuthorizedPaymentApp>> = _authorizedApps.asStateFlow()

    private val _reconciliations = MutableStateFlow<List<ReconciliationRecord>>(emptyList())
    val reconciliations: StateFlow<List<ReconciliationRecord>> = _reconciliations.asStateFlow()

    private val _walletRestriction = MutableStateFlow(WalletRestrictionSummary())
    val walletRestriction: StateFlow<WalletRestrictionSummary> = _walletRestriction.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    suspend fun loadAuthorizedPaymentApps(): List<AuthorizedPaymentApp> {
        val cached = runCatching { dao.getCachedAppRegistry() }.getOrNull().orEmpty()
        if (cached.isNotEmpty()) {
            _authorizedApps.value = cached.map { it.toDomain() }
        }
        val res = client.rpcObject("get_authorized_payment_apps", JSONObject())
        if (res is SupabaseResult.Success && res.data != null) {
            val arr = res.data.optJSONArray("apps") ?: JSONArray()
            val parsed = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val pkg = o.optString("package_name", "").trim()
                    if (pkg.isEmpty()) continue
                    val certsArr = o.optJSONArray("signing_cert_sha256") ?: JSONArray()
                    val certs = buildList {
                        for (j in 0 until certsArr.length()) {
                            val h = certsArr.optString(j, "").trim()
                            if (h.isNotEmpty() && h != "null") add(h)
                        }
                    }
                    add(
                        AuthorizedPaymentApp(
                            packageName = pkg,
                            appKey = o.optString("app_key", pkg),
                            displayName = o.optString("display_name", pkg),
                            signingCertSha256 = certs,
                            trustTier = o.optString("trust_tier", "primary"),
                            supportsShareReceipt = o.optBoolean("supports_share_receipt", true),
                            registryVersion = o.optInt("registry_version", 1)
                        )
                    )
                }
            }
            if (parsed.isNotEmpty()) {
                _authorizedApps.value = parsed
                val nowMs = System.currentTimeMillis()
                runCatching { dao.upsertAppRegistry(parsed.map { it.toEntity(nowMs) }) }
            }
        }
        return _authorizedApps.value
    }

    suspend fun refreshReconciliations(): List<ReconciliationRecord> {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() } ?: return emptyList()
        if (_reconciliations.value.isEmpty()) {
            val cached = runCatching { dao.getReconciliationsForUser(uid) }.getOrNull().orEmpty()
            if (cached.isNotEmpty()) {
                _reconciliations.value = cached.map { it.toDomain() }
            }
        }
        val res = client.rpcArray("get_my_payment_reconciliations", JSONObject().put("p_limit", 50))
        if (res is SupabaseResult.Success) {
            val parsed = buildList {
                for (i in 0 until res.data.length()) {
                    val o = res.data.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: continue
                    val oid = o.optString("order_id", "").takeIf { it.isNotBlank() && it != "null" } ?: continue
                    add(
                        ReconciliationRecord(
                            id = id,
                            orderId = oid,
                            attemptId = o.optString("attempt_id", "").takeIf { it.isNotBlank() && it != "null" },
                            utrNumber = o.optString("utr_number", "").takeIf { it.isNotBlank() && it != "null" },
                            expectedAmount = o.optDouble("expected_amount", 0.0),
                            confirmedAmount = if (o.isNull("confirmed_amount")) null else o.optDouble("confirmed_amount"),
                            currency = o.optString("currency", "INR").ifBlank { "INR" },
                            walletTransactionId = o.optString("wallet_transaction_id", "").takeIf { it.isNotBlank() && it != "null" },
                            status = ReconciliationStatus.fromWire(o.optString("reconciliation_status")),
                            reconciledAt = o.optString("reconciled_at", "").takeIf { it.isNotBlank() && it != "null" },
                            updatedAt = o.optString("updated_at", "")
                        )
                    )
                }
            }
            _reconciliations.value = parsed
            runCatching { dao.upsertReconciliations(parsed.map { it.toEntity(uid) }) }
        }
        return _reconciliations.value
    }

    override suspend fun fetchOrderReconciliation(orderId: String): ReconciliationRecord? {
        return refreshReconciliations().firstOrNull { it.orderId == orderId }
    }

    override suspend fun refreshWalletRestrictions(): WalletRestrictionSummary {
        if (currentUserIdProvider().isNullOrBlank()) return _walletRestriction.value
        val res = client.rpcObject("get_my_wallet_restrictions", JSONObject())
        if (res is SupabaseResult.Success && res.data != null) {
            val o = res.data
            val idsArr = o.optJSONArray("affected_order_ids") ?: JSONArray()
            val ids = buildList {
                for (i in 0 until idsArr.length()) {
                    val v = idsArr.optString(i, "").trim()
                    if (v.isNotEmpty() && v != "null") add(v)
                }
            }
            val summary = WalletRestrictionSummary(
                isRestricted = o.optBoolean("is_restricted", false),
                walletStatus = o.optString("wallet_status", "active").ifBlank { "active" },
                restrictionReason = o.optString("restriction_reason", "").takeIf { it.isNotBlank() && it != "null" },
                recoveryPendingCount = o.optInt("recovery_pending_count", 0).coerceAtLeast(0),
                affectedOrderIds = ids
            )
            _walletRestriction.value = summary
            return summary
        }
        return _walletRestriction.value
    }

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
                currency = obj.optString("currency", "INR").ifBlank { "INR" },
                autoVerificationEnabled = obj.optBoolean("auto_verification_enabled", false),
                allowedSettlementGraceSeconds = obj.optInt("allowed_settlement_grace_seconds", 300).coerceIn(60, 1800)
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
        userMessage: String? = null,
        preliminaryAnalysis: HspvrsPipelineResult? = null
    ): Result<EvidenceSubmissionResult> = withContext(Dispatchers.IO) {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(IllegalStateException("Please sign in first."))

        if (route == PaymentEvidenceRoute.SHARE_RECEIPT && order.isExpiredLocally()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Payment Session Expired. Direct evidence submission is disabled for expired sessions. If you already paid, contact Friday Support Assistant with Order ${order.orderCode}."
                )
            )
        }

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

        val effectiveTextPayload = textPayload?.trim()?.takeIf { it.isNotEmpty() }
            ?: preliminaryAnalysis?.extracted?.rawText?.trim()?.takeIf { it.isNotEmpty() }
        val params = JSONObject()
            .put("p_order_id", order.id)
            .put("p_attempt_id", order.activeAttemptId ?: JSONObject.NULL)
            .put("p_route", route.wireValue)
            .put("p_storage_path", uploadedPath ?: JSONObject.NULL)
            .put("p_mime_type", evidenceItem?.mimeType ?: if (!effectiveTextPayload.isNullOrBlank()) "text/plain" else JSONObject.NULL)
            .put("p_size_bytes", evidenceItem?.sizeBytes ?: JSONObject.NULL)
            .put("p_sha256_hash", evidenceItem?.sha256Hex ?: JSONObject.NULL)
            .put("p_text_payload", effectiveTextPayload?.take(2000) ?: JSONObject.NULL)
            .put("p_user_utr", userUtr?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            .put("p_user_message", userMessage?.trim()?.take(1000)?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)

        val pendingId = evidenceItem?.let { "${order.id}_${it.sha256Hex.take(16)}" }
        when (val res = client.rpcObject("submit_payment_evidence", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return@withContext Result.failure(IllegalStateException("Empty submission response."))
                val evidenceId = obj.optString("evidence_id", "")
                if (evidenceItem != null) {
                    PaymentEvidenceStorage.cleanupItem(evidenceItem)
                    if (pendingId != null) runCatching { dao.deletePendingEvidence(pendingId) }
                }
                var finalDecision: HspvrsFinalDecision? = null
                if (preliminaryAnalysis != null && evidenceId.isNotBlank() && evidenceId != "null") {
                    finalDecision = if (order.status.isPayableNow) {
                        evaluateAndFinalizeEvidence(
                            evidenceId = evidenceId,
                            orderId = order.id,
                            attemptId = order.activeAttemptId,
                            analysis = preliminaryAnalysis
                        )
                    } else {
                        recordPreliminaryAnalysis(
                            evidenceId = evidenceId,
                            orderId = order.id,
                            attemptId = order.activeAttemptId,
                            analysis = preliminaryAnalysis
                        )
                        null
                    }
                }
                refreshOrders()
                refreshReconciliations()
                refreshWalletRestrictions()
                val effectiveStatus = finalDecision?.orderStatus
                    ?: PaymentOrderStatus.fromWire(obj.optString("status", "manual_review_pending"))
                val effectiveMessage = finalDecision?.message
                    ?: obj.optString("message", "Submitted for manual verification. Your wallet will be credited only after authorized admin approval.")
                Result.success(
                    EvidenceSubmissionResult(
                        orderId = obj.optString("order_id", order.id),
                        orderCode = obj.optString("order_code", order.orderCode),
                        status = effectiveStatus,
                        evidenceId = evidenceId,
                        supportTicketCode = obj.optString("support_ticket_code", "")
                            .takeIf { it.isNotBlank() && it != "null" },
                        slaLabel = obj.optString("sla_label", if (order.status == PaymentOrderStatus.EXPIRED) "24–48 hours" else "24 hours"),
                        message = effectiveMessage,
                        finalDecision = finalDecision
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
                                createdAtMs = System.currentTimeMillis(),
                                attemptId = order.activeAttemptId,
                                sourceAppPackage = preliminaryAnalysis?.source?.detectedPackage,
                                sourceStatus = preliminaryAnalysis?.source?.state?.wireValue,
                                retryCount = 1,
                                lastError = res.message.take(240),
                                uploadState = "retry_pending"
                            )
                        )
                    }
                }
                Result.failure(IllegalStateException(res.message))
            }
        }
    }

    private suspend fun evaluateAndFinalizeEvidence(
        evidenceId: String,
        orderId: String,
        attemptId: String?,
        analysis: HspvrsPipelineResult
    ): HspvrsFinalDecision? {
        val params = buildAnalysisParams(evidenceId, orderId, attemptId, analysis)
        val res = client.rpcObject("evaluate_and_finalize_payment_evidence", params)
        return when (res) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return null
                HspvrsFinalDecision(
                    decision = HspvrsDecisionCode.fromWire(obj.optString("decision")),
                    orderStatus = PaymentOrderStatus.fromWire(obj.optString("order_status", "manual_review_pending")),
                    message = obj.optString("message", "Receipt submitted for verification."),
                    analysisId = obj.optString("analysis_id", "").takeIf { it.isNotBlank() && it != "null" },
                    walletTransactionId = obj.optString("wallet_transaction_id", "").takeIf { it.isNotBlank() && it != "null" },
                    idempotentReplay = obj.optBoolean("idempotent_replay", false)
                )
            }
            is SupabaseResult.Failure -> {
                // Keep safe fallback: persist preliminary analysis and let order stay manual_review_pending
                runCatching { client.rpcObject("record_payment_evidence_analysis", params) }
                null
            }
        }
    }

    private suspend fun recordPreliminaryAnalysis(
        evidenceId: String,
        orderId: String,
        attemptId: String?,
        analysis: HspvrsPipelineResult
    ) {
        val params = buildAnalysisParams(evidenceId, orderId, attemptId, analysis)
        runCatching { client.rpcObject("record_payment_evidence_analysis", params) }
    }

    private fun buildAnalysisParams(
        evidenceId: String,
        orderId: String,
        attemptId: String?,
        analysis: HspvrsPipelineResult
    ): JSONObject {
        val signalsJson = JSONObject().apply {
            analysis.source.signals.forEach { (k, v) -> put(k, v) }
        }
        val extractedJson = JSONObject().apply {
            put("app_family", analysis.extracted.appFamily.name)
            put("ocr_status", analysis.extracted.ocrStatus.wireValue)
            analysis.extracted.rawText?.take(16_000)?.let { put("raw_ocr_text", it) }
            analysis.extracted.direction.value?.let { put("direction", it.name) }
            analysis.extracted.amount.value?.let { put("amount", it) }
            analysis.extracted.currency.value?.let { put("currency", it) }
            analysis.extracted.utrNumber.value?.let { put("utr_number", it) }
            analysis.extracted.upiTransactionId.value?.let { put("upi_transaction_id", it) }
            analysis.extracted.bankReference.value?.let { put("bank_reference", it) }
            if (analysis.extracted.extraReferences.isNotEmpty()) {
                put("extra_references", JSONArray(analysis.extracted.extraReferences))
            }
            analysis.extracted.payerName.value?.let { put("payer_name", it) }
            analysis.extracted.payerUpiId.value?.let { put("payer_upi_id", it) }
            analysis.extracted.beneficiaryUpiId.value?.let { put("beneficiary_upi_id", it) }
            analysis.extracted.beneficiaryMaskedSuffix.value?.let { put("beneficiary_masked_suffix", it) }
            analysis.extracted.beneficiaryName.value?.let { put("beneficiary_name", it) }
            analysis.extracted.paymentStatus.value?.let { put("payment_status", it.name) }
            analysis.extracted.transactionDate.value?.let { put("transaction_date", it) }
            analysis.extracted.transactionTime.value?.let { put("transaction_time", it) }
            analysis.extracted.transactionTimeRaw.value?.let { put("transaction_time_raw", it) }
            analysis.extracted.timezoneHint?.let { put("timezone_hint", it) }
        }
        val txUtcIso = analysis.extracted.transactionTimeUtcMs.value?.let { ms ->
            java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }.format(java.util.Date(ms))
        }
        return JSONObject()
            .put("p_evidence_id", evidenceId)
            .put("p_order_id", orderId)
            .put("p_attempt_id", attemptId ?: JSONObject.NULL)
            .put("p_source_status", analysis.source.state.wireValue)
            .put("p_source_app_package", analysis.source.detectedPackage ?: JSONObject.NULL)
            .put("p_source_signals", signalsJson)
            .put("p_extracted_fields", extractedJson)
            .put("p_missing_fields", JSONArray(analysis.extracted.missingFieldNames()))
            .put("p_integrity_status", analysis.integrity.state.wireValue)
            .put("p_integrity_findings", JSONArray(analysis.integrity.findings))
            .put("p_timestamp_status", analysis.timestamp.state.wireValue)
            .put("p_timestamp_reason", analysis.timestamp.reason.take(400))
            .put("p_transaction_at_utc", txUtcIso ?: JSONObject.NULL)
            .put("p_ocr_engine", analysis.extracted.ocrEngine.take(64))
            .put("p_risk_score", analysis.risk.riskScore)
            .put("p_risk_classification", analysis.risk.classification.wireValue)
            .put("p_risk_indicators", JSONArray(analysis.risk.indicators))
            .put("p_preliminary_confidence", analysis.risk.confidence.wireValue)
    }

    suspend fun hydrateActiveOrderFromCache(orderId: String): PaymentOrder? {
        val uid = currentUserIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        val cached = runCatching { dao.getOrderById(orderId, uid) }.getOrNull() ?: return null
        val attempts = runCatching { dao.getAttemptsForOrder(orderId, uid).map { it.toAttemptModel() } }.getOrNull().orEmpty()
        val model = cached.toModel(attempts = attempts)
        if (_activeOrder.value == null) {
            _activeOrder.value = model
        }
        return model
    }

    suspend fun clearForLogout() {
        val uid = currentUserIdProvider()
        pendingCreateKeys.clear()
        _orders.value = emptyList()
        _activeOrder.value = null
        _reconciliations.value = emptyList()
        _walletRestriction.value = WalletRestrictionSummary()
        _error.value = null
        _isLoading.value = false
        withContext(Dispatchers.IO) {
            runCatching {
                if (!uid.isNullOrBlank()) {
                    dao.clearOrdersForUser(uid)
                    dao.clearAttemptsForUser(uid)
                    dao.clearEvidenceForUser(uid)
                    dao.clearReconciliationsForUser(uid)
                } else {
                    dao.clearAllOrders()
                    dao.clearAllAttempts()
                    dao.clearAllEvidence()
                    dao.clearAllReconciliations()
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
        val localNow = System.currentTimeMillis()
        val serverOffset = if (serverEpoch != null) serverEpoch - localNow else 0L
        val fetchedElapsed = runCatching { android.os.SystemClock.elapsedRealtime() }.getOrNull()?.takeIf { it > 0L }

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

        val reconObj = obj.optJSONObject("reconciliation")
        val reconStatus = reconObj?.optString("reconciliation_status", "")
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?.let { ReconciliationStatus.fromWire(it) }
        val analysisSummary = obj.optJSONObject("latest_analysis_summary")
        val createdRaw = obj.optString("created_at", "").takeIf { it.isNotBlank() && it != "null" }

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
            serverTimeAtFetchMs = serverEpoch,
            fetchedAtElapsedRealtimeMs = if (serverEpoch != null) fetchedElapsed else null,
            restartedFromAt = obj.optString("restarted_from_at", "").takeIf { it.isNotBlank() && it != "null" }
                ?.let { SupabaseDateFormatter.formatDateTime(it) },
            slaLabel = obj.optString("sla_label", "").takeIf { it.isNotBlank() && it != "null" },
            rejectionReason = obj.optString("rejection_reason", "").takeIf { it.isNotBlank() && it != "null" },
            verifiedAt = obj.optString("verified_at", "").takeIf { it.isNotBlank() && it != "null" }
                ?.let { SupabaseDateFormatter.formatDateTime(it) },
            creditedTransactionId = obj.optString("credited_transaction_id", "").takeIf { it.isNotBlank() && it != "null" },
            supportTicketId = obj.optString("support_ticket_id", "").takeIf { it.isNotBlank() && it != "null" },
            evidenceCount = obj.optInt("evidence_count", evidence.size).coerceAtLeast(evidence.size),
            createdAtLabel = SupabaseDateFormatter.formatDateTime(createdRaw, "Just now"),
            updatedAtLabel = SupabaseDateFormatter.formatDateTime(obj.optString("updated_at", null), "Just now"),
            createdAtIso = createdRaw,
            reconciliationStatus = reconStatus,
            walletRestricted = obj.optBoolean("wallet_restricted", false),
            latestSourceStatus = analysisSummary?.optString("source_status", "")?.takeIf { it.isNotBlank() && it != "null" },
            latestTimestampStatus = analysisSummary?.optString("timestamp_status", "")?.takeIf { it.isNotBlank() && it != "null" },
            lastUpiPackage = obj.optString("last_upi_package", "").takeIf { it.isNotBlank() && it != "null" }
                ?: attempts.firstOrNull { !it.selectedUpiPackage.isNullOrBlank() }?.selectedUpiPackage,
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

    private fun CachedPaymentAppEntity.toDomain(): AuthorizedPaymentApp = AuthorizedPaymentApp(
        packageName = packageName,
        appKey = appKey,
        displayName = displayName,
        signingCertSha256 = signingCertSha256Csv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        trustTier = trustTier,
        supportsShareReceipt = supportsShareReceipt,
        registryVersion = registryVersion
    )

    private fun AuthorizedPaymentApp.toEntity(syncedAtMs: Long): CachedPaymentAppEntity = CachedPaymentAppEntity(
        packageName = packageName,
        appKey = appKey,
        displayName = displayName,
        signingCertSha256Csv = signingCertSha256.joinToString(","),
        trustTier = trustTier,
        supportsShareReceipt = supportsShareReceipt,
        registryVersion = registryVersion,
        syncedAtMs = syncedAtMs
    )

    private fun CachedReconciliationEntity.toDomain(): ReconciliationRecord = ReconciliationRecord(
        id = id,
        orderId = orderId,
        attemptId = attemptId,
        utrNumber = utrNumber,
        expectedAmount = expectedAmount,
        confirmedAmount = confirmedAmount,
        currency = currency,
        walletTransactionId = walletTransactionId,
        status = ReconciliationStatus.fromWire(reconciliationStatus),
        reconciledAt = reconciledAt,
        updatedAt = updatedAt
    )

    private fun ReconciliationRecord.toEntity(userId: String): CachedReconciliationEntity = CachedReconciliationEntity(
        id = id,
        userId = userId,
        orderId = orderId,
        attemptId = attemptId,
        utrNumber = utrNumber,
        expectedAmount = expectedAmount,
        confirmedAmount = confirmedAmount,
        currency = currency,
        walletTransactionId = walletTransactionId,
        reconciliationStatus = status.wireValue,
        reconciledAt = reconciledAt,
        updatedAt = updatedAt
    )
}
