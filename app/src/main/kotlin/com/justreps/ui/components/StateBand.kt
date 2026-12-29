package com.justreps.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrDimens

/**
 * The wide state band behind the hero: a full-width parallelogram in the state [color], edges
 * slanted forward at 20°.
 *
 * - [fill] null: a static band (24 % alpha), for states with no progress to show.
 * - [fill] 0..1: the filled part (42 %) from the left, the rest unfilled (13 %); the boundary is
 *   slanted like the edges, and its midpoint sits at [fill] of the width.
 *
 * The band is drawn in this composable's bounds (normally the whole screen): centered on [centerY]
 * (default: the middle) and [height] tall (default: [heightFraction] of the bounds, 40 %).
 * Decorative: no semantics, no input. Callers do not draw it in ambient mode.
 */
@Composable
fun StateBand(
    color: Color,
    fill: Float?,
    modifier: Modifier = Modifier,
    height: Dp? = null,
    centerY: Dp? = null,
    heightFraction: Float = DEFAULT_HEIGHT_FRACTION,
) {
    Canvas(modifier.clearAndSetSemantics {}) {
        val h = height?.toPx() ?: (size.height * heightFraction)
        val cy = centerY?.toPx() ?: (size.height / 2f)
        val band = JrGeometry.band(size.width, cy - h / 2f, cy + h / 2f, fill, JrDimens.STRIPE_ANGLE_DEGREES)
        if (band.filled == null && fill == null) {
            drawPath(JrGeometry.path(band.full), color.copy(alpha = JrColors.BAND_STATIC_ALPHA))
        } else {
            drawPath(JrGeometry.path(band.full), color.copy(alpha = JrColors.BAND_UNFILLED_ALPHA))
            // Filled part over a black copy of its shape, so the two alphas do not add up.
            band.filled?.let {
                val p = JrGeometry.path(it)
                drawPath(p, Color.Black)
                drawPath(p, color.copy(alpha = JrColors.BAND_FILLED_ALPHA))
            }
        }
    }
}

private const val DEFAULT_HEIGHT_FRACTION = 0.40f
