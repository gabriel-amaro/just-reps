package com.justreps.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure geometry behind the display components, kept free of Compose state so it can be unit tested
 * on the JVM. Units are whatever the caller uses (pixels in the components).
 */
internal object JrGeometry {

    /** Horizontal shift between the bottom and the top of a slanted edge of [height]. */
    fun slantOffset(height: Float, angleDegrees: Float): Float =
        height * tan(Math.toRadians(angleDegrees.toDouble())).toFloat()

    /**
     * How far slanted glyphs reach past their measured advance: the tops move by |skewX| per unit of
     * height above the baseline. Text layout does not include it.
     */
    fun slantOverhang(skewX: Float, glyphHeight: Float): Float = abs(skewX) * glyphHeight

    /**
     * Scale (at most 1) that makes text of [contentWidth] plus its slant [overhang] fit [available].
     * Both terms scale linearly with the font size, so one division is exact.
     */
    fun fitScale(contentWidth: Float, overhang: Float, available: Float): Float {
        val total = contentWidth + overhang
        if (total <= 0f || total <= available) return 1f
        return max(0f, available) / total
    }

    /**
     * Width of a circle of [diameter] at a horizontal line [distanceFromCenter] away from its
     * center; 0 outside the circle.
     */
    fun circleChord(diameter: Float, distanceFromCenter: Float): Float {
        val r = diameter / 2f
        val d = abs(distanceFromCenter)
        return if (d >= r) 0f else 2f * sqrt(r * r - d * d)
    }

    /** One character cell of a hero number: digits share the widest digit's width. */
    data class Cell(val char: Char, val left: Float, val width: Float)

    /**
     * Lays characters out left to right. Digits take [digitCell] each so the number does not move
     * as digits change (Teko has no tabular figures); other characters take their own advance.
     */
    fun cells(text: String, digitCell: Float, advance: (Char) -> Float): List<Cell> {
        var x = 0f
        return text.map { c ->
            val w = if (c.isDigit()) digitCell else advance(c)
            Cell(c, x, w).also { x += w }
        }
    }

    /**
     * Corners of a forward-slanted parallelogram (top leans right) whose horizontal midline spans
     * [midLeft]..[midRight], from [top] to [bottom]: top-left, top-right, bottom-right, bottom-left.
     */
    fun parallelogram(midLeft: Float, midRight: Float, top: Float, bottom: Float, angleDegrees: Float): List<Offset> {
        val half = slantOffset(bottom - top, angleDegrees) / 2f
        return listOf(
            Offset(midLeft + half, top),
            Offset(midRight + half, top),
            Offset(midRight - half, bottom),
            Offset(midLeft - half, bottom),
        )
    }

    /**
     * The state band across [width]: the full band and, when [fill] is not null, the filled part
     * (from the left edge to a boundary parallel to the edges at [fill] of the way along).
     */
    data class Band(val full: List<Offset>, val filled: List<Offset>?)

    fun band(width: Float, top: Float, bottom: Float, fill: Float?, angleDegrees: Float): Band {
        val full = parallelogram(0f, width, top, bottom, angleDegrees)
        val filled = fill?.let { f ->
            val boundary = width * f.coerceIn(0f, 1f)
            if (boundary <= 0f) null else parallelogram(0f, boundary, top, bottom, angleDegrees)
        }
        return Band(full, filled)
    }

    /** Share of bar [index] (0-based) of [bars] that is filled at [progress] (0..1). */
    fun barFill(progress: Float, index: Int, bars: Int = 3): Float =
        (progress.coerceIn(0f, 1f) * bars - index).coerceIn(0f, 1f)

    fun path(points: List<Offset>): Path = Path().apply {
        if (points.isEmpty()) return@apply
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
        close()
    }
}

/** The active rep count as displayed: at least two digits ("07"). Accessibility uses the real number. */
fun padReps(reps: Int): String = if (reps in 0..9) "0$reps" else reps.toString()
