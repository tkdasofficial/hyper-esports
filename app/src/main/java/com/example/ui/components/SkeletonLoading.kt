package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.HyperTheme
import com.example.util.LocalPerformanceProfile

/**
 * Shared animated Obsidian Monochrome shimmer brush used across all content skeletons.
 * Reuses a single InfiniteTransition per skeleton container, and falls back to a static
 * SolidColor brush on low-end devices to eliminate continuous GPU/CPU animation frames.
 */
@Composable
fun rememberSkeletonBrush(): Brush {
    val isDark = HyperTheme.colors.isDark
    val baseColor = if (isDark) HyperTheme.colors.elevatedSurface else HyperTheme.colors.subtleDivider.copy(alpha = 0.7f)
    if (!LocalPerformanceProfile.current.enableComplexAnimations) {
        return remember(baseColor) { SolidColor(baseColor) }
    }
    val highlightColor = if (isDark) HyperTheme.colors.subtleDivider.copy(alpha = 0.95f) else HyperTheme.colors.cardSurface

    val transition = rememberInfiniteTransition(label = "hyper_skeleton_shimmer")
    val translate by transition.animateFloat(
        initialValue = -350f,
        targetValue = 950f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_translate"
    )

    return Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(x = translate, y = 0f),
        end = Offset(x = translate + 420f, y = 180f)
    )
}

@Composable
private fun SkeletonBone(
    brush: Brush,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp)
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
    )
}

/**
 * Matches the exact geometry of [TournamentCard] so content swaps in-place with zero layout jump.
 */
@Composable
fun TournamentCardSkeleton(
    brush: Brush,
    modifier: Modifier = Modifier,
    showFooter: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(19.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Loading tournament" }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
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
                    SkeletonBone(
                        brush = brush,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(84.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SkeletonBone(
                        brush = brush,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(21.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SkeletonBone(
                        brush = brush,
                        modifier = Modifier
                            .fillMaxWidth(0.58f)
                            .height(19.dp)
                    )
                    SkeletonBone(
                        brush = brush,
                        modifier = Modifier
                            .fillMaxWidth(0.84f)
                            .height(12.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.width(42.dp).height(20.dp))
                        SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.width(56.dp).height(20.dp))
                        SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.width(68.dp).height(20.dp))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SkeletonBone(brush = brush, modifier = Modifier.width(68.dp).height(12.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.width(54.dp).height(14.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (showFooter) {
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider.copy(alpha = 0.8f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SkeletonBone(brush = brush, modifier = Modifier.width(90.dp).height(9.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.width(120.dp).height(15.dp))
                    }
                    SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.width(74.dp).height(28.dp))
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.weight(1f).height(5.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.width(34.dp).height(11.dp))
                    }
                    SkeletonBone(
                        brush = brush,
                        shape = RoundedCornerShape(topStart = 14.dp),
                        modifier = Modifier
                            .width(106.dp)
                            .height(36.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun TournamentFeedSkeleton(
    isTwoColumn: Boolean,
    modifier: Modifier = Modifier,
    showFooter: Boolean = false,
    count: Int = 4,
    horizontalPadding: Dp = if (isTwoColumn) 16.dp else 12.dp
) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isTwoColumn) {
            val rows = (count + 1) / 2
            repeat(rows) { rowIndex ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TournamentCardSkeleton(brush = brush, showFooter = showFooter, modifier = Modifier.weight(1f))
                    if (rowIndex * 2 + 1 < count) {
                        TournamentCardSkeleton(brush = brush, showFooter = showFooter, modifier = Modifier.weight(1f))
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            repeat(count) {
                TournamentCardSkeleton(brush = brush, showFooter = showFooter)
            }
        }
    }
}

@Composable
fun TransactionListSkeleton(
    modifier: Modifier = Modifier,
    count: Int = 4
) {
    val brush = rememberSkeletonBrush()
    HyperGroupedCard(modifier = modifier) {
        repeat(count) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SkeletonBone(brush = brush, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(36.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.5f).height(13.dp))
                    SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.7f).height(10.dp))
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SkeletonBone(brush = brush, modifier = Modifier.width(54.dp).height(13.dp))
                    SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.width(46.dp).height(16.dp))
                }
            }
            if (idx < count - 1) {
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
            }
        }
    }
}

@Composable
fun LeaderboardSkeleton(
    modifier: Modifier = Modifier,
    rowCount: Int = 6
) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            PodiumSkeletonCard(brush = brush, elevated = false, modifier = Modifier.weight(1f))
            PodiumSkeletonCard(brush = brush, elevated = true, modifier = Modifier.weight(1.12f))
            PodiumSkeletonCard(brush = brush, elevated = false, modifier = Modifier.weight(1f))
        }

        HyperGroupedCard {
            repeat(rowCount) { idx ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SkeletonBone(brush = brush, modifier = Modifier.width(28.dp).height(14.dp))
                    SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.size(30.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.55f).height(13.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.35f).height(9.dp))
                    }
                    SkeletonBone(brush = brush, modifier = Modifier.width(38.dp).height(12.dp))
                    SkeletonBone(brush = brush, modifier = Modifier.width(56.dp).height(14.dp))
                }
                if (idx < rowCount - 1) {
                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                }
            }
        }
    }
}

@Composable
private fun PodiumSkeletonCard(
    brush: Brush,
    elevated: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(19.dp))
            .background(if (elevated) HyperTheme.colors.elevatedSurface else HyperTheme.colors.cardSurface)
            .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(19.dp))
            .padding(horizontal = 8.dp, vertical = if (elevated) 16.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.size(if (elevated) 54.dp else 44.dp))
        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.7f).height(12.dp))
        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.55f).height(14.dp))
        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.65f).height(9.dp))
    }
}

@Composable
fun NotificationsListSkeleton(
    modifier: Modifier = Modifier,
    count: Int = 5
) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SkeletonBone(brush = brush, modifier = Modifier.width(64.dp).height(11.dp))
        HyperGroupedCard {
            repeat(count) { idx ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SkeletonBone(brush = brush, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(36.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.6f).height(13.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.92f).height(11.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.32f).height(9.dp))
                    }
                }
                if (idx < count - 1) {
                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                }
            }
        }
    }
}

@Composable
fun TeamsListSkeleton(
    modifier: Modifier = Modifier,
    count: Int = 4
) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(count) {
            Surface(
                shape = RoundedCornerShape(19.dp),
                color = HyperTheme.colors.cardSurface,
                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SkeletonBone(brush = brush, shape = RoundedCornerShape(12.dp), modifier = Modifier.size(44.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.55f).height(14.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.75f).height(11.dp))
                    }
                    SkeletonBone(brush = brush, shape = CircleShape, modifier = Modifier.width(68.dp).height(32.dp))
                }
            }
        }
    }
}

@Composable
fun LegalDocumentSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.5f).height(18.dp))
        repeat(3) {
            Surface(
                shape = RoundedCornerShape(19.dp),
                color = HyperTheme.colors.cardSurface,
                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.45f).height(14.dp))
                    SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth().height(11.dp))
                    SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.92f).height(11.dp))
                    SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.78f).height(11.dp))
                }
            }
        }
    }
}
