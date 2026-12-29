package com.justreps.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrType

/** Defaults and sizing helpers for [HeroNumber]. */
object HeroDefaults {
    /** Glyph height used when neither [HeroNumber]'s maxGlyphHeight nor a bounded height is given. */
    val FallbackGlyphHeight = 72.dp

    /**
     * Width available to a hero of [glyphHeight] centered [centerOffset] below the center of a
     * round screen of [screenDiameter]: the chord at the hero's edge farthest from the center,
     * minus [margin] on each side.
     */
    fun chordWidth(screenDiameter: Dp, glyphHeight: Dp, centerOffset: Dp = 0.dp, margin: Dp = 8.dp): Dp {
        val far = kotlin.math.abs(centerOffset.value) + glyphHeight.value / 2f
        return (JrGeometry.circleChord(screenDiameter.value, far) - 2f * margin.value).coerceAtLeast(0f).dp
    }
}

/**
 * A fitted Teko display number (rep count, rest timer, READY).
 *
 * - The size is in dp: the glyphs (digits and capitals) are [maxGlyphHeight] tall, or
 *   [heightFraction] of the incoming max height when it is null, and the system font scale does
 *   not change them.
 * - The text shrinks until it fits [availableWidth] (or the incoming max width), slant overhang
 *   included, so it never clips.
 * - Digits sit in fixed-width cells sized to the widest digit, and the ink is centered on a fixed
 *   baseline, so "10" → "11" or "9" → "10" does not move the number.
 * - [slanted] leans the tops of the glyphs to the right. [ambient] switches to Teko Light, no slant
 *   and the ambient grey, whatever [color], [weight] and [slanted] say.
 *
 * The composable takes the full available width and the glyph height; the number is centered in it.
 */
@Composable
fun HeroNumber(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = JrColors.Primary,
    maxGlyphHeight: Dp? = null,
    heightFraction: Float = 1f,
    availableWidth: Dp? = null,
    slanted: Boolean = true,
    ambient: Boolean = false,
    weight: FontWeight = FontWeight.Bold,
    contentDescription: String = text,
) {
    val measurer = rememberTextMeasurer(cacheSize = 24)
    val density = LocalDensity.current
    BoxWithConstraints(modifier.semantics { this.contentDescription = contentDescription }, contentAlignment = Alignment.Center) {
        val capDp = maxGlyphHeight
            ?: if (constraints.hasBoundedHeight) maxHeight * heightFraction else HeroDefaults.FallbackGlyphHeight
        val widthDp = availableWidth ?: if (constraints.hasBoundedWidth) maxWidth else Dp.Infinity
        val w = if (ambient) FontWeight.Light else weight
        val slant = slanted && !ambient
        val layout = remember(text, capDp, widthDp, w, slant, density.density) {
            measureHero(
                measurer = measurer,
                text = text,
                weight = w,
                slanted = slant,
                maxCapPx = with(density) { capDp.toPx() },
                availableWidthPx = if (widthDp == Dp.Infinity) Float.POSITIVE_INFINITY else with(density) { widthDp.toPx() },
                density = density.density,
            )
        }
        val ink = if (ambient) JrColors.Ambient else color
        Canvas(Modifier.size(with(density) { layout.width.toDp() }, with(density) { layout.height.toDp() })) {
            for (g in layout.glyphs) {
                drawText(g.layout, color = ink, topLeft = Offset(g.drawLeft, layout.baseline - g.layout.firstBaseline))
            }
        }
    }
}

/** One glyph of a measured hero: its own layout, drawn centered in its cell. */
internal class HeroGlyph(val layout: TextLayoutResult, val cell: JrGeometry.Cell, val drawLeft: Float)

/**
 * A measured hero, in pixels: the box is [width] × [height], the ink spans [inkLeft]..[inkRight]
 * (slant overhang included) on [baseline], with glyphs [capHeight] tall.
 */
internal class HeroLayout(
    val fontSizePx: Float,
    val glyphs: List<HeroGlyph>,
    val width: Float,
    val height: Float,
    val baseline: Float,
    val capHeight: Float,
    val inkLeft: Float,
    val inkRight: Float,
) {
    val inkCenterX get() = (inkLeft + inkRight) / 2f
}

/**
 * Fits [text] into [availableWidthPx] starting from glyphs [maxCapPx] tall. Measures with a font
 * scale of 1 ([density] only), so the result is in dp terms whatever the system font scale.
 */
internal fun measureHero(
    measurer: TextMeasurer,
    text: String,
    weight: FontWeight,
    slanted: Boolean,
    maxCapPx: Float,
    availableWidthPx: Float,
    density: Float,
): HeroLayout {
    val fixed = Density(density, fontScale = 1f)
    val capEm = JrType.capHeightEm(weight)
    val skew = if (slanted) JrType.SLANT_SKEW_X else 0f

    fun measure(s: String, px: Float): TextLayoutResult =
        measurer.measure(s, JrType.display((px / density).sp, weight, slanted), maxLines = 1, softWrap = false, density = fixed)

    fun advance(r: TextLayoutResult) = r.getLineRight(0) - r.getLineLeft(0)

    fun widthAt(px: Float): Float {
        val digitCell = DIGITS.maxOf { advance(measure(it.toString(), px)) }
        val cells = JrGeometry.cells(text, digitCell) { advance(measure(it.toString(), px)) }
        val content = cells.lastOrNull()?.let { it.left + it.width } ?: 0f
        return content + JrGeometry.slantOverhang(skew, capEm * px)
    }

    // Start from the maximum size and shrink until the text and its overhang fit. Advances scale
    // linearly with the size, so the first division is almost exact; the loop absorbs rounding.
    var px = maxCapPx / capEm
    val atMax = widthAt(px)
    px *= JrGeometry.fitScale(atMax, 0f, availableWidthPx)
    var guard = 0
    while (widthAt(px) > availableWidthPx && guard++ < 20) px *= 0.98f

    val digitCell = DIGITS.maxOf { advance(measure(it.toString(), px)) }
    val cells = JrGeometry.cells(text, digitCell) { advance(measure(it.toString(), px)) }
    val content = cells.lastOrNull()?.let { it.left + it.width } ?: 0f
    val cap = capEm * px
    val overhang = JrGeometry.slantOverhang(skew, cap)
    val total = content + overhang

    val boxWidth = if (availableWidthPx.isFinite()) availableWidthPx else total
    val boxHeight = maxCapPx
    // The slanted ink spans [start, start + content + overhang]: center that span.
    val start = (boxWidth - total) / 2f
    // Glyphs (digits, capitals) sit on the baseline, so centering the cap height centers the ink.
    val baseline = (boxHeight + cap) / 2f
    val glyphs = cells.map { c ->
        val r = measure(c.char.toString(), px)
        HeroGlyph(r, c, start + c.left + (c.width - advance(r)) / 2f - r.getLineLeft(0))
    }
    return HeroLayout(px, glyphs, boxWidth, boxHeight, baseline, cap, start, start + total)
}

private const val DIGITS = "0123456789"
