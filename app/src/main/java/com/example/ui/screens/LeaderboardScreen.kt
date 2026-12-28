package com.example.ui.screens

import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.supabase.formatLeaderboardPoints
import com.example.data.supabase.normalizeTop100OverallLeaderboard
import com.example.data.supabase.resolvePersonalLeaderboardStanding
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.components.LeaderboardSkeleton
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState

/**
 * Overall Top 100 Leaderboard screen in Obsidian Monochrome.
 * Preserves the existing primary header and bottom navigation bar untouched.
 * Middle content contains only compact horizontal capsule player cards sorted
 * by total points descending, the subtle "Showing Top 100 Players" caption,
 * and the fixed personal rank card anchored immediately above the bottom nav.
 */
@Composable
fun LeaderboardScreen(
    state: HyperUiState,
    entries: List<LeaderboardEntry>,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSelectCategory: (LeaderboardCategory) -> Unit = {}
) {
    val top100Entries = remember(entries) {
        normalizeTop100OverallLeaderboard(entries)
    }
    val personalStanding = remember(top100Entries, state.profile) {
        resolvePersonalLeaderboardStanding(
            entries = top100Entries,
            profile = state.profile,
            fallbackAvatarUrl = state.profile.avatarUrl
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        HyperPrimaryTopBar(
            title = "Leaderboard",
            unreadNotificationsCount = state.unreadNotificationsCount,
            onProfileClick = onOpenProfile,
            onNotificationsClick = onOpenNotifications,
            showSearch = false
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 900.dp)
                    .testTag("leaderboard_list"),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 8.dp,
                    bottom = 14.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (top100Entries.isEmpty() && (!state.isCoreLoaded || state.isLeaderboardLoading)) {
                    item(key = "leaderboard_skeleton") {
                        LeaderboardSkeleton(
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                fadeOutSpec = tween(140)
                            )
                        )
                    }
                } else if (top100Entries.isEmpty()) {
                    item(key = "leaderboard_empty") {
                        HyperEmptyState(
                            icon = Icons.Filled.Person,
                            title = "No Rankings Yet",
                            description = "Verified tournament results will appear here once matches are completed.",
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                fadeOutSpec = tween(140)
                            )
                        )
                    }
                } else {
                    items(
                        items = top100Entries,
                        key = { entry -> "lb_${entry.rank}_${entry.playerName}_${entry.username}" },
                        contentType = { "leaderboard_capsule_row" }
                    ) { entry ->
                        LeaderboardCapsuleCard(
                            rankLabel = entry.rank.toString(),
                            displayName = entry.playerName,
                            points = entry.points,
                            avatarUrl = entry.avatarUrl,
                            isCurrentUser = entry.isCurrentUser,
                            testTag = "leaderboard_row_${entry.rank}"
                        )
                    }

                    item(key = "leaderboard_footer_caption") {
                        Text(
                            text = "Showing Top 100 Players",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.2.sp
                            ),
                            color = HyperTheme.colors.mutedText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = 4.dp)
                                .testTag("leaderboard_footer_caption")
                        )
                    }
                }
            }
        }

        // Fixed personal rank card anchored immediately above the existing bottom navigation bar.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            LeaderboardCapsuleCard(
                rankLabel = personalStanding.rankLabel,
                displayName = personalStanding.displayName,
                points = personalStanding.points,
                avatarUrl = personalStanding.avatarUrl,
                isCurrentUser = true,
                testTag = "leaderboard_personal_card",
                modifier = Modifier.widthIn(max = 900.dp)
            )
        }
    }
}

@Composable
internal fun LeaderboardCapsuleCard(
    rankLabel: String,
    displayName: String,
    points: Int,
    avatarUrl: String?,
    isCurrentUser: Boolean,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isCurrentUser) {
        HyperTheme.colors.elevatedSurface
    } else {
        HyperTheme.colors.cardSurface
    }
    val borderColor = if (isCurrentUser) {
        HyperTheme.colors.supportingText.copy(alpha = 0.55f)
    } else {
        HyperTheme.colors.subtleDivider
    }
    val pointsText = formatLeaderboardPoints(points)

    Surface(
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Rank number (or "N/A" for unranked personal card)
            Text(
                text = rankLabel,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = if (isCurrentUser) MaterialTheme.colorScheme.onSurface
                else HyperTheme.colors.supportingText,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 28.dp)
            )

            // 2. Profile image/avatar with default fallback
            PlayerCapsuleAvatar(
                avatarUrl = avatarUrl,
                displayName = displayName
            )

            // 3. Player Display Name (never username)
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (isCurrentUser) FontWeight.Bold else FontWeight.SemiBold,
                    fontSize = 14.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            // 4. Right-aligned compact points group: "PTS  2,450"
            Text(
                text = pointsText,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    fontFeatureSettings = "tnum",
                    letterSpacing = 0.2.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun PlayerCapsuleAvatar(
    avatarUrl: String?,
    displayName: String
) {
    val cleanUrl = avatarUrl?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    val avatarContentDescription = "$displayName avatar"

    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(HyperTheme.colors.deepSurface)
            .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (cleanUrl != null) {
            SubcomposeAsyncImage(
                model = cleanUrl,
                contentDescription = avatarContentDescription,
                contentScale = ContentScale.Crop,
                loading = {
                    DefaultAvatarGlyph(contentDescription = null)
                },
                error = {
                    DefaultAvatarGlyph(contentDescription = null)
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            DefaultAvatarGlyph(contentDescription = avatarContentDescription)
        }
    }
}

@Composable
private fun DefaultAvatarGlyph(contentDescription: String?) {
    Icon(
        imageVector = Icons.Filled.Person,
        contentDescription = contentDescription,
        tint = HyperTheme.colors.mutedText,
        modifier = Modifier.size(18.dp)
    )
}
