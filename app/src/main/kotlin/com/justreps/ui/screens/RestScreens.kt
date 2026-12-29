package com.justreps.ui.screens

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.justreps.R
import com.justreps.core.session.RestTimer
import com.justreps.data.Settings
import com.justreps.ui.components.HeroNumber
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.numberStyle
import kotlin.math.abs

@Composable
fun RestPickerScreen(current: Int, onPick: (Int) -> Unit, onCustom: () -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    val isCustom = current !in Settings.REST_PRESETS
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            item { ListHeader { Text(stringResource(R.string.rest)) } }
            Settings.REST_PRESETS.forEach { seconds ->
                item {
                    RadioButton(
                        selected = seconds == current,
                        onSelect = { onPick(seconds) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(RestTimer.format(seconds * 1000L), style = numberStyle(androidx.wear.compose.material3.MaterialTheme.typography.titleMedium.fontSize)) },
                    )
                }
            }
            item {
                RadioButton(
                    selected = isCustom,
                    onSelect = onCustom,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.custom)) },
                    secondaryLabel = if (isCustom) ({ Text(RestTimer.format(current * 1000L)) }) else null,
                )
            }
        }
    }
}

/** Custom rest: big value, −/+ buttons, and the rotary crown/bezel in 5 s steps. */
@Composable
fun CustomRestScreen(initial: Int, onSave: (Int) -> Unit) {
    var seconds by rememberSaveable { mutableIntStateOf(initial.coerceIn(Settings.CUSTOM_MIN, Settings.CUSTOM_MAX)) }
    val focus = remember { FocusRequester() }
    var accumulated by remember { mutableFloatStateOf(0f) }
    fun step(d: Int) { seconds = (seconds + d * Settings.CUSTOM_STEP).coerceIn(Settings.CUSTOM_MIN, Settings.CUSTOM_MAX) }

    ScreenScaffold {
        Box(
            Modifier
                .fillMaxSize()
                .onRotaryScrollEvent {
                    accumulated += it.verticalScrollPixels
                    while (abs(accumulated) >= 40f) {
                        step(if (accumulated > 0) 1 else -1)
                        accumulated -= if (accumulated > 0) 40f else -40f
                    }
                    true
                }
                .focusRequester(focus)
                .focusable(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 36.dp)) {
                Text(stringResource(R.string.rest), color = JrColors.Secondary)
                HeroNumber(RestTimer.format(seconds * 1000L), JrColors.Primary, Modifier.fillMaxWidth().size(width = 160.dp, height = 70.dp), heightFraction = 0.8f)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { step(-1) }, modifier = Modifier.size(56.dp, 48.dp), label = { Text("−5") })
                    FilledTonalButton(onClick = { step(1) }, modifier = Modifier.size(56.dp, 48.dp), label = { Text("+5") })
                }
            }
            EdgeButton(
                onClick = { onSave(seconds) },
                buttonSize = EdgeButtonSize.Small,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) { Text(stringResource(R.string.save)) }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
