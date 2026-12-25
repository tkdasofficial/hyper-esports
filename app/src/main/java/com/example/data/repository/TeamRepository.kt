package com.example.data.repository

import com.example.data.mock.TeamMockDataSource
import com.example.data.model.AppNotification
import com.example.data.model.InvitationStatus
import com.example.data.model.JoinRequestStatus
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.ManagedTeam
import com.example.data.model.ManagedTeamMember
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationGroup
import com.example.data.model.PlayerProfile
import com.example.data.model.TeamInvitation
import com.example.data.model.TeamJoinRequest
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamRole
import com.example.data.model.TeamUserDirectoryEntry
import com.example.data.model.TeamVisibility
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface TeamRepository {
    val teams: StateFlow<List<ManagedTeam>>
    val currentTeamId: StateFlow<String?>
    val invitations: StateFlow<List<TeamInvitation>>
    val joinRequests: StateFlow<List<TeamJoinRequest>>
    val userDirectory: List<TeamUserDirectoryEntry>

    fun restoreFromJson(json: String?, currentUsername: String)
    fun exportToJson(): String

    fun findById(teamId: String): ManagedTeam?
    fun findByCode(rawCode: String): ManagedTeam?
    fun validateTeamCode(rawCode: String): String?
    fun validateTeamName(name: String, excludeTeamId: String? = null): String?

    fun createTeam(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean,
        creator: PlayerProfile
    ): TeamOperationResult

    fun joinOrRequestTeam(teamId: String, profile: PlayerProfile): TeamOperationResult
    fun inviteMember(teamId: String, username: String, actorUsername: String): TeamOperationResult
    fun respondToInvitation(invitationId: String, accept: Boolean, profile: PlayerProfile): TeamOperationResult
    fun respondToJoinRequest(requestId: String, accept: Boolean, actorUsername: String): TeamOperationResult
    fun removeMember(teamId: String, targetUsername: String, actorUsername: String): TeamOperationResult
    fun transferLeadership(teamId: String, newLeaderUsername: String, actorUsername: String): TeamOperationResult
    fun leaveTeam(teamId: String, actorUsername: String): TeamOperationResult
    fun disbandTeam(teamId: String, actorUsername: String): TeamOperationResult
    fun updateTeamInfo(
        teamId: String,
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean,
        actorUsername: String
    ): TeamOperationResult
}

/**
 * Phase 1 local mock repository — structured identically to a future Phase 2 Supabase/PostgreSQL repository.
 */
