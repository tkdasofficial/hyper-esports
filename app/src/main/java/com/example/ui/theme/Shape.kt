package com.example.ui.theme

import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val HyperShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

/**
 * Signature esports beveled frame matching `.match-card-frame` from the web blueprint:
 * diagonal cuts on top-left and bottom-right corners.
 */
@Composable
fun rememberChamferedCardShape(cutSize: Dp = 14.dp): Shape {
    val cutPx = with(LocalDensity.current) { cutSize.toPx() }
    return remember(cutPx) {
        GenericShape { size, _ ->
            val cut = cutPx.coerceAtMost(minOf(size.width, size.height) * 0.45f)
            moveTo(cut, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height - cut)
            lineTo(size.width - cut, size.height)
            lineTo(0f, size.height)
            lineTo(0f, cut)
            close()
        }
    }
}

/**
 * Signature slanted parallelogram CTA matching `.match-card-cta` from the web blueprint.
 */
@Composable
fun rememberParallelogramShape(slant: Dp = 10.dp): Shape {
    val slantPx = with(LocalDensity.current) { slant.toPx() }
    return remember(slantPx) {
        GenericShape { size, _ ->
            val s = slantPx.coerceAtMost(size.width * 0.3f)
            moveTo(s, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - s, size.height)
            lineTo(0f, size.height)
            close()
        }
    }
}

