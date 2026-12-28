package com.example.data.model

import androidx.annotation.DrawableRes

enum class AppearanceMode(val label: String) {
    SYSTEM("System Default"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AuthProvider(val label: String) {
    EMAIL("Email"),
    GOOGLE("Google")
}

enum class GameMode(val code: String, val displayName: String) {
    BR("BR", "Battle Royale"),
    CS("CS", "Clash Squad"),
    LW("LW", "Lone Wolf");

    fun supportedMatchTypes(): List<MatchType> = when (this) {
        BR -> listOf(MatchType.SOLO, MatchType.DUO, MatchType.SQUAD)
        CS -> listOf(MatchType.SOLO, MatchType.DUO, MatchType.SQUAD)
        LW -> listOf(MatchType.SOLO, MatchType.DUO)
    }

    fun supportsSixVsSix(): Boolean = this == CS
}

enum class MatchType(val label: String) {
    SOLO("Solo"),
    DUO("Duo"),
    SQUAD("Squad")
}

enum class SpecialFormat(val label: String) {
    STANDARD("Standard"),
    SIX_VS_SIX("6v6"),
    ONE_VS_ONE("1v1"),
    TWO_VS_TWO("2v2")
}

enum class MatchRule(val label: String) {
    NORMAL("Normal"),
    ONLY_HEADSHOT("Only Headshot")
}

enum class TournamentStatus(val label: String) {
    UPCOMING("Upcoming"),
    LIVE("Live"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled")
}

enum class RegistrationStatus(val label: String) {
    CONFIRMED("Confirmed"),
    CHECKED_IN("Checked In"),
    LIVE("Live Match"),
    COMPLETED("Completed")
}

data class PrizeSlot(
    val place: String,
    val reward: Int
)

data class Tournament(
    val id: String,
    val title: String,
    val gameMode: GameMode,
    val matchType: MatchType,
    val specialFormat: SpecialFormat = SpecialFormat.STANDARD,
    val matchRule: MatchRule = MatchRule.NORMAL,
    val status: TournamentStatus,
    val entryFee: Int,
    val prizePool: Int,
    val totalSlots: Int,
    val filledSlots: Int,
    val scheduleText: String,
    val mapName: String,
    @DrawableRes val imageRes: Int = 0,
    val description: String,
    val rules: List<String>,
    val prizeDistribution: List<PrizeSlot>,
    val isFeatured: Boolean = false,
    val isRecommended: Boolean = false,
    val isRecentlyAdded: Boolean = false,
    val gameName: String = "Garena Free Fire MAX",
    val gameVersion: String = "free_fire_max",
    val region: String = "IND",
    val perspective: String = "TPP",
    val devicePolicy: String = "Mobile Only (No Emulators)",
    val scoringFormat: String? = null,
    val killPoint: Int? = null,
    val roundsToWin: Int? = null,
    val tiebreaker: String? = null,
    val placementPoints: List<Pair<Int, Int>> = emptyList(),
    val maxTeamSize: Int = 4,
    val checkInText: String? = null,
    val organizerName: String = "Hyper eSports",
    val isTestData: Boolean = false,
    val updatedAt: String? = null,
    val registrationOpen: Boolean = true,
    val gameId: String? = null,
    val gameSlug: String? = null,
    val gameLogoUrl: String? = null,
    val tagline: String? = null,
    val startsAtEpochMillis: Long? = null
) {
    val availableSlots: Int get() = (totalSlots - filledSlots).coerceAtLeast(0)
    val isFull: Boolean get() = availableSlots == 0
    val cardTagline: String
        get() = tagline
            ?.takeIf { it.isNotBlank() }
            ?.take(MAX_TAGLINE_LENGTH)
            ?: title
    val gameVersionLabel: String
        get() = when (gameVersion.lowercase()) {
            "free_fire" -> "Free Fire"
            "both" -> "FF / FF MAX"
            else -> "Free Fire MAX"
        }

    companion object {
        const val MAX_TAGLINE_LENGTH = 40
    }
}

data class TournamentMatch(
    val id: String,
    val roundNumber: Int,
    val matchNumber: Int,
    val stageLabel: String,
    val title: String,
    val mapName: String,
    val gameVersion: String,
    val roomType: String,
    val perspective: String,
    val maxPlayers: Int?,
    val winnerTeamName: String?,
    val scheduleText: String,
    val status: String,
    val isRoomPublished: Boolean = false,
    val roomId: String? = null,
    val roomPassword: String? = null,
    val roomPublishedAt: String? = null
)

data class TournamentFilter(
    val query: String = "",
    val gameMode: GameMode? = null,
    val matchType: MatchType? = null,
    val specialFormat: SpecialFormat = SpecialFormat.STANDARD,
    val matchRule: MatchRule? = null,
    val status: TournamentStatus? = null
) {
    val activeFilterCount: Int
        get() = listOf(
            gameMode != null,
            matchType != null,
            specialFormat != SpecialFormat.STANDARD,
            matchRule != null,
            status != null
        ).count { it }
}

enum class HomeQuickFilter(val label: String) {
    ALL("All"),
    BR_SOLO("BR SOLO"),
    BR_DUO("BR DUO"),
    BR_SQUAD("BR SQUAD"),
    CS_1V1("CS 1V1"),
    CS_2V2("CS 2V2"),
    CS_SQUAD("CS SQUAD"),
    LW_1V1("LW 1V1"),
    LW_2V2("LW 2V2"),
    CS_HEADSHOT("CS HEADSHOT"),
    LW_HEADSHOT("LW HEADSHOT");

    fun matches(t: Tournament): Boolean = when (this) {
        ALL -> true
        BR_SOLO -> t.gameMode == GameMode.BR && t.matchType == MatchType.SOLO
        BR_DUO -> t.gameMode == GameMode.BR && t.matchType == MatchType.DUO
        BR_SQUAD -> t.gameMode == GameMode.BR && t.matchType == MatchType.SQUAD
        CS_1V1 -> t.gameMode == GameMode.CS && t.matchType == MatchType.SOLO
        CS_2V2 -> t.gameMode == GameMode.CS && t.matchType == MatchType.DUO
        CS_SQUAD -> t.gameMode == GameMode.CS && t.matchType == MatchType.SQUAD
        LW_1V1 -> t.gameMode == GameMode.LW && t.matchType == MatchType.SOLO
        LW_2V2 -> t.gameMode == GameMode.LW && t.matchType == MatchType.DUO
        CS_HEADSHOT -> t.gameMode == GameMode.CS && t.matchRule == MatchRule.ONLY_HEADSHOT
        LW_HEADSHOT -> t.gameMode == GameMode.LW && t.matchRule == MatchRule.ONLY_HEADSHOT
    }
}

data class HomeAdBanner(
    val id: String,
    val badgeText: String = "SPONSORED",
    val title: String,
    val subtitle: String,
    val buttonLabel: String,
    @DrawableRes val imageRes: Int,
    val externalUrl: String? = null,
    val internalRoute: String? = null
)

enum class TournamentDetailsTab(val label: String) {
    PRIZE_DISTRIBUTION("Prize"),
    PLAYERS("Players"),
    RULES("Rules");

    fun labelFor(matchType: MatchType): String = when (this) {
        PRIZE_DISTRIBUTION -> "Prize"
        PLAYERS -> if (matchType == MatchType.SQUAD) "Teams" else "Players"
        RULES -> "Rules"
    }
}

data class SlotMember(
    val username: String,
    val ign: String,
    val isCurrentUser: Boolean = false
)

data class TournamentParticipantSlot(
    val slotNumber: Int,
    val teamName: String? = null,
    val members: List<SlotMember> = emptyList(),
    val capacity: Int = 1
) {
    val isEmpty: Boolean get() = members.isEmpty()
    val isFull: Boolean get() = members.size >= capacity
    val isPartial: Boolean get() = members.isNotEmpty() && members.size < capacity
    val openSpots: Int get() = (capacity - members.size).coerceAtLeast(0)
}

data class User(
    val id: String,
    val email: String,
    val authProvider: AuthProvider
)

data class TeamMember(
    val ign: String,
    val uid: String,
    val role: String
)

data class Team(
    val id: String,
    val name: String,
    val tag: String,
    val members: List<TeamMember>
)

data class PlayerProfile(
    val legalName: String,
    val username: String,
    val dateOfBirth: String,
    val ign: String,
    val gameUid: String,
    val isVerified: Boolean,
    val memberSince: String,
    val matchesPlayed: Int,
    val tournamentsWon: Int,
    val totalEarnings: Int,
    val currentRank: Int,
    val totalPoints: Int = 0,
    val team: Team?,
    val avatarUrl: String? = null
) {
    companion object {
        fun empty(): PlayerProfile = PlayerProfile(
            legalName = "",
            username = "",
            dateOfBirth = "",
            ign = "",
            gameUid = "",
            isVerified = false,
            memberSince = "New",
            matchesPlayed = 0,
            tournamentsWon = 0,
            totalEarnings = 0,
            currentRank = 0,
            totalPoints = 0,
            team = null,
            avatarUrl = null
        )
    }
}

enum class MatchesFilter(val label: String) {
    UPCOMING("Upcoming"),
    ONGOING("Ongoing"),
    COMPLETED("Completed")
}

data class TournamentRegistration(
    val id: String,
    val tournamentId: String,
    val status: RegistrationStatus,
    val roomId: String? = null,
    val roomPassword: String? = null,
    val isRoomPublished: Boolean = false,
    val roomPublishedAt: String? = null,
    val countdownLabel: String? = null,
    val finalRank: Int? = null,
    val prizeEarned: Int = 0,
    val kills: Int? = null,
    val placementPoints: Int? = null,
    val killPoints: Int? = null,
    val totalPoints: Int? = null,
    val matchResultLabel: String? = null,
    val finalScore: String? = null,
    val isResultPublished: Boolean = true,
    val registeredAt: String,
    val slotNumber: Int? = null,
    val entryFeePaid: Int = 0,
    val paidFromDeposit: Int = 0,
    val paidFromWinning: Int = 0,
    val transactionReference: String? = null,
    val playerIgn: String? = null,
    val playerGameUid: String? = null,
    val teamName: String? = null,
    val teamCode: String? = null,
    val damageDealt: Int? = null,
    val headshots: Int? = null,
    val isMvp: Boolean = false,
    val isBooyah: Boolean = false
)

data class Wallet(
    val depositBalance: Int,
    val winningBalance: Int
) {
    val totalBalance: Int get() = depositBalance + winningBalance
}

enum class TransactionType(val label: String) {
    DEPOSIT("Deposit"),
    WITHDRAWAL("Withdrawal"),
    ENTRY_FEE("Tournament Entry Fee"),
    WINNINGS("Tournament Winnings"),
    REFUND("Refund")
}

enum class TransactionStatus(val label: String) {
    PENDING("Pending"),
    SUCCESS("Success"),
    FAILED("Failed")
}

data class Transaction(
    val id: String,
    val type: TransactionType,
    val status: TransactionStatus,
    val amount: Int,
    val title: String,
    val timestamp: String,
    val referenceId: String
) {
    val isCredit: Boolean
        get() = type == TransactionType.DEPOSIT ||
            type == TransactionType.WINNINGS ||
            type == TransactionType.REFUND
}

enum class LeaderboardCategory(val label: String) {
    OVERALL("Overall"),
    SOLO("Solo"),
    DUO("Duo"),
    SQUAD("Squad")
}

data class LeaderboardEntry(
    val rank: Int,
    val playerName: String,
    val username: String,
    val points: Int,
    val wins: Int,
    val matches: Int,
    val earnings: Int,
    val category: LeaderboardCategory,
    val isCurrentUser: Boolean = false,
    val avatarUrl: String? = null
)

data class PersonalLeaderboardStanding(
    val rank: Int?,
    val displayName: String,
    val points: Int,
    val avatarUrl: String? = null
) {
    val rankLabel: String get() = if (rank != null && rank > 0) rank.toString() else "N/A"
}

enum class NotificationCategory(val label: String) {
    MATCHES("Matches"),
    TEAM("Team"),
    WALLET("Wallet")
}

enum class NotificationGroup(val label: String) {
    TODAY("TODAY"),
    YESTERDAY("YESTERDAY")
}

data class AppNotification(
    val id: String,
    val category: NotificationCategory,
    val group: NotificationGroup,
    val title: String,
    val description: String,
    val timestamp: String,
    val isRead: Boolean
)

enum class SupportTicketStatus(val label: String) {
    OPEN("Open"),
    IN_REVIEW("In Review"),
    RESOLVED("Resolved")
}

data class SupportTicket(
    val id: String,
    val subject: String,
    val category: String,
    val message: String,
    val status: SupportTicketStatus,
    val createdAt: String
)

data class FaqItem(
    val id: String,
    val category: String,
    val question: String,
    val answer: String
)

data class NotificationPreferences(
    val matchReminders: Boolean = true,
    val roomCredentials: Boolean = true,
    val walletAlerts: Boolean = true,
    val teamInvites: Boolean = true,
    val cloudAnnouncements: Boolean = true
)

data class SecurityPreferences(
    val loginAlerts: Boolean = true,
    val confirmWithdrawals: Boolean = true
)

sealed interface RegistrationResult {
    data class Success(val registration: TournamentRegistration) : RegistrationResult
    data class Failure(val reason: String) : RegistrationResult
}

data class LegalPage(
    val pageType: String,
    val title: String,
    val content: String,
    val version: String,
    val publishedAt: String?,
    val revision: Int = 1,
    val updatedAt: String? = null,
    val isFromCache: Boolean = false
)

data class GameCatalogItem(
    val id: String,
    val name: String,
    val slug: String,
    val description: String,
    val iconUrl: String?
)

data class UserGameProfile(
    val id: String,
    val gameId: String,
    val gameSlug: String,
    val inGameName: String,
    val gameUid: String,
    val verificationStatus: String
)

data class SupportTicketMessage(
    val id: String,
    val ticketId: String,
    val body: String,
    val isStaffReply: Boolean,
    val createdAt: String
)
