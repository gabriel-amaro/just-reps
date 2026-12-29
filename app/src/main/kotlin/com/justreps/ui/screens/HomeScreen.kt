package com.justreps.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.LocalTextStyle
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.justreps.R
import com.justreps.core.model.CountMode
import com.justreps.core.session.RestTimer
import com.justreps.data.Settings
import com.justreps.ui.components.DisplayText
import com.justreps.ui.components.JrGeometry
import com.justreps.ui.components.StripeMotif
import com.justreps.ui.theme.JrColors
import com.justreps.ui.theme.JrDimens
import com.justreps.ui.theme.JrType
import com.justreps.ui.theme.fixedSp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Only what is needed to start (docs/design/UI_SPEC.md, "Home"): the wordmark, the Rest and Target
 * cards, Mode and Settings, and START. Fixed: it never scrolls, so START is visible the moment the
 * app opens (an EdgeButton attached to a scrolling list stays collapsed until the list is scrolled
 * to its end).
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
    ScreenScaffold {
        HomeLayout(
            modifier = Modifier.fillMaxSize(),
            header = { Wordmark() },
            cards = { Cards(settings, onRest, onReps) },
            actions = { Actions(settings.mode, onToggleMode, onSettings) },
            start = { StartButton(canStart, onStart) },
        )
    }
}

/**
 * Places the wordmark, cards and actions as one block centered between the clock and START, which
 * sits at the bottom edge, all derived from the screen size and the measured slots.
 *
 * - The wordmark is decoration: it is dropped on screens under 210 dp, and whenever the block
 *   would otherwise reach START (large font scale), before any control shrinks.
 * - Each row of pill buttons is as wide as the circle allows at its height: the outer corner arcs
 *   stay [EdgeMargin] inside the screen edge.
 */
@Composable
private fun HomeLayout(
    header: @Composable () -> Unit,
    cards: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    start: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(header, cards, actions, start), modifier = modifier) { (headerM, cardsM, actionsM, startM), constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val size = minOf(w, h).toFloat()
        val oy = (h - size) / 2f
        val small = size < SmallScreen.toPx()
        val gap = JrDimens.SpaceXs.toPx()
        val margin = EdgeMargin.toPx()

        val startP = startM.map { it.measure(Constraints(maxWidth = w, maxHeight = h)) }
        val startTop = h - (startP.maxOfOrNull { it.height } ?: 0)
        val top = oy + size * (if (small) TOP_SMALL else TOP)
        val maxRow = (w - 2 * SidePadding.toPx()).roundToInt().coerceAtLeast(0)
        // Heights first (they do not depend on the width), so the widths can follow the circle.
        val cardsH = cardsM.maxOfOrNull { it.maxIntrinsicHeight(maxRow) } ?: 0
        val actionsH = actionsM.maxOfOrNull { it.maxIntrinsicHeight(maxRow) } ?: 0
        val headerWidth = JrGeometry.circleChord(size - 2 * margin, size / 2f - (top - oy)).toInt()
        val headerP = headerM.map { it.measure(Constraints(maxWidth = max(0, headerWidth))) }
        val headerH = headerP.maxOfOrNull { it.height } ?: 0

        val body = cardsH + gap + actionsH
        val room = startTop - gap - top
        val showHeader = headerH > 0 && !small && body + gap + headerH <= room
        val block = body + if (showHeader) headerH + gap else 0f
        val headerY = top + max(0f, (room - block) / 2f)
        val cardsY = headerY + if (showHeader) headerH + gap else 0f
        val actionsY = cardsY + cardsH + gap

        fun rowWidth(y: Float, height: Int, inset: Float): Int {
            val pill = PillGeometry.maxWidth(size, y - oy + inset, height - 2 * inset, margin)
            return minOf(maxRow, pill.toInt())
        }
        val cardsP = cardsM.map { it.measure(Constraints.fixedWidth(rowWidth(cardsY, cardsH, 0f))) }
        // CompactButton draws a 32 dp pill inside a 48 dp tap target (8 dp above and below).
        val actionsP = actionsM.map { it.measure(Constraints.fixedWidth(rowWidth(actionsY, actionsH, CompactTapPadding.toPx()))) }

        layout(w, h) {
            if (showHeader) headerP.forEach { it.place((w - it.width) / 2, headerY.roundToInt()) }
            cardsP.forEach { it.place((w - it.width) / 2, cardsY.roundToInt()) }
            actionsP.forEach { it.place((w - it.width) / 2, actionsY.roundToInt()) }
            startP.forEach { it.place((w - it.width) / 2, startTop) }
        }
    }
}

