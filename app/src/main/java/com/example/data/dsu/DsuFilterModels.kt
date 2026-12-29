package com.example.data.dsu

import androidx.compose.runtime.Immutable
import com.example.data.model.GameMode
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.NotificationCategory
import com.example.data.model.SpecialFormat
import com.example.data.model.Tournament
import com.example.data.model.TournamentStatus
import com.example.data.model.TransactionType
import org.json.JSONArray
import org.json.JSONObject

/**
 * Declarative, safe filter rule matching the Supabase `public.ui_filter_options.filter_rule_json`
 * allowlist. Supports remote creation of new filters (e.g., Free Entry, Under ₹50, Featured)
 * without arbitrary expressions, SQL, or code execution.
 */
@Immutable
data class DsuFilterRule(
    val all: Boolean = false,
    val gameMode: String? = null,
    val matchType: String? = null,
    val specialFormat: String? = null,
    val matchRule: String? = null,
    val status: String? = null,
    val minEntryFee: Int? = null,
    val maxEntryFee: Int? = null,
    val freeOnly: Boolean = false,
    val featuredOnly: Boolean = false,
    val recommendedOnly: Boolean = false,
    val hasAvailableSlots: Boolean = false,
    val registrationOpenOnly: Boolean = false,
    val transactionType: String? = null,
    val notificationCategory: String? = null,
    val supportCategory: String? = null,
    val requiresGameModes: Set<String> = emptySet(),
    val value: String? = null
) {
    fun matchesTournament(tournament: Tournament): Boolean {
        if (all) return true
        gameMode?.let { expected ->
            if (!tournament.gameMode.name.equals(expected, ignoreCase = true) &&
                !tournament.gameMode.code.equals(expected, ignoreCase = true)
            ) return false
        }
        matchType?.let { expected ->
            if (!tournament.matchType.name.equals(expected, ignoreCase = true)) return false
        }
        specialFormat?.let { expected ->
            if (!tournament.specialFormat.name.equals(expected, ignoreCase = true)) return false
        }
        matchRule?.let { expected ->
            if (!tournament.matchRule.name.equals(expected, ignoreCase = true)) return false
        }
        status?.let { expected ->
            val mapped = mapTournamentStatusWire(expected)
            if (mapped == null || tournament.status != mapped) return false
        }
        if (freeOnly && tournament.entryFee != 0) return false
        minEntryFee?.let { if (tournament.entryFee < it) return false }
        maxEntryFee?.let { if (tournament.entryFee > it) return false }
        if (featuredOnly && !tournament.isFeatured) return false
        if (recommendedOnly && !tournament.isRecommended) return false
        if (hasAvailableSlots && tournament.isFull) return false
        if (registrationOpenOnly && !tournament.registrationOpen) return false
        return true
    }

    fun isCompatibleWithGameMode(selectedMode: GameMode?): Boolean {
        if (selectedMode == null || requiresGameModes.isEmpty()) return true
        return requiresGameModes.any {
            it.equals(selectedMode.name, ignoreCase = true) ||
                it.equals(selectedMode.code, ignoreCase = true)
        }
    }

    fun toGameModeOrNull(): GameMode? = gameMode?.let { raw ->
        GameMode.entries.firstOrNull {
            it.name.equals(raw, ignoreCase = true) || it.code.equals(raw, ignoreCase = true)
        }
    }

    fun toMatchTypeOrNull(): MatchType? = matchType?.let { raw ->
        MatchType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }

    fun toSpecialFormatOrNull(): SpecialFormat? = specialFormat?.let { raw ->
        SpecialFormat.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }

    fun toMatchRuleOrNull(): MatchRule? = matchRule?.let { raw ->
        MatchRule.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }

    fun toTournamentStatusOrNull(): TournamentStatus? = status?.let(::mapTournamentStatusWire)

    fun toTransactionTypeOrNull(): TransactionType? = transactionType?.let { raw ->
        TransactionType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }

    fun toNotificationCategoryOrNull(): NotificationCategory? = notificationCategory?.let { raw ->
        NotificationCategory.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }

    private fun mapTournamentStatusWire(raw: String): TournamentStatus? = when (raw.trim().uppercase()) {
        "UPCOMING" -> TournamentStatus.UPCOMING
        "LIVE", "ONGOING" -> TournamentStatus.LIVE
        "COMPLETED" -> TournamentStatus.COMPLETED
        "CANCELLED", "CANCELED" -> TournamentStatus.CANCELLED
        else -> null
    }
}

