package com.justreps.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.justreps.ui.theme.JrDimens
import com.justreps.ui.theme.JrType

/**
 * One line of Teko sized to its ink: the box is as tall as the capitals plus [verticalPadding]
 * on each side, and as wide as the text plus the slant overhang of a slanted [style]. Teko's line
 * box is much taller than its capitals, which makes plain Text hard to center optically.
 * Follows the font scale (sizes in sp). Exposes [text] to accessibility.
 */
@Composable
fun DisplayText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 0.dp,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layout = remember(text, style, density) {
        measurer.measure(text, style, maxLines = 1, softWrap = false, density = density)
    }
    val cap = with(density) { style.fontSize.toPx() } * JrType.capHeightEm(style.fontWeight ?: FontWeight.Normal)
    val skew = style.textGeometricTransform?.skewX ?: 0f
    val overhang = JrGeometry.slantOverhang(skew, cap)
    val pad = with(density) { verticalPadding.toPx() }
    val w = with(density) { (layout.size.width + overhang).toDp() }
    val h = with(density) { (cap + 2 * pad).toDp() }
    Canvas(modifier.size(w, h).semantics { this.text = AnnotatedString(text) }) {
        drawText(layout, color = color, topLeft = Offset(0f, pad + cap - layout.firstBaseline))
    }
}

/** How a [StateLabel] is drawn. */
enum class StateLabelVariant {
    /** Uppercase Teko text in the state colour. */
    Plain,

    /** Black text on a slanted parallelogram in the state colour (REST). */
    Banner,
}

/**
 * Short uppercase state label (MOTION, TAP, REST, READY, PAUSED) in Teko with ~0.1 em letter
 * spacing. Never slanted: only the [StateLabelVariant.Banner] background is.
 */
@Composable
fun StateLabel(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    variant: StateLabelVariant = StateLabelVariant.Plain,
    style: TextStyle = JrType.label,
) {
    val label = text.uppercase()
    when (variant) {
        StateLabelVariant.Plain -> DisplayText(label, style, color, modifier)
        StateLabelVariant.Banner -> {
            val density = LocalDensity.current
            val cap = with(density) { style.fontSize.toDp() } * JrType.capHeightEm(style.fontWeight ?: FontWeight.Normal)
            val vPad = cap * 0.45f
            val slant = JrGeometry.slantOffset((cap + vPad * 2).value, JrDimens.STRIPE_ANGLE_DEGREES).dp
            Box(
                modifier.drawBehind {
                    val pts = JrGeometry.parallelogram(
                        midLeft = 0f + slant.toPx() / 2f,
                        midRight = size.width - slant.toPx() / 2f,
                        top = 0f,
                        bottom = size.height,
                        angleDegrees = JrDimens.STRIPE_ANGLE_DEGREES,
                    )
                    drawPath(JrGeometry.path(pts), color)
                },
                contentAlignment = Alignment.Center,
            ) {
                DisplayText(
                    label,
                    style,
                    Color.Black,
                    Modifier.padding(horizontal = slant / 2 + JrDimens.SpaceS),
                    verticalPadding = vPad,
                )
            }
        }
    }
}
