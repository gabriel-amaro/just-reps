package com.justreps.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.justreps.R
import com.justreps.core.model.CountMode
import com.justreps.core.session.RestTimer
import com.justreps.data.Settings
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.numberStyle

/**
 * Only what is needed to start: rest, target reps, mode, Start. Mode and Settings are compact
 * buttons; everything fits on one screen.
 */
@Composable
fun HomeScreen(
    settings: Settings,
    canStart: Boolean,
    onRest: () -> Unit,
    onReps: () -> Unit,
    onToggleMode: () -> Unit,
    onStart: () -> Unit,
    onSettings: () -> Unit,
) {
    // A fixed layout instead of a list: Start must be visible the moment the app opens, and an
    // EdgeButton attached to a scrolling list stays collapsed until the list is scrolled to its end.
    ScreenScaffold {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
            val h = maxHeight
            val small = h < 210.dp // e.g. 192 dp screens: drop the title to leave room for Start
            Column(
                Modifier.fillMaxWidth().padding(top = h * if (small) 0.15f else 0.12f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!small && canStart) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = JrColors.Active,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!canStart) {
                    Text(
                        stringResource(R.string.no_sensor),
                        style = MaterialTheme.typography.bodySmall,
                        color = JrColors.Danger,
                        textAlign = TextAlign.Center,
                    )
                }
                val numberLabel = numberStyle(MaterialTheme.typography.titleMedium.fontSize)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(
                        onClick = onRest,
                        modifier = Modifier.weight(1f).testTag("rest"),
                        label = { Text(RestTimer.format(settings.restSeconds * 1000L), style = numberLabel, maxLines = 1) },
                        secondaryLabel = { Text(stringResource(R.string.rest), maxLines = 1) },
                    )
                    val target = Settings.clampTarget(settings.targetReps)
                    FilledTonalButton(
                        onClick = onReps,
                        modifier = Modifier.weight(1f).testTag("reps"),
                        label = {
                            if (target == Settings.TARGET_OFF) {
                                Text(stringResource(R.string.target_off), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            } else {
                                Text(target.toString(), style = numberLabel, maxLines = 1)
                            }
                        },
                        secondaryLabel = { Text(stringResource(R.string.reps), maxLines = 1) },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = if (small) 0.dp else 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CompactButton(
                        onClick = onToggleMode,
                        modifier = Modifier.weight(1f).testTag("mode"),
                        label = {
                            Text(
                                stringResource(if (settings.mode == CountMode.MOTION) R.string.mode_motion else R.string.mode_tap),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(),
                    )
                    CompactButton(
                        onClick = onSettings,
                        modifier = Modifier.weight(1f),
                        label = {
                            Text(
                                stringResource(R.string.settings),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        },
                        colors = ButtonDefaults.outlinedButtonColors(),
                        border = ButtonDefaults.outlinedButtonBorder(enabled = true),
                    )
                }
            }
            EdgeButton(
                onClick = onStart,
                enabled = canStart,
                buttonSize = EdgeButtonSize.Small,
                modifier = Modifier.align(Alignment.BottomCenter).testTag("start"),
                colors = ButtonDefaults.buttonColors(containerColor = JrColors.Active, contentColor = Color.Black),
            ) {
                Text(stringResource(R.string.start), fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Shared full-width button used by the setting screens. */
@Composable
internal fun WideButton(text: String, onClick: () -> Unit, secondary: String? = null) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(text) },
        secondaryLabel = secondary?.let { { Text(it) } },
    )
}
