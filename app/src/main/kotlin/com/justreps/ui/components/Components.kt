package com.justreps.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import kotlinx.coroutines.flow.Flow

/** Short scale "pop" each time [pulses] emits, used for the rep counter. Disabled in ambient. */
@Composable
fun Pulse(pulses: Flow<Int>, enabled: Boolean, content: @Composable () -> Unit) {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(pulses, enabled) {
        if (!enabled) return@LaunchedEffect
        pulses.collect {
            scale.snapTo(PULSE_SCALE)
            scale.animateTo(1f, tween(durationMillis = 220))
        }
    }
    Box(Modifier.scale(scale.value), contentAlignment = Alignment.Center) { content() }
}

/** Kept small: the hero is fitted to the circle, and the pop must not push it past the edge. */
private const val PULSE_SCALE = 1.05f
