package com.example.data.model

const val MAX_TEAM_MEMBERS = 5
const val MAX_TEAM_LOGO_BYTES = 5L * 1024L * 1024L

enum class TeamVisibility(val label: String) {
    PUBLIC("Public"),
    PRIVATE("Private")
}

enum class TeamRole(val label: String) {
    LEADER("Leader"),
    MEMBER("Member")
}

enum class InvitationStatus(val label: String) {
    PENDING("Pending"),
    ACCEPTED("Accepted"),
    DECLINED("Declined"),
    CANCELLED("Cancelled")
}

enum class JoinRequestStatus(val label: String) {
    PENDING("Pending"),
    ACCEPTED("Accepted"),
    REJECTED("Rejected"),
    CANCELLED("Cancelled")
}

data class ManagedTeamMember(
    val username: String,
    val displayName: String,
    val ign: String,
    val uid: String,
    val role: TeamRole,
    val joinedAt: String,
    val isCurrentUser: Boolean = false
)

data class ManagedTeam(
    val id: String,
    val name: String,
    val code: String,
    val description: String = "",
    val logoUri: String? = null,
    val visibility: TeamVisibility = TeamVisibility.PUBLIC,
    val requiresApproval: Boolean = false,
    val leaderUsername: String,
    val members: List<ManagedTeamMember>,
    val createdAt: String
) {
    val memberCount: Int get() = members.size
    val availableSlots: Int get() = (MAX_TEAM_MEMBERS - members.size).coerceAtLeast(0)
    val isFull: Boolean get() = members.size >= MAX_TEAM_MEMBERS

    fun isLeader(username: String): Boolean =
        leaderUsername.equals(username, ignoreCase = true)

    fun hasMember(username: String): Boolean =
        members.any { it.username.equals(username, ignoreCase = true) }

    fun toLegacyTeam(): Team = Team(
        id = id,
        name = name,
        tag = code.removePrefix("#").take(3),
        members = members.map {
            TeamMember(
                ign = it.ign,
                uid = it.uid,
                role = it.role.label
            )
        }
    )
}

data class TeamUserDirectoryEntry(
    val username: String,
    val displayName: String,
    val ign: String,
    val uid: String,
    val currentTeamId: String? = null
)

data class TeamInvitation(
    val id: String,
    val teamId: String,
    val teamName: String,
    val teamLogoUri: String? = null,
    val teamLeaderUsername: String,
    val memberCount: Int,
    val maxMembers: Int = MAX_TEAM_MEMBERS,
    val inviteeUsername: String,
    val status: InvitationStatus = InvitationStatus.PENDING,
    val createdAt: String
)

data class TeamJoinRequest(
    val id: String,
    val teamId: String,
    val applicantUsername: String,
    val applicantDisplayName: String,
    val applicantIgn: String,
    val applicantUid: String,
    val status: JoinRequestStatus = JoinRequestStatus.PENDING,
    val createdAt: String
)

sealed interface TeamOperationResult {
    data class Success(val message: String, val teamId: String? = null) : TeamOperationResult
    data class Failure(val reason: String) : TeamOperationResult
}
