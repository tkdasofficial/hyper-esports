package com.example.data.dsu

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure Kotlin schema registry, compatibility guard, and JSON parser for the
 * Hyper eSports Dynamic System Updates (DSU) architecture.
 *
 * Security guarantees:
 * - Strict component allowlist (unknown types fall back gracefully without crashing).
 * - Strict schema version check & payload size cap.
 * - Strict route allowlist & HTTPS-only safe URL validation.
 * - Zero arbitrary code, script, HTML, or unrestricted Intent execution.
 */
object DsuValidator {

    val SUPPORTED_COMPONENTS: Set<String> = setOf(
        "heading",
        "subheading",
        "paragraph",
        "text_block",
        "caption",
        "bullet_list",
        "numbered_list",
        "checklist",
        "table",
        "key_value_card",
        "match_list",
        "match_card",
        "wallet_card",
        "payment_card",
        "support_ticket_card",
        "status_card",
        "info_banner",
        "warning_card",
        "success_card",
        "error_card",
        "expandable_card",
        "action_group",
        "action_button",
        "link_button",
        "workflow_card",
        "markdown_block",
        "divider"
    )

    val DEFAULT_ALLOWED_ROUTES: Set<String> = setOf(
        "wallet",
        "matches",
        "teams",
        "profile",
        "leaderboard",
        "payment_order",
        "player_details",
        "settings",
        "notifications"
    )

    private val SAFE_ORDER_ROUTE_REGEX = Regex("^transaction_details/[0-9a-fA-F-]{36}$")
    private val SAFE_TOURNAMENT_ROUTE_REGEX = Regex("^tournament_details/[0-9a-fA-F-]{36}$")
    private val SAFE_TEAM_ROUTE_REGEX = Regex("^team_details/[0-9a-fA-F-]{36}$")
    private val SAFE_HTTPS_REGEX = Regex("^https://[a-zA-Z0-9.-]+(:\\d+)?(/.*)?$")

    fun isSchemaCompatible(
        minAppSchemaVersion: String,
        clientSchemaVersion: String = DSU_CLIENT_SCHEMA_VERSION
    ): Boolean {
        val minParts = parseVersion(minAppSchemaVersion) ?: return false
        val clientParts = parseVersion(clientSchemaVersion) ?: return false
        return if (clientParts.first != minParts.first) {
            clientParts.first > minParts.first
        } else {
            clientParts.second >= minParts.second
        }
    }

    fun isRouteAllowed(
        rawRoute: String,
        allowedStaticRoutes: Set<String> = DEFAULT_ALLOWED_ROUTES
    ): Boolean {
        val route = rawRoute.trim()
        if (route.isEmpty() || route.length > 160) return false
        if (route.contains("..") || route.contains("javascript:", ignoreCase = true)) return false
        return route in allowedStaticRoutes ||
            SAFE_ORDER_ROUTE_REGEX.matches(route) ||
            SAFE_TOURNAMENT_ROUTE_REGEX.matches(route) ||
            SAFE_TEAM_ROUTE_REGEX.matches(route)
    }

    fun isSafeExternalUrl(rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (url.length > 512) return false
        return SAFE_HTTPS_REGEX.matches(url)
    }

    fun parseEnvelope(rawJson: String?): DsuEnvelope? {
        if (rawJson.isNullOrBlank()) return null
        if (rawJson.toByteArray(Charsets.UTF_8).size > DSU_MAX_PAYLOAD_BYTES) return null
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        return parseEnvelope(obj)
    }

    fun parseEnvelope(obj: JSONObject?): DsuEnvelope? {
        if (obj == null) return null
        val schemaVersion = obj.optString("schema_version", DSU_CLIENT_SCHEMA_VERSION)
        val meta = obj.optJSONObject("metadata")
        val contentArr = obj.optJSONArray("content") ?: JSONArray()

        val blocks = buildList {
            for (i in 0 until contentArr.length().coerceAtMost(40)) {
                val item = contentArr.optJSONObject(i) ?: continue
                parseBlock(item)?.let { add(it) }
            }
        }
        val actions = parseActions(obj.optJSONArray("actions"))

        if (blocks.isEmpty() && actions.isEmpty()) return null
        return DsuEnvelope(
            schemaVersion = schemaVersion,
            responseId = obj.optString("response_id", ""),
            type = obj.optString("type", "structured_response"),
            configurationVersion = meta?.optInt("configuration_version", 1) ?: 1,
            content = blocks,
            actions = actions
        )
    }

