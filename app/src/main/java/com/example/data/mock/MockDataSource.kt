package com.example.data.mock

import com.example.R
import com.example.data.model.AppNotification
import com.example.data.model.FaqItem
import com.example.data.model.GameMode
import com.example.data.model.HomeAdBanner
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationGroup
import com.example.data.model.PlayerProfile
import com.example.data.model.PrizeSlot
import com.example.data.model.RegistrationStatus
import com.example.data.model.SpecialFormat
import com.example.data.model.SupportTicket
import com.example.data.model.SupportTicketStatus
import com.example.data.model.Team
import com.example.data.model.TeamMember
import com.example.data.model.Tournament
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.data.model.Transaction
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.Wallet

object MockDataSource {

    // Auth mock data removed in Phase 1 real Supabase Authentication integration.

    val initialWallet = Wallet(
        depositBalance = 450,
        winningBalance = 1850
    )

    private val commonRulesBr = listOf(
        "Mobile devices only; emulators and triggers are strictly prohibited.",
        "Join the custom room at least 10 minutes before the scheduled start.",
        "No teaming, stream sniping, or third-party scripts allowed.",
        "Final standings combine placement points and elimination points."
    )

    private val commonRulesCs = listOf(
        "Standard Clash Squad custom room format — first to 7 rounds wins.",
        "Character skills and gun attributes follow tournament lobby config.",
        "Do not switch team slots after entering the room.",
        "Screenshot the victory screen for match result verification."
    )

    private val commonRulesHeadshot = listOf(
        "Only Headshot rule active: body damage eliminations do not count.",
        "Weapons restricted to Desert Eagle, M1887, and UMP.",
        "Mobile devices only; no third-party overlays or macros."
    )

