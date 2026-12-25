package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MonetizationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Tournament
import com.example.data.model.TournamentMatch
import com.example.data.model.TournamentParticipantSlot
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperEmptyState
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun RegisteredMatchStateCard(
    tournament: Tournament,
    registration: TournamentRegistration,
    onCopied: (String) -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    when (tournament.status) {
        TournamentStatus.COMPLETED -> {
            val hasReward = registration.prizeEarned > 0
            val accent = if (hasReward) HyperTheme.colors.rewardGold else MaterialTheme.colorScheme.onSurface
            val border = if (hasReward) {
                HyperTheme.colors.rewardGold.copy(alpha = 0.55f)
            } else {
                HyperTheme.colors.subtleDivider
            }
            val rankText = registration.finalRank?.let { "#$it" } ?: "#-"
            val rewardText = "₹${formatTournamentRupees(registration.prizeEarned)}"

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, border),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("details_completed_result_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Your Match Result",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        registration.matchResultLabel?.let { label ->
                            HyperBadge(
                                text = label.uppercase(),
                                backgroundColor = if (hasReward) {
                                    HyperTheme.colors.rewardGold.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                contentColor = accent
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ResultStatCapsule(
                            icon = Icons.Outlined.EmojiEvents,
                            label = "Rank",
                            value = rankText,
                            accent = accent,
                            modifier = Modifier.weight(1f)
                        )
                        ResultStatCapsule(
                            icon = Icons.Outlined.MonetizationOn,
                            label = "Reward",
                            value = rewardText,
                            accent = accent,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    val hasExtraStats = registration.kills != null ||
                        registration.damageDealt != null ||
                        registration.headshots != null ||
                        registration.totalPoints != null ||
                        !registration.finalScore.isNullOrBlank() ||
                        registration.isBooyah ||
                        registration.isMvp
                    if (hasExtraStats) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (registration.isBooyah) {
                                HyperBadge(
                                    text = "BOOYAH",
                                    backgroundColor = HyperTheme.colors.rewardGold.copy(alpha = 0.18f),
                                    contentColor = HyperTheme.colors.rewardGold
                                )
                            }
                            if (registration.isMvp) {
                                HyperBadge(
                                    text = "MVP",
                                    backgroundColor = CrimsonRed.copy(alpha = 0.16f),
                                    contentColor = CrimsonRed
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            registration.kills?.let {
                                InlineStatChip("Kills", "$it")
                            }
                            registration.damageDealt?.let {
                                InlineStatChip("Dmg", "$it")
                            }
                            registration.headshots?.let {
                                InlineStatChip("HS", "$it")
                            }
                            registration.placementPoints?.let {
                                InlineStatChip("Place", "$it pts")
                            }
                            registration.totalPoints?.let {
                                InlineStatChip("Total", "$it pts")
                            }
                            registration.finalScore?.takeIf { it.isNotBlank() }?.let {
                                InlineStatChip("Score", it)
                            }
                        }
                    }

                    RegistrationSnapshotSummary(registration = registration)
                }
            }
        }

        TournamentStatus.CANCELLED -> Unit

        TournamentStatus.LIVE, TournamentStatus.UPCOMING -> {
            val roomIdValue = if (registration.isRoomPublished) {
                registration.roomId?.takeIf { it.isNotBlank() }
            } else null
            val passwordValue = if (registration.isRoomPublished) {
                registration.roomPassword?.takeIf { it.isNotBlank() }
            } else null

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (roomIdValue != null) {
                        CrimsonRed.copy(alpha = 0.55f)
                    } else {
                        HyperTheme.colors.subtleDivider
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("details_room_credentials_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Room Credentials",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        HyperBadge(
                            text = if (roomIdValue != null) "PUBLISHED" else "LOCKED",
                            backgroundColor = if (roomIdValue != null) {
                                CrimsonRed.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (roomIdValue != null) CrimsonRed else HyperTheme.colors.mutedText
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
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
                            testTag = "details_copy_room_id"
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
                            testTag = "details_copy_room_password"
                        )
                    }

                    RegistrationSnapshotSummary(registration = registration)
                }
            }
        }
    }
}

@Composable
private fun RegistrationSnapshotSummary(registration: TournamentRegistration) {
    HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val feeText = if (registration.entryFeePaid <= 0) {
            "Free (₹0)"
        } else {
            val splitParts = buildList {
                if (registration.paidFromDeposit > 0) add("Dep ₹${registration.paidFromDeposit}")
                if (registration.paidFromWinning > 0) add("Win ₹${registration.paidFromWinning}")
            }
            if (splitParts.isNotEmpty()) {
                "₹${formatTournamentRupees(registration.entryFeePaid)} (${splitParts.joinToString(" + ")})"
            } else {
                "₹${formatTournamentRupees(registration.entryFeePaid)}"
            }
        }
        SnapshotInfoRow("Your Slot", registration.slotNumber?.let { "#${it.toString().padStart(2, '0')}" } ?: "Assigned")
        SnapshotInfoRow("Fee Paid", feeText)
        registration.transactionReference?.let { SnapshotInfoRow("TX Ref", it) }
        val playerLabel = listOfNotNull(
            registration.playerIgn?.takeIf { it.isNotBlank() },
            registration.playerGameUid?.takeIf { it.isNotBlank() }?.let { "UID $it" }
        ).joinToString("  •  ")
        if (playerLabel.isNotBlank()) {
            SnapshotInfoRow("Player", playerLabel)
        }
        val teamLabel = listOfNotNull(
            registration.teamName?.takeIf { it.isNotBlank() },
            registration.teamCode?.takeIf { it.isNotBlank() }?.let { "($it)" }
        ).joinToString(" ")
        if (teamLabel.isNotBlank()) {
            SnapshotInfoRow("Team", teamLabel)
        }
    }
}

@Composable
private fun SnapshotInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = HyperTheme.colors.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun FreeFireSpecsCard(tournament: Tournament) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("freefire_specs_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    tint = CrimsonRed,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "${tournament.gameVersionLabel} Specs & Room Rules",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HyperBadge(
                    text = tournament.region.uppercase(),
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
                HyperBadge(
                    text = tournament.perspective.uppercase(),
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
                HyperBadge(
                    text = "${tournament.totalMatches} MATCH${if (tournament.totalMatches == 1) "" else "ES"}",
                    backgroundColor = CrimsonRed.copy(alpha = 0.14f),
                    contentColor = CrimsonRed
                )
            }

            SnapshotInfoRow("Device Policy", tournament.devicePolicy)
            SnapshotInfoRow("Organizer", tournament.organizerName)
            tournament.checkInText?.let { SnapshotInfoRow("Check-in Opens", it) }

            if (tournament.scoringFormat != null || tournament.killPoint != null || tournament.roundsToWin != null) {
                HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                Text(
                    text = "SCORING SYSTEM",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = HyperTheme.colors.mutedText
                )
                tournament.scoringFormat?.let { SnapshotInfoRow("Format", it) }
                tournament.killPoint?.let { SnapshotInfoRow("Per Kill", "$it pt${if (it == 1) "" else "s"}") }
                tournament.roundsToWin?.let { SnapshotInfoRow("Rounds to Win", "$it") }
                tournament.tiebreaker?.let { SnapshotInfoRow("Tiebreaker", it) }
                if (tournament.placementPoints.isNotEmpty()) {
                    val pointsText = tournament.placementPoints
                        .filter { it.second > 0 }
                        .joinToString("  •  ") { "#${it.first}: ${it.second}" }
                    if (pointsText.isNotBlank()) {
                        Text(
                            text = "Placement Pts — $pointsText",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (tournament.roomSettings.isNotEmpty()) {
                HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                Text(
                    text = "CUSTOM ROOM SETTINGS",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = HyperTheme.colors.mutedText
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    tournament.roomSettings.forEach { (key, value) ->
                        SnapshotInfoRow(key, value)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TournamentScheduleCard(matches: List<TournamentMatch>) {
    if (matches.isEmpty()) return

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tournament_schedule_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    tint = CrimsonRed,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Match Schedule (${matches.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            matches.forEachIndexed { idx, match ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${match.stageLabel} • ${match.title}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append("${match.mapName} • ${match.perspective}")
                                match.maxPlayers?.let { append(" • $it Players") }
                                append(" • ${match.scheduleText}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = HyperTheme.colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        match.winnerTeamName?.let { winner ->
                            Text(
                                text = "Winner: $winner",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = HyperTheme.colors.rewardGold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    HyperBadge(
                        text = match.status.uppercase(),
                        backgroundColor = if (match.status.equals("live", ignoreCase = true)) {
                            CrimsonRed.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (match.status.equals("live", ignoreCase = true)) {
                            CrimsonRed
                        } else {
                            HyperTheme.colors.mutedText
                        }
                    )
                }
                if (idx < matches.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = HyperTheme.colors.subtleDivider)
                }
            }
        }
    }
}

@Composable
private fun ResultStatCapsule(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = if (HyperTheme.colors.isDark) {
            MaterialTheme.colorScheme.background
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun InlineStatChip(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$label: ",
            style = MaterialTheme.typography.bodySmall,
            color = HyperTheme.colors.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun PrizeDistributionTabCard(tournament: Tournament) {
    if (tournament.prizeDistribution.isEmpty()) {
        HyperEmptyState(
            icon = Icons.Outlined.EmojiEvents,
            title = "Prize Breakdown Unavailable",
            description = "Prize distribution has not been configured for this tournament yet."
        )
        return
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("prize_distribution_tab_content")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Position",
                    style = MaterialTheme.typography.labelMedium,
                    color = HyperTheme.colors.mutedText
                )
                Text(
                    text = "Prize",
                    style = MaterialTheme.typography.labelMedium,
                    color = HyperTheme.colors.mutedText
                )
            }
            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)

            tournament.prizeDistribution.forEachIndexed { idx, slot ->
                val isFirst = idx == 0
                val prizeColor = if (isFirst) HyperTheme.colors.rewardGold else CrimsonRed
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isFirst) {
                                        HyperTheme.colors.rewardGold.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (isFirst) HyperTheme.colors.rewardGold else HyperTheme.colors.mutedText
                            )
                        }
                        Text(
                            text = slot.place,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isFirst) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "₹${formatTournamentRupees(slot.reward)}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = prizeColor
                    )
                }
                if (idx < tournament.prizeDistribution.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = HyperTheme.colors.subtleDivider)
                }
            }

            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Total Prize Pool",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "₹${formatTournamentRupees(tournament.prizePool)}",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = CrimsonRed
                )
            }
        }
    }
}

@Composable
internal fun PlayerSlotRowCard(slot: TournamentParticipantSlot) {
    val slotLabel = "Slot ${slot.slotNumber.toString().padStart(2, '0')}"
    val isSingle = slot.capacity == 1

    if (isSingle) {
        val member = slot.members.firstOrNull()
        val occupied = member != null
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = 1.dp,
                color = when {
                    member?.isCurrentUser == true -> CrimsonRed.copy(alpha = 0.75f)
                    else -> HyperTheme.colors.subtleDivider
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                member?.isCurrentUser == true -> CrimsonRed
                                occupied -> MaterialTheme.colorScheme.surfaceVariant
                                else -> MaterialTheme.colorScheme.background
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (occupied) Icons.Outlined.Person else Icons.Outlined.PersonOutline,
                        contentDescription = null,
                        tint = when {
                            member?.isCurrentUser == true -> IceWhite
                            occupied -> MaterialTheme.colorScheme.onSurface
                            else -> HyperTheme.colors.mutedText.copy(alpha = 0.5f)
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (occupied) member!!.ign else "Available",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (occupied) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (occupied) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                HyperTheme.colors.mutedText
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (member?.isCurrentUser == true) {
                            HyperBadge(
                                text = "YOU",
                                backgroundColor = CrimsonRed.copy(alpha = 0.16f),
                                contentColor = CrimsonRed
                            )
                        }
                    }
                    Text(
                        text = if (occupied) "$slotLabel  •  @${member!!.username}" else slotLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = HyperTheme.colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                HyperBadge(
                    text = if (occupied) "OCCUPIED" else "AVAILABLE",
                    backgroundColor = if (occupied) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (occupied) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        HyperTheme.colors.mutedText
                    }
                )
            }
        }
    } else {
        // Multi-player slot card (Duo / 2v2 / Squad / CS 6v6)
        val hasCurrentUser = slot.members.any { it.isCurrentUser }
        val statusText = when {
            slot.isEmpty -> "AVAILABLE"
            slot.isFull -> "FULL"
            else -> "${slot.members.size}/${slot.capacity} FILLED"
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = 1.dp,
                color = if (hasCurrentUser) CrimsonRed.copy(alpha = 0.7f) else HyperTheme.colors.subtleDivider
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (slot.isEmpty) {
                                slotLabel
                            } else {
                                "$slotLabel  •  ${slot.teamName ?: "Team ${slot.slotNumber}"}"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (slot.isEmpty) HyperTheme.colors.mutedText else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    HyperBadge(
                        text = statusText,
                        backgroundColor = when {
                            slot.isFull -> MaterialTheme.colorScheme.primaryContainer
                            slot.isPartial -> HyperTheme.colors.rewardGold.copy(alpha = 0.16f)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = when {
                            slot.isFull -> MaterialTheme.colorScheme.onPrimaryContainer
                            slot.isPartial -> HyperTheme.colors.rewardGold
                            else -> HyperTheme.colors.mutedText
                        }
                    )
                }

                if (slot.isEmpty) {
                    Text(
                        text = "${slot.capacity} player spots open",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.mutedText
                    )
                } else {
                    slot.members.forEachIndexed { idx, member ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (member.isCurrentUser) CrimsonRed else MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Person,
                                    contentDescription = null,
                                    tint = if (member.isCurrentUser) IceWhite else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = member.ign,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (member.isCurrentUser) {
                                HyperBadge(
                                    text = "YOU",
                                    backgroundColor = CrimsonRed.copy(alpha = 0.16f),
                                    contentColor = CrimsonRed
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = "@${member.username}",
                                style = MaterialTheme.typography.labelSmall,
                                color = HyperTheme.colors.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (idx < slot.members.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = HyperTheme.colors.subtleDivider.copy(alpha = 0.6f)
                            )
                        }
                    }

                    if (slot.isPartial) {
                        Text(
                            text = "${slot.openSpots} team position${if (slot.openSpots == 1) "" else "s"} available",
                            style = MaterialTheme.typography.labelSmall,
                            color = HyperTheme.colors.mutedText,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RulesTabCard(rules: List<String>) {
    if (rules.isEmpty()) {
        HyperEmptyState(
            icon = Icons.Outlined.Gavel,
            title = "No Rules Listed",
            description = "No specific rules have been configured for this tournament yet."
        )
        return
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rules_tab_content")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            rules.forEachIndexed { index, rule ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = rule,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (index < rules.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = HyperTheme.colors.subtleDivider)
                }
            }
        }
    }
}

internal fun formatTournamentRupees(amount: Int): String {
    val formatter = NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN"))
    return formatter.format(amount)
}
