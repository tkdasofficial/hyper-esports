package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.HyperTheme
import com.example.util.LocalPerformanceProfile

/**
 * Lightweight branded flash/splash screen shown on cold start while
 * session restoration and initial data prefetch run concurrently underneath.
 */
@Composable
fun HyperSplashOverlay(modifier: Modifier = Modifier) {
    val animate = LocalPerformanceProfile.current.enableComplexAnimations
    val scale = remember { Animatable(if (animate) 0.88f else 1f) }
    val alpha = remember { Animatable(if (animate) 0f else 1f) }

    if (animate) {
        LaunchedEffect(Unit) {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
        }
        LaunchedEffect(Unit) {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
            )
        }
    }

    val bg = MaterialTheme.colorScheme.background
    val bgModifier = if (animate) {
        val glow = MaterialTheme.colorScheme.onBackground.copy(
            alpha = if (HyperTheme.colors.isDark) 0.08f else 0.05f
        )
        Modifier.background(Brush.radialGradient(colors = listOf(glow, bg)))
    } else {
        Modifier.background(bg)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(bgModifier)
            .testTag("hyper_splash_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = if (animate) {
                Modifier
                    .scale(scale.value)
                    .alpha(alpha.value)
            } else {
                Modifier
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(HyperTheme.colors.cardSurface)
                    .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.hyper_icon_fg),
                    contentDescription = "Hyper eSports",
                    modifier = Modifier.size(64.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "HYPER eSPORTS",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.4.sp,
                    fontSize = 20.sp
                ),
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}
