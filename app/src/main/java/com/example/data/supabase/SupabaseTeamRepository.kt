package com.example.data.supabase

import com.example.data.model.InvitationStatus
import com.example.data.model.JoinRequestStatus
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.ManagedTeam
import com.example.data.model.ManagedTeamMember
import com.example.data.model.TeamInvitation
import com.example.data.model.TeamJoinRequest
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamRole
import com.example.data.model.TeamUserDirectoryEntry
import com.example.data.model.TeamVisibility
import com.example.data.repository.NotificationRepository
import com.example.data.repository.TeamRepository
import com.example.data.validation.TeamValidation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class SupabaseTeamRepository(
    private val client: SupabaseRestClient,
    private val notificationRepo: NotificationRepository
) : TeamRepository {

    private val _teams = MutableStateFlow<List<ManagedTeam>>(emptyList())
    override val teams: StateFlow<List<ManagedTeam>> = _teams.asStateFlow()

    private val _currentTeamId = MutableStateFlow<String?>(null)
    override val currentTeamId: StateFlow<String?> = _currentTeamId.asStateFlow()

    private val _invitations = MutableStateFlow<List<TeamInvitation>>(emptyList())
    override val invitations: StateFlow<List<TeamInvitation>> = _invitations.asStateFlow()

    private val _joinRequests = MutableStateFlow<List<TeamJoinRequest>>(emptyList())
    override val joinRequests: StateFlow<List<TeamJoinRequest>> = _joinRequests.asStateFlow()

    private val _userDirectory = MutableStateFlow<List<TeamUserDirectoryEntry>>(emptyList())
    override val userDirectory: StateFlow<List<TeamUserDirectoryEntry>> = _userDirectory.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    override suspend fun refresh() {
        _isLoading.value = true
        _error.value = null
        when (val res = client.rpcObject("get_teams_snapshot")) {
            is SupabaseResult.Success -> {
                val root = res.data ?: JSONObject()
                _currentTeamId.value = root.optString("current_team_id", "")
                    .takeIf { it.isNotBlank() && it != "null" }
                _teams.value = parseTeams(root.optJSONArray("teams") ?: JSONArray())
                _invitations.value = parseInvitations(root.optJSONArray("invitations") ?: JSONArray())
                _joinRequests.value = parseJoinRequests(root.optJSONArray("join_requests") ?: JSONArray())
            }
            is SupabaseResult.Failure -> _error.value = res.message
        }
        _isLoading.value = false
    }

    override suspend fun refreshUserDirectory(query: String) {
        val params = JSONObject().put("p_query", query.trim())
        when (val res = client.rpcArray("search_public_players", params)) {
            is SupabaseResult.Success -> {
                _userDirectory.value = buildList {
                    for (i in 0 until res.data.length()) {
                        val obj = res.data.optJSONObject(i) ?: continue
                        add(
                            TeamUserDirectoryEntry(
                                username = obj.optString("username", ""),
                                displayName = obj.optString("display_name", ""),
                                ign = obj.optString("ign", ""),
                                uid = obj.optString("uid", ""),
                                currentTeamId = obj.optString("current_team_id", "")
                                    .takeIf { it.isNotBlank() && it != "null" }
                            )
                        )
                    }
                }
            }
            is SupabaseResult.Failure -> {
                // Keep previous directory or empty without fabricating players
            }
        }
    }

    override fun findById(teamId: String): ManagedTeam? = _teams.value.find { it.id == teamId }

    override suspend fun findByCode(rawCode: String): ManagedTeam? {
        val normalized = TeamValidation.formatShortCode(rawCode)
        val params = JSONObject().put("p_code", normalized)
        return when (val res = client.rpcObject("find_team_by_code", params)) {
            is SupabaseResult.Success -> res.data?.let { parseTeam(it) }
            is SupabaseResult.Failure -> null
        }
    }

    override fun validateTeamCode(rawCode: String): String? = TeamValidation.validateTeamCode(rawCode)

    override fun validateTeamName(name: String, excludeTeamId: String?): String? {
        val existingLower = _teams.value
            .filter { it.id != excludeTeamId }
            .map { it.name.trim().lowercase(Locale.getDefault()) }
            .toSet()
        return TeamValidation.validateTeamName(name, existingLower)
    }

    override suspend fun createTeam(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult {
        val params = JSONObject()
            .put("p_name", name.trim())
            .put("p_description", description.trim())
            .put("p_logo_url", logoUri ?: JSONObject.NULL)
            .put("p_visibility", visibility.name.lowercase(Locale.US))
            .put("p_requires_approval", requiresApproval)
        return executeTeamRpc("create_team", params)
    }

    override suspend fun joinOrRequestTeam(teamId: String): TeamOperationResult =
        executeTeamRpc("join_or_request_team", JSONObject().put("p_team_id", teamId))

    override suspend fun inviteMember(teamId: String, username: String): TeamOperationResult =
        executeTeamRpc(
            "invite_team_member",
            JSONObject()
                .put("p_team_id", teamId)
                .put("p_username", username.trim().removePrefix("@"))
        )

    override suspend fun respondToInvitation(invitationId: String, accept: Boolean): TeamOperationResult =
        executeTeamRpc(
            "respond_team_invitation",
            JSONObject()
                .put("p_invitation_id", invitationId)
                .put("p_accept", accept)
        )

    override suspend fun respondToJoinRequest(requestId: String, accept: Boolean): TeamOperationResult =
        executeTeamRpc(
            "respond_team_join_request",
            JSONObject()
                .put("p_request_id", requestId)
                .put("p_accept", accept)
        )

    override suspend fun removeMember(teamId: String, targetUsername: String): TeamOperationResult =
        executeTeamRpc(
            "remove_team_member",
            JSONObject()
                .put("p_team_id", teamId)
                .put("p_username", targetUsername.trim())
        )

    override suspend fun transferLeadership(teamId: String, newLeaderUsername: String): TeamOperationResult =
        executeTeamRpc(
            "transfer_team_leadership",
            JSONObject()
                .put("p_team_id", teamId)
                .put("p_new_leader_username", newLeaderUsername.trim())
        )

    override suspend fun leaveTeam(teamId: String): TeamOperationResult =
        executeTeamRpc("leave_team", JSONObject().put("p_team_id", teamId))

    override suspend fun disbandTeam(teamId: String): TeamOperationResult =
        executeTeamRpc("disband_team", JSONObject().put("p_team_id", teamId))

    override suspend fun updateTeamInfo(
        teamId: String,
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult {
        val params = JSONObject()
            .put("p_team_id", teamId)
            .put("p_name", name.trim())
            .put("p_description", description.trim())
            .put("p_logo_url", logoUri ?: JSONObject.NULL)
            .put("p_visibility", visibility.name.lowercase(Locale.US))
            .put("p_requires_approval", requiresApproval)
        return executeTeamRpc("update_team_info", params)
    }

    suspend fun uploadTeamLogo(
        userId: String,
        bytes: ByteArray,
        mimeType: String
    ): SupabaseResult<String> {
        val ext = when (mimeType.lowercase(Locale.US)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val path = "${userId.trim()}/logo-${System.currentTimeMillis()}.$ext"
        return client.uploadStorageObject(
            bucket = "team-logos",
            objectPath = path,
            bytes = bytes,
            contentType = mimeType
        )
    }

    override fun clear() {
        _teams.value = emptyList()
        _currentTeamId.value = null
        _invitations.value = emptyList()
        _joinRequests.value = emptyList()
        _userDirectory.value = emptyList()
        _error.value = null
        _isLoading.value = false
    }

    private suspend fun executeTeamRpc(name: String, params: JSONObject): TeamOperationResult {
        return when (val res = client.rpcObject(name, params)) {
            is SupabaseResult.Success -> {
                val obj = res.data ?: JSONObject()
                val msg = obj.optString("message", "Done.")
                val teamId = obj.optString("team_id", "").takeIf { it.isNotBlank() && it != "null" }
                refresh()
                notificationRepo.refresh()
                TeamOperationResult.Success(msg, teamId)
            }
            is SupabaseResult.Failure -> TeamOperationResult.Failure(res.message)
        }
    }

    private fun parseTeams(arr: JSONArray): List<ManagedTeam> = buildList {
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { parseTeam(it) }?.let { add(it) }
        }
    }

    private fun parseTeam(obj: JSONObject): ManagedTeam? {
        val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: return null
        val membersArr = obj.optJSONArray("members") ?: JSONArray()
        val members = buildList {
            for (i in 0 until membersArr.length()) {
                val m = membersArr.optJSONObject(i) ?: continue
                add(
                    ManagedTeamMember(
                        username = m.optString("username", "player"),
                        displayName = m.optString("display_name", m.optString("ign", "Player")),
                        ign = m.optString("ign", "Player"),
                        uid = m.optString("uid", ""),
                        role = if (m.optString("role", "member").equals("leader", true)) TeamRole.LEADER else TeamRole.MEMBER,
                        joinedAt = SupabaseDateFormatter.formatDate(m.optString("joined_at", null)),
                        isCurrentUser = m.optBoolean("is_current_user", false)
                    )
                )
            }
        }
        return ManagedTeam(
            id = id,
            name = obj.optString("name", "Team"),
            code = obj.optString("code", ""),
            description = obj.optString("description", ""),
            logoUri = obj.optString("logo_url", "").takeIf { it.isNotBlank() && it != "null" },
            visibility = if (obj.optString("visibility", "public").equals("private", true)) {
                TeamVisibility.PRIVATE
            } else TeamVisibility.PUBLIC,
            requiresApproval = obj.optBoolean("requires_approval", false),
            leaderUsername = obj.optString("leader_username", "leader"),
            members = members,
            createdAt = SupabaseDateFormatter.formatDate(obj.optString("created_at", null))
        )
    }

    private fun parseInvitations(arr: JSONArray): List<TeamInvitation> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val status = when (obj.optString("status", "pending").lowercase(Locale.US)) {
                "accepted" -> InvitationStatus.ACCEPTED
                "declined" -> InvitationStatus.DECLINED
                "cancelled" -> InvitationStatus.CANCELLED
                else -> InvitationStatus.PENDING
            }
            add(
                TeamInvitation(
                    id = obj.optString("id"),
                    teamId = obj.optString("team_id"),
                    teamName = obj.optString("team_name", "Team"),
                    teamLogoUri = obj.optString("team_logo_url", "").takeIf { it.isNotBlank() && it != "null" },
                    teamLeaderUsername = obj.optString("team_leader_username", "leader"),
                    memberCount = obj.optInt("member_count", 1),
                    maxMembers = MAX_TEAM_MEMBERS,
                    inviteeUsername = obj.optString("invitee_username", ""),
                    status = status,
                    createdAt = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null), "Just now")
                )
            )
        }
    }

    private fun parseJoinRequests(arr: JSONArray): List<TeamJoinRequest> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val status = when (obj.optString("status", "pending").lowercase(Locale.US)) {
                "accepted" -> JoinRequestStatus.ACCEPTED
                "rejected" -> JoinRequestStatus.REJECTED
                "cancelled" -> JoinRequestStatus.CANCELLED
                else -> JoinRequestStatus.PENDING
            }
            add(
                TeamJoinRequest(
                    id = obj.optString("id"),
                    teamId = obj.optString("team_id"),
                    applicantUsername = obj.optString("applicant_username", "player"),
                    applicantDisplayName = obj.optString("applicant_display_name", "Player"),
                    applicantIgn = obj.optString("applicant_ign", "Player"),
                    applicantUid = obj.optString("applicant_uid", ""),
                    status = status,
                    createdAt = SupabaseDateFormatter.formatDateTime(obj.optString("created_at", null), "Just now")
                )
            )
        }
    }
}
