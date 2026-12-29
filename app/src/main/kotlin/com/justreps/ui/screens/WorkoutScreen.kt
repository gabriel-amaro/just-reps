package com.justreps.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.justreps.R
import com.justreps.core.model.CountMode
import com.justreps.core.session.RestTimer
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import com.justreps.ui.components.HeroNumber
import com.justreps.ui.components.Pulse
import com.justreps.ui.theme.JrColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs

/**
 * The workout: page 1 is the glanceable state (reps, rest, ready, paused); swipe left for controls.
 * The rotary input on page 1 corrects the rep count by ±1.
 */
@Composable
fun WorkoutScreen(
    state: SessionState,
    ambient: Boolean,
    repPulses: Flow<Int>,
    onCommand: (SessionInput) -> Unit,
    onSwitchMode: () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { 2 })
    HorizontalPagerScaffold(pagerState = pagerState) {
        HorizontalPager(state = pagerState) { page ->
            if (page == 0) {
                MainPage(state, ambient, repPulses, onCommand)
            } else {
                ControlsPage(state, onCommand, onSwitchMode)
            }
        }
    }
}

@Composable
private fun MainPage(state: SessionState, ambient: Boolean, repPulses: Flow<Int>, onCommand: (SessionInput) -> Unit) {
    val focus = remember { FocusRequester() }
    var accumulated by remember { mutableFloatStateOf(0f) }
    ScreenScaffold {
        Box(
            Modifier
                .fillMaxSize()
                .testTag("main-page")
                .onRotaryScrollEvent {
                    accumulated += it.verticalScrollPixels
                    if (abs(accumulated) >= 48f) {
                        onCommand(SessionInput.Adjust(if (accumulated > 0) 1 else -1))
                        accumulated = 0f
                    }
                    true
                }
                .focusRequester(focus)
                .focusable(),
            contentAlignment = Alignment.Center,
        ) {
            when (state.phase) {
                SetPhase.READY -> ReadyToStart(state)
                SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> ActiveSet(state, ambient, repPulses)
                SetPhase.REST -> Resting(state, ambient)
                SetPhase.REST_COMPLETE -> RestComplete(state, ambient)
                SetPhase.PAUSED -> Paused(state) { onCommand(SessionInput.Resume) }
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun ModeLabel(mode: CountMode, color: Color) {
    Text(
        stringResource(if (mode == CountMode.MOTION) R.string.mode_motion else R.string.mode_tap).uppercase(),
        color = color,
        style = MaterialTheme.typography.labelSmall,
        letterSpacing = 1.5.sp,
    )
}

@Composable
private fun ReadyToStart(state: SessionState) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize().padding(vertical = 28.dp)) {
        ModeLabel(state.mode, JrColors.Secondary)
        HeroNumber("0", JrColors.Primary, Modifier.weight(1f).fillMaxWidth(), heightFraction = 0.75f)
        Text(
            stringResource(if (state.mode == CountMode.TAP) R.string.tap_hint else R.string.start_moving),
            color = JrColors.Secondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        Text(stringResource(R.string.set_n, state.setNumber), color = JrColors.Secondary, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ActiveSet(state: SessionState, ambient: Boolean, repPulses: Flow<Int>) {
    val accent = if (ambient) JrColors.Primary else JrColors.Active
    val target = state.activeTarget
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (target != null && !ambient) {
            // Progress towards the target around the edge, so the rep number keeps its full size.
            CircularProgressIndicator(
                progress = { targetProgress(state.currentReps, target) },
                modifier = Modifier.fillMaxSize().padding(3.dp).testTag("target-progress"),
                colors = ProgressIndicatorDefaults.colors(indicatorColor = JrColors.Active, trackColor = JrColors.Track),
                strokeWidth = 8.dp,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize().padding(vertical = 26.dp)) {
            ModeLabel(state.mode, accent)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Pulse(repPulses, enabled = !ambient) {
                    HeroNumber(
                        state.currentReps.toString(),
                        accent,
                        Modifier.fillMaxSize().testTag("rep-count"),
                        heightFraction = 0.92f,
                        weight = if (ambient) FontWeight.Light else FontWeight.SemiBold,
                    )
                }
            }
            val setLabel = stringResource(R.string.set_n, state.setNumber).uppercase()
            val detail = if (target != null) {
                stringResource(R.string.target_progress, state.currentReps, target)
            } else {
                stringResource(R.string.total_n, state.totalReps)
            }
            Text(
                "$setLabel  ·  $detail",
                color = JrColors.Secondary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                modifier = Modifier.testTag("set-detail"),
            )
        }
    }
}

/** Share of the target done, full once reached (counting past it keeps the ring full). */
internal fun targetProgress(reps: Int, target: Int): Float =
    if (target <= 0) 0f else (reps.toFloat() / target).coerceIn(0f, 1f)

@Composable
private fun rememberNow(ambient: Boolean): Long {
    val now by produceState(SystemClock.elapsedRealtimeNanos(), ambient) {
        while (true) {
            value = SystemClock.elapsedRealtimeNanos()
            delay(if (ambient) 1000 else 200)
        }
    }
    return now
}

@Composable
private fun Resting(state: SessionState, ambient: Boolean) {
    val now = rememberNow(ambient)
    val remaining = RestTimer.remainingMs(state, now)
    val fraction = RestTimer.remainingFraction(state, now)
    val accent = if (ambient) JrColors.Primary else JrColors.Rest
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!ambient) {
            CircularProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxSize().padding(3.dp),
                colors = ProgressIndicatorDefaults.colors(indicatorColor = JrColors.Rest, trackColor = JrColors.Track),
                strokeWidth = 8.dp,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize().padding(vertical = 34.dp, horizontal = 20.dp)) {
            Text(stringResource(R.string.rest).uppercase(), color = accent, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.5.sp)
            HeroNumber(RestTimer.format(remaining), JrColors.Primary, Modifier.weight(1f).fillMaxWidth().testTag("rest-time"), heightFraction = 0.8f)
            state.completedSets.lastOrNull()?.let {
                Text(pluralStringResource(R.plurals.last_set_reps, it.reps, it.reps), color = JrColors.Secondary, style = MaterialTheme.typography.labelMedium)
            }
            Text(stringResource(R.string.next_set_n, state.setNumber), color = JrColors.Secondary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun RestComplete(state: SessionState, ambient: Boolean) {
    val accent = if (ambient) JrColors.Primary else JrColors.Ready
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!ambient) {
            CircularProgressIndicator(
                progress = { 1f },
                modifier = Modifier.fillMaxSize().padding(3.dp),
                colors = ProgressIndicatorDefaults.colors(indicatorColor = JrColors.Ready, trackColor = JrColors.Track),
                strokeWidth = 8.dp,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                stringResource(R.string.ready),
                color = accent,
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("ready"),
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.set_n, state.setNumber), color = JrColors.Secondary, style = MaterialTheme.typography.labelMedium)
            state.completedSets.lastOrNull()?.let {
                Text(pluralStringResource(R.plurals.last_set_reps, it.reps, it.reps), color = JrColors.Secondary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun Paused(state: SessionState, onResume: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, modifier = Modifier.padding(16.dp)) {
        Text(stringResource(R.string.paused), color = JrColors.Paused, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.total_n, state.totalReps), color = JrColors.Secondary, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onResume,
            colors = ButtonDefaults.buttonColors(containerColor = JrColors.Active, contentColor = Color.Black),
            label = { Text(stringResource(R.string.resume), fontWeight = FontWeight.Bold) },
        )
    }
}

@Composable
private fun ControlsPage(state: SessionState, onCommand: (SessionInput) -> Unit, onSwitchMode: () -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    val paused = state.phase == SetPhase.PAUSED
    val inSet = state.phase == SetPhase.ACTIVE || state.phase == SetPhase.END_CANDIDATE

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            item { ListHeader { Text(stringResource(R.string.adjust_reps)) } }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { onCommand(SessionInput.Adjust(-1)) },
                        modifier = Modifier.weight(1f).testTag("minus"),
                        label = { Text(stringResource(R.string.minus_one), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                    )
                    FilledTonalButton(
                        onClick = { onCommand(SessionInput.Adjust(+1)) },
                        modifier = Modifier.weight(1f).testTag("plus"),
                        label = { Text(stringResource(R.string.plus_one), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = { onCommand(if (paused) SessionInput.Resume else SessionInput.Pause) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(if (paused) R.string.resume else R.string.pause)) },
                )
            }
            if (inSet) {
                item {
                    FilledTonalButton(
                        onClick = { onCommand(SessionInput.EndSet) },
                        modifier = Modifier.fillMaxWidth().testTag("end-set"),
                        label = { Text(stringResource(R.string.end_set)) },
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = onSwitchMode,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(if (state.mode == CountMode.MOTION) R.string.switch_to_tap else R.string.switch_to_motion)) },
                )
            }
            item {
                Button(
                    onClick = { confirmEnd = true },
                    modifier = Modifier.fillMaxWidth().testTag("end-workout"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3A1414), contentColor = JrColors.Danger),
                    label = { Text(stringResource(R.string.end_workout)) },
                )
            }
        }
    }

    AlertDialog(
        visible = confirmEnd,
        onDismissRequest = { confirmEnd = false },
        title = { Text(stringResource(R.string.end_workout_question)) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = { confirmEnd = false; onCommand(SessionInput.EndWorkout) },
                modifier = Modifier.testTag("confirm-end"),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { confirmEnd = false }) },
    )
}
