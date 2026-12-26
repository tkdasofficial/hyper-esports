package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.rememberChamferedCardShape
import com.example.ui.theme.rememberParallelogramShape
import com.example.util.LocalPerformanceProfile
import java.text.NumberFormat
import java.util.Locale

fun formatInr(amount: Int): String {
    val formatted = NumberFormat.getNumberInstance(Locale("en", "IN")).format(amount)
    return "₹$formatted"
}

/**
 * Beveled chamfered card container matching `.match-card-frame` from the web blueprint:
 * outer 1.dp beveled border frame + inner card surface + subtle corner glow accents.
 */
@Composable
fun ChamferedFrameSurface(
    modifier: Modifier = Modifier,
    cutSize: Dp = 14.dp,
    borderColor: Color = HyperTheme.colors.subtleDivider,
    borderWidth: Dp = 1.dp,
    containerColor: Color = HyperTheme.colors.cardSurface,
    showBottomRightGlow: Boolean = true,
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val outerShape = rememberChamferedCardShape(cutSize = cutSize)
    val innerShape = rememberChamferedCardShape(cutSize = (cutSize - borderWidth).coerceAtLeast(2.dp))
    val glowColor = MaterialTheme.colorScheme.onSurface
    val glowAlphaTop = if (HyperTheme.colors.isDark) 0.09f else 0.04f
    val glowAlphaBottom = if (HyperTheme.colors.isDark) 0.06f else 0.03f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(borderColor)
            .let { base ->
                if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base
            }
            .let { base ->
                if (testTag != null) base.testTag(testTag) else base
            }
            .padding(borderWidth)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(innerShape)
                .background(containerColor)
        ) {
            val enableGlows = LocalPerformanceProfile.current.enableGlowsAndShadows
            // Subtle top-left technical highlight glow (skipped on low-end devices to cut overdraw)
            if (enableGlows) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(width = 128.dp, height = 64.dp)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(glowColor.copy(alpha = glowAlphaTop), Color.Transparent)
                            )
                        )
                )
            }
            // Optional bottom-right subtle highlight glow
            if (showBottomRightGlow && enableGlows) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(width = 112.dp, height = 56.dp)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color.Transparent, glowColor.copy(alpha = glowAlphaBottom))
                            )
                        )
                )
            }
            content()
        }
    }
}

/**
 * Signature slanted parallelogram CTA matching `.match-card-cta` from the web blueprint.
 * Houses the slanted visual inside a >= 48.dp touch target when needed.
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
    visualHeight: Dp = 36.dp,
    slant: Dp = 10.dp,
    testTag: String? = null
) {
    val shape = rememberParallelogramShape(slant = slant)
    val bg = if (enabled) containerColor else disabledContainerColor
    val fg = if (enabled) contentColor else disabledContentColor

    Box(
        modifier = modifier
            .height(48.dp)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(visualHeight)
                .clip(shape)
                .background(bg)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    letterSpacing = 0.8.sp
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
        shape = RoundedCornerShape(12.dp),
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
    val trackColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface,
        label = "switch_track"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.supportingText,
        label = "switch_thumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        label = "switch_offset"
    )

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 48.dp)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .semantics { contentDescription = label }
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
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
 * Micro rounded badge chip used on beveled cards (e.g., `BR`, `SQUAD`, `BERMUDA`).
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
            .clip(RoundedCornerShape(4.dp))
            .background(bgColor)
            .let {
                if (!inverted) it.border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(4.dp)) else it
            }
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (inverted) FontWeight.Black else FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 0.6.sp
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
    val initials = label.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .let { words ->
            if (words.size >= 2) "${words[0].first()}${words[1].first()}"
            else label.trim().take(2)
        }
        .uppercase()
        .ifEmpty { "HY" }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(if (inverted) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface)
            .let {
                if (!inverted) it.border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(cornerRadius)) else it
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                letterSpacing = 0.5.sp
            ),
            color = if (inverted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        )
    }
}
