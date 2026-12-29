package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.example.data.dsu.LocalDsuRuntime
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.data.model.GameMode
import com.example.data.model.MatchType
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.Tournament
import com.example.data.model.TournamentStatus
import com.example.ui.theme.HyperTheme
import com.example.util.LocalPerformanceProfile
import java.util.Locale

private val TournamentCardShape = RoundedCornerShape(19.dp)
private val IstSuffixRegex = Regex("""\s*IST$""", RegexOption.IGNORE_CASE)
private val ScheduleRegex = Regex(
    """(\d{1,2})\s+([A-Za-z]{3}),?\s*(\d{1,2}):(\d{2})\s*(AM|PM)""",
    RegexOption.IGNORE_CASE
)

internal fun formatCompactCardSchedule(scheduleText: String): String {
    val match = ScheduleRegex.find(scheduleText)
    if (match != null) {
        val day = match.groupValues[1].padStart(2, '0')
        val month = match.groupValues[2].uppercase(Locale.US)
        var hours = match.groupValues[3].toIntOrNull() ?: 0
        val minutes = match.groupValues[4]
        val period = match.groupValues[5].uppercase(Locale.US)
        if (period == "PM" && hours != 12) hours += 12
        if (period == "AM" && hours == 12) hours = 0
        return "$day $month · ${hours.toString().padStart(2, '0')}:$minutes"
    }
    return scheduleText
        .replace(IstSuffixRegex, "")
        .replace(", ", " · ")
        .trim()
        .uppercase(Locale.US)
}

/**
 * Unified rounded Obsidian Monochrome Tournament Card matching `hyper-esports-web-ui`:
 * - Clean `19.dp` rounded dark card with `1.dp` hairline border (no separate black bottom strip)
 * - Upper 2-column grid:
 *   - Left: square rounded thumbnail (`12.dp`) + centered date/time capsule pill directly underneath
 *   - Right: bold uppercase short title (`BR SQUAD`), subtle subtitle, compact capsule pills,
 *     and `PRIZE POOL` + amount row
 * - Unified bottom row directly on card surface: sleek `5.dp` rounded progress bar + `filled/total`
 *   on left, flush corner-rounded (`topStart = 14.dp`) CTA button on right inside a `48.dp` touch target.
 */
