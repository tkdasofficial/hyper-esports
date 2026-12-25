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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ManagedTeam
import com.example.data.model.TeamOperationResult
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamMemberCountPill
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Main Team Page (shown when user has NO team).
 * - Header: Back button + centered "Teams".
 * - Primary actions: Create Team, Join with Team Code, Pending Invitations.
 * - Browse Teams: Public teams searchable by Team Name or Team Code.
 */
@Composable
fun TeamsScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onOpenCreateTeam: () -> Unit,
    onOpenTeamDetails: (String) -> Unit,
    onOpenMyTeamDashboard: () -> Unit,
    validateTeamCode: (String) -> String?,
    findTeamByCode: (String) -> ManagedTeam?,
    hasPendingRequest: (String) -> Boolean,
    onJoinOrRequestTeam: (String) -> TeamOperationResult,
    onRespondInvitation: (String, Boolean) -> TeamOperationResult
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showCodeSheet by remember { mutableStateOf(false) }
    var showInvitesSheet by remember { mutableStateOf(false) }

    val receivedInvites = state.receivedPendingInvitations
    val filteredPublicTeams = remember(state.publicTeams, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) state.publicTeams
        else state.publicTeams.filter {
            it.name.lowercase().contains(q) ||
                it.code.lowercase().contains(q) ||
                it.leaderUsername.lowercase().contains(q)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = "Teams",
                showBack = true,
                onBackClick = onBack
            )

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Primary Actions Row
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    HyperPrimaryButton(
                                        text = "Create Team",
                                        leadingIcon = Icons.Filled.Add,
                                        onClick = onOpenCreateTeam,
                                        modifier = Modifier.weight(1f),
                                        testTag = "teams_create_button"
                                    )
                                    HyperSecondaryButton(
                                        text = "Join by Code",
                                        leadingIcon = Icons.Filled.QrCode2,
                                        onClick = { showCodeSheet = true },
                                        modifier = Modifier.weight(1f),
                                        testTag = "teams_join_code_button"
                                    )
                                }

                                if (receivedInvites.isNotEmpty()) {
                                    HyperCapsuleChip(
                                        label = "${receivedInvites.size} Pending Invitation${if (receivedInvites.size == 1) "" else "s"}",
                                        selected = false,
                                        trailingIcon = Icons.Filled.MailOutline,
                                        onClick = { showInvitesSheet = true },
                                        testTag = "teams_open_invitations_chip"
                                    )
                                }
                            }
                        }

                        // Search bar (by Team Name or Team Code)
                        item {
                            HyperTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = "Search teams",
                                placeholder = "Team name or #XYZ1234",
                                leadingIcon = Icons.Filled.Search,
                                testTag = "teams_search_input"
                            )
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Browse Public Teams",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "${filteredPublicTeams.size} found",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText
                                )
                            }
                        }

                        when {
                            !state.isInitialized -> {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(color = CrimsonRed)
                                    }
                                }
                            }

                            filteredPublicTeams.isEmpty() -> {
                                item {
                                    HyperEmptyState(
                                        icon = Icons.Filled.Groups,
                                        title = "No matching teams",
                                        description = "Try another team name or code, or create your own squad.",
                                        actionLabel = "Create Team",
                                        onActionClick = onOpenCreateTeam
                                    )
                                }
                            }

                            else -> {
                                items(filteredPublicTeams, key = { it.id }) { team ->
                                    val isPending = hasPendingRequest(team.id)
                                    PublicTeamCard(
                                        team = team,
                                        isPendingRequest = isPending,
                                        onClick = { onOpenTeamDetails(team.id) },
                                        onActionClick = {
                                            when (val res = onJoinOrRequestTeam(team.id)) {
                                                is TeamOperationResult.Success -> {
                                                    if (state.currentTeamId != null || !team.requiresApproval) {
                                                        onOpenMyTeamDashboard()
                                                    } else {
                                                        scope.launch {
                                                            snackbarHostState.showSnackbar(res.message)
                                                        }
                                                    }
                                                }
                                                is TeamOperationResult.Failure -> {
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar(res.reason)
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        item { Spacer(modifier = Modifier.height(12.dp)) }
                    }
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

    if (showCodeSheet) {
        JoinByCodeSheet(
            userHasTeam = state.currentTeam != null,
            validateCode = validateTeamCode,
            findByCode = findTeamByCode,
            hasPendingRequest = hasPendingRequest,
            onConfirmJoin = onJoinOrRequestTeam,
            onJoinedSuccess = { msg ->
                showCodeSheet = false
                if (state.currentTeam != null) {
                    onOpenMyTeamDashboard()
                } else {
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDismiss = { showCodeSheet = false }
        )
    }

    if (showInvitesSheet) {
        PendingInvitationsSheet(
            invitations = receivedInvites,
            userHasTeam = state.currentTeam != null,
            onRespond = onRespondInvitation,
            onFeedback = { msg, accepted ->
                showInvitesSheet = false
                if (accepted) {
                    onOpenMyTeamDashboard()
                } else {
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDismiss = { showInvitesSheet = false }
        )
    }
}

@Composable
private fun PublicTeamCard(
    team: ManagedTeam,
    isPendingRequest: Boolean,
    onClick: () -> Unit,
    onActionClick: () -> Unit
) {
    val ctaLabel = when {
        team.isFull -> "Full"
        isPendingRequest -> "Requested"
        team.requiresApproval -> "Request to Join"
        else -> "Join"
    }
    val ctaEnabled = !team.isFull && !isPendingRequest

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("browse_team_card_${team.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TeamLogoAvatar(
                    logoUri = team.logoUri,
                    teamName = team.name,
                    size = 48.dp,
                    highlightBorder = true
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = team.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Leader @${team.leaderUsername}",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TeamMemberCountPill(team.memberCount)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HyperBadge(
                        text = team.code,
                        backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                    if (team.requiresApproval) {
                        HyperBadge(
                            text = "APPROVAL",
                            backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                if (team.requiresApproval && ctaEnabled) {
                    HyperSecondaryButton(
                        text = ctaLabel,
                        height = 38.dp,
                        onClick = onActionClick,
                        testTag = "join_team_btn_${team.id}"
                    )
                } else {
                    HyperPrimaryButton(
                        text = ctaLabel,
                        enabled = ctaEnabled,
                        height = 38.dp,
                        onClick = onActionClick,
                        testTag = "join_team_btn_${team.id}"
                    )
                }
            }
        }
    }
}
