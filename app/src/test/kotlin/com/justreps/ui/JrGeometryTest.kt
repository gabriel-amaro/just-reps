package com.justreps.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.justreps.ui.components.HeroDefaults
import com.justreps.ui.components.JrGeometry
import com.justreps.ui.components.padReps
import com.justreps.ui.theme.JrType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JrGeometryTest {

    private val eps = 1e-3f

    @Test fun `reps are padded to two digits in the display only`() {
        assertEquals("00", padReps(0))
        assertEquals("07", padReps(7))
        assertEquals("10", padReps(10))
        assertEquals("105", padReps(105))
        assertEquals("1000", padReps(1000))
    }

    @Test fun `twenty degree slant moves the top right by height times tan 20`() {
        assertEquals(36.397f, JrGeometry.slantOffset(100f, 20f), eps)
        assertEquals(0f, JrGeometry.slantOffset(100f, 0f), eps)
    }

    @Test fun `slant overhang is skew times glyph height whatever the sign`() {
        assertEquals(15f, JrGeometry.slantOverhang(-0.15f, 100f), eps)
        assertEquals(15f, JrGeometry.slantOverhang(0.15f, 100f), eps)
        assertEquals(0f, JrGeometry.slantOverhang(0f, 100f), eps)
    }

    @Test fun `fit scale shrinks only when text plus overhang is too wide`() {
        assertEquals(1f, JrGeometry.fitScale(150f, 10f, 200f), eps)
        assertEquals(1f, JrGeometry.fitScale(190f, 10f, 200f), eps)
        // 220 + 30 = 250 must become 200.
        assertEquals(0.8f, JrGeometry.fitScale(220f, 30f, 200f), eps)
        // The overhang alone can force a shrink.
        assertTrue(JrGeometry.fitScale(200f, 10f, 200f) < 1f)
        assertEquals(1f, JrGeometry.fitScale(100f, 0f, Float.POSITIVE_INFINITY), eps)
    }

    @Test fun `chord of a circle`() {
        assertEquals(200f, JrGeometry.circleChord(200f, 0f), eps)
        assertEquals(0f, JrGeometry.circleChord(200f, 100f), eps)
        assertEquals(0f, JrGeometry.circleChord(200f, 150f), eps)
        assertEquals(160f, JrGeometry.circleChord(200f, 60f), eps) // 2 * sqrt(100^2 - 60^2)
        assertEquals(160f, JrGeometry.circleChord(200f, -60f), eps)
    }

    @Test fun `hero chord uses the far edge of the glyphs and the margins`() {
        // Diameter 200, glyphs 120 tall centered: far edge 60 from center → chord 160, minus 2 × 8.
        assertEquals(144f, HeroDefaults.chordWidth(200.dp, 120.dp).value, eps)
        // Moved down by 10: far edge 70 → chord 2 * sqrt(100^2 - 70^2) = 142.83.
        assertEquals(142.83f - 16f, HeroDefaults.chordWidth(200.dp, 120.dp, centerOffset = 10.dp).value, 0.01f)
        assertEquals(0f, HeroDefaults.chordWidth(100.dp, 300.dp).value, eps)
    }

    @Test fun `digits share one cell width so 10 and 11 occupy the same cells`() {
        val advance = mapOf('0' to 50f, '1' to 32f, ':' to 25f)
        val ten = JrGeometry.cells("10", 50f) { advance.getValue(it) }
        val eleven = JrGeometry.cells("11", 50f) { advance.getValue(it) }
        assertEquals(ten.map { it.left to it.width }, eleven.map { it.left to it.width })
        val clock = JrGeometry.cells("1:04", 50f) { advance.getValue(it) }
        assertEquals(listOf(0f, 50f, 75f, 125f), clock.map { it.left })
        assertEquals(25f, clock[1].width, eps)
    }

    @Test fun `band is a forward slanted parallelogram whose midline spans the width`() {
        val band = JrGeometry.band(width = 200f, top = 50f, bottom = 150f, fill = null, angleDegrees = 20f)
        assertNull(band.filled)
        val (tl, tr, br, bl) = band.full
        val half = 36.397f / 2f
        // Top leans right: the top corners sit right of the bottom corners.
        assertEquals(half, tl.x, eps); assertEquals(50f, tl.y, eps)
        assertEquals(200f + half, tr.x, eps)
        assertEquals(200f - half, br.x, eps); assertEquals(150f, br.y, eps)
        assertEquals(-half, bl.x, eps)
        assertTrue(tl.x > bl.x && tr.x > br.x)
    }

    @Test fun `band fill boundary is parallel to the edges and sits at fill of the width`() {
        val band = JrGeometry.band(200f, 0f, 100f, fill = 0.33f, angleDegrees = 20f)
        val filled = band.filled!!
        val midBoundary = (filled[1].x + filled[2].x) / 2f
        assertEquals(66f, midBoundary, eps)
        assertEquals(band.full[0].x - band.full[3].x, filled[1].x - filled[2].x, eps)
        assertNull(JrGeometry.band(200f, 0f, 100f, fill = 0f, angleDegrees = 20f).filled)
        assertEquals(band.full, JrGeometry.band(200f, 0f, 100f, fill = 1f, angleDegrees = 20f).filled)
        assertEquals(band.full, JrGeometry.band(200f, 0f, 100f, fill = 1.7f, angleDegrees = 20f).filled)
    }

    @Test fun `motif bars fill one after another`() {
        assertEquals(listOf(0f, 0f, 0f), (0..2).map { JrGeometry.barFill(0f, it) })
        assertEquals(listOf(1f, 0f, 0f), (0..2).map { JrGeometry.barFill(1f / 3f, it) }.map { Math.round(it * 1000) / 1000f })
        assertEquals(listOf(1f, 0.5f, 0f), (0..2).map { JrGeometry.barFill(0.5f, it) })
        assertEquals(listOf(1f, 1f, 1f), (0..2).map { JrGeometry.barFill(1f, it) })
        assertEquals(listOf(1f, 1f, 1f), (0..2).map { JrGeometry.barFill(4f, it) })
    }

    @Test fun `teko cap height follows the weight axis`() {
        assertEquals(0.622f, JrType.capHeightEm(FontWeight.Light), eps)
        assertEquals(0.642f, JrType.capHeightEm(FontWeight.Bold), eps)
        assertEquals(0.637f, JrType.capHeightEm(FontWeight.SemiBold), eps)
    }
}
