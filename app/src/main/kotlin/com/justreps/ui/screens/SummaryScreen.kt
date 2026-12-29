package com.justreps.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.justreps.R
import com.justreps.core.session.SessionState
import com.justreps.core.session.WorkoutSummary
import com.justreps.ui.components.DisplayText
import com.justreps.ui.components.JrGeometry
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrDimens
import com.justreps.ui.theme.JrType
import com.justreps.ui.theme.fixedSp
import com.justreps.ui.theme.numberStyle

/**
 * Four facts, no dashboard. Compact enough to fit without scrolling on 192–227 dp screens for a
 * usual workout, so the native Done EdgeButton is fully expanded from the start (attached to a
 * scrolling list, it stays collapsed until the list reaches its end). A long workout whose reps per
 * set wrap onto more lines still scrolls, and Done expands at the end of the list.
 */
@Composable
fun SummaryScreen(state: SessionState, onDone: () -> Unit) {
    val summary = remember(state) { WorkoutSummary.from(state, SystemClock.elapsedRealtimeNanos()) }
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(
                onClick = onDone,
                buttonSize = EdgeButtonSize.Small,
                modifier = Modifier.testTag("summary-done"),
                colors = ButtonDefaults.buttonColors(containerColor = JrColors.Active, contentColor = Color.Black),
            ) { Text(stringResource(R.string.done)) }
        },
    ) { contentPadding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Figures scale with the screen and their row is kept to the chord of the circle at
            // its top edge, so the corners stay inside the display.
            val size = minOf(maxWidth, maxHeight)
            val topGap = size * TOP_GAP_OF_SCREEN
            val rowTop = contentPadding.calculateTopPadding() + topGap
            val rowWidth = JrGeometry.circleChord((size - FigureEdgeMargin * 2).value, (size / 2 - rowTop).value).dp
            val figures = listOf(
                summary.totalSets.toString() to stringResource(R.string.sets),
                summary.totalReps.toString() to stringResource(R.string.reps),
                WorkoutSummary.formatDuration(summary.durationMs) to stringResource(R.string.duration),
            )
            val figureSize = fitFigureSize(figures, maxSize = size * FIGURE_OF_SCREEN, rowWidth = rowWidth)
            TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.testTag("summary")) {
                item {
                    // Sets, Reps and Duration on one line. If they still do not fit at the smallest
                    // figure size, Duration wraps to a second line instead of running past the edge.
                    Box(Modifier.fillMaxWidth().padding(top = topGap), contentAlignment = Alignment.Center) {
                        FlowRow(
                            Modifier.widthIn(max = rowWidth).testTag("summary-figures"),
                            horizontalArrangement = Arrangement.spacedBy(JrDimens.SpaceS, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(JrDimens.SpaceXs),
                        ) {
                            figures.forEach { (value, label) -> Stat(value, label, figureSize) }
                        }
                    }
                }
                if (summary.repsPerSet.isNotEmpty()) {
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(top = JrDimens.SpaceXs).semantics(mergeDescendants = true) {},
                        ) {
                            Text(stringResource(R.string.reps_per_set), color = JrColors.Secondary, style = MaterialTheme.typography.labelSmall)
                            Text(
                                summary.repsPerSet.joinToString("  ·  "),
                                color = JrColors.Primary,
                                style = numberStyle(MaterialTheme.typography.titleSmall.fontSize),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The largest figure size, from [maxSize] down to [MIN_FIGURE_SCALE] of it, at which the three
 * figures with their captions fit [rowWidth] on one line (an hour-long duration, "1:25:00", is
 * wider than "25:00"). Measured with the same styles as [Stat].
 */
@Composable
private fun fitFigureSize(figures: List<Pair<String, String>>, maxSize: Dp, rowWidth: Dp): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val caption = MaterialTheme.typography.labelSmall
    return remember(figures, maxSize, rowWidth, density, caption) {
        fun width(text: String, style: TextStyle) =
            measurer.measure(text, style, maxLines = 1, softWrap = false, density = density).size.width
        val captions = figures.map { width(it.second, caption) }
        val gaps = with(density) { (JrDimens.SpaceS * (figures.size - 1)).toPx() }
        val available = with(density) { rowWidth.toPx() }
        val steps = 10
        (0..steps).map { maxSize * (1f - (1f - MIN_FIGURE_SCALE) * it / steps) }.firstOrNull { s ->
            val style = JrType.display((s.value / density.fontScale).sp, FontWeight.SemiBold)
            figures.indices.sumOf { maxOf(width(figures[it].first, style), captions[it]) } + gaps <= available
        } ?: (maxSize * MIN_FIGURE_SCALE)
    }
}

/** A Summary figure: Teko value (unslanted, it is not a hero) over a native caption. */
@Composable
private fun Stat(value: String, label: String, size: Dp) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.testTag("summary-stat").semantics(mergeDescendants = true) {},
    ) {
        // Sized in dp: the figures must not grow past the edge at large font scales.
        DisplayText(value, JrType.display(fixedSp(size), FontWeight.SemiBold), JrColors.Primary, verticalPadding = 2.dp)
        Text(label, color = JrColors.Secondary, style = MaterialTheme.typography.labelSmall)
    }
}

/** Teko size of the figures as a share of the screen (26 dp at 227 dp, cap height about 17 dp). */
private const val FIGURE_OF_SCREEN = 0.115f

/** The figures shrink at most to this share of their size before Duration wraps. */
private const val MIN_FIGURE_SCALE = 0.75f

/** Space above the figures, below the scaffold's own top padding, as a share of the screen. */
private const val TOP_GAP_OF_SCREEN = 0.05f

/** Space kept between the figures and the edge of the circle. */
private val FigureEdgeMargin = 3.dp