/** Width of a row of pill-shaped (fully rounded) buttons that fits a round screen. */
internal object PillGeometry {
    /**
     * Widest row of pills [height] tall whose top is [top] (from the top of a round screen of
     * side [size]) and whose outer corner arcs stay [margin] inside the edge.
     */
    fun maxWidth(size: Float, top: Float, height: Float, margin: Float): Float {
        val r = size / 2f
        val rr = height / 2f
        val inner = r - margin - rr
        if (inner <= 0f) return 0f
        // The corner circles' centers sit on the pill's middle line.
        val dy = abs(top + rr - r)
        if (dy >= inner) return 0f
        return 2f * (rr + sqrt(inner * inner - dy * dy))
    }
}

/** "JUST REPS" in slanted Teko with the stripe motif to its left. Sized in dp: it is decoration. */
@Composable
private fun Wordmark() {
    val name = stringResource(R.string.app_name)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag("wordmark").clearAndSetSemantics {
            text = AnnotatedString(name)
            heading()
        },
    ) {
        StripeMotif(JrColors.Active, barWidth = 6.dp, barHeight = WordmarkCap, gap = 2.dp)
        Spacer(Modifier.width(JrDimens.SpaceS))
        DisplayText(name.uppercase(), JrType.display(fixedSp(WordmarkCap / CAP_EM), FontWeight.Bold, slanted = true), JrColors.Primary)
    }
}

/** Rest and Target side by side: Teko value over a small native label. */
@Composable
private fun Cards(settings: Settings, onRest: () -> Unit, onReps: () -> Unit) {
    val target = Settings.clampTarget(settings.targetReps)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(JrDimens.SpaceXs)) {
        HomeCard(
            value = RestTimer.format(settings.restSeconds * 1000L),
            label = stringResource(R.string.rest),
            onClick = onRest,
            modifier = Modifier.weight(1f).testTag("rest"),
        )
        HomeCard(
            value = if (target == Settings.TARGET_OFF) stringResource(R.string.target_off) else target.toString(),
            label = stringResource(R.string.target),
            onClick = onReps,
            modifier = Modifier.weight(1f).testTag("reps"),
        )
    }
}

/** A native tonal button: the value in Teko (dp-sized, so it never grows into START), the label uppercase. */
@Composable
private fun HomeCard(value: String, label: String, onClick: () -> Unit, modifier: Modifier) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        // Less side padding than the default 14 dp, so TARGET fits at large font scales.
        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 6.dp),
        label = { DisplayText(value, JrType.display(fixedSp(CardValueCap / CAP_EM), FontWeight.SemiBold), JrColors.Primary, verticalPadding = 1.dp) },
        secondaryLabel = { CardLabel(label) },
    )
}

/**
 * The card's small uppercase label in the native type, following the font scale. On the smallest
 * screens at a large font scale "TARGET" can be a little wider than the card: then it shrinks just
 * enough to fit (at most to [MIN_LABEL_SCALE]) instead of being cut to "TARG…".
 */
@Composable
private fun CardLabel(label: String) {
    val style = LocalTextStyle.current
    var scale by remember(label, style) { mutableFloatStateOf(1f) }
    Text(
        label.uppercase(),
        style = style.copy(fontSize = style.fontSize * scale),
        maxLines = 1,
        softWrap = false,
        onTextLayout = { if ((it.hasVisualOverflow || it.isLineEllipsized(0)) && scale > MIN_LABEL_SCALE) scale = maxOf(MIN_LABEL_SCALE, scale * 0.95f) },
        // Read as a word, not spelled out.
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(label) },
    )
}

