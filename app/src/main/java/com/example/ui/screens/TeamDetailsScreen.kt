package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.ManagedTeam
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamRole
import com.example.data.model.TeamVisibility
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MemberInitialAvatar
import com.example.ui.components.TeamCodePill
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamMemberCountPill
import com.example.ui.components.TeamRoleBadge
import com.example.ui.components.TeamVisibilityPill
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Team Details / Preview screen before joining or requesting entry.
 */
@Composable
fun TeamDetailsScreen(
    team: ManagedTeam?,
    state: HyperUiState,
    hasPendingRequest: Boolean,
    onJoinOrRequestTeam: suspend (String) -> TeamOperationResult,
    onAcceptInvitation: suspend (String) -> TeamOperationResult,
    onOpenMyTeam: () -> Unit,
    onBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showConfirmJoin by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = "Team Details",
                showBack = true,
                onBackClick = onBack
            )

            if (team == null) {
                HyperEmptyState(
                    icon = Icons.Filled.Groups,
                    title = "Team Not Found",
                    description = "This team may have been disbanded or is no longer available.",
                    actionLabel = "Go Back",
                    onActionClick = onBack
                )
            } else {
                val username = state.profile.username
                val isMember = team.hasMember(username)
                val pendingInvite = state.receivedPendingInvitations.find { it.teamId == team.id }
                val canViewRosterAndCode = team.visibility == TeamVisibility.PUBLIC || isMember || pendingInvite != null
                val leaderMember = team.members.find { it.role == TeamRole.LEADER }
                    ?: team.members.firstOrNull { it.username.equals(team.leaderUsername, true) }
                val sortedMembers = remember(team.members) {
                    team.members.sortedWith(compareBy<com.example.data.model.ManagedTeamMember> { it.role != TeamRole.LEADER }.thenBy { it.username.lowercase() })
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Hero Summary Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TeamLogoAvatar(
                                        logoUri = team.logoUri,
                                        teamName = team.name,
                                        size = 80.dp,
                                        highlightBorder = true
                                    )
                                    Text(
                                        text = team.name,
                                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )
                                    if (team.description.isNotBlank()) {
                                        Text(
                                            text = team.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = HyperTheme.colors.mutedText,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TeamVisibilityPill(team.visibility)
                                        TeamMemberCountPill(team.memberCount)
                                        HyperBadge(
                                            text = if (team.requiresApproval) "APPROVAL" else "OPEN",
                                            backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = if (team.requiresApproval) HyperTheme.colors.coralTint else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (canViewRosterAndCode) {
                                        TeamCodePill(
                                            code = team.code,
                                            onCopied = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                        )
                                    } else {
                                        Text(
                                            text = "Team Code visible to members & invited players.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                    }
                                }
                            }
                        }

                        // Leader Info Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Team Leader",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MemberInitialAvatar(
                                            label = leaderMember?.displayName ?: team.leaderUsername,
                                            isLeader = true,
                                            size = 42.dp
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "@${team.leaderUsername}",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (leaderMember != null) {
                                                    "${leaderMember.ign} • Created ${team.createdAt}"
                                                } else {
                                                    "Created ${team.createdAt}"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = HyperTheme.colors.mutedText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        TeamRoleBadge(TeamRole.LEADER)
                                    }
                                }
                            }
                        }

                        // Roster Preview Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Current Roster",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        TeamMemberCountPill(team.memberCount, MAX_TEAM_MEMBERS)
                                    }

                                    if (!canViewRosterAndCode) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Lock,
                                                contentDescription = null,
                                                tint = HyperTheme.colors.mutedText
                                            )
                                            Text(
                                                text = "This is a private team with ${team.memberCount}/$MAX_TEAM_MEMBERS players. Roster details unlock once you join or receive an invite.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = HyperTheme.colors.mutedText
                                            )
                                        }
                                    } else {
                                        sortedMembers.forEachIndexed { idx, member ->
                                            val isSelf = member.username.equals(username, true)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                MemberInitialAvatar(
                                                    label = member.displayName,
                                                    isLeader = member.role == TeamRole.LEADER,
                                                    size = 38.dp
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = "@${member.username}",
                                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (isSelf) {
                                                            HyperBadge(
                                                                text = "YOU",
                                                                backgroundColor = CrimsonRed.copy(alpha = 0.16f),
                                                                contentColor = CrimsonRed
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = member.ign,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = HyperTheme.colors.mutedText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                TeamRoleBadge(member.role)
                                            }
                                            if (idx < sortedMembers.lastIndex) {
                                                HorizontalDivider(
                                                    thickness = 0.5.dp,
                                                    color = HyperTheme.colors.subtleDivider
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Action Footer
                        item {
                            when {
                                isMember -> {
                                    HyperPrimaryButton(
                                        text = "Open My Team",
                                        onClick = onOpenMyTeam,
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "team_details_open_my_team_button"
                                    )
                                }
                                state.currentTeam != null -> {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        HyperPrimaryButton(
                                            text = "Already in a Team",
                                            enabled = false,
                                            onClick = {},
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text(
                                            text = "Leave ${state.currentTeam!!.name} before joining another team.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                pendingInvite != null -> {
                                    HyperPrimaryButton(
                                        text = "Accept Invitation & Join",
                                        enabled = !team.isFull,
                                        onClick = { showConfirmJoin = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "team_details_accept_invite_button"
                                    )
                                }
                                hasPendingRequest -> {
                                    HyperPrimaryButton(
                                        text = "Join Request Pending",
                                        enabled = false,
                                        onClick = {},
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "team_details_request_pending_button"
                                    )
                                }
                                team.isFull -> {
                                    HyperPrimaryButton(
                                        text = "Team Full ($MAX_TEAM_MEMBERS/$MAX_TEAM_MEMBERS)",
                                        enabled = false,
                                        onClick = {},
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "team_details_full_button"
                                    )
                                }
                                else -> {
                                    HyperPrimaryButton(
                                        text = if (team.requiresApproval) "Request to Join" else "Join Team",
                                        onClick = { showConfirmJoin = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "team_details_join_button"
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                if (showConfirmJoin) {
                    val isInviteAccept = pendingInvite != null
                    HyperConfirmDialog(
                        title = when {
                            isInviteAccept -> "Accept Invitation?"
                            team.requiresApproval -> "Request to Join ${team.name}?"
                            else -> "Join ${team.name}?"
                        },
                        message = when {
                            isInviteAccept -> "You will join ${team.name} immediately as a team member."
                            team.requiresApproval -> "A join request will be sent to leader @${team.leaderUsername} for approval."
                            else -> "You will join ${team.name} immediately using one of the ${team.availableSlots} open slots."
                        },
                        confirmText = when {
                            isInviteAccept -> "Accept & Join"
                            team.requiresApproval -> "Send Request"
                            else -> "Join Team"
                        },
                        onConfirm = {
                            showConfirmJoin = false
                            scope.launch {
                                val res = if (isInviteAccept) {
                                    onAcceptInvitation(pendingInvite!!.id)
                                } else {
                                    onJoinOrRequestTeam(team.id)
                                }
                                when (res) {
                                    is TeamOperationResult.Success -> {
                                        if (isInviteAccept || !team.requiresApproval) {
                                            onOpenMyTeam()
                                        } else {
                                            snackbarHostState.showSnackbar(res.message)
                                        }
                                    }
                                    is TeamOperationResult.Failure -> {
                                        snackbarHostState.showSnackbar(res.reason)
                                    }
                                }
                            }
                        },
                        onDismiss = { showConfirmJoin = false }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }
}