@Immutable
data class DsuFilterOption(
    val optionId: String,
    val label: String,
    val shortLabel: String? = null,
    val description: String? = null,
    val iconKey: String? = null,
    val rule: DsuFilterRule = DsuFilterRule(),
    val localizedLabels: Map<String, String> = emptyMap(),
    val displayOrder: Int = 0,
    val isVisible: Boolean = true,
    val isEnabled: Boolean = true,
    val isDefault: Boolean = false,
    val minAppVersionCode: Int = 100
) {
    fun displayLabel(localeCode: String = "en"): String {
        val localized = localizedLabels[localeCode.lowercase()]?.takeIf { it.isNotBlank() }
        return localized ?: label
    }
}

@Immutable
data class DsuFilterGroup(
    val groupId: String,
    val screenId: String,
    val displayName: String,
    val selectionMode: String = "single",
    val defaultOptionId: String? = null,
    val allowClear: Boolean = false,
    val isVisible: Boolean = true,
    val isEnabled: Boolean = true,
    val displayOrder: Int = 0,
    val options: List<DsuFilterOption> = emptyList()
) {
    fun visibleOptions(appVersionCode: Int = 100): List<DsuFilterOption> {
        if (!isVisible) return emptyList()
        return options
            .filter { it.isVisible && it.minAppVersionCode <= appVersionCode }
            .sortedWith(compareBy<DsuFilterOption> { it.displayOrder }.thenBy { it.optionId })
    }

    fun defaultOption(appVersionCode: Int = 100): DsuFilterOption? {
        val visible = visibleOptions(appVersionCode)
        return visible.firstOrNull { it.optionId == defaultOptionId }
            ?: visible.firstOrNull { it.isDefault }
            ?: visible.firstOrNull()
    }
}

object DsuFilterCatalog {
    const val GROUP_HOME_QUICK = "home_quick_filters"
    const val GROUP_MATCHES_STATUS = "matches_status_filters"
    const val GROUP_WALLET_TRANSACTIONS = "wallet_transaction_filters"
    const val GROUP_NOTIFICATIONS_CATEGORY = "notifications_category_filters"
    const val GROUP_SEARCH_GAME_MODE = "search_game_mode_filters"
    const val GROUP_SEARCH_MATCH_TYPE = "search_match_type_filters"
    const val GROUP_SEARCH_SPECIAL_FORMAT = "search_special_format_filters"
    const val GROUP_SEARCH_MATCH_RULE = "search_match_rule_filters"
    const val GROUP_SEARCH_STATUS = "search_status_filters"
    const val GROUP_SUPPORT_CATEGORIES = "support_ticket_categories"

    private const val MAX_GROUPS = 30
    private const val MAX_OPTIONS_PER_GROUP = 40

