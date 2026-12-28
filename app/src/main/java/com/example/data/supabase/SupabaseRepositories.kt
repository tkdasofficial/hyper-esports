package com.example.data.supabase

import com.example.R
import com.example.data.model.AppNotification
import com.example.data.model.AppearanceMode
import com.example.data.model.FaqItem
import com.example.data.model.GameCatalogItem
import com.example.data.model.GameMode
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.model.PlayerProfile
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationPreferences
import com.example.data.model.PrizeSlot
import com.example.data.model.RegistrationResult
import com.example.data.model.RegistrationStatus
import com.example.data.model.SecurityPreferences
import com.example.data.model.SlotMember
import com.example.data.model.SpecialFormat
import com.example.data.model.SupportTicket
import com.example.data.model.SupportTicketStatus
import com.example.data.model.Tournament
import com.example.data.model.TournamentFilter
import com.example.data.model.TournamentMatch
import com.example.data.model.TournamentParticipantSlot
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.data.model.Transaction
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.Wallet
import com.example.data.repository.LeaderboardRepository
import com.example.data.repository.MatchRepository
import com.example.data.repository.NotificationRepository
import com.example.data.repository.SupportRepository
import com.example.data.repository.TournamentRepository
import com.example.data.repository.WalletRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

data class PlayerStatsSnapshot(
    val matchesPlayed: Int = 0,
    val tournamentsWon: Int = 0,
    val totalEarnings: Int = 0,
    val currentRank: Int = 0,
    val totalPoints: Int = 0,
    val avatarUrl: String? = null
)

internal data class RawSlotEntry(
    val slotNumber: Int,
    val teamName: String?,
    val member: SlotMember
)

internal fun buildTournamentSlots(
    totalSlots: Int,
    memberCapacity: Int,
    entries: List<RawSlotEntry>
): List<TournamentParticipantSlot> {
    val grouped = linkedMapOf<Int, MutableList<RawSlotEntry>>()
    for (entry in entries) {
        if (entry.slotNumber <= 0) continue
        grouped.getOrPut(entry.slotNumber) { mutableListOf() }.add(entry)
    }
    val safeCapacity = memberCapacity.coerceAtLeast(1)
    val maxSlot = totalSlots.coerceAtLeast(grouped.keys.maxOrNull() ?: 0)
    if (maxSlot <= 0) return emptyList()
    return (1..maxSlot).map { slotNum ->
        val slotEntries = grouped[slotNum].orEmpty()
        TournamentParticipantSlot(
            slotNumber = slotNum,
            teamName = slotEntries.firstOrNull { !it.teamName.isNullOrBlank() }?.teamName,
            members = slotEntries.map { it.member },
            capacity = safeCapacity
        )
    }
}