class MockTeamRepository(
    private val notificationRepo: NotificationRepository
) : TeamRepository {

    private val _teams = MutableStateFlow(TeamMockDataSource.initialTeams)
    override val teams: StateFlow<List<ManagedTeam>> = _teams.asStateFlow()

    private val _currentTeamId = MutableStateFlow<String?>(null)
    override val currentTeamId: StateFlow<String?> = _currentTeamId.asStateFlow()

    private val _invitations = MutableStateFlow<List<TeamInvitation>>(emptyList())
    override val invitations: StateFlow<List<TeamInvitation>> = _invitations.asStateFlow()

    private val _joinRequests = MutableStateFlow(TeamMockDataSource.initialJoinRequests)
    override val joinRequests: StateFlow<List<TeamJoinRequest>> = _joinRequests.asStateFlow()

    override val userDirectory: List<TeamUserDirectoryEntry> = TeamMockDataSource.userDirectory

    private fun todayLabel(): String =
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())

    private fun nowTimeLabel(): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

    private fun pushTeamNotification(title: String, description: String) {
        notificationRepo.pushLocal(
            AppNotification(
                id = "nt_team_${System.currentTimeMillis()}_${(100..999).random()}",
                category = NotificationCategory.TEAM,
                group = NotificationGroup.TODAY,
                title = title,
                description = description,
                timestamp = nowTimeLabel(),
                isRead = false
            )
        )
    }

    override fun restoreFromJson(json: String?, currentUsername: String) {
        if (json.isNullOrBlank()) {
            _invitations.value = TeamMockDataSource.initialInvitations(currentUsername)
            return
        }
        runCatching {
            val root = JSONObject(json)
            val storedTeamId = root.optString("currentTeamId", "").ifBlank { null }
            val teamsArr = root.optJSONArray("teams")
            if (teamsArr != null) {
                val restoredTeams = mutableListOf<ManagedTeam>()
                for (i in 0 until teamsArr.length()) {
                    restoredTeams.add(parseTeam(teamsArr.getJSONObject(i)))
                }
                _teams.value = restoredTeams
            }
            val invArr = root.optJSONArray("invitations")
            if (invArr != null) {
                val restoredInv = mutableListOf<TeamInvitation>()
                for (i in 0 until invArr.length()) {
                    restoredInv.add(parseInvitation(invArr.getJSONObject(i)))
                }
                _invitations.value = restoredInv
            } else {
                _invitations.value = TeamMockDataSource.initialInvitations(currentUsername)
            }
            val reqArr = root.optJSONArray("joinRequests")
            if (reqArr != null) {
                val restoredReq = mutableListOf<TeamJoinRequest>()
                for (i in 0 until reqArr.length()) {
                    restoredReq.add(parseJoinRequest(reqArr.getJSONObject(i)))
                }
                _joinRequests.value = restoredReq
            }
            // Validate current team membership integrity on restore
            _currentTeamId.value = storedTeamId?.takeIf { id ->
                _teams.value.any { it.id == id && it.hasMember(currentUsername) }
            }
        }.onFailure {
            _invitations.value = TeamMockDataSource.initialInvitations(currentUsername)
        }
    }

    override fun exportToJson(): String {
        val root = JSONObject()
        root.put("currentTeamId", _currentTeamId.value ?: "")
        root.put("teams", JSONArray().apply {
            _teams.value.forEach { put(serializeTeam(it)) }
        })
        root.put("invitations", JSONArray().apply {
            _invitations.value.forEach { put(serializeInvitation(it)) }
        })
        root.put("joinRequests", JSONArray().apply {
            _joinRequests.value.forEach { put(serializeJoinRequest(it)) }
        })
        return root.toString()
    }

    override fun findById(teamId: String): ManagedTeam? =
        _teams.value.find { it.id == teamId }

    override fun findByCode(rawCode: String): ManagedTeam? {
        val normalized = TeamMockDataSource.formatShortCode(rawCode)
        return _teams.value.find { it.code.equals(normalized, ignoreCase = true) }
    }

    override fun validateTeamCode(rawCode: String): String? {
        val normalized = TeamMockDataSource.formatShortCode(rawCode)
        return if (!TeamMockDataSource.teamCodeRegex.matches(normalized)) {
            "Enter a valid code like #XYZ1234."
        } else null
    }

    override fun validateTeamName(name: String, excludeTeamId: String?): String? {
        val trimmed = name.trim()
        if (trimmed.length < 3) return "Team name must be at least 3 characters."
        if (trimmed.length > 24) return "Team name must be 24 characters or less."
        val lower = trimmed.lowercase(Locale.getDefault())
        if (TeamMockDataSource.bannedTeamWords.any { lower.contains(it) }) {
            return "That team name is reserved or inappropriate."
        }
        val duplicate = _teams.value.any {
            it.id != excludeTeamId && it.name.equals(trimmed, ignoreCase = true)
        }
        if (duplicate) return "A team with this name already exists."
        return null
    }

    override fun createTeam(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean,
        creator: PlayerProfile
    ): TeamOperationResult {
        if (_currentTeamId.value != null) {
            return TeamOperationResult.Failure("You already belong to a team. Leave or disband it first.")
        }
        validateTeamName(name)?.let { return TeamOperationResult.Failure(it) }
        val descTrimmed = description.trim()
        if (descTrimmed.length > 120) {
            return TeamOperationResult.Failure("Description must be 120 characters or less.")
        }
        val existingCodes = _teams.value.map { it.code }.toSet()
        val code = TeamMockDataSource.generateTeamCode(existingCodes)
        val newTeam = ManagedTeam(
            id = "team_${System.currentTimeMillis()}",
            name = name.trim(),
            code = code,
            description = descTrimmed,
            logoUri = logoUri,
            visibility = visibility,
            requiresApproval = requiresApproval,
            leaderUsername = creator.username,
            members = listOf(
                ManagedTeamMember(
                    username = creator.username,
                    displayName = creator.legalName,
                    ign = creator.ign,
                    uid = creator.gameUid,
                    role = TeamRole.LEADER,
                    joinedAt = todayLabel(),
                    isCurrentUser = true
                )
            ),
            createdAt = todayLabel()
        )
        _teams.update { listOf(newTeam) + it }
        _currentTeamId.value = newTeam.id
        // Cancel other pending invitations for the creator
        _invitations.update { list ->
            list.map {
                if (it.inviteeUsername.equals(creator.username, true) && it.status == InvitationStatus.PENDING) {
                    it.copy(status = InvitationStatus.CANCELLED)
                } else it
            }
        }
        pushTeamNotification("Team Created", "${newTeam.name} (${newTeam.code}) is ready.")
        return TeamOperationResult.Success("Team created successfully.", newTeam.id)
    }

    override fun joinOrRequestTeam(teamId: String, profile: PlayerProfile): TeamOperationResult {
        if (_currentTeamId.value != null) {
            return TeamOperationResult.Failure("You already belong to a team.")
        }
        val team = findById(teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (team.hasMember(profile.username)) {
            return TeamOperationResult.Failure("You are already a member of this team.")
        }
        if (team.isFull) {
            return TeamOperationResult.Failure("This team is full (${MAX_TEAM_MEMBERS}/${MAX_TEAM_MEMBERS}).")
        }
        if (team.requiresApproval) {
            val duplicateReq = _joinRequests.value.any {
                it.teamId == teamId &&
                    it.applicantUsername.equals(profile.username, true) &&
                    it.status == JoinRequestStatus.PENDING
            }
            if (duplicateReq) {
                return TeamOperationResult.Failure("You already have a pending join request for this team.")
            }
            val request = TeamJoinRequest(
                id = "jr_${System.currentTimeMillis()}",
                teamId = teamId,
                applicantUsername = profile.username,
                applicantDisplayName = profile.legalName,
                applicantIgn = profile.ign,
                applicantUid = profile.gameUid,
                status = JoinRequestStatus.PENDING,
                createdAt = "Just now"
            )
            _joinRequests.update { listOf(request) + it }
            pushTeamNotification("Join Request Sent", "Requested to join ${team.name}.")
            return TeamOperationResult.Success("Join request sent to ${team.name}.", teamId)
        }

        // Direct join — revalidate slot capacity
        val member = ManagedTeamMember(
            username = profile.username,
            displayName = profile.legalName,
            ign = profile.ign,
            uid = profile.gameUid,
            role = TeamRole.MEMBER,
            joinedAt = todayLabel(),
            isCurrentUser = true
        )
        _teams.update { list ->
            list.map {
                if (it.id == teamId && it.members.size < MAX_TEAM_MEMBERS && !it.hasMember(profile.username)) {
                    it.copy(members = it.members + member)
                } else it
            }
        }
        _currentTeamId.value = teamId
        cancelUserPendingRequestsAndInvites(profile.username)
        pushTeamNotification("Joined Team", "You joined ${team.name} (${team.code}).")
        return TeamOperationResult.Success("You joined ${team.name}!", teamId)
    }

    override fun inviteMember(teamId: String, username: String, actorUsername: String): TeamOperationResult {
        val team = findById(teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (!team.isLeader(actorUsername)) {
            return TeamOperationResult.Failure("Only the Team Leader can invite members.")
        }
        if (team.isFull) {
            return TeamOperationResult.Failure("Team is full (${MAX_TEAM_MEMBERS}/${MAX_TEAM_MEMBERS}).")
        }
        val cleanUser = username.trim().removePrefix("@")
        val target = userDirectory.find { it.username.equals(cleanUser, ignoreCase = true) }
            ?: return TeamOperationResult.Failure("No player found with username @$cleanUser.")
        if (team.hasMember(target.username)) {
            return TeamOperationResult.Failure("@${target.username} is already in your team.")
        }
        val inAnotherTeam = _teams.value.any { it.id != teamId && it.hasMember(target.username) }
        if (inAnotherTeam || (target.currentTeamId != null && target.currentTeamId != teamId)) {
            return TeamOperationResult.Failure("@${target.username} already belongs to another team.")
        }
        val duplicateInvite = _invitations.value.any {
            it.teamId == teamId &&
                it.inviteeUsername.equals(target.username, true) &&
                it.status == InvitationStatus.PENDING
        }
        if (duplicateInvite) {
            return TeamOperationResult.Failure("An active invitation already exists for @${target.username}.")
        }
        val invite = TeamInvitation(
            id = "inv_${System.currentTimeMillis()}",
            teamId = teamId,
            teamName = team.name,
            teamLogoUri = team.logoUri,
            teamLeaderUsername = team.leaderUsername,
            memberCount = team.memberCount,
            inviteeUsername = target.username,
            status = InvitationStatus.PENDING,
            createdAt = "Just now"
        )
        _invitations.update { listOf(invite) + it }
        pushTeamNotification("Invitation Sent", "Invited @${target.username} to ${team.name}.")
        return TeamOperationResult.Success("Invitation sent to @${target.username}.")
    }

    override fun respondToInvitation(
        invitationId: String,
        accept: Boolean,
        profile: PlayerProfile
    ): TeamOperationResult {
        val inv = _invitations.value.find { it.id == invitationId }
            ?: return TeamOperationResult.Failure("Invitation not found or expired.")
        if (inv.status != InvitationStatus.PENDING) {
            return TeamOperationResult.Failure("This invitation is no longer active.")
        }
        if (!accept) {
            _invitations.update { list ->
                list.map { if (it.id == invitationId) it.copy(status = InvitationStatus.DECLINED) else it }
            }
            return TeamOperationResult.Success("Invitation declined.")
        }
        if (_currentTeamId.value != null) {
            return TeamOperationResult.Failure("Leave your current team before accepting another invitation.")
        }
        val team = findById(inv.teamId) ?: return TeamOperationResult.Failure("Team no longer exists.")
        if (team.isFull) {
            return TeamOperationResult.Failure("${team.name} is already full (${MAX_TEAM_MEMBERS}/${MAX_TEAM_MEMBERS}).")
        }
        val member = ManagedTeamMember(
            username = profile.username,
            displayName = profile.legalName,
            ign = profile.ign,
            uid = profile.gameUid,
            role = TeamRole.MEMBER,
            joinedAt = todayLabel(),
            isCurrentUser = true
        )
        _teams.update { list ->
            list.map {
                if (it.id == team.id && it.members.size < MAX_TEAM_MEMBERS && !it.hasMember(profile.username)) {
                    it.copy(members = it.members + member)
                } else it
            }
        }
        _invitations.update { list ->
            list.map {
                when {
                    it.id == invitationId -> it.copy(status = InvitationStatus.ACCEPTED)
                    it.inviteeUsername.equals(profile.username, true) && it.status == InvitationStatus.PENDING ->
                        it.copy(status = InvitationStatus.CANCELLED)
                    else -> it
                }
            }
        }
        _currentTeamId.value = team.id
        pushTeamNotification("Joined Team", "You accepted the invitation to ${team.name}.")
        return TeamOperationResult.Success("Welcome to ${team.name}!", team.id)
    }

    override fun respondToJoinRequest(
        requestId: String,
        accept: Boolean,
        actorUsername: String
    ): TeamOperationResult {
        val req = _joinRequests.value.find { it.id == requestId }
            ?: return TeamOperationResult.Failure("Join request not found.")
        val team = findById(req.teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (!team.isLeader(actorUsername)) {
            return TeamOperationResult.Failure("Only the Team Leader can manage join requests.")
        }
        if (req.status != JoinRequestStatus.PENDING) {
            return TeamOperationResult.Failure("This request is already processed.")
        }
        if (!accept) {
            _joinRequests.update { list ->
                list.map { if (it.id == requestId) it.copy(status = JoinRequestStatus.REJECTED) else it }
            }
            pushTeamNotification("Request Rejected", "Rejected @${req.applicantUsername}'s join request.")
            return TeamOperationResult.Success("Join request rejected.")
        }
        if (team.isFull) {
            return TeamOperationResult.Failure("Team is full (${MAX_TEAM_MEMBERS}/${MAX_TEAM_MEMBERS}). Remove a member first.")
        }
        if (team.hasMember(req.applicantUsername)) {
            return TeamOperationResult.Failure("@${req.applicantUsername} is already a member.")
        }
        val member = ManagedTeamMember(
            username = req.applicantUsername,
            displayName = req.applicantDisplayName,
            ign = req.applicantIgn,
            uid = req.applicantUid,
            role = TeamRole.MEMBER,
            joinedAt = todayLabel(),
            isCurrentUser = false
        )
        _teams.update { list ->
            list.map {
                if (it.id == team.id && it.members.size < MAX_TEAM_MEMBERS) {
                    it.copy(members = it.members + member)
                } else it
            }
        }
        _joinRequests.update { list ->
            list.map { if (it.id == requestId) it.copy(status = JoinRequestStatus.ACCEPTED) else it }
        }
        pushTeamNotification("Member Joined", "@${req.applicantUsername} joined ${team.name}.")
        return TeamOperationResult.Success("@${req.applicantUsername} added to ${team.name}.")
    }

    override fun removeMember(
        teamId: String,
        targetUsername: String,
        actorUsername: String
    ): TeamOperationResult {
        val team = findById(teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (!team.isLeader(actorUsername)) {
            return TeamOperationResult.Failure("Only the Team Leader can remove members.")
        }
        if (targetUsername.equals(actorUsername, ignoreCase = true)) {
            return TeamOperationResult.Failure("Leaders cannot remove themselves. Transfer leadership or disband the team.")
        }
        if (!team.hasMember(targetUsername)) {
            return TeamOperationResult.Failure("Member not found in this team.")
        }
        _teams.update { list ->
            list.map {
                if (it.id == teamId) {
                    it.copy(members = it.members.filterNot { m -> m.username.equals(targetUsername, true) })
                } else it
            }
        }
        pushTeamNotification("Member Removed", "@$targetUsername was removed from ${team.name}.")
        return TeamOperationResult.Success("@$targetUsername was removed from the team.")
    }

    override fun transferLeadership(
        teamId: String,
        newLeaderUsername: String,
        actorUsername: String
    ): TeamOperationResult {
        val team = findById(teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (!team.isLeader(actorUsername)) {
            return TeamOperationResult.Failure("Only the Team Leader can transfer leadership.")
        }
        if (!team.hasMember(newLeaderUsername) || newLeaderUsername.equals(actorUsername, true)) {
            return TeamOperationResult.Failure("Select another existing member as the new leader.")
        }
        _teams.update { list ->
            list.map { current ->
                if (current.id == teamId) {
                    current.copy(
                        leaderUsername = newLeaderUsername,
                        members = current.members.map { m ->
                            when {
                                m.username.equals(newLeaderUsername, true) -> m.copy(role = TeamRole.LEADER)
                                m.username.equals(actorUsername, true) -> m.copy(role = TeamRole.MEMBER)
                                else -> m
                            }
                        }
                    )
                } else current
            }
        }
        pushTeamNotification("Leadership Transferred", "@$newLeaderUsername is now the leader of ${team.name}.")
        return TeamOperationResult.Success("Leadership transferred to @$newLeaderUsername.")
    }

    override fun leaveTeam(teamId: String, actorUsername: String): TeamOperationResult {
        val team = findById(teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (!team.hasMember(actorUsername)) {
            return TeamOperationResult.Failure("You are not a member of this team.")
        }
        if (team.isLeader(actorUsername)) {
            return if (team.memberCount == 1) {
                TeamOperationResult.Failure("You are the only member. Disband the team instead of leaving.")
            } else {
                TeamOperationResult.Failure("Transfer leadership to another member before leaving.")
            }
        }
        _teams.update { list ->
            list.map {
                if (it.id == teamId) {
                    it.copy(members = it.members.filterNot { m -> m.username.equals(actorUsername, true) })
                } else it
            }
        }
        _currentTeamId.value = null
        pushTeamNotification("Left Team", "You left ${team.name}.")
        return TeamOperationResult.Success("You left ${team.name}.")
    }

    override fun disbandTeam(teamId: String, actorUsername: String): TeamOperationResult {
        val team = findById(teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (!team.isLeader(actorUsername)) {
            return TeamOperationResult.Failure("Only the Team Leader can disband the team.")
        }
        _teams.update { list -> list.filterNot { it.id == teamId } }
        _invitations.update { list ->
            list.map { if (it.teamId == teamId && it.status == InvitationStatus.PENDING) it.copy(status = InvitationStatus.CANCELLED) else it }
        }
        _joinRequests.update { list ->
            list.map { if (it.teamId == teamId && it.status == JoinRequestStatus.PENDING) it.copy(status = JoinRequestStatus.CANCELLED) else it }
        }
        _currentTeamId.value = null
        pushTeamNotification("Team Disbanded", "${team.name} has been disbanded.")
        return TeamOperationResult.Success("${team.name} has been disbanded.")
    }

    override fun updateTeamInfo(
        teamId: String,
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean,
        actorUsername: String
    ): TeamOperationResult {
        val team = findById(teamId) ?: return TeamOperationResult.Failure("Team not found.")
        if (!team.isLeader(actorUsername)) {
            return TeamOperationResult.Failure("Only the Team Leader can edit team details.")
        }
        validateTeamName(name, excludeTeamId = teamId)?.let { return TeamOperationResult.Failure(it) }
        val descTrimmed = description.trim()
        if (descTrimmed.length > 120) {
            return TeamOperationResult.Failure("Description must be 120 characters or less.")
        }
        _teams.update { list ->
            list.map {
                if (it.id == teamId) {
                    it.copy(
                        name = name.trim(),
                        description = descTrimmed,
                        logoUri = logoUri,
                        visibility = visibility,
                        requiresApproval = requiresApproval
                    )
                } else it
            }
        }
        pushTeamNotification("Team Updated", "${name.trim()} details were updated.")
        return TeamOperationResult.Success("Team information updated.")
    }

    private fun cancelUserPendingRequestsAndInvites(username: String) {
        _invitations.update { list ->
            list.map {
                if (it.inviteeUsername.equals(username, true) && it.status == InvitationStatus.PENDING) {
                    it.copy(status = InvitationStatus.CANCELLED)
                } else it
            }
        }
        _joinRequests.update { list ->
            list.map {
                if (it.applicantUsername.equals(username, true) && it.status == JoinRequestStatus.PENDING) {
                    it.copy(status = JoinRequestStatus.CANCELLED)
                } else it
            }
        }
    }

    private fun serializeTeam(t: ManagedTeam): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("name", t.name)
        put("code", t.code)
        put("description", t.description)
        put("logoUri", t.logoUri ?: "")
        put("visibility", t.visibility.name)
        put("requiresApproval", t.requiresApproval)
        put("leaderUsername", t.leaderUsername)
        put("createdAt", t.createdAt)
        put("members", JSONArray().apply {
            t.members.forEach { m ->
                put(JSONObject().apply {
                    put("username", m.username)
                    put("displayName", m.displayName)
                    put("ign", m.ign)
                    put("uid", m.uid)
                    put("role", m.role.name)
                    put("joinedAt", m.joinedAt)
                    put("isCurrentUser", m.isCurrentUser)
                })
            }
        })
    }

    private fun parseTeam(obj: JSONObject): ManagedTeam {
        val membersArr = obj.optJSONArray("members") ?: JSONArray()
        val members = buildList {
            for (i in 0 until membersArr.length()) {
                val m = membersArr.getJSONObject(i)
                add(
                    ManagedTeamMember(
                        username = m.getString("username"),
                        displayName = m.getString("displayName"),
                        ign = m.getString("ign"),
                        uid = m.getString("uid"),
                        role = runCatching { TeamRole.valueOf(m.getString("role")) }.getOrDefault(TeamRole.MEMBER),
                        joinedAt = m.optString("joinedAt", ""),
                        isCurrentUser = m.optBoolean("isCurrentUser", false)
                    )
                )
            }
        }
        return ManagedTeam(
            id = obj.getString("id"),
            name = obj.getString("name"),
            code = obj.getString("code"),
            description = obj.optString("description", ""),
            logoUri = obj.optString("logoUri", "").ifBlank { null },
            visibility = runCatching { TeamVisibility.valueOf(obj.getString("visibility")) }.getOrDefault(TeamVisibility.PUBLIC),
            requiresApproval = obj.optBoolean("requiresApproval", false),
            leaderUsername = obj.getString("leaderUsername"),
            members = members,
            createdAt = obj.optString("createdAt", "")
        )
    }

    private fun serializeInvitation(inv: TeamInvitation): JSONObject = JSONObject().apply {
        put("id", inv.id)
        put("teamId", inv.teamId)
        put("teamName", inv.teamName)
        put("teamLogoUri", inv.teamLogoUri ?: "")
        put("teamLeaderUsername", inv.teamLeaderUsername)
        put("memberCount", inv.memberCount)
        put("maxMembers", inv.maxMembers)
        put("inviteeUsername", inv.inviteeUsername)
        put("status", inv.status.name)
        put("createdAt", inv.createdAt)
    }

    private fun parseInvitation(obj: JSONObject): TeamInvitation = TeamInvitation(
        id = obj.getString("id"),
        teamId = obj.getString("teamId"),
        teamName = obj.getString("teamName"),
        teamLogoUri = obj.optString("teamLogoUri", "").ifBlank { null },
        teamLeaderUsername = obj.getString("teamLeaderUsername"),
        memberCount = obj.optInt("memberCount", 1),
        maxMembers = obj.optInt("maxMembers", MAX_TEAM_MEMBERS),
        inviteeUsername = obj.getString("inviteeUsername"),
        status = runCatching { InvitationStatus.valueOf(obj.getString("status")) }.getOrDefault(InvitationStatus.PENDING),
        createdAt = obj.optString("createdAt", "")
    )

    private fun serializeJoinRequest(req: TeamJoinRequest): JSONObject = JSONObject().apply {
        put("id", req.id)
        put("teamId", req.teamId)
        put("applicantUsername", req.applicantUsername)
        put("applicantDisplayName", req.applicantDisplayName)
        put("applicantIgn", req.applicantIgn)
        put("applicantUid", req.applicantUid)
        put("status", req.status.name)
        put("createdAt", req.createdAt)
    }

    private fun parseJoinRequest(obj: JSONObject): TeamJoinRequest = TeamJoinRequest(
        id = obj.getString("id"),
        teamId = obj.getString("teamId"),
        applicantUsername = obj.getString("applicantUsername"),
        applicantDisplayName = obj.getString("applicantDisplayName"),
        applicantIgn = obj.getString("applicantIgn"),
        applicantUid = obj.getString("applicantUid"),
        status = runCatching { JoinRequestStatus.valueOf(obj.getString("status")) }.getOrDefault(JoinRequestStatus.PENDING),
        createdAt = obj.optString("createdAt", "")
    )
}