    /**
     * Parses backend JSON from `get_dsu_filter_catalog` or the `filters` section of
     * `dsu_build_bundle_payload`, strictly rejecting unsafe text and bounding size.
     */
    fun parseCatalog(obj: JSONObject?): Map<String, DsuFilterGroup> {
        if (obj == null) return emptyMap()
        val out = linkedMapOf<String, DsuFilterGroup>()
        val keys = obj.keys()
        var count = 0
        while (keys.hasNext() && count < MAX_GROUPS) {
            val groupId = keys.next().trim()
            val g = obj.optJSONObject(groupId) ?: continue
            val screenId = DsuBundleValidator.sanitizeText(g.optString("screen_id", ""), 64)
            if (groupId.isBlank() || screenId.isBlank()) continue
            val options = parseOptions(g.optJSONArray("options"))
            out[groupId] = DsuFilterGroup(
                groupId = groupId,
                screenId = screenId,
                displayName = DsuBundleValidator.sanitizeText(g.optString("display_name", groupId), 80)
                    .ifBlank { groupId },
                selectionMode = g.optString("selection_mode", "single").let {
                    if (it.equals("multi", ignoreCase = true)) "multi" else "single"
                },
                defaultOptionId = optNullableClean(g, "default_option_id", 64),
                allowClear = g.optBoolean("allow_clear", false),
                isVisible = g.optBoolean("is_visible", true),
                isEnabled = g.optBoolean("is_enabled", true),
                displayOrder = g.optInt("display_order", 0),
                options = options
            )
            count++
        }
        return out
    }

