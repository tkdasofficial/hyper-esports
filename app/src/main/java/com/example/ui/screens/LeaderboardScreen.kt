package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontStyle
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
import com.example.ui.components.HyperPrimaryTopBar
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
                contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp),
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

                if (state.isDataLoading && entries.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                } else if (entries.isEmpty()) {
                    item {
                        HyperEmptyState(
                            icon = Icons.Filled.Person,
                            title = "No Rankings Yet",
                            description = "Verified tournament results will appear here once matches are completed.",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                } else {
                    // Top 3 Championship Podium (#2 | #1 | #3)
                    if (first != null && second != null && third != null) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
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
                                shape = RoundedCornerShape(12.dp),
                                color = HyperTheme.colors.elevatedSurface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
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
                                                fontStyle = FontStyle.Italic,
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
                                                fontStyle = FontStyle.Italic,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Structured Standings Table
                    item {
                        HyperGroupedCard(modifier = Modifier.padding(horizontal = 12.dp)) {
                            // Table Header
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(HyperTheme.colors.deepSurface)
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
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)

                            entries.forEachIndexed { idx, entry ->
                                StandingsRow(entry = entry)
                                if (idx < entries.lastIndex) {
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
    ChamferedFrameSurface(
        modifier = modifier,
        cutSize = 12.dp,
        borderColor = borderColor,
        containerColor = if (elevated) HyperTheme.colors.elevatedSurface else HyperTheme.colors.cardSurface,
        showBottomRightGlow = elevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = if (elevated) 16.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (elevated) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.EmojiEvents,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(10.dp)
                    )
                    Text(
                        text = "#1",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Black,
                            fontSize = 9.sp
                        ),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            } else {
                Text(
                    text = "#$place",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontFeatureSettings = "tnum"
                    ),
                    color = borderColor
                )
            }

            Box(
                modifier = Modifier
                    .size(if (elevated) 48.dp else 40.dp)
                    .clip(CircleShape)
                    .background(if (elevated) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface)
                    .border(1.dp, borderColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic
                    ),
                    color = if (elevated) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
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
                    fontStyle = FontStyle.Italic,
                    fontFeatureSettings = "tnum",
                    fontSize = if (elevated) 14.sp else 12.5.sp
                ),
                color = if (elevated) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText,
                maxLines = 1
            )

            Text(
                text = "${entry.points} PTS • ${entry.wins}W",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = HyperTheme.colors.mutedText,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StandingsRow(entry: LeaderboardEntry) {
    val isMe = entry.isCurrentUser
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(if (isMe) HyperTheme.colors.elevatedSurface else Color.Transparent)
            .height(IntrinsicSize.Min),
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
                    fontStyle = FontStyle.Italic,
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
                    fontStyle = FontStyle.Italic,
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
