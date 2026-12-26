package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.ManagedTeam
import com.example.data.model.TeamInvitation
import com.example.data.model.TeamJoinRequest
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamUserDirectoryEntry
import com.example.data.validation.TeamValidation
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.MemberInitialAvatar
import com.example.ui.components.MicroTagBadge
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.components.TeamMemberCountPill
import com.example.ui.components.TeamVisibilityPill
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.launch

/**
 * Join with Team Code sheet (#XYZ1234) styled to match the Obsidian Monochrome blueprint.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinByCodeSheet(
    userHasTeam: Boolean,
    validateCode: (String) -> String?,
    findByCode: suspend (String) -> ManagedTeam?,
    hasPendingRequest: (String) -> Boolean,
    onConfirmJoin: suspend (String) -> TeamOperationResult,
    onJoinedSuccess: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var codeInput by remember { mutableStateOf("#") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var previewTeam by remember { mutableStateOf<ManagedTeam?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "JOIN BY TEAM CODE",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Enter a squad code such as #APX2048 or private code #PHT9001.",
                style = MaterialTheme.typography.bodySmall,
                color = HyperTheme.colors.mutedText
            )

            HyperTextField(
                value = codeInput,
                onValueChange = { raw ->
                    codeInput = raw.uppercase().take(8)
                    errorMsg = null
                    previewTeam = null
                },
                label = "Team Code",
                placeholder = "#XYZ1234",
                leadingIcon = Icons.Filled.QrCode2,
                error = errorMsg,
                testTag = "join_code_input"
            )

            if (previewTeam == null) {
                HyperPrimaryButton(
                    text = "Find Team",
                    onClick = {
                        if (userHasTeam) {
                            errorMsg = "You already belong to a team."
                            return@HyperPrimaryButton
                        }
                        val formatErr = validateCode(codeInput)
                        if (formatErr != null) {
                            errorMsg = formatErr
                            return@HyperPrimaryButton
                        }
                        scope.launch {
                            val found = findByCode(codeInput)
                            if (found == null) {
                                errorMsg = "No team found matching ${TeamValidation.formatShortCode(codeInput)}."
                            } else {
                                previewTeam = found
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "find_team_by_code_button"
                )
            } else {
                val team = previewTeam!!
                val pendingReq = hasPendingRequest(team.id)
                val statusHint = when {
                    userHasTeam -> "You already belong to a team."
                    team.isFull -> "Team is full ($MAX_TEAM_MEMBERS/$MAX_TEAM_MEMBERS)."
                    pendingReq -> "You already have a pending join request."
                    team.requiresApproval -> "Approval required before joining."
                    else -> "Open slot available — confirm to join."
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HyperTheme.colors.deepSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TeamLogoAvatar(team.logoUri, team.name, size = 46.dp, highlightBorder = true)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = team.name,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Leader @${team.leaderUsername}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText
                                )
                            }
                            TeamMemberCountPill(team.memberCount)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TeamVisibilityPill(team.visibility)
                            MicroTagBadge(text = team.code, bgColor = HyperTheme.colors.elevatedSurface, textColor = MaterialTheme.colorScheme.onSurface)
                        }
                        Text(
                            text = statusHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (team.isFull || pendingReq || userHasTeam) HyperTheme.colors.supportingText else HyperTheme.colors.mutedText
                        )
                    }
                }

                val canAct = !userHasTeam && !team.isFull && !pendingReq
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HyperSecondaryButton(
                        text = "Change",
                        onClick = { previewTeam = null },
                        modifier = Modifier.weight(1f)
                    )
                    HyperPrimaryButton(
                        text = if (team.requiresApproval) "Request Join" else "Confirm Join",
                        enabled = canAct,
                        onClick = {
                            scope.launch {
                                when (val res = onConfirmJoin(team.id)) {
                                    is TeamOperationResult.Success -> onJoinedSuccess(res.message)
                                    is TeamOperationResult.Failure -> errorMsg = res.reason
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "confirm_join_by_code_button"
                    )
                }
            }
        }
    }
}

/**
 * Invite Members bottom sheet (Leader only).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteMembersSheet(
    team: ManagedTeam,
    directory: List<TeamUserDirectoryEntry>,
    allTeams: List<ManagedTeam>,
    sentInvitations: List<TeamInvitation>,
    onSendInvite: suspend (String) -> TeamOperationResult,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }

    val matchingUsers = remember(query, directory, team, allTeams, sentInvitations) {
        val q = query.trim().removePrefix("@").lowercase()
        directory.filter { entry ->
            !team.hasMember(entry.username) &&
                (q.isEmpty() ||
                    entry.username.lowercase().contains(q) ||
                    entry.ign.lowercase().contains(q) ||
                    entry.displayName.lowercase().contains(q))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "INVITE MEMBERS",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${team.availableSlots} slot${if (team.availableSlots == 1) "" else "s"} remaining (${team.memberCount}/$MAX_TEAM_MEMBERS)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (team.isFull) HyperTheme.colors.supportingText else HyperTheme.colors.mutedText
                    )
                }
                TeamMemberCountPill(team.memberCount)
            }

            HyperTextField(
                value = query,
                onValueChange = {
                    query = it
                    feedback = null
                },
                label = "Search Hyper eSports username",
                placeholder = "e.g., kairo_ff",
                leadingIcon = Icons.Filled.Search,
                testTag = "invite_member_search_input"
            )

            feedback?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.supportingText
                )
            }

            if (team.isFull) {
                Text(
                    text = "Your team is full. Remove a member before inviting new players.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.supportingText
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(matchingUsers, key = { it.username }) { entry ->
                    val alreadyInvited = sentInvitations.any {
                        it.inviteeUsername.equals(entry.username, true)
                    }
                    val inOtherTeam = allTeams.any { it.id != team.id && it.hasMember(entry.username) } ||
                        (entry.currentTeamId != null && entry.currentTeamId != team.id)

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = HyperTheme.colors.deepSurface,
                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MemberInitialAvatar(entry.displayName, isLeader = false, size = 36.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "@${entry.username}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.ign} • ${entry.displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            when {
                                inOtherTeam -> MicroTagBadge("IN TEAM")
                                alreadyInvited -> MicroTagBadge(text = "INVITED", inverted = true)
                                else -> HyperPrimaryButton(
                                    text = "Invite",
                                    leadingIcon = Icons.Filled.PersonAdd,
                                    enabled = !team.isFull,
                                    height = 48.dp,
                                    onClick = {
                                        scope.launch {
                                            when (val res = onSendInvite(entry.username)) {
                                                is TeamOperationResult.Success -> {
                                                    feedback = null
                                                    onFeedback(res.message)
                                                }
                                                is TeamOperationResult.Failure -> {
                                                    feedback = res.reason
                                                }
                                            }
                                        }
                                    },
                                    testTag = "send_invite_${entry.username}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Pending received invitations sheet for the current user.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingInvitationsSheet(
    invitations: List<TeamInvitation>,
    userHasTeam: Boolean,
    onRespond: suspend (String, Boolean) -> TeamOperationResult,
    onFeedback: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "PENDING INVITATIONS",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            if (invitations.isEmpty()) {
                Text(
                    text = "You have no pending team invitations right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyperTheme.colors.mutedText,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                if (userHasTeam) {
                    Text(
                        text = "You already belong to a team. Leave your current team before accepting another invitation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.supportingText
                    )
                }
                invitations.forEach { inv ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HyperTheme.colors.deepSurface,
                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TeamLogoAvatar(inv.teamLogoUri, inv.teamName, size = 44.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = inv.teamName,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Black,
                                            fontStyle = FontStyle.Italic
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Leader @${inv.teamLeaderUsername} • ${inv.createdAt}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.mutedText
                                    )
                                }
                                TeamMemberCountPill(inv.memberCount, inv.maxMembers)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                HyperSecondaryButton(
                                    text = "Decline",
                                    leadingIcon = Icons.Filled.Close,
                                    height = 48.dp,
                                    onClick = {
                                        scope.launch {
                                            when (val res = onRespond(inv.id, false)) {
                                                is TeamOperationResult.Success -> onFeedback(res.message, false)
                                                is TeamOperationResult.Failure -> onFeedback(res.reason, false)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "decline_invite_${inv.id}"
                                )
                                HyperPrimaryButton(
                                    text = "Accept",
                                    leadingIcon = Icons.Filled.Check,
                                    enabled = !userHasTeam && inv.memberCount < inv.maxMembers,
                                    height = 48.dp,
                                    onClick = {
                                        scope.launch {
                                            when (val res = onRespond(inv.id, true)) {
                                                is TeamOperationResult.Success -> onFeedback(res.message, true)
                                                is TeamOperationResult.Failure -> onFeedback(res.reason, false)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "accept_invite_${inv.id}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Incoming Join Requests sheet (Leader only).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinRequestsSheet(
    team: ManagedTeam,
    requests: List<TeamJoinRequest>,
    onRespond: suspend (String, Boolean) -> TeamOperationResult,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "JOIN REQUESTS",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                TeamMemberCountPill(team.memberCount)
            }

            if (requests.isEmpty()) {
                Text(
                    text = "No pending join requests for ${team.name}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyperTheme.colors.mutedText,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                if (team.isFull) {
                    Text(
                        text = "Team is full ($MAX_TEAM_MEMBERS/$MAX_TEAM_MEMBERS). Remove a member before accepting new players.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.supportingText
                    )
                }
                requests.forEachIndexed { idx, req ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HyperTheme.colors.deepSurface,
                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MemberInitialAvatar(req.applicantDisplayName, isLeader = false, size = 40.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "@${req.applicantUsername}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${req.applicantIgn} • UID ${req.applicantUid}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.mutedText
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                HyperSecondaryButton(
                                    text = "Reject",
                                    height = 48.dp,
                                    onClick = {
                                        scope.launch {
                                            val res = onRespond(req.id, false)
                                            onFeedback(
                                                when (res) {
                                                    is TeamOperationResult.Success -> res.message
                                                    is TeamOperationResult.Failure -> res.reason
                                                }
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                HyperPrimaryButton(
                                    text = "Accept",
                                    enabled = !team.isFull,
                                    height = 48.dp,
                                    onClick = {
                                        scope.launch {
                                            val res = onRespond(req.id, true)
                                            onFeedback(
                                                when (res) {
                                                    is TeamOperationResult.Success -> res.message
                                                    is TeamOperationResult.Failure -> res.reason
                                                }
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    if (idx < requests.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                    }
                }
            }
        }
    }
}
