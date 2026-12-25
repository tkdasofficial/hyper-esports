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
import com.example.data.mock.MockDataSource
import com.example.data.model.HomeAdBanner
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
    onJoinTournament: (String) -> RegistrationResult
) {
    if (state.isSearchActive) return

    val context = LocalContext.current
    var joinDialogResult by remember { mutableStateOf<RegistrationResult?>(null) }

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

    val adBanner = MockDataSource.homeAdBanner

    val handleBannerAction: () -> Unit = {
        val ext = adBanner.externalUrl?.trim()
        val internal = adBanner.internalRoute?.trim()
        when {
            !ext.isNullOrEmpty() && (ext.startsWith("http://") || ext.startsWith("https://")) -> {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(ext))
                    context.startActivity(intent)
                }
            }
            !internal.isNullOrEmpty() -> onAdRedirect(internal)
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

                // 2. 16:9 Advertising Banner directly below the filters
                item(key = "home_ad_banner") {
                    HomeAdvertisingBanner(
                        banner = adBanner,
                        onActionClick = handleBannerAction,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                // 3. Clean flat list of strictly Upcoming, slot-available matches
                if (availableTournaments.isEmpty()) {
                    item(key = "home_empty") {
                        HyperEmptyState(
                            icon = Icons.Outlined.SportsEsports,
                            title = if (state.selectedHomeFilter == HomeQuickFilter.ALL) {
                                "No Open Matches Right Now"
                            } else {
                                "No Open ${state.selectedHomeFilter.label} Matches"
                            },
                            description = if (state.selectedHomeFilter == HomeQuickFilter.ALL) {
                                "All upcoming slots are currently booked. Check back soon for new lobbies."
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
                            onJoinClick = { id -> joinDialogResult = onJoinTournament(id) },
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

/**
 * 16:9 Advertising / Sponsored Banner with artwork, text, and capsule CTA button.
 * Supports both external URLs (ACTION_VIEW) and internal app route redirects.
 */
@Composable
private fun HomeAdvertisingBanner(
    banner: HomeAdBanner,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(banner.imageRes)
    } else null

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ObsidianBlack,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clickable(role = Role.Button, onClick = onActionClick)
            .testTag("home_ad_banner")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = banner.imageRes,
                contentDescription = banner.title,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Scrim for crisp white copy over artwork
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                ObsidianBlack.copy(alpha = 0.22f),
                                ObsidianBlack.copy(alpha = 0.18f),
                                ObsidianBlack.copy(alpha = 0.90f)
                            )
                        )
                    )
            )

            // Top-left AD badge
            HyperBadge(
                text = banner.badgeText,
                backgroundColor = ObsidianBlack.copy(alpha = 0.78f),
                contentColor = IceWhite,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
            )

            // Bottom overlay: headline, subtitle, and capsule redirect button
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = banner.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = IceWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = banner.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = IceWhite.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onActionClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonRed,
                        contentColor = IceWhite
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("home_ad_banner_cta")
                ) {
                    Text(
                        text = banner.buttonLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}
