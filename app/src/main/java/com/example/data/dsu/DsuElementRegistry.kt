package com.example.data.dsu

/**
 * Universal Client Screen, Element, Timer, Navigation, and Action Registry.
 * Matches the live Supabase seed 1:1 (`ui_screen_registry`, `ui_element_registry`,
 * `ui_timer_registry`, `dsu_navigation_items`).
 *
 * Adding a new future feature requires registering its screen/elements/timers/actions
 * here AND in the Supabase registry — without rewriting the DSU foundation.
 */
object DsuElementRegistry {

    val ALLOWED_ROUTES: Set<String> = setOf(
        "home", "matches", "wallet", "leaderboard", "profile", "player_details",
        "teams", "create_team", "my_team", "team_settings", "notifications",
        "settings", "support", "ai_support_chat", "terms", "privacy",
        "payment_order", "search"
    )

    val ALLOWED_ROUTE_PREFIXES: Set<String> = setOf(
        "tournament_details/", "team_details/", "transaction_details/", "dsu_page/"
    )

    val ALLOWED_ACTION_IDS: Set<String> = setOf(
        "search_matches", "get_match_details", "join_tournament", "get_wallet_balance",
        "get_payment_order", "get_support_ticket", "create_support_ticket",
        "change_password_workflow", "update_profile_workflow", "navigate_route"
    )

    val screens: List<DsuScreenSpec> = listOf(
        DsuScreenSpec("global_shell", "global_shell", null, "Global App Shell", "app_shell", authRequired = false, visibilitySupport = DsuVisibilitySupport.CONDITIONAL_ONLY),
        DsuScreenSpec("auth", "auth", null, "Authentication", "auth_identity", authRequired = false, visibilitySupport = DsuVisibilitySupport.NATIVE_ONLY, nativeOnlyReason = "Entry screen required for user sign-in; hiding breaks authentication."),
        DsuScreenSpec("onboarding", "onboarding", null, "Player Onboarding", "auth_identity", authRequired = true, visibilitySupport = DsuVisibilitySupport.NATIVE_ONLY, nativeOnlyReason = "Required by backend account completeness rules before playing."),
        DsuScreenSpec("home", "home", null, "Home Feed", "games_tournaments"),
        DsuScreenSpec("search", "search", null, "Tournament Search", "games_tournaments"),
        DsuScreenSpec("matches", "matches", null, "My Matches", "games_tournaments"),
        DsuScreenSpec("tournament_details", "tournament_details", "tournament_details/{tournamentId}", "Tournament Details", "games_tournaments"),
        DsuScreenSpec("wallet", "wallet", null, "Wallet & Ledger", "wallet_economy"),
        DsuScreenSpec("payment_order", "payment_order", null, "H-SPVRS Payment Order", "hspvrs_payments"),
        DsuScreenSpec("transaction_details", "transaction_details", "transaction_details/{orderId}", "Transaction / Order Details", "hspvrs_payments"),
        DsuScreenSpec("share_receipt_sheet", "share_receipt_sheet", null, "Sharesheet Receipt Receiver", "hspvrs_payments", visibilitySupport = DsuVisibilitySupport.NATIVE_ONLY, nativeOnlyReason = "Bound to Android Intent ACTION_SEND contract and H-SPVRS pipeline."),
        DsuScreenSpec("evidence_processing_overlay", "evidence_processing_overlay", null, "Receipt Processing Overlay", "hspvrs_payments", visibilitySupport = DsuVisibilitySupport.NATIVE_ONLY, nativeOnlyReason = "Critical anti-tamper guard during active receipt preprocessing."),
        DsuScreenSpec("leaderboard", "leaderboard", null, "Overall Leaderboard", "games_tournaments"),
        DsuScreenSpec("profile", "profile", null, "Player Profile", "teams_players"),
        DsuScreenSpec("player_details", "player_details", null, "Edit Player Details", "teams_players"),
        DsuScreenSpec("teams", "teams", null, "Browse Teams", "teams_players"),
        DsuScreenSpec("create_team", "create_team", null, "Create Team", "teams_players"),
        DsuScreenSpec("team_details", "team_details", "team_details/{teamId}", "Team Details", "teams_players"),
        DsuScreenSpec("my_team", "my_team", null, "My Team Dashboard", "teams_players"),
        DsuScreenSpec("team_settings", "team_settings", null, "Team Settings", "teams_players"),
        DsuScreenSpec("notifications", "notifications", null, "Notifications Center", "notifications_reminders"),
        DsuScreenSpec("settings", "settings", null, "Settings", "app_shell"),
        DsuScreenSpec("support", "support", null, "Support Hub", "support_friday"),
        DsuScreenSpec("ai_support_chat", "ai_support_chat", null, "Friday Support Assistant", "support_friday"),
        DsuScreenSpec("terms", "terms", null, "Terms of Service", "legal_compliance", authRequired = false, visibilitySupport = DsuVisibilitySupport.CONDITIONAL_ONLY),
        DsuScreenSpec("privacy", "privacy", null, "Privacy Policy", "legal_compliance", authRequired = false, visibilitySupport = DsuVisibilitySupport.CONDITIONAL_ONLY),
        DsuScreenSpec("dynamic_page", "dsu_page/{pageId}", "dsu_page/{pageId}", "Dynamic Remote Page Host", "ui_screens", isRemotePage = true)
    )

