package com.justreps.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.Text
import com.justreps.ui.components.DisplayText
import com.justreps.ui.components.HeroDefaults
import com.justreps.ui.components.HeroLayout
import com.justreps.ui.components.HeroNumber
import com.justreps.ui.components.StateBand
import com.justreps.ui.components.StateLabel
import com.justreps.ui.components.StateLabelVariant
import com.justreps.ui.components.StripeMotif
import com.justreps.ui.components.measureHero
import com.justreps.ui.components.padReps
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrType
import com.justreps.ui.theme.JustRepsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.hypot

/**
 * Phase 1 design-system components rendered on the JVM (Robolectric native graphics) at round
 * 227 dp and 192 dp, plus font scale 1.3. Writes one PNG per frame to
 * app/build/screenshots/components/ and a contact sheet to app/build/screenshots/contact-phase1.png,
 * and checks fit, slant direction, weights and digit stability from pixels and layout measurements.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class ComponentScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private class Frame(val name: String, val round: Boolean = true, val content: @Composable () -> Unit)

    // ---------------------------------------------------------------- frames

    /** A hero as phase 2 will place it: centered, glyphs 30 % of the screen, fitted to the chord. */
    @Composable
    private fun HeroOnScreen(
        text: String,
        band: Color? = JrColors.Active,
        fill: Float? = 0.7f,
        ambient: Boolean = false,
        outline: Boolean = true,
        color: Color = JrColors.Primary,
        background: Color = Color.Black,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
            val glyph = maxHeight * HERO_FRACTION
            if (band != null && !ambient) StateBand(band, fill, Modifier.fillMaxSize())
            HeroNumber(
                text,
                Modifier
                    .testTag("hero")
                    .then(if (outline) Modifier.border(1.dp, Color(0x99FF3B3B)) else Modifier),
                color = color,
                maxGlyphHeight = glyph,
                availableWidth = HeroDefaults.chordWidth(maxWidth, glyph),
                ambient = ambient,
            )
        }
    }

    private fun heroFrames(): List<Frame> = listOf(
        Frame("hero-00") { HeroOnScreen(padReps(0), fill = 0f) },
        Frame("hero-07") { HeroOnScreen(padReps(7)) },
        Frame("hero-105") { HeroOnScreen("105", fill = 1f) },
        Frame("hero-999") { HeroOnScreen("999", fill = null) },
        Frame("hero-1000") { HeroOnScreen("1000", fill = null) },
        Frame("hero-59-59") { HeroOnScreen("59:59", band = JrColors.Rest, fill = 0.33f) },
        Frame("hero-ready") { HeroOnScreen("READY", band = JrColors.Ready, fill = 1f) },
        Frame("hero-07-ambient") { HeroOnScreen(padReps(7), ambient = true) },
        Frame("hero-10-vs-11") {
            // "10" in green and "11" in magenta drawn on top of each other: the 1s must coincide.
            Box(Modifier.fillMaxSize()) {
                HeroOnScreen("10", band = null, outline = false, color = Color(0xFF3DE07A))
                Box(Modifier.fillMaxSize()) { HeroOnScreen("11", band = null, outline = true, color = Color(0x99FF40FF), background = Color.Transparent) }
            }
        },
    )

    private fun labelFrames(): List<Frame> = listOf(
        Frame("labels") {
            Column(
                Modifier.fillMaxSize().background(Color.Black),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StateLabel("Motion", JrColors.Active)
                    StateLabel("Tap", JrColors.Active)
                }
                StateLabel("Rest", JrColors.Rest, variant = StateLabelVariant.Banner)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StateLabel("Ready", JrColors.Ready)
                    StateLabel("Paused", JrColors.Paused)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StripeMotif(JrColors.Active)
                    DisplayText("JUST REPS", JrType.display(30.sp, slanted = true), JrColors.Primary)
                }
            }
        },
    )

    private fun systemFrames(): List<Frame> = listOf(
        Frame("motif", round = false) {
            Column(
                Modifier.fillMaxSize().background(Color.Black).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(JrColors.Active, JrColors.Rest, JrColors.Ready, JrColors.Paused).forEach { StripeMotif(it) }
                }
                listOf(0f, 1f / 3f, 0.5f, 2f / 3f, 1f).forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("%.2f".format(p), color = JrColors.Secondary, fontSize = 10.sp, modifier = Modifier.width(34.dp))
                        StripeMotif(JrColors.Active, progress = p)
                        Spacer(Modifier.width(8.dp))
                        StripeMotif(JrColors.Rest, progress = p)
                        Spacer(Modifier.width(8.dp))
                        StripeMotif(JrColors.Ready, progress = p)
                    }
                }
            }
        },
        Frame("weights", round = false) {
            Column(Modifier.fillMaxSize().background(Color.Black), verticalArrangement = Arrangement.SpaceEvenly) {
                listOf(FontWeight.Light, FontWeight.Normal, FontWeight.SemiBold, FontWeight.Bold).forEach { w ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${w.weight}", color = JrColors.Secondary, fontSize = 10.sp, modifier = Modifier.width(34.dp))
                        HeroNumber("0123456789", Modifier.weight(1f), maxGlyphHeight = 34.dp, weight = w, slanted = false)
                    }
                }
            }
        },
    ) + listOf(
        "green" to JrColors.Active, "blue" to JrColors.Rest, "amber" to JrColors.Ready, "grey" to JrColors.Paused,
    ).map { (name, color) ->
        Frame("band-$name", round = false) {
            Column(Modifier.fillMaxSize().background(Color.Black).padding(vertical = 4.dp)) {
                listOf<Float?>(null, 0f, 0.33f, 0.7f, 1f).forEach { f ->
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                        StateBand(color, f, Modifier.fillMaxSize(), height = maxHeight * 0.72f)
                        Text(f?.toString() ?: "null", color = JrColors.Primary, fontSize = 10.sp, modifier = Modifier.padding(start = 20.dp))
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- rendering

    private fun render(tag: String, frames: List<Frame>) {
        val current = mutableStateOf(frames.first())
        compose.setContent { JustRepsTheme { Box(Modifier.fillMaxSize().background(Color.Black)) { current.value.content() } } }
        val dir = File("build/screenshots/components").apply { mkdirs() }
        val shots = frames.map { f ->
            current.value = f
            compose.waitForIdle()
            val raw = compose.onRoot().captureToImage().asAndroidBitmap()
            if (f.name.startsWith("hero-") && !f.name.contains("vs")) assertHeroInsideCircle(tag, f.name)
            val bmp = if (f.round) roundMask(raw) else raw
            File(dir, "$tag-${f.name}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            f.name to bmp
        }
        File(dir, "strip-$tag.png").outputStream().use { strip(tag, shots).compress(Bitmap.CompressFormat.PNG, 100, it) }
        rebuildContactSheet(dir)
    }

    /** Every ink pixel of the hero (no band) must be inside the circle with a small margin. */
    private fun assertHeroInsideCircle(tag: String, name: String) {
        val node = compose.onNodeWithTag("hero").fetchSemanticsNodeBounds()
        val root = compose.onRoot().captureToImage().asAndroidBitmap()
        val r = minOf(root.width, root.height) / 2f
        var worst = Float.NEGATIVE_INFINITY
        var inkLeft = Int.MAX_VALUE
        var inkRight = Int.MIN_VALUE
        for (y in 0 until root.height) for (x in 0 until root.width) {
            if (!isWhiteInk(root.getPixel(x, y))) continue
            worst = maxOf(worst, hypot(x + 0.5f - root.width / 2f, y + 0.5f - root.height / 2f) - r)
            inkLeft = minOf(inkLeft, x); inkRight = maxOf(inkRight, x)
        }
        assertTrue("$tag $name: no ink found", inkRight >= inkLeft)
        assertTrue("$tag $name: ink reaches ${worst}px past the circle", worst < -2f)
        // Slant overhang included: the ink stays inside the hero's own bounds (available width).
        assertTrue("$tag $name: ink $inkLeft..$inkRight outside hero bounds $node", inkLeft >= node.left - 1 && inkRight <= node.right + 1)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.fetchSemanticsNodeBounds(): Rect {
        val b = fetchSemanticsNode().boundsInRoot
        return Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
    }

    // ---------------------------------------------------------------- tests

    @Test fun components227() = render("227", heroFrames() + labelFrames() + systemFrames())

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun components192() = render("192", heroFrames() + labelFrames() + systemFrames())

    @Config(fontScale = 1.3f)
    @Test fun heroesFontScale227() = render("227-fs1.3", heroFrames() + labelFrames())

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi", fontScale = 1.3f)
    @Test fun heroesFontScale192() = render("192-fs1.3", heroFrames() + labelFrames())

    /** "10" → "11" and "9" → "10" keep the same font size, baseline and ink center (layout, not pixels). */
    @Test fun heroDigitsDoNotMove() {
        val results = mutableMapOf<String, HeroLayout>()
        compose.setContent {
            val m = rememberTextMeasurer()
            val d = LocalDensity.current
            listOf("9", "10", "11", "19", "07", "08").forEach {
                results[it] = measureHero(m, it, FontWeight.Bold, slanted = true, maxCapPx = with(d) { 68.dp.toPx() }, availableWidthPx = with(d) { 200.dp.toPx() }, density = d.density)
            }
        }
        compose.waitForIdle()
        val ten = results.getValue("10")
        val eleven = results.getValue("11")
        assertEquals(ten.fontSizePx, eleven.fontSizePx, 0.001f)
        assertEquals(ten.baseline, eleven.baseline, 0.001f)
        assertEquals(ten.inkCenterX, eleven.inkCenterX, 0.001f)
        assertEquals(ten.inkLeft, eleven.inkLeft, 0.001f)
        assertEquals(ten.inkRight, eleven.inkRight, 0.001f)
        // The second digit's cell does not move when only it changes.
        assertEquals(ten.glyphs[1].cell, eleven.glyphs[1].cell.copy(char = '0'))
        assertEquals(results.getValue("07").inkLeft, results.getValue("08").inkLeft, 0.001f)
        assertEquals(results.getValue("11").glyphs[0].drawLeft, results.getValue("19").glyphs[0].drawLeft, 0.001f)
        // Growing from one to two digits keeps the center and the baseline.
        assertEquals(results.getValue("9").inkCenterX, ten.inkCenterX, 0.001f)
        assertEquals(results.getValue("9").baseline, ten.baseline, 0.001f)
        // Teko's own digits are not equal width (no tnum): the cells are what keeps them still.
        assertTrue(ten.glyphs[0].layout.size.width != ten.glyphs[1].layout.size.width)
    }

    /** With a font scale of 1.3 the hero keeps the dp size it has at 1.0. */
    @Config(fontScale = 1.3f)
    @Test fun heroSizeIgnoresFontScale() {
        var layout: HeroLayout? = null
        var fontScale = 0f
        compose.setContent {
            val m = rememberTextMeasurer()
            val d = LocalDensity.current
            fontScale = d.fontScale
            layout = measureHero(m, "07", FontWeight.Bold, slanted = true, maxCapPx = with(d) { 60.dp.toPx() }, availableWidthPx = Float.POSITIVE_INFINITY, density = d.density)
        }
        compose.waitForIdle()
        assertEquals(1.3f, fontScale, 0.001f)
        val d = compose.density.density
        val measured = layout!!
        assertEquals(60f * d / JrType.capHeightEm(FontWeight.Bold), measured.fontSizePx, 0.01f)
        assertEquals(60f * d, measured.height, 0.01f)
    }

    /** The slant leans the tops of the glyphs to the right, and Bold is visibly heavier than Light. */
    @Test fun slantDirectionAndWeights() {
        compose.setContent {
            JustRepsTheme {
                Column(Modifier.background(Color.Black)) {
                    // 4 × 50 dp: everything stays on the 227 dp screen, so the captures are complete.
                    HeroNumber("1", Modifier.testTag("slanted").width(120.dp), maxGlyphHeight = 50.dp, slanted = true)
                    HeroNumber("1", Modifier.testTag("upright").width(120.dp), maxGlyphHeight = 50.dp, slanted = false)
                    HeroNumber("08", Modifier.testTag("light").width(120.dp), maxGlyphHeight = 50.dp, slanted = false, weight = FontWeight.Light)
                    HeroNumber("08", Modifier.testTag("bold").width(120.dp), maxGlyphHeight = 50.dp, slanted = false, weight = FontWeight.Bold)
                }
            }
        }
        compose.waitForIdle()
        val slanted = compose.onNodeWithTag("slanted").captureToImage().asAndroidBitmap()
        val upright = compose.onNodeWithTag("upright").captureToImage().asAndroidBitmap()
        val (sTop, sBottom) = topAndBottomInkCenter(slanted)
        val (uTop, uBottom) = topAndBottomInkCenter(upright)
        // The "1" has a flag at its top left, so compare against the upright glyph rather than zero.
        val skewPx = (sTop - sBottom) - (uTop - uBottom)
        println("slant: slanted top-bottom = ${sTop - sBottom} px, upright = ${uTop - uBottom} px, lean = $skewPx px")
        // Glyph 100 px tall at xhdpi: the top fifth sits ~0.15 × 0.8 × 100 ≈ 12 px right of the bottom fifth.
        assertTrue("tops must lean right (got $skewPx px)", skewPx > 8f)

        val light = inkCount(compose.onNodeWithTag("light").captureToImage().asAndroidBitmap())
        val bold = inkCount(compose.onNodeWithTag("bold").captureToImage().asAndroidBitmap())
        println("weights: light ink = $light px, bold ink = $bold px")
        assertTrue("Bold ($bold) must be much heavier than Light ($light)", bold > light * 1.4)
    }

    // ---------------------------------------------------------------- pixels

    private fun isWhiteInk(c: Int): Boolean {
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        return r > 140 && g > 140 && b > 140
    }

    private fun inkCount(b: Bitmap): Int {
        var n = 0
        for (y in 0 until b.height) for (x in 0 until b.width) if (isWhiteInk(b.getPixel(x, y))) n++
        return n
    }

    /** Mean x of the ink in the top and bottom 20 % of the inked rows. */
    private fun topAndBottomInkCenter(b: Bitmap): Pair<Float, Float> {
        val rows = (0 until b.height).filter { y -> (0 until b.width).any { isWhiteInk(b.getPixel(it, y)) } }
        val band = maxOf(1, rows.size / 5)
        fun meanX(ys: List<Int>): Float {
            var sum = 0L; var n = 0
            for (y in ys) for (x in 0 until b.width) if (isWhiteInk(b.getPixel(x, y))) { sum += x; n++ }
            return sum.toFloat() / n
        }
        return meanX(rows.take(band)) to meanX(rows.takeLast(band))
    }

    /** Greys out everything outside the inscribed circle, like the round display. */
    private fun roundMask(src: Bitmap): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val outside = android.graphics.Path().apply {
            addCircle(src.width / 2f, src.height / 2f, minOf(src.width, src.height) / 2f, android.graphics.Path.Direction.CW)
            fillType = android.graphics.Path.FillType.INVERSE_WINDING
        }
        Canvas(out).drawPath(outside, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(40, 40, 40) })
        return out
    }

    // ---------------------------------------------------------------- contact sheet

    /** One row per config: frames scaled to [CELL] px tall with captions, wrapped at [PER_ROW]. */
    private fun strip(tag: String, shots: List<Pair<String, Bitmap>>): Bitmap {
        val rows = shots.chunked(PER_ROW)
        val cellW = CELL + GAP
        val rowH = CELL + CAPTION + GAP
        val out = Bitmap.createBitmap(PER_ROW * cellW + GAP, TITLE + rows.size * rowH + GAP, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(android.graphics.Color.rgb(24, 24, 24))
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 22f }
        val title = Paint(text).apply { textSize = 30f; isFakeBoldText = true }
        c.drawText(stripTitle(tag), GAP.toFloat(), TITLE - 12f, title)
        val scalePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        rows.forEachIndexed { ri, row ->
            row.forEachIndexed { ci, (name, bmp) ->
                val x = GAP + ci * cellW
                val y = TITLE + ri * rowH
                val w = (bmp.width * CELL.toFloat() / bmp.height).toInt().coerceAtMost(CELL)
                c.drawBitmap(bmp, null, Rect(x, y, x + w, y + CELL), scalePaint)
                c.drawText(name, x.toFloat(), (y + CELL + CAPTION - 8).toFloat(), text)
            }
        }
        return out
    }

    private fun stripTitle(tag: String) = when (tag) {
        "227" -> "227 dp, font scale 1.0"
        "192" -> "192 dp, font scale 1.0"
        "227-fs1.3" -> "227 dp, font scale 1.3 (heroes keep their dp size)"
        "192-fs1.3" -> "192 dp, font scale 1.3 (heroes keep their dp size)"
        else -> tag
    }

    /** Stacks every strip on disk (227, 192, then the font-scale ones) into the phase contact sheet. */
    private fun rebuildContactSheet(dir: File) {
        val strips = listOf("227", "192", "227-fs1.3", "192-fs1.3")
            .map { File(dir, "strip-$it.png") }
            .filter { it.exists() }
            .map { android.graphics.BitmapFactory.decodeFile(it.path) }
        if (strips.isEmpty()) return
        val w = strips.maxOf { it.width }
        val out = Bitmap.createBitmap(w, strips.sumOf { it.height }, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        var y = 0
        strips.forEach { c.drawBitmap(it, 0f, y.toFloat(), null); y += it.height }
        File(dir.parentFile, "contact-phase1.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val HERO_FRACTION = 0.30f
        const val CELL = 300
        const val CAPTION = 30
        const val GAP = 12
        const val TITLE = 48
        const val PER_ROW = 8
    }
}