class SupabaseTournamentRepository(
    private val client: SupabaseRestClient
) : TournamentRepository {

    private val _tournaments = MutableStateFlow<List<Tournament>>(emptyList())
    override val tournaments: StateFlow<List<Tournament>> = _tournaments.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    override suspend fun refresh() {
        _isLoading.value = true
        _error.value = null
        val games = fetchGamesCatalog()
        val path = "tournaments?status=in.(upcoming,live,completed)&select=*&order=starts_at.asc.nullslast"
        when (val res = client.getArray(path)) {
            is SupabaseResult.Success -> {
                val occupiedCounts = when (val countRes = client.rpcArray("get_tournament_occupied_counts", JSONObject())) {
                    is SupabaseResult.Success -> buildMap {
                        for (i in 0 until countRes.data.length()) {
                            val row = countRes.data.optJSONObject(i) ?: continue
                            val tid = row.optString("tournament_id", "")
                            if (tid.isNotBlank() && tid != "null") {
                                put(tid, row.optInt("occupied_slots", 0).coerceAtLeast(0))
                            }
                        }
                    }
                    is SupabaseResult.Failure -> emptyMap()
                }
                val parsed = buildList {
                    for (i in 0 until res.data.length()) {
                        parseTournament(res.data.getJSONObject(i), games)?.let { t ->
                            val corrected = occupiedCounts[t.id]
                            add(if (corrected != null) t.copy(filledSlots = corrected.coerceAtMost(t.totalSlots.coerceAtLeast(corrected))) else t)
                        }
                    }
                }
                _tournaments.value = parsed
            }
            is SupabaseResult.Failure -> {
                _error.value = res.message
            }
        }
        _isLoading.value = false
    }

    private suspend fun fetchGamesCatalog(): List<GameCatalogItem> {
        return when (val res = client.getArray("games?is_active=eq.true&select=id,name,slug,icon_url")) {
            is SupabaseResult.Success -> buildList {
                for (i in 0 until res.data.length()) {
                    val obj = res.data.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").takeIf { it.isNotBlank() && it != "null" } ?: continue
                    val name = obj.optString("name", "").trim()
                    val slug = obj.optString("slug", "").trim().lowercase(Locale.US)
                    val iconUrl = obj.optString("icon_url", "")
                        .trim()
                        .takeIf { it.isNotBlank() && it != "null" && (it.startsWith("https://") || it.startsWith("http://")) }
                    add(
                        GameCatalogItem(
                            id = id,
                            name = name,
                            slug = slug,
                            description = "",
                            iconUrl = iconUrl
                        )
                    )
                }
            }
            is SupabaseResult.Failure -> emptyList()
        }
    }

    override fun getById(id: String): Tournament? = _tournaments.value.find { it.id == id }

    override fun filter(list: List<Tournament>, filter: TournamentFilter): List<Tournament> {
        val q = filter.query.trim().lowercase(Locale.getDefault())
        return list.filter { t ->
            val matchesQuery = q.isEmpty() ||
                t.title.lowercase(Locale.getDefault()).contains(q) ||
                t.tagline?.lowercase(Locale.getDefault())?.contains(q) == true ||
                t.mapName.lowercase(Locale.getDefault()).contains(q) ||
                t.gameMode.code.lowercase(Locale.getDefault()).contains(q) ||
                t.matchType.label.lowercase(Locale.getDefault()).contains(q)
            val matchesMode = filter.gameMode == null || t.gameMode == filter.gameMode
            val matchesType = filter.matchType == null || t.matchType == filter.matchType
            val matchesSpecial = filter.specialFormat == SpecialFormat.STANDARD ||
                t.specialFormat == filter.specialFormat
            val matchesRule = filter.matchRule == null || t.matchRule == filter.matchRule
            val matchesStatus = filter.status == null || t.status == filter.status
            matchesQuery && matchesMode && matchesType && matchesSpecial && matchesRule && matchesStatus
        }
    }

    override suspend fun fetchSlots(tournament: Tournament): List<TournamentParticipantSlot> {
        val params = JSONObject().put("p_tournament_id", tournament.id)
        val rawSlots = when (val res = client.rpcArray("get_tournament_slots", params)) {
            is SupabaseResult.Success -> res.data
            is SupabaseResult.Failure -> return emptyList()
        }
        val activeStatuses = setOf("confirmed", "checked_in", "live", "completed")
        val parsedEntries = buildList {
            for (i in 0 until rawSlots.length()) {
                val obj = rawSlots.optJSONObject(i) ?: continue
                val status = obj.optString("status", "").lowercase(Locale.getDefault())
                if (status.isNotBlank() && status !in activeStatuses) continue
                val slotNum = if (obj.isNull("slot_number")) -1 else obj.optInt("slot_number", -1)
                if (slotNum <= 0) continue
                val username = obj.optString("username", "").takeIf { it.isNotBlank() && it != "null" }
                val ign = obj.optString("ign", "").takeIf { it.isNotBlank() && it != "null" }
                if (username == null && ign == null) continue
                val teamName = obj.optString("team_name", "").takeIf { it.isNotBlank() && it != "null" }
                add(
                    RawSlotEntry(
                        slotNumber = slotNum,
                        teamName = teamName,
                        member = SlotMember(
                            username = username ?: "player",
                            ign = ign ?: username ?: "Player",
                            isCurrentUser = obj.optBoolean("is_current_user", false)
                        )
                    )
                )
            }
        }
        val memberCapacity = when {
            tournament.specialFormat == SpecialFormat.SIX_VS_SIX -> 6
            tournament.specialFormat == SpecialFormat.TWO_VS_TWO -> 2
            tournament.specialFormat == SpecialFormat.ONE_VS_ONE -> 1
            tournament.matchType == MatchType.SQUAD -> 4
            tournament.matchType == MatchType.DUO -> 2
            else -> 1
        }
        return buildTournamentSlots(
            totalSlots = tournament.totalSlots,
            memberCapacity = memberCapacity,
            entries = parsedEntries
        )
    }

    override suspend fun fetchMatches(tournamentId: String): List<TournamentMatch> {
        val params = JSONObject().put("p_tournament_id", tournamentId)
        val rawMatches = when (val res = client.rpcArray("get_tournament_matches", params)) {
            is SupabaseResult.Success -> res.data
            is SupabaseResult.Failure -> return emptyList()
        }
        return buildList {
            for (i in 0 until rawMatches.length()) {
                val obj = rawMatches.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                val roomPublished = obj.optBoolean("is_room_published", false)
                val roomId = obj.optString("room_id", "").takeIf { it.isNotBlank() && it != "null" }
                val roomPass = obj.optString("room_password", "").takeIf { it.isNotBlank() && it != "null" }
                add(
                    TournamentMatch(
                        id = id,
                        roundNumber = obj.optInt("round_number", 1),
                        matchNumber = obj.optInt("match_number", i + 1),
                        stageLabel = obj.optString("stage_label", "").takeIf { it.isNotBlank() && it != "null" }
                            ?: "Round ${obj.optInt("round_number", 1)}",
                        title = obj.optString("title", "Match ${i + 1}").ifBlank { "Match ${i + 1}" },
                        mapName = obj.optString("map_name", "").takeIf { it.isNotBlank() && it != "null" } ?: "Bermuda",
                        gameVersion = obj.optString("game_version", "free_fire_max").ifBlank { "free_fire_max" },
                        roomType = obj.optString("room_type", "Custom Room").ifBlank { "Custom Room" },
                        perspective = obj.optString("perspective", "TPP").ifBlank { "TPP" },
                        maxPlayers = if (obj.isNull("max_players")) null else obj.optInt("max_players"),
                        winnerTeamName = obj.optString("winner_team_name", "").takeIf { it.isNotBlank() && it != "null" },
                        scheduleText = SupabaseDateFormatter.formatDateTime(obj.optString("scheduled_at", null), "TBA"),
                        status = obj.optString("status", "scheduled").ifBlank { "scheduled" },
                        isRoomPublished = roomPublished && roomId != null,
                        roomId = if (roomPublished) roomId else null,
                        roomPassword = if (roomPublished) roomPass else null,
                        roomPublishedAt = obj.optString("room_published_at", "")
                            .takeIf { it.isNotBlank() && it != "null" }
                            ?.let { SupabaseDateFormatter.formatDateTime(it) }
                    )
                )
            }
        }
    }

    override fun clear() {
        _tournaments.value = emptyList()
        _error.value = null
        _isLoading.value = false
    }

    private fun resolveGameForTournament(
        games: List<GameCatalogItem>,
        gameId: String?,
        gameCode: String?,
        gameVersion: String?,
        gameName: String?
    ): GameCatalogItem? {
        if (games.isEmpty()) return null
        val id = gameId?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        val code = gameCode?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() && it != "null" }
        val version = gameVersion?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() && it != "null" }
        val name = gameName?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() && it != "null" }

        if (id != null) {
            games.firstOrNull { it.id == id }?.let { return it }
        }
        if (code != null) {
            games.firstOrNull { it.slug == code }?.let { return it }
        }
        if (version != null) {
            games.firstOrNull { it.slug == version }?.let { return it }
        }
        if (name != null) {
            games.firstOrNull { it.name.trim().lowercase(Locale.US) == name }?.let { return it }
        }
        // Fallback: match longest game slug prefix (e.g. "free_fire_max" -> "free_fire")
        if (version != null) {
            games
                .filter { it.slug.isNotBlank() && version.startsWith(it.slug) }
                .maxByOrNull { it.slug.length }
                ?.let { return it }
        }
        if (name != null) {
            games
                .filter { it.name.isNotBlank() && name.contains(it.name.trim().lowercase(Locale.US)) }
                .maxByOrNull { it.name.length }
                ?.let { return it }
        }
        return null
    }

    private fun parseTournament(obj: JSONObject, games: List<GameCatalogItem>): Tournament? {
        val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: return null
        val mode = when (obj.optString("game_mode", "BR").uppercase(Locale.US)) {
            "CS" -> GameMode.CS
            "LW" -> GameMode.LW
            else -> GameMode.BR
        }
        val matchType = when (obj.optString("tournament_type", "Squad").lowercase(Locale.US)) {
            "solo" -> MatchType.SOLO
            "duo" -> MatchType.DUO
            else -> MatchType.SQUAD
        }
        val specialFormat = when (obj.optString("special_format", "standard").lowercase(Locale.US)) {
            "6v6" -> SpecialFormat.SIX_VS_SIX
            "1v1" -> SpecialFormat.ONE_VS_ONE
            "2v2" -> SpecialFormat.TWO_VS_TWO
            else -> SpecialFormat.STANDARD
        }
        val matchRule = when (obj.optString("match_rule", "normal").lowercase(Locale.US)) {
            "only_headshot" -> MatchRule.ONLY_HEADSHOT
            else -> MatchRule.NORMAL
        }
        val status = when (obj.optString("status", "upcoming").lowercase(Locale.US)) {
            "live" -> TournamentStatus.LIVE
            "completed" -> TournamentStatus.COMPLETED
            "cancelled" -> TournamentStatus.CANCELLED
            else -> TournamentStatus.UPCOMING
        }
        val rulesArr = obj.optJSONArray("rules") ?: JSONArray()
        val rules = buildList {
            for (i in 0 until rulesArr.length()) {
                val r = rulesArr.optString(i, "").trim()
                if (r.isNotEmpty()) add(r)
            }
        }
        val prizeArr = obj.optJSONArray("prize_distribution") ?: JSONArray()
        val prizes = buildList {
            for (i in 0 until prizeArr.length()) {
                val p = prizeArr.optJSONObject(i) ?: continue
                add(
                    PrizeSlot(
                        place = p.optString("place", "Rank ${i + 1}"),
                        reward = p.optDouble("reward", 0.0).toInt()
                    )
                )
            }
        }
        val scoringObj = obj.optJSONObject("scoring_system")
        val scoringFormat = scoringObj?.optString("format", "")?.takeIf { it.isNotBlank() && it != "null" }
        val killPoint = scoringObj?.let { if (it.has("kill_point") && !it.isNull("kill_point")) it.optInt("kill_point") else null }
        val roundsToWin = scoringObj?.let { if (it.has("rounds_to_win") && !it.isNull("rounds_to_win")) it.optInt("rounds_to_win") else null }
        val tiebreaker = scoringObj?.optString("tiebreaker", "")?.takeIf { it.isNotBlank() && it != "null" }
        val placementPoints = buildList {
            val ptsObj = scoringObj?.optJSONObject("placement_points")
            if (ptsObj != null) {
                val keys = ptsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val rank = key.toIntOrNull() ?: continue
                    add(rank to ptsObj.optInt(key, 0))
                }
            }
        }.sortedBy { it.first }
        val checkInRaw = obj.optString("check_in_opens_at", "").takeIf { it.isNotBlank() && it != "null" }
        val rawGameId = obj.optString("game_id", "").takeIf { it.isNotBlank() && it != "null" }
        val rawGameCode = obj.optString("game_code", "").takeIf { it.isNotBlank() && it != "null" }
        val rawGameVersion = obj.optString("game_version", "free_fire_max").ifBlank { "free_fire_max" }
        val rawGameName = obj.optString("game_name", "").takeIf { it.isNotBlank() && it != "null" }
        val matchedGame = resolveGameForTournament(
            games = games,
            gameId = rawGameId,
            gameCode = rawGameCode,
            gameVersion = rawGameVersion,
            gameName = rawGameName
        )
        val resolvedGameName = rawGameName ?: matchedGame?.name?.takeIf { it.isNotBlank() } ?: "Garena Free Fire"
        return Tournament(
            id = id,
            title = obj.optString("title", "Tournament"),
            gameMode = mode,
            matchType = matchType,
            specialFormat = specialFormat,
            matchRule = matchRule,
            status = status,
            entryFee = obj.optDouble("entry_fee", 0.0).toInt(),
            prizePool = obj.optDouble("prize_pool", 0.0).toInt(),
            totalSlots = obj.optInt("max_slots", 0),
            filledSlots = obj.optInt("filled_slots", 0),
            scheduleText = SupabaseDateFormatter.formatDateTime(obj.optString("starts_at", null)),
            mapName = obj.optString("map_name", "").ifBlank { "Bermuda" },
            imageRes = 0,
            description = obj.optString("description", "").takeIf { it != "null" }.orEmpty(),
            rules = rules,
            prizeDistribution = prizes,
            isFeatured = obj.optBoolean("is_featured", false),
            isRecommended = obj.optBoolean("is_recommended", false),
            isRecentlyAdded = false,
            gameName = resolvedGameName,
            gameVersion = rawGameVersion,
            region = obj.optString("region", "IND").ifBlank { "IND" },
            perspective = obj.optString("perspective", "TPP").ifBlank { "TPP" },
            devicePolicy = obj.optString("device_policy", "Mobile Only (No Emulators)").ifBlank { "Mobile Only (No Emulators)" },
            scoringFormat = scoringFormat,
            killPoint = killPoint,
            roundsToWin = roundsToWin,
            tiebreaker = tiebreaker,
            placementPoints = placementPoints,
            maxTeamSize = obj.optInt("max_team_size", 4).coerceIn(1, 6),
            checkInText = checkInRaw?.let { SupabaseDateFormatter.formatDateTime(it) },
            organizerName = obj.optString("organizer_name", "Hyper eSports").ifBlank { "Hyper eSports" },
            isTestData = obj.optBoolean("is_test_data", false),
            updatedAt = obj.optString("updated_at", "").takeIf { it.isNotBlank() && it != "null" },
            registrationOpen = obj.optBoolean("registration_open", true),
            gameId = rawGameId ?: matchedGame?.id,
            gameSlug = matchedGame?.slug ?: rawGameCode?.lowercase(Locale.US),
            gameLogoUrl = matchedGame?.iconUrl,
            tagline = obj.optString("tagline", "")
                .takeIf { it.isNotBlank() && it != "null" }
                ?.take(Tournament.MAX_TAGLINE_LENGTH),
            startsAtEpochMillis = SupabaseDateFormatter.parseIsoToMillis(obj.optString("starts_at", null))
        )
    }
}

