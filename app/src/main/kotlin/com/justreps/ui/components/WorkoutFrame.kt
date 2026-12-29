package com.justreps.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.justreps.ui.theme.JrColors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Vertical plan of a workout screen inside a round display of side `size` (px): where the label,
 * the band, the hero and the bottom slot go. Everything is derived from the screen size and the
 * measured label and bottom slot, so nothing is an absolute coordinate.
 */
internal data class FramePlan(
    val labelTop: Float,
    val bandTop: Float,
    val bandBottom: Float,
    /** Cap height of the hero. */
    val glyph: Float,
    /** Width available to the hero: the chord at its edge farthest from the center, minus margins. */
    val heroWidth: Float,
    val bottomTop: Float,
) {
    val bandCenter get() = (bandTop + bandBottom) / 2f
    val bandHeight get() = bandBottom - bandTop
}

internal object FrameGeometry {
    /** Top of the state label, below the system clock. */
    const val LABEL_TOP = 0.135f

    /** Preferred band: 38 % of the screen, centered slightly above the middle (illustration in the mock). */
    const val BAND_TOP = 0.285f
    const val BAND_BOTTOM = 0.665f

    /** Preferred top of the bottom slot (supporting line or button). */
    const val BOTTOM_TOP = 0.70f

    /** Height at which the bottom slot's maximum width is taken. */
    const val BOTTOM_REFERENCE = 0.80f

    /**
     * Hero cap height: 30 % of the screen (in dp terms, so the font scale does not change it). Only
     * when a large font scale squeezes the band does the hero shrink, to 90 % of the band.
     */
    const val HERO = 0.30f
    const val HERO_OF_BAND = 0.90f

    /**
     * Width available at [y] (from the top) of a circle of side [size], keeping [margin] from the edge
     * measured radially (the chord of the circle shrunk by [margin]), so corners keep the margin too.
     */
    fun chordAt(size: Float, y: Float, margin: Float): Float =
        JrGeometry.circleChord(max(0f, size - 2f * margin), y - size / 2f)

    fun labelMaxWidth(size: Float, margin: Float) = chordAt(size, size * LABEL_TOP, margin)

    fun bottomMaxWidth(size: Float, margin: Float) = chordAt(size, size * BOTTOM_REFERENCE, margin)

    /** Lowest y where a box [width] wide still has its corners [margin] inside the circle. */
    fun lowestYForWidth(size: Float, width: Float, margin: Float): Float {
        val r = size / 2f
        val inner = r - margin
        val half = width / 2f
        return if (half >= inner) r else r + sqrt(inner * inner - half * half)
    }

    /**
     * Places the slots. [labelHeight] or [bottomHeight] 0 means the slot is empty. [bottomLimit] is
     * the lowest the bottom slot may reach (above the page indicator); [gap] is the least space
     * between the band and its neighbours.
     */
    fun plan(
        size: Float,
        labelHeight: Float,
        bottomHeight: Float,
        bottomWidth: Float,
        margin: Float,
        gap: Float,
        bottomLimit: Float,
    ): FramePlan {
        val labelTop = size * LABEL_TOP
        val bottomTop = if (bottomHeight <= 0f) {
            size * BOTTOM_TOP
        } else {
            val lowest = min(bottomLimit, lowestYForWidth(size, bottomWidth, margin))
            min(size * BOTTOM_TOP, lowest - bottomHeight)
        }
        val bandTop = if (labelHeight > 0f) max(size * BAND_TOP, labelTop + labelHeight + gap) else size * BAND_TOP
        val bandBottom = max(bandTop, if (bottomHeight > 0f) min(size * BAND_BOTTOM, bottomTop - gap) else size * BAND_BOTTOM)
        val glyph = min(size * HERO, (bandBottom - bandTop) * HERO_OF_BAND)
        val far = abs((bandTop + bandBottom) / 2f - size / 2f) + glyph / 2f
        val heroWidth = chordAt(size, size / 2f + far, margin)
        return FramePlan(labelTop, bandTop, bandBottom, glyph, heroWidth, bottomTop)
    }
}

