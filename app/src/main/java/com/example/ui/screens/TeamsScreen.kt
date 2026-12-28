package com.example.ui.screens

import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ManagedTeam
import com.example.data.model.TeamOperationResult
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MicroTagBadge
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamMemberCountPill
import com.example.ui.components.TeamsListSkeleton
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Main Team Page matching the web blueprint reference:
 * - BackTopBar with right white `+ CREATE` pill when user has no active team.
 * - Active team beveled banner (`Open My Team`) OR 2 side-by-side bordered buttons (`JOIN BY CODE` / `INVITATIONS (X)`).
 * - Public team cards with rounded-square monogram/logo, `#CODE`, member count, description, and dual footer CTA.
 */
@Composable
fun TeamsScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onOpenCreateTeam: () -> Unit,
    onOpenTeamDetails: (String) -> Unit,
    onOpenMyTeamDashboard: () -> Unit,
    validateTeamCode: (String) -> String?,
    findTeamByCode: suspend (String) -> ManagedTeam?,
    hasPendingRequest: (String) -> Boolean,
    onJoinOrRequestTeam: suspend (String) -> TeamOperationResult,
    onRespondInvitation: suspend (String, Boolean) -> TeamOperationResult,
    openInvitationsInitially: Boolean = false,
    onInvitationsSheetConsumed: () -> Unit = {}
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showCodeSheet by remember { mutableStateOf(false) }
    var showInvitesSheet by remember { mutableStateOf(false) }

    LaunchedEffect(openInvitationsInitially) {
        if (openInvitationsInitially) {
            showInvitesSheet = true
            onInvitationsSheetConsumed()
        }
    }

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
                onBackClick = onBack,
                rightContent = {
                    if (state.currentTeam == null) {
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clickable(role = Role.Button, onClick = onOpenCreateTeam)
                                .testTag("teams_create_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "CREATE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.6.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            )

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Active team beveled banner OR dual quick action buttons
                    item {
                        val activeTeam = state.currentTeam
                        if (activeTeam != null) {
                            ChamferedFrameSurface(
                                onClick = onOpenMyTeamDashboard,
                                borderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                testTag = "teams_active_banner"
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TeamLogoAvatar(
                                        logoUri = activeTeam.logoUri,
                                        teamName = activeTeam.name,
                                        size = 48.dp,
                                        highlightBorder = true
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            MicroTagBadge(text = "YOUR SQUAD", inverted = true)
                                            Text(
                                                text = activeTeam.code,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = HyperTheme.colors.mutedText
                                            )
                                        }
                                        Text(
                                            text = activeTeam.name,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Black
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Tap to open squad dashboard & roster",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText,
                                            maxLines = 1
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Open my team",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                BlueprintTeamActionButton(
                                    icon = Icons.Filled.QrCode2,
                                    label = "JOIN BY CODE",
                                    onClick = { showCodeSheet = true },
                                    modifier = Modifier.weight(1f),
                                    testTag = "teams_join_code_button"
                                )
                                BlueprintTeamActionButton(
                                    icon = Icons.Filled.MailOutline,
                                    label = if (receivedInvites.isNotEmpty()) {
                                        "INVITES (${receivedInvites.size})"
                                    } else {
                                        "INVITATIONS"
                                    },
                                    highlight = receivedInvites.isNotEmpty(),
                                    onClick = { showInvitesSheet = true },
                                    modifier = Modifier.weight(1f),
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
                            placeholder = "Team name, leader, or #CODE",
                            leadingIcon = Icons.Filled.Search,
                            testTag = "teams_search_input"
                        )
                    }

                    item {
                        HyperSectionLabel(
                            title = "Public Teams",
                            meta = "${filteredPublicTeams.size} found",
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    when {
                        filteredPublicTeams.isEmpty() && (!state.isCoreLoaded || state.isTeamsLoading) -> {
                            item(key = "teams_skeleton") {
                                TeamsListSkeleton(
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                        fadeOutSpec = tween(140)
                                    )
                                )
                            }
                        }

                        filteredPublicTeams.isEmpty() -> {
                            item(key = "teams_empty") {
                                HyperEmptyState(
                                    icon = Icons.Filled.Groups,
                                    title = "No matching teams",
                                    description = "Try another team name or code, or create your own squad.",
                                    actionLabel = if (state.currentTeam == null) "Create Team" else null,
                                    onActionClick = if (state.currentTeam == null) onOpenCreateTeam else null,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                        fadeOutSpec = tween(140)
                                    )
                                )
                            }
                        }

                        else -> {
                            items(filteredPublicTeams, key = { it.id }) { team ->
                                val isPending = hasPendingRequest(team.id)
                                Box(
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                        fadeOutSpec = tween(140)
                                    )
                                ) {
                                    BlueprintPublicTeamCard(
                                    team = team,
                                    isPendingRequest = isPending,
                                    userHasTeam = state.currentTeam != null,
                                    onViewClick = { onOpenTeamDetails(team.id) },
                                    onActionClick = {
                                        scope.launch {
                                            when (val res = onJoinOrRequestTeam(team.id)) {
                                                is TeamOperationResult.Success -> {
                                                    if (!team.requiresApproval) {
                                                        onOpenMyTeamDashboard()
                                                    } else {
                                                        snackbarHostState.showSnackbar(res.message)
                                                    }
                                                }
                                                is TeamOperationResult.Failure -> {
                                                    snackbarHostState.showSnackbar(res.reason)
                                                }
                                            }
                                        }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(12.dp)) }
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
private fun BlueprintTeamActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
    testTag: String? = null
) {
    Surface(
        shape = CircleShape,
        color = if (highlight) MaterialTheme.colorScheme.primary else HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, if (highlight) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider),
        modifier = modifier
            .height(48.dp)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlight) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                ),
                color = if (highlight) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BlueprintPublicTeamCard(
    team: ManagedTeam,
    isPendingRequest: Boolean,
    userHasTeam: Boolean,
    onViewClick: () -> Unit,
    onActionClick: () -> Unit
) {
    val ctaLabel = when {
        team.isFull -> "FULL"
        isPendingRequest -> "REQUESTED"
        userHasTeam -> "VIEW ONLY"
        team.requiresApproval -> "REQUEST JOIN"
        else -> "JOIN SQUAD"
    }
    val ctaEnabled = !team.isFull && !isPendingRequest && !userHasTeam

    Surface(
        shape = RoundedCornerShape(19.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onViewClick)
            .testTag("browse_team_card_${team.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Card top section
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TeamLogoAvatar(
                        logoUri = team.logoUri,
                        teamName = team.name,
                        size = 46.dp,
                        highlightBorder = false
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = team.name,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Black
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = team.code,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = HyperTheme.colors.supportingText
                            )
                            Text("•", style = MaterialTheme.typography.labelSmall, color = HyperTheme.colors.subtleDivider)
                            Text(
                                text = "@${team.leaderUsername}",
                                style = MaterialTheme.typography.labelSmall,
                                color = HyperTheme.colors.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TeamMemberCountPill(team.memberCount)
                }

                if (team.description.isNotBlank()) {
                    Text(
                        text = team.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (team.requiresApproval) {
                    MicroTagBadge(
                        text = "LEADER APPROVAL",
                        inverted = false,
                        textColor = HyperTheme.colors.supportingText,
                        bgColor = HyperTheme.colors.deepSurface
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)

            // Recessed dual-CTA footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HyperTheme.colors.deepSurface.copy(alpha = 0.75f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clickable(role = Role.Button, onClick = onViewClick),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(HyperTheme.colors.elevatedSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "VIEW",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                        .clickable(
                            enabled = ctaEnabled,
                            role = Role.Button,
                            onClick = onActionClick
                        )
                        .testTag("join_team_btn_${team.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(if (ctaEnabled) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ctaLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp
                            ),
                            color = if (ctaEnabled) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.mutedText
                        )
                    }
                }
            }
        }
    }
}
