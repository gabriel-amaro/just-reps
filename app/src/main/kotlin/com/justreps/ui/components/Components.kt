package com.justreps.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.wear.compose.material3.Text
import com.justreps.ui.theme.numberStyle
import kotlinx.coroutines.flow.Flow

/**
 * A number sized from the available space, so it fills round screens of any size.
 * [heightFraction] is the share of the parent height the glyphs may use.
 */
@Composable
fun HeroNumber(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    heightFraction: Float = 0.42f,
    maxWidth: Dp? = null,
    weight: FontWeight = FontWeight.SemiBold,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val byHeight = this.maxHeight * heightFraction
        // Tabular digits are about 0.6 em wide; keep long numbers inside the circle.
        val widthLimit = (maxWidth ?: this.maxWidth * 0.78f) / (0.62f * text.length.coerceAtLeast(1))
        val size = with(density) { minOf(byHeight, widthLimit).toSp() }
        Text(
            text = text,
            color = color,
            style = numberStyle(size, weight),
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Short scale "pop" each time [pulses] emits, used for the rep counter. Disabled in ambient. */
@Composable
fun Pulse(pulses: Flow<Int>, enabled: Boolean, content: @Composable () -> Unit) {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(pulses, enabled) {
        if (!enabled) return@LaunchedEffect
        pulses.collect {
            scale.snapTo(1.08f)
            scale.animateTo(1f, tween(durationMillis = 220))
        }
    }
    Box(Modifier.scale(scale.value), contentAlignment = Alignment.Center) { content() }
}