class SupabaseMatchRepository(
    private val client: SupabaseRestClient
) : MatchRepository {

    private val _registrations = MutableStateFlow<List<TournamentRegistration>>(emptyList())
    override val registrations: StateFlow<List<TournamentRegistration>> = _registrations.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    override suspend fun refresh() {
        _isLoading.value = true
        _error.value = null
        when (val res = client.rpcArray("get_my_registrations")) {
            is SupabaseResult.Success -> {
                _registrations.value = buildList {
                    for (i in 0 until res.data.length()) {
                        parseRegistration(res.data.getJSONObject(i))?.let { add(it) }
                    }
                }
            }
            is SupabaseResult.Failure -> {
                _error.value = res.message
            }
        }
        _isLoading.value = false
    }

    override suspend fun register(tournamentId: String, teamId: String?): RegistrationResult {
        val params = JSONObject().put("p_tournament_id", tournamentId)
        if (!teamId.isNullOrBlank()) params.put("p_team_id", teamId)
        return when (val res = client.rpcObject("register_for_tournament", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data
                    ?: return RegistrationResult.Failure("Registration succeeded but returned empty response.")
                val reg = parseRegistration(obj)
                    ?: return RegistrationResult.Failure("Unable to parse registration confirmation.")
                _registrations.update { list -> listOf(reg) + list.filterNot { it.id == reg.id } }
                RegistrationResult.Success(reg)
            }
            is SupabaseResult.Failure -> RegistrationResult.Failure(res.message)
        }
    }

    override fun isRegistered(tournamentId: String): Boolean =
        _registrations.value.any { it.tournamentId == tournamentId }

    override fun clear() {
        _registrations.value = emptyList()
        _error.value = null
        _isLoading.value = false
    }

    private fun parseRegistration(obj: JSONObject): TournamentRegistration? {
        val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: return null
        val tournamentId = obj.optString("tournament_id", "").takeIf { it.isNotBlank() } ?: return null
        val status = when (obj.optString("status", "confirmed").lowercase(Locale.US)) {
            "checked_in" -> RegistrationStatus.CHECKED_IN
            "live" -> RegistrationStatus.LIVE
            "completed" -> RegistrationStatus.COMPLETED
            else -> RegistrationStatus.CONFIRMED
        }
        val roomId = obj.optString("room_id", "").takeIf { it.isNotBlank() && it != "null" }
        val roomPass = obj.optString("room_password", "").takeIf { it.isNotBlank() && it != "null" }
        val roomPublished = obj.optBoolean("is_room_published", false) && roomId != null
        return TournamentRegistration(
            id = id,
            tournamentId = tournamentId,
            status = status,
            roomId = if (roomPublished) roomId else null,
            roomPassword = if (roomPublished) roomPass else null,
            isRoomPublished = roomPublished,
            roomPublishedAt = obj.optString("room_published_at", "").takeIf { it.isNotBlank() && it != "null" }
                ?.let { SupabaseDateFormatter.formatDateTime(it) },
            countdownLabel = null,
            finalRank = if (obj.isNull("final_rank")) null else obj.optInt("final_rank"),
            prizeEarned = obj.optDouble("prize_earned", 0.0).toInt(),
            kills = if (obj.isNull("kills")) null else obj.optInt("kills"),
            placementPoints = if (obj.isNull("placement_points")) null else obj.optInt("placement_points"),
            killPoints = if (obj.isNull("kill_points")) null else obj.optInt("kill_points"),
            totalPoints = if (obj.isNull("total_points")) null else obj.optInt("total_points"),
            matchResultLabel = obj.optString("match_result_label", "").takeIf { it.isNotBlank() && it != "null" },
            finalScore = obj.optString("final_score", "").takeIf { it.isNotBlank() && it != "null" },
            isResultPublished = obj.optBoolean("is_result_published", false),
            registeredAt = SupabaseDateFormatter.formatDateTime(obj.optString("registered_at", null), "Just now"),
            slotNumber = if (obj.isNull("slot_number")) null else obj.optInt("slot_number"),
            entryFeePaid = obj.optDouble("entry_fee_paid", 0.0).toInt(),
            paidFromDeposit = obj.optDouble("paid_from_deposit", 0.0).toInt(),
            paidFromWinning = obj.optDouble("paid_from_winning", 0.0).toInt(),
            transactionReference = obj.optString("transaction_reference", "").takeIf { it.isNotBlank() && it != "null" },
            playerIgn = obj.optString("player_ign", "").takeIf { it.isNotBlank() && it != "null" },
            playerGameUid = obj.optString("player_game_uid", "").takeIf { it.isNotBlank() && it != "null" },
            teamName = obj.optString("team_name", "").takeIf { it.isNotBlank() && it != "null" },
            teamCode = obj.optString("team_code", "").takeIf { it.isNotBlank() && it != "null" },
            damageDealt = if (obj.isNull("damage_dealt")) null else obj.optInt("damage_dealt"),
            headshots = if (obj.isNull("headshots")) null else obj.optInt("headshots"),
            isMvp = obj.optBoolean("is_mvp", false),
            isBooyah = obj.optBoolean("is_booyah", false)
        )
    }
}