    val elements: List<DsuElementSpec> = listOf(
        // Global Shell
        el("global.maintenance_banner", "global_shell", DsuElementCategory.BANNER, DsuVisibilityMode.HIDDEN, risk = DsuRiskClass.HIGH, defaults = mapOf("title" to "Maintenance Notice", "text" to "")),
        el("global.top_bar.profile_button", "global_shell", DsuElementCategory.BUTTON, defaults = mapOf("content_description" to "Profile"), order = 1),
        el("global.top_bar.search_button", "global_shell", DsuElementCategory.BUTTON, actionId = "search_matches", defaults = mapOf("content_description" to "Search tournaments"), order = 2),
        el("global.top_bar.notifications_button", "global_shell", DsuElementCategory.BUTTON, defaults = mapOf("content_description" to "Notifications"), order = 3),
        el("global.bottom_nav", "global_shell", DsuElementCategory.NAVIGATION, support = DsuVisibilitySupport.CONDITIONAL_ONLY, risk = DsuRiskClass.HIGH, order = 10),

        // Home
        el("home.title", "home", DsuElementCategory.LABEL, defaults = mapOf("text" to "Hyper eSports"), order = 1),
        el("home.announcement_banner", "home", DsuElementCategory.BANNER, DsuVisibilityMode.HIDDEN, defaults = mapOf("title" to "", "text" to ""), order = 2),
        el("home.filter_strip", "home", DsuElementCategory.CHIP, order = 3),
        el("home.tournament_feed", "home", DsuElementCategory.LIST, support = DsuVisibilitySupport.CONDITIONAL_ONLY, actionId = "search_matches", risk = DsuRiskClass.MODERATE, order = 4),
        el("home.empty_state", "home", DsuElementCategory.EMPTY_STATE, defaults = mapOf("title" to "No Open Matches", "description" to "No published upcoming tournaments are available right now."), order = 5),

        // Tournament Card
        el("tournament_card.game_icon", "home", DsuElementCategory.IMAGE, order = 1),
        el("tournament_card.featured_badge", "home", DsuElementCategory.BADGE, defaults = mapOf("live_label" to "LIVE", "top_label" to "TOP"), order = 2),
        el("tournament_card.schedule_pill", "home", DsuElementCategory.LABEL, order = 3),
        el("tournament_card.title", "home", DsuElementCategory.LABEL, order = 4),
        el("tournament_card.tagline", "home", DsuElementCategory.TEXT, order = 5),
        el("tournament_card.mode_pill", "home", DsuElementCategory.BADGE, order = 6),
        el("tournament_card.format_pill", "home", DsuElementCategory.BADGE, order = 7),
        el("tournament_card.map_pill", "home", DsuElementCategory.BADGE, order = 8),
        el("tournament_card.prize_pool", "home", DsuElementCategory.FIELD, defaults = mapOf("label" to "PRIZE POOL"), order = 9),
        el("tournament_card.slots_progress", "home", DsuElementCategory.COUNTER, order = 10),
        el("tournament_card.join_button", "home", DsuElementCategory.BUTTON, risk = DsuRiskClass.HIGH, actionId = "join_tournament", defaults = mapOf("join_suffix" to "JOIN", "joined_label" to "JOINED", "view_label" to "VIEW", "full_label" to "FULL", "closed_label" to "CLOSED"), order = 11),

        // Matches
        el("matches.title", "matches", DsuElementCategory.LABEL, defaults = mapOf("text" to "My Matches"), order = 1),
        el("matches.filter_strip", "matches", DsuElementCategory.CHIP, order = 2),
        el("matches.room_credentials_section", "matches", DsuElementCategory.SECTION, support = DsuVisibilitySupport.CONDITIONAL_ONLY, risk = DsuRiskClass.CRITICAL, order = 3),
        el("matches.countdown_label", "matches", DsuElementCategory.TIMER, defaults = mapOf("label" to "MATCH STARTING IN"), order = 4),
        el("matches.completed_stats_grid", "matches", DsuElementCategory.SECTION, order = 5),
        el("matches.empty_state", "matches", DsuElementCategory.EMPTY_STATE, defaults = mapOf("title" to "No Matches Yet", "description" to "Join an upcoming tournament to see it here."), order = 6),

        // Tournament Details
        el("tournament_details.prize_tab", "tournament_details", DsuElementCategory.TAB, defaults = mapOf("label" to "Prize"), order = 1),
        el("tournament_details.players_tab", "tournament_details", DsuElementCategory.TAB, defaults = mapOf("label" to "Slots"), order = 2),
        el("tournament_details.rules_tab", "tournament_details", DsuElementCategory.TAB, defaults = mapOf("label" to "Rules"), order = 3),
        el("tournament_details.room_credentials_card", "tournament_details", DsuElementCategory.CARD, support = DsuVisibilitySupport.CONDITIONAL_ONLY, risk = DsuRiskClass.CRITICAL, order = 4),
        el("tournament_details.join_button", "tournament_details", DsuElementCategory.BUTTON, risk = DsuRiskClass.HIGH, actionId = "join_tournament", defaults = mapOf("label" to "Join Tournament"), order = 5),

        // Wallet
        el("wallet.title", "wallet", DsuElementCategory.LABEL, defaults = mapOf("text" to "Wallet"), order = 1),
        el("wallet.maintenance_banner", "wallet", DsuElementCategory.BANNER, DsuVisibilityMode.HIDDEN, risk = DsuRiskClass.HIGH, defaults = mapOf("title" to "Wallet Notice", "text" to ""), order = 2),
        el("wallet.balance_total", "wallet", DsuElementCategory.FIELD, risk = DsuRiskClass.MODERATE, actionId = "get_wallet_balance", defaults = mapOf("label" to "TOTAL BALANCE"), order = 3),
        el("wallet.add_funds_button", "wallet", DsuElementCategory.BUTTON, risk = DsuRiskClass.CRITICAL, defaults = mapOf("label" to "Add Funds"), order = 4),
        el("wallet.withdraw_button", "wallet", DsuElementCategory.BUTTON, risk = DsuRiskClass.CRITICAL, defaults = mapOf("label" to "Withdraw"), order = 5),
        el("wallet.deposit_balance", "wallet", DsuElementCategory.FIELD, risk = DsuRiskClass.MODERATE, defaults = mapOf("label" to "DEPOSIT"), order = 6),
        el("wallet.winning_balance", "wallet", DsuElementCategory.FIELD, risk = DsuRiskClass.MODERATE, defaults = mapOf("label" to "WINNINGS"), order = 7),
        el("wallet.restriction_notice", "wallet", DsuElementCategory.WARNING_MESSAGE, support = DsuVisibilitySupport.NATIVE_ONLY, risk = DsuRiskClass.CRITICAL, nativeReason = "Mandatory financial transparency notice when account is restricted.", order = 8),
        el("wallet.payment_orders_section", "wallet", DsuElementCategory.SECTION, risk = DsuRiskClass.MODERATE, actionId = "get_payment_order", defaults = mapOf("title" to "PAYMENT ORDERS"), order = 9),
        el("wallet.transaction_filters", "wallet", DsuElementCategory.CHIP, order = 10),
        el("wallet.transaction_history", "wallet", DsuElementCategory.LIST, risk = DsuRiskClass.MODERATE, defaults = mapOf("title" to "TRANSACTIONS"), order = 11),

        // Payment Order / H-SPVRS
        el("payment_order.amount_display", "payment_order", DsuElementCategory.FIELD, risk = DsuRiskClass.CRITICAL, order = 1),
        el("payment_order.receiver_name", "payment_order", DsuElementCategory.FIELD, risk = DsuRiskClass.CRITICAL, defaults = mapOf("label" to "PAYING TO"), order = 2),
        el("payment_order.receiver_upi", "payment_order", DsuElementCategory.FIELD, risk = DsuRiskClass.CRITICAL, order = 3),
        el("payment_order.countdown_timer", "payment_order", DsuElementCategory.TIMER, risk = DsuRiskClass.CRITICAL, defaults = mapOf("prefix" to "Expires in"), order = 4),
        el("payment_order.qr_code", "payment_order", DsuElementCategory.IMAGE, risk = DsuRiskClass.HIGH, order = 5),
        el("payment_order.qr_download_button", "payment_order", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Download QR Code"), order = 6),
        el("payment_order.upi_app_list", "payment_order", DsuElementCategory.SECTION, risk = DsuRiskClass.HIGH, order = 7),
        el("payment_order.instructions_card", "payment_order", DsuElementCategory.INFO_BLOCK, risk = DsuRiskClass.MODERATE, order = 8),
        el("payment_order.evidence_section", "payment_order", DsuElementCategory.SECTION, risk = DsuRiskClass.HIGH, order = 9),
        el("payment_order.help_button", "payment_order", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Help"), order = 10),
        el("payment_order.expired_card", "payment_order", DsuElementCategory.WARNING_MESSAGE, risk = DsuRiskClass.HIGH, defaults = mapOf("title" to "Payment Session Expired"), order = 11),

        // Transaction Details
        el("tx_details.status_badge", "transaction_details", DsuElementCategory.STATUS, risk = DsuRiskClass.MODERATE, order = 1),
        el("tx_details.rejection_reason", "transaction_details", DsuElementCategory.WARNING_MESSAGE, risk = DsuRiskClass.MODERATE, order = 2),
        el("tx_details.support_button", "transaction_details", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Need Help?"), order = 3),

        // Auth
        el("auth.email_option", "auth", DsuElementCategory.BUTTON, risk = DsuRiskClass.CRITICAL, defaults = mapOf("label" to "Continue with Email"), order = 1),
        el("auth.google_option", "auth", DsuElementCategory.BUTTON, risk = DsuRiskClass.CRITICAL, defaults = mapOf("label" to "Continue with Google"), order = 2),
        el("auth.otp_resend_timer", "auth", DsuElementCategory.TIMER, risk = DsuRiskClass.MODERATE, defaults = mapOf("label" to "Resend OTP"), order = 3),
        el("auth.legal_links", "auth", DsuElementCategory.SECTION, support = DsuVisibilitySupport.NATIVE_ONLY, risk = DsuRiskClass.CRITICAL, nativeReason = "Mandatory legal consent disclosure required at sign-in.", order = 4),

        // Leaderboard
        el("leaderboard.title", "leaderboard", DsuElementCategory.LABEL, defaults = mapOf("text" to "Leaderboard"), order = 1),
        el("leaderboard.category_filters", "leaderboard", DsuElementCategory.CHIP, order = 2),
        el("leaderboard.standings_list", "leaderboard", DsuElementCategory.LIST, support = DsuVisibilitySupport.CONDITIONAL_ONLY, risk = DsuRiskClass.MODERATE, order = 3),

        // Profile & Teams
        el("profile.team_entry", "profile", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Team"), order = 1),
        el("profile.wallet_entry", "profile", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Wallet"), order = 2),
        el("profile.support_entry", "profile", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Help & Support"), order = 3),
        el("profile.terms_link", "profile", DsuElementCategory.BUTTON, support = DsuVisibilitySupport.NATIVE_ONLY, risk = DsuRiskClass.HIGH, nativeReason = "Mandatory legal document entry point for compliance.", defaults = mapOf("label" to "Terms of Service"), order = 4),
        el("profile.privacy_link", "profile", DsuElementCategory.BUTTON, support = DsuVisibilitySupport.NATIVE_ONLY, risk = DsuRiskClass.HIGH, nativeReason = "Mandatory legal document entry point for compliance.", defaults = mapOf("label" to "Privacy Policy"), order = 5),
        el("teams.create_button", "teams", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Create Team"), order = 1),
        el("teams.invitations_entry", "teams", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Invitations"), order = 2),

        // Settings, Notifications, Search, Support
        el("settings.appearance_section", "settings", DsuElementCategory.SECTION, order = 1),
        el("settings.notifications_section", "settings", DsuElementCategory.SECTION, order = 2),
        el("settings.delete_account_button", "settings", DsuElementCategory.BUTTON, support = DsuVisibilitySupport.NATIVE_ONLY, risk = DsuRiskClass.CRITICAL, nativeReason = "Required store policy control for user-initiated account deletion.", defaults = mapOf("label" to "Delete Account"), order = 3),
        el("settings.logout_button", "settings", DsuElementCategory.BUTTON, support = DsuVisibilitySupport.NATIVE_ONLY, risk = DsuRiskClass.CRITICAL, nativeReason = "Users must always retain ability to sign out of their account.", defaults = mapOf("label" to "Sign Out"), order = 4),
        el("search.input_field", "search", DsuElementCategory.FIELD, actionId = "search_matches", defaults = mapOf("placeholder" to "Search tournaments..."), order = 1),
        el("ai_support.composer", "ai_support_chat", DsuElementCategory.FIELD, defaults = mapOf("placeholder" to "Ask Support Assistant..."), order = 1),
        el("ai_support.starter_cards", "ai_support_chat", DsuElementCategory.SECTION, order = 2),
        el("notifications.mark_all_read", "notifications", DsuElementCategory.BUTTON, defaults = mapOf("label" to "Mark All Read"), order = 1)
    )

    val timers: List<DsuTimerSpec> = listOf(
        DsuTimerSpec(
            timerId = DsuTimerManager.TIMER_PAYMENT_ORDER_EXPIRY,
            screenId = "payment_order",
            featureId = "hspvrs_manual_upi",
            displayName = "Payment Order Countdown",
            shippedInAndroid = true,
            backendExpiryAuthority = DsuTimerAuthority.SERVER_AUTHORITATIVE,
            allowDurationOverride = false,
            defaultDurationSeconds = 120,
            minDurationSeconds = 120,
            maxDurationSeconds = 120,
            defaultDisplayFormat = DsuTimerFormat.MM_SS,
            defaultWarningThresholdSeconds = 30,
            riskClass = DsuRiskClass.CRITICAL
        ),
        DsuTimerSpec(
            timerId = DsuTimerManager.TIMER_OTP_RESEND_COOLDOWN,
            screenId = "auth",
            featureId = "auth_email_otp",
            displayName = "OTP Resend Cooldown",
            shippedInAndroid = true,
            backendExpiryAuthority = DsuTimerAuthority.HYBRID,
            allowDurationOverride = true,
            defaultDurationSeconds = 45,
            minDurationSeconds = 30,
            maxDurationSeconds = 180,
            defaultDisplayFormat = DsuTimerFormat.SECONDS,
            defaultWarningThresholdSeconds = 10,
            riskClass = DsuRiskClass.MODERATE
        ),
        DsuTimerSpec(
            timerId = DsuTimerManager.TIMER_MATCH_START_COUNTDOWN,
            screenId = "matches",
            featureId = "tournament_matches",
            displayName = "Match Start Countdown",
            shippedInAndroid = true,
            backendExpiryAuthority = DsuTimerAuthority.CLIENT_DISPLAY,
            allowDurationOverride = false,
            defaultDurationSeconds = 0,
            minDurationSeconds = 0,
            maxDurationSeconds = 86_400,
            defaultDisplayFormat = DsuTimerFormat.HH_MM_SS,
            defaultWarningThresholdSeconds = 600,
            riskClass = DsuRiskClass.LOW
        ),
        DsuTimerSpec(
            timerId = DsuTimerManager.TIMER_DUO_PARTNER_INVITATION,
            screenId = "tournament_details",
            featureId = "duo_partner_invitation",
            displayName = "Duo Partner Invitation Timer",
            shippedInAndroid = false,
            backendExpiryAuthority = DsuTimerAuthority.SERVER_AUTHORITATIVE,
            allowDurationOverride = false,
            defaultDurationSeconds = 300,
            minDurationSeconds = 60,
            maxDurationSeconds = 900,
            defaultDisplayFormat = DsuTimerFormat.MM_SS,
            defaultWarningThresholdSeconds = 60,
            riskClass = DsuRiskClass.HIGH
        )
    )

    val defaultNavigationItems: List<DsuNavigationItemConfig> = listOf(
        DsuNavigationItemConfig("tab_home", "home", "bottom_bar", "home", "home", "Home", 0),
        DsuNavigationItemConfig("tab_matches", "matches", "bottom_bar", "matches", "sports_esports", "Matches", 1),
        DsuNavigationItemConfig("tab_wallet", "wallet", "bottom_bar", "wallet", "account_balance_wallet", "Wallet", 2),
        DsuNavigationItemConfig("tab_leaderboard", "leaderboard", "bottom_bar", "leaderboard", "emoji_events", "Leaderboard", 3),
        DsuNavigationItemConfig("hdr_profile", "profile", "primary_header", "profile", "person", "Profile", 0),
        DsuNavigationItemConfig("hdr_search", "search", "primary_header", "search", "search", "Search", 1),
        DsuNavigationItemConfig("hdr_notifications", "notifications", "primary_header", "notifications", "notifications", "Notifications", 2)
    )

    val knownFeatureIds: Set<String> = setOf(
        "dus_enabled", "match_discovery_cards", "password_change_workflow",
        "profile_update_workflow", "inline_feedback", "streaming_replies", "action_cards",
        "hspvrs_manual_upi", "withdrawals", "tournament_registration", "teams_management",
        "auth_google_signin", "auth_email_otp", "legal_pages_dsu", "remote_pages_renderer"
    )

    private val elementMap: Map<String, DsuElementSpec> = elements.associateBy { it.elementId }
    private val timerMap: Map<String, DsuTimerSpec> = timers.associateBy { it.timerId }
    private val screenMap: Map<String, DsuScreenSpec> = screens.associateBy { it.screenId }

    fun elementSpec(elementId: String): DsuElementSpec? = elementMap[elementId]
    fun timerSpec(timerId: String): DsuTimerSpec? = timerMap[timerId]
    fun screenSpec(screenId: String): DsuScreenSpec? = screenMap[screenId]

    fun isAllowedRoute(route: String): Boolean {
        val clean = route.trim()
        if (clean.isEmpty() || clean.contains("..") || clean.contains("://")) return false
        return clean in ALLOWED_ROUTES || ALLOWED_ROUTE_PREFIXES.any { clean.startsWith(it) }
    }

    fun exportCoverageReport(): DsuCoverageReport = DsuCoverageReport(
        totalScreens = screens.size,
        configurableScreens = screens.count { it.visibilitySupport == DsuVisibilitySupport.CONFIGURABLE },
        nativeOnlyScreens = screens.count { it.visibilitySupport == DsuVisibilitySupport.NATIVE_ONLY },
        totalElements = elements.size,
        configurableElements = elements.count { it.visibilitySupport == DsuVisibilitySupport.CONFIGURABLE },
        conditionalOnlyElements = elements.count { it.visibilitySupport == DsuVisibilitySupport.CONDITIONAL_ONLY },
        nativeOnlyElements = elements.count { it.visibilitySupport == DsuVisibilitySupport.NATIVE_ONLY },
        totalTimers = timers.size,
        shippedTimers = timers.count { it.shippedInAndroid },
        futureTimers = timers.count { !it.shippedInAndroid },
        totalNavItems = defaultNavigationItems.size,
        totalFeatures = knownFeatureIds.size
    )

    private fun el(
        id: String,
        screenId: String,
        category: DsuElementCategory,
        defaultVisibility: DsuVisibilityMode = DsuVisibilityMode.VISIBLE,
        support: DsuVisibilitySupport = DsuVisibilitySupport.CONFIGURABLE,
        risk: DsuRiskClass = DsuRiskClass.LOW,
        actionId: String? = null,
        defaults: Map<String, String> = emptyMap(),
        order: Int = 0,
        nativeReason: String? = null
    ) = DsuElementSpec(
        elementId = id,
        screenId = screenId,
        category = category,
        defaultVisibility = defaultVisibility,
        visibilitySupport = support,
        riskClass = risk,
        actionId = actionId,
        defaultContent = defaults,
        defaultOrder = order,
        nativeOnlyReason = nativeReason
    )
}
