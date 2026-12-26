package com.example.data.ai

import androidx.compose.runtime.Immutable

enum class AiChatRole(val wireValue: String) {
    USER("user"),
    ASSISTANT("assistant"),
    SYSTEM("system");

    companion object {
        fun fromWire(value: String?): AiChatRole = when (value?.lowercase()) {
            "user" -> USER
            "assistant" -> ASSISTANT
            "system" -> SYSTEM
            else -> ASSISTANT
        }
    }
}

enum class AiResponseSource(val wireValue: String, val badgeLabel: String) {
    AI("ai", "AI"),
    TEMPLATE("template", "KEYWORD HELP"),
    SYSTEM("system", "SYSTEM");

    companion object {
        fun fromWire(value: String?): AiResponseSource = when (value?.lowercase()) {
            "ai" -> AI
            "template" -> TEMPLATE
            "system" -> SYSTEM
            else -> TEMPLATE
        }
    }
}

enum class AiTypingPhase {
    IDLE,
    THINKING,
    TYPING
}

@Immutable
data class AiChatSession(
    val id: String,
    val userId: String,
    val title: String = "Support Chat",
    val status: String = "active",
    val messageCount: Int = 0,
    val createdAt: String = ""
)

@Immutable
data class AiChatMessage(
    val id: String,
    val sessionId: String,
    val role: AiChatRole,
    val content: String,
    val source: AiResponseSource = AiResponseSource.TEMPLATE,
    val latencyMs: Int? = null,
    val createdAt: String = "",
    val isStreaming: Boolean = false,
    val matchedTopic: String? = null,
    val matchedKeywords: List<String> = emptyList()
)

@Immutable
data class AiSupportContext(
    val playerName: String,
    val ign: String,
    val walletTotalInr: Int,
    val walletDepositInr: Int,
    val walletWinningInr: Int,
    val joinedMatchCount: Int,
    val teamName: String?,
    val faqCount: Int,
    val faqAnswers: List<Pair<String, String>> = emptyList()
)

data class AiSupportReply(
    val text: String,
    val source: AiResponseSource,
    val quickSuggestions: List<String> = emptyList(),
    val matchedTopic: String? = null,
    val matchedKeywords: List<String> = emptyList()
)