@Composable
fun TournamentCard(
    tournament: Tournament,
    onViewDetails: (String) -> Unit,
    modifier: Modifier = Modifier,
    isJoined: Boolean = false,
    onJoinClick: ((String) -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") onCopyMatchId: ((String) -> Unit)? = null,
    showFeaturedBadge: Boolean = false,
    customFooter: (@Composable () -> Unit)? = null
) {
    val fillRatio = remember(tournament.filledSlots, tournament.totalSlots) {
        val raw = tournament.filledSlots.toFloat() / tournament.totalSlots.coerceAtLeast(1)
        if (tournament.filledSlots > 0) raw.coerceIn(0.08f, 1f) else 0f
    }

    val formattedPrize = remember(tournament.prizePool) {
        formatInrNumber(tournament.prizePool)
    }

    val typeBadge = remember(tournament) {
        when (tournament.gameMode) {
            GameMode.CS -> when (tournament.specialFormat) {
                SpecialFormat.SIX_VS_SIX -> "6V6"
                SpecialFormat.ONE_VS_ONE -> "1V1"
                SpecialFormat.TWO_VS_TWO -> "2V2"
                SpecialFormat.STANDARD -> tournament.matchType.label.uppercase(Locale.US)
            }
            GameMode.LW -> when (tournament.specialFormat) {
                SpecialFormat.ONE_VS_ONE -> "1V1"
                SpecialFormat.TWO_VS_TWO -> "2V2"
                else -> if (tournament.matchType == MatchType.SOLO) "1V1" else "2V2"
            }
            GameMode.BR -> tournament.matchType.label.uppercase(Locale.US)
        }
    }

    val shortTitle = remember(tournament.gameMode, typeBadge) {
        "${tournament.gameMode.code} $typeBadge".uppercase(Locale.US)
    }

    val compactSchedule = remember(tournament.scheduleText) {
        formatCompactCardSchedule(tournament.scheduleText)
    }

    val dsu = LocalDsuRuntime.current
    val joinBtnEl = dsu.element("tournament_card.join_button")
    val regsPaused = dsu.emergency("suspend_registrations") != null
    val iconEl = dsu.element("tournament_card.game_icon")
    val badgeEl = dsu.element("tournament_card.featured_badge")
    val scheduleEl = dsu.element("tournament_card.schedule_pill")
    val titleEl = dsu.element("tournament_card.title")
    val taglineEl = dsu.element("tournament_card.tagline")
    val modeEl = dsu.element("tournament_card.mode_pill")
    val formatEl = dsu.element("tournament_card.format_pill")
    val mapEl = dsu.element("tournament_card.map_pill")
    val prizeEl = dsu.element("tournament_card.prize_pool")
    val slotsEl = dsu.element("tournament_card.slots_progress")

    val canJoin = onJoinClick != null &&
        !isJoined &&
        !regsPaused &&
        joinBtnEl.isEnabled &&
        tournament.status == TournamentStatus.UPCOMING &&
        tournament.registrationOpen &&
        !tournament.isFull

    val entryLabel = if (tournament.entryFee <= 0) "FREE" else "₹${tournament.entryFee}"
    val ctaText = when {
        canJoin -> "$entryLabel · ${joinBtnEl.text("join_suffix", "JOIN")}"
        isJoined -> joinBtnEl.text("joined_label", "JOINED")
        tournament.status == TournamentStatus.COMPLETED -> joinBtnEl.text("view_label", "VIEW")
        tournament.status == TournamentStatus.CANCELLED -> joinBtnEl.text("closed_label", "CLOSED")
        tournament.status == TournamentStatus.LIVE -> badgeEl.text("live_label", "LIVE")
        !tournament.registrationOpen -> joinBtnEl.text("closed_label", "CLOSED")
        tournament.isFull -> joinBtnEl.text("full_label", "FULL")
        tournament.entryFee > 0 && tournament.status == TournamentStatus.UPCOMING -> "$entryLabel · ${joinBtnEl.text("view_label", "VIEW")}"
        else -> joinBtnEl.text("view_label", "VIEW")
    }

    val borderColor = when {
        tournament.status == TournamentStatus.LIVE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        showFeaturedBadge -> HyperTheme.colors.supportingText.copy(alpha = 0.45f)
        else -> HyperTheme.colors.subtleDivider
    }

    val badgeBg = if (HyperTheme.colors.isDark) {
        HyperTheme.colors.subtleDivider
    } else {
        HyperTheme.colors.elevatedSurface
    }

    val scheduleBg = if (HyperTheme.colors.isDark) {
        HyperTheme.colors.elevatedSurface
    } else {
        HyperTheme.colors.deepSurface
    }

    val cardShape = TournamentCardShape
    val cardInteractionSource = remember { MutableInteractionSource() }
    val ctaInteractionSource = remember { MutableInteractionSource() }
    val animate = LocalPerformanceProfile.current.enableComplexAnimations
    val animatedBorderColor = if (animate) {
        animateColorAsState(
            targetValue = borderColor,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS),
            label = "card_border"
        ).value
    } else borderColor
    val animatedFillRatio = if (animate) {
        animateFloatAsState(
            targetValue = fillRatio,
            animationSpec = HyperMotion.contentProgressSpec(),
            label = "card_fill_ratio"
        ).value
    } else fillRatio

    Surface(
        onClick = { onViewDetails(tournament.id) },
        interactionSource = cardInteractionSource,
        shape = cardShape,
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, animatedBorderColor),
        modifier = modifier
            .fillMaxWidth()
            .hyperPressScale(interactionSource = cardInteractionSource, pressedScale = 0.985f)
            .testTag("tournament_card_${tournament.id}")
    ) {
        if (customFooter != null) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Upper 2-column content area for cards with a custom footer (e.g. My Matches)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.width(84.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (iconEl.isVisible) {
                            TournamentThumbnailBox(
                                tournament = tournament,
                                showFeaturedBadge = showFeaturedBadge && badgeEl.isVisible,
                                liveBadgeLabel = badgeEl.text("live_label", "LIVE"),
                                topBadgeLabel = badgeEl.text("top_label", "TOP")
                            )
                        }
                        if (scheduleEl.isVisible) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TournamentSchedulePill(
                                compactSchedule = compactSchedule,
                                scheduleBg = scheduleBg
                            )
                        }
                    }

                    TournamentInfoColumn(
                        shortTitle = shortTitle,
                        tournament = tournament,
                        typeBadge = typeBadge,
                        badgeBg = badgeBg,
                        formattedPrize = formattedPrize,
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = 1.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(
                    thickness = 1.dp,
                    color = HyperTheme.colors.subtleDivider.copy(alpha = 0.8f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    customFooter()
                }
            }
        } else {
            // Exact geometric layout so the date/time pill sits dead-center vertically
            // between the bottom edge of the 84.dp logo and the top edge of the 5.dp slot bar,
            // while keeping the >= 48.dp CTA touch target without inflating row height.
            Layout(
                content = {
                    if (iconEl.isVisible) {
                        TournamentThumbnailBox(
                            tournament = tournament,
                            showFeaturedBadge = showFeaturedBadge && badgeEl.isVisible,
                            liveBadgeLabel = badgeEl.text("live_label", "LIVE"),
                            topBadgeLabel = badgeEl.text("top_label", "TOP")
                        )
                    } else {
                        Spacer(modifier = Modifier.size(0.dp))
                    }
                    if (scheduleEl.isVisible) {
                        TournamentSchedulePill(
                            compactSchedule = compactSchedule,
                            scheduleBg = scheduleBg
                        )
                    } else {
                        Spacer(modifier = Modifier.size(0.dp))
                    }
                    TournamentInfoColumn(
                        shortTitle = shortTitle,
                        tournament = tournament,
                        typeBadge = typeBadge,
                        badgeBg = badgeBg,
                        formattedPrize = formattedPrize,
                        showTitle = titleEl.isVisible,
                        showTagline = taglineEl.isVisible,
                        showModePill = modeEl.isVisible,
                        showFormatPill = formatEl.isVisible,
                        showMapPill = mapEl.isVisible,
                        showPrizePool = prizeEl.isVisible,
                        prizeLabel = prizeEl.text("label", "PRIZE POOL")
                    )
                    if (slotsEl.isVisible) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.semantics {
                            contentDescription = "${tournament.filledSlots} of ${tournament.totalSlots} slots filled"
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(HyperTheme.colors.subtleDivider.copy(alpha = 1f))
                        ) {
                            if (animatedFillRatio > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(animatedFillRatio)
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (tournament.isFull) HyperTheme.colors.mutedText
                                            else MaterialTheme.colorScheme.primary
                                        )
                                )
                            }
                        }
                        Text(
                            text = "${tournament.filledSlots}/${tournament.totalSlots}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Spacer(modifier = Modifier.size(0.dp))
                    }
                    // Flush bottom-right corner-rounded CTA with >= 48.dp touch target
                    if (!joinBtnEl.isVisible) {
                        Spacer(modifier = Modifier.size(0.dp))
                    } else Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 116.dp)
                            .hyperPressScale(interactionSource = ctaInteractionSource, pressedScale = 0.93f)
                            .clickable(
                                interactionSource = ctaInteractionSource,
                                indication = ripple(bounded = false),
                                role = Role.Button
                            ) {
                                if (canJoin && onJoinClick != null) {
                                    onJoinClick(tournament.id)
                                } else {
                                    onViewDetails(tournament.id)
                                }
                            }
                            .testTag("join_tournament_${tournament.id}"),
                        contentAlignment = Alignment.BottomEnd
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(topStart = 14.dp))
                                .background(
                                    if (canJoin) MaterialTheme.colorScheme.primary
                                    else HyperTheme.colors.elevatedSurface
                                )
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isJoined) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                text = ctaText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.25.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = when {
                                    canJoin -> MaterialTheme.colorScheme.onPrimary
                                    isJoined -> MaterialTheme.colorScheme.onSurface
                                    else -> HyperTheme.colors.supportingText
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { measurables, constraints ->
                val padHPx = 12.dp.roundToPx()
                val padTopPx = 12.dp.roundToPx()
                val colGapPx = 12.dp.roundToPx()
                val logoSizePx = 84.dp.roundToPx()
                val infoTopOffsetPx = 1.dp.roundToPx()
                val infoBottomGapPx = 10.dp.roundToPx()
                val slotToCtaGapPx = 12.dp.roundToPx()
                val barHeightPx = 5.dp.roundToPx()
                val visibleCtaHeightPx = 36.dp.roundToPx()
                val minScheduleGapPx = 6.dp.roundToPx()

                val cardWidth = constraints.maxWidth
                val logoPlaceable = measurables[0].measure(
                    Constraints.fixed(logoSizePx, logoSizePx)
                )
                val schedulePlaceable = measurables[1].measure(
                    Constraints(
                        minWidth = logoSizePx,
                        maxWidth = logoSizePx,
                        minHeight = 0,
                        maxHeight = constraints.maxHeight
                    )
                )
                val infoWidth = (cardWidth - padHPx * 2 - logoSizePx - colGapPx).coerceAtLeast(0)
                val infoPlaceable = measurables[2].measure(
                    Constraints(
                        minWidth = infoWidth,
                        maxWidth = infoWidth,
                        minHeight = 0,
                        maxHeight = constraints.maxHeight
                    )
                )
                val ctaPlaceable = measurables[4].measure(
                    constraints.copy(minWidth = 0, minHeight = 0)
                )
                val slotRowWidth = (cardWidth - padHPx - ctaPlaceable.width - slotToCtaGapPx).coerceAtLeast(0)
                val slotRowPlaceable = measurables[3].measure(
                    Constraints(
                        minWidth = slotRowWidth,
                        maxWidth = slotRowWidth,
                        minHeight = 0,
                        maxHeight = constraints.maxHeight
                    )
                )

                val logoY = padTopPx
                val logoBottom = logoY + logoPlaceable.height
                val infoY = padTopPx + infoTopOffsetPx
                val infoBottom = infoY + infoPlaceable.height

                val barCenterFromBottom = visibleCtaHeightPx / 2f
                val barTopFromBottom = (barCenterFromBottom + barHeightPx / 2f).roundToInt()

                val minHeightForSchedule =
                    logoBottom + schedulePlaceable.height + minScheduleGapPx * 2 + barTopFromBottom
                val slotTopFromBottom = (barCenterFromBottom + slotRowPlaceable.height / 2f).roundToInt()
                val minBottomClearance = maxOf(visibleCtaHeightPx, slotTopFromBottom)
                val minHeightForInfo = infoBottom + infoBottomGapPx + minBottomClearance

                val totalHeight = maxOf(minHeightForSchedule, minHeightForInfo)

                val slotRowY = (totalHeight - barCenterFromBottom - slotRowPlaceable.height / 2f).roundToInt()
                val slotBarTop = (totalHeight - barCenterFromBottom - barHeightPx / 2f).roundToInt()
                val scheduleY = logoBottom + (slotBarTop - logoBottom - schedulePlaceable.height) / 2
                val ctaY = totalHeight - ctaPlaceable.height

                layout(cardWidth, totalHeight) {
                    logoPlaceable.placeRelative(padHPx, logoY)
                    schedulePlaceable.placeRelative(padHPx, scheduleY)
                    infoPlaceable.placeRelative(padHPx + logoSizePx + colGapPx, infoY)
                    slotRowPlaceable.placeRelative(padHPx, slotRowY)
                    ctaPlaceable.placeRelative(cardWidth - ctaPlaceable.width, ctaY)
                }
            }
        }
    }
}

