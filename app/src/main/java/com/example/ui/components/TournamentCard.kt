package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.GameMode
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.Tournament
import com.example.data.model.TournamentStatus
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.PureBlack
import com.example.ui.theme.PureWhite
import java.text.NumberFormat
import java.util.Locale

/**
 * Blueprint-matched Free Fire Tournament Card:
 * - Chamfered beveled outer frame (`14.dp` diagonal top-left & bottom-right cuts)
 * - Left: Square rounded thumbnail + compact schedule pill below
 * - Right: Inline micro badges (`BR`, `SQUAD`, `BERMUDA`) + bold-italic headline + subtitle
 *          + technical gradient rule + 2-column Prize Pool / Entry Fee metrics + chevron
 * - Bottom recessed strip: default slot bar + copy Match ID + parallelogram CTA,
 *   OR customFooter slot (used by My Matches for room creds, countdown, or results grid).
 */
@Composable
fun TournamentCard(
    tournament: Tournament,
    onViewDetails: (String) -> Unit,
    modifier: Modifier = Modifier,
    isJoined: Boolean = false,
    onJoinClick: ((String) -> Unit)? = null,
    onCopyMatchId: ((String) -> Unit)? = null,
    showFeaturedBadge: Boolean = false,
    customFooter: (@Composable () -> Unit)? = null
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(tournament.imageRes)
    } else null

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val fillRatio = (tournament.filledSlots.toFloat() / tournament.totalSlots.coerceAtLeast(1))
        .coerceIn(0f, 1f)

    val formattedPrize = remember(tournament.prizePool) {
        NumberFormat.getNumberInstance(Locale("en", "IN")).format(tournament.prizePool)
    }

    val matchIdCode = remember(tournament.id) {
        tournament.id.take(8).uppercase()
    }

    val formatLabel = remember(tournament) {
        when (tournament.gameMode) {
            GameMode.CS -> when (tournament.specialFormat) {
                SpecialFormat.SIX_VS_SIX -> "6V6"
                SpecialFormat.ONE_VS_ONE -> "1V1"
                SpecialFormat.TWO_VS_TWO -> "2V2"
                SpecialFormat.STANDARD -> tournament.matchType.label.uppercase()
            }
            GameMode.LW -> when (tournament.specialFormat) {
                SpecialFormat.ONE_VS_ONE -> "1V1"
                SpecialFormat.TWO_VS_TWO -> "2V2"
                else -> if (tournament.matchType == MatchType.SOLO) "1V1" else "2V2"
            }
            GameMode.BR -> tournament.matchType.label.uppercase()
        }
    }

    val headline = remember(tournament, formatLabel) {
        "${tournament.gameMode.code} $formatLabel"
    }

    val subtitle = remember(tournament) {
        if (tournament.matchRule == MatchRule.ONLY_HEADSHOT) {
            "Only Headshot • ${tournament.title}"
        } else {
            tournament.title
        }
    }

    val canJoin = !isJoined &&
        tournament.status == TournamentStatus.UPCOMING &&
        tournament.registrationOpen &&
        !tournament.isFull
    val ctaText = when {
        isJoined -> "JOINED"
        tournament.status == TournamentStatus.COMPLETED -> "VIEW"
        tournament.status == TournamentStatus.CANCELLED -> "CLOSED"
        tournament.status == TournamentStatus.LIVE -> "LIVE"
        !tournament.registrationOpen -> "CLOSED"
        tournament.isFull -> "FULL"
        else -> "JOIN NOW"
    }

    val borderColor = when {
        tournament.status == TournamentStatus.LIVE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
        showFeaturedBadge -> HyperTheme.colors.supportingText.copy(alpha = 0.55f)
        else -> HyperTheme.colors.subtleDivider
    }

    ChamferedFrameSurface(
        modifier = modifier,
        cutSize = 14.dp,
        borderColor = borderColor,
        containerColor = HyperTheme.colors.cardSurface,
        onClick = { onViewDetails(tournament.id) },
        testTag = "tournament_card_${tournament.id}"
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Main Upper Content Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                // Left Column: Square Thumbnail + Schedule Pill
                Column(
                    modifier = Modifier.width(88.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(HyperTheme.colors.deepSurface)
                            .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(10.dp))
                    ) {
                        AsyncImage(
                            model = tournament.imageRes,
                            contentDescription = tournament.title,
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (tournament.status == TournamentStatus.LIVE) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(5.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(PureWhite)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "LIVE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        fontSize = 8.sp
                                    ),
                                    color = PureBlack
                                )
                            }
                        } else if (showFeaturedBadge) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(5.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(PureWhite)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "TOP",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        fontSize = 8.sp
                                    ),
                                    color = PureBlack
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(HyperTheme.colors.deepSurface)
                            .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CalendarToday,
                            contentDescription = null,
                            tint = HyperTheme.colors.mutedText,
                            modifier = Modifier.size(9.dp)
                        )
                        Text(
                            text = tournament.scheduleText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = HyperTheme.colors.supportingText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right Column: Badges + Headline + Subtitle + Gradient Rule + Prize/Entry Split
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Badges row + chevron
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MicroTagBadge(text = tournament.gameMode.code, inverted = true)
                            MicroTagBadge(
                                text = formatLabel,
                                inverted = false,
                                textColor = MaterialTheme.colorScheme.onSurface
                            )
                            MicroTagBadge(
                                text = tournament.mapName,
                                inverted = false,
                                textColor = HyperTheme.colors.supportingText,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "View details",
                            tint = HyperTheme.colors.mutedText,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Headline + 1-line subtitle
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 18.sp,
                                letterSpacing = (-0.2).sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.5.sp
                            ),
                            color = HyperTheme.colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    GradientHorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    // 2-Column Metric Split: Prize Pool | Entry Fee
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "PRIZE POOL",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.9.sp
                                ),
                                color = HyperTheme.colors.mutedText,
                                maxLines = 1
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.EmojiEvents,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "₹$formattedPrize",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontFeatureSettings = "tnum",
                                        fontSize = 14.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .padding(horizontal = 10.dp)
                                .fillMaxHeight()
                                .width(1.dp)
                                .background(HyperTheme.colors.subtleDivider)
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "ENTRY FEE",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.9.sp
                                ),
                                color = HyperTheme.colors.mutedText,
                                maxLines = 1
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ConfirmationNumber,
                                    contentDescription = null,
                                    tint = HyperTheme.colors.supportingText,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (tournament.entryFee == 0) "FREE" else "₹${tournament.entryFee}",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontFeatureSettings = "tnum",
                                        fontSize = 14.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Recessed Footer Strip
            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
            if (customFooter != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HyperTheme.colors.deepSurface.copy(alpha = 0.85f))
                ) {
                    customFooter()
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HyperTheme.colors.deepSurface.copy(alpha = 0.85f))
                        .padding(start = 12.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Left: Slots progress bar + count + copy match ID
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = { fillRatio },
                                color = if (tournament.isFull) HyperTheme.colors.mutedText
                                else MaterialTheme.colorScheme.primary,
                                trackColor = HyperTheme.colors.elevatedSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(CircleShape)
                            )
                            Text(
                                text = "${tournament.filledSlots}/${tournament.totalSlots}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Black,
                                    fontStyle = FontStyle.Italic,
                                    fontFeatureSettings = "tnum",
                                    fontSize = 10.5.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(role = Role.Button) {
                                    clipboard.setText(AnnotatedString(matchIdCode))
                                    onCopyMatchId?.invoke(matchIdCode)
                                }
                                .padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy Match ID",
                                tint = HyperTheme.colors.mutedText,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = "COPY ID #$matchIdCode",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = HyperTheme.colors.mutedText,
                                maxLines = 1
                            )
                        }
                    }

                    // Right: Slanted Parallelogram CTA
                    ParallelogramButton(
                        text = ctaText,
                        enabled = true,
                        containerColor = if (canJoin) MaterialTheme.colorScheme.primary
                        else HyperTheme.colors.elevatedSurface,
                        contentColor = if (canJoin) MaterialTheme.colorScheme.onPrimary
                        else if (isJoined) MaterialTheme.colorScheme.onSurface
                        else HyperTheme.colors.supportingText,
                        visualHeight = 34.dp,
                        slant = 9.dp,
                        onClick = {
                            if (canJoin && onJoinClick != null) {
                                onJoinClick(tournament.id)
                            } else {
                                onViewDetails(tournament.id)
                            }
                        },
                        testTag = "join_tournament_${tournament.id}"
                    )
                }
            }
        }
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
        shape = RoundedCornerShape(16.dp),
        containerColor = HyperTheme.colors.cardSurface,
        icon = {
            Icon(
                imageVector = if (isSuccess) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = if (isSuccess) "REGISTRATION CONFIRMED" else "REGISTRATION FAILED",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic
                ),
                color = MaterialTheme.colorScheme.onSurface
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
                color = HyperTheme.colors.supportingText
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = RoundedCornerShape(8.dp)) {
                Text(
                    "OK",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black)
                )
            }
        }
    )
}
