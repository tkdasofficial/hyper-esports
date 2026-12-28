package com.example.data.dus

import androidx.compose.runtime.Immutable

const val DUS_CLIENT_SCHEMA_VERSION = "1.0"
const val DUS_MAX_PAYLOAD_BYTES = 262_144 // 256 KB strict safety cap

@Immutable
data class DusStarterCard(
    val title: String,
    val subtitle: String,
    val prompt: String
)

@Immutable
data class DusLegalPageMeta(
    val pageType: String,
    val version: String,
    val revision: Int,
    val isPublished: Boolean,
    val publishedAt: String? = null,
    val updatedAt: String? = null
)

@Immutable
data class DusClientConfig(
    val schemaVersion: String = DUS_CLIENT_SCHEMA_VERSION,
    val minAppSchemaVersion: String = DUS_CLIENT_SCHEMA_VERSION,
    val configurationVersion: Int = 1,
    val assistantTitle: String = "Support Assistant",
    val welcomeSubtitle: String = "How can I help with your matches, orders, or account today?",
    val composerPlaceholder: String = "Ask Support Assistant...",
    val footerCaption: String = "Help & support replies are based on verified Hyper eSports guides",
    val starterCards: List<DusStarterCard> = emptyList(),
    val starterPrompts: List<String> = emptyList(),
    val allowedRoutes: Set<String> = DusValidator.DEFAULT_ALLOWED_ROUTES,
    val supportedComponents: Set<String> = DusValidator.SUPPORTED_COMPONENTS,
    val featureFlags: Map<String, Boolean> = emptyMap(),
    val legalPages: Map<String, DusLegalPageMeta> = emptyMap(),
    val isFromCache: Boolean = false
) {
    fun isFlagEnabled(key: String, default: Boolean = true): Boolean =
        featureFlags[key] ?: default
}

@Immutable
data class DusAction(
    val label: String,
    val route: String,
    val style: String = "secondary"
)

@Immutable
data class DusKeyValueRow(
    val key: String,
    val value: String
)

@Immutable
data class DusMatchCardData(
    val id: String,
    val title: String,
    val gameName: String,
    val gameMode: String,
    val teamFormat: String,
    val entryFee: Double,
    val prizePool: Double,
    val maxSlots: Int,
    val filledSlots: Int,
    val availableSlots: Int,
    val status: String,
    val registrationOpen: Boolean,
    val startsAt: String,
    val region: String,
    val mapName: String,
    val isRegistered: Boolean
)

@Immutable
sealed interface DusBlock {
    data class Heading(val text: String, val level: Int = 2) : DusBlock
    data class Paragraph(val text: String) : DusBlock
    data class Caption(val text: String) : DusBlock
    data class BulletList(val items: List<String>) : DusBlock
    data class NumberedList(val items: List<String>) : DusBlock
    data class Checklist(val items: List<Pair<String, Boolean>>) : DusBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : DusBlock
    data class KeyValueCard(val title: String, val rows: List<DusKeyValueRow>) : DusBlock
    data class MatchList(val items: List<DusMatchCardData>) : DusBlock
    data class WalletCard(
        val totalBalance: Double,
        val depositBalance: Double,
        val winningBalance: Double,
        val currency: String = "INR"
    ) : DusBlock
    data class PaymentCard(
        val orderId: String,
        val orderCode: String,
        val amount: Double,
        val status: String,
        val attempts: Int,
        val slaLabel: String,
        val rejectionReason: String
    ) : DusBlock
    data class SupportTicketCard(
        val ticketCode: String,
        val status: String,
        val text: String
    ) : DusBlock
    data class StatusCard(
        val title: String,
        val status: String,
        val text: String
    ) : DusBlock
    data class Banner(
        val kind: BannerKind,
        val title: String,
        val text: String
    ) : DusBlock
    data class ExpandableCard(val title: String, val body: String) : DusBlock
    data class ActionGroup(val actions: List<DusAction>) : DusBlock
    data class WorkflowCard(
        val workflowKey: String,
        val title: String,
        val authProvider: String = "email",
        val minLength: Int = 6,
        val route: String? = null
    ) : DusBlock
    data class MarkdownBlock(val markdown: String) : DusBlock
    data object Divider : DusBlock
    data class UnsupportedFallback(val rawType: String) : DusBlock
}

enum class BannerKind {
    INFO,
    WARNING,
    SUCCESS,
    ERROR
}

@Immutable
data class DusEnvelope(
    val schemaVersion: String = DUS_CLIENT_SCHEMA_VERSION,
    val responseId: String = "",
    val type: String = "structured_response",
    val configurationVersion: Int = 1,
    val content: List<DusBlock> = emptyList(),
    val actions: List<DusAction> = emptyList()
)
