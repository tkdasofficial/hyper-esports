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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.ManagedTeamMember
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamRole
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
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
 * My Team Dashboard screen.
 * Displays team header, copyable Team Code, member count (X/5), leader controls,
 * roster list with leader-only Make Team Leader & Remove Member overflow menu, and Leave Team.
 */
@Composable
fun MyTeamDashboardScreen(
    state: HyperUiState,
    onInviteMember: suspend (String) -> TeamOperationResult,
    onRespondToRequest: suspend (String, Boolean) -> TeamOperationResult,
    onRemoveMember: suspend (String) -> TeamOperationResult,
    onTransferLeadership: suspend (String) -> TeamOperationResult,
    onLeaveTeam: suspend () -> TeamOperationResult,
    onOpenSettings: () -> Unit,
    onBrowseTeams: () -> Unit,
    onBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val team = state.currentTeam
    val isLeader = state.isCurrentTeamLeader
    val pendingRequests = state.currentTeamPendingRequests

    var showInviteSheet by remember { mutableStateOf(false) }
    var showRequestsSheet by remember { mutableStateOf(false) }
    var memberToRemove by remember { mutableStateOf<ManagedTeamMember?>(null) }
    var memberToPromote by remember { mutableStateOf<ManagedTeamMember?>(null) }
    var showLeaveDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = "My Team",
                showBack = true,
                onBackClick = onBack,
                rightContent = {
                    if (team != null) {
                        HyperCircleIconButton(
                            icon = Icons.Filled.Settings,
                            contentDescription = "Team Settings",
                            onClick = onOpenSettings,
                            containerColor = MaterialTheme.colorScheme.surface,
                            iconTint = MaterialTheme.colorScheme.onSurface,
                            testTag = "my_team_settings_button"
                        )
                    }
                }
            )

            if (team == null) {
                HyperEmptyState(
                    icon = Icons.Filled.Groups,
                    title = "No Team Yet",
                    description = "Browse public teams, join with a Team Code, or create your own squad.",
                    actionLabel = "Browse Teams",
                    onActionClick = onBrowseTeams
                )
            } else {
                val sortedMembers = remember(team.members) {
                    team.members.sortedWith(
                        compareBy<ManagedTeamMember> { it.role != TeamRole.LEADER }
                            .thenBy { !it.username.equals(state.profile.username, true) }
                            .thenBy { it.username.lowercase() }
                    )
                }

                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Team Header Card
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
                                        .padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TeamLogoAvatar(
                                        logoUri = team.logoUri,
                                        teamName = team.name,
                                        size = 76.dp,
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
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TeamVisibilityPill(team.visibility)
                                        TeamMemberCountPill(team.memberCount, MAX_TEAM_MEMBERS)
                                        TeamRoleBadge(if (isLeader) TeamRole.LEADER else TeamRole.MEMBER)
                                    }
                                    TeamCodePill(
                                        code = team.code,
                                        onCopied = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                    )
                                    Text(
                                        text = "Leader @${team.leaderUsername} • Est. ${team.createdAt}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.mutedText
                                    )
                                }
                            }
                        }

                        // Quick Actions Row
                        item {
                            if (isLeader) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    HyperPrimaryButton(
                                        text = "Invite",
                                        leadingIcon = Icons.Filled.PersonAdd,
                                        enabled = !team.isFull,
                                        height = 44.dp,
                                        onClick = { showInviteSheet = true },
                                        modifier = Modifier.weight(1f),
                                        testTag = "dashboard_invite_button"
                                    )
                                    HyperSecondaryButton(
                                        text = if (pendingRequests.isNotEmpty()) {
                                            "Requests (${pendingRequests.size})"
                                        } else {
                                            "Requests"
                                        },
                                        height = 44.dp,
                                        onClick = { showRequestsSheet = true },
                                        modifier = Modifier.weight(1f),
                                        testTag = "dashboard_requests_button"
                                    )
                                }
                            } else {
                                HyperSecondaryButton(
                                    text = "Team Settings",
                                    leadingIcon = Icons.Filled.Settings,
                                    height = 44.dp,
                                    onClick = onOpenSettings,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "dashboard_member_settings_button"
                                )
                            }
                        }

                        // Team Members List Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Team Members",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        TeamMemberCountPill(team.memberCount, MAX_TEAM_MEMBERS)
                                    }

                                    sortedMembers.forEachIndexed { idx, member ->
                                        val isSelf = member.username.equals(state.profile.username, true)
                                        var menuExpanded by remember(member.username) { mutableStateOf(false) }

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            MemberInitialAvatar(
                                                label = member.displayName,
                                                isLeader = member.role == TeamRole.LEADER,
                                                size = 40.dp
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "@${member.username}",
                                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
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
                                                    text = "${member.ign} • UID ${member.uid}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = HyperTheme.colors.mutedText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            TeamRoleBadge(member.role)

                                            // Leader-only member actions overflow menu
                                            if (isLeader && !isSelf) {
                                                Box {
                                                    IconButton(
                                                        onClick = { menuExpanded = true },
                                                        modifier = Modifier.testTag("member_menu_${member.username}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.MoreVert,
                                                            contentDescription = "Manage @${member.username}",
                                                            tint = HyperTheme.colors.mutedText
                                                        )
                                                    }
                                                    DropdownMenu(
                                                        expanded = menuExpanded,
                                                        onDismissRequest = { menuExpanded = false },
                                                        containerColor = MaterialTheme.colorScheme.surface
                                                    ) {
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    text = "Make Team Leader",
                                                                    style = MaterialTheme.typography.bodyMedium
                                                                )
                                                            },
                                                            leadingIcon = {
                                                                Icon(
                                                                    imageVector = Icons.Filled.Star,
                                                                    contentDescription = null,
                                                                    tint = HyperTheme.colors.coralTint
                                                                )
                                                            },
                                                            onClick = {
                                                                menuExpanded = false
                                                                memberToPromote = member
                                                            },
                                                            modifier = Modifier.testTag("make_leader_${member.username}")
                                                        )
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    text = "Remove Member",
                                                                    style = MaterialTheme.typography.bodyMedium,
                                                                    color = CrimsonRed
                                                                )
                                                            },
                                                            leadingIcon = {
                                                                Icon(
                                                                    imageVector = Icons.Filled.PersonRemove,
                                                                    contentDescription = null,
                                                                    tint = CrimsonRed
                                                                )
                                                            },
                                                            onClick = {
                                                                menuExpanded = false
                                                                memberToRemove = member
                                                            },
                                                            modifier = Modifier.testTag("remove_member_${member.username}")
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (idx < sortedMembers.lastIndex) {
                                            HorizontalDivider(
                                                thickness = 0.5.dp,
                                                color = HyperTheme.colors.subtleDivider
                                            )
                                        }
                                    }

                                    if (team.availableSlots > 0) {
                                        Text(
                                            text = "${team.availableSlots} open slot${if (team.availableSlots == 1) "" else "s"} remaining.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Leave Team / Leader Rule Footer
                        item {
                            if (isLeader) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (team.memberCount > 1) {
                                            "As Team Leader, transfer leadership to another member before leaving, or manage team dissolution in Team Settings."
                                        } else {
                                            "You are the sole member and Leader. Use Team Settings to disband the team if you wish to leave."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.mutedText,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { showLeaveDialog = true },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, CrimsonRed.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonRed),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("dashboard_leave_team_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Logout,
                                        contentDescription = null
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Leave Team", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                // Leader Sheets
                if (showInviteSheet && isLeader) {
                    InviteMembersSheet(
                        team = team,
                        directory = state.teamUserDirectory,
                        allTeams = state.teams,
                        sentInvitations = state.currentTeamSentInvitations,
                        onSendInvite = onInviteMember,
                        onFeedback = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        onDismiss = { showInviteSheet = false }
                    )
                }
                if (showRequestsSheet && isLeader) {
                    JoinRequestsSheet(
                        team = team,
                        requests = pendingRequests,
                        onRespond = onRespondToRequest,
                        onFeedback = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        onDismiss = { showRequestsSheet = false }
                    )
                }

                // Confirmation Dialogs
                memberToPromote?.let { target ->
                    HyperConfirmDialog(
                        title = "Transfer Leadership?",
                        message = "Are you sure you want to make @${target.username} the Team Leader? You will become a regular team member.",
                        confirmText = "Transfer",
                        onConfirm = {
                            memberToPromote = null
                            scope.launch {
                                val res = onTransferLeadership(target.username)
                                val msg = when (res) {
                                    is TeamOperationResult.Success -> res.message
                                    is TeamOperationResult.Failure -> res.reason
                                }
                                snackbarHostState.showSnackbar(msg)
                            }
                        },
                        onDismiss = { memberToPromote = null }
                    )
                }

                memberToRemove?.let { target ->
                    HyperConfirmDialog(
                        title = "Remove Member?",
                        message = "Remove @${target.username} from ${team.name}? This will free up a slot immediately.",
                        confirmText = "Remove",
                        onConfirm = {
                            memberToRemove = null
                            scope.launch {
                                val res = onRemoveMember(target.username)
                                val msg = when (res) {
                                    is TeamOperationResult.Success -> res.message
                                    is TeamOperationResult.Failure -> res.reason
                                }
                                snackbarHostState.showSnackbar(msg)
                            }
                        },
                        onDismiss = { memberToRemove = null }
                    )
                }

                if (showLeaveDialog) {
                    HyperConfirmDialog(
                        title = "Leave ${team.name}?",
                        message = "You will lose access to this team's roster and private team code until invited again.",
                        confirmText = "Leave Team",
                        onConfirm = {
                            showLeaveDialog = false
                            scope.launch {
                                when (val res = onLeaveTeam()) {
                                    is TeamOperationResult.Success -> onBrowseTeams()
                                    is TeamOperationResult.Failure -> snackbarHostState.showSnackbar(res.reason)
                                }
                            }
                        },
                        onDismiss = { showLeaveDialog = false }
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
