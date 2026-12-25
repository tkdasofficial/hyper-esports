package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.ObsidianBlack
import com.example.ui.viewmodel.HyperUiState
import java.text.NumberFormat
import java.util.Locale

/**
 * Leaderboard screen.
 * - Standardized primary header: Profile LEFT, "Leaderboard" CENTER, Notification RIGHT.
 * - Horizontally scrollable capsule filter row.
 * - Sleek capsule ranking cards displaying ONLY:
 *   Ranking tag (1, 2, 3...), User Profile Icon, Game Name (IGN), and Winning Amount (₹).
 * - Tier styling: #1 Gold, #2 Silver, #3 Bronze, others normal.
 */
@Composable
fun LeaderboardScreen(
    state: HyperUiState,
    entries: List<LeaderboardEntry>,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSelectCategory: (LeaderboardCategory) -> Unit
) {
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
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

                if (entries.isEmpty()) {
                    com.example.ui.components.HyperEmptyState(
                        icon = Icons.Filled.Person,
                        title = "No Rankings Yet",
                        description = "Verified tournament results will appear here once matches are completed."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(entries, key = { "${it.category}_${it.rank}" }) { entry ->
                            LeaderboardCapsuleCard(entry = entry)
                        }
                        item { Spacer(modifier = Modifier.height(14.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LeaderboardCapsuleCard(entry: LeaderboardEntry) {
    val isDark = HyperTheme.colors.isDark
    val gold = HyperTheme.colors.rewardGold
    val silver = HyperTheme.colors.rankSilver
    val bronze = HyperTheme.colors.rankBronze

    val tierAccent: Color? = when (entry.rank) {
        1 -> gold
        2 -> silver
        3 -> bronze
        else -> null
    }

    val tierTint: Color = when {
        tierAccent != null -> tierAccent.copy(alpha = if (isDark) 0.10f else 0.08f)
        else -> Color.Transparent
    }

    val borderStroke = when {
        tierAccent != null -> BorderStroke(1.25.dp, tierAccent.copy(alpha = if (isDark) 0.7f else 0.65f))
        entry.isCurrentUser -> BorderStroke(1.25.dp, CrimsonRed.copy(alpha = 0.75f))
        else -> BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
    }

    val rankBg: Color = when {
        tierAccent != null -> tierAccent
        entry.isCurrentUser -> CrimsonRed
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val rankTextColor: Color = when {
        tierAccent != null -> if (isDark) ObsidianBlack else Color.White
        entry.isCurrentUser -> Color.White
        else -> HyperTheme.colors.mutedText
    }

    val avatarBg: Color = when {
        tierAccent != null -> tierAccent.copy(alpha = if (isDark) 0.16f else 0.14f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val avatarTint: Color = tierAccent ?: MaterialTheme.colorScheme.onSurface

    val amountColor: Color = when {
        tierAccent != null -> tierAccent
        entry.isCurrentUser -> CrimsonRed
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = borderStroke,
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(tierTint)
                .padding(start = 10.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Ranking Tag (e.g., 1, 2, 3...)
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(rankBg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${entry.rank}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = rankTextColor,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            // User Profile Icon
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(avatarBg)
                    .then(
                        if (tierAccent != null) {
                            Modifier.border(1.dp, tierAccent.copy(alpha = 0.45f), CircleShape)
                        } else Modifier
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = entry.playerName,
                    tint = avatarTint,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Game Name (IGN) only
            Text(
                text = entry.playerName,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (tierAccent != null || entry.isCurrentUser) {
                        FontWeight.Bold
                    } else {
                        FontWeight.SemiBold
                    }
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.width(12.dp))

            // Winning Amount (e.g., ₹42,500)
            Text(
                text = formatWinningAmount(entry.earnings),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = amountColor,
                maxLines = 1
            )
        }
    }
}

private fun formatWinningAmount(amount: Int): String {
    val formatter = NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN"))
    return "₹${formatter.format(amount)}"
}
