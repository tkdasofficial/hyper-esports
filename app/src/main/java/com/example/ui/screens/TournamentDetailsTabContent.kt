package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Tournament
import com.example.data.model.TournamentParticipantSlot
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.MicroTagBadge
import com.example.ui.components.formatInr
import com.example.ui.theme.HyperTheme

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
            HyperGroupedCard(
                headerTitle = "Your Match Result",
                headerTrailing = {
                    registration.matchResultLabel?.let { label ->
                        MicroTagBadge(text = label, inverted = hasReward)
                    }
                },
                modifier = Modifier.testTag("details_completed_result_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetailsStatBox(
                        label = "RANK",
                        value = registration.finalRank?.let { "#$it" } ?: "—",
                        highlight = registration.finalRank == 1,
                        modifier = Modifier.weight(1f)
                    )
                    DetailsStatBox(
                        label = "KILLS",
                        value = registration.kills?.toString() ?: "—",
                        highlight = false,
                        modifier = Modifier.weight(1f)
                    )
                    DetailsStatBox(
                        label = "SCORE",
                        value = registration.finalScore
                            ?: registration.totalPoints?.toString()
                            ?: "—",
                        highlight = false,
                        modifier = Modifier.weight(1f)
                    )
                    DetailsStatBox(
                        label = "REWARD",
                        value = formatInr(registration.prizeEarned),
                        highlight = hasReward,
                        modifier = Modifier.weight(1.2f)
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                RegistrationSnapshotSummary(registration = registration)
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

            HyperGroupedCard(
                headerTitle = "Room Credentials",
                headerTrailing = {
                    MicroTagBadge(
                        text = if (roomIdValue != null) "PUBLISHED" else "LOCKED",
                        inverted = roomIdValue != null
                    )
                },
                modifier = Modifier.testTag("details_room_credentials_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DetailsRoomCredBox(
                        icon = Icons.Outlined.Tag,
                        label = "ROOM ID",
                        value = roomIdValue ?: "••••••••",
                        copyEnabled = roomIdValue != null,
                        onCopy = {
                            roomIdValue?.let {
                                clipboard.setText(AnnotatedString(it))
                                onCopied("Room ID copied")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("details_copy_room_id")
                    )
                    DetailsRoomCredBox(
                        icon = Icons.Outlined.Lock,
                        label = "PASSWORD",
                        value = passwordValue ?: "••••••",
                        copyEnabled = passwordValue != null,
                        onCopy = {
                            passwordValue?.let {
                                clipboard.setText(AnnotatedString(it))
                                onCopied("Password copied")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("details_copy_room_password")
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                RegistrationSnapshotSummary(registration = registration)
            }
        }
    }
}

@Composable
private fun DetailsStatBox(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlight) HyperTheme.colors.elevatedSurface else HyperTheme.colors.deepSurface)
            .border(1.dp, if (highlight) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f) else HyperTheme.colors.subtleDivider, RoundedCornerShape(10.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            ),
            color = HyperTheme.colors.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontFeatureSettings = "tnum"
            ),
            color = if (highlight) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText
        )
    }
}

@Composable
private fun DetailsRoomCredBox(
    icon: ImageVector,
    label: String,
    value: String,
    copyEnabled: Boolean,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HyperTheme.colors.deepSurface)
            .border(1.dp, if (copyEnabled) HyperTheme.colors.supportingText.copy(alpha = 0.5f) else HyperTheme.colors.subtleDivider, RoundedCornerShape(10.dp))
            .clickable(enabled = copyEnabled, role = Role.Button, onClick = onCopy)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (copyEnabled) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText,
            modifier = Modifier.size(16.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                ),
                color = HyperTheme.colors.mutedText
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontFeatureSettings = "tnum"
                ),
                color = if (copyEnabled) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (copyEnabled) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = "Copy $label",
                tint = HyperTheme.colors.supportingText,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun RegistrationSnapshotSummary(registration: TournamentRegistration) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val feeText = if (registration.entryFeePaid <= 0) "Free (₹0)" else formatInr(registration.entryFeePaid)
        SnapshotRow("Slot", registration.slotNumber?.let { "#${it.toString().padStart(2, '0')}" } ?: "Assigned")
        SnapshotRow("Fee Paid", feeText)
        registration.transactionReference?.let { SnapshotRow("TX Ref", it) }
        registration.playerIgn?.takeIf { it.isNotBlank() }?.let { ign ->
            SnapshotRow("Player", ign)
        }
        registration.teamName?.takeIf { it.isNotBlank() }?.let { team ->
            SnapshotRow("Team", team)
        }
    }
}

@Composable
private fun SnapshotRow(label: String, value: String) {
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
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = HyperTheme.colors.supportingText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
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

    val totalPool = tournament.prizePool.coerceAtLeast(1)

    HyperGroupedCard(
        headerTitle = "Prize Distribution",
        headerTrailing = {
            Text(
                text = formatInr(tournament.prizePool),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        modifier = Modifier.testTag("prize_distribution_tab_content")
    ) {
        tournament.prizeDistribution.forEachIndexed { idx, slot ->
            val isFirst = idx == 0
            val share = (slot.reward.toFloat() / totalPool).coerceIn(0f, 1f)
            val pct = (share * 100f).toInt()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isFirst) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface)
                        .border(1.dp, if (isFirst) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${idx + 1}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Black,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (isFirst) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.supportingText
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = slot.place,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = HyperTheme.colors.mutedText
                        )
                    }
                    LinearProgressIndicator(
                        progress = { share },
                        color = if (isFirst) MaterialTheme.colorScheme.primary else HyperTheme.colors.supportingText,
                        trackColor = HyperTheme.colors.elevatedSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                    )
                }

                Text(
                    text = formatInr(slot.reward),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (isFirst) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText
                )
            }
            if (idx < tournament.prizeDistribution.lastIndex) {
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
            }
        }
    }
}

