package com.justreps.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrDimens

/**
 * Three equal bars slanted forward at 20° in [color]. With [progress] (0..1) the bars fill from the
 * left, a partial bar is cut with a slanted edge, and the unfilled part is [trackColor].
 * Decorative: no semantics, no input.
 */
@Composable
fun StripeMotif(
    color: Color,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    barWidth: Dp = 9.dp,
    barHeight: Dp = 14.dp,
    gap: Dp = 3.dp,
    trackColor: Color = JrColors.Track,
) {
    val slant = JrGeometry.slantOffset(barHeight.value, JrDimens.STRIPE_ANGLE_DEGREES).dp
    val width = barWidth * BARS + gap * (BARS - 1) + slant
    Canvas(modifier.size(width, barHeight).clearAndSetSemantics {}) {
        val bw = barWidth.toPx()
        val step = bw + gap.toPx()
        val half = slant.toPx() / 2f
        for (i in 0 until BARS) {
            // Midline from left + half to left + half + bw keeps the bottom-left corner at x = left.
            val left = i * step + half
            val bar = JrGeometry.parallelogram(left, left + bw, 0f, size.height, JrDimens.STRIPE_ANGLE_DEGREES)
            if (progress == null) {
                drawPath(JrGeometry.path(bar), color)
                continue
            }
            val f = JrGeometry.barFill(progress, i, BARS)
            if (f < 1f) drawPath(JrGeometry.path(bar), trackColor)
            if (f > 0f) {
                val filled = JrGeometry.parallelogram(left, left + bw * f, 0f, size.height, JrDimens.STRIPE_ANGLE_DEGREES)
                drawPath(JrGeometry.path(filled), color)
            }
        }
    }
}

private const val BARS = 3
