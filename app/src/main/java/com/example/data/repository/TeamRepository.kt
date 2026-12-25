package com.example.data.repository

import com.example.data.model.ManagedTeam
import com.example.data.model.TeamInvitation
import com.example.data.model.TeamJoinRequest
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamUserDirectoryEntry
import com.example.data.model.TeamVisibility
import kotlinx.coroutines.flow.StateFlow

interface TeamRepository {
    val teams: StateFlow<List<ManagedTeam>>
    val currentTeamId: StateFlow<String?>
    val invitations: StateFlow<List<TeamInvitation>>
    val joinRequests: StateFlow<List<TeamJoinRequest>>
    val userDirectory: StateFlow<List<TeamUserDirectoryEntry>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>

    suspend fun refresh()
    suspend fun refreshUserDirectory(query: String = "")
    fun findById(teamId: String): ManagedTeam?
    suspend fun findByCode(rawCode: String): ManagedTeam?
    fun validateTeamCode(rawCode: String): String?
    fun validateTeamName(name: String, excludeTeamId: String? = null): String?

    suspend fun createTeam(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult

    suspend fun joinOrRequestTeam(teamId: String): TeamOperationResult
    suspend fun inviteMember(teamId: String, username: String): TeamOperationResult
    suspend fun respondToInvitation(invitationId: String, accept: Boolean): TeamOperationResult
    suspend fun respondToJoinRequest(requestId: String, accept: Boolean): TeamOperationResult
    suspend fun removeMember(teamId: String, targetUsername: String): TeamOperationResult
    suspend fun transferLeadership(teamId: String, newLeaderUsername: String): TeamOperationResult
    suspend fun leaveTeam(teamId: String): TeamOperationResult
    suspend fun disbandTeam(teamId: String): TeamOperationResult
    suspend fun updateTeamInfo(
        teamId: String,
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult

    fun clear()
}
