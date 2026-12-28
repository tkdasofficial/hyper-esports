package com.example.data.payment.hspvrs

import java.util.Locale

/**
 * Multi-app structured receipt parser supporting Google Pay, PhonePe, Paytm, BHIM,
 * Airtel Payments, JioPay, and generic UPI layouts (both single-line and multiline card layouts).
 *
 * Security invariants:
 * - Strictly preserves explicit FieldStatus (PRESENT / MISSING / NOT_SUPPORTED / UNREADABLE)
 *   and overall OcrProcessingStatus (OCR_SUCCESS / PARTIAL / OCR_FAILED / NOT_RUN).
 * - Never invents missing identifiers, amounts, names, or timestamps.
 * - Never treats "SUCCESS" text inside a screenshot as proof of verified settlement.
 */
object ReceiptFieldExtractor {

    const val MAX_RAW_TEXT_CHARS = 16_000

    private val UPI_ID_REGEX = Regex("\\b([a-zA-Z0-9._\\-]{2,64}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})\\b")
    private val MASKED_UPI_REGEX = Regex("([*xX•]{2,}[a-zA-Z0-9._\\-]{0,16}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})")
    private val AMOUNT_REGEX = Regex("(?:₹|rs\\.?|inr)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE)
    private val BARE_AMOUNT_REGEX = Regex("^([0-9][0-9,]*(?:\\.[0-9]{1,2})?)$")

    private val UTR_LABEL_REGEX = Regex(
        "(?:utr(?:\\s*(?:no\\.?|number|id))?|upi\\s*ref(?:erence)?(?:\\s*(?:no\\.?|number|id))?|rrn|im?ps\\s*ref(?:erence)?(?:\\s*no\\.?)?)[\\s:=-]*([A-Za-z0-9]{10,22})",
        RegexOption.IGNORE_CASE
    )
    private val UPI_TX_ID_REGEX = Regex(
        "(?:upi\\s*transaction\\s*id|transaction\\s*id|txn\\s*id|google\\s*transaction\\s*id|phonepe\\s*transaction\\s*id|order\\s*id)[\\s:=-]*([A-Za-z0-9\\-]{8,36})",
        RegexOption.IGNORE_CASE
    )
    private val BANK_REF_REGEX = Regex(
        "(?:bank\\s*ref(?:erence)?(?:\\s*no\\.?)?|imps\\s*ref(?:erence)?(?:\\s*no\\.?)?|neft\\s*ref(?:erence)?)[\\s:=-]*([A-Za-z0-9]{8,24})",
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

    private val DATE_ONLY_REGEXES = listOf(
        Regex("\\b(\\d{4}-\\d{2}-\\d{2})\\b"),
        Regex("\\b(\\d{1,2}\\s+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\\s+\\d{4})\\b", RegexOption.IGNORE_CASE),
        Regex("\\b((?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\\s+\\d{1,2},?\\s+\\d{4})\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(\\d{1,2}[/-]\\d{1,2}[/-]\\d{4})\\b")
    )

    private val TIME_ONLY_REGEX = Regex(
        "\\b(\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*[APap][Mm])?(?:\\s*(?:IST|UTC|GMT))?)\\b"
    )

    private val LABEL_ONLY_UTR = Regex("^(?:utr|utr\\s*no\\.?|utr\\s*number|upi\\s*ref(?:erence)?(?:\\s*no\\.?)?|rrn)$", RegexOption.IGNORE_CASE)
    private val LABEL_ONLY_TX_ID = Regex("^(?:upi\\s*transaction\\s*id|transaction\\s*id|txn\\s*id|google\\s*transaction\\s*id|order\\s*id)$", RegexOption.IGNORE_CASE)
    private val LABEL_ONLY_BANK_REF = Regex("^(?:bank\\s*ref(?:erence)?(?:\\s*no\\.?)?|imps\\s*ref(?:erence)?)$", RegexOption.IGNORE_CASE)
    private val LABEL_ONLY_AMOUNT = Regex("^(?:amount|amount\\s*paid|paid\\s*amount|total\\s*amount|total)$", RegexOption.IGNORE_CASE)
    private val LABEL_ONLY_TO = Regex("^(?:to|paid\\s*to|sent\\s*to|beneficiary|receiver|payee)$", RegexOption.IGNORE_CASE)
    private val LABEL_ONLY_FROM = Regex("^(?:from|paid\\s*by|debited\\s*from|sender|payer)$", RegexOption.IGNORE_CASE)

    fun extract(
        ocrOutput: OcrOutput,
        sourcePackage: String? = null,
        @Suppress("UNUSED_PARAMETER") nowUtcMs: Long = System.currentTimeMillis()
    ): ExtractedReceiptData {
        val raw = ocrOutput.text?.trim()?.takeIf { it.isNotEmpty() }
        if (raw == null) {
            return ExtractedReceiptData(
                appFamily = detectAppFamily(sourcePackage, ""),
                ocrEngine = ocrOutput.engineName,
                ocrStatus = if (ocrOutput.status == FieldStatus.MISSING) OcrProcessingStatus.NOT_RUN else OcrProcessingStatus.OCR_FAILED,
                rawText = null,
                direction = ExtractedField(status = ocrOutput.status),
                amount = ExtractedField(status = ocrOutput.status),
                currency = ExtractedField(status = ocrOutput.status),
                utrNumber = ExtractedField(status = ocrOutput.status),
                upiTransactionId = ExtractedField(status = ocrOutput.status),
                bankReference = ExtractedField(status = ocrOutput.status),
                transactionDate = ExtractedField(status = ocrOutput.status),
                transactionTime = ExtractedField(status = ocrOutput.status),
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

        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val family = detectAppFamily(sourcePackage, raw)
        val direction = parseDirection(raw)
        val statusPair = parseStatus(raw, family)
        val amountField = parseAmount(raw, lines)
        val currencyField = if (Regex("(?:₹|rs\\.?|inr)", RegexOption.IGNORE_CASE).containsMatchIn(raw)) {
            ExtractedField("INR", FieldStatus.PRESENT, "INR")
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }

        val utrField = parseUtr(raw, lines)
        val txIdField = parseUpiTxId(raw, lines)
        val bankRefField = parseBankRef(raw, lines)
        val extraRefs = collectExtraReferences(utrField.value, txIdField.value, bankRefField.value, raw)

        val timeRaw = parseDateTimeRaw(raw)
        val parsedUtc = timeRaw.value?.let { TimestampVerificationEngine.parseToUtcMillis(it) }
        val timeUtcField = if (parsedUtc != null) {
            ExtractedField(parsedUtc.epochMs, FieldStatus.PRESENT, timeRaw.value)
        } else if (timeRaw.status == FieldStatus.PRESENT) {
            ExtractedField(status = FieldStatus.UNREADABLE, rawText = timeRaw.value)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }

        val dateField = parseDateOnly(raw, timeRaw.value)
        val timeField = parseTimeOnly(raw, timeRaw.value)

        val beneficiaryNameField = parseBeneficiaryName(raw, lines, family)
        val beneficiaryUpiPair = parseBeneficiaryUpi(raw, lines)
        val payerNameField = parsePayerName(raw, lines)
        val payerUpiField = parsePayerUpi(raw, lines, beneficiaryUpiPair.first.value)

        val hasAmount = amountField.status == FieldStatus.PRESENT
        val hasRef = utrField.status == FieldStatus.PRESENT ||
            txIdField.status == FieldStatus.PRESENT ||
            bankRefField.status == FieldStatus.PRESENT
        val hasRecipientOrTime = beneficiaryUpiPair.first.status == FieldStatus.PRESENT ||
            beneficiaryMaskedSuffixPresent(beneficiaryUpiPair.second) ||
            beneficiaryNameField.status == FieldStatus.PRESENT ||
            timeRaw.status == FieldStatus.PRESENT ||
            dateField.status == FieldStatus.PRESENT

        val ocrStatus = when {
            hasAmount && hasRef && hasRecipientOrTime -> OcrProcessingStatus.OCR_SUCCESS
            else -> OcrProcessingStatus.PARTIAL
        }

        return ExtractedReceiptData(
            appFamily = family,
            ocrEngine = ocrOutput.engineName,
            ocrStatus = ocrStatus,
            rawText = raw.take(MAX_RAW_TEXT_CHARS),
            direction = direction,
            amount = amountField,
            currency = currencyField,
            utrNumber = utrField,
            upiTransactionId = txIdField,
            bankReference = bankRefField,
            extraReferences = extraRefs,
            transactionDate = dateField,
            transactionTime = timeField,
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

    private fun beneficiaryMaskedSuffixPresent(field: ExtractedField<String>): Boolean =
        field.status == FieldStatus.PRESENT && !field.value.isNullOrBlank()

    fun detectAppFamily(sourcePackage: String?, rawText: String): ReceiptAppFamily {
        val pkg = sourcePackage?.lowercase(Locale.US).orEmpty()
        val lower = rawText.lowercase(Locale.US)
        return when {
            pkg == "com.google.android.apps.nbu.paisa.user" || "google pay" in lower || "gpay" in lower || "google transaction id" in lower ->
                ReceiptAppFamily.GOOGLE_PAY
            pkg == "com.phonepe.app" || "phonepe" in lower || ("utr:" in lower && "debited from" in lower) ->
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
            Regex("\\b(paid to|sent to|payment to|debited|money sent|you paid|transferred to|paid successfully)\\b").containsMatchIn(lower) ->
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

    private fun parseAmount(raw: String, lines: List<String>): ExtractedField<Double> {
        val match = AMOUNT_REGEX.find(raw)
        if (match != null) {
            val clean = match.groupValues[1].replace(",", "")
            val parsed = clean.toDoubleOrNull()
            return if (parsed != null && parsed.isFinite() && parsed > 0.0) {
                ExtractedField(parsed, FieldStatus.PRESENT, match.value.trim())
            } else {
                ExtractedField(status = FieldStatus.UNREADABLE, rawText = match.value.trim())
            }
        }
        // Multiline fallback: "Amount" label followed by bare numeric line
        val next = findNextLineValue(lines, LABEL_ONLY_AMOUNT)
        if (next != null) {
            val clean = next.replace("₹", "").replace(",", "").trim()
            if (BARE_AMOUNT_REGEX.matches(clean)) {
                val parsed = clean.toDoubleOrNull()
                if (parsed != null && parsed.isFinite() && parsed > 0.0) {
                    return ExtractedField(parsed, FieldStatus.PRESENT, next)
                }
            }
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun parseUtr(raw: String, lines: List<String>): ExtractedField<String> {
        val labelled = UTR_LABEL_REGEX.find(raw)?.groupValues?.getOrNull(1)
        if (!labelled.isNullOrBlank()) {
            return ExtractedField(labelled.uppercase(Locale.US), FieldStatus.PRESENT, labelled)
        }
        val next = findNextLineValue(lines, LABEL_ONLY_UTR)
        if (next != null && Regex("^[A-Za-z0-9]{10,22}$").matches(next.replace(" ", ""))) {
            val clean = next.replace(" ", "").uppercase(Locale.US)
            return ExtractedField(clean, FieldStatus.PRESENT, next)
        }
        val bare12 = BARE_12_DIGIT_REGEX.find(raw)?.groupValues?.getOrNull(1)
        return if (!bare12.isNullOrBlank()) {
            ExtractedField(bare12, FieldStatus.PRESENT, bare12)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }
    }

    private fun parseUpiTxId(raw: String, lines: List<String>): ExtractedField<String> {
        val match = UPI_TX_ID_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!match.isNullOrBlank()) {
            return ExtractedField(match.uppercase(Locale.US), FieldStatus.PRESENT, match)
        }
        val next = findNextLineValue(lines, LABEL_ONLY_TX_ID)
        if (next != null && Regex("^[A-Za-z0-9\\-]{8,36}$").matches(next.replace(" ", ""))) {
            val clean = next.replace(" ", "").uppercase(Locale.US)
            return ExtractedField(clean, FieldStatus.PRESENT, next)
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun parseBankRef(raw: String, lines: List<String>): ExtractedField<String> {
        val match = BANK_REF_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!match.isNullOrBlank()) {
            return ExtractedField(match.uppercase(Locale.US), FieldStatus.PRESENT, match)
        }
        val next = findNextLineValue(lines, LABEL_ONLY_BANK_REF)
        if (next != null && Regex("^[A-Za-z0-9]{8,24}$").matches(next.replace(" ", ""))) {
            val clean = next.replace(" ", "").uppercase(Locale.US)
            return ExtractedField(clean, FieldStatus.PRESENT, next)
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun collectExtraReferences(
        utr: String?,
        txId: String?,
        bankRef: String?,
        raw: String
    ): List<String> {
        val primarySet = setOfNotNull(utr, txId, bankRef).map { it.uppercase(Locale.US) }.toSet()
        val extras = linkedSetOf<String>()
        BARE_12_DIGIT_REGEX.findAll(raw).forEach { m ->
            val candidate = m.groupValues[1].uppercase(Locale.US)
            if (candidate !in primarySet) extras.add(candidate)
        }
        UPI_TX_ID_REGEX.findAll(raw).forEach { m ->
            val candidate = m.groupValues[1].uppercase(Locale.US)
            if (candidate !in primarySet) extras.add(candidate)
        }
        return extras.toList().take(6)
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

    private fun parseDateOnly(raw: String, dateTimeRaw: String?): ExtractedField<String> {
        val source = dateTimeRaw ?: raw
        for (regex in DATE_ONLY_REGEXES) {
            val found = regex.find(source)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) {
                return ExtractedField(found, FieldStatus.PRESENT, found)
            }
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun parseTimeOnly(raw: String, dateTimeRaw: String?): ExtractedField<String> {
        val source = dateTimeRaw ?: raw
        val found = TIME_ONLY_REGEX.find(source)?.groupValues?.getOrNull(1)?.trim()
        return if (!found.isNullOrBlank()) {
            ExtractedField(found, FieldStatus.PRESENT, found)
        } else {
            ExtractedField(status = FieldStatus.MISSING)
        }
    }

    private fun parseBeneficiaryName(raw: String, lines: List<String>, family: ReceiptAppFamily): ExtractedField<String> {
        val patterns = when (family) {
            ReceiptAppFamily.GOOGLE_PAY -> listOf(
                Regex("(?:To|Paid to)\\s*[:\\-]?\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI|\\s+on\\s+)", RegexOption.IGNORE_CASE)
            )
            ReceiptAppFamily.PHONEPE -> listOf(
                Regex("(?:Paid to|Sent to)\\s*[:\\-]?\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI|\\s+₹|\\s+Rs)", RegexOption.IGNORE_CASE)
            )
            else -> listOf(
                Regex("(?:Paid to|Sent to|To|Beneficiary|Receiver|Payee)\\s*[:\\-]?\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI|\\s+₹|\\s+Rs|\\s+on\\s+)", RegexOption.IGNORE_CASE)
            )
        }
        for (p in patterns) {
            val value = p.find(raw)?.groupValues?.getOrNull(1)?.trim()?.trimEnd(',', '.')
            if (!value.isNullOrBlank() && !value.contains("@") && !isGenericStopWord(value)) {
                return ExtractedField(value, FieldStatus.PRESENT, value)
            }
        }
        // Multiline fallback: "Paid to" on line N, receiver name on line N+1
        val next = findNextLineValue(lines, LABEL_ONLY_TO)
        if (next != null && !next.contains("@") && next.length in 2..48 && !isGenericStopWord(next)) {
            return ExtractedField(next, FieldStatus.PRESENT, next)
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun parseBeneficiaryUpi(
        raw: String,
        lines: List<String>
    ): Pair<ExtractedField<String>, ExtractedField<String>> {
        // Explicit "To:" / "Paid to:" UPI ID first
        val labelledTo = Regex(
            "(?:to|paid to|sent to|beneficiary|receiver|payee|upi id)[\\s:=-]*([a-zA-Z0-9._\\-]{2,64}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})",
            RegexOption.IGNORE_CASE
        ).find(raw)?.groupValues?.getOrNull(1)
        if (!labelledTo.isNullOrBlank()) {
            return ExtractedField(labelledTo.lowercase(Locale.US), FieldStatus.PRESENT, labelledTo) to
                ExtractedField(status = FieldStatus.MISSING)
        }

        // Multiline: "To" / "Paid to" followed within next 2 lines by UPI ID
        val toIdx = lines.indexOfFirst { LABEL_ONLY_TO.matches(it) }
        if (toIdx >= 0) {
            for (offset in 1..2) {
                val candidate = lines.getOrNull(toIdx + offset) ?: continue
                val upiMatch = UPI_ID_REGEX.find(candidate)?.groupValues?.getOrNull(1)
                if (!upiMatch.isNullOrBlank()) {
                    return ExtractedField(upiMatch.lowercase(Locale.US), FieldStatus.PRESENT, upiMatch) to
                        ExtractedField(status = FieldStatus.MISSING)
                }
            }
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

    private fun parsePayerName(raw: String, lines: List<String>): ExtractedField<String> {
        val m = Regex("(?:From|Paid by|Debited from|Sender|Payer)\\s*[:\\-]\\s*([A-Za-z0-9][A-Za-z0-9 .&'\\-]{1,48})(?:\\n|\\r|\\(|\\s+UPI)", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!m.isNullOrBlank() && !m.contains("@") && !isGenericStopWord(m)) {
            return ExtractedField(m, FieldStatus.PRESENT, m)
        }
        val next = findNextLineValue(lines, LABEL_ONLY_FROM)
        if (next != null && !next.contains("@") && next.length in 2..48 && !isGenericStopWord(next)) {
            return ExtractedField(next, FieldStatus.PRESENT, next)
        }
        return ExtractedField(status = FieldStatus.MISSING)
    }

    private fun parsePayerUpi(raw: String, lines: List<String>, beneficiaryUpi: String?): ExtractedField<String> {
        val labelled = Regex(
            "(?:from|paid by|debited from|sender|payer)[\\s:=-]*([a-zA-Z0-9._\\-]{2,64}@[a-zA-Z][a-zA-Z0-9.\\-]{1,32})",
            RegexOption.IGNORE_CASE
        ).find(raw)?.groupValues?.getOrNull(1)
        if (!labelled.isNullOrBlank()) {
            return ExtractedField(labelled.lowercase(Locale.US), FieldStatus.PRESENT, labelled)
        }
        val fromIdx = lines.indexOfFirst { LABEL_ONLY_FROM.matches(it) }
        if (fromIdx >= 0) {
            for (offset in 1..2) {
                val candidate = lines.getOrNull(fromIdx + offset) ?: continue
                val upiMatch = UPI_ID_REGEX.find(candidate)?.groupValues?.getOrNull(1)
                if (!upiMatch.isNullOrBlank()) {
                    return ExtractedField(upiMatch.lowercase(Locale.US), FieldStatus.PRESENT, upiMatch)
                }
            }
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

    private fun findNextLineValue(lines: List<String>, labelRegex: Regex): String? {
        val idx = lines.indexOfFirst { labelRegex.matches(it.trimEnd(':', '-')) }
        if (idx < 0 || idx + 1 >= lines.size) return null
        return lines[idx + 1].trim().takeIf { it.isNotEmpty() }
    }

    private fun isGenericStopWord(value: String): Boolean {
        val lower = value.lowercase(Locale.US)
        return lower in setOf("upi", "pay", "payment", "transaction", "completed", "successful", "failed", "pending", "view details", "share receipt")
    }
}
