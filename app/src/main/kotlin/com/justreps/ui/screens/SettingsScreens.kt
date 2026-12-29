package com.justreps.ui.screens

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.justreps.JustRepsApplication
import com.justreps.R
import com.justreps.core.model.NANOS_PER_MS
import com.justreps.core.model.TapSensitivity
import com.justreps.core.params.TapParams
import com.justreps.core.tap.TapCalibration
import com.justreps.core.tap.TapCalibrator
import com.justreps.data.Settings
import com.justreps.session.SensorConfig
import com.justreps.ui.components.HeroNumber
import com.justreps.ui.theme.JrColors

@Composable
fun AdvancedSettingsScreen(
    settings: Settings,
    onSensitivity: (TapSensitivity) -> Unit,
    onRepHaptics: (Boolean) -> Unit,
    onCalibrate: () -> Unit,
    onResetCalibration: () -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.testTag("settings-list")) {
            item { ListHeader { Text(stringResource(R.string.tap_sensitivity)) } }
            listOf(
                TapSensitivity.LOW to R.string.sensitivity_low,
                TapSensitivity.MEDIUM to R.string.sensitivity_medium,
                TapSensitivity.HIGH to R.string.sensitivity_high,
            ).forEach { (value, label) ->
                item {
                    RadioButton(
                        selected = settings.tapSensitivity == value,
                        onSelect = { onSensitivity(value) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(label)) },
                    )
                }
            }
            item {
                WideButton(
                    stringResource(R.string.calibrate_taps),
                    onCalibrate,
                    secondary = if (settings.tapCalibration != null) stringResource(R.string.calibrated) else null,
                )
            }
            if (settings.tapCalibration != null) {
                item { WideButton(stringResource(R.string.reset_calibration), onResetCalibration) }
            }
            item {
                SwitchButton(
                    checked = settings.repHaptics,
                    onCheckedChange = onRepHaptics,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.rep_vibration)) },
                )
            }
        }
    }
}

/**
 * Optional 3–5 tap calibration. Sensors run only while this screen is visible.
 * Thresholds are clamped in [TapCalibrator] so it never asks for hard taps.
 */
@Composable
fun CalibrationScreen(onSaved: (TapCalibration) -> Unit, onDone: () -> Unit) {
    val app = LocalContext.current.applicationContext as JustRepsApplication
    val calibrator = remember { TapCalibrator(TapParams()) }
    var taps by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        app.sensors.samples(SensorConfig.forMode(com.justreps.core.model.CountMode.TAP)).collect { s ->
            if (saved) return@collect
            if (calibrator.onSample(s)) {
                val ms = app.haptics.rep()
                calibrator.suppressUntil(s.tNanos + (ms + 120) * NANOS_PER_MS)
                taps = calibrator.tapsRecorded
                if (calibrator.isComplete) {
                    calibrator.result()?.let(onSaved)
                    saved = true
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            // Leaving early with enough taps still saves a calibration.
            if (!saved) calibrator.result()?.let(onSaved)
        }
    }

    CalibrationContent(taps = taps, targetTaps = calibrator.targetTaps, saved = saved, onDone = onDone)
}

/** What the calibration screen shows, without the sensors (also used by the screenshot tests). */
@Composable
internal fun CalibrationContent(taps: Int, targetTaps: Int, saved: Boolean, onDone: () -> Unit) {
    ScreenScaffold {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The instruction starts under the clock and is narrow enough to stay inside the circle
            // there; the hero fills the space down to the Done button.
            Column(
                Modifier.fillMaxSize().padding(top = maxHeight * 0.15f, bottom = 60.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (saved) stringResource(R.string.calibration_done)
                    else stringResource(R.string.calibration_instructions, targetTaps),
                    textAlign = TextAlign.Center,
                    color = if (saved) JrColors.Active else JrColors.Secondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth(0.66f).testTag("calibration-text"),
                )
                HeroNumber(
                    stringResource(R.string.calibration_progress, taps, targetTaps),
                    Modifier.weight(1f).fillMaxWidth().testTag("calibration-progress"),
                    color = if (saved) JrColors.Active else JrColors.Primary,
                    heightFraction = 0.35f,
                    slanted = false,
                )
            }
            EdgeButton(
                onClick = onDone,
                buttonSize = EdgeButtonSize.Small,
                modifier = Modifier.align(Alignment.BottomCenter).testTag("calibration-done"),
                colors = ButtonDefaults.buttonColors(containerColor = JrColors.Active, contentColor = Color.Black),
            ) { Text(stringResource(R.string.done)) }
        }
    }
}
