package com.example.data.payment.hspvrs

import java.util.Locale

/**
 * Multi-app structured receipt parser supporting Google Pay, PhonePe, BHIM, Paytm,
 * and a generic UPI fallback parser.
 *
 * Strictly preserves explicit FieldStatus (PRESENT / MISSING / NOT_SUPPORTED / UNREADABLE)
 * and never invents missing identifiers, amounts, names, or timestamps.
 */
object ReceiptFieldExtractor {

    private val UPI_ID_REGEX = Regex("\\b([a-zA-Z0-9._\\-]{2,64}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})\\b")
    private val MASKED_UPI_REGEX = Regex("([*xX•]{2,}[a-zA-Z0-9._\\-]{0,16}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})")
    private val AMOUNT_REGEX = Regex("(?:₹|rs\\.?|inr)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE)
    private val UTR_LABEL_REGEX = Regex(
        "(?:utr(?:\\s*(?:no|number|id))?|upi\\s*ref(?:erence)?(?:\\s*(?:no|number|id))?|rrn|bank\\s*ref(?:erence)?)[\\s:=-]*([A-Za-z0-9]{10,22})",
        RegexOption.IGNORE_CASE
    )
    private val UPI_TX_ID_REGEX = Regex(
        "(?:upi\\s*transaction\\s*id|transaction\\s*id|txn\\s*id|order\\s*id)[\\s:=-]*([A-Za-z0-9\\-]{8,36})",
        RegexOption.IGNORE_CASE
    )
    private val BANK_REF_REGEX = Regex(
        "(?:bank\\s*ref(?:erence)?(?:\\s*no)?|imps\\s*ref)[\\s:=-]*([A-Za-z0-9]{8,24})",
        RegexOption.IGNORE_CASE
    )
    private val BARE_12_DIGIT_REGEX = Regex("\\b(\\d{12})\\b")

    private val DATE_TIME_REGEXES = listOf(
        // ISO-8601
        Regex("(\\d{4}-\\d{2}-\\d{2}[T\\s]\\d{2}:\\d{2}(?::\\d{2})?(?:Z|[+-]\\d{2}:?\\d{2})?)"),
        // 28 Dec 2026, 3:08 PM or 28 Dec 2026 at 03:08 pm
        Regex("(\\d{1,2}\\s+[A-Za-z]{3,9}\\s+\\d{4}[,\\s]+(?:at\\s+)?\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*[APap][Mm])?(?:\\s*(?:IST|UTC|GMT))?)"),
        // Dec 28, 2026 3:08 PM
        Regex("([A-Za-z]{3,9}\\s+\\d{1,2},?\\s+\\d{4}[,\\s]+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*[APap][Mm])?(?:\\s*(?:IST|UTC|GMT))?)"),
        // 28/12/2026 15:08 or 28-12-2026, 03:08 PM
        Regex("(\\d{1,2}[/-]\\d{1,2}[/-]\\d{4}[,\\s]+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*[APap][Mm])?(?:\\s*(?:IST|UTC|GMT))?)")
    )

    fun extract(
        ocrOutput: OcrOutput,
        sourcePackage: String? = null,
        nowUtcMs: Long = System.currentTimeMillis()
    ): ExtractedReceiptData {
        val raw = ocrOutput.text?.trim()?.takeIf { it.isNotEmpty() }
        if (raw == null) {
            return ExtractedReceiptData(
                appFamily = detectAppFamily(sourcePackage, ""),
                ocrEngine = ocrOutput.engineName,
                rawText = null,
                direction = ExtractedField(status = ocrOutput.status),
                amount = ExtractedField(status = ocrOutput.status),
                currency = ExtractedField(status = ocrOutput.status),
                utrNumber = ExtractedField(status = ocrOutput.status),
                upiTransactionId = ExtractedField(status = ocrOutput.status),
                bankReference = ExtractedField(status = ocrOutput.status),
                transactionTimeRaw = ExtractedField(status = ocrOutput.status),
                transactionTimeUtcMs = ExtractedField(status = ocrOutput.status),
                payerName = ExtractedField(status = ocrOutput.status),
                payerUpiId = ExtractedField(status = ocrOutput.status),
                beneficiaryName = ExtractedField(status = ocrOutput.status),
                beneficiaryUpiId = ExtractedField(status = ocrOutput.status),
                beneficiaryMaskedSuffix = ExtractedField(status = ocrOutput.status),
                paymentStatus = ExtractedField(status = ocrOutput.status)
            )
        }

        val family = detectAppFamily(sourcePackage, raw)
        val direction = parseDirection(raw)
        val statusPair = parseStatus(raw, family)
        val amountField = parseAmount(raw)
        val currencyField = if (Regex("(?:₹|rs\\.?|inr)", RegexOption.IGNORE_CASE).containsMatchIn(raw)) {
            ExtractedField("INR", FieldStatus.PRESENT, "INR")
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }

        val utrField = parseUtr(raw)
        val txIdField = parseUpiTxId(raw)
        val bankRefField = parseBankRef(raw)
        val timeRaw = parseDateTimeRaw(raw)
        val parsedUtc = timeRaw.value?.let { TimestampVerificationEngine.parseToUtcMillis(it) }
        val timeUtcField = if (parsedUtc != null) {
            ExtractedField(parsedUtc.epochMs, FieldStatus.PRESENT, timeRaw.value)
        } else if (timeRaw.status == FieldStatus.PRESENT) {
            ExtractedField(status = FieldStatus.UNREADABLE, rawText = timeRaw.value)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }

        val beneficiaryNameField = parseBeneficiaryName(raw, family)
        val beneficiaryUpiPair = parseBeneficiaryUpi(raw, family)
        val payerNameField = parsePayerName(raw)
        val payerUpiField = parsePayerUpi(raw, beneficiaryUpiPair.first.value)

        return ExtractedReceiptData(
            appFamily = family,
            ocrEngine = ocrOutput.engineName,
            rawText = raw.take(4000),
            direction = direction,
            amount = amountField,
            currency = currencyField,
            utrNumber = utrField,
            upiTransactionId = txIdField,
            bankReference = bankRefField,
            transactionTimeRaw = timeRaw,
            transactionTimeUtcMs = timeUtcField,
            timezoneHint = parsedUtc?.timezoneLabel,
            payerName = payerNameField,
            payerUpiId = payerUpiField,
            beneficiaryName = beneficiaryNameField,
            beneficiaryUpiId = beneficiaryUpiPair.first,
            beneficiaryMaskedSuffix = beneficiaryUpiPair.second,
            paymentStatus = statusPair.first,
            statusHeading = statusPair.second
        )
    }

    fun detectAppFamily(sourcePackage: String?, rawText: String): ReceiptAppFamily {
        val pkg = sourcePackage?.lowercase(Locale.US).orEmpty()
        val lower = rawText.lowercase(Locale.US)
        return when {
            pkg == "com.google.android.apps.nbu.paisa.user" || "google pay" in lower || "gpay" in lower ->
                ReceiptAppFamily.GOOGLE_PAY
            pkg == "com.phonepe.app" || "phonepe" in lower || "utr:" in lower && "debited from" in lower ->
                ReceiptAppFamily.PHONEPE
            pkg == "in.org.npci.upiapp" || "bhim" in lower || "npci" in lower ->
                ReceiptAppFamily.BHIM
            pkg == "net.one97.paytm" || "paytm" in lower ->
                ReceiptAppFamily.PAYTM
            pkg == "com.myairtelapp" || "airtel payments" in lower || "airtel thanks" in lower ->
                ReceiptAppFamily.AIRTEL_PAYMENTS
            pkg == "com.jio.myjio" || "jiopay" in lower || "myjio" in lower ->
                ReceiptAppFamily.JIOPAY
            else -> ReceiptAppFamily.GENERIC
        }
    }

    private fun parseDirection(raw: String): ExtractedField<TransactionDirection> {
        val lower = raw.lowercase(Locale.US)
        return when {
            Regex("\\b(paid to|sent to|payment to|debited|money sent|you paid|transferred to)\\b").containsMatchIn(lower) ->
                ExtractedField(TransactionDirection.OUTGOING_DEBIT, FieldStatus.PRESENT)
            Regex("\\b(received from|credited to|you received|refund received|cashback received)\\b").containsMatchIn(lower) ->
                ExtractedField(TransactionDirection.INCOMING_CREDIT, FieldStatus.PRESENT)
            else -> ExtractedField(status = FieldStatus.MISSING)
        }
    }

    private fun parseStatus(raw: String, family: ReceiptAppFamily): Pair<ExtractedField<ReceiptPaymentStatus>, String?> {
        val lower = raw.lowercase(Locale.US)
        val reversedMatch = Regex("\\b(reversed|refunded|charged back|bounced)\\b").find(lower)
        if (reversedMatch != null) {
            return ExtractedField(ReceiptPaymentStatus.REVERSED, FieldStatus.PRESENT, reversedMatch.value) to reversedMatch.value
        }
        val failedMatch = Regex("\\b(failed|declined|unsuccessful|cancelled|canceled|payment failed|not completed)\\b").find(lower)
        if (failedMatch != null) {
            return ExtractedField(ReceiptPaymentStatus.FAILED, FieldStatus.PRESENT, failedMatch.value) to failedMatch.value
        }
        val pendingMatch = Regex("\\b(pending|processing|awaiting|in progress|verifying)\\b").find(lower)
        if (pendingMatch != null) {
            return ExtractedField(ReceiptPaymentStatus.PENDING, FieldStatus.PRESENT, pendingMatch.value) to pendingMatch.value
        }
        val successMatch = when (family) {
            ReceiptAppFamily.GOOGLE_PAY -> Regex("\\b(completed|paid|payment successful|sent)\\b").find(lower)
            ReceiptAppFamily.PHONEPE -> Regex("\\b(transaction successful|paid successfully|payment successful|completed)\\b").find(lower)
            ReceiptAppFamily.BHIM -> Regex("\\b(transaction successful|money sent|success|completed)\\b").find(lower)
            ReceiptAppFamily.PAYTM -> Regex("\\b(paid successfully|payment successful|successful|completed)\\b").find(lower)
            else -> Regex("\\b(transaction successful|payment successful|paid successfully|completed|success)\\b").find(lower)
        }
        return if (successMatch != null) {
            ExtractedField(ReceiptPaymentStatus.SUCCESS, FieldStatus.PRESENT, successMatch.value) to successMatch.value
        } else {
            ExtractedField<ReceiptPaymentStatus>(status = FieldStatus.MISSING) to null
        }
    }

    private fun parseAmount(raw: String): ExtractedField<Double> {
        val match = AMOUNT_REGEX.find(raw) ?: return ExtractedField(status = FieldStatus.MISSING)
        val clean = match.groupValues[1].replace(",", "")
        val parsed = clean.toDoubleOrNull()
        return if (parsed != null && parsed.isFinite() && parsed > 0.0) {
            ExtractedField(parsed, FieldStatus.PRESENT, match.value.trim())
        } else {
            ExtractedField(status = FieldStatus.UNREADABLE, rawText = match.value.trim())
        }
    }

    private fun parseUtr(raw: String): ExtractedField<String> {
        val labelled = UTR_LABEL_REGEX.find(raw)?.groupValues?.getOrNull(1)
        if (!labelled.isNullOrBlank()) {
            return ExtractedField(labelled.uppercase(Locale.US), FieldStatus.PRESENT, labelled)
        }
        val bare12 = BARE_12_DIGIT_REGEX.find(raw)?.groupValues?.getOrNull(1)
        return if (!bare12.isNullOrBlank()) {
            ExtractedField(bare12, FieldStatus.PRESENT, bare12)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }
    }

    private fun parseUpiTxId(raw: String): ExtractedField<String> {
        val match = UPI_TX_ID_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim()
        return if (!match.isNullOrBlank()) {
            ExtractedField(match.uppercase(Locale.US), FieldStatus.PRESENT, match)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }
    }

    private fun parseBankRef(raw: String): ExtractedField<String> {
        val match = BANK_REF_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim()
        return if (!match.isNullOrBlank()) {
            ExtractedField(match.uppercase(Locale.US), FieldStatus.PRESENT, match)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }
    }

    private fun parseDateTimeRaw(raw: String): ExtractedField<String> {
        for (regex in DATE_TIME_REGEXES) {
            val found = regex.find(raw)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) {
                return ExtractedField(found, FieldStatus.PRESENT, found)
            }
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun parseBeneficiaryName(raw: String, family: ReceiptAppFamily): ExtractedField<String> {
        val patterns = when (family) {
            ReceiptAppFamily.GOOGLE_PAY -> listOf(
                Regex("(?:To|Paid to)\\s*[:\\-]?\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI|\\s+on\\s+)", RegexOption.IGNORE_CASE)
            )
            ReceiptAppFamily.PHONEPE -> listOf(
                Regex("(?:Paid to|Sent to)\\s*[:\\-]?\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI|\\s+₹|\\s+Rs)", RegexOption.IGNORE_CASE)
            )
            else -> listOf(
                Regex("(?:Paid to|Sent to|To|Beneficiary|Receiver)\\s*[:\\-]?\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI|\\s+₹|\\s+Rs|\\s+on\\s+)", RegexOption.IGNORE_CASE)
            )
        }
        for (p in patterns) {
            val value = p.find(raw)?.groupValues?.getOrNull(1)?.trim()?.trimEnd(',', '.')
            if (!value.isNullOrBlank() && !value.contains("@")) {
                return ExtractedField(value, FieldStatus.PRESENT, value)
            }
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun parseBeneficiaryUpi(
        raw: String,
        @Suppress("UNUSED_PARAMETER") family: ReceiptAppFamily
    ): Pair<ExtractedField<String>, ExtractedField<String>> {
        // Explicit "To:" / "Paid to:" UPI ID first
        val labelledTo = Regex(
            "(?:to|paid to|sent to|beneficiary|receiver|upi id)[\\s:=-]*([a-zA-Z0-9._\\-]{2,64}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})",
            RegexOption.IGNORE_CASE
        ).find(raw)?.groupValues?.getOrNull(1)
        if (!labelledTo.isNullOrBlank()) {
            return ExtractedField(labelledTo.lowercase(Locale.US), FieldStatus.PRESENT, labelledTo) to
                ExtractedField(status = FieldStatus.MISSING)
        }

        // Check masked UPI ID (weaker evidence; explicitly marked separately)
        val masked = MASKED_UPI_REGEX.find(raw)?.groupValues?.getOrNull(1)
        if (!masked.isNullOrBlank()) {
            return ExtractedField<String>(status = FieldStatus.NOT_SUPPORTED, rawText = masked) to
                ExtractedField(masked.lowercase(Locale.US), FieldStatus.PRESENT, masked)
        }

        val firstUpi = UPI_ID_REGEX.find(raw)?.groupValues?.getOrNull(1)
        return if (!firstUpi.isNullOrBlank()) {
            ExtractedField(firstUpi.lowercase(Locale.US), FieldStatus.PRESENT, firstUpi) to
                ExtractedField(status = FieldStatus.MISSING)
        } else {
            ExtractedField<String>(status = FieldStatus.MISSING) to
                ExtractedField<String>(status = FieldStatus.MISSING)
        }
    }

    private fun parsePayerName(raw: String): ExtractedField<String> {
        val m = Regex("(?:From|Paid by|Sender)\\s*[:\\-]\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI)", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.getOrNull(1)?.trim()
        return if (!m.isNullOrBlank() && !m.contains("@")) {
            ExtractedField(m, FieldStatus.PRESENT, m)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }
    }

    private fun parsePayerUpi(raw: String, beneficiaryUpi: String?): ExtractedField<String> {
        val labelled = Regex(
            "(?:from|paid by|sender)[\\s:=-]*([a-zA-Z0-9._\\-]{2,64}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})",
            RegexOption.IGNORE_CASE
        ).find(raw)?.groupValues?.getOrNull(1)
        if (!labelled.isNullOrBlank()) {
            return ExtractedField(labelled.lowercase(Locale.US), FieldStatus.PRESENT, labelled)
        }
        val other = UPI_ID_REGEX.findAll(raw)
            .map { it.groupValues[1].lowercase(Locale.US) }
            .firstOrNull { it != beneficiaryUpi?.lowercase(Locale.US) }
        return if (!other.isNullOrBlank()) {
            ExtractedField(other, FieldStatus.PRESENT, other)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }
    }
}
