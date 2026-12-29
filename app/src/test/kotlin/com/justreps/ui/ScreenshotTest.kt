package com.justreps.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.AppScaffold
import com.justreps.core.model.CountMode
import com.justreps.core.model.NANOS_PER_SECOND
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import com.justreps.core.session.SetRecord
import com.justreps.data.Settings
import com.justreps.ui.screens.AdvancedSettingsScreen
import com.justreps.ui.screens.HomeScreen
import com.justreps.ui.screens.RepsPickerScreen
import com.justreps.ui.screens.RestPickerScreen
import com.justreps.ui.screens.SummaryScreen
import com.justreps.ui.screens.WorkoutScreen
import com.justreps.ui.theme.JustRepsTheme
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.hypot

/**
 * Renders the real screens on the JVM (Robolectric native graphics) at round-watch sizes and saves
 * PNGs to app/build/screenshots, masked to a circle like the display. Used to review the layout
 * without an emulator; it does not replace looking at the physical watch.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class ScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private val now get() = SystemClock.elapsedRealtimeNanos()
    private fun sec(s: Double) = (s * NANOS_PER_SECOND).toLong()

    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.setContent { JustRepsTheme { AppScaffold { content() } } }
        compose.waitForIdle()
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        val out = File("build/screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { roundMask(bmp).compress(Bitmap.CompressFormat.PNG, 100, it) }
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

    private fun base(mode: CountMode = CountMode.MOTION) = SessionState(mode, 90_000, sessionStartNanos = now - sec(1500.0))

    @Test fun home() = shoot("01-home") {
        HomeScreen(Settings(mode = CountMode.MOTION), canStart = true, {}, {}, {}, {}, {}) // fresh-install defaults
    }

    @Test fun settings() = shoot("09-settings") {
        AdvancedSettingsScreen(Settings(), {}, {}, {}, {})
    }

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun homeSmallWatch() = shoot("11-home-small") {
        HomeScreen(Settings(restSeconds = 125, targetReps = 12, mode = CountMode.TAP), canStart = true, {}, {}, {}, {}, {})
    }

    @Test fun restPicker() = shoot("12-rest-picker") {
        RestPickerScreen(currentSeconds = Settings.DEFAULT_REST_SECONDS, onConfirm = {})
    }

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun restPickerSmallWatch() = shoot("13-rest-picker-small") {
        RestPickerScreen(currentSeconds = 95, onConfirm = {})
    }

    @Test fun repsPicker() = shoot("14-reps-picker") {
        RepsPickerScreen(currentReps = Settings.DEFAULT_TARGET_REPS, onConfirm = {})
    }

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun repsPickerSmallWatch() = shoot("15-reps-picker-small") {
        RepsPickerScreen(currentReps = 1, onConfirm = {})
    }

    @Test fun repsPickerOff() = shoot("16-reps-picker-off") {
        RepsPickerScreen(currentReps = Settings.TARGET_OFF, onConfirm = {})
    }

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun homeTargetOffSmallWatch() = shoot("17-home-target-off-small") {
        HomeScreen(Settings(targetReps = Settings.TARGET_OFF), canStart = true, {}, {}, {}, {}, {})
    }

    // ------------------------------------------------------------ phase 2: workout screens

    /** One phase-2 screenshot: [content] under the app scaffold, or [shouldHide] tags that must be absent. */
    private class Frame(val name: String, val shouldHide: List<String> = emptyList(), val content: @Composable () -> Unit)

    private fun sets(vararg reps: Int) = reps.mapIndexed { i, r -> SetRecord(i + 1, r, CountMode.MOTION, 0, 1) }

    private fun active(reps: Int, target: Int?, setNumber: Int = 3, phase: SetPhase = SetPhase.ACTIVE, done: List<SetRecord> = sets(12, 10)) =
        base().copy(
            phase = phase, setNumber = setNumber, targetReps = target,
            currentRepTimes = List(reps) { now - sec(30.0 - it * 0.02) },
            completedSets = done,
        )

    /** Rest of [restSeconds] configured with [leftSeconds] to go, after sets of 12, 10 and 9 reps. */
    private fun resting(leftSeconds: Double, restSeconds: Double = 90.0) = base().copy(
        phase = SetPhase.REST, setNumber = 4, completedSets = sets(12, 10, 9),
        restStartNanos = now - sec(restSeconds - leftSeconds), restEndNanos = now + sec(leftSeconds),
    )

    private fun restComplete() = base().copy(
        phase = SetPhase.REST_COMPLETE, setNumber = 4, completedSets = sets(12, 10, 9),
        restStartNanos = now - sec(95.0), restEndNanos = now - sec(5.0),
    )

    private fun pausedFromSet() = active(7, 10).copy(phase = SetPhase.PAUSED, pausedFrom = SetPhase.ACTIVE, pausedAtNanos = now)

    private fun pausedFromRest() = base().copy(
        phase = SetPhase.PAUSED, pausedFrom = SetPhase.REST, pausedAtNanos = now, completedSets = sets(12),
        restStartNanos = now - sec(10.0), restEndNanos = now + sec(80.0),
    )

    @Composable
    private fun Workout(state: SessionState, ambient: Boolean = false, page: Int = 0) =
        WorkoutScreen(state, ambient = ambient, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {}, initialPage = page)

    private fun workoutFrames(): List<Frame> = listOf(
        Frame("ready-motion", shouldHide = listOf("rep-count")) { Workout(base(CountMode.MOTION)) },
        Frame("ready-tap", shouldHide = listOf("rep-count")) { Workout(base(CountMode.TAP)) },
        Frame("active-00-t10") { Workout(active(0, 10)) },
        Frame("active-07-t10") { Workout(active(7, 10)) },
        Frame("active-12-t10-exceeded") { Workout(active(12, 10, phase = SetPhase.END_CANDIDATE)) },
        Frame("active-12-off") { Workout(active(12, null)) },
        Frame("active-105-off") { Workout(active(105, null, setNumber = 12, done = emptyList())) },
        Frame("active-1000-off") { Workout(active(1000, null, setNumber = 12, done = emptyList())) },
        Frame("active-tap-07-t10") { Workout(active(7, 10).copy(mode = CountMode.TAP)) },
        Frame("rest-1-04") { Workout(resting(64.0)) },
        Frame("rest-10-00") { Workout(resting(600.0, restSeconds = 600.0)) },
        Frame("rest-59-59") { Workout(resting(3599.0, restSeconds = 3600.0)) },
        Frame("ready-after-rest") { Workout(restComplete()) },
        Frame("paused-set") { Workout(pausedFromSet()) },
        Frame("paused-rest") { Workout(pausedFromRest()) },
        Frame("paused-ready") { Workout(base().copy(phase = SetPhase.PAUSED, pausedFrom = SetPhase.READY, pausedAtNanos = now)) },
        Frame("ambient-ready", shouldHide = listOf("rep-count")) { Workout(base(), ambient = true) },
        Frame("ambient-active-07-t10") { Workout(active(7, 10), ambient = true) },
        Frame("ambient-active-8-off") { Workout(active(8, null), ambient = true) },
        Frame("ambient-rest") { Workout(resting(64.0), ambient = true) },
        Frame("ambient-ready-after-rest") { Workout(restComplete(), ambient = true) },
        Frame("ambient-paused") { Workout(pausedFromRest(), ambient = true) },
        Frame("controls") { Workout(active(7, 10), page = 1) },
        Frame("controls-rest") { Workout(resting(64.0), page = 1) },
        Frame("summary") { SummaryScreen(base().copy(completedSets = sets(12, 10, 10, 8), endedAtNanos = now), onDone = {}) },
    )

    /** The hero screens again at font scale 1.3 (supporting text grows, the hero keeps its dp size). */
    private fun fontScaleFrames(): List<Frame> {
        val keep = setOf("ready-tap", "active-07-t10", "active-105-off", "rest-1-04", "rest-59-59", "ready-after-rest", "paused-rest")
        return workoutFrames().filter { it.name in keep }
    }

    private fun renderWorkout(tag: String, frames: List<Frame>) {
        val current = mutableStateOf(frames.first())
        compose.setContent { JustRepsTheme { AppScaffold { key(current.value.name) { current.value.content() } } } }
        val dir = File("build/screenshots/phase2").apply { mkdirs() }
        val shots = frames.map { f ->
            current.value = f
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1_000) // let entry animations (EdgeButton, indicator) settle
            compose.waitForIdle()
            checkLayout(tag, f)
            val bmp = roundMask(compose.onRoot().captureToImage().asAndroidBitmap())
            File(dir, "$tag-${f.name}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            f.name to bmp
        }
        File(dir, "strip-$tag.png").outputStream().use { ContactSheet.strip(stripTitle(tag), shots).compress(Bitmap.CompressFormat.PNG, 100, it) }
        ContactSheet.stack(
            listOf("227", "192", "227-fs1.3", "192-fs1.3").map { File(dir, "strip-$it.png") } + listOfNotNull(beforeAfter(dir)),
            File(dir.parentFile, "contact-phase2.png"),
        )
    }

    private fun stripTitle(tag: String) = when (tag) {
        "227" -> "Phase 2 workout screens, 227 dp, font scale 1.0"
        "192" -> "Phase 2 workout screens, 192 dp, font scale 1.0"
        "227-fs1.3" -> "227 dp, font scale 1.3 (hero sized in dp; it shrinks only if the larger text leaves less room)"
        "192-fs1.3" -> "192 dp, font scale 1.3 (hero sized in dp; it shrinks only if the larger text leaves less room)"
        else -> tag
    }

    /**
     * Layout checks from semantics bounds: the label, hero and supporting line (or Resume button)
     * stay inside the circle with a 4 dp margin and keep their top-to-bottom order without overlap;
     * READY before the first set shows no rep count.
     */
    private fun checkLayout(tag: String, f: Frame) {
        f.shouldHide.forEach { compose.onAllNodesWithTag(it).assertCountEquals(0) }
        if (f.name.startsWith("controls") || f.name == "summary") return
        val density = compose.density.density
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val r = minOf(root.width, root.height) / 2f
        val cx = root.center.x
        val cy = root.center.y
        val margin = 4f * density
        fun bounds(t: String) = compose.onAllNodesWithTag(t).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        val label = bounds("state-label")
        val hero = listOf("rep-count", "rest-time", "ready", "paused-hero", "instruction").firstNotNullOfOrNull { bounds(it) }
        val bottom = bounds("supporting") ?: bounds("resume")
        listOfNotNull("label" to label, "hero" to hero, "bottom" to bottom).forEach { (what, b) ->
            if (b == null) return@forEach
            listOf(b.topLeft, b.topRight, b.bottomLeft, b.bottomRight).forEach { p ->
                val d = hypot(p.x - cx, p.y - cy)
                assertTrue("$tag ${f.name}: $what corner $p is ${(d - r) / density} dp from the edge", d <= r - margin)
            }
        }
        if (label != null && hero != null) assertTrue("$tag ${f.name}: label $label overlaps hero $hero", label.bottom <= hero.top)
        if (hero != null && bottom != null) assertTrue("$tag ${f.name}: hero $hero overlaps bottom $bottom", hero.bottom <= bottom.top)
        if (label != null) assertTrue("$tag ${f.name}: label top ${label.top / density} dp collides with the clock", label.top >= 22f * density)
        if (bottom != null) assertTrue("$tag ${f.name}: bottom slot reaches the page indicator", bottom.bottom <= root.bottom - 16f * density)
    }

    /**
     * Optional before/after strip: when JR_BEFORE_DIR points at the phase-1 screenshots (old UI),
     * pairs them with the matching phase-2 shots.
     */
    private fun beforeAfter(dir: File): File? {
        val before = System.getenv("JR_BEFORE_DIR")?.let(::File)?.takeIf { it.isDirectory } ?: return null
        val pairs = listOf(
            "02-ready" to "227-ready-tap",
            "18-active-target" to "227-active-07-t10",
            "03-active" to "227-active-12-off",
            "20-active-target-small" to "192-active-12-t10-exceeded",
            "10-active-small" to "192-active-105-off",
            "05-rest" to "227-rest-1-04",
            "06-ready-after-rest" to "227-ready-after-rest",
            "07-paused" to "227-paused-rest",
            "04-active-ambient" to "227-ambient-active-8-off",
            "19-active-target-ambient" to "227-ambient-active-07-t10",
            "08-summary" to "227-summary",
        ).mapNotNull { (b, a) ->
            val bf = File(before, "$b.png")
            val af = File(dir, "$a.png")
            if (bf.exists() && af.exists()) Triple(b, a, bf to af) else null
        }
        if (pairs.isEmpty()) return null
        val shots = pairs.flatMap { (b, a, files) ->
            listOf("before $b" to BitmapFactory.decodeFile(files.first.path), "after $a" to BitmapFactory.decodeFile(files.second.path))
        }
        val out = File(dir, "strip-before-after.png")
        out.outputStream().use { ContactSheet.strip("Before (old UI) / after (phase 2), in pairs", shots, perRow = 6).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return out
    }

    @Test fun workout227() = renderWorkout("227", workoutFrames())

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun workout192() = renderWorkout("192", workoutFrames())

    @Config(fontScale = 1.3f)
    @Test fun workoutFontScale227() = renderWorkout("227-fs1.3", fontScaleFrames())

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi", fontScale = 1.3f)
    @Test fun workoutFontScale192() = renderWorkout("192-fs1.3", fontScaleFrames())

    /** Hero, label and supporting line expose real numbers and readable text, not the padded display. */
    @Test fun workoutAccessibility() {
        val state = mutableStateOf(active(7, 10))
        compose.setContent { JustRepsTheme { AppScaffold { Workout(state.value) } } }
        compose.waitForIdle()
        compose.onNodeWithTag("rep-count").assertContentDescriptionEquals("7 of 10 reps")
        compose.onNodeWithTag("state-label").assertContentDescriptionEquals("Counting by motion")
        compose.onNodeWithTag("supporting").assertContentDescriptionEquals("Set 3, Target 10")
        compose.onNodeWithTag("supporting").assertTextEquals("SET 3 · TARGET 10")

        state.value = active(12, null)
        compose.waitForIdle()
        compose.onNodeWithTag("rep-count").assertContentDescriptionEquals("12 reps")
        compose.onNodeWithTag("supporting").assertContentDescriptionEquals("Set 3, Total 34")

        state.value = resting(64.0)
        compose.waitForIdle()
        compose.onNodeWithTag("rest-time").assert(hasContentDescription("Rest, 1 minute", substring = true))
        compose.onNodeWithTag("state-label").assertContentDescriptionEquals("Rest")
        compose.onNodeWithTag("supporting").assertContentDescriptionEquals("Last 9 reps, Next set 4")

        state.value = base()
        compose.waitForIdle()
        compose.onAllNodesWithTag("rep-count").assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("0 reps") or hasText("00")).assertCountEquals(0)
        compose.onNodeWithTag("instruction").assertTextEquals("Start moving")
    }
}