    fun parseClientConfig(obj: JSONObject?, fromCache: Boolean = false): DsuClientConfig? {
        if (obj == null) return null
        val minSchema = obj.optString("min_app_schema_version", DSU_CLIENT_SCHEMA_VERSION)
        if (!isSchemaCompatible(minSchema, DSU_CLIENT_SCHEMA_VERSION)) {
            return null
        }

        val cfg = obj.optJSONObject("config") ?: JSONObject()
        val starters = buildList {
            val arr = cfg.optJSONArray("starter_cards") ?: JSONArray()
            for (i in 0 until arr.length().coerceAtMost(8)) {
                val c = arr.optJSONObject(i) ?: continue
                val title = c.optString("title", "").trim()
                val prompt = c.optString("prompt", "").trim()
                if (title.isNotEmpty() && prompt.isNotEmpty()) {
                    add(
                        DsuStarterCard(
                            title = title,
                            subtitle = c.optString("subtitle", "").trim(),
                            prompt = prompt
                        )
                    )
                }
            }
        }
        val prompts = parseStringArray(cfg.optJSONArray("starter_prompts"), limit = 12)
        val serverRoutes = parseStringArray(cfg.optJSONArray("allowed_routes"), limit = 30)
            .filter { it in DEFAULT_ALLOWED_ROUTES }
            .toSet()
            .ifEmpty { DEFAULT_ALLOWED_ROUTES }
        val serverComponents = parseStringArray(obj.optJSONArray("supported_components"), limit = 60)
            .filter { it in SUPPORTED_COMPONENTS }
            .toSet()
            .ifEmpty { SUPPORTED_COMPONENTS }

        val flagsObj = obj.optJSONObject("feature_flags")
        val flags = buildMap {
            if (flagsObj != null) {
                val keys = flagsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, flagsObj.optBoolean(k, true))
                }
            }
        }

        val legalMetaObj = obj.optJSONObject("legal_pages")
        val legalMeta = buildMap {
            if (legalMetaObj != null) {
                for (allowedType in listOf("TERMS_OF_SERVICE", "PRIVACY_POLICY")) {
                    val entry = legalMetaObj.optJSONObject(allowedType) ?: continue
                    put(
                        allowedType,
                        DsuLegalPageMeta(
                            pageType = allowedType,
                            version = entry.optString("version", "1.0").ifBlank { "1.0" },
                            revision = entry.optInt("revision", 1).coerceAtLeast(1),
                            isPublished = entry.optBoolean("is_published", false),
                            publishedAt = entry.optString("published_at", "").takeIf { it.isNotBlank() && it != "null" },
                            updatedAt = entry.optString("updated_at", "").takeIf { it.isNotBlank() && it != "null" }
                        )
                    )
                }
            }
        }

        return DsuClientConfig(
            schemaVersion = obj.optString("schema_version", DSU_CLIENT_SCHEMA_VERSION),
            minAppSchemaVersion = minSchema,
            configurationVersion = obj.optInt("configuration_version", 1).coerceAtLeast(1),
            assistantTitle = cfg.optString("assistant_title", "Support Assistant").ifBlank { "Support Assistant" },
            welcomeSubtitle = cfg.optString(
                "welcome_subtitle",
                "How can I help with your matches, orders, or account today?"
            ).ifBlank { "How can I help with your matches, orders, or account today?" },
            composerPlaceholder = cfg.optString("composer_placeholder", "Ask Support Assistant...")
                .ifBlank { "Ask Support Assistant..." },
            footerCaption = cfg.optString(
                "footer_caption",
                "Help & support replies are based on verified Hyper eSports guides"
            ).ifBlank { "Help & support replies are based on verified Hyper eSports guides" },
            starterCards = starters,
            starterPrompts = prompts,
            allowedRoutes = serverRoutes,
            supportedComponents = serverComponents,
            featureFlags = flags,
            legalPages = legalMeta,
            isFromCache = fromCache
        )
    }

    private fun parseBlock(obj: JSONObject): DsuBlock? {
        val type = obj.optString("type", "").trim().lowercase()
        if (type.isEmpty()) return null
        if (type !in SUPPORTED_COMPONENTS) {
            return DsuBlock.UnsupportedFallback(type)
        }

        return when (type) {
            "heading" -> obj.optString("text").trim().takeIf { it.isNotEmpty() }?.let { DsuBlock.Heading(it, 2) }
            "subheading" -> obj.optString("text").trim().takeIf { it.isNotEmpty() }?.let { DsuBlock.Heading(it, 3) }
            "paragraph", "text_block" -> obj.optString("text").trim().takeIf { it.isNotEmpty() }?.let { DsuBlock.Paragraph(it) }
            "caption" -> obj.optString("text").trim().takeIf { it.isNotEmpty() }?.let { DsuBlock.Caption(it) }
            "markdown_block" -> obj.optString("text").trim().takeIf { it.isNotEmpty() }?.let { DsuBlock.MarkdownBlock(it) }
            "divider" -> DsuBlock.Divider

            "bullet_list" -> {
                val items = parseStringArray(obj.optJSONArray("items"), limit = 30)
                if (items.isNotEmpty()) DsuBlock.BulletList(items) else null
            }
            "numbered_list" -> {
                val items = parseStringArray(obj.optJSONArray("items"), limit = 30)
                if (items.isNotEmpty()) DsuBlock.NumberedList(items) else null
            }
            "checklist" -> {
                val arr = obj.optJSONArray("items") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length().coerceAtMost(30)) {
                        val entry = arr.optJSONObject(i)
                        if (entry != null) {
                            val label = entry.optString("text", entry.optString("label", "")).trim()
                            if (label.isNotEmpty()) add(label to entry.optBoolean("checked", false))
                        } else {
                            val s = arr.optString(i, "").trim()
                            if (s.isNotEmpty()) add(s to false)
                        }
                    }
                }
                if (items.isNotEmpty()) DsuBlock.Checklist(items) else null
            }
            "table" -> {
                val headers = parseStringArray(obj.optJSONArray("headers"), limit = 10)
                val rowsArr = obj.optJSONArray("rows") ?: JSONArray()
                val rows = buildList {
                    for (i in 0 until rowsArr.length().coerceAtMost(40)) {
                        val r = rowsArr.optJSONArray(i) ?: continue
                        add(parseStringArray(r, limit = 10))
                    }
                }
                if (headers.isNotEmpty()) DsuBlock.Table(headers, rows) else null
            }
            "key_value_card" -> {
                val rowsArr = obj.optJSONArray("rows") ?: JSONArray()
                val rows = buildList {
                    for (i in 0 until rowsArr.length().coerceAtMost(20)) {
                        val r = rowsArr.optJSONObject(i) ?: continue
                        val k = r.optString("key", r.optString("label", "")).trim()
                        val v = r.optString("value", "").trim()
                        if (k.isNotEmpty()) add(DsuKeyValueRow(k, v))
                    }
                }
                if (rows.isNotEmpty()) {
                    DsuBlock.KeyValueCard(obj.optString("title", "Details").ifBlank { "Details" }, rows)
                } else null
            }
            "match_list" -> {
                val arr = obj.optJSONArray("items") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length().coerceAtMost(12)) {
                        parseMatchCard(arr.optJSONObject(i))?.let { add(it) }
                    }
                }
                if (items.isNotEmpty()) DsuBlock.MatchList(items) else null
            }
            "match_card", "tournament_card" -> {
                parseMatchCard(obj)?.let { DsuBlock.MatchList(listOf(it)) }
            }
            "wallet_card" -> DsuBlock.WalletCard(
                totalBalance = obj.optDouble("total_balance", 0.0),
                depositBalance = obj.optDouble("deposit_balance", 0.0),
                winningBalance = obj.optDouble("winning_balance", 0.0),
                currency = obj.optString("currency", "INR").ifBlank { "INR" }
            )
            "payment_card" -> {
                val code = obj.optString("order_code", "").trim()
                if (code.isEmpty()) null else DsuBlock.PaymentCard(
                    orderId = obj.optString("order_id", "").trim(),
                    orderCode = code,
                    amount = obj.optDouble("amount", 0.0),
                    status = obj.optString("status", "pending").trim(),
                    attempts = obj.optInt("attempts", 0),
                    slaLabel = obj.optString("sla_label", "").trim(),
                    rejectionReason = obj.optString("rejection_reason", "").trim()
                )
            }
            "support_ticket_card" -> {
                val code = obj.optString("ticket_code", "").trim()
                if (code.isEmpty()) null else DsuBlock.SupportTicketCard(
                    ticketCode = code,
                    status = obj.optString("status", "open").trim(),
                    text = obj.optString("text", "").trim()
                )
            }
            "status_card" -> DsuBlock.StatusCard(
                title = obj.optString("title", "Status").ifBlank { "Status" },
                status = obj.optString("status", "active").trim(),
                text = obj.optString("text", "").trim()
            )
            "info_banner" -> DsuBlock.Banner(
                kind = BannerKind.INFO,
                title = obj.optString("title", "Notice").ifBlank { "Notice" },
                text = obj.optString("text", "").trim()
            )
            "warning_card" -> DsuBlock.Banner(
                kind = BannerKind.WARNING,
                title = obj.optString("title", "Important").ifBlank { "Important" },
                text = obj.optString("text", "").trim()
            )
            "success_card" -> DsuBlock.Banner(
                kind = BannerKind.SUCCESS,
                title = obj.optString("title", "Done").ifBlank { "Done" },
                text = obj.optString("text", "").trim()
            )
            "error_card" -> DsuBlock.Banner(
                kind = BannerKind.ERROR,
                title = obj.optString("title", "Attention").ifBlank { "Attention" },
                text = obj.optString("text", "").trim()
            )
            "expandable_card" -> {
                val title = obj.optString("title", "").trim()
                val body = obj.optString("body", "").trim()
                if (title.isNotEmpty() && body.isNotEmpty()) DsuBlock.ExpandableCard(title, body) else null
            }
            "action_group" -> {
                val actions = parseActions(obj.optJSONArray("actions"))
                if (actions.isNotEmpty()) DsuBlock.ActionGroup(actions) else null
            }
            "action_button", "link_button" -> {
                val label = obj.optString("label", "").trim()
                val route = obj.optString("route", "").trim()
                if (label.isNotEmpty() && isRouteAllowed(route)) {
                    DsuBlock.ActionGroup(listOf(DsuAction(label, route, if (type == "action_button") "primary" else "secondary")))
                } else null
            }
            "workflow_card" -> {
                val key = obj.optString("workflow_key", "").trim()
                val data = obj.optJSONObject("data")
                if (key.isEmpty()) null else DsuBlock.WorkflowCard(
                    workflowKey = key,
                    title = obj.optString("title", "Action Required").ifBlank { "Action Required" },
                    authProvider = data?.optString("auth_provider", "email")?.ifBlank { "email" } ?: "email",
                    minLength = (data?.optInt("min_length", 6) ?: 6).coerceIn(6, 32),
                    route = data?.optString("route", "")?.takeIf { it.isNotBlank() && isRouteAllowed(it) }
                )
            }
            else -> DsuBlock.UnsupportedFallback(type)
        }
    }

    private fun parseMatchCard(obj: JSONObject?): DsuMatchCardData? {
        if (obj == null) return null
        val id = obj.optString("id", "").trim()
        val title = obj.optString("title", "").trim()
        if (id.isEmpty() || title.isEmpty()) return null
        return DsuMatchCardData(
            id = id,
            title = title,
            gameName = obj.optString("game_name", "Free Fire").ifBlank { "Free Fire" },
            gameMode = obj.optString("game_mode", "BR").ifBlank { "BR" },
            teamFormat = obj.optString("team_format", "Solo").ifBlank { "Solo" },
            entryFee = obj.optDouble("entry_fee", 0.0).coerceAtLeast(0.0),
            prizePool = obj.optDouble("prize_pool", 0.0).coerceAtLeast(0.0),
            maxSlots = obj.optInt("max_slots", 0).coerceAtLeast(0),
            filledSlots = obj.optInt("filled_slots", 0).coerceAtLeast(0),
            availableSlots = obj.optInt("available_slots", 0).coerceAtLeast(0),
            status = obj.optString("status", "upcoming"),
            registrationOpen = obj.optBoolean("registration_open", false),
            startsAt = obj.optString("starts_at", ""),
            region = obj.optString("region", "IND").ifBlank { "IND" },
            mapName = obj.optString("map_name", ""),
            isRegistered = obj.optBoolean("is_registered", false)
        )
    }

    private fun parseActions(arr: JSONArray?): List<DsuAction> {
        if (arr == null || arr.length() == 0) return emptyList()
        return buildList {
            for (i in 0 until arr.length().coerceAtMost(8)) {
                val obj = arr.optJSONObject(i) ?: continue
                val label = obj.optString("label", "").trim()
                val route = obj.optString("route", "").trim()
                if (label.isNotEmpty() && isRouteAllowed(route)) {
                    add(DsuAction(label = label, route = route, style = obj.optString("style", "secondary")))
                }
            }
        }
    }

    private fun parseStringArray(arr: JSONArray?, limit: Int): List<String> {
        if (arr == null || arr.length() == 0) return emptyList()
        return buildList {
            for (i in 0 until arr.length().coerceAtMost(limit)) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    private fun parseVersion(raw: String): Pair<Int, Int>? {
        val parts = raw.trim().split('.')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return major to minor
    }
}
