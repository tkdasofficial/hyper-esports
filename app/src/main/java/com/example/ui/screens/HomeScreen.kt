package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.dsu.DsuFilterCatalog
import com.example.data.dsu.LocalDsuRuntime
import com.example.data.model.RegistrationResult
import com.example.data.model.TournamentStatus
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.components.RegistrationResultDialog
import com.example.ui.components.TournamentCard
import com.example.ui.components.TournamentFeedSkeleton
import com.example.ui.viewmodel.HyperUiState
import com.example.util.LocalPerformanceProfile
import kotlinx.coroutines.launch

/**
 * Home feed matching the hyper-esports-web-ui design:
 * - Primary header (`Hyper eSports`, Profile left, Search + Notifications right)
 * - Compact quick filter strip (`All`, `BR SOLO`, `BR DUO`, `BR SQUAD`, etc.)
 * - Unified rounded Obsidian Monochrome `TournamentCard` list (1-col compact, 2-col expanded)
 */
@Composable
fun HomeScreen(
    state: HyperUiState,
    onOpenSearch: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenProfile: () -> Unit,
    onSelectHomeFilter: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onAdRedirect: (String) -> Unit,
    onViewTournament: (String) -> Unit,
    onJoinTournament: suspend (String) -> RegistrationResult,
    onRetry: () -> Unit = {}
) {
    val perf = LocalPerformanceProfile.current
    val dsu = LocalDsuRuntime.current
    val homeTitle = dsu.text("home.title", "text", "Hyper eSports")
    val announcementEl = dsu.element("home.announcement_banner")
    val filterStripEl = dsu.element("home.filter_strip")
    val emptyEl = dsu.element("home.empty_state")
    val homeFilterGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_HOME_QUICK)
    val homeFilterOptions = remember(homeFilterGroup, dsu.context.appVersionCode) {
        homeFilterGroup.visibleOptions(dsu.context.appVersionCode)
    }
    val defaultHomeOption = remember(homeFilterOptions, homeFilterGroup.defaultOptionId) {
        homeFilterOptions.firstOrNull { it.optionId == homeFilterGroup.defaultOptionId }
            ?: homeFilterOptions.firstOrNull { it.isDefault }
            ?: homeFilterOptions.firstOrNull()
    }
    val activeHomeOption = remember(homeFilterOptions, state.selectedHomeFilterId, defaultHomeOption) {
        homeFilterOptions.firstOrNull { it.optionId == state.selectedHomeFilterId }
            ?: defaultHomeOption
    }
    val isDefaultFilterSelected = activeHomeOption == null ||
        activeHomeOption.rule.all ||
        activeHomeOption.optionId == defaultHomeOption?.optionId
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var joinDialogResult by remember { mutableStateOf<RegistrationResult?>(null) }
    var isJoining by remember { mutableStateOf(false) }

    val joinedIds = remember(state.registrations) {
        state.registrations.map { it.tournamentId }.toSet()
    }

    // Strictly Upcoming + open slot available + not already booked
    val availableTournaments = remember(state.tournaments, joinedIds, activeHomeOption) {
        state.tournaments.filter { t ->
            t.status == TournamentStatus.UPCOMING &&
                t.registrationOpen &&
                !t.isFull &&
                t.id !in joinedIds &&
                (activeHomeOption?.rule?.matchesTournament(t) ?: true)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperPrimaryTopBar(
                title = homeTitle,
                unreadNotificationsCount = state.unreadNotificationsCount,
                onProfileClick = onOpenProfile,
                onNotificationsClick = onOpenNotifications,
                showSearch = true,
                onSearchClick = onOpenSearch
            )

            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                val isTwoColumn = maxWidth >= 840.dp
                val chunkedTournaments = remember(availableTournaments, isTwoColumn) {
                    if (isTwoColumn) availableTournaments.chunked(2)
                    else availableTournaments.map { listOf(it) }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1152.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (announcementEl.isVisible && !announcementEl.messageText.isNullOrBlank()) {
                        item(key = "home_announcement") {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    announcementEl.title?.let { titleText ->
                                        Text(
                                            text = titleText,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    Text(
                                        text = announcementEl.messageText.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // Quick filter strip (backend-driven via ui_filter_groups / ui_filter_options)
                    if (filterStripEl.isVisible && homeFilterGroup.isVisible && homeFilterOptions.isNotEmpty()) {
                        item(key = "home_filters") {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                items(homeFilterOptions, key = { it.optionId }) { option ->
                                    val canTap = filterStripEl.isEnabled && homeFilterGroup.isEnabled && option.isEnabled
                                    HyperCapsuleChip(
                                        label = option.displayLabel(dsu.context.localeCode),
                                        selected = activeHomeOption?.optionId == option.optionId,
                                        onClick = { if (canTap) onSelectHomeFilter(option.optionId) },
                                        testTag = "home_filter_${option.optionId.lowercase()}"
                                    )
                                }
                            }
                        }
                    }

                    val showSkeleton = availableTournaments.isEmpty() &&
                        (!state.isCoreLoaded || state.isTournamentsLoading) &&
                        state.dataError == null

                    if (showSkeleton) {
                        item(key = "home_skeleton") {
                            TournamentFeedSkeleton(
                                isTwoColumn = isTwoColumn,
                                showFooter = false,
                                count = 4,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                    fadeOutSpec = tween(140)
                                )
                            )
                        }
                    } else if (availableTournaments.isEmpty()) {
                        item(key = "home_empty") {
                            HyperEmptyState(
                                icon = Icons.Outlined.SportsEsports,
                                title = when {
                                    state.dataError != null -> "Unable to Load Matches"
                                    isDefaultFilterSelected -> emptyEl.text("title", "No Open Matches")
                                    else -> "No ${activeHomeOption?.displayLabel(dsu.context.localeCode).orEmpty()} Matches"
                                },
                                description = when {
                                    state.dataError != null -> state.dataError
                                    isDefaultFilterSelected ->
                                        emptyEl.text("description", "No published upcoming tournaments are available right now.")
                                    else -> "Try another mode or show all available upcoming matches."
                                },
                                actionLabel = when {
                                    state.dataError != null -> "Retry"
                                    !isDefaultFilterSelected -> "Show All"
                                    else -> null
                                },
                                onActionClick = when {
                                    state.dataError != null -> onRetry
                                    !isDefaultFilterSelected -> {
                                        { onSelectHomeFilter(defaultHomeOption?.optionId ?: "ALL") }
                                    }
                                    else -> null
                                },
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .animateItem(
                                        fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS, easing = HyperMotion.EaseOutExpo),
                                        fadeOutSpec = tween(140)
                                    )
                            )
                        }
                    } else {
                        items(
                            items = chunkedTournaments,
                            key = { row -> row.joinToString("_") { it.id } },
                            contentType = { if (isTwoColumn) "tournament_row_2col" else "tournament_card" }
                        ) { rowItems ->
                            val itemAnimMod = if (perf.enableComplexAnimations) {
                                Modifier.animateItem(
                                    fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS, easing = HyperMotion.EaseOutExpo),
                                    fadeOutSpec = tween(140)
                                )
                            } else Modifier
                            if (isTwoColumn) {
                                Row(
                                    modifier = itemAnimMod
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    rowItems.forEach { tournament ->
                                        TournamentCard(
                                            tournament = tournament,
                                            isJoined = false,
                                            onViewDetails = onViewTournament,
                                            onJoinClick = { id ->
                                                if (!isJoining) {
                                                    isJoining = true
                                                    scope.launch {
                                                        joinDialogResult = onJoinTournament(id)
                                                        isJoining = false
                                                    }
                                                }
                                            },
                                            onCopyMatchId = { code ->
                                                scope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar("Match ID copied: #$code")
                                                }
                                            },
                                            showFeaturedBadge = tournament.isFeatured,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowItems.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            } else {
                                TournamentCard(
                                    tournament = rowItems.first(),
                                    isJoined = false,
                                    onViewDetails = onViewTournament,
                                    onJoinClick = { id ->
                                        if (!isJoining) {
                                            isJoining = true
                                            scope.launch {
                                                joinDialogResult = onJoinTournament(id)
                                                isJoining = false
                                            }
                                        }
                                    },
                                    onCopyMatchId = { code ->
                                        scope.launch {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            snackbarHostState.showSnackbar("Match ID copied: #$code")
                                        }
                                    },
                                    showFeaturedBadge = rowItems.first().isFeatured,
                                    modifier = itemAnimMod.padding(horizontal = 12.dp)
                                )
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

    joinDialogResult?.let { res ->
        RegistrationResultDialog(
            result = res,
            onDismiss = { joinDialogResult = null }
        )
    }
}