    private fun parseOptions(arr: JSONArray?): List<DsuFilterOption> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DsuFilterOption>()
        for (i in 0 until arr.length().coerceAtMost(MAX_OPTIONS_PER_GROUP)) {
            val o = arr.optJSONObject(i) ?: continue
            val optionId = o.optString("option_id", "").trim()
            val label = DsuBundleValidator.sanitizeText(o.optString("label", ""), 48)
            if (optionId.isBlank() || label.isBlank()) continue
            val localized = mutableMapOf<String, String>()
            val locObj = o.optJSONObject("localized_labels")
            if (locObj != null) {
                val locKeys = locObj.keys()
                while (locKeys.hasNext()) {
                    val lang = locKeys.next()
                    val v = DsuBundleValidator.sanitizeText(locObj.optString(lang, ""), 48)
                    if (v.isNotBlank()) localized[lang.lowercase()] = v
                }
            }
            out.add(
                DsuFilterOption(
                    optionId = optionId,
                    label = label,
                    shortLabel = optNullableClean(o, "short_label", 24),
                    description = optNullableClean(o, "description", 200),
                    iconKey = optNullableClean(o, "icon_key", 48),
                    rule = parseRule(o.optJSONObject("rule")),
                    localizedLabels = localized,
                    displayOrder = o.optInt("display_order", i),
                    isVisible = o.optBoolean("is_visible", true),
                    isEnabled = o.optBoolean("is_enabled", true),
                    isDefault = o.optBoolean("is_default", false),
                    minAppVersionCode = o.optInt("min_app_version_code", 100).coerceAtLeast(1)
                )
            )
        }
        return out.sortedWith(compareBy<DsuFilterOption> { it.displayOrder }.thenBy { it.optionId })
    }

    private fun parseRule(obj: JSONObject?): DsuFilterRule {
        if (obj == null) return DsuFilterRule()
        val reqModes = mutableSetOf<String>()
        val reqArr = obj.optJSONArray("requires_game_modes")
        if (reqArr != null) {
            for (i in 0 until reqArr.length().coerceAtMost(8)) {
                DsuBundleValidator.sanitizeText(reqArr.optString(i, ""), 16)
                    .takeIf { it.isNotBlank() }
                    ?.uppercase()
                    ?.let(reqModes::add)
            }
        }
        return DsuFilterRule(
            all = obj.optBoolean("all", false),
            gameMode = optNullableClean(obj, "game_mode", 16),
            matchType = optNullableClean(obj, "match_type", 16),
            specialFormat = optNullableClean(obj, "special_format", 24),
            matchRule = optNullableClean(obj, "match_rule", 24),
            status = optNullableClean(obj, "status", 24),
            minEntryFee = if (obj.has("min_entry_fee") && !obj.isNull("min_entry_fee")) obj.optInt("min_entry_fee").coerceAtLeast(0) else null,
            maxEntryFee = if (obj.has("max_entry_fee") && !obj.isNull("max_entry_fee")) obj.optInt("max_entry_fee").coerceAtLeast(0) else null,
            freeOnly = obj.optBoolean("free_only", false),
            featuredOnly = obj.optBoolean("featured_only", false),
            recommendedOnly = obj.optBoolean("recommended_only", false),
            hasAvailableSlots = obj.optBoolean("has_available_slots", false),
            registrationOpenOnly = obj.optBoolean("registration_open_only", false),
            transactionType = optNullableClean(obj, "transaction_type", 24),
            notificationCategory = optNullableClean(obj, "notification_category", 24),
            supportCategory = optNullableClean(obj, "support_category", 48),
            requiresGameModes = reqModes,
            value = optNullableClean(obj, "value", 48)
        )
    }

    private fun optNullableClean(obj: JSONObject, key: String, maxLen: Int): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.optString(key, "")
        if (raw.isBlank() || raw.equals("null", ignoreCase = true)) return null
        return DsuBundleValidator.sanitizeText(raw, maxLen).takeIf { it.isNotBlank() }
    }

    /**
     * Built-in baseline matching the seeded Supabase rows 1:1. Used only before the first
     * successful fetch or cache hydration so cold offline first-launch remains functional.
     */
    val builtInDefaults: Map<String, DsuFilterGroup> = linkedMapOf(
        GROUP_HOME_QUICK to DsuFilterGroup(
            groupId = GROUP_HOME_QUICK,
            screenId = "home",
            displayName = "Home Quick Filters",
            defaultOptionId = "ALL",
            options = listOf(
                DsuFilterOption("ALL", "All", rule = DsuFilterRule(all = true), displayOrder = 1, isDefault = true),
                DsuFilterOption("BR_SOLO", "BR SOLO", rule = DsuFilterRule(gameMode = "BR", matchType = "SOLO"), displayOrder = 2),
                DsuFilterOption("BR_DUO", "BR DUO", rule = DsuFilterRule(gameMode = "BR", matchType = "DUO"), displayOrder = 3),
                DsuFilterOption("BR_SQUAD", "BR SQUAD", rule = DsuFilterRule(gameMode = "BR", matchType = "SQUAD"), displayOrder = 4),
                DsuFilterOption("CS_1V1", "CS 1V1", rule = DsuFilterRule(gameMode = "CS", matchType = "SOLO"), displayOrder = 5),
                DsuFilterOption("CS_2V2", "CS 2V2", rule = DsuFilterRule(gameMode = "CS", matchType = "DUO"), displayOrder = 6),
                DsuFilterOption("CS_SQUAD", "CS SQUAD", rule = DsuFilterRule(gameMode = "CS", matchType = "SQUAD"), displayOrder = 7),
                DsuFilterOption("LW_1V1", "LW 1V1", rule = DsuFilterRule(gameMode = "LW", matchType = "SOLO"), displayOrder = 8),
                DsuFilterOption("LW_2V2", "LW 2V2", rule = DsuFilterRule(gameMode = "LW", matchType = "DUO"), displayOrder = 9),
                DsuFilterOption("CS_HEADSHOT", "CS HEADSHOT", rule = DsuFilterRule(gameMode = "CS", matchRule = "ONLY_HEADSHOT"), displayOrder = 10),
                DsuFilterOption("LW_HEADSHOT", "LW HEADSHOT", rule = DsuFilterRule(gameMode = "LW", matchRule = "ONLY_HEADSHOT"), displayOrder = 11)
            )
        ),
        GROUP_MATCHES_STATUS to DsuFilterGroup(
            groupId = GROUP_MATCHES_STATUS,
            screenId = "matches",
            displayName = "My Matches Filters",
            defaultOptionId = "UPCOMING",
            options = listOf(
                DsuFilterOption("UPCOMING", "Upcoming", rule = DsuFilterRule(status = "UPCOMING"), displayOrder = 1, isDefault = true),
                DsuFilterOption("ONGOING", "Ongoing", rule = DsuFilterRule(status = "LIVE"), displayOrder = 2),
                DsuFilterOption("COMPLETED", "Completed", rule = DsuFilterRule(status = "COMPLETED"), displayOrder = 3)
            )
        ),
        GROUP_WALLET_TRANSACTIONS to DsuFilterGroup(
            groupId = GROUP_WALLET_TRANSACTIONS,
            screenId = "wallet",
            displayName = "Wallet Transaction Filters",
            defaultOptionId = "ALL",
            allowClear = true,
            options = listOf(
                DsuFilterOption("ALL", "All", rule = DsuFilterRule(all = true), displayOrder = 1, isDefault = true),
                DsuFilterOption("DEPOSIT", "Deposit", rule = DsuFilterRule(transactionType = "DEPOSIT"), displayOrder = 2),
                DsuFilterOption("WITHDRAWAL", "Withdrawal", rule = DsuFilterRule(transactionType = "WITHDRAWAL"), displayOrder = 3),
                DsuFilterOption("ENTRY_FEE", "Entry Fee", rule = DsuFilterRule(transactionType = "ENTRY_FEE"), displayOrder = 4),
                DsuFilterOption("WINNINGS", "Winnings", rule = DsuFilterRule(transactionType = "WINNINGS"), displayOrder = 5),
                DsuFilterOption("REFUND", "Refund", rule = DsuFilterRule(transactionType = "REFUND"), displayOrder = 6)
            )
        ),
        GROUP_NOTIFICATIONS_CATEGORY to DsuFilterGroup(
            groupId = GROUP_NOTIFICATIONS_CATEGORY,
            screenId = "notifications",
            displayName = "Notifications Category Filters",
            defaultOptionId = "ALL",
            allowClear = true,
            options = listOf(
                DsuFilterOption("ALL", "All", rule = DsuFilterRule(all = true), displayOrder = 1, isDefault = true),
                DsuFilterOption("MATCHES", "Matches", rule = DsuFilterRule(notificationCategory = "MATCHES"), displayOrder = 2),
                DsuFilterOption("TEAM", "Team", rule = DsuFilterRule(notificationCategory = "TEAM"), displayOrder = 3),
                DsuFilterOption("WALLET", "Wallet", rule = DsuFilterRule(notificationCategory = "WALLET"), displayOrder = 4)
            )
        ),
        GROUP_SEARCH_GAME_MODE to DsuFilterGroup(
            groupId = GROUP_SEARCH_GAME_MODE,
            screenId = "search",
            displayName = "Search — Game Mode",
            defaultOptionId = "ANY",
            allowClear = true,
            options = listOf(
                DsuFilterOption("ANY", "Any", rule = DsuFilterRule(all = true), displayOrder = 1, isDefault = true),
                DsuFilterOption("BR", "BR", rule = DsuFilterRule(gameMode = "BR"), displayOrder = 2),
                DsuFilterOption("CS", "CS", rule = DsuFilterRule(gameMode = "CS"), displayOrder = 3),
                DsuFilterOption("LW", "LW", rule = DsuFilterRule(gameMode = "LW"), displayOrder = 4)
            )
        ),
        GROUP_SEARCH_MATCH_TYPE to DsuFilterGroup(
            groupId = GROUP_SEARCH_MATCH_TYPE,
            screenId = "search",
            displayName = "Search — Match Type",
            defaultOptionId = "ANY",
            allowClear = true,
            options = listOf(
                DsuFilterOption("ANY", "Any", rule = DsuFilterRule(all = true), displayOrder = 1, isDefault = true),
                DsuFilterOption("SOLO", "Solo", rule = DsuFilterRule(matchType = "SOLO", requiresGameModes = setOf("BR", "CS", "LW")), displayOrder = 2),
                DsuFilterOption("DUO", "Duo", rule = DsuFilterRule(matchType = "DUO", requiresGameModes = setOf("BR", "CS", "LW")), displayOrder = 3),
                DsuFilterOption("SQUAD", "Squad", rule = DsuFilterRule(matchType = "SQUAD", requiresGameModes = setOf("BR", "CS")), displayOrder = 4)
            )
        ),
        GROUP_SEARCH_SPECIAL_FORMAT to DsuFilterGroup(
            groupId = GROUP_SEARCH_SPECIAL_FORMAT,
            screenId = "search",
            displayName = "Search — Special Format",
            defaultOptionId = "STANDARD",
            options = listOf(
                DsuFilterOption("STANDARD", "Standard", rule = DsuFilterRule(specialFormat = "STANDARD", requiresGameModes = setOf("CS", "LW")), displayOrder = 1, isDefault = true),
                DsuFilterOption("SIX_VS_SIX", "6v6", rule = DsuFilterRule(specialFormat = "SIX_VS_SIX", requiresGameModes = setOf("CS")), displayOrder = 2),
                DsuFilterOption("ONE_VS_ONE", "1v1", rule = DsuFilterRule(specialFormat = "ONE_VS_ONE", requiresGameModes = setOf("CS", "LW")), displayOrder = 3),
                DsuFilterOption("TWO_VS_TWO", "2v2", rule = DsuFilterRule(specialFormat = "TWO_VS_TWO", requiresGameModes = setOf("CS", "LW")), displayOrder = 4)
            )
        ),
        GROUP_SEARCH_MATCH_RULE to DsuFilterGroup(
            groupId = GROUP_SEARCH_MATCH_RULE,
            screenId = "search",
            displayName = "Search — Match Rule",
            defaultOptionId = "ANY",
            allowClear = true,
            options = listOf(
                DsuFilterOption("ANY", "Any", rule = DsuFilterRule(all = true), displayOrder = 1, isDefault = true),
                DsuFilterOption("NORMAL", "Normal", rule = DsuFilterRule(matchRule = "NORMAL"), displayOrder = 2),
                DsuFilterOption("ONLY_HEADSHOT", "Only Headshot", rule = DsuFilterRule(matchRule = "ONLY_HEADSHOT"), displayOrder = 3)
            )
        ),
        GROUP_SEARCH_STATUS to DsuFilterGroup(
            groupId = GROUP_SEARCH_STATUS,
            screenId = "search",
            displayName = "Search — Status",
            defaultOptionId = "ANY",
            allowClear = true,
            options = listOf(
                DsuFilterOption("ANY", "Any", rule = DsuFilterRule(all = true), displayOrder = 1, isDefault = true),
                DsuFilterOption("UPCOMING", "Upcoming", rule = DsuFilterRule(status = "UPCOMING"), displayOrder = 2),
                DsuFilterOption("LIVE", "Live", rule = DsuFilterRule(status = "LIVE"), displayOrder = 3),
                DsuFilterOption("COMPLETED", "Completed", rule = DsuFilterRule(status = "COMPLETED"), displayOrder = 4)
            )
        ),
        GROUP_SUPPORT_CATEGORIES to DsuFilterGroup(
            groupId = GROUP_SUPPORT_CATEGORIES,
            screenId = "support",
            displayName = "Support Ticket Categories",
            defaultOptionId = "tournament",
            options = listOf(
                DsuFilterOption("tournament", "Tournament", rule = DsuFilterRule(supportCategory = "Tournament"), displayOrder = 1, isDefault = true),
                DsuFilterOption("payment_wallet", "Payment & Wallet", rule = DsuFilterRule(supportCategory = "Payment & Wallet"), displayOrder = 2),
                DsuFilterOption("account", "Account", rule = DsuFilterRule(supportCategory = "Account"), displayOrder = 3)
            )
        )
    )
}
