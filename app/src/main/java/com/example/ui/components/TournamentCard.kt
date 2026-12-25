package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.GameMode
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.Tournament
import com.example.data.model.TournamentStatus
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.theme.ObsidianBlack
import java.text.NumberFormat
import java.util.Locale

/**
 * Universal Free Fire Tournament Match Card (BR / CS / LONE WOLF).
 * Portrait vertical card with 20dp corners, top visual header with gradient fade,
 * mode-specific badges and metrics grid, capacity progress strip, and capsule action row.
 */
@Composable
fun TournamentCard(
    tournament: Tournament,
    onViewDetails: (String) -> Unit,
    modifier: Modifier = Modifier,
    isJoined: Boolean = false,
    onJoinClick: ((String) -> Unit)? = null,
    showFeaturedBadge: Boolean = false
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(tournament.imageRes)
    } else null

    val fillRatio = (tournament.filledSlots.toFloat() / tournament.totalSlots.coerceAtLeast(1))
        .coerceIn(0f, 1f)

    val formattedPrize = remember(tournament.prizePool) {
        NumberFormat.getNumberInstance(Locale.US).format(tournament.prizePool)
    }

    // Mode-specific sub-format label
    val modePillLabel = remember(tournament) {
        when (tournament.gameMode) {
            GameMode.BR -> "BR • ${tournament.matchType.label}"
            GameMode.CS -> {
                val teamSize = if (tournament.specialFormat == SpecialFormat.SIX_VS_SIX) "6v6" else "4v4"
                "CS • $teamSize"
            }
            GameMode.LW -> {
                val format = if (tournament.matchType == MatchType.SOLO) "1v1" else "2v2"
                "LONE WOLF • $format"
            }
        }
    }

    // Mode-specific header tag
    val metaTag = remember(tournament) {
        val ruleSuffix = if (tournament.matchRule == MatchRule.ONLY_HEADSHOT) " • Headshot" else ""
        when (tournament.gameMode) {
            GameMode.BR -> "${tournament.mapName} • Custom$ruleSuffix"
            GameMode.CS -> {
                val teamSize = if (tournament.specialFormat == SpecialFormat.SIX_VS_SIX) "6v6" else "4v4"
                "BO7 • $teamSize • ${tournament.mapName}$ruleSuffix"
            }
            GameMode.LW -> {
                val format = if (tournament.matchType == MatchType.SOLO) "1v1" else "2v2"
                "$format • ${tournament.mapName}$ruleSuffix"
            }
        }
    }

    // Status pill label & style
    val statusText = when {
        tournament.status == TournamentStatus.LIVE -> "LIVE"
        tournament.status == TournamentStatus.COMPLETED -> "ENDED"
        tournament.status == TournamentStatus.CANCELLED -> "CANCELLED"
        tournament.isFull -> "FULL"
        tournament.availableSlots <= 5 -> "STARTING SOON"
        else -> "OPEN"
    }
    val statusBgColor = when {
        tournament.status == TournamentStatus.LIVE || tournament.availableSlots <= 5 && tournament.status == TournamentStatus.UPCOMING && !tournament.isFull -> CrimsonRed
        tournament.status == TournamentStatus.COMPLETED || tournament.status == TournamentStatus.CANCELLED -> ObsidianBlack.copy(alpha = 0.85f)
        tournament.isFull -> ObsidianBlack.copy(alpha = 0.85f)
        else -> ObsidianBlack.copy(alpha = 0.78f)
    }

    // 3rd column metric adapts strictly per mode
    val thirdMetricLabel = when (tournament.gameMode) {
        GameMode.BR -> "PER KILL"
        GameMode.CS -> "BONUS"
        GameMode.LW -> "FORMAT"
    }
    val thirdMetricValue = when (tournament.gameMode) {
        GameMode.BR -> "₹${(tournament.prizePool / (tournament.totalSlots * 4)).coerceAtLeast(10)}"
        GameMode.CS -> "Win Bonus"
        GameMode.LW -> "Win Bonus"
    }

    val canJoin = !isJoined && tournament.status == TournamentStatus.UPCOMING && !tournament.isFull
    val primaryCtaText = when {
        isJoined -> "Joined"
        tournament.status == TournamentStatus.COMPLETED -> "Ended"
        tournament.status == TournamentStatus.CANCELLED -> "Cancelled"
        tournament.status == TournamentStatus.LIVE -> "Live"
        tournament.isFull -> "Full"
        else -> "Join"
    }

    val cardBorderColor = if (HyperTheme.colors.isDark) {
        HyperTheme.colors.subtleDivider
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onViewDetails(tournament.id) }
            .testTag("tournament_card_${tournament.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. TOP BANNER (Visual Header ~1.9-2.2:1 ratio with dark bottom fade)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(142.dp)
                    .background(ObsidianBlack)
            ) {
                AsyncImage(
                    model = tournament.imageRes,
                    contentDescription = tournament.title,
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Dark bottom gradient fade for crisp legibility
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ObsidianBlack.copy(alpha = 0.25f),
                                    Color.Transparent,
                                    ObsidianBlack.copy(alpha = 0.88f)
                                )
                            )
                        )
                )

                // Top-left pill badge: Mode + sub-format
                HyperBadge(
                    text = modePillLabel.uppercase(),
                    backgroundColor = ObsidianBlack.copy(alpha = 0.82f),
                    contentColor = IceWhite,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                )

                // Top-right pill badge: Status
                HyperBadge(
                    text = statusText,
                    backgroundColor = statusBgColor,
                    contentColor = IceWhite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                )

                // Mode-specific / Featured subtle bottom-left overlay tag
                when {
                    tournament.gameMode == GameMode.LW -> {
                        HyperBadge(
                            text = "WINNER TAKE ALL",
                            backgroundColor = CrimsonRed,
                            contentColor = IceWhite,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    showFeaturedBadge -> {
                        HyperBadge(
                            text = "FEATURED",
                            backgroundColor = CrimsonRed,
                            contentColor = IceWhite,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // 2. COMPACT CARD BODY
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header Row: 1-line title + subtle map/format tag
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tournament.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = metaTag,
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Key Metrics Grid (3 clean columns, no clutter)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CardMetricColumn(
                        label = "PRIZE POOL",
                        value = "₹$formattedPrize",
                        valueColor = CrimsonRed,
                        alignment = Alignment.Start,
                        modifier = Modifier.weight(1f)
                    )
                    CardMetricColumn(
                        label = "ENTRY FEE",
                        value = if (tournament.entryFee == 0) "Free" else "₹${tournament.entryFee}",
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        alignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    )
                    CardMetricColumn(
                        label = thirdMetricLabel,
                        value = thirdMetricValue,
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        alignment = Alignment.End,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Capacity & Timing Strip
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    LinearProgressIndicator(
                        progress = { fillRatio },
                        color = if (tournament.isFull) HyperTheme.colors.coralTint else CrimsonRed,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${tournament.filledSlots}/${tournament.totalSlots} Joined",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = tournament.scheduleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = HyperTheme.colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Action Row: Outlined "Details" + Solid "Join" / "Joined" capsule buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onViewDetails(tournament.id) },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, cardBorderColor),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("view_details_${tournament.id}")
                    ) {
                        Text(
                            text = "Details",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = {
                            if (canJoin && onJoinClick != null) {
                                onJoinClick(tournament.id)
                            } else {
                                onViewDetails(tournament.id)
                            }
                        },
                        enabled = canJoin || (!isJoined && tournament.status == TournamentStatus.LIVE),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CrimsonRed,
                            contentColor = IceWhite,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = if (isJoined) CrimsonRed else HyperTheme.colors.mutedText
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("join_tournament_${tournament.id}")
                    ) {
                        Text(
                            text = primaryCtaText,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardMetricColumn(
    label: String,
    value: String,
    valueColor: Color,
    alignment: Alignment.Horizontal,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = alignment) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = HyperTheme.colors.mutedText,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            textAlign = when (alignment) {
                Alignment.CenterHorizontally -> TextAlign.Center
                Alignment.End -> TextAlign.End
                else -> TextAlign.Start
            }
        )
    }
}

@Composable
fun RegistrationResultDialog(
    result: RegistrationResult,
    onDismiss: () -> Unit
) {
    val isSuccess = result is RegistrationResult.Success
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        icon = {
            Icon(
                imageVector = if (isSuccess) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = CrimsonRed,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = if (isSuccess) "Registration Confirmed" else "Registration Failed",
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Text(
                text = when (result) {
                    is RegistrationResult.Success -> buildString {
                        val r = result.registration
                        append("Your slot has been confirmed in My Matches.")
                        r.slotNumber?.let { append("\nSlot: #${it.toString().padStart(2, '0')}") }
                        append("\nFee Paid: ${if (r.entryFeePaid <= 0) "Free (₹0)" else "₹${r.entryFeePaid}"}")
                        r.transactionReference?.let { append("\nTX Ref: $it") }
                        r.playerIgn?.let { append("\nIGN: $it") }
                        r.teamName?.let { append("\nTeam: $it") }
                    }
                    is RegistrationResult.Failure -> result.reason
                },
                style = MaterialTheme.typography.bodyMedium,
                color = HyperTheme.colors.mutedText
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = CircleShape) {
                Text("OK", color = CrimsonRed, style = MaterialTheme.typography.labelLarge)
            }
        }
    )
}
