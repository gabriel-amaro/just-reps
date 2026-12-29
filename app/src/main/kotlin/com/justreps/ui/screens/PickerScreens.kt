package com.justreps.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Picker
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.TimePickerColors
import androidx.wear.compose.material3.TimePickerDefaults
import androidx.wear.compose.material3.TimePickerType
import androidx.wear.compose.material3.rememberPickerState
import com.justreps.R
import com.justreps.data.Settings
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.numberStyle
import java.time.LocalTime

/*
 * Full-screen value pickers opened from Home. Each one follows the same contract:
 * it gets the current setting, shows it as the initial value, and reports the confirmed value
 * (already clamped to the setting's valid range) through `onConfirm`. Saving and navigating back
 * is the caller's job (see AppRoot). Swiping away cancels without saving.
 * Range and clamping rules live next to the setting in [Settings]; the conversion between the
 * setting and the picker's own value type lives here as plain functions so it can be unit tested.
 */

/**
 * Rest time as minutes:seconds, using the stock Material 3 [TimePicker] in
 * [TimePickerType.MinutesSeconds] mode (rotary input, round-screen layout and confirm button included).
 */
@Composable
fun RestPickerScreen(currentSeconds: Int, onConfirm: (seconds: Int) -> Unit) {
    val initial = remember(currentSeconds) { restSecondsToPickerTime(currentSeconds) }
    PickerScaffold {
        TimePicker(
            initialTime = initial,
            onTimePicked = { onConfirm(pickerTimeToRestSeconds(it)) },
            timePickerType = TimePickerType.MinutesSeconds,
            colors = pickerColors(),
        )
    }
}

/**
 * Target reps per set: a single Material 3 [Picker] column with "Off" followed by 1…50
 * (rotary input and swipe scrolling from the component), and a confirm button at the bottom edge
 * in the same place and style as the one inside [TimePicker].
 */
@Composable
fun RepsPickerScreen(currentReps: Int, onConfirm: (reps: Int) -> Unit) {
    val state = rememberPickerState(
        initialNumberOfOptions = REPS_PICKER_OPTIONS,
        initiallySelectedIndex = targetRepsToPickerIndex(currentReps),
        shouldRepeatOptions = false,
    )
    val off = stringResource(R.string.target_off)
    val selected by remember(state) { derivedStateOf { pickerIndexToTargetReps(state.selectedOptionIndex) } }
    val description = if (selected == Settings.TARGET_OFF) off else pluralStringResource(R.plurals.target_reps_description, selected, selected)
    PickerScaffold {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val h = maxHeight
            Column(Modifier.fillMaxSize().padding(top = h * 0.07f, bottom = h * 0.27f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.target_reps),
                    color = JrColors.Active,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Picker(
                    state = state,
                    contentDescription = { description },
                    modifier = Modifier.fillMaxWidth().weight(1f).testTag("reps-picker"),
                ) { index ->
                    val isSelected = index == selectedOptionIndex
                    val reps = pickerIndexToTargetReps(index)
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            if (reps == Settings.TARGET_OFF) off else reps.toString(),
                            color = if (isSelected) JrColors.Primary else JrColors.Secondary,
                            style = numberStyle(if (reps == Settings.TARGET_OFF) 34.sp else 40.sp),
                            maxLines = 1,
                        )
                    }
                }
            }
            EdgeButton(
                onClick = { onConfirm(pickerIndexToTargetReps(state.selectedOptionIndex)) },
                buttonSize = EdgeButtonSize.Small,
                modifier = Modifier.align(Alignment.BottomCenter).testTag("confirm-reps"),
                colors = ButtonDefaults.buttonColors(containerColor = JrColors.Active, contentColor = Color.Black),
            ) {
                Icon(CheckIcon, contentDescription = stringResource(R.string.done), modifier = Modifier.padding(2.dp))
            }
        }
    }
}

/** Option 0 is "Off", option n is n reps. */
private const val REPS_PICKER_OPTIONS = Settings.TARGET_MAX_REPS + 1

/** Material "check" glyph (the icon set itself is not a dependency of the app). */
private val CheckIcon: ImageVector by lazy {
    ImageVector.Builder("check", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(9f, 16.17f)
            lineTo(4.83f, 12f)
            lineToRelative(-1.42f, 1.41f)
            lineTo(9f, 19f)
            lineTo(21f, 7f)
            lineToRelative(-1.41f, -1.41f)
            close()
        }
    }.build()
}

/**
 * Pickers put their column label where the time text would be, so the clock is hidden here.
 * The picker numerals keep the native type (UI_SPEC allows Teko only if the API allows it cleanly):
 * [TimePicker] draws every option, selected or not, with one style (`typography.numeralSmall`, or
 * `numeralMedium` on large screens), so Teko could not be limited to the selected value; and
 * Teko's much taller ascent and descent do not fit the picker's fixed row height.
 */
@Composable
private fun PickerScaffold(content: @Composable () -> Unit) {
    ScreenScaffold(timeText = {}) { content() }
}

/** Token colours: selected option white, the other column green, separator secondary grey, confirm green. */
@Composable
private fun pickerColors(): TimePickerColors = TimePickerDefaults.timePickerColors(
    selectedPickerContentColor = JrColors.Primary,
    unselectedPickerContentColor = JrColors.Active,
    separatorColor = JrColors.Secondary,
    pickerLabelColor = JrColors.Active,
    confirmButtonContentColor = Color.Black,
    confirmButtonContainerColor = JrColors.Active,
)

/** The rest setting as the [LocalTime] the minutes:seconds picker starts at (hour is always 0). */
internal fun restSecondsToPickerTime(seconds: Int): LocalTime {
    val s = Settings.clampRest(seconds)
    return LocalTime.of(0, s / 60, s % 60)
}

/** The picked minutes:seconds as a rest setting; 0:00 and other too-short values become the minimum. */
internal fun pickerTimeToRestSeconds(time: LocalTime): Int = Settings.clampRest(time.minute * 60 + time.second)

/** The target setting as the picker option it opens at (option 0 = off). */
internal fun targetRepsToPickerIndex(reps: Int): Int = Settings.clampTarget(reps)

/** The picked option as a target setting ([Settings.TARGET_OFF] for option 0). */
internal fun pickerIndexToTargetReps(index: Int): Int = Settings.clampTarget(index)
