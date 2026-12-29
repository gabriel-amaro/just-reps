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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.AppScaffold
import com.justreps.core.model.CountMode
import com.justreps.core.model.NANOS_PER_SECOND
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import com.justreps.core.session.SetRecord
import com.justreps.data.Settings
import com.justreps.core.tap.TapCalibration
import com.justreps.ui.screens.AdvancedSettingsScreen
import com.justreps.ui.screens.CalibrationContent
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

    // ------------------------------------------------------------ phase 3: Home, pickers, settings

    /**
     * One phase-3 screenshot: [content], then [prepare] (e.g. a scroll) before the capture, then
     * [check] (layout assertions) with the screen tag and frame name.
     */
    private class Screen(
        val name: String,
        val prepare: () -> Unit = {},
        val check: (String) -> Unit = {},
        val content: @Composable () -> Unit,
    )

    private fun home(name: String, settings: Settings, canStart: Boolean = true) =
        Screen(name, check = { checkHome(it, name, canStart) }) { HomeScreen(settings, canStart, {}, {}, {}, {}, {}) }

    private fun homeScreens(): List<Screen> = listOf(
        home("home-defaults", Settings()),
        home("home-target-off", Settings(targetReps = Settings.TARGET_OFF)),
        home("home-tap", Settings(restSeconds = 125, targetReps = 12, mode = CountMode.TAP)),
        home("home-long-rest", Settings(restSeconds = 3599, targetReps = Settings.TARGET_MAX_REPS)),
        home("home-no-sensor", Settings(), canStart = false),
    )

    private val calibrated = TapCalibration(peakThreshold = 1.0, jerkThreshold = 1.0)

    private fun phase3Screens(): List<Screen> = homeScreens() + listOf(
        Screen("rest-picker") { RestPickerScreen(currentSeconds = Settings.DEFAULT_REST_SECONDS, onConfirm = {}) },
        Screen("rest-picker-1-35") { RestPickerScreen(currentSeconds = 95, onConfirm = {}) },
        Screen("reps-picker-10", check = { checkPicker(it, "reps-picker-10") }) { RepsPickerScreen(currentReps = Settings.DEFAULT_TARGET_REPS, onConfirm = {}) },
        Screen("reps-picker-1", check = { checkPicker(it, "reps-picker-1") }) { RepsPickerScreen(currentReps = 1, onConfirm = {}) },
        Screen("reps-picker-off", check = { checkPicker(it, "reps-picker-off") }) { RepsPickerScreen(currentReps = Settings.TARGET_OFF, onConfirm = {}) },
        Screen("settings") { AdvancedSettingsScreen(Settings(), {}, {}, {}, {}) },
        Screen("settings-end", prepare = { scrollToEnd("settings-list") }) {
            AdvancedSettingsScreen(Settings(tapCalibration = calibrated, repHaptics = true), {}, {}, {}, {})
        },
        Screen("calibration", check = { checkCalibration(it, "calibration") }) { CalibrationContent(taps = 2, targetTaps = 5, saved = false, onDone = {}) },
        Screen("calibration-done", check = { checkCalibration(it, "calibration-done") }) { CalibrationContent(taps = 5, targetTaps = 5, saved = true, onDone = {}) },
        Screen("summary", check = { checkDoneExpanded(it, "summary") }) { SummaryScreen(summaryState(12, 10, 10, 8), onDone = {}) },
        Screen("summary-6-sets", check = { checkDoneExpanded(it, "summary-6-sets") }) { SummaryScreen(summaryState(12, 10, 10, 8, 8, 6), onDone = {}) },
        Screen("summary-1h", check = { checkDoneExpanded(it, "summary-1h") }) {
            SummaryScreen(summaryState(12, 10, 10, 8).copy(sessionStartNanos = now - sec(5100.0)), onDone = {})
        },
        Screen("summary-long-end", prepare = { scrollToEnd("summary") }, check = { checkDoneExpanded(it, "summary-long-end") }) {
            SummaryScreen(summaryState(*IntArray(16) { 12 - it % 5 }), onDone = {})
        },
        Screen("controls") { Workout(active(7, 10), page = 1) },
        Screen("controls-end", prepare = { scrollToEnd("controls-list") }) { Workout(active(7, 10), page = 1) },
        Screen("controls-paused") { Workout(pausedFromSet(), page = 1) },
    )

    private fun summaryState(vararg reps: Int) = base().copy(completedSets = sets(*reps), endedAtNanos = now)

    private fun scrollToEnd(tag: String) {
        repeat(4) { compose.onNodeWithTag(tag).performTouchInput { swipeUp() } }
        compose.waitForIdle()
    }

    private fun renderPhase3(tag: String, screens: List<Screen>) {
        val current = mutableStateOf(screens.first())
        compose.setContent { JustRepsTheme { AppScaffold { key(current.value.name) { current.value.content() } } } }
        val dir = File("build/screenshots/phase3").apply { mkdirs() }
        val failures = mutableListOf<String>()
        val shots = screens.map { s ->
            current.value = s
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1_000)
            s.prepare()
            compose.mainClock.advanceTimeBy(1_000) // let entry and scroll animations settle
            compose.waitForIdle()
            // Every screen is captured even when a check fails, so the failure can be looked at.
            try { s.check(tag) } catch (e: AssertionError) { failures += e.message.orEmpty() }
            val bmp = roundMask(compose.onRoot().captureToImage().asAndroidBitmap())
            File(dir, "$tag-${s.name}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            s.name to bmp
        }
        val title = when (tag) {
            "227" -> "Phase 3: Home, pickers, settings, calibration, summary, controls - 227 dp, font scale 1.0"
            "192" -> "Phase 3: Home, pickers, settings, calibration, summary, controls - 192 dp, font scale 1.0"
            else -> "Phase 3: Home at ${tag.replace("-fs", " dp, font scale ")} (wordmark, START and card values sized in dp)"
        }
        File(dir, "strip-$tag.png").outputStream().use { ContactSheet.strip(title, shots).compress(Bitmap.CompressFormat.PNG, 100, it) }
        ContactSheet.stack(
            listOf("227", "192", "227-fs1.3", "192-fs1.3").map { File(dir, "strip-$it.png") } + listOfNotNull(beforeAfterPhase3(dir)),
            File(dir.parentFile, "contact-phase3.png"),
        )
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val height get() = bottom - top
        val width get() = right - left
    }

    private fun box(tag: String, touch: Boolean = false): Box? =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull { it.layoutInfo.isPlaced }?.let {
            val r = if (touch) it.touchBoundsInRoot else it.boundsInRoot
            Box(r.left, r.top, r.right, r.bottom)
        }

    /**
     * True if a rounded rectangle [b] with corner radius [corner] stays [margin] inside the round
     * screen: the farthest point of each corner arc from the screen center is the corner's circle
     * center plus its radius.
     */
    private fun insideCircle(b: Box, corner: Float, margin: Float): Boolean {
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val r = minOf(root.width, root.height) / 2f
        val cx = root.center.x
        val cy = root.center.y
        val rr = minOf(corner, b.width / 2f, b.height / 2f)
        return listOf(b.left + rr to b.top + rr, b.right - rr to b.top + rr, b.left + rr to b.bottom - rr, b.right - rr to b.bottom - rr)
            .all { (x, y) -> hypot(x - cx, y - cy) + rr <= r - margin }
    }

    /**
     * Home: every control inside the circle, nothing (touch area included) reaching the START
     * EdgeButton, cards above the action row, the header clear of the clock, touch targets at least
     * 48 dp, the wordmark shown at 227 dp and dropped under 210 dp, START findable as "Start".
     */
    private fun checkHome(tag: String, name: String, canStart: Boolean) {
        val d = compose.density.density
        val where = "$tag $name"
        val start = box("start") ?: error("$where: no START")
        val header = box("wordmark")
        val small = compose.onRoot().fetchSemanticsNode().boundsInRoot.height / d < 210f
        if (small) assertTrue("$where: wordmark must be dropped under 210 dp", header == null)
        else if (!tag.contains("fs")) assertTrue("$where: wordmark missing", header != null)
        val controls = listOf("rest", "reps", "mode", "settings").associateWith { box(it) ?: error("$where: no $it") }
        val touch = listOf("rest", "reps", "mode", "settings").associateWith { box(it, touch = true)!! }
        controls.forEach { (t, b) ->
            assertTrue("$where: $t outside the circle", insideCircle(b, b.height / 2f, 2f * d))
        }
        touch.forEach { (t, b) ->
            assertTrue("$where: $t touch target ${b.width / d} x ${b.height / d} dp", b.width >= 48f * d - 0.5f && b.height >= 48f * d - 0.5f)
            assertTrue("$where: $t (touch area bottom ${b.bottom / d} dp) reaches START (top ${start.top / d} dp)", b.bottom <= start.top + 0.5f)
        }
        if (header != null) {
            assertTrue("$where: header outside the circle", insideCircle(header, 0f, 4f * d))
            assertTrue("$where: header top ${header.top / d} dp collides with the clock", header.top >= 22f * d)
            assertTrue("$where: header overlaps the cards", header.bottom <= controls.getValue("rest").top)
            assertTrue("$where: header reaches START", header.bottom <= start.top)
        } else {
            assertTrue("$where: cards top ${controls.getValue("rest").top / d} dp collides with the clock", controls.getValue("rest").top >= 24f * d)
        }
        assertTrue("$where: cards overlap the action row", controls.getValue("rest").bottom <= touch.getValue("mode").top + 0.5f)
        if (canStart) {
            compose.onNodeWithText("Start").assertExists()
            compose.onNodeWithTag("start").assert(isEnabled())
        } else {
            compose.onNodeWithTag("start").assert(isNotEnabled()).assert(hasText("No sensor"))
        }
    }

    /** Reps picker: the title is inside the circle and above the picker; the selected option is clear of the confirm button. */
    private fun checkPicker(tag: String, name: String) {
        val d = compose.density.density
        val title = compose.onAllNodes(hasText("Target reps")).fetchSemanticsNodes().first().boundsInRoot
        assertTrue("$tag $name: title outside the circle", insideCircle(Box(title.left, title.top, title.right, title.bottom), 0f, 2f * d))
        val picker = box("reps-picker")!!
        assertTrue("$tag $name: title overlaps the picker", title.bottom <= picker.top + 0.5f)
        // Neighbouring options may fade behind the confirm button (as in the native TimePicker);
        // the selected one, centered in the picker, must be clear of it.
        val confirm = box("confirm-reps")!!
        val selectedBottom = (picker.top + picker.bottom) / 2f + 24f * d
        assertTrue("$tag $name: the selected option reaches the confirm button", selectedBottom <= confirm.top)
    }

    /** Calibration: the instruction is inside the circle and clear of the clock, Done is shown. */
    private fun checkCalibration(tag: String, name: String) {
        val d = compose.density.density
        val text = box("calibration-text")!!
        assertTrue("$tag $name: instruction outside the circle", insideCircle(text, 0f, 2f * d))
        assertTrue("$tag $name: instruction collides with the clock", text.top >= 22f * d)
        val done = box("calibration-done")!!
        assertTrue("$tag $name: Done collapsed (${done.height / d} dp)", done.height >= 50f * d)
    }

    /** The summary's Done EdgeButton is fully expanded (not a collapsed stub) and labelled. */
    private fun checkDoneExpanded(tag: String, name: String) {
        val d = compose.density.density
        val done = box("summary-done") ?: error("$tag $name: Done not shown")
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$tag $name: Done is collapsed (${done.height / d} dp tall)", done.height >= 50f * d)
        assertTrue("$tag $name: Done ${(root.bottom - done.bottom) / d} dp above the bottom edge", done.bottom >= root.bottom - 6f * d)
        compose.onNodeWithTag("summary-done").assert(hasText("Done"))
        if (name != "summary-long-end") {
            val stats = compose.onAllNodesWithTag("summary-stat").fetchSemanticsNodes().map { it.boundsInRoot }
            assertTrue("$tag $name: expected 3 figures", stats.size == 3)
            stats.forEach { r ->
                assertTrue("$tag $name: figure $r outside the circle", insideCircle(Box(r.left, r.top, r.right, r.bottom), 0f, 2f * d))
                assertTrue("$tag $name: figure $r collides with the clock", r.top >= 22f * d)
            }
        }
    }

    /** Before (old UI) / after (phase 3) pairs when JR_BEFORE_DIR points at the old screenshots. */
    private fun beforeAfterPhase3(dir: File): File? {
        val before = System.getenv("JR_BEFORE_DIR")?.let(::File)?.takeIf { it.isDirectory } ?: return null
        val pairs = listOf(
            "01-home" to "227-home-defaults",
            "11-home-small" to "192-home-tap",
            "17-home-target-off-small" to "192-home-target-off",
            "12-rest-picker" to "227-rest-picker",
            "13-rest-picker-small" to "192-rest-picker-1-35",
            "14-reps-picker" to "227-reps-picker-10",
            "15-reps-picker-small" to "192-reps-picker-1",
            "16-reps-picker-off" to "227-reps-picker-off",
            "09-settings" to "227-settings",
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
        out.outputStream().use { ContactSheet.strip("Before (old UI) / after (phase 3), in pairs", shots, perRow = 6).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return out
    }

    @Test fun phase3at227() = renderPhase3("227", phase3Screens())

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun phase3at192() = renderPhase3("192", phase3Screens())

    @Config(fontScale = 1.3f)
    @Test fun phase3HomeFontScale227() = renderPhase3("227-fs1.3", homeScreens())

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi", fontScale = 1.3f)
    @Test fun phase3HomeFontScale192() = renderPhase3("192-fs1.3", homeScreens())
}
