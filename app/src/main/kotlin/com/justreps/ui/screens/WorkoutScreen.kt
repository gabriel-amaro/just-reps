package com.justreps.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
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
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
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
import com.justreps.ui.components.StateLabel
import com.justreps.ui.components.StateLabelVariant
import com.justreps.ui.components.SupportingLine
import com.justreps.ui.components.WorkoutFrame
import com.justreps.ui.components.padReps
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs

/**
 * The workout: page 1 is the glanceable state (reps, rest, ready, paused); swipe left for controls.
 * The rotary input on page 1 corrects the rep count by ±1. [initialPage] 1 opens on the controls
 * (screenshots).
 */
@Composable
fun WorkoutScreen(
    state: SessionState,
    ambient: Boolean,
    repPulses: Flow<Int>,
    onCommand: (SessionInput) -> Unit,
    onSwitchMode: () -> Unit,
    initialPage: Int = 0,
) {
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 2 })
    HorizontalPagerScaffold(
        pagerState = pagerState,
        // Ambient shows the state only: no page indicator.
        pageIndicator = if (ambient) null else { { HorizontalPageIndicator(pagerState) } },
    ) {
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
                SetPhase.READY -> ReadyToStart(state, ambient)
                SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> ActiveSet(state, ambient, repPulses)
                SetPhase.REST -> Resting(state, ambient)
                SetPhase.REST_COMPLETE -> RestComplete(state, ambient)
                SetPhase.PAUSED -> Paused(state, ambient) { onCommand(SessionInput.Resume) }
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun ModeLabel(mode: CountMode, ambient: Boolean) {
    val motion = mode == CountMode.MOTION
    val description = stringResource(if (motion) R.string.a11y_mode_motion else R.string.a11y_mode_tap)
    PhaseLabel(stringResource(if (motion) R.string.mode_motion else R.string.mode_tap), JrColors.Active, ambient, description)
}

/** The state label under the clock: Teko in the state colour; small and grey in ambient. */
@Composable
private fun PhaseLabel(
    text: String,
    color: Color,
    ambient: Boolean,
    description: String = text,
    variant: StateLabelVariant = StateLabelVariant.Plain,
) {
    val modifier = Modifier.testTag("state-label").clearAndSetSemantics {
        contentDescription = description
        this.text = AnnotatedString(text.uppercase())
    }
    if (ambient) {
        StateLabel(text, JrColors.Ambient, modifier, style = JrType.label.copy(fontSize = 16.sp, fontWeight = FontWeight.Normal))
    } else {
        StateLabel(text, color, modifier, variant = variant)
    }
}

@Composable
private fun Supporting(parts: List<String>, description: List<String>) {
    SupportingLine(
        parts = parts.map { it.uppercase() },
        description = description.joinToString(", "),
        modifier = Modifier.testTag("supporting"),
    )
}

/** READY before the first set: nothing counted yet, so no zero; the band carries the instruction. */
@Composable
private fun ReadyToStart(state: SessionState, ambient: Boolean) {
    val setLabel = stringResource(R.string.set_n, state.setNumber)
    WorkoutFrame(
        band = if (ambient) null else JrColors.Ready,
        fill = null,
        modifier = Modifier.fillMaxSize(),
        label = { PhaseLabel(stringResource(R.string.ready), JrColors.Ready, ambient) },
        bottom = { Supporting(listOf(setLabel), listOf(setLabel)) },
    ) {
        Text(
            stringResource(if (state.mode == CountMode.TAP) R.string.tap_hint else R.string.motion_hint),
            color = if (ambient) JrColors.Ambient else JrColors.Primary,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.testTag("instruction"),
        )
    }
}

@Composable
private fun ActiveSet(state: SessionState, ambient: Boolean, repPulses: Flow<Int>) {
    val target = state.activeTarget
    val reps = state.currentReps
    val setLabel = stringResource(R.string.set_n, state.setNumber)
    val detail = if (target != null) stringResource(R.string.target_n, target) else stringResource(R.string.total_n, state.totalReps)
    val repsDescription = if (target != null) {
        pluralStringResource(R.plurals.a11y_reps_of_target, target, reps, target)
    } else {
        pluralStringResource(R.plurals.a11y_reps, reps, reps)
    }
    WorkoutFrame(
        band = if (ambient) null else JrColors.Active,
        // No target: a static band, no fake progress. Past the target the band stays full.
        fill = target?.let { targetProgress(reps, it) },
        modifier = Modifier.fillMaxSize(),
        label = { ModeLabel(state.mode, ambient) },
        bottom = {
            val parts = if (ambient) listOf(setLabel) else listOf(setLabel, detail)
            Supporting(parts, parts)
        },
    ) {
        Pulse(repPulses, enabled = !ambient) {
            HeroNumber(padReps(reps), Modifier.testTag("rep-count"), ambient = ambient, contentDescription = repsDescription)
        }
    }
}

/** Share of the target done, full once reached (counting past it keeps the band full). */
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

/** "1 minute 4 seconds" for accessibility (the hero shows "1:04"). */
@Composable
private fun durationDescription(ms: Long): String {
    val total = ((ms + 999) / 1000).toInt()
    val minutes = total / 60
    val seconds = total % 60
    val m = pluralStringResource(R.plurals.a11y_minutes, minutes, minutes)
    val s = pluralStringResource(R.plurals.a11y_seconds, seconds, seconds)
    return when {
        minutes == 0 -> s
        seconds == 0 -> m
        else -> "$m $s"
    }
}

@Composable
private fun Resting(state: SessionState, ambient: Boolean) {
    val now = rememberNow(ambient)
    val remaining = RestTimer.remainingMs(state, now)
    val last = state.completedSets.lastOrNull()
    val next = stringResource(R.string.next_set_n, state.setNumber)
    val lastText = last?.let { pluralStringResource(R.plurals.last_reps, it.reps, it.reps) }
    WorkoutFrame(
        band = if (ambient) null else JrColors.Rest,
        // The filled part is the rest still to go, so the band shrinks as the rest runs out.
        fill = RestTimer.remainingFraction(state, now),
        modifier = Modifier.fillMaxSize(),
        label = { PhaseLabel(stringResource(R.string.rest), JrColors.Rest, ambient, variant = StateLabelVariant.Banner) },
        bottom = {
            val parts = if (ambient) listOf(next) else listOfNotNull(lastText, next)
            Supporting(parts, parts)
        },
    ) {
        HeroNumber(
            RestTimer.format(remaining),
            Modifier.testTag("rest-time"),
            ambient = ambient,
            contentDescription = stringResource(R.string.a11y_rest_remaining, durationDescription(remaining)),
        )
    }
}

/** Rest is over: the hero itself says READY, on a full amber band. */
@Composable
private fun RestComplete(state: SessionState, ambient: Boolean) {
    val setLabel = stringResource(R.string.set_n, state.setNumber)
    val lastText = state.completedSets.lastOrNull()?.let { pluralStringResource(R.plurals.last_reps, it.reps, it.reps) }
    val ready = stringResource(R.string.ready)
    WorkoutFrame(
        band = if (ambient) null else JrColors.Ready,
        fill = 1f,
        modifier = Modifier.fillMaxSize(),
        bottom = {
            val parts = if (ambient) listOf(setLabel) else listOfNotNull(setLabel, lastText)
            Supporting(parts, parts)
        },
    ) {
        HeroNumber(ready.uppercase(), Modifier.testTag("ready"), ambient = ambient, contentDescription = ready)
    }
}

/**
 * Paused: grey label and static band; the hero keeps what was on screen (the set's reps, or the
 * rest left when paused from rest), and the native Resume button takes the supporting line's place.
 */
@Composable
private fun Paused(state: SessionState, ambient: Boolean, onResume: () -> Unit) {
    val now = remember(state) { SystemClock.elapsedRealtimeNanos() } // the rest is frozen at pausedAtNanos
    val hero: Pair<String, String>? = when (state.pausedFrom) {
        SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> {
            val reps = state.currentReps
            padReps(reps) to pluralStringResource(R.plurals.a11y_reps, reps, reps)
        }
        SetPhase.REST, SetPhase.REST_COMPLETE -> {
            val remaining = RestTimer.remainingMs(state, now)
            RestTimer.format(remaining) to stringResource(R.string.a11y_paused_rest, durationDescription(remaining))
        }
        else -> null
    }
    WorkoutFrame(
        band = if (ambient) null else JrColors.Paused,
        fill = null,
        modifier = Modifier.fillMaxSize(),
        label = { PhaseLabel(stringResource(R.string.paused), JrColors.Paused, ambient) },
        bottom = {
            // In ambient a tap only wakes the screen, so the button is not drawn.
            if (!ambient) {
                Button(
                    onClick = onResume,
                    modifier = Modifier.testTag("resume"),
                    colors = ButtonDefaults.buttonColors(containerColor = JrColors.Paused, contentColor = Color.Black),
                    label = { Text(stringResource(R.string.resume), fontWeight = FontWeight.Bold) },
                )
            }
        },
    ) {
        if (hero != null) {
            HeroNumber(hero.first, Modifier.testTag("paused-hero"), ambient = ambient, contentDescription = hero.second)
        } else {
            // Paused before anything was counted: no zero, just the set about to start.
            Text(
                stringResource(R.string.set_n, state.setNumber).uppercase(),
                color = if (ambient) JrColors.Ambient else JrColors.Primary,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("instruction"),
            )
        }
    }
}

@Composable
private fun ControlsPage(state: SessionState, onCommand: (SessionInput) -> Unit, onSwitchMode: () -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    val paused = state.phase == SetPhase.PAUSED
    val inSet = state.phase == SetPhase.ACTIVE || state.phase == SetPhase.END_CANDIDATE

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.testTag("controls-list")) {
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
                // Resume looks like the Resume button on the paused main page (grey, black text).
                FilledTonalButton(
                    onClick = { onCommand(if (paused) SessionInput.Resume else SessionInput.Pause) },
                    modifier = Modifier.fillMaxWidth().testTag("pause-resume"),
                    colors = if (paused) {
                        ButtonDefaults.buttonColors(containerColor = JrColors.Paused, contentColor = Color.Black)
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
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
                    colors = ButtonDefaults.buttonColors(containerColor = DangerContainer, contentColor = JrColors.Danger),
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

/** End workout: the danger colour at the static band alpha, over black. */
private val DangerContainer = JrColors.Danger.copy(alpha = JrColors.BAND_STATIC_ALPHA).compositeOver(JrColors.Background)