class SupabaseWalletRepository(
    private val client: SupabaseRestClient,
    private val userIdProvider: () -> String?
) : WalletRepository {

    private val _wallet = MutableStateFlow(Wallet(depositBalance = 0, winningBalance = 0))
    override val wallet: StateFlow<Wallet> = _wallet.asStateFlow()

    private val _transactions = MutableStateFlow<List<Transaction>>(emptyList())
    override val transactions: StateFlow<List<Transaction>> = _transactions.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    override suspend fun refresh() {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() } ?: return
        _isLoading.value = true
        _error.value = null
        val encoded = URLEncoder.encode(uid, "UTF-8")
        when (val wRes = client.getArray("wallets?user_id=eq.$encoded&select=*&limit=1")) {
            is SupabaseResult.Success -> {
                if (wRes.data.length() > 0) {
                    val obj = wRes.data.getJSONObject(0)
                    _wallet.value = Wallet(
                        depositBalance = obj.optDouble("deposit_balance", 0.0).toInt(),
                        winningBalance = obj.optDouble("winning_balance", 0.0).toInt()
                    )
                }
            }
            is SupabaseResult.Failure -> _error.value = wRes.message
        }
        when (val txRes = client.getArray("transactions?user_id=eq.$encoded&select=*&order=created_at.desc&limit=100")) {
            is SupabaseResult.Success -> {
                _transactions.value = buildList {
                    for (i in 0 until txRes.data.length()) {
                        parseTransaction(txRes.data.getJSONObject(i))?.let { add(it) }
                    }
                }
            }
            is SupabaseResult.Failure -> if (_error.value == null) _error.value = txRes.message
        }
        _isLoading.value = false
    }

    override suspend fun requestDeposit(amount: Int, paymentReference: String): Result<String> {
        val params = JSONObject()
            .put("p_amount", amount)
            .put("p_payment_reference", paymentReference.trim())
        return when (val res = client.rpcObject("request_wallet_deposit", params)) {
            is SupabaseResult.Success -> {
                val refId = res.data?.optString("reference_id", "").orEmpty()
                refresh()
                Result.success("Deposit request ($refId) submitted for verification.")
            }
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
    }

    override suspend fun requestWithdrawal(amount: Int, payoutNote: String): Result<String> {
        val params = JSONObject()
            .put("p_amount", amount)
            .put("p_payout_note", payoutNote.trim())
        return when (val res = client.rpcObject("request_wallet_withdrawal", params)) {
            is SupabaseResult.Success -> {
                val refId = res.data?.optString("reference_id", "").orEmpty()
                refresh()
                Result.success("Withdrawal request ($refId) submitted for payout review.")
            }
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
    }

    override fun clear() {
        _wallet.value = Wallet(depositBalance = 0, winningBalance = 0)
        _transactions.value = emptyList()
        _error.value = null
        _isLoading.value = false
    }

    private fun parseTransaction(obj: JSONObject): Transaction? {
        val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: return null
        val type = when (obj.optString("type", "deposit").lowercase(Locale.US)) {
            "withdrawal" -> TransactionType.WITHDRAWAL
            "entry_fee" -> TransactionType.ENTRY_FEE
            "winnings" -> TransactionType.WINNINGS
            "refund" -> TransactionType.REFUND
            else -> TransactionType.DEPOSIT
        }
        val status = when (obj.optString("status", "pending").lowercase(Locale.US)) {
            "success" -> TransactionStatus.SUCCESS
            "failed", "cancelled" -> TransactionStatus.FAILED
            else -> TransactionStatus.PENDING
        }
        return Transaction(
            id = id,
            type = type,
            status = status,
            amount = obj.optDouble("amount", 0.0).toInt(),
            title = obj.optString("title", type.label),
            timestamp = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null), "Just now"),
            referenceId = obj.optString("reference_id", id)
        )
    }
}

