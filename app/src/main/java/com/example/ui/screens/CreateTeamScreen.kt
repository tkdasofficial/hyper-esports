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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.ManagedTeam
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamVisibility
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.TeamCodePill
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamLogoPickerSection
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Dedicated Create Team screen.
 * Includes gallery logo upload (Photo Picker), name/description validation, visibility & approval settings,
 * and a confirmation step with Copy Team Code, Invite Members, and navigation to My Team Dashboard.
 */
@Composable
fun CreateTeamScreen(
    state: HyperUiState,
    validateTeamName: (String) -> String?,
    onCreateTeam: (
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ) -> TeamOperationResult,
    findTeamById: (String) -> ManagedTeam?,
    onInviteMember: (String) -> TeamOperationResult,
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
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = CrimsonRed,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        TeamLogoAvatar(
                            logoUri = liveTeam.logoUri,
                            teamName = liveTeam.name,
                            size = 80.dp,
                            highlightBorder = true
                        )

                        Text(
                            text = liveTeam.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "You are now the Team Leader (${liveTeam.memberCount}/5 members).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HyperTheme.colors.mutedText,
                            textAlign = TextAlign.Center
                        )

                        TeamCodePill(
                            code = liveTeam.code,
                            onCopied = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                        )

                        Spacer(modifier = Modifier.height(6.dp))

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
                                    shape = RoundedCornerShape(18.dp),
                                    color = CrimsonRed.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, CrimsonRed.copy(alpha = 0.4f))
                                ) {
                                    Text(
                                        text = "You already belong to ${state.currentTeam!!.name}. Leave or disband it before creating a new team.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        }

                        // Logo Picker Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                TeamLogoPickerSection(
                                    logoUri = logoUri,
                                    teamName = teamName,
                                    errorMessage = logoError,
                                    onLogoSelected = { logoUri = it },
                                    onValidationError = { logoError = it },
                                    modifier = Modifier.padding(18.dp)
                                )
                            }
                        }

                        // Details Form Card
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
                                }
                            }
                        }

                        // Visibility & Approval Card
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
                                        text = "Team Visibility",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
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
                                        Switch(
                                            checked = requiresApproval,
                                            onCheckedChange = { requiresApproval = it },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = IceWhite,
                                                checkedTrackColor = CrimsonRed
                                            )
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
                                            } ?: ManagedTeam(
                                                id = res.teamId.orEmpty(),
                                                name = teamName.trim(),
                                                code = "#NEW0000",
                                                description = description.trim(),
                                                logoUri = logoUri,
                                                visibility = visibility,
                                                requiresApproval = requiresApproval,
                                                leaderUsername = state.profile.username,
                                                members = emptyList(),
                                                createdAt = "Today"
                                            )
                                        }
                                        is TeamOperationResult.Failure -> {
                                            nameError = res.reason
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
