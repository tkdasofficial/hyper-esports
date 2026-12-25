package com.example.data.validation

object TeamValidation {
    val teamCodeRegex = Regex("^#[A-Z]{3}\\d{4}$")

    val bannedTeamWords = setOf("admin", "official", "hyper", "moderator", "staff")

    fun formatShortCode(raw: String): String {
        val cleaned = raw.trim().uppercase().replace(" ", "")
        return if (cleaned.startsWith("#")) cleaned else "#$cleaned"
    }

    fun validateTeamCode(rawCode: String): String? {
        val normalized = formatShortCode(rawCode)
        return if (!teamCodeRegex.matches(normalized)) {
            "Enter a valid code like #XYZ1234."
        } else null
    }

    fun validateTeamName(name: String, existingNamesLower: Set<String> = emptySet()): String? {
        val trimmed = name.trim()
        if (trimmed.length < 3) return "Team name must be at least 3 characters."
        if (trimmed.length > 24) return "Team name must be 24 characters or less."
        val lower = trimmed.lowercase()
        if (bannedTeamWords.any { lower.contains(it) }) {
            return "That team name is reserved or inappropriate."
        }
        if (lower in existingNamesLower) {
            return "A team with this name already exists."
        }
        return null
    }
}