class SupabaseLeaderboardRepository(
    private val client: SupabaseRestClient
) : LeaderboardRepository {

    private val _entriesByCategory = MutableStateFlow<Map<LeaderboardCategory, List<LeaderboardEntry>>>(emptyMap())
    override val entriesByCategory: StateFlow<Map<LeaderboardCategory, List<LeaderboardEntry>>> = _entriesByCategory.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    override suspend fun refresh(category: LeaderboardCategory) {
        _isLoading.value = true
        _error.value = null
        val params = JSONObject().put("p_category", LeaderboardCategory.OVERALL.name.lowercase(Locale.US))
        when (val res = client.rpcArray("get_leaderboard", params)) {
            is SupabaseResult.Success -> {
                val parsed = buildList {
                    for (i in 0 until res.data.length()) {
                        val obj = res.data.optJSONObject(i) ?: continue
                        val rawAvatar = if (obj.isNull("avatar_url")) "" else obj.optString("avatar_url", "")
                        val cleanAvatar = rawAvatar.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                        val rawName = obj.optString("player_name", "").trim()
                        val displayName = rawName.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: "Player"
                        add(
                            LeaderboardEntry(
                                rank = obj.optInt("rank", i + 1).coerceAtLeast(1),
                                playerName = displayName,
                                username = obj.optString("username", ""),
                                points = obj.optInt("points", 0).coerceAtLeast(0),
                                wins = obj.optInt("wins", 0).coerceAtLeast(0),
                                matches = obj.optInt("matches", 0).coerceAtLeast(0),
                                earnings = obj.optDouble("earnings", 0.0).toInt().coerceAtLeast(0),
                                category = LeaderboardCategory.OVERALL,
                                isCurrentUser = obj.optBoolean("is_current_user", false),
                                avatarUrl = cleanAvatar
                            )
                        )
                    }
                }
                val top100 = normalizeTop100OverallLeaderboard(parsed)
                _entriesByCategory.update { it + (LeaderboardCategory.OVERALL to top100) + (category to top100) }
            }
            is SupabaseResult.Failure -> _error.value = res.message
        }
        _isLoading.value = false
    }

    suspend fun fetchMyStats(): PlayerStatsSnapshot {
        return when (val res = client.rpcObject("get_my_player_stats")) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return PlayerStatsSnapshot()
                val rawAvatar = if (obj.isNull("avatar_url")) "" else obj.optString("avatar_url", "")
                val cleanAvatar = rawAvatar.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                PlayerStatsSnapshot(
                    matchesPlayed = obj.optInt("matches_played", 0).coerceAtLeast(0),
                    tournamentsWon = obj.optInt("tournaments_won", 0).coerceAtLeast(0),
                    totalEarnings = obj.optDouble("total_earnings", 0.0).toInt().coerceAtLeast(0),
                    currentRank = obj.optInt("current_rank", 0).coerceAtLeast(0),
                    totalPoints = obj.optInt("total_points", 0).coerceAtLeast(0),
                    avatarUrl = cleanAvatar
                )
            }
            is SupabaseResult.Failure -> PlayerStatsSnapshot()
        }
    }

    override fun clear() {
        _entriesByCategory.value = emptyMap()
        _error.value = null
        _isLoading.value = false
    }
}

/**
 * Normalizes overall leaderboard entries: sorts descending by total points,
 * assigns clean positive ranks starting at 1, and caps at Top 100 players.
 */
fun normalizeTop100OverallLeaderboard(entries: List<LeaderboardEntry>): List<LeaderboardEntry> {
    return entries
        .sortedWith(
            compareByDescending<LeaderboardEntry> { it.points }
                .thenBy { it.rank.takeIf { r -> r > 0 } ?: Int.MAX_VALUE }
                .thenByDescending { it.wins }
                .thenByDescending { it.earnings }
                .thenBy { it.playerName.lowercase(Locale.US) }
        )
        .take(100)
        .mapIndexed { index, entry -> entry.copy(rank = index + 1) }
}

/**
 * Formats leaderboard points strictly as "PTS  2,450" (label before comma-grouped value).
 */
fun formatLeaderboardPoints(points: Int): String {
    val safe = points.coerceAtLeast(0)
    return "PTS  ${String.format(Locale.US, "%,d", safe)}"
}

/**
 * Resolves the current user's fixed personal rank card standing:
 * - Inside Top 100: uses the player's actual leaderboard row (rank, display name, avatar, points).
 * - Outside Top 100 with verified match history: uses server-reported rank (> 0) and total points.
 * - No eligible match history / unranked: returns rank = null ("N/A") and points = 0.
 */
fun resolvePersonalLeaderboardStanding(
    entries: List<LeaderboardEntry>,
    profile: PlayerProfile,
    fallbackAvatarUrl: String? = profile.avatarUrl
): com.example.data.model.PersonalLeaderboardStanding {
    val inTopList = entries.firstOrNull { it.isCurrentUser }
    if (inTopList != null) {
        return com.example.data.model.PersonalLeaderboardStanding(
            rank = inTopList.rank.takeIf { it > 0 },
            displayName = inTopList.playerName.ifBlank {
                profile.ign.ifBlank { profile.legalName.ifBlank { "Player" } }
            },
            points = inTopList.points.coerceAtLeast(0),
            avatarUrl = inTopList.avatarUrl ?: fallbackAvatarUrl?.takeIf { it.isNotBlank() }
        )
    }

    val displayName = profile.ign.trim()
        .ifBlank { profile.legalName.trim() }
        .ifBlank { "Player" }
    val validRank = profile.currentRank.takeIf { it > 0 }
    return com.example.data.model.PersonalLeaderboardStanding(
        rank = validRank,
        displayName = displayName,
        points = if (validRank != null) profile.totalPoints.coerceAtLeast(0) else 0,
        avatarUrl = fallbackAvatarUrl?.takeIf { it.isNotBlank() }
    )
}

