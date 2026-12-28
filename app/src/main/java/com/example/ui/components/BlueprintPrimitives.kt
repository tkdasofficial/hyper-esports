package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.HyperTheme
import com.example.util.LocalPerformanceProfile
import java.text.NumberFormat
import java.util.Locale

private val CardShape19 = RoundedCornerShape(19.dp)
private val WhitespaceRegex = Regex("\\s+")
private val InrLocale: Locale = Locale.Builder().setLanguage("en").setRegion("IN").build()
private val InrNumberFormat: ThreadLocal<NumberFormat> = object : ThreadLocal<NumberFormat>() {
    override fun initialValue(): NumberFormat = NumberFormat.getNumberInstance(InrLocale)
}

fun formatInrNumber(amount: Int): String =
    InrNumberFormat.get()?.format(amount) ?: amount.toString()

fun formatInr(amount: Int): String = "₹${formatInrNumber(amount)}"

/**
 * Rounded Obsidian Monochrome card container replacing legacy chamfered frames.
 * Signature parameters are preserved for drop-in compatibility across all screens.
 */
@Composable
fun ChamferedFrameSurface(
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") cutSize: Dp = 19.dp,
    borderColor: Color = HyperTheme.colors.subtleDivider,
    borderWidth: Dp = 1.dp,
    containerColor: Color = HyperTheme.colors.cardSurface,
    @Suppress("UNUSED_PARAMETER") showBottomRightGlow: Boolean = false,
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val cardShape = CardShape19
    val interactionSource = remember { MutableInteractionSource() }
    val animate = LocalPerformanceProfile.current.enableComplexAnimations
    val animBorderColor = if (animate) {
        animateColorAsState(
            targetValue = borderColor,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS),
            label = "frame_border"
        ).value
    } else {
        borderColor
    }
    Surface(
        shape = cardShape,
        color = containerColor,
        border = BorderStroke(borderWidth, animBorderColor),
        modifier = modifier
            .fillMaxWidth()
            .let { base ->
                if (testTag != null) base.testTag(testTag) else base
            }
            .let { base ->
                if (onClick != null) {
                    base
                        .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.985f)
                        .clip(cardShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(bounded = true),
                            role = Role.Button,
                            onClick = onClick
                        )
                } else base
            }
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * Clean capsule pill CTA button replacing legacy slanted parallelogram buttons.
 * Houses the pill visual inside a >= 48.dp accessible touch target.
 */
@Composable
fun ParallelogramButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    disabledContainerColor: Color = HyperTheme.colors.elevatedSurface,
    disabledContentColor: Color = HyperTheme.colors.mutedText,
    visualHeight: Dp = 40.dp,
    @Suppress("UNUSED_PARAMETER") slant: Dp = 0.dp,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val animate = LocalPerformanceProfile.current.enableComplexAnimations
    val targetBg = if (enabled) containerColor else disabledContainerColor
    val targetFg = if (enabled) contentColor else disabledContentColor
    val bg = if (animate) {
        animateColorAsState(
            targetValue = targetBg,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS),
            label = "para_bg"
        ).value
    } else targetBg
    val fg = if (animate) {
        animateColorAsState(
            targetValue = targetFg,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS),
            label = "para_fg"
        ).value
    } else targetFg

    Box(
        modifier = modifier
            .height(48.dp)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.95f, enabled = enabled)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(visualHeight)
                .clip(CircleShape)
                .background(bg)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                ),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Blueprint horizontal technical divider fading smoothly from bright left edge to subtle border.
 */
@Composable
fun GradientHorizontalDivider(
    modifier: Modifier = Modifier,
    height: Dp = 1.dp
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        HyperTheme.colors.mutedText.copy(alpha = 0.45f),
                        HyperTheme.colors.subtleDivider.copy(alpha = 0.35f)
                    )
                )
            )
    )
}

