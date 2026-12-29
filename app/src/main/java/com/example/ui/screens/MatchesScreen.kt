package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.dsu.DsuFilterCatalog
import com.example.data.dsu.LocalDsuRuntime
import com.example.data.model.MatchesFilter
import com.example.data.model.Tournament
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.components.TournamentCard
import com.example.ui.components.TournamentFeedSkeleton
import com.example.ui.components.formatInr
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import com.example.util.LocalPerformanceProfile
import kotlinx.coroutines.launch

/**
 * My Matches screen matching the web blueprint:
 * - Primary header (`My Matches`)
 * - 3 compact filter chips (`Upcoming`, `Ongoing`, `Completed`)
 * - Reuses beveled `TournamentCard` with dynamic `customFooter`:
 *   - Completed: 4-cell grid (`Rank` | `Kills` | `Score` | `Prize`)
 *   - Upcoming / Ongoing with published credentials: 2 side-by-side copy boxes (Room ID / Password)
 *   - Upcoming / Ongoing without credentials: `MATCH STARTING IN` + countdown | `ID soon` pill
 */
@Composable
fun MatchesScreen(
    state: HyperUiState,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSelectFilter: (MatchesFilter) -> Unit,
    onViewTournament: (String) -> Unit,
    onExploreTournaments: () -> Unit
) {
    val perf = LocalPerformanceProfile.current
    val dsu = LocalDsuRuntime.current
    val matchesFilterGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_MATCHES_STATUS)
    val matchesFilterOptions = remember(matchesFilterGroup, dsu.context.appVersionCode) {
        matchesFilterGroup.visibleOptions(dsu.context.appVersionCode)
    }
    val filterStripEl = dsu.element("matches.filter_strip")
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

            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                val isTwoColumn = maxWidth >= 840.dp
                val chunked = remember(filteredItems, isTwoColumn) {
                    if (isTwoColumn) filteredItems.chunked(2)
                    else filteredItems.map { listOf(it) }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1152.dp)
                ) {
                    // Filter chips (backend-driven via ui_filter_groups / ui_filter_options)
                    if (filterStripEl.isVisible && matchesFilterGroup.isVisible && matchesFilterOptions.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            matchesFilterOptions.forEach { opt ->
                                val mappedFilter = when (opt.rule.toTournamentStatusOrNull()) {
                                    TournamentStatus.UPCOMING -> MatchesFilter.UPCOMING
                                    TournamentStatus.LIVE -> MatchesFilter.ONGOING
                                    TournamentStatus.COMPLETED -> MatchesFilter.COMPLETED
                                    else -> runCatching { MatchesFilter.valueOf(opt.optionId.uppercase()) }.getOrNull()
                                } ?: return@forEach
                                HyperCapsuleChip(
                                    label = opt.displayLabel(dsu.context.localeCode),
                                    selected = state.selectedMatchesFilter == mappedFilter,
                                    onClick = {
                                        if (filterStripEl.isEnabled && matchesFilterGroup.isEnabled && opt.isEnabled) {
                                            onSelectFilter(mappedFilter)
                                        }
                                    },
                                    testTag = "matches_filter_${opt.optionId.lowercase()}"
                                )
                            }
                        }
                    }

                    val matchesModeKey = when {
                        filteredItems.isEmpty() && (!state.isCoreLoaded || state.isTournamentsLoading) ->
                            "skeleton_${state.selectedMatchesFilter.name}"
                        filteredItems.isEmpty() -> "empty_${state.selectedMatchesFilter.name}"
                        else -> "list_${state.selectedMatchesFilter.name}"
                    }

                    AnimatedContent(
                        targetState = matchesModeKey to state.selectedMatchesFilter,
                        transitionSpec = {
                            if (!perf.enableComplexAnimations) {
                                fadeIn(tween(perf.navTransitionDurationMs)) togetherWith
                                    fadeOut(tween(perf.navTransitionDurationMs))
                            } else {
                                val dir = if (targetState.second.ordinal >= initialState.second.ordinal) 1 else -1
                                if (initialState.second != targetState.second) {
                                    (slideInHorizontally(tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo)) { (it * 0.12f).toInt() * dir } +
                                        fadeIn(tween(HyperMotion.CONTENT_SWAP_MS))) togetherWith
                                        (slideOutHorizontally(tween(170)) { -(it * 0.08f).toInt() * dir } +
                                            fadeOut(tween(140)))
                                } else {
                                    fadeIn(tween(HyperMotion.CONTENT_SWAP_MS, easing = HyperMotion.EaseOutExpo)) togetherWith
                                        fadeOut(tween(140))
                                }
                            }
                        },
                        contentKey = { it.first },
                        label = "matches_content_swap"
                    ) { (modeKey, _) ->
                        when {
                            modeKey.startsWith("skeleton_") -> {
                                TournamentFeedSkeleton(
                                    isTwoColumn = isTwoColumn,
                                    showFooter = true,
                                    count = 3,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }

                            modeKey.startsWith("empty_") -> {
                                HyperEmptyState(
                                    icon = Icons.Outlined.SportsEsports,
                                    title = when (state.selectedMatchesFilter) {
                                        MatchesFilter.UPCOMING -> "No Upcoming Matches"
                                        MatchesFilter.ONGOING -> "No Ongoing Matches"
                                        MatchesFilter.COMPLETED -> "No Completed Matches"
                                    },
                                    description = when (state.selectedMatchesFilter) {
                                        MatchesFilter.UPCOMING -> "Join an open tournament to reserve your slot here."
                                        MatchesFilter.ONGOING -> "Live matches you've registered for will appear here."
                                        MatchesFilter.COMPLETED -> "Your finished matches, ranks, and rewards show here."
                                    },
                                    actionLabel = if (state.selectedMatchesFilter == MatchesFilter.UPCOMING) {
                                        "Explore Matches"
                                    } else null,
                                    onActionClick = if (state.selectedMatchesFilter == MatchesFilter.UPCOMING) {
                                        onExploreTournaments
                                    } else null,
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("matches_empty_state_${state.selectedMatchesFilter.name.lowercase()}")
                                )
                            }

                            else -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        horizontal = if (isTwoColumn) 16.dp else 12.dp,
                                        vertical = 8.dp
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(
                                        items = chunked,
                                        key = { row -> row.joinToString("_") { it.first.id } },
                                        contentType = { if (isTwoColumn) "match_row_2col" else "match_card" }
                                    ) { rowItems ->
                                        val itemAnimMod = if (perf.enableComplexAnimations) {
                                            Modifier.animateItem(
                                                fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                                fadeOutSpec = tween(140)
                                            )
                                        } else Modifier
                                        if (isTwoColumn) {
                                            Row(
                                                modifier = itemAnimMod.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                                            ) {
                                                rowItems.forEach { (registration, tournament) ->
                                                    MyMatchBlueprintCard(
                                                        tournament = tournament,
                                                        registration = registration,
                                                        onViewDetails = { onViewTournament(tournament.id) },
                                                        onCopied = { msg ->
                                                            coroutineScope.launch {
                                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                                snackbarHostState.showSnackbar(msg)
                                                            }
                                                        },
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                                if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                                            }
                                        } else {
                                            val (registration, tournament) = rowItems.first()
                                            Box(modifier = itemAnimMod) {
                                                MyMatchBlueprintCard(
                                                    tournament = tournament,
                                                    registration = registration,
                                                    onViewDetails = { onViewTournament(tournament.id) },
                                                    onCopied = { msg ->
                                                        coroutineScope.launch {
                                                            snackbarHostState.currentSnackbarData?.dismiss()
                                                            snackbarHostState.showSnackbar(msg)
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

@Composable
private fun MyMatchBlueprintCard(
    tournament: Tournament,
    registration: TournamentRegistration,
    onViewDetails: () -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val isCompleted = tournament.status == TournamentStatus.COMPLETED
    val hasRoomCreds = registration.isRoomPublished &&
        !registration.roomId.isNullOrBlank() &&
        !registration.roomPassword.isNullOrBlank() &&
        !isCompleted

    TournamentCard(
        tournament = tournament,
        isJoined = true,
        onViewDetails = { onViewDetails() },
        onCopyMatchId = { code -> onCopied("Match ID copied: #$code") },
        modifier = modifier.testTag("match_card_${tournament.id}"),
        customFooter = {
            when {
                isCompleted -> {
                    val rankText = registration.finalRank?.let { "#$it" } ?: "—"
                    val killsText = registration.kills?.toString() ?: "—"
                    val scoreText = registration.finalScore
                        ?: registration.totalPoints?.toString()
                        ?: "—"
                    val prizeText = formatInr(registration.prizeEarned)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(14.dp))
                            .background(HyperTheme.colors.deepSurface)
                    ) {
                        MatchResultCell(
                            label = "RANK",
                            value = rankText,
                            highlight = registration.finalRank == 1,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("match_rank_${tournament.id}")
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(HyperTheme.colors.subtleDivider)
                        )
                        MatchResultCell(
                            label = "KILLS",
                            value = killsText,
                            highlight = false,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(HyperTheme.colors.subtleDivider)
                        )
                        MatchResultCell(
                            label = "SCORE",
                            value = scoreText,
                            highlight = false,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(HyperTheme.colors.subtleDivider)
                        )
                        MatchResultCell(
                            label = "PRIZE",
                            value = prizeText,
                            highlight = registration.prizeEarned > 0,
                            modifier = Modifier
                                .weight(1.15f)
                                .testTag("match_reward_${tournament.id}")
                        )
                    }
                }

                hasRoomCreds -> {
                    val roomId = registration.roomId.orEmpty()
                    val password = registration.roomPassword.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RoomCredBox(
                            leadingIcon = Icons.Outlined.Tag,
                            label = "ROOM ID",
                            value = roomId,
                            onClick = {
                                clipboard.setText(AnnotatedString(roomId))
                                onCopied("Room ID copied")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("copy_room_id_${tournament.id}")
                        )
                        RoomCredBox(
                            leadingIcon = Icons.Outlined.Lock,
                            label = "PASS",
                            value = password,
                            onClick = {
                                clipboard.setText(AnnotatedString(password))
                                onCopied("Password copied")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("copy_room_password_${tournament.id}")
                        )
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "MATCH STARTING IN",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.9.sp
                                ),
                                color = HyperTheme.colors.mutedText
                            )
                            Text(
                                text = registration.countdownLabel?.takeIf { it.isNotBlank() }
                                    ?: tournament.scheduleText,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(HyperTheme.colors.elevatedSurface)
                                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = HyperTheme.colors.supportingText,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "ID soon",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp
                                ),
                                color = HyperTheme.colors.supportingText,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun MatchResultCell(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(
                if (highlight) HyperTheme.colors.elevatedSurface
                else HyperTheme.colors.deepSurface.copy(alpha = 0.85f)
            )
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp
            ),
            color = HyperTheme.colors.mutedText,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Black,
                fontFeatureSettings = "tnum",
                fontSize = 13.5.sp
            ),
            color = if (highlight) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RoomCredBox(
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(HyperTheme.colors.elevatedSurface)
            .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = label,
            tint = HyperTheme.colors.mutedText,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Black,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = "Copy $label",
            tint = HyperTheme.colors.supportingText,
            modifier = Modifier.size(15.dp)
        )
    }
}
