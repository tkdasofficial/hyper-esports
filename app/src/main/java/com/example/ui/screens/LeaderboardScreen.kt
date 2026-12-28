package com.example.ui.screens

import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.components.LeaderboardSkeleton
import com.example.ui.components.MicroTagBadge
import com.example.ui.components.formatInr
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState

/**
 * Leaderboard screen matching the web blueprint:
 * - Primary header (`Leaderboard`)
 * - Category filter chips (`Overall`, `Solo`, `Duo`, `Squad`)
 * - Top 3 Championship Podium (`#2 | #1 | #3` beveled chamfered cards)
 * - Personal Standing Strip (when current user is ranked)
 * - Structured Standings Table (`RANK | PLAYER | PTS | EARNINGS`)
 */
@Composable
fun LeaderboardScreen(
    state: HyperUiState,
    entries: List<LeaderboardEntry>,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSelectCategory: (LeaderboardCategory) -> Unit
) {
    val top3 = remember(entries) { entries.take(3) }
    val first = top3.find { it.rank == 1 } ?: top3.getOrNull(0)
    val second = top3.find { it.rank == 2 } ?: top3.getOrNull(1)
    val third = top3.find { it.rank == 3 } ?: top3.getOrNull(2)
    val currentUserEntry = remember(entries) { entries.find { it.isCurrentUser } }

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

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 900.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LeaderboardCategory.entries.forEach { category ->
                            HyperCapsuleChip(
                                label = category.label,
                                selected = state.leaderboardCategory == category,
                                onClick = { onSelectCategory(category) },
                                testTag = "leaderboard_filter_${category.name.lowercase()}"
                            )
                        }
                    }
                }

                if (entries.isEmpty() && (!state.isCoreLoaded || state.isLeaderboardLoading)) {
                    item(key = "leaderboard_skeleton") {
                        LeaderboardSkeleton(
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                fadeOutSpec = tween(140)
                            )
                        )
                    }
                } else if (entries.isEmpty()) {
                    item(key = "leaderboard_empty") {
                        HyperEmptyState(
                            icon = Icons.Filled.Person,
                            title = "No Rankings Yet",
                            description = "Verified tournament results will appear here once matches are completed.",
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .animateItem(
                                    fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                    fadeOutSpec = tween(140)
                                )
                        )
                    }
                } else {
                    // Top 3 Championship Podium (#2 | #1 | #3)
                    if (first != null && second != null && third != null) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 12.dp, bottom = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                PodiumCard(
                                    entry = second,
                                    place = 2,
                                    borderColor = HyperTheme.colors.rankSecond.copy(alpha = 0.6f),
                                    elevated = false,
                                    modifier = Modifier.weight(1f)
                                )
                                PodiumCard(
                                    entry = first,
                                    place = 1,
                                    borderColor = MaterialTheme.colorScheme.primary,
                                    elevated = true,
                                    modifier = Modifier.weight(1.12f)
                                )
                                PodiumCard(
                                    entry = third,
                                    place = 3,
                                    borderColor = HyperTheme.colors.rankThird.copy(alpha = 0.6f),
                                    elevated = false,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Personal Standing Strip
                    currentUserEntry?.let { me ->
                        item {
                            Surface(
                                shape = RoundedCornerShape(19.dp),
                                color = HyperTheme.colors.elevatedSurface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "RANK",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.9.sp
                                            ),
                                            color = HyperTheme.colors.mutedText
                                        )
                                        Text(
                                            text = "#${me.rank}",
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Black,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(28.dp)
                                            .background(HyperTheme.colors.subtleDivider)
                                    )

                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = me.playerName,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Black
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        MicroTagBadge(text = "YOU", inverted = true)
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "${me.points} PTS",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = HyperTheme.colors.supportingText
                                        )
                                        Text(
                                            text = formatInr(me.earnings),
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Black,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Structured Standings Table (virtualized for smooth scrolling on low-end devices)
                    item(key = "leaderboard_table_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .clip(RoundedCornerShape(topStart = 19.dp, topEnd = 19.dp))
                                .background(HyperTheme.colors.deepSurface)
                                .border(
                                    width = 1.dp,
                                    color = HyperTheme.colors.subtleDivider,
                                    shape = RoundedCornerShape(topStart = 19.dp, topEnd = 19.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "RANK",
                                    style = tableHeaderStyle(),
                                    color = HyperTheme.colors.mutedText,
                                    modifier = Modifier.width(46.dp)
                                )
                                Text(
                                    text = "PLAYER",
                                    style = tableHeaderStyle(),
                                    color = HyperTheme.colors.mutedText,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "PTS",
                                    style = tableHeaderStyle(),
                                    color = HyperTheme.colors.mutedText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(52.dp)
                                )
                                Text(
                                    text = "EARNINGS",
                                    style = tableHeaderStyle(),
                                    color = HyperTheme.colors.mutedText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(82.dp)
                                )
                            }
                        }
                    }

                    itemsIndexed(
                        items = entries,
                        key = { _, entry -> "lb_${entry.rank}_${entry.playerName}_${entry.username}" },
                        contentType = { _, _ -> "leaderboard_row" }
                    ) { idx, entry ->
                        val isLast = idx == entries.lastIndex
                        val rowShape = if (isLast) {
                            RoundedCornerShape(bottomStart = 19.dp, bottomEnd = 19.dp)
                        } else {
                            RoundedCornerShape(0.dp)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .clip(rowShape)
                                .background(HyperTheme.colors.cardSurface)
                                .border(1.dp, HyperTheme.colors.subtleDivider, rowShape)
                        ) {
                            StandingsRow(entry = entry)
                            if (!isLast) {
                                HorizontalDivider(
                                    thickness = 1.dp,
                                    color = HyperTheme.colors.elevatedSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PodiumCard(
    entry: LeaderboardEntry,
    place: Int,
    borderColor: Color,
    elevated: Boolean,
    modifier: Modifier = Modifier
) {
    val initials = entry.playerName.trim().take(2).uppercase().ifEmpty { "P$place" }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(19.dp))
            .background(if (elevated) HyperTheme.colors.elevatedSurface else HyperTheme.colors.cardSurface)
            .border(
                width = if (elevated) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(19.dp)
            )
            .padding(horizontal = 8.dp, vertical = if (elevated) 16.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (elevated) {
            Icon(
                imageVector = Icons.Filled.EmojiEvents,
                contentDescription = "First place",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }

        Box(contentAlignment = Alignment.BottomCenter) {
            Box(
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .size(if (elevated) 54.dp else 44.dp)
                    .clip(CircleShape)
                    .background(if (elevated) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface)
                    .border(1.5.dp, borderColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Black
                    ),
                    color = if (elevated) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (elevated) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface)
                    .border(1.dp, borderColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$place",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (elevated) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Text(
            text = entry.playerName,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        Text(
            text = formatInr(entry.earnings),
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Black,
                fontFeatureSettings = "tnum",
                fontSize = if (elevated) 14.sp else 12.5.sp
            ),
            color = if (elevated) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText,
            maxLines = 1
        )

        Text(
            text = "${entry.points} PTS · ${entry.wins}W",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = HyperTheme.colors.mutedText,
            maxLines = 1
        )
    }
}

@Composable
private fun StandingsRow(entry: LeaderboardEntry) {
    val isMe = entry.isCurrentUser
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(if (isMe) HyperTheme.colors.elevatedSurface else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isMe) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (isMe) 11.dp else 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "#${entry.rank}",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    fontFeatureSettings = "tnum"
                ),
                color = when (entry.rank) {
                    1 -> MaterialTheme.colorScheme.onSurface
                    2 -> HyperTheme.colors.rankSecond
                    3 -> HyperTheme.colors.rankThird
                    else -> if (isMe) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText
                },
                modifier = Modifier.width(46.dp)
            )

            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(HyperTheme.colors.deepSurface)
                        .border(
                            1.dp,
                            if (entry.rank <= 3) HyperTheme.colors.supportingText else HyperTheme.colors.subtleDivider,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = entry.playerName.trim().take(2).uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Black,
                            fontSize = 9.5.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = entry.playerName,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isMe || entry.rank <= 3) FontWeight.Bold else FontWeight.SemiBold,
                                fontSize = 13.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isMe) {
                            MicroTagBadge(text = "YOU", inverted = true)
                        }
                    }
                    if (entry.username.isNotBlank()) {
                        Text(
                            text = "@${entry.username}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = HyperTheme.colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                text = "${entry.points}",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = HyperTheme.colors.supportingText,
                textAlign = TextAlign.End,
                modifier = Modifier.width(52.dp)
            )

            Text(
                text = formatInr(entry.earnings),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    fontFeatureSettings = "tnum",
                    fontSize = 13.sp
                ),
                color = if (entry.rank == 1 || isMe) MaterialTheme.colorScheme.onSurface
                else HyperTheme.colors.supportingText,
                textAlign = TextAlign.End,
                modifier = Modifier.width(82.dp)
            )
        }
    }
}

@Composable
private fun tableHeaderStyle() = MaterialTheme.typography.labelSmall.copy(
    fontSize = 9.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = 1.2.sp
)