    val tournaments: List<Tournament> = listOf(
        Tournament(
            id = "t_br_squad_champ",
            title = "Bermuda Crimson Cup",
            gameMode = GameMode.BR,
            matchType = MatchType.SQUAD,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.LIVE,
            entryFee = 120,
            prizePool = 10000,
            totalSlots = 12,
            filledSlots = 12,
            scheduleText = "Today • 8:00 PM",
            mapName = "Bermuda",
            imageRes = R.drawable.img_tournament_br,
            description = "Flagship 12-squad Battle Royale championship played on Bermuda with live scoring.",
            rules = commonRulesBr,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 5000),
                PrizeSlot("2nd Place", 2800),
                PrizeSlot("3rd Place", 1400),
                PrizeSlot("MVP Bonus", 800)
            ),
            isFeatured = true,
            isRecommended = true
        ),
        Tournament(
            id = "t_cs_6v6_war",
            title = "Obsidian 6v6 Clash",
            gameMode = GameMode.CS,
            matchType = MatchType.SQUAD,
            specialFormat = SpecialFormat.SIX_VS_SIX,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 150,
            prizePool = 6000,
            totalSlots = 8,
            filledSlots = 6,
            scheduleText = "Today • 9:30 PM",
            mapName = "Factory",
            imageRes = R.drawable.img_tournament_cs,
            description = "High-intensity special format CS 6v6 bracket with unlimited gloo wall settings.",
            rules = commonRulesCs,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 3600),
                PrizeSlot("2nd Place", 1800),
                PrizeSlot("Top Fragger", 600)
            ),
            isFeatured = true,
            isRecentlyAdded = true
        ),
        Tournament(
            id = "t_lw_solo_hs",
            title = "Lone Wolf Headshot King",
            gameMode = GameMode.LW,
            matchType = MatchType.SOLO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.ONLY_HEADSHOT,
            status = TournamentStatus.LIVE,
            entryFee = 50,
            prizePool = 1500,
            totalSlots = 16,
            filledSlots = 14,
            scheduleText = "Today • 8:30 PM",
            mapName = "Iron Cage",
            imageRes = R.drawable.img_tournament_lw,
            description = "1v1 Lone Wolf precision showdown featuring strict Only Headshot rules.",
            rules = commonRulesHeadshot,
            prizeDistribution = listOf(
                PrizeSlot("Winner", 1000),
                PrizeSlot("Runner-Up", 500)
            ),
            isRecommended = true
        ),
        Tournament(
            id = "t_br_solo_rush",
            title = "Purgatory Solo Rush",
            gameMode = GameMode.BR,
            matchType = MatchType.SOLO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 40,
            prizePool = 2500,
            totalSlots = 48,
            filledSlots = 31,
            scheduleText = "Tomorrow • 4:00 PM",
            mapName = "Purgatory",
            imageRes = R.drawable.img_tournament_br,
            description = "Solo survival lobby with per-elimination bonuses and top-3 cash payouts.",
            rules = commonRulesBr,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 1200),
                PrizeSlot("2nd Place", 700),
                PrizeSlot("3rd Place", 400),
                PrizeSlot("Per Kill Pool", 200)
            ),
            isRecommended = true,
            isRecentlyAdded = true
        ),
        Tournament(
            id = "t_br_duo_night",
            title = "Kalahari Duo Strike",
            gameMode = GameMode.BR,
            matchType = MatchType.DUO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 80,
            prizePool = 4000,
            totalSlots = 24,
            filledSlots = 17,
            scheduleText = "Tomorrow • 7:00 PM",
            mapName = "Kalahari",
            imageRes = R.drawable.img_tournament_br,
            description = "Tactical desert duo tournament demanding tight rotations and zone control.",
            rules = commonRulesBr,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 2000),
                PrizeSlot("2nd Place", 1200),
                PrizeSlot("3rd Place", 800)
            ),
            isRecentlyAdded = true
        ),
        Tournament(
            id = "t_cs_solo_hs",
            title = "CS 1v1 Headshot Trial",
            gameMode = GameMode.CS,
            matchType = MatchType.SOLO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.ONLY_HEADSHOT,
            status = TournamentStatus.UPCOMING,
            entryFee = 60,
            prizePool = 1800,
            totalSlots = 16,
            filledSlots = 11,
            scheduleText = "Tomorrow • 6:00 PM",
            mapName = "Clock Tower",
            imageRes = R.drawable.img_tournament_cs,
            description = "Fast single-elimination Clash Squad 1v1 bracket with Only Headshot rules.",
            rules = commonRulesHeadshot,
            prizeDistribution = listOf(
                PrizeSlot("Champion", 1100),
                PrizeSlot("Finalist", 500),
                PrizeSlot("Semi-Final", 200)
            ),
            isRecentlyAdded = true
        ),
        Tournament(
            id = "t_cs_duo_cup",
            title = "Mill Duo Elimination",
            gameMode = GameMode.CS,
            matchType = MatchType.DUO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 100,
            prizePool = 3200,
            totalSlots = 16,
            filledSlots = 9,
            scheduleText = "25 Dec • 5:30 PM",
            mapName = "Mill",
            imageRes = R.drawable.img_tournament_cs,
            description = "Competitive 2v2 Clash Squad cup built for tight synergy and clutch rounds.",
            rules = commonRulesCs,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 2000),
                PrizeSlot("2nd Place", 900),
                PrizeSlot("MVP", 300)
            )
        ),
        Tournament(
            id = "t_lw_duo_duel",
            title = "Twin Wolves Cage Duel",
            gameMode = GameMode.LW,
            matchType = MatchType.DUO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 70,
            prizePool = 2200,
            totalSlots = 12,
            filledSlots = 8,
            scheduleText = "25 Dec • 8:00 PM",
            mapName = "Iron Cage",
            imageRes = R.drawable.img_tournament_lw,
            description = "2v2 Lone Wolf arena where positioning and quick flicks decide every round.",
            rules = commonRulesCs,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 1400),
                PrizeSlot("2nd Place", 800)
            ),
            isRecommended = true
        ),
        Tournament(
            id = "t_br_squad_done",
            title = "Nexterra Squad Finals",
            gameMode = GameMode.BR,
            matchType = MatchType.SQUAD,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.COMPLETED,
            entryFee = 100,
            prizePool = 8000,
            totalSlots = 12,
            filledSlots = 12,
            scheduleText = "22 Dec • 8:00 PM",
            mapName = "Nexterra",
            imageRes = R.drawable.img_tournament_br,
            description = "Completed regional squad championship on Nexterra.",
            rules = commonRulesBr,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 4000),
                PrizeSlot("2nd Place", 2400),
                PrizeSlot("3rd Place", 1600)
            )
        ),
        Tournament(
            id = "t_cs_6v6_done",
            title = "Hyper CS 6v6 Masters",
            gameMode = GameMode.CS,
            matchType = MatchType.SQUAD,
            specialFormat = SpecialFormat.SIX_VS_SIX,
            matchRule = MatchRule.ONLY_HEADSHOT,
            status = TournamentStatus.COMPLETED,
            entryFee = 180,
            prizePool = 7200,
            totalSlots = 8,
            filledSlots = 8,
            scheduleText = "21 Dec • 9:00 PM",
            mapName = "Observatory",
            imageRes = R.drawable.img_tournament_cs,
            description = "Completed special 6v6 Only Headshot Clash Squad series.",
            rules = commonRulesHeadshot,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 4500),
                PrizeSlot("2nd Place", 2700)
            )
        ),
        // Additional open UPCOMING tournaments so every Home quick filter has live matches
        Tournament(
            id = "t_br_solo_open",
            title = "Bermuda Solo Showdown",
            gameMode = GameMode.BR,
            matchType = MatchType.SOLO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 35,
            prizePool = 2000,
            totalSlots = 48,
            filledSlots = 22,
            scheduleText = "Tomorrow • 5:00 PM",
            mapName = "Bermuda",
            imageRes = R.drawable.img_tournament_br,
            description = "Open Solo Battle Royale lobby with fast payouts and per-kill bonuses.",
            rules = commonRulesBr,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 1000),
                PrizeSlot("2nd Place", 600),
                PrizeSlot("3rd Place", 400)
            )
        ),
        Tournament(
            id = "t_br_squad_open",
            title = "Weekend Grand Squad Cup",
            gameMode = GameMode.BR,
            matchType = MatchType.SQUAD,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 100,
            prizePool = 12000,
            totalSlots = 12,
            filledSlots = 7,
            scheduleText = "26 Dec • 8:00 PM",
            mapName = "Bermuda",
            imageRes = R.drawable.img_tournament_br,
            description = "Open 12-squad grand cup with massive prize pool and live leaderboard tracking.",
            rules = commonRulesBr,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 6000),
                PrizeSlot("2nd Place", 3600),
                PrizeSlot("3rd Place", 2400)
            )
        ),
        Tournament(
            id = "t_cs_squad_open",
            title = "Clock Tower 4v4 Clash",
            gameMode = GameMode.CS,
            matchType = MatchType.SQUAD,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 120,
            prizePool = 4800,
            totalSlots = 8,
            filledSlots = 4,
            scheduleText = "26 Dec • 6:30 PM",
            mapName = "Clock Tower",
            imageRes = R.drawable.img_tournament_cs,
            description = "Open 4v4 Clash Squad bracket on Clock Tower — first to 7 rounds wins.",
            rules = commonRulesCs,
            prizeDistribution = listOf(
                PrizeSlot("1st Place", 3000),
                PrizeSlot("2nd Place", 1800)
            )
        ),
        Tournament(
            id = "t_lw_1v1_open",
            title = "Iron Cage 1v1 Arena",
            gameMode = GameMode.LW,
            matchType = MatchType.SOLO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 40,
            prizePool = 1200,
            totalSlots = 16,
            filledSlots = 9,
            scheduleText = "26 Dec • 4:00 PM",
            mapName = "Iron Cage",
            imageRes = R.drawable.img_tournament_lw,
            description = "Fast 1v1 Lone Wolf knockout arena with instant winner bonus.",
            rules = commonRulesCs,
            prizeDistribution = listOf(
                PrizeSlot("Winner", 800),
                PrizeSlot("Runner-Up", 400)
            )
        ),
        Tournament(
            id = "t_lw_hs_open",
            title = "Lone Wolf Headshot Blitz",
            gameMode = GameMode.LW,
            matchType = MatchType.SOLO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.ONLY_HEADSHOT,
            status = TournamentStatus.UPCOMING,
            entryFee = 50,
            prizePool = 1600,
            totalSlots = 16,
            filledSlots = 10,
            scheduleText = "27 Dec • 7:00 PM",
            mapName = "Iron Cage",
            imageRes = R.drawable.img_tournament_lw,
            description = "Strict Only Headshot Lone Wolf duel — precision decides every round.",
            rules = commonRulesHeadshot,
            prizeDistribution = listOf(
                PrizeSlot("Winner", 1100),
                PrizeSlot("Runner-Up", 500)
            )
        ),
        // Sample FULL & CANCELLED matches (automatically filtered out of Home!)
        Tournament(
            id = "t_br_full_hidden",
            title = "Purgatory Full Lobby",
            gameMode = GameMode.BR,
            matchType = MatchType.SOLO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.UPCOMING,
            entryFee = 30,
            prizePool = 1500,
            totalSlots = 48,
            filledSlots = 48,
            scheduleText = "27 Dec • 9:00 PM",
            mapName = "Purgatory",
            imageRes = R.drawable.img_tournament_br,
            description = "All slots booked — automatically hidden from Home.",
            rules = commonRulesBr,
            prizeDistribution = listOf(PrizeSlot("1st Place", 1000), PrizeSlot("2nd Place", 500))
        ),
        Tournament(
            id = "t_cs_cancelled_hidden",
            title = "Peak Midnight Scrim",
            gameMode = GameMode.CS,
            matchType = MatchType.DUO,
            specialFormat = SpecialFormat.STANDARD,
            matchRule = MatchRule.NORMAL,
            status = TournamentStatus.CANCELLED,
            entryFee = 60,
            prizePool = 1800,
            totalSlots = 12,
            filledSlots = 3,
            scheduleText = "27 Dec • 11:00 PM",
            mapName = "Peak",
            imageRes = R.drawable.img_tournament_cs,
            description = "Cancelled lobby — automatically hidden from Home.",
            rules = commonRulesCs,
            prizeDistribution = listOf(PrizeSlot("1st Place", 1200), PrizeSlot("2nd Place", 600))
        )
    )

    val homeAdBanner = HomeAdBanner(
        id = "ad_weekend_series",
        badgeText = "AD",
        title = "Weekend Grand Squad Cup",
        subtitle = "₹12,000 prize pool • Limited squad slots open",
        buttonLabel = "View Cup",
        imageRes = R.drawable.img_hero_banner,
        externalUrl = null,
        internalRoute = "tournament_details/t_br_squad_open"
    )

    val initialRegistrations: List<TournamentRegistration> = listOf(
        // Live BR match WITH mock room credentials published
        TournamentRegistration(
            id = "reg_01",
            tournamentId = "t_br_squad_champ",
            status = RegistrationStatus.LIVE,
            roomId = "8841209",
            roomPassword = "HYPER",
            isRoomPublished = true,
            roomPublishedAt = "Today, 7:48 PM",
            registeredAt = "Today, 6:15 PM"
        ),
        // Live LW match WITHOUT room credentials published yet (strictly hidden!)
        TournamentRegistration(
            id = "reg_02",
            tournamentId = "t_lw_solo_hs",
            status = RegistrationStatus.LIVE,
            roomId = null,
            roomPassword = null,
            isRoomPublished = false,
            registeredAt = "Today, 7:40 PM"
        ),
        // Upcoming CS 6v6 match starting soon
        TournamentRegistration(
            id = "reg_03",
            tournamentId = "t_cs_6v6_war",
            status = RegistrationStatus.CONFIRMED,
            isRoomPublished = false,
            countdownLabel = "1h 24m",
            registeredAt = "Today, 4:20 PM"
        ),
        // Upcoming BR Solo match
        TournamentRegistration(
            id = "reg_04",
            tournamentId = "t_br_solo_rush",
            status = RegistrationStatus.CHECKED_IN,
            isRoomPublished = false,
            countdownLabel = "Tomorrow",
            registeredAt = "Yesterday, 9:10 PM"
        ),
        // Completed BR Squad match with full published breakdown
        TournamentRegistration(
            id = "reg_05",
            tournamentId = "t_br_squad_done",
            status = RegistrationStatus.COMPLETED,
            finalRank = 1,
            prizeEarned = 4000,
            kills = 14,
            placementPoints = 12,
            killPoints = 14,
            totalPoints = 26,
            matchResultLabel = "Champion",
            isResultPublished = true,
            registeredAt = "22 Dec, 5:00 PM"
        ),
        // Completed CS 6v6 match with score breakdown
        TournamentRegistration(
            id = "reg_06",
            tournamentId = "t_cs_6v6_done",
            status = RegistrationStatus.COMPLETED,
            finalRank = 2,
            prizeEarned = 2700,
            matchResultLabel = "Runner-Up",
            finalScore = "5 - 7",
            isResultPublished = true,
            registeredAt = "21 Dec, 6:30 PM"
        )
    )

    val initialTransactions: List<Transaction> = listOf(
        Transaction(
            id = "tx_01",
            type = TransactionType.WINNINGS,
            status = TransactionStatus.SUCCESS,
            amount = 4000,
            title = "Nexterra Squad Finals • #1",
            timestamp = "22 Dec, 10:12 PM",
            referenceId = "HYP-WIN-88241"
        ),
        Transaction(
            id = "tx_02",
            type = TransactionType.ENTRY_FEE,
            status = TransactionStatus.SUCCESS,
            amount = 150,
            title = "Obsidian 6v6 Clash Entry",
            timestamp = "Today, 4:20 PM",
            referenceId = "HYP-ENT-99402"
        ),
        Transaction(
            id = "tx_03",
            type = TransactionType.WITHDRAWAL,
            status = TransactionStatus.PENDING,
            amount = 1200,
            title = "Mock Withdrawal Request",
            timestamp = "Today, 1:45 PM",
            referenceId = "HYP-WDR-77210"
        ),
        Transaction(
            id = "tx_04",
            type = TransactionType.DEPOSIT,
            status = TransactionStatus.SUCCESS,
            amount = 500,
            title = "Simulated Wallet Top-Up",
            timestamp = "Yesterday, 8:30 PM",
            referenceId = "HYP-DEP-66109"
        ),
        Transaction(
            id = "tx_05",
            type = TransactionType.REFUND,
            status = TransactionStatus.SUCCESS,
            amount = 80,
            title = "Cancelled Lobby Refund",
            timestamp = "20 Dec, 6:15 PM",
            referenceId = "HYP-REF-55301"
        ),
        Transaction(
            id = "tx_06",
            type = TransactionType.WITHDRAWAL,
            status = TransactionStatus.FAILED,
            amount = 500,
            title = "Withdrawal Failed (Mock)",
            timestamp = "18 Dec, 3:04 PM",
            referenceId = "HYP-WDR-44028"
        )
    )

    val leaderboardEntries: List<LeaderboardEntry> = listOf(
        // Overall
        LeaderboardEntry(1, "VIPER_X", "viperx", 4820, 19, 64, 42500, LeaderboardCategory.OVERALL),
        LeaderboardEntry(2, "REAPER_IND", "reaper_ind", 4590, 16, 61, 36800, LeaderboardCategory.OVERALL),
        LeaderboardEntry(3, "SHADOW_FF", "shadowff", 4340, 14, 58, 31200, LeaderboardCategory.OVERALL),
        LeaderboardEntry(4, "NOVA_STRIKE", "nova_strike", 3980, 12, 55, 24900, LeaderboardCategory.OVERALL),
        LeaderboardEntry(5, "KRONOS_FF", "kronos_ff", 3745, 11, 52, 20400, LeaderboardCategory.OVERALL),
        LeaderboardEntry(6, "HX_AARAV", "crimson_ace", 3420, 7, 48, 14850, LeaderboardCategory.OVERALL, isCurrentUser = true),
        LeaderboardEntry(7, "BLAZE_99", "blaze99", 3190, 6, 46, 11200, LeaderboardCategory.OVERALL),
        LeaderboardEntry(8, "FROST_BITE", "frost_bite", 2950, 5, 44, 9400, LeaderboardCategory.OVERALL),

        // Solo
        LeaderboardEntry(1, "SHADOW_FF", "shadowff", 2140, 9, 28, 16500, LeaderboardCategory.SOLO),
        LeaderboardEntry(2, "NOVA_STRIKE", "nova_strike", 1980, 8, 26, 13400, LeaderboardCategory.SOLO),
        LeaderboardEntry(3, "HX_AARAV", "crimson_ace", 1710, 4, 21, 7850, LeaderboardCategory.SOLO, isCurrentUser = true),
        LeaderboardEntry(4, "BLAZE_99", "blaze99", 1590, 3, 19, 5200, LeaderboardCategory.SOLO),
        LeaderboardEntry(5, "FROST_BITE", "frost_bite", 1420, 3, 18, 4100, LeaderboardCategory.SOLO),

        // Duo
        LeaderboardEntry(1, "REAPER_IND", "reaper_ind", 2320, 10, 24, 18900, LeaderboardCategory.DUO),
        LeaderboardEntry(2, "VIPER_X", "viperx", 2190, 9, 22, 16200, LeaderboardCategory.DUO),
        LeaderboardEntry(3, "KRONOS_FF", "kronos_ff", 1840, 6, 20, 10500, LeaderboardCategory.DUO),
        LeaderboardEntry(4, "HX_AARAV", "crimson_ace", 1520, 2, 15, 4200, LeaderboardCategory.DUO, isCurrentUser = true),

        // Squad
        LeaderboardEntry(1, "VIPER_X", "viperx", 2980, 12, 26, 26300, LeaderboardCategory.SQUAD),
        LeaderboardEntry(2, "REAPER_IND", "reaper_ind", 2710, 10, 24, 21900, LeaderboardCategory.SQUAD),
        LeaderboardEntry(3, "HX_AARAV", "crimson_ace", 2480, 5, 19, 12800, LeaderboardCategory.SQUAD, isCurrentUser = true),
        LeaderboardEntry(4, "SHADOW_FF", "shadowff", 2290, 4, 18, 9600, LeaderboardCategory.SQUAD),
        LeaderboardEntry(5, "KRONOS_FF", "kronos_ff", 2040, 4, 17, 7400, LeaderboardCategory.SQUAD)
    )

    val initialNotifications: List<AppNotification> = listOf(
        AppNotification(
            id = "n_01",
            category = NotificationCategory.MATCHES,
            group = NotificationGroup.TODAY,
            title = "Room Credentials Published",
            description = "Bermuda Crimson Cup room ID and password are now available in My Matches.",
            timestamp = "12m ago",
            isRead = false
        ),
        AppNotification(
            id = "n_02",
            category = NotificationCategory.WALLET,
            group = NotificationGroup.TODAY,
            title = "Withdrawal Pending",
            description = "Simulated withdrawal of ₹1,200 is queued for review.",
            timestamp = "2h ago",
            isRead = false
        ),
        AppNotification(
            id = "n_03",
            category = NotificationCategory.TEAM,
            group = NotificationGroup.TODAY,
            title = "Squad Ready Check",
            description = "HX_KAIRO checked in for Obsidian 6v6 Clash tonight at 9:30 PM.",
            timestamp = "4h ago",
            isRead = true
        ),
        AppNotification(
            id = "n_04",
            category = NotificationCategory.WALLET,
            group = NotificationGroup.YESTERDAY,
            title = "Prize Credited",
            description = "₹4,000 winning reward added from Nexterra Squad Finals.",
            timestamp = "Yesterday",
            isRead = true
        ),
        AppNotification(
            id = "n_05",
            category = NotificationCategory.MATCHES,
            group = NotificationGroup.YESTERDAY,
            title = "Registration Confirmed",
            description = "Your slot in Purgatory Solo Rush is locked.",
            timestamp = "Yesterday",
            isRead = true
        )
    )

    val faqs: List<FaqItem> = listOf(
        FaqItem(
            "faq_1",
            "Tournament",
            "When are Room ID and Password released?",
            "Room credentials are published only after the lobby organizer releases them, typically 10–15 minutes before the match starts."
        ),
        FaqItem(
            "faq_2",
            "Tournament",
            "What is the difference between CS 6v6 and Only Headshot?",
            "CS 6v6 is a special format under Clash Squad, whereas Only Headshot is a match rule that restricts eliminations to headshots."
        ),
        FaqItem(
            "faq_3",
            "Payment & Wallet",
            "Are wallet deposits and withdrawals real in this Alpha?",
            "No. Phase 1 uses simulated mock balances and transactions for evaluation only. No real money is processed."
        ),
        FaqItem(
            "faq_4",
            "Payment & Wallet",
            "What happens if a tournament is cancelled?",
            "The full entry fee is returned to your Deposit Balance as a Refund transaction."
        ),
        FaqItem(
            "faq_5",
            "Account",
            "Can I change my Free Fire UID or IGN?",
            "Yes. Open Profile > Player Details and tap Edit to update your In-Game Name and Game UID."
        )
    )

    val initialTickets: List<SupportTicket> = listOf(
        SupportTicket(
            id = "TK-1042",
            subject = "UID update verification",
            category = "Account",
            message = "Updated my Free Fire UID after switching devices. Please verify for next squad cup.",
            status = SupportTicketStatus.RESOLVED,
            createdAt = "20 Dec, 2:14 PM"
        ),
        SupportTicket(
            id = "TK-1089",
            subject = "CS 6v6 team slot check",
            category = "Tournament",
            message = "Confirming whether substitute players can enter the Obsidian 6v6 lobby.",
            status = SupportTicketStatus.IN_REVIEW,
            createdAt = "Today, 11:05 AM"
        )
    )

    val sampleTermsSections: List<Pair<String, String>> = listOf(
        "Sample Content Notice" to "This document contains placeholder legal copy prepared for Hyper eSports Phase 1 Alpha review. It is not legally approved and must be replaced after formal legal review prior to public launch.",
        "1. Acceptance of Terms" to "By accessing or using the Hyper eSports application, you agree to comply with these sample terms, fair-play rules, and tournament guidelines.",
        "2. Eligibility & Accounts" to "Players must provide accurate personal details, date of birth, and a valid Garena Free Fire UID. One account is permitted per player.",
        "3. Fair Play & Anti-Cheat" to "Emulators, scripts, macros, teaming, and unauthorized overlays are strictly forbidden. Violations may result in match disqualification and account suspension.",
        "4. Phase 1 Simulated Wallet" to "All balances, deposits, entry fees, prizes, and withdrawals displayed in this Alpha build are simulated mock data. No real financial transaction occurs."
    )

    val samplePrivacySections: List<Pair<String, String>> = listOf(
        "Sample Content Notice" to "This privacy policy is sample placeholder content for Hyper eSports Phase 1 evaluation and requires formal legal review before production release.",
        "1. Information Collected (Mock)" to "In this Alpha build, profile information such as legal name, username, date of birth, Free Fire IGN, and UID is stored only on your device using local preferences.",
        "2. Theme & App Preferences" to "Your selected appearance mode (System Default, Light, or Dark) and notification toggles persist locally so your preferences remain after restarting.",
        "3. No External Data Sharing" to "Phase 1 does not connect to any external backend, database, OAuth provider, analytics tracker, or payment gateway.",
        "4. Future Phase 2 Updates" to "When backend services are introduced in Phase 2, this policy will be updated to explain data storage, security safeguards, and deletion rights."
    )
}