/**
 * Blueprint compact uppercase section heading with optional right meta label.
 */
@Composable
fun HyperSectionLabel(
    title: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    metaHighlight: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
                fontSize = 10.5.sp
            ),
            color = HyperTheme.colors.mutedText,
            maxLines = 1
        )
        if (!meta.isNullOrBlank()) {
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                    fontSize = 10.5.sp
                ),
                color = if (metaHighlight) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText,
                maxLines = 1
            )
        }
    }
}

/**
 * Blueprint grouped card container with adaptive surface, 1.dp border, and optional deep header.
 */
@Composable
fun HyperGroupedCard(
    modifier: Modifier = Modifier,
    headerTitle: String? = null,
    headerIcon: ImageVector? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(19.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!headerTitle.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HyperTheme.colors.deepSurface.copy(alpha = 0.85f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (headerIcon != null) {
                            Icon(
                                imageVector = headerIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = headerTitle.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp,
                                fontSize = 10.5.sp
                            ),
                            color = HyperTheme.colors.mutedText
                        )
                    }
                    headerTrailing?.invoke()
                }
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
            }
            content()
        }
    }
}

/**
 * Crisp monochrome toggle switch matching the blueprint `ToggleSwitch` inside a 48.dp touch target.
 */
@Composable
fun HyperSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val animate = LocalPerformanceProfile.current.enableComplexAnimations
    val targetTrackColor = if (checked) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface
    val targetThumbColor = if (checked) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.supportingText
    val targetThumbOffset = if (checked) 20.dp else 2.dp
    val trackColor = if (animate) {
        animateColorAsState(
            targetValue = targetTrackColor,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS, easing = HyperMotion.EaseOutExpo),
            label = "switch_track"
        ).value
    } else targetTrackColor
    val thumbColor = if (animate) {
        animateColorAsState(
            targetValue = targetThumbColor,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS, easing = HyperMotion.EaseOutExpo),
            label = "switch_thumb"
        ).value
    } else targetThumbColor
    val thumbOffset = if (animate) {
        animateDpAsState(
            targetValue = targetThumbOffset,
            animationSpec = HyperMotion.switchSpringDp(),
            label = "switch_offset"
        ).value
    } else targetThumbOffset

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 48.dp)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.92f, enabled = enabled)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .semantics { contentDescription = label }
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 24.dp),
                onClick = { onCheckedChange(!checked) }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(24.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(
                    1.dp,
                    if (checked) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider,
                    CircleShape
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

/**
 * Micro capsule pill badge used across cards, rosters, and headers.
 */
@Composable
fun MicroTagBadge(
    text: String,
    inverted: Boolean = false,
    textColor: Color = if (inverted) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.supportingText,
    bgColor: Color = if (inverted) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bgColor)
            .let {
                if (!inverted) it.border(1.dp, HyperTheme.colors.subtleDivider, CircleShape) else it
            }
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp,
                letterSpacing = 0.4.sp
            ),
            color = textColor,
            maxLines = 1
        )
    }
}

/**
 * Square monogram avatar tile used across Profile, Teams, and Player Details.
 */
@Composable
fun MonogramAvatarTile(
    label: String,
    size: Dp = 56.dp,
    inverted: Boolean = true,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    val initials = remember(label) {
        val trimmed = label.trim()
        val words = trimmed.split(WhitespaceRegex).filter { it.isNotEmpty() }
        val raw = if (words.size >= 2) "${words[0].first()}${words[1].first()}"
        else trimmed.take(2)
        raw.uppercase().ifEmpty { "HY" }
    }

    val tileShape = if (cornerRadius >= 12.dp) CircleShape else RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(tileShape)
            .background(if (inverted) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface)
            .let {
                if (!inverted) it.border(1.dp, HyperTheme.colors.subtleDivider, tileShape) else it
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Black,
                letterSpacing = 0.5.sp
            ),
            color = if (inverted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        )
    }
}
