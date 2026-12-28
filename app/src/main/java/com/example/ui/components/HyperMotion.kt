package com.example.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.util.LocalPerformanceProfile

/**
 * Centralized motion tokens for Hyper eSports.
 * Keeps every transition snappy, GPU-composited, and consistent across all screens.
 */
object HyperMotion {
    const val TAB_DURATION_MS = 220
    const val PAGE_ENTER_MS = 260
    const val PAGE_EXIT_MS = 220
    const val CHIP_COLOR_MS = 180
    const val CONTENT_SWAP_MS = 200
    const val EXPAND_DURATION_MS = 210
    const val TOUCH_RIPPLE_DURATION_MS = 340L

    val EaseOutExpo = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseInOutStandard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    fun pressScaleSpec() = spring<Float>(
        dampingRatio = 0.65f,
        stiffness = Spring.StiffnessMedium
    )

    fun switchSpringDp() = spring<androidx.compose.ui.unit.Dp>(
        dampingRatio = 0.68f,
        stiffness = Spring.StiffnessMediumLow
    )

    fun contentProgressSpec() = tween<Float>(
        durationMillis = 360,
        easing = EaseOutExpo
    )
}

/**
 * Lightweight GPU-only spring press scale that pairs seamlessly with Material ripples.
 * Never consumes pointer events or alters layout bounds.
 */
fun Modifier.hyperPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = HyperMotion.pressScaleSpec(),
        label = "hyper_press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

private data class TouchBurst(
    val id: Long,
    val center: Offset,
    val startNanos: Long
)

/**
 * Subtle Obsidian Monochrome tap feedback overlay wrapped at the app root.
 * Uses PointerEventPass.Initial and NEVER consumes events, so scrolling, clicks,
 * drags, and system gestures remain 100% untouched.
 */
@Composable
fun HyperTouchRippleOverlay(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val profile = LocalPerformanceProfile.current
    val bursts = remember { mutableStateListOf<TouchBurst>() }
    val frameTimeNanos = remember { mutableLongStateOf(0L) }
    val rippleColor = MaterialTheme.colorScheme.onBackground

    // Drive frames strictly while active touch bursts exist — zero idle CPU/GPU cost.
    LaunchedEffect(bursts.isNotEmpty()) {
        if (bursts.isEmpty()) return@LaunchedEffect
        val durationNanos = HyperMotion.TOUCH_RIPPLE_DURATION_MS * 1_000_000L
        while (bursts.isNotEmpty()) {
            withFrameNanos { now ->
                frameTimeNanos.longValue = now
                bursts.removeAll { now - it.startNanos >= durationNanos }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (profile.isLowRamDevice) {
                    Modifier
                } else {
                    Modifier.pointerInput(Unit) {
                        var nextId = 0L
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial
                            )
                            val now = System.nanoTime()
                            if (bursts.size >= 5) {
                                bursts.removeAt(0)
                            }
                            frameTimeNanos.longValue = now
                            bursts.add(
                                TouchBurst(
                                    id = ++nextId,
                                    center = down.position,
                                    startNanos = now
                                )
                            )
                        }
                    }
                }
            )
    ) {
        content()

        if (bursts.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val now = frameTimeNanos.longValue
                val durationNanos = (HyperMotion.TOUCH_RIPPLE_DURATION_MS * 1_000_000L).toFloat()
                val maxRadius = 38.dp.toPx()
                val strokeWidth = 1.6.dp.toPx()

                for (i in bursts.indices) {
                    val burst = bursts[i]
                    val raw = ((now - burst.startNanos).toFloat() / durationNanos).coerceIn(0f, 1f)
                    val eased = 1f - (1f - raw) * (1f - raw) * (1f - raw)
                    val alpha = (1f - raw) * 0.22f
                    if (alpha <= 0.004f) continue

                    val radius = (6.dp.toPx() + maxRadius * eased)
                    drawCircle(
                        color = rippleColor.copy(alpha = alpha * 0.45f),
                        radius = radius * 0.72f,
                        center = burst.center
                    )
                    drawCircle(
                        color = rippleColor.copy(alpha = alpha),
                        radius = radius,
                        center = burst.center,
                        style = Stroke(width = strokeWidth * (1f - raw * 0.6f))
                    )
                }
            }
        }
    }
}
