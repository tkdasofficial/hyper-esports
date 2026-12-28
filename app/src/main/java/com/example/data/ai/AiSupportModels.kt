package com.example.data.ai

import androidx.compose.runtime.Immutable
import com.example.data.dsu.DsuEnvelope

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
    AI("ai", "ASSISTANT"),
    TEMPLATE("template", "SUPPORT"),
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

enum class SupportFormType(val wireValue: String, val title: String) {
    NONE("none", ""),
    SUPPORT_TICKET("support_ticket", "Support Request Form"),
    BUG_REPORT("bug_report", "Bug Report Form"),
    PAYMENT_EVIDENCE_REVIEW("payment_evidence_review", "Payment Evidence Review");

    companion object {
        fun fromWire(value: String?): SupportFormType = when (value?.trim()?.lowercase()) {
            "support_ticket" -> SUPPORT_TICKET
            "bug_report" -> BUG_REPORT
            "payment_evidence_review" -> PAYMENT_EVIDENCE_REVIEW
            else -> NONE
        }
    }
}

enum class AiTypingPhase {
    IDLE,
    THINKING,
    TYPING
}

@Immutable
data class SupportChannel(
    val id: String,
    val channelKey: String,
    val label: String,
    val channelType: String,
    val value: String
)

@Immutable
data class SupportActionCard(
    val label: String,
    val route: String
)

@Immutable
data class SupportBootstrap(
    val channels: List<SupportChannel> = emptyList(),
    val starterPrompts: List<String> = emptyList(),
    val faqCount: Int = 0,
    val assistantTitle: String = "Support Assistant",
    val engineBrand: String = "Friday",
    val engineOwner: String = "HEAVEN"
)

@Immutable
data class AiChatSession(
    val id: String,
    val userId: String,
    val title: String = "Support Assistant",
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
    val matchedKeywords: List<String> = emptyList(),
    val triggerFormType: SupportFormType = SupportFormType.NONE,
    val attachmentPath: String? = null,
    val attachmentLabel: String? = null,
    val isFormSubmitted: Boolean = false,
    val actionCards: List<SupportActionCard> = emptyList(),
    val detectedLanguage: String = "en",
    val feedbackRating: Int = 0,
    val dsuEnvelope: DsuEnvelope? = null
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
    val matchedKeywords: List<String> = emptyList(),
    val triggerFormType: SupportFormType = SupportFormType.NONE,
    val actionCards: List<SupportActionCard> = emptyList(),
    val detectedLanguage: String = "en",
    val dsuEnvelope: DsuEnvelope? = null
)