/** Mode (filled green, tap to switch) and Settings (outlined), compact, in one row. */
@Composable
private fun Actions(mode: CountMode, onToggleMode: () -> Unit, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(JrDimens.SpaceXs)) {
        CompactButton(
            onClick = onToggleMode,
            modifier = Modifier.weight(1f).testTag("mode"),
            label = { CenteredLabel(stringResource(if (mode == CountMode.MOTION) R.string.mode_motion else R.string.mode_tap)) },
            contentPadding = CompactPadding,
            colors = ButtonDefaults.buttonColors(containerColor = JrColors.Active, contentColor = Color.Black),
        )
        CompactButton(
            onClick = onSettings,
            modifier = Modifier.weight(1f).testTag("settings"),
            label = { CenteredLabel(stringResource(R.string.settings)) },
            contentPadding = CompactPadding,
            colors = ButtonDefaults.outlinedButtonColors(),
            border = ButtonDefaults.outlinedButtonBorder(enabled = true),
        )
    }
}

@Composable
private fun CenteredLabel(text: String) {
    Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1)
}

/**
 * The native EdgeButton in green with black content: the stripe motif and "START" in slanted Teko.
 * Accessible text is the plain "Start" string. Without an accelerometer the button is disabled
 * (native disabled colours) and says why in the native type instead.
 */
@Composable
private fun StartButton(enabled: Boolean, onStart: () -> Unit) {
    val start = stringResource(R.string.start)
    // START scales with the screen so it clears the button's curved sides on small screens too.
    val window = LocalWindowInfo.current.containerSize
    val screen = with(LocalDensity.current) { minOf(window.width, window.height).toDp() }
    val cap = (screen * START_CAP_OF_SCREEN).coerceIn(StartCapMin, StartCapMax)
    EdgeButton(
        onClick = onStart,
        enabled = enabled,
        buttonSize = EdgeButtonSize.Small,
        modifier = Modifier.testTag("start"),
        colors = ButtonDefaults.buttonColors(containerColor = JrColors.Active, contentColor = Color.Black),
    ) {
        if (!enabled) {
            Text(stringResource(R.string.no_sensor), textAlign = TextAlign.Center, maxLines = 2, style = MaterialTheme.typography.labelMedium)
            return@EdgeButton
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(start) },
        ) {
            StripeMotif(Color.Black, barWidth = cap * 0.4f, barHeight = cap, gap = 2.dp)
            Spacer(Modifier.width(JrDimens.SpaceS))
            DisplayText(start.uppercase(), JrType.display(fixedSp(cap / CAP_EM), FontWeight.Bold, slanted = true), Color.Black)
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

/** A card label shrinks at most to this share of its font size before it is cut. */
private const val MIN_LABEL_SCALE = 0.85f

/** Teko Bold cap height in em (font size = cap / CAP_EM). */
private val CAP_EM = JrType.capHeightEm(FontWeight.Bold)

/** Cap heights (dp, independent of font scale) of the wordmark, START and the card values. */
private val WordmarkCap = 15.dp
private val StartCapMax = 15.dp
private val StartCapMin = 12.dp
private const val START_CAP_OF_SCREEN = 0.066f
private val CardValueCap = 17.dp

/** Below this the wordmark is dropped to leave room for the controls (e.g. 192 dp screens). */
private val SmallScreen = 210.dp

/** Top of the block, as a fraction of the screen: just under the system clock. */
private const val TOP = 0.115f
private const val TOP_SMALL = 0.14f

/** Least space between a row and the screen's side (the circle usually narrows rows further). */
private val SidePadding = 8.dp

/** Space between the wordmark or a button's corner and the edge of the circle. */
private val EdgeMargin = 3.dp

/** CompactButton's tap target padding above and below its 32 dp pill. */
private val CompactTapPadding = 8.dp

/** Less side padding than the default 12 dp, so "Settings" fits at large font scales. */
private val CompactPadding = PaddingValues(horizontal = 6.dp)
