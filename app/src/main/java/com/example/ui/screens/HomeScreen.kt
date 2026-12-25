package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.example.data.model.HomeQuickFilter
import com.example.data.model.RegistrationResult
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.components.RegistrationResultDialog
import com.example.ui.components.TournamentCard
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.theme.ObsidianBlack
import com.example.ui.viewmodel.HyperUiState

/**
 * Home feed — strictly shows Upcoming, open-slot, unbooked tournaments only.
 * Automatically filters out booked, full, Ongoing (LIVE), Completed, and Cancelled matches.
 * Layout inside scrollable content feed:
 * 1. Horizontally scrollable mode/rule quick-filter chips (top of content feed, scrolls with list).
 * 2. 16:9 Advertising Banner (image + text + capsule CTA button with external/internal redirect support).
 * 3. Clean flat list of matching open tournaments (no extra section headers).
 */
@Composable
fun HomeScreen(
    state: HyperUiState,
    onOpenSearch: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenProfile: () -> Unit,
    onSelectHomeFilter: (HomeQuickFilter) -> Unit,
    onAdRedirect: (String) -> Unit,
    onViewTournament: (String) -> Unit,
    onJoinTournament: suspend (String) -> RegistrationResult
) {
    if (state.isSearchActive) return

    val scope = rememberCoroutineScope()
    var joinDialogResult by remember { mutableStateOf<RegistrationResult?>(null) }
    var isJoining by remember { mutableStateOf(false) }

    val joinedIds = remember(state.registrations) {
        state.registrations.map { it.tournamentId }.toSet()
    }

    // Strictly Upcoming + open slot available + not already booked
    val availableTournaments = remember(state.tournaments, joinedIds, state.selectedHomeFilter) {
        state.tournaments.filter { t ->
            t.status == TournamentStatus.UPCOMING &&
                !t.isFull &&
                t.id !in joinedIds &&
                state.selectedHomeFilter.matches(t)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        HyperPrimaryTopBar(
            title = "Hyper eSports",
            unreadNotificationsCount = state.unreadNotificationsCount,
            onProfileClick = onOpenProfile,
            onNotificationsClick = onOpenNotifications,
            showSearch = true,
            onSearchClick = onOpenSearch
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Filters at the top of the scrollable Home content feed
                item(key = "home_filters") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(HomeQuickFilter.entries, key = { it.name }) { filter ->
                            HyperCapsuleChip(
                                label = filter.label,
                                selected = state.selectedHomeFilter == filter,
                                onClick = { onSelectHomeFilter(filter) },
                                testTag = "home_filter_${filter.name.lowercase()}"
                            )
                        }
                    }
                }

                // 2. Clean flat list of strictly Upcoming, slot-available matches from Supabase
                if (availableTournaments.isEmpty()) {
                    item(key = "home_empty") {
                        HyperEmptyState(
                            icon = Icons.Outlined.SportsEsports,
                            title = if (state.isDataLoading) {
                                "Loading Matches..."
                            } else if (state.dataError != null) {
                                "Unable to Load Matches"
                            } else if (state.selectedHomeFilter == HomeQuickFilter.ALL) {
                                "No Open Matches Right Now"
                            } else {
                                "No Open ${state.selectedHomeFilter.label} Matches"
                            },
                            description = if (state.isDataLoading) {
                                "Fetching live tournaments from the server."
                            } else if (state.dataError != null) {
                                state.dataError
                            } else if (state.selectedHomeFilter == HomeQuickFilter.ALL) {
                                "No published upcoming tournaments are available yet. Check back soon."
                            } else {
                                "Try another mode or show all available upcoming matches."
                            },
                            actionLabel = if (state.selectedHomeFilter != HomeQuickFilter.ALL) {
                                "Show All"
                            } else null,
                            onActionClick = if (state.selectedHomeFilter != HomeQuickFilter.ALL) {
                                { onSelectHomeFilter(HomeQuickFilter.ALL) }
                            } else null
                        )
                    }
                } else {
                    items(availableTournaments, key = { it.id }) { tournament ->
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
                            showFeaturedBadge = false,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }

    joinDialogResult?.let { res ->
        RegistrationResultDialog(
            result = res,
            onDismiss = { joinDialogResult = null }
        )
    }
}
