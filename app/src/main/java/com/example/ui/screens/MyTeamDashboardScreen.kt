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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.ManagedTeamMember
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamRole
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MemberInitialAvatar
import com.example.ui.components.MicroTagBadge
import com.example.ui.components.TeamCodePill
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamMemberCountPill
import com.example.ui.components.TeamRoleBadge
import com.example.ui.components.TeamVisibilityPill
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * My Team Dashboard matching the web blueprint reference:
 * beveled squad header card, pending join requests grouped card (leader),
 * grouped roster list (`60.dp` rows), and leader/member action footer.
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
                            containerColor = HyperTheme.colors.cardSurface,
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
                        // Beveled Team Header Card
                        item {
                            ChamferedFrameSurface {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        TeamLogoAvatar(
                                            logoUri = team.logoUri,
                                            teamName = team.name,
                                            size = 64.dp,
                                            highlightBorder = true
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = team.name,
                                                style = MaterialTheme.typography.headlineSmall.copy(
                                                    fontWeight = FontWeight.Black,
                                                    fontStyle = FontStyle.Italic
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Leader @${team.leaderUsername} • Est. ${team.createdAt}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = HyperTheme.colors.mutedText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                TeamVisibilityPill(team.visibility)
                                                TeamMemberCountPill(team.memberCount, MAX_TEAM_MEMBERS)
                                                TeamRoleBadge(if (isLeader) TeamRole.LEADER else TeamRole.MEMBER)
                                            }
                                        }
                                    }

                                    if (team.description.isNotBlank()) {
                                        Text(
                                            text = team.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                    }

                                    TeamCodePill(
                                        code = team.code,
                                        onCopied = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                    )

                                    if (isLeader) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            HyperPrimaryButton(
                                                text = "Invite",
                                                leadingIcon = Icons.Filled.PersonAdd,
                                                enabled = !team.isFull,
                                                height = 48.dp,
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
                                                height = 48.dp,
                                                onClick = { showRequestsSheet = true },
                                                modifier = Modifier.weight(1f),
                                                testTag = "dashboard_requests_button"
                                            )
                                        }
                                    } else {
                                        HyperSecondaryButton(
                                            text = "Team Settings",
                                            leadingIcon = Icons.Filled.Settings,
                                            height = 48.dp,
                                            onClick = onOpenSettings,
                                            modifier = Modifier.fillMaxWidth(),
                                            testTag = "dashboard_member_settings_button"
                                        )
                                    }
                                }
                            }
                        }

                        // Pending Join Requests quick banner for leader
                        if (isLeader && pendingRequests.isNotEmpty()) {
                            item {
                                HyperGroupedCard(
                                    headerTitle = "Pending Join Requests",
                                    headerTrailing = {
                                        MicroTagBadge(
                                            text = "${pendingRequests.size} NEW",
                                            inverted = true
                                        )
                                    }
                                ) {
                                    pendingRequests.take(2).forEachIndexed { idx, req ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            MemberInitialAvatar(req.applicantDisplayName, isLeader = false, size = 36.dp)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = req.applicantIgn,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "@${req.applicantUsername} • UID ${req.applicantUid}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = HyperTheme.colors.mutedText,
                                                    maxLines = 1
                                                )
                                            }
                                            HyperSecondaryButton(
                                                text = "Review",
                                                height = 40.dp,
                                                onClick = { showRequestsSheet = true }
                                            )
                                        }
                                        if (idx < pendingRequests.take(2).lastIndex) {
                                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                        }
                                    }
                                }
                            }
                        }

                        // Team Roster Grouped Card
                        item {
                            HyperGroupedCard(
                                headerTitle = "Team Roster",
                                headerIcon = Icons.Filled.Groups,
                                headerTrailing = {
                                    TeamMemberCountPill(team.memberCount, MAX_TEAM_MEMBERS)
                                }
                            ) {
                                sortedMembers.forEachIndexed { idx, member ->
                                    val isSelf = member.username.equals(state.profile.username, true)
                                    var menuExpanded by remember(member.username) { mutableStateOf(false) }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(60.dp)
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MemberInitialAvatar(
                                            label = member.displayName,
                                            isLeader = member.role == TeamRole.LEADER,
                                            size = 38.dp
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = member.ign,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (member.role == TeamRole.LEADER) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Shield,
                                                        contentDescription = "Team leader",
                                                        tint = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                                if (isSelf) {
                                                    MicroTagBadge(text = "YOU", inverted = true)
                                                }
                                            }
                                            Text(
                                                text = "@${member.username} • UID ${member.uid}",
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = HyperTheme.colors.mutedText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        TeamRoleBadge(member.role)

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
                                                    containerColor = HyperTheme.colors.cardSurface
                                                ) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = "Make Team Leader",
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = MaterialTheme.colorScheme.onSurface
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Filled.Star,
                                                                contentDescription = null,
                                                                tint = HyperTheme.colors.supportingText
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
                                                                color = HyperTheme.colors.supportingText
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Filled.PersonRemove,
                                                                contentDescription = null,
                                                                tint = HyperTheme.colors.supportingText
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
                                        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                    }
                                }

                                if (team.availableSlots > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(HyperTheme.colors.deepSurface.copy(alpha = 0.7f))
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = "${team.availableSlots} open slot${if (team.availableSlots == 1) "" else "s"} remaining.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                    }
                                }
                            }
                        }

                        // Leave Team / Leader Rule Footer
                        item {
                            if (isLeader) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = HyperTheme.colors.cardSurface,
                                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (team.memberCount > 1) {
                                            "As Team Leader, transfer leadership to another member before leaving, or manage squad dissolution in Team Settings."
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
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("dashboard_leave_team_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Logout,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "LEAVE TEAM",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black)
                                    )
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