class SupabaseNotificationRepository(
    private val client: SupabaseRestClient,
    private val userIdProvider: () -> String?,
    private val preferencesStore: com.example.data.local.PreferencesStore? = null
) : NotificationRepository {

    private val _notifications = MutableStateFlow<List<AppNotification>>(emptyList())
    override val notifications: StateFlow<List<AppNotification>> = _notifications.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    // In-memory mirrors ensure monotonic read state even when preferencesStore is absent (e.g. unit tests)
    private val memoryReadIds = mutableSetOf<String>()
    private val memoryReadContentKeys = mutableSetOf<String>()
    private val idToContentKey = mutableMapOf<String, String>()
    private var memoryUserId: String? = null

    private fun ensureUserScope(uid: String) {
        if (memoryUserId != uid) {
            memoryUserId = uid
            memoryReadIds.clear()
            memoryReadContentKeys.clear()
            idToContentKey.clear()
        }
    }

    override suspend fun refresh() {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() } ?: return
        ensureUserScope(uid)
        _isLoading.value = true
        _error.value = null

        val persisted = preferencesStore?.getReadNotificationState(uid)
        if (persisted != null) {
            memoryReadIds.addAll(persisted.readIds)
            memoryReadContentKeys.addAll(persisted.readContentKeys)
            if (persisted.pendingSyncIds.isNotEmpty()) {
                flushPendingReadIds(uid, persisted.pendingSyncIds)
            }
        }

        val encoded = URLEncoder.encode(uid, "UTF-8")
        when (val res = client.getArray("notifications?user_id=eq.$encoded&select=*&order=created_at.desc&limit=100")) {
            is SupabaseResult.Success -> {
                val newlyLearnedReadIds = mutableSetOf<String>()
                val newlyLearnedReadKeys = mutableSetOf<String>()
                val unsyncedReadIds = mutableSetOf<String>()

                val parsed = buildList {
                    for (i in 0 until res.data.length()) {
                        val obj = res.data.optJSONObject(i) ?: continue
                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val rawCategory = obj.optString("category", "system").lowercase(Locale.US)
                        val cat = when (rawCategory) {
                            "team" -> NotificationCategory.TEAM
                            "wallet" -> NotificationCategory.WALLET
                            else -> NotificationCategory.MATCHES
                        }
                        val title = obj.optString("title", "")
                        val description = obj.optString("description", "")
                        val refType = if (obj.isNull("reference_type")) "" else obj.optString("reference_type", "").takeUnless { it == "null" }.orEmpty()
                        val refId = if (obj.isNull("reference_id")) "" else obj.optString("reference_id", "").takeUnless { it == "null" }.orEmpty()
                        val contentKey = notificationContentKey(rawCategory, title, description, refType, refId)
                        idToContentKey[id] = contentKey

                        val readAt = if (obj.isNull("read_at")) "" else obj.optString("read_at", "").takeUnless { it == "null" }.orEmpty()
                        val serverRead = obj.optBoolean("is_read", false) || readAt.isNotBlank()
                        val effectiveRead = serverRead ||
                            id in memoryReadIds ||
                            contentKey in memoryReadContentKeys

                        if (effectiveRead) {
                            if (memoryReadIds.add(id)) newlyLearnedReadIds.add(id)
                            if (memoryReadContentKeys.add(contentKey)) newlyLearnedReadKeys.add(contentKey)
                            if (!serverRead) unsyncedReadIds.add(id)
                        }

                        val createdRaw = obj.optString("created_at", null)
                        add(
                            AppNotification(
                                id = id,
                                category = cat,
                                group = SupabaseDateFormatter.notificationGroup(createdRaw),
                                title = title,
                                description = description,
                                timestamp = SupabaseDateFormatter.formatTime(createdRaw, "Just now"),
                                isRead = effectiveRead
                            )
                        )
                    }
                }

                _notifications.value = parsed

                if (newlyLearnedReadIds.isNotEmpty() || newlyLearnedReadKeys.isNotEmpty() || unsyncedReadIds.isNotEmpty()) {
                    preferencesStore?.recordReadNotifications(
                        userId = uid,
                        ids = newlyLearnedReadIds,
                        contentKeys = newlyLearnedReadKeys,
                        pendingIdsToAdd = unsyncedReadIds
                    )
                }

                if (unsyncedReadIds.isNotEmpty()) {
                    flushPendingReadIds(uid, unsyncedReadIds)
                }
            }
            is SupabaseResult.Failure -> _error.value = res.message
        }
        _isLoading.value = false
    }

    override suspend fun markRead(id: String) {
        if (id.isBlank()) return
        val uid = userIdProvider()?.takeIf { it.isNotBlank() }
        if (uid != null) ensureUserScope(uid)

        val contentKey = idToContentKey[id]
        memoryReadIds.add(id)
        if (contentKey != null) memoryReadContentKeys.add(contentKey)

        // Immediately mark this notification and any identical message in memory as permanently read
        _notifications.update { list ->
            list.map { item ->
                val sameMessage = contentKey != null && idToContentKey[item.id] == contentKey
                if (item.id == id || sameMessage) {
                    memoryReadIds.add(item.id)
                    item.copy(isRead = true)
                } else {
                    item
                }
            }
        }

        val matchingIds = _notifications.value
            .filter { it.id == id || (contentKey != null && idToContentKey[it.id] == contentKey) }
            .map { it.id }
            .toSet()
            .ifEmpty { setOf(id) }

        if (uid != null) {
            preferencesStore?.recordReadNotifications(
                userId = uid,
                ids = matchingIds,
                contentKeys = setOfNotNull(contentKey),
                pendingIdsToAdd = matchingIds
            )
        }

        val res = client.rpc("mark_notification_read", JSONObject().put("p_notification_id", id))
        if (res is SupabaseResult.Success && uid != null) {
            preferencesStore?.recordReadNotifications(
                userId = uid,
                pendingIdsToRemove = matchingIds
            )
        }
    }

    override suspend fun markAllRead() {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() }
        if (uid != null) ensureUserScope(uid)

        val currentIds = _notifications.value.map { it.id }.toSet()
        val currentKeys = currentIds.mapNotNull { idToContentKey[it] }.toSet()

        memoryReadIds.addAll(currentIds)
        memoryReadContentKeys.addAll(currentKeys)
        _notifications.update { list -> list.map { it.copy(isRead = true) } }

        if (uid != null && currentIds.isNotEmpty()) {
            preferencesStore?.recordReadNotifications(
                userId = uid,
                ids = currentIds,
                contentKeys = currentKeys,
                pendingIdsToAdd = currentIds
            )
        }

        val res = client.rpc("mark_all_notifications_read")
        if (res is SupabaseResult.Success && uid != null && currentIds.isNotEmpty()) {
            preferencesStore?.recordReadNotifications(
                userId = uid,
                pendingIdsToRemove = currentIds
            )
        }
    }

    private suspend fun flushPendingReadIds(uid: String, pendingIds: Set<String>) {
        if (pendingIds.isEmpty()) return
        val idsArray = JSONArray().apply {
            pendingIds.forEach { put(it) }
        }
        val res = client.rpc("mark_notifications_read_batch", JSONObject().put("p_notification_ids", idsArray))
        if (res is SupabaseResult.Success) {
            preferencesStore?.recordReadNotifications(
                userId = uid,
                pendingIdsToRemove = pendingIds
            )
        }
    }

    override fun clear() {
        _notifications.value = emptyList()
        _error.value = null
        _isLoading.value = false
        memoryReadIds.clear()
        memoryReadContentKeys.clear()
        idToContentKey.clear()
        memoryUserId = null
    }

    companion object {
        internal fun notificationContentKey(
            category: String,
            title: String,
            description: String,
            referenceType: String = "",
            referenceId: String = ""
        ): String {
            val raw = listOf(
                category.trim().lowercase(Locale.US),
                title.trim().lowercase(Locale.US),
                description.trim().lowercase(Locale.US),
                referenceType.trim(),
                referenceId.trim()
            ).joinToString("\u001F")
            return java.security.MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}

class SupabaseSupportRepository(
    private val client: SupabaseRestClient,
    private val userIdProvider: () -> String?
) : SupportRepository {

    private val _faqs = MutableStateFlow<List<FaqItem>>(emptyList())
    override val faqs: StateFlow<List<FaqItem>> = _faqs.asStateFlow()

    private val _tickets = MutableStateFlow<List<SupportTicket>>(emptyList())
    override val tickets: StateFlow<List<SupportTicket>> = _tickets.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    override suspend fun refresh() {
        _isLoading.value = true
        _error.value = null
        when (val faqRes = client.getArray("faqs?is_active=eq.true&select=*&order=sort_order.asc")) {
            is SupabaseResult.Success -> {
                _faqs.value = buildList {
                    for (i in 0 until faqRes.data.length()) {
                        val obj = faqRes.data.optJSONObject(i) ?: continue
                        add(
                            FaqItem(
                                id = obj.optString("id"),
                                category = obj.optString("category", "General"),
                                question = obj.optString("question", ""),
                                answer = obj.optString("answer", "")
                            )
                        )
                    }
                }
            }
            is SupabaseResult.Failure -> _error.value = faqRes.message
        }
        val uid = userIdProvider()?.takeIf { it.isNotBlank() }
        if (uid != null) {
            val encoded = URLEncoder.encode(uid, "UTF-8")
            when (val tRes = client.getArray("support_tickets?user_id=eq.$encoded&select=*&order=created_at.desc&limit=50")) {
                is SupabaseResult.Success -> {
                    _tickets.value = buildList {
                        for (i in 0 until tRes.data.length()) {
                            parseTicket(tRes.data.getJSONObject(i))?.let { add(it) }
                        }
                    }
                }
                is SupabaseResult.Failure -> if (_error.value == null) _error.value = tRes.message
            }
        }
        _isLoading.value = false
    }

    override suspend fun submitTicket(
        subject: String,
        category: String,
        message: String
    ): Result<SupportTicket> {
        val params = JSONObject()
            .put("p_subject", subject.trim())
            .put("p_category", category.trim())
            .put("p_message", message.trim())
        return when (val res = client.rpcObject("submit_support_ticket", params)) {
            is SupabaseResult.Success -> {
                val ticket = res.data?.let { parseTicket(it) }
                    ?: return Result.failure(IllegalStateException("Unable to read submitted ticket."))
                _tickets.update { listOf(ticket) + it }
                Result.success(ticket)
            }
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
    }

    suspend fun fetchTicketMessages(ticketId: String): SupabaseResult<List<com.example.data.model.SupportTicketMessage>> {
        val encoded = URLEncoder.encode(ticketId, "UTF-8")
        return when (val res = client.getArray("support_ticket_messages?ticket_id=eq.$encoded&select=*&order=created_at.asc")) {
            is SupabaseResult.Success -> SupabaseResult.Success(
                buildList {
                    for (i in 0 until res.data.length()) {
                        val obj = res.data.optJSONObject(i) ?: continue
                        add(
                            com.example.data.model.SupportTicketMessage(
                                id = obj.optString("id"),
                                ticketId = obj.optString("ticket_id"),
                                body = obj.optString("body"),
                                isStaffReply = obj.optBoolean("is_staff_reply", false),
                                createdAt = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null), "Just now")
                            )
                        )
                    }
                }
            )
            is SupabaseResult.Failure -> res
        }
    }

    suspend fun postTicketMessage(
        ticketId: String,
        body: String
    ): SupabaseResult<com.example.data.model.SupportTicketMessage?> {
        val params = JSONObject()
            .put("p_ticket_id", ticketId)
            .put("p_body", body.trim())
        return when (val res = client.rpcObject("post_my_support_ticket_message", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return SupabaseResult.Success(null)
                SupabaseResult.Success(
                    com.example.data.model.SupportTicketMessage(
                        id = obj.optString("id"),
                        ticketId = obj.optString("ticket_id"),
                        body = obj.optString("body"),
                        isStaffReply = obj.optBoolean("is_staff_reply", false),
                        createdAt = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null), "Just now")
                    )
                )
            }
            is SupabaseResult.Failure -> res
        }
    }

    suspend fun submitMatchDispute(
        tournamentId: String,
        matchId: String?,
        reasonCategory: String,
        description: String,
        evidenceUrl: String? = null
    ): SupabaseResult<JSONObject?> {
        val params = JSONObject()
            .put("p_tournament_id", tournamentId)
            .put("p_match_id", matchId ?: JSONObject.NULL)
            .put("p_reason_category", reasonCategory.trim().lowercase(Locale.US))
            .put("p_description", description.trim())
            .put("p_evidence_url", evidenceUrl?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
        return client.rpcObject("submit_match_dispute", params)
    }

    override fun clear() {
        _faqs.value = emptyList()
        _tickets.value = emptyList()
        _error.value = null
        _isLoading.value = false
    }

    private fun parseTicket(obj: JSONObject): SupportTicket? {
        val id = obj.optString("ticket_code", "").ifBlank { obj.optString("id", "") }
            .takeIf { it.isNotBlank() } ?: return null
        val status = when (obj.optString("status", "open").lowercase(Locale.US)) {
            "in_review" -> SupportTicketStatus.IN_REVIEW
            "resolved", "closed" -> SupportTicketStatus.RESOLVED
            else -> SupportTicketStatus.OPEN
        }
        return SupportTicket(
            id = id,
            subject = obj.optString("subject", ""),
            category = obj.optString("category", "General"),
            message = obj.optString("message", ""),
            status = status,
            createdAt = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null), "Just now")
        )
    }
}

