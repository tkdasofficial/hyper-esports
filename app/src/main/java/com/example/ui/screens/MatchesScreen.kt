package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MonetizationOn
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.GameMode
import com.example.data.model.MatchType
import com.example.data.model.MatchesFilter
import com.example.data.model.Tournament
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * My Matches screen — finalized layout with unified Circle / Capsule / Pill styling:
 * - Existing global primary header with title "My Matches".
 * - Exactly three compact capsule filter tabs: Upcoming, Ongoing, Completed.
 * - Single reusable UniversalMyMatchCard:
 *   - Upcoming / Ongoing: Capsule ID & Password fields with independent Copy actions.
 *   - Completed: Capsule Position (#rank) & Reward (₹amount) fields in Gold when won, neutral when ₹0.
 *   - Full-width capsule Crimson Red "VIEW DETAILS" button across all three tabs.
 */
@Composable
fun MatchesScreen(
    state: HyperUiState,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSelectFilter: (MatchesFilter) -> Unit,
    onViewTournament: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onExploreTournaments: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val pairedItems = remember(state.registrations, state.tournaments) {
        state.registrations.mapNotNull { reg ->
            val tournament = state.tournaments.find { it.id == reg.tournamentId } ?: return@mapNotNull null
            reg to tournament
        }
    }

    val filteredItems = remember(pairedItems, state.selectedMatchesFilter) {
        pairedItems.filter { (_, tournament) ->
            when (state.selectedMatchesFilter) {
                MatchesFilter.UPCOMING -> tournament.status == TournamentStatus.UPCOMING
                MatchesFilter.ONGOING -> tournament.status == TournamentStatus.LIVE
                MatchesFilter.COMPLETED -> tournament.status == TournamentStatus.COMPLETED
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperPrimaryTopBar(
                title = "My Matches",
                unreadNotificationsCount = state.unreadNotificationsCount,
                onProfileClick = onOpenProfile,
                onNotificationsClick = onOpenNotifications,
                showSearch = false
            )

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp)
                ) {
                    MatchesFilterBar(
                        selectedFilter = state.selectedMatchesFilter,
                        onSelectFilter = onSelectFilter
                    )

                    when {
                        !state.isInitialized -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = CrimsonRed)
                            }
                        }

                        filteredItems.isEmpty() -> {
                            MatchesEmptyState(filter = state.selectedMatchesFilter)
                        }

                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(filteredItems, key = { it.first.id }) { (registration, tournament) ->
                                    UniversalMyMatchCard(
                                        tournament = tournament,
                                        registration = registration,
                                        onViewDetails = { onViewTournament(tournament.id) },
                                        onCopied = { message ->
                                            coroutineScope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(message)
                                            }
                                        }
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(12.dp)) }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

/**
 * Exactly three compact capsule filter tabs: Upcoming, Ongoing, Completed.
 */
@Composable
fun MatchesFilterBar(
    selectedFilter: MatchesFilter,
    onSelectFilter: (MatchesFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MatchesFilter.entries.forEach { filter ->
            val selected = selectedFilter == filter
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Tab,
                        onClick = { onSelectFilter(filter) }
                    )
                    .testTag("matches_filter_${filter.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) CrimsonRed else MaterialTheme.colorScheme.surface,
                    border = if (selected) null else BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selected) IceWhite else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Approved Universal My Match Card — identical structure across Upcoming, Ongoing, and Completed.
 * - Top: Tournament title + 3 compact capsule tags (Game Mode, Match Type/Format, Map Name).
 * - Middle: Side-by-side capsule fields:
 *   - Upcoming / Ongoing: ID & Lock/Password fields with independent Copy buttons.
 *   - Completed: Position (#rank) & Winning Reward (₹amount) in Gold when won, neutral when ₹0.
 * - Bottom: Full-width capsule Crimson Red "VIEW DETAILS" button.
 */
@Composable
fun UniversalMyMatchCard(
    tournament: Tournament,
    registration: TournamentRegistration,
    onViewDetails: () -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val isCompleted = tournament.status == TournamentStatus.COMPLETED
    val canShowCredentials = registration.isRoomPublished &&
        (tournament.status == TournamentStatus.LIVE || tournament.status == TournamentStatus.UPCOMING)
    val roomIdValue = if (canShowCredentials) {
        registration.roomId?.takeIf { it.isNotBlank() }
    } else null
    val passwordValue = if (canShowCredentials) {
        registration.roomPassword?.takeIf { it.isNotBlank() }
    } else null

    val modeTag = tournament.gameMode.code
    val formatTag = when (tournament.gameMode) {
        GameMode.LW -> if (tournament.matchType == MatchType.SOLO) "1V1" else "2V2"
        GameMode.BR, GameMode.CS -> tournament.matchType.label.uppercase()
    }
    val mapTag = tournament.mapName.uppercase()

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier
            .fillMaxWidth()
            .testTag("match_card_${tournament.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            // 1. Tournament title
            Text(
                text = tournament.title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 19.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))

            // 2. Three compact capsule tags: Game Mode · Match Type/Format · Map Name
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MatchTagChip(
                    text = modeTag,
                    backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                MatchTagChip(
                    text = formatTag,
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
                MatchTagChip(
                    text = mapTag,
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 3. Side-by-side capsule fields
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isCompleted) {
                    val hasReward = registration.prizeEarned > 0
                    val valueColor = if (hasReward) {
                        HyperTheme.colors.rewardGold
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    val borderColor = if (hasReward) {
                        HyperTheme.colors.rewardGold.copy(alpha = 0.55f)
                    } else {
                        HyperTheme.colors.subtleDivider
                    }
                    val bgColor = if (hasReward) {
                        HyperTheme.colors.rewardGold.copy(alpha = if (HyperTheme.colors.isDark) 0.10f else 0.08f)
                    } else if (HyperTheme.colors.isDark) {
                        MaterialTheme.colorScheme.background
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    }
                    val rankText = registration.finalRank?.let { "#$it" } ?: "#-"
                    val rewardText = "₹${registration.prizeEarned}"

                    CompletedStatPill(
                        icon = Icons.Outlined.EmojiEvents,
                        value = rankText,
                        contentColor = valueColor,
                        borderColor = borderColor,
                        backgroundColor = bgColor,
                        contentDescription = "Final position $rankText",
                        modifier = Modifier
                            .weight(1f)
                            .testTag("match_rank_${tournament.id}")
                    )

                    CompletedStatPill(
                        icon = Icons.Outlined.MonetizationOn,
                        value = rewardText,
                        contentColor = valueColor,
                        borderColor = borderColor,
                        backgroundColor = bgColor,
                        contentDescription = "Winning reward $rewardText",
                        modifier = Modifier
                            .weight(1f)
                            .testTag("match_reward_${tournament.id}")
                    )
                } else {
                    CredentialCapsuleField(
                        value = roomIdValue,
                        placeholderDots = ROOM_ID_PLACEHOLDER_DOTS,
                        leadingContent = {
                            Text(
                                text = "ID",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        },
                        copyContentDescription = "Copy Room ID",
                        copyEnabled = roomIdValue != null,
                        onCopyClick = {
                            roomIdValue?.let { value ->
                                clipboard.setText(AnnotatedString(value))
                                onCopied("Room ID copied")
                            }
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "copy_room_id_${tournament.id}"
                    )

                    CredentialCapsuleField(
                        value = passwordValue,
                        placeholderDots = PASSWORD_PLACEHOLDER_DOTS,
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        copyContentDescription = "Copy Password",
                        copyEnabled = passwordValue != null,
                        onCopyClick = {
                            passwordValue?.let { value ->
                                clipboard.setText(AnnotatedString(value))
                                onCopied("Password copied")
                            }
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "copy_room_password_${tournament.id}"
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 2b. Compact join snapshot (Slot #, Fee Paid, Team / TX Ref)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                registration.slotNumber?.let { slot ->
                    MatchTagChip(
                        text = "SLOT #${slot.toString().padStart(2, '0')}",
                        backgroundColor = CrimsonRed.copy(alpha = 0.14f),
                        contentColor = CrimsonRed
                    )
                }
                MatchTagChip(
                    text = if (registration.entryFeePaid <= 0) "FREE" else "₹${registration.entryFeePaid}",
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
                registration.teamName?.takeIf { it.isNotBlank() }?.let { team ->
                    MatchTagChip(
                        text = team.uppercase(),
                        backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = HyperTheme.colors.mutedText
                    )
                } ?: registration.transactionReference?.let { txRef ->
                    MatchTagChip(
                        text = txRef,
                        backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = HyperTheme.colors.mutedText
                    )
                }
            }

            if (isCompleted && (registration.isBooyah || registration.isMvp || registration.damageDealt != null || registration.kills != null)) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (registration.isBooyah) {
                        MatchTagChip(
                            text = "BOOYAH",
                            backgroundColor = HyperTheme.colors.rewardGold.copy(alpha = 0.18f),
                            contentColor = HyperTheme.colors.rewardGold
                        )
                    }
                    if (registration.isMvp) {
                        MatchTagChip(
                            text = "MVP",
                            backgroundColor = CrimsonRed.copy(alpha = 0.16f),
                            contentColor = CrimsonRed
                        )
                    }
                    val statLine = buildList {
                        registration.kills?.let { add("$it Kills") }
                        registration.damageDealt?.let { add("$it Dmg") }
                        registration.headshots?.let { add("$it HS") }
                    }.joinToString(" • ")
                    if (statLine.isNotBlank()) {
                        Text(
                            text = statLine,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = HyperTheme.colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 4. Full-width capsule Crimson Red VIEW DETAILS button
            Button(
                onClick = onViewDetails,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CrimsonRed,
                    contentColor = IceWhite
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("view_match_details_${tournament.id}")
            ) {
                Text(
                    text = "VIEW DETAILS",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MatchTagChip(
    text: String,
    backgroundColor: Color,
    contentColor: Color
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(backgroundColor)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp
            ),
            color = contentColor,
            maxLines = 1
        )
    }
}

internal const val ROOM_ID_PLACEHOLDER_DOTS = "••••••••"
internal const val PASSWORD_PLACEHOLDER_DOTS = "••••••"

@Composable
internal fun CredentialCapsuleField(
    value: String?,
    placeholderDots: String,
    leadingContent: @Composable () -> Unit,
    copyContentDescription: String,
    copyEnabled: Boolean,
    onCopyClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    val fieldBg = if (HyperTheme.colors.isDark) {
        MaterialTheme.colorScheme.background
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    }
    val hasRealValue = !value.isNullOrBlank() && copyEnabled
    val iconTint = if (hasRealValue) {
        HyperTheme.colors.coralTint
    } else {
        HyperTheme.colors.mutedText.copy(alpha = 0.35f)
    }

    Row(
        modifier = modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(fieldBg)
            .border(
                width = 1.dp,
                color = HyperTheme.colors.subtleDivider,
                shape = CircleShape
            )
            .padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leadingContent()
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (hasRealValue) value!! else placeholderDots,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = if (hasRealValue) 15.sp else 14.sp,
                fontWeight = if (hasRealValue) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = if (hasRealValue) 0.sp else 1.5.sp,
                fontFeatureSettings = "tnum"
            ),
            color = if (hasRealValue) {
                MaterialTheme.colorScheme.onSurface
            } else {
                HyperTheme.colors.mutedText.copy(alpha = 0.65f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = {
                if (hasRealValue) onCopyClick()
            },
            enabled = hasRealValue,
            modifier = Modifier.testTag(testTag)
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = copyContentDescription,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun CompletedStatPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    contentColor: Color,
    borderColor: Color,
    backgroundColor: Color,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = CircleShape
            )
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MatchesEmptyState(filter: MatchesFilter) {
    val message = when (filter) {
        MatchesFilter.UPCOMING -> "No upcoming matches"
        MatchesFilter.ONGOING -> "No ongoing matches"
        MatchesFilter.COMPLETED -> "No completed matches"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 56.dp)
            .testTag("matches_empty_state_${filter.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.SportsEsports,
                contentDescription = null,
                tint = HyperTheme.colors.mutedText,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = HyperTheme.colors.mutedText,
            textAlign = TextAlign.Center
        )
    }
}
