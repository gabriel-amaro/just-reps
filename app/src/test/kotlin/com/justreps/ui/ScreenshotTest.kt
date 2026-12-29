package com.justreps.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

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

    /** Blacks out everything outside the inscribed circle. */
    private fun roundMask(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(android.graphics.Color.rgb(40, 40, 40))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawCircle(src.width / 2f, src.height / 2f, minOf(src.width, src.height) / 2f, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(src, 0f, 0f, p)
        return out
    }

    private fun base(mode: CountMode = CountMode.MOTION) = SessionState(mode, 90_000, sessionStartNanos = now - sec(1500.0))

    @Test fun home() = shoot("01-home") {
        HomeScreen(Settings(mode = CountMode.MOTION), canStart = true, {}, {}, {}, {}, {}) // fresh-install defaults
    }

    @Test fun ready() = shoot("02-ready") {
        WorkoutScreen(base(CountMode.TAP), ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Test fun activeSet() = shoot("03-active") {
        val s = base().copy(
            phase = SetPhase.ACTIVE, setNumber = 3,
            currentRepTimes = List(12) { now - sec(30.0 - it * 2) },
            completedSets = listOf(SetRecord(1, 12, CountMode.MOTION, 0, 1), SetRecord(2, 10, CountMode.MOTION, 0, 1)),
        )
        WorkoutScreen(s, ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Test fun activeSetAmbient() = shoot("04-active-ambient") {
        val s = base().copy(phase = SetPhase.ACTIVE, setNumber = 3, currentRepTimes = List(8) { now - sec(20.0 - it * 2) })
        WorkoutScreen(s, ambient = true, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Test fun rest() = shoot("05-rest") {
        val s = base().copy(
            phase = SetPhase.REST, setNumber = 4,
            completedSets = listOf(SetRecord(1, 12, CountMode.MOTION, 0, 1), SetRecord(2, 10, CountMode.MOTION, 0, 1), SetRecord(3, 9, CountMode.MOTION, 0, 1)),
            restStartNanos = now - sec(26.0), restEndNanos = now + sec(64.0),
        )
        WorkoutScreen(s, ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Test fun restComplete() = shoot("06-ready-after-rest") {
        val s = base().copy(
            phase = SetPhase.REST_COMPLETE, setNumber = 4,
            completedSets = listOf(SetRecord(3, 9, CountMode.MOTION, 0, 1)),
            restStartNanos = now - sec(95.0), restEndNanos = now - sec(5.0),
        )
        WorkoutScreen(s, ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Test fun paused() = shoot("07-paused") {
        val s = base().copy(phase = SetPhase.PAUSED, pausedFrom = SetPhase.REST, pausedAtNanos = now,
            completedSets = listOf(SetRecord(1, 12, CountMode.MOTION, 0, 1)), restStartNanos = now - sec(10.0), restEndNanos = now + sec(80.0))
        WorkoutScreen(s, ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Test fun summary() = shoot("08-summary") {
        val s = base().copy(
            completedSets = listOf(12, 10, 10, 8).mapIndexed { i, r -> SetRecord(i + 1, r, CountMode.MOTION, 0, 1) },
            endedAtNanos = now,
        )
        SummaryScreen(s, onDone = {})
    }

    @Test fun settings() = shoot("09-settings") {
        AdvancedSettingsScreen(Settings(), {}, {}, {}, {})
    }

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun activeSetSmallWatch() = shoot("10-active-small") {
        val s = base().copy(phase = SetPhase.ACTIVE, setNumber = 12, currentRepTimes = List(105) { now - sec(200.0 - it) })
        WorkoutScreen(s, ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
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

    private fun activeWithTarget(reps: Int, target: Int) = base().copy(
        phase = SetPhase.ACTIVE, setNumber = 3, targetReps = target,
        currentRepTimes = List(reps) { now - sec(30.0 - it * 2) },
        completedSets = listOf(SetRecord(1, 10, CountMode.MOTION, 0, 1), SetRecord(2, 10, CountMode.MOTION, 0, 1)),
    )

    @Test fun activeSetWithTarget() = shoot("18-active-target") {
        WorkoutScreen(activeWithTarget(7, 10), ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Test fun activeSetWithTargetAmbient() = shoot("19-active-target-ambient") {
        WorkoutScreen(activeWithTarget(7, 10), ambient = true, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }

    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    @Test fun activeSetPastTargetSmallWatch() = shoot("20-active-target-small") {
        WorkoutScreen(activeWithTarget(12, 10).copy(phase = SetPhase.END_CANDIDATE, setNumber = 12), ambient = false, repPulses = emptyFlow(), onCommand = {}, onSwitchMode = {})
    }
}