data class UserPreferencesSnapshot(
    val appearanceMode: AppearanceMode,
    val notificationPrefs: NotificationPreferences,
    val securityPrefs: SecurityPreferences
)

class SupabasePreferencesSync(
    private val client: SupabaseRestClient,
    private val userIdProvider: () -> String?
) {
    suspend fun fetch(): UserPreferencesSnapshot? {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        val encoded = URLEncoder.encode(uid, "UTF-8")
        return when (val res = client.getArray("user_preferences?user_id=eq.$encoded&select=*&limit=1")) {
            is SupabaseResult.Success -> {
                if (res.data.length() == 0) return null
                val obj = res.data.getJSONObject(0)
                val mode = when (obj.optString("appearance_mode", "system").lowercase(Locale.US)) {
                    "light" -> AppearanceMode.LIGHT
                    "dark" -> AppearanceMode.DARK
                    else -> AppearanceMode.SYSTEM
                }
                UserPreferencesSnapshot(
                    appearanceMode = mode,
                    notificationPrefs = NotificationPreferences(
                        matchReminders = obj.optBoolean("match_reminders", true),
                        roomCredentials = obj.optBoolean("room_credentials", true),
                        walletAlerts = obj.optBoolean("wallet_alerts", true),
                        teamInvites = obj.optBoolean("team_invites", true)
                    ),
                    securityPrefs = SecurityPreferences(
                        loginAlerts = obj.optBoolean("login_alerts", true),
                        confirmWithdrawals = obj.optBoolean("confirm_withdrawals", true)
                    )
                )
            }
            is SupabaseResult.Failure -> null
        }
    }

    suspend fun sync(
        appearance: AppearanceMode,
        notifications: NotificationPreferences,
        security: SecurityPreferences
    ) {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() } ?: return
        val payload = JSONObject()
            .put("user_id", uid)
            .put("appearance_mode", appearance.name.lowercase(Locale.US))
            .put("match_reminders", notifications.matchReminders)
            .put("room_credentials", notifications.roomCredentials)
            .put("wallet_alerts", notifications.walletAlerts)
            .put("team_invites", notifications.teamInvites)
            .put("login_alerts", security.loginAlerts)
            .put("confirm_withdrawals", security.confirmWithdrawals)
        client.upsertObject("user_preferences", payload, onConflict = "user_id")
    }
}

