package com.justreps.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import com.justreps.core.session.SetPhase

/** One accent per state, on pure black (AMOLED: black pixels are off). */
object JrColors {
    val Active = Color(0xFF3DE07A)
    val Rest = Color(0xFF3D9BFF)
    val Ready = Color(0xFFFFB340)
    val Paused = Color(0xFF9AA0A6)
    val Danger = Color(0xFFFF6B6B)
    val Primary = Color.White
    val Secondary = Color(0xFFB4B4B4)
    val Track = Color(0xFF242424)
    val Surface = Color(0xFF1B1B1B)

    fun accentFor(phase: SetPhase?): Color = when (phase) {
        SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> Active
        SetPhase.REST -> Rest
        SetPhase.REST_COMPLETE -> Ready
        SetPhase.PAUSED -> Paused
        else -> Primary
    }
}

/** Numbers never jump around as digits change. */
fun numberStyle(size: TextUnit, weight: FontWeight = FontWeight.SemiBold) = TextStyle(
    fontSize = size,
    fontWeight = weight,
    fontFeatureSettings = "tnum",
    letterSpacing = TextUnit.Unspecified,
)

@Composable
fun JustRepsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColorScheme(
            primary = JrColors.Active,
            onPrimary = Color.Black,
            primaryContainer = Color(0xFF173822),
            onPrimaryContainer = JrColors.Active,
            secondary = JrColors.Rest,
            onSecondary = Color.Black,
            background = Color.Black,
            onBackground = Color.White,
            onSurface = Color.White,
            onSurfaceVariant = JrColors.Secondary,
            surfaceContainer = JrColors.Surface,
            surfaceContainerLow = Color(0xFF121212),
            surfaceContainerHigh = Color(0xFF262626),
            error = JrColors.Danger,
        ),
        content = content,
    )
}
