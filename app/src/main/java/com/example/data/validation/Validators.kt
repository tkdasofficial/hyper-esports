package com.example.data.validation

import com.example.data.model.GameMode
import com.example.data.model.MatchType
import com.example.data.model.SpecialFormat
import java.util.Calendar

object Validators {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val USERNAME_REGEX = Regex("^[a-zA-Z0-9_]{3,16}$")
    private val DOB_REGEX = Regex("^(\\d{2})/(\\d{2})/(\\d{4})$")
    private val UID_REGEX = Regex("^\\d{8,12}$")

    fun formatDobDigits(raw: String): String {
        val digits = raw.filter { it.isDigit() }.take(8)
        return buildString {
            for (i in digits.indices) {
                append(digits[i])
                if ((i == 1 || i == 3) && i != digits.lastIndex) {
                    append('/')
                }
            }
        }
    }

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> "Email address is required"
            !EMAIL_REGEX.matches(trimmed) -> "Enter a valid email address"
            else -> null
        }
    }

    fun validateOtp(otp: String): String? {
        return when {
            otp.isEmpty() -> "Enter the 8-digit verification code"
            otp.length != 8 || !otp.all { it.isDigit() } -> "Code must be exactly 8 digits"
            else -> null
        }
    }

    fun validateLegalName(name: String): String? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> "Legal name is required"
            trimmed.length < 3 -> "Enter at least 3 characters"
            else -> null
        }
    }

    fun validateUsername(
        username: String,
        takenUsernames: Set<String>,
        currentUsername: String? = null
    ): String? {
        val cleaned = username.trim()
        return when {
            cleaned.isEmpty() -> "Username is required"
            !USERNAME_REGEX.matches(cleaned) -> "3–16 chars: letters, numbers, underscores"
            cleaned.equals(currentUsername, ignoreCase = true) -> null
            takenUsernames.any { it.equals(cleaned, ignoreCase = true) } ->
                "Username is already taken"
            else -> null
        }
    }

    fun validateDateOfBirth(dob: String): String? {
        val cleaned = dob.trim()
        if (cleaned.isEmpty()) return "Date of birth is required"
        val match = DOB_REGEX.matchEntire(cleaned) ?: return "Use DD/MM/YYYY format"
        val day = match.groupValues[1].toIntOrNull() ?: return "Invalid day"
        val month = match.groupValues[2].toIntOrNull() ?: return "Invalid month"
        val year = match.groupValues[3].toIntOrNull() ?: return "Invalid year"
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        return when {
            month !in 1..12 -> "Month must be 01–12"
            day !in 1..31 -> "Day must be 01–31"
            year < 1940 || year > currentYear - 13 -> "Must be at least 13 years old"
            else -> null
        }
    }

    fun validateIgn(ign: String): String? {
        val cleaned = ign.trim()
        return when {
            cleaned.isEmpty() -> "In-Game Name is required"
            cleaned.length < 2 -> "Enter a valid Free Fire IGN"
            else -> null
        }
    }

    fun validateGameUid(uid: String): String? {
        val cleaned = uid.trim()
        return when {
            cleaned.isEmpty() -> "Game UID is required"
            !UID_REGEX.matches(cleaned) -> "UID must be 8–12 digits"
            else -> null
        }
    }

    fun validateAmount(text: String, maxBalance: Int? = null, minAmount: Int = 50): String? {
        val cleaned = text.trim()
        val amount = cleaned.toIntOrNull()
        return when {
            cleaned.isEmpty() -> "Enter an amount"
            amount == null || amount <= 0 -> "Enter a valid whole amount"
            amount < minAmount -> "Minimum amount is ₹$minAmount"
            maxBalance != null && amount > maxBalance -> "Exceeds available balance (₹$maxBalance)"
            else -> null
        }
    }

    fun validateSupportForm(subject: String, message: String): Pair<String?, String?> {
        val subjectErr = when {
            subject.trim().isEmpty() -> "Subject is required"
            subject.trim().length < 4 -> "Subject is too short"
            else -> null
        }
        val messageErr = when {
            message.trim().isEmpty() -> "Message is required"
            message.trim().length < 12 -> "Please describe your issue (12+ chars)"
            else -> null
        }
        return subjectErr to messageErr
    }

    fun isValidTournamentCombination(
        gameMode: GameMode,
        matchType: MatchType,
        specialFormat: SpecialFormat
    ): Boolean {
        if (matchType !in gameMode.supportedMatchTypes()) return false
        if (specialFormat == SpecialFormat.SIX_VS_SIX && !gameMode.supportsSixVsSix()) return false
        return true
    }
}
