package com.example.data.dsu

import androidx.compose.runtime.Immutable

const val DSU_CLIENT_SCHEMA_VERSION = "1.0"
const val DSU_MAX_PAYLOAD_BYTES = 262_144 // 256 KB strict safety cap

@Immutable
data class DsuStarterCard(
    val title: String,
    val subtitle: String,
    val prompt: String
)

@Immutable
data class DsuLegalPageMeta(
    val pageType: String,
    val version: String,
    val revision: Int,
    val isPublished: Boolean,
    val publishedAt: String? = null,
    val updatedAt: String? = null
)

@Immutable
data class DsuClientConfig(
    val schemaVersion: String = DSU_CLIENT_SCHEMA_VERSION,
    val minAppSchemaVersion: String = DSU_CLIENT_SCHEMA_VERSION,
    val configurationVersion: Int = 1,
    val assistantTitle: String = "Support Assistant",
    val welcomeSubtitle: String = "How can I help with your matches, orders, or account today?",
    val composerPlaceholder: String = "Ask Support Assistant...",
    val footerCaption: String = "Help & support replies are based on verified Hyper eSports guides",
    val starterCards: List<DsuStarterCard> = emptyList(),
    val starterPrompts: List<String> = emptyList(),
    val allowedRoutes: Set<String> = DsuValidator.DEFAULT_ALLOWED_ROUTES,
    val supportedComponents: Set<String> = DsuValidator.SUPPORTED_COMPONENTS,
    val featureFlags: Map<String, Boolean> = emptyMap(),
    val legalPages: Map<String, DsuLegalPageMeta> = emptyMap(),
    val isFromCache: Boolean = false
) {
    fun isFlagEnabled(key: String, default: Boolean = true): Boolean =
        featureFlags[key] ?: default
}

@Immutable
data class DsuAction(
    val label: String,
    val route: String,
    val style: String = "secondary"
)

@Immutable
data class DsuKeyValueRow(
    val key: String,
    val value: String
)

@Immutable
data class DsuMatchCardData(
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
sealed interface DsuBlock {
    data class Heading(val text: String, val level: Int = 2) : DsuBlock
    data class Paragraph(val text: String) : DsuBlock
    data class Caption(val text: String) : DsuBlock
    data class BulletList(val items: List<String>) : DsuBlock
    data class NumberedList(val items: List<String>) : DsuBlock
    data class Checklist(val items: List<Pair<String, Boolean>>) : DsuBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : DsuBlock
    data class KeyValueCard(val title: String, val rows: List<DsuKeyValueRow>) : DsuBlock
    data class MatchList(val items: List<DsuMatchCardData>) : DsuBlock
    data class WalletCard(
        val totalBalance: Double,
        val depositBalance: Double,
        val winningBalance: Double,
        val currency: String = "INR"
    ) : DsuBlock
    data class PaymentCard(
        val orderId: String,
        val orderCode: String,
        val amount: Double,
        val status: String,
        val attempts: Int,
        val slaLabel: String,
        val rejectionReason: String
    ) : DsuBlock
    data class SupportTicketCard(
        val ticketCode: String,
        val status: String,
        val text: String
    ) : DsuBlock
    data class StatusCard(
        val title: String,
        val status: String,
        val text: String
    ) : DsuBlock
    data class Banner(
        val kind: BannerKind,
        val title: String,
        val text: String
    ) : DsuBlock
    data class ExpandableCard(val title: String, val body: String) : DsuBlock
    data class ActionGroup(val actions: List<DsuAction>) : DsuBlock
    data class WorkflowCard(
        val workflowKey: String,
        val title: String,
        val authProvider: String = "email",
        val minLength: Int = 6,
        val route: String? = null
    ) : DsuBlock
    data class MarkdownBlock(val markdown: String) : DsuBlock
    data object Divider : DsuBlock
    data class UnsupportedFallback(val rawType: String) : DsuBlock
}

enum class BannerKind {
    INFO,
    WARNING,
    SUCCESS,
    ERROR
}

@Immutable
data class DsuEnvelope(
    val schemaVersion: String = DSU_CLIENT_SCHEMA_VERSION,
    val responseId: String = "",
    val type: String = "structured_response",
    val configurationVersion: Int = 1,
    val content: List<DsuBlock> = emptyList(),
    val actions: List<DsuAction> = emptyList()
)
