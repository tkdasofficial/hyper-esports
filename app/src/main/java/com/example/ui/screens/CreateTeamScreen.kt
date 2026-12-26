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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonAdd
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.ManagedTeam
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamVisibility
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperSwitch
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.TeamCodePill
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamLogoPickerSection
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Create Team screen matching the web blueprint reference:
 * grouped `New Squad Details` form with Photo Picker, visibility chips, HyperSwitch approval toggle,
 * and beveled confirmation card.
 */
@Composable
fun CreateTeamScreen(
    state: HyperUiState,
    validateTeamName: (String) -> String?,
    onCreateTeam: suspend (
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ) -> TeamOperationResult,
    findTeamById: (String) -> ManagedTeam?,
    onInviteMember: suspend (String) -> TeamOperationResult,
    onGoToDashboard: () -> Unit,
    onBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var logoUri by remember { mutableStateOf<String?>(null) }
    var logoError by remember { mutableStateOf<String?>(null) }
    var teamName by remember { mutableStateOf("") }
    var nameError by remember { mutableStateOf<String?>(null) }
    var description by remember { mutableStateOf("") }
    var descError by remember { mutableStateOf<String?>(null) }
    var visibility by remember { mutableStateOf(TeamVisibility.PUBLIC) }
    var requiresApproval by remember { mutableStateOf(false) }

    var createdTeam by remember { mutableStateOf<ManagedTeam?>(null) }
    var showInviteSheet by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = if (createdTeam == null) "Create Team" else "Team Created",
                showBack = true,
                onBackClick = {
                    if (createdTeam != null) onGoToDashboard() else onBack()
                }
            )

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val successTeam = createdTeam
                if (successTeam != null) {
                    val liveTeam = state.teams.find { it.id == successTeam.id } ?: successTeam
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp)
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ChamferedFrameSurface {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(32.dp)
                                )
                                TeamLogoAvatar(
                                    logoUri = liveTeam.logoUri,
                                    teamName = liveTeam.name,
                                    size = 76.dp,
                                    highlightBorder = true
                                )
                                Text(
                                    text = liveTeam.name,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "You are now Team Leader (${liveTeam.memberCount}/$MAX_TEAM_MEMBERS members).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText,
                                    textAlign = TextAlign.Center
                                )
                                TeamCodePill(
                                    code = liveTeam.code,
                                    onCopied = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                HyperSecondaryButton(
                                    text = "Invite Members",
                                    leadingIcon = Icons.Filled.PersonAdd,
                                    onClick = { showInviteSheet = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "created_team_invite_button"
                                )
                                HyperPrimaryButton(
                                    text = "Open My Team",
                                    onClick = onGoToDashboard,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "created_team_open_dashboard_button"
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (state.currentTeam != null) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = HyperTheme.colors.elevatedSurface,
                                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "You already belong to ${state.currentTeam!!.name}. Leave or disband it before creating a new team.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.supportingText,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        }

                        item {
                            HyperGroupedCard(
                                headerTitle = "New Squad Details",
                                headerIcon = Icons.Filled.Groups
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TeamLogoPickerSection(
                                            logoUri = logoUri,
                                            teamName = teamName,
                                            errorMessage = logoError,
                                            onLogoSelected = { logoUri = it },
                                            onValidationError = { logoError = it }
                                        )
                                    }

                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)

                                    HyperTextField(
                                        value = teamName,
                                        onValueChange = {
                                            teamName = it.take(24)
                                            nameError = null
                                        },
                                        label = "Team Name",
                                        placeholder = "e.g., Obsidian Kings",
                                        error = nameError,
                                        testTag = "create_team_name_input"
                                    )
                                    HyperTextField(
                                        value = description,
                                        onValueChange = {
                                            description = it.take(120)
                                            descError = null
                                        },
                                        label = "Description (Optional)",
                                        placeholder = "Short intro, playstyle, or schedule",
                                        error = descError,
                                        singleLine = false,
                                        minLines = 2,
                                        testTag = "create_team_desc_input"
                                    )

                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)

                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Team Visibility",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TeamVisibility.entries.forEach { option ->
                                                HyperCapsuleChip(
                                                    label = option.label,
                                                    selected = visibility == option,
                                                    onClick = { visibility = option },
                                                    testTag = "create_team_visibility_${option.name.lowercase()}"
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (visibility == TeamVisibility.PUBLIC) {
                                                "Visible in Browse Teams. Players can find and join or request entry."
                                            } else {
                                                "Hidden from public browsing. Players join only via Team Code or invitation."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                    }

                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)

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
                                                text = "Review requests before adding members",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = HyperTheme.colors.mutedText
                                            )
                                        }
                                        HyperSwitch(
                                            checked = requiresApproval,
                                            onCheckedChange = { requiresApproval = it },
                                            label = "Require Join Approval",
                                            testTag = "create_team_approval_switch"
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            HyperPrimaryButton(
                                text = "Create Team",
                                enabled = state.currentTeam == null,
                                onClick = {
                                    val err = validateTeamName(teamName)
                                    if (err != null) {
                                        nameError = err
                                        return@HyperPrimaryButton
                                    }
                                    scope.launch {
                                        when (
                                            val res = onCreateTeam(
                                                teamName,
                                                description,
                                                logoUri,
                                                visibility,
                                                requiresApproval
                                            )
                                        ) {
                                            is TeamOperationResult.Success -> {
                                                createdTeam = res.teamId?.let { id ->
                                                    findTeamById(id) ?: state.teams.find { it.id == id }
                                                }
                                            }
                                            is TeamOperationResult.Failure -> {
                                                nameError = res.reason
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "submit_create_team_button"
                            )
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

    if (showInviteSheet && state.currentTeam != null) {
        InviteMembersSheet(
            team = state.currentTeam!!,
            directory = state.teamUserDirectory,
            allTeams = state.teams,
            sentInvitations = state.currentTeamSentInvitations,
            onSendInvite = onInviteMember,
            onFeedback = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
            onDismiss = { showInviteSheet = false }
        )
    }
}
