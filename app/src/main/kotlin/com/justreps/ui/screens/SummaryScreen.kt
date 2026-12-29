package com.justreps.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.justreps.R
import com.justreps.core.session.SessionState
import com.justreps.core.session.WorkoutSummary
import com.justreps.ui.components.DisplayText
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrDimens
import com.justreps.ui.theme.JrType
import com.justreps.ui.theme.numberStyle

/** Four facts, no dashboard. */
@Composable
fun SummaryScreen(state: SessionState, onDone: () -> Unit) {
    val summary = remember(state) { WorkoutSummary.from(state, SystemClock.elapsedRealtimeNanos()) }
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(
        scrollState = listState,
        edgeButton = { EdgeButton(onClick = onDone, buttonSize = EdgeButtonSize.Medium) { Text(stringResource(R.string.done)) } },
    ) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.testTag("summary")) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Stat(summary.totalSets.toString(), stringResource(R.string.sets))
                    Stat(summary.totalReps.toString(), stringResource(R.string.reps))
                }
            }
            item { Stat(WorkoutSummary.formatDuration(summary.durationMs), stringResource(R.string.duration)) }
            if (summary.repsPerSet.isNotEmpty()) {
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(stringResource(R.string.reps_per_set), color = JrColors.Secondary, style = MaterialTheme.typography.labelSmall)
                        Text(
                            summary.repsPerSet.joinToString("  ·  "),
                            color = JrColors.Primary,
                            style = numberStyle(MaterialTheme.typography.titleMedium.fontSize),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/** A Summary figure: Teko value (unslanted, it is not a hero) over a native caption. */
@Composable
private fun Stat(value: String, label: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(JrDimens.SpaceXs).semantics(mergeDescendants = true) {},
    ) {
        // About the cap height of the previous system-font figures, so the Done button still peeks in.
        DisplayText(value, JrType.display(34.sp, FontWeight.SemiBold), JrColors.Primary, verticalPadding = 2.dp)
        Text(label, color = JrColors.Secondary, style = MaterialTheme.typography.labelSmall)
    }
}