class SupabaseLegalRepository(
    private val client: SupabaseRestClient
) {
    suspend fun fetchPublishedPage(pageType: String): SupabaseResult<com.example.data.model.LegalPage?> {
        val params = JSONObject().put("p_page_type", pageType.trim().uppercase(Locale.US))
        return when (val res = client.rpcPublicObject("get_published_legal_page", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return SupabaseResult.Success(null)
                val content = obj.optString("content", "").trim()
                if (content.isEmpty() || !obj.optBoolean("is_published", false)) {
                    SupabaseResult.Success(null)
                } else if (content.toByteArray(Charsets.UTF_8).size > com.example.data.dus.DUS_MAX_PAYLOAD_BYTES) {
                    SupabaseResult.Failure("Legal document exceeds the supported size limit.")
                } else {
                    val rawUpdatedAt = obj.optString("updated_at", "")
                        .takeIf { it.isNotBlank() && it != "null" }
                    SupabaseResult.Success(
                        com.example.data.model.LegalPage(
                            pageType = obj.optString("page_type", pageType),
                            title = obj.optString("title", "Legal Document"),
                            content = content,
                            version = obj.optString("version", "1.0").ifBlank { "1.0" },
                            publishedAt = obj.optString("published_at", "")
                                .takeIf { it.isNotBlank() && it != "null" }
                                ?.let { SupabaseDateFormatter.formatDate(it) },
                            revision = obj.optInt("revision", 1).coerceAtLeast(1),
                            updatedAt = rawUpdatedAt
                        )
                    )
                }
            }
            is SupabaseResult.Failure -> res
        }
    }
}

class SupabaseGameRepository(
    private val client: SupabaseRestClient,
    private val userIdProvider: () -> String?
) {
    suspend fun fetchActiveGames(): SupabaseResult<List<com.example.data.model.GameCatalogItem>> {
        return when (val res = client.getArray("games?is_active=eq.true&select=*&order=name.asc")) {
            is SupabaseResult.Success -> SupabaseResult.Success(
                buildList {
                    for (i in 0 until res.data.length()) {
                        val obj = res.data.optJSONObject(i) ?: continue
                        add(
                            com.example.data.model.GameCatalogItem(
                                id = obj.optString("id"),
                                name = obj.optString("name"),
                                slug = obj.optString("slug"),
                                description = obj.optString("description", ""),
                                iconUrl = obj.optString("icon_url", "").takeIf { it.isNotBlank() && it != "null" }
                            )
                        )
                    }
                }
            )
            is SupabaseResult.Failure -> res
        }
    }

    suspend fun fetchMyGameProfile(): SupabaseResult<com.example.data.model.UserGameProfile?> {
        val uid = userIdProvider()?.takeIf { it.isNotBlank() } ?: return SupabaseResult.Success(null)
        val encoded = URLEncoder.encode(uid, "UTF-8")
        return when (val res = client.getArray("user_game_profiles?user_id=eq.$encoded&select=*,games(slug)&limit=1")) {
            is SupabaseResult.Success -> {
                if (res.data.length() == 0) return SupabaseResult.Success(null)
                val obj = res.data.getJSONObject(0)
                val gameSlug = obj.optJSONObject("games")?.optString("slug", "free_fire") ?: "free_fire"
                SupabaseResult.Success(
                    com.example.data.model.UserGameProfile(
                        id = obj.optString("id"),
                        gameId = obj.optString("game_id"),
                        gameSlug = gameSlug,
                        inGameName = obj.optString("in_game_name", ""),
                        gameUid = obj.optString("game_uid", ""),
                        verificationStatus = obj.optString("verification_status", "unverified")
                    )
                )
            }
            is SupabaseResult.Failure -> res
        }
    }

    suspend fun upsertMyGameProfile(
        gameSlug: String,
        inGameName: String,
        gameUid: String
    ): SupabaseResult<com.example.data.model.UserGameProfile?> {
        val params = JSONObject()
            .put("p_game_slug", gameSlug.trim().lowercase(Locale.US))
            .put("p_in_game_name", inGameName.trim())
            .put("p_game_uid", gameUid.trim())
        return when (val res = client.rpcObject("upsert_my_game_profile", params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: return SupabaseResult.Success(null)
                SupabaseResult.Success(
                    com.example.data.model.UserGameProfile(
                        id = obj.optString("id"),
                        gameId = obj.optString("game_id"),
                        gameSlug = obj.optString("game_slug", gameSlug),
                        inGameName = obj.optString("in_game_name", inGameName),
                        gameUid = obj.optString("game_uid", gameUid),
                        verificationStatus = obj.optString("verification_status", "unverified")
                    )
                )
            }
            is SupabaseResult.Failure -> res
        }
    }
}
