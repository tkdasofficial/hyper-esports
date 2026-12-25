package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.ManagedTeamMember
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamVisibility
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MemberInitialAvatar
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamLogoPickerSection
import com.example.ui.components.TeamVisibilityPill
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Team Settings screen.
 * Leaders can edit team info, manage invites/requests, transfer leadership, or disband the team.
 * Regular members see read-only info, can copy team code, view invitations, and leave the team.
 */
@Composable
fun TeamSettingsScreen(
    state: HyperUiState,
    validateTeamName: (String, String?) -> String?,
    onUpdateTeamInfo: suspend (
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ) -> TeamOperationResult,
    onInviteMember: suspend (String) -> TeamOperationResult,
    onRespondToInvitation: suspend (String, Boolean) -> TeamOperationResult,
    onRespondToRequest: suspend (String, Boolean) -> TeamOperationResult,
    onTransferLeadership: suspend (String) -> TeamOperationResult,
    onLeaveTeam: suspend () -> TeamOperationResult,
    onDisbandTeam: suspend () -> TeamOperationResult,
    onLeftOrDisbanded: () -> Unit,
    onBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val team = state.currentTeam
    val isLeader = state.isCurrentTeamLeader

    var showInviteSheet by remember { mutableStateOf(false) }
    var showInvitationsSheet by remember { mutableStateOf(false) }
    var showRequestsSheet by remember { mutableStateOf(false) }
    var showTransferPicker by remember { mutableStateOf(false) }
    var pendingTransferTarget by remember { mutableStateOf<ManagedTeamMember?>(null) }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showDisbandDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = "Team Settings",
                showBack = true,
                onBackClick = onBack
            )

            if (team == null) {
                HyperEmptyState(
                    icon = Icons.Filled.Groups,
                    title = "No Active Team",
                    description = "Join or create a team to configure team settings.",
                    actionLabel = "Go Back",
                    onActionClick = onBack
                )
            } else {
                var draftLogo by remember(team.id, team.logoUri) { mutableStateOf(team.logoUri) }
                var logoError by remember { mutableStateOf<String?>(null) }
                var draftName by remember(team.id, team.name) { mutableStateOf(team.name) }
                var nameError by remember { mutableStateOf<String?>(null) }
                var draftDesc by remember(team.id, team.description) { mutableStateOf(team.description) }
                var draftVisibility by remember(team.id, team.visibility) { mutableStateOf(team.visibility) }
                var draftApproval by remember(team.id, team.requiresApproval) { mutableStateOf(team.requiresApproval) }

                val hasChanges = draftLogo != team.logoUri ||
                    draftName.trim() != team.name ||
                    draftDesc.trim() != team.description ||
                    draftVisibility != team.visibility ||
                    draftApproval != team.requiresApproval

                val transferableMembers = remember(team.members, state.profile.username) {
                    team.members.filter { !it.username.equals(state.profile.username, true) }
                }

                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Section 1: Team Information
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "Team Information",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )

                                    if (isLeader) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            TeamLogoPickerSection(
                                                logoUri = draftLogo,
                                                teamName = draftName,
                                                errorMessage = logoError,
                                                onLogoSelected = { draftLogo = it },
                                                onValidationError = { logoError = it }
                                            )
                                        }

                                        HyperTextField(
                                            value = draftName,
                                            onValueChange = {
                                                draftName = it.take(24)
                                                nameError = null
                                            },
                                            label = "Team Name",
                                            error = nameError,
                                            testTag = "settings_team_name_input"
                                        )

                                        HyperTextField(
                                            value = draftDesc,
                                            onValueChange = { draftDesc = it.take(120) },
                                            label = "Description",
                                            singleLine = false,
                                            minLines = 2,
                                            testTag = "settings_team_desc_input"
                                        )

                                        Text(
                                            text = "Visibility",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TeamVisibility.entries.forEach { option ->
                                                HyperCapsuleChip(
                                                    label = option.label,
                                                    selected = draftVisibility == option,
                                                    onClick = { draftVisibility = option },
                                                    testTag = "settings_visibility_${option.name.lowercase()}"
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Require Join Approval",
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "Approve new requests before entry",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = HyperTheme.colors.mutedText
                                                )
                                            }
                                            Switch(
                                                checked = draftApproval,
                                                onCheckedChange = { draftApproval = it },
                                                colors = SwitchDefaults.colors(
                                                    checkedThumbColor = IceWhite,
                                                    checkedTrackColor = CrimsonRed
                                                )
                                            )
                                        }

                                        HyperPrimaryButton(
                                            text = "Save Changes",
                                            enabled = hasChanges,
                                            onClick = {
                                                val err = validateTeamName(draftName, team.id)
                                                if (err != null) {
                                                    nameError = err
                                                    return@HyperPrimaryButton
                                                }
                                                scope.launch {
                                                    when (
                                                        val res = onUpdateTeamInfo(
                                                            draftName,
                                                            draftDesc,
                                                            draftLogo,
                                                            draftVisibility,
                                                            draftApproval
                                                        )
                                                    ) {
                                                        is TeamOperationResult.Success -> {
                                                            snackbarHostState.showSnackbar(res.message)
                                                        }
                                                        is TeamOperationResult.Failure -> {
                                                            nameError = res.reason
                                                        }
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            testTag = "settings_save_team_button"
                                        )
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            TeamLogoAvatar(team.logoUri, team.name, size = 56.dp, highlightBorder = true)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = team.name,
                                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                if (team.description.isNotBlank()) {
                                                    Text(
                                                        text = team.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = HyperTheme.colors.mutedText
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    TeamVisibilityPill(team.visibility)
                                                    HyperBadge(if (team.requiresApproval) "APPROVAL REQUIRED" else "OPEN JOIN")
                                                }
                                            }
                                        }
                                        Text(
                                            text = "Only Team Leader @${team.leaderUsername} can edit team info.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                    }
                                }
                            }
                        }

                        // Section 2: Team Management
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                                    Text(
                                        text = "Team Management",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                    )

                                    TeamSettingsRow(
                                        icon = Icons.Filled.ContentCopy,
                                        title = "Copy Team Code",
                                        subtitle = team.code,
                                        onClick = {
                                            clipboard.setText(AnnotatedString(team.code))
                                            scope.launch { snackbarHostState.showSnackbar("Team Code copied: ${team.code}") }
                                        },
                                        testTag = "settings_copy_code_row"
                                    )

                                    if (isLeader) {
                                        HorizontalDivider(thickness = 0.5.dp, color = HyperTheme.colors.subtleDivider)
                                        TeamSettingsRow(
                                            icon = Icons.Filled.PersonAdd,
                                            title = "Invite Members",
                                            subtitle = if (team.isFull) "Team is full (5/5)" else "${team.availableSlots} open slot(s)",
                                            onClick = { showInviteSheet = true },
                                            testTag = "settings_invite_members_row"
                                        )

                                        HorizontalDivider(thickness = 0.5.dp, color = HyperTheme.colors.subtleDivider)
                                        TeamSettingsRow(
                                            icon = Icons.Filled.Groups,
                                            title = "Join Requests",
                                            subtitle = "${state.currentTeamPendingRequests.size} pending request(s)",
                                            badgeCount = state.currentTeamPendingRequests.size,
                                            onClick = { showRequestsSheet = true },
                                            testTag = "settings_join_requests_row"
                                        )

                                        if (transferableMembers.isNotEmpty()) {
                                            HorizontalDivider(thickness = 0.5.dp, color = HyperTheme.colors.subtleDivider)
                                            TeamSettingsRow(
                                                icon = Icons.Filled.Star,
                                                title = "Transfer Leadership",
                                                subtitle = "Assign another member as Leader",
                                                onClick = { showTransferPicker = true },
                                                testTag = "settings_transfer_leadership_row"
                                            )
                                        }
                                    }

                                    HorizontalDivider(thickness = 0.5.dp, color = HyperTheme.colors.subtleDivider)
                                    TeamSettingsRow(
                                        icon = Icons.Filled.MailOutline,
                                        title = "Pending Invitations",
                                        subtitle = "${state.receivedPendingInvitations.size} received invite(s)",
                                        badgeCount = state.receivedPendingInvitations.size,
                                        onClick = { showInvitationsSheet = true },
                                        testTag = "settings_pending_invitations_row"
                                    )
                                }
                            }
                        }

                        // Section 3: Destructive / Exit Actions
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, CrimsonRed.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Team Actions",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )

                                    if (isLeader) {
                                        Text(
                                            text = if (team.memberCount > 1) {
                                                "Disbanding removes all members and cancels pending requests and invitations. To leave without disbanding, transfer leadership first."
                                            } else {
                                                "Disbanding permanently dissolves ${team.name} and clears all pending invitations."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                        OutlinedButton(
                                            onClick = { showDisbandDialog = true },
                                            shape = CircleShape,
                                            border = BorderStroke(1.dp, CrimsonRed),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonRed),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("settings_disband_team_button")
                                        ) {
                                            Icon(Icons.Filled.DeleteForever, contentDescription = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Disband Team", style = MaterialTheme.typography.labelLarge)
                                        }
                                    } else {
                                        Text(
                                            text = "Leave ${team.name} immediately. You can join another team afterward.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                        OutlinedButton(
                                            onClick = { showLeaveDialog = true },
                                            shape = CircleShape,
                                            border = BorderStroke(1.dp, CrimsonRed.copy(alpha = 0.7f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonRed),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("settings_leave_team_button")
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Leave Team", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                // Sheets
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
                        requests = state.currentTeamPendingRequests,
                        onRespond = onRespondToRequest,
                        onFeedback = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        onDismiss = { showRequestsSheet = false }
                    )
                }
                if (showInvitationsSheet) {
                    PendingInvitationsSheet(
                        invitations = state.receivedPendingInvitations,
                        userHasTeam = true,
                        onRespond = onRespondToInvitation,
                        onFeedback = { msg, _ -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        onDismiss = { showInvitationsSheet = false }
                    )
                }

                // Transfer Leadership Picker Dialog
                if (showTransferPicker) {
                    AlertDialog(
                        onDismissRequest = { showTransferPicker = false },
                        shape = RoundedCornerShape(22.dp),
                        containerColor = MaterialTheme.colorScheme.surface,
                        title = { Text("Select New Leader", style = MaterialTheme.typography.headlineSmall) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Choose a team member to receive leadership:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText
                                )
                                transferableMembers.forEach { member ->
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) {
                                                showTransferPicker = false
                                                pendingTransferTarget = member
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            MemberInitialAvatar(member.displayName, isLeader = false, size = 34.dp)
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "@${member.username}",
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = member.ign,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = HyperTheme.colors.mutedText
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = HyperTheme.colors.mutedText
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { showTransferPicker = false }, shape = CircleShape) {
                                Text("Cancel", color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    )
                }

                pendingTransferTarget?.let { target ->
                    HyperConfirmDialog(
                        title = "Transfer Leadership?",
                        message = "Make @${target.username} the new Team Leader? You will remain in ${team.name} as a regular member.",
                        confirmText = "Transfer",
                        onConfirm = {
                            pendingTransferTarget = null
                            scope.launch {
                                val res = onTransferLeadership(target.username)
                                val msg = when (res) {
                                    is TeamOperationResult.Success -> res.message
                                    is TeamOperationResult.Failure -> res.reason
                                }
                                snackbarHostState.showSnackbar(msg)
                            }
                        },
                        onDismiss = { pendingTransferTarget = null }
                    )
                }

                if (showLeaveDialog) {
                    HyperConfirmDialog(
                        title = "Leave ${team.name}?",
                        message = "You will no longer be part of ${team.name}.",
                        confirmText = "Leave Team",
                        onConfirm = {
                            showLeaveDialog = false
                            scope.launch {
                                when (val res = onLeaveTeam()) {
                                    is TeamOperationResult.Success -> onLeftOrDisbanded()
                                    is TeamOperationResult.Failure -> snackbarHostState.showSnackbar(res.reason)
                                }
                            }
                        },
                        onDismiss = { showLeaveDialog = false }
                    )
                }

                if (showDisbandDialog) {
                    HyperConfirmDialog(
                        title = "Disband ${team.name}?",
                        message = "This permanently dissolves the team. All members will lose team membership and all pending invitations and join requests will be cancelled.",
                        confirmText = "Disband Team",
                        onConfirm = {
                            showDisbandDialog = false
                            scope.launch {
                                when (val res = onDisbandTeam()) {
                                    is TeamOperationResult.Success -> onLeftOrDisbanded()
                                    is TeamOperationResult.Failure -> snackbarHostState.showSnackbar(res.reason)
                                }
                            }
                        },
                        onDismiss = { showDisbandDialog = false }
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

@Composable
private fun TeamSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeCount: Int = 0,
    onClick: () -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp)
            .let { if (testTag != null) it.testTag(testTag) else it },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = CrimsonRed,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = HyperTheme.colors.mutedText
            )
        }
        if (badgeCount > 0) {
            HyperBadge(
                text = badgeCount.toString(),
                backgroundColor = CrimsonRed,
                contentColor = IceWhite
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = HyperTheme.colors.mutedText,
            modifier = Modifier.size(20.dp)
        )
    }
}