@Composable
internal fun PlayerSlotRowCard(
    slot: TournamentParticipantSlot,
    showTeamView: Boolean = false
) {
    val slotNum = "#${slot.slotNumber.toString().padStart(2, '0')}"
    val hasCurrentUser = slot.members.any { it.isCurrentUser }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, if (hasCurrentUser) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f) else HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HyperTheme.colors.deepSurface.copy(alpha = 0.75f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (hasCurrentUser) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = slotNum,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (hasCurrentUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = when {
                        slot.isEmpty -> if (showTeamView) "Open Squad Slot" else "Open Slot"
                        showTeamView -> slot.teamName?.takeIf { it.isNotBlank() } ?: "Squad ${slot.slotNumber}"
                        else -> slot.teamName?.takeIf { it.isNotBlank() } ?: "Player Slot ${slot.slotNumber}"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    ),
                    color = if (slot.isEmpty) HyperTheme.colors.mutedText else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                MicroTagBadge(
                    text = "${slot.members.size}/${slot.capacity}",
                    inverted = slot.isFull
                )
            }

            if (slot.members.isNotEmpty()) {
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                slot.members.forEachIndexed { idx, member ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (member.isCurrentUser) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface)
                                .border(1.dp, if (member.isCurrentUser) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = member.ign.trim().take(2).uppercase().ifEmpty { "PL" },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Black,
                                    fontSize = 9.5.sp
                                ),
                                color = if (member.isCurrentUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = member.ign,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (member.isCurrentUser) {
                                    MicroTagBadge(text = "YOU", inverted = true)
                                }
                            }
                            Text(
                                text = "@${member.username}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = HyperTheme.colors.mutedText,
                                maxLines = 1
                            )
                        }
                    }
                    if (idx < slot.members.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                    }
                }
            }

            if (!slot.isFull && slot.openSpots > 0) {
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                Text(
                    text = "${slot.openSpots} open spot${if (slot.openSpots == 1) "" else "s"} remaining",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = HyperTheme.colors.mutedText,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
internal fun RulesTabCard(tournament: Tournament) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (tournament.description.isNotBlank()) {
            HyperGroupedCard(headerTitle = "Overview") {
                Text(
                    text = tournament.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.supportingText,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        if (tournament.rules.isEmpty()) {
            HyperEmptyState(
                icon = Icons.Outlined.Gavel,
                title = "No Rules Listed",
                description = "No specific rules have been configured for this tournament yet."
            )
        } else {
            HyperGroupedCard(
                headerTitle = "Rules & Regulations",
                modifier = Modifier.testTag("rules_tab_content")
            ) {
                tournament.rules.forEachIndexed { index, rule ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(HyperTheme.colors.deepSurface)
                                .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = (index + 1).toString().padStart(2, '0'),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum",
                                    fontSize = 9.5.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = rule,
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.supportingText,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (index < tournament.rules.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                    }
                }
            }
        }

        val scoringRows = buildList<Pair<String, String>> {
            tournament.scoringFormat?.let { add("Format" to it) }
            tournament.killPoint?.let { add("Kill Points" to "$it pt / kill") }
            tournament.roundsToWin?.let { add("Rounds to Win" to "$it") }
            tournament.tiebreaker?.let { add("Tiebreaker" to it) }
        }
        if (scoringRows.isNotEmpty() || tournament.placementPoints.isNotEmpty()) {
            HyperGroupedCard(headerTitle = "Scoring System") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    scoringRows.forEachIndexed { idx, (k, v) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = k.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.9.sp
                                ),
                                color = HyperTheme.colors.mutedText
                            )
                            Text(
                                text = v,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (idx < scoringRows.lastIndex || tournament.placementPoints.isNotEmpty()) {
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                        }
                    }
                    if (tournament.placementPoints.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "PLACEMENT POINTS",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.9.sp
                                ),
                                color = HyperTheme.colors.mutedText
                            )
                            Text(
                                text = tournament.placementPoints.joinToString(" • ") { (pos, pts) -> "#$pos: ${pts}pt" },
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = HyperTheme.colors.supportingText
                            )
                        }
                    }
                }
            }
        }

        // Compact Match Details 2-col spec grid (no room_settings!)
        HyperGroupedCard(headerTitle = "Match Details") {
            val specs = listOf(
                "Game" to tournament.gameVersionLabel,
                "Mode" to tournament.gameMode.displayName,
                "Format" to tournament.matchType.label,
                "Map" to tournament.mapName,
                "Region" to tournament.region,
                "Perspective" to tournament.perspective,
                "Device Policy" to tournament.devicePolicy,
                "Rule Set" to tournament.matchRule.label
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                specs.chunked(2).forEachIndexed { rowIdx, pair ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { (k, v) ->
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = k.uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.9.sp
                                    ),
                                    color = HyperTheme.colors.mutedText
                                )
                                Text(
                                    text = v,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                    if (rowIdx < (specs.size - 1) / 2) {
                        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                    }
                }
            }
        }
    }
}