@Composable
private fun TournamentThumbnailBox(
    tournament: Tournament,
    showFeaturedBadge: Boolean,
    liveBadgeLabel: String = "LIVE",
    topBadgeLabel: String = "TOP"
) {
    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HyperTheme.colors.deepSurface)
            .border(
                1.dp,
                HyperTheme.colors.subtleDivider.copy(alpha = 0.55f),
                RoundedCornerShape(12.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        val logoUrl = tournament.gameLogoUrl?.takeIf { it.isNotBlank() }
        if (logoUrl != null) {
            var loadFailed by remember(logoUrl) { mutableStateOf(false) }
            if (loadFailed) {
                Icon(
                    imageVector = Icons.Outlined.SportsEsports,
                    contentDescription = tournament.gameName,
                    tint = HyperTheme.colors.mutedText,
                    modifier = Modifier.size(28.dp)
                )
            } else {
                val context = LocalContext.current
                val thumbPx = with(LocalDensity.current) { 84.dp.roundToPx() }
                val imageRequest = remember(context, logoUrl, thumbPx) {
                    ImageRequest.Builder(context)
                        .data(logoUrl)
                        .size(thumbPx)
                        .precision(Precision.INEXACT)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "${tournament.gameName} — ${tournament.title}",
                    contentScale = ContentScale.Crop,
                    onError = { loadFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Icon(
                imageVector = Icons.Outlined.SportsEsports,
                contentDescription = tournament.gameName,
                tint = HyperTheme.colors.mutedText,
                modifier = Modifier.size(28.dp)
            )
        }
        if (tournament.status == TournamentStatus.LIVE || showFeaturedBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (tournament.status == TournamentStatus.LIVE) liveBadgeLabel else topBadgeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = 8.sp,
                        letterSpacing = 0.4.sp
                    ),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

@Composable
private fun TournamentSchedulePill(
    compactSchedule: String,
    scheduleBg: androidx.compose.ui.graphics.Color
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(21.dp)
            .clip(CircleShape)
            .background(scheduleBg)
            .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = compactSchedule,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
                fontFeatureSettings = "tnum"
            ),
            color = HyperTheme.colors.supportingText,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun TournamentInfoColumn(
    shortTitle: String,
    tournament: Tournament,
    typeBadge: String,
    badgeBg: androidx.compose.ui.graphics.Color,
    formattedPrize: String,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    showTagline: Boolean = true,
    showModePill: Boolean = true,
    showFormatPill: Boolean = true,
    showMapPill: Boolean = true,
    showPrizePool: Boolean = true,
    prizeLabel: String = "PRIZE POOL"
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Top
    ) {
        if (showTitle) {
            Text(
                text = shortTitle,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 18.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 20.sp,
                    letterSpacing = (-0.35).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (showTagline) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = tournament.cardTagline,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 13.sp
                ),
                color = HyperTheme.colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (showModePill || showFormatPill || showMapPill) {
            Spacer(modifier = Modifier.height(9.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showModePill) {
                    CardPillTag(
                        text = tournament.gameMode.code,
                        backgroundColor = badgeBg
                    )
                }
                if (showFormatPill) {
                    CardPillTag(
                        text = typeBadge,
                        backgroundColor = badgeBg
                    )
                }
                if (showMapPill) {
                    CardPillTag(
                        text = tournament.mapName.uppercase(Locale.US),
                        backgroundColor = badgeBg,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }

        if (showPrizePool) {
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = prizeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.35.sp
                    ),
                    color = HyperTheme.colors.mutedText,
                    maxLines = 1
                )
                Text(
                    text = "₹$formattedPrize",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CardPillTag(
    text: String,
    backgroundColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(20.dp)
            .clip(CircleShape)
            .background(backgroundColor)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.35.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun RegistrationResultDialog(
    result: RegistrationResult,
    onDismiss: () -> Unit
) {
    val isSuccess = result is RegistrationResult.Success
    val iconScale = remember { Animatable(0.6f) }
    LaunchedEffect(result) {
        iconScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(21.dp),
        containerColor = HyperTheme.colors.cardSurface,
        icon = {
            Icon(
                imageVector = if (isSuccess) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer {
                        scaleX = iconScale.value
                        scaleY = iconScale.value
                    }
            )
        },
        title = {
            Text(
                text = if (isSuccess) "REGISTRATION CONFIRMED" else "REGISTRATION FAILED",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Black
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
            TextButton(onClick = onDismiss, shape = CircleShape) {
                Text(
                    "OK",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black)
                )
            }
        }
    )
}