/**
 * Skeleton shared by every workout screen (docs/design/UI_SPEC.md, "Workout"): the native TimeText
 * of the scaffold above, then [label], the state band with the [center] content (normally a
 * [HeroNumber]) centered on it, and [bottom] (supporting line or a button) above the page indicator.
 *
 * - [band] null draws no band (ambient). [fill] as in [StateBand].
 * - [center] is measured with the hero's size as its max constraints (cap height × chord width),
 *   which is what [HeroNumber] fits itself to.
 * - Slots are laid out from the available size: on a non-square screen the plan uses the inscribed
 *   circle, centered.
 */
@Composable
fun WorkoutFrame(
    band: Color?,
    fill: Float?,
    modifier: Modifier = Modifier,
    label: @Composable () -> Unit = {},
    bottom: @Composable () -> Unit = {},
    center: @Composable () -> Unit = {},
) {
    val bandSlot: @Composable () -> Unit = { if (band != null) StateBand(band, fill, heightFraction = 1f) }
    Layout(contents = listOf(bandSlot, label, center, bottom), modifier = modifier) { (bandM, labelM, centerM, bottomM), constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val size = min(w, h).toFloat()
        val ox = (w - size) / 2f
        val oy = (h - size) / 2f
        val margin = EdgeMargin.toPx()

        val labels = labelM.map { it.measure(Constraints(maxWidth = FrameGeometry.labelMaxWidth(size, margin).toInt())) }
        val bottoms = bottomM.map { it.measure(Constraints(maxWidth = FrameGeometry.bottomMaxWidth(size, margin).toInt())) }
        val plan = FrameGeometry.plan(
            size = size,
            labelHeight = labels.maxOfOrNull { it.height }?.toFloat() ?: 0f,
            bottomHeight = bottoms.maxOfOrNull { it.height }?.toFloat() ?: 0f,
            bottomWidth = bottoms.maxOfOrNull { it.width }?.toFloat() ?: 0f,
            margin = margin,
            gap = BandGap.toPx(),
            bottomLimit = size - PageIndicatorClearance.toPx(),
        )
        val centers = centerM.map {
            it.measure(Constraints(maxWidth = plan.heroWidth.toInt(), maxHeight = plan.glyph.roundToInt()))
        }
        val bands = bandM.map { it.measure(Constraints.fixed(w, plan.bandHeight.roundToInt().coerceAtLeast(0))) }

        layout(w, h) {
            bands.forEach { it.place(0, (oy + plan.bandTop).roundToInt()) }
            labels.forEach { it.place(((w - it.width) / 2f).roundToInt(), (oy + plan.labelTop).roundToInt()) }
            centers.forEach {
                it.place(((w - it.width) / 2f).roundToInt(), (oy + plan.bandCenter - it.height / 2f).roundToInt())
            }
            bottoms.forEach { it.place((ox + (size - it.width) / 2f).roundToInt(), (oy + plan.bottomTop).roundToInt()) }
        }
    }
}

/**
 * The one supporting line of a workout screen ("SET 3 · TARGET 10"), in the native type. When the
 * parts do not fit on one line (small screen, large font scale) each part gets its own line.
 * [description] replaces the uppercase text for accessibility (the text stays queryable by tests).
 */
@Composable
fun SupportingLine(
    parts: List<String>,
    modifier: Modifier = Modifier,
    description: String = parts.joinToString(", "),
    color: Color = JrColors.Secondary,
) {
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val joined = parts.joinToString(SEPARATOR)
    BoxWithConstraints {
        val max = constraints.maxWidth
        val oneLine = remember(joined, style, max, density) {
            max == Constraints.Infinity ||
                measurer.measure(joined, style, maxLines = 1, softWrap = false, density = density).size.width <= max
        }
        val shown = if (oneLine) joined else parts.joinToString("\n")
        Text(
            shown,
            color = color,
            style = style,
            textAlign = TextAlign.Center,
            // One node for accessibility: the readable description, plus the text shown (for tests).
            modifier = modifier.clearAndSetSemantics {
                contentDescription = description
                text = AnnotatedString(shown)
            },
        )
    }
}

private const val SEPARATOR = " · "

/** Space between content and the edge of the circle. */
private val EdgeMargin = 6.dp

/** Least space between the band and the label or the bottom slot. */
private val BandGap = 4.dp

/** Space kept free at the bottom for the page indicator. */
private val PageIndicatorClearance = 18.dp
