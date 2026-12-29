package com.justreps.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import com.justreps.R
import com.justreps.core.session.SetPhase

/**
 * Colour tokens (docs/design/UI_SPEC.md, "Tokens"). One accent per workout state, on pure black
 * (AMOLED: black pixels are off).
 */
object JrColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF191919)
    val Track = Color(0xFF303030)
    val Primary = Color(0xFFF5F5F5)
    val Secondary = Color(0xFFA7A7A7)
    val Active = Color(0xFF3DE07A)
    val Rest = Color(0xFF3D9BFF)
    val Ready = Color(0xFFFFB340)
    val Paused = Color(0xFF9CA3AF)
    val Ambient = Color(0xFFB8B8B8)
    val Danger = Color(0xFFFF6B6B)

    /** Band alphas: the filled part, the unfilled part, and a band with no progress to show. */
    const val BAND_FILLED_ALPHA = 0.42f
    const val BAND_UNFILLED_ALPHA = 0.13f
    const val BAND_STATIC_ALPHA = 0.24f

    fun accentFor(phase: SetPhase?): Color = when (phase) {
        SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> Active
        SetPhase.REST -> Rest
        SetPhase.READY, SetPhase.REST_COMPLETE -> Ready
        SetPhase.PAUSED -> Paused
        else -> Primary
    }
}

/** Spacing and size tokens. */
object JrDimens {
    val SpaceXs = 4.dp
    val SpaceS = 8.dp
    val SpaceM = 12.dp
    val SpaceL = 16.dp
    val MinTouchTarget = 48.dp

    /** Forward slant of band, motif and banner edges, in degrees from vertical (top leans right). */
    const val STRIPE_ANGLE_DEGREES = 20f
}

/**
 * Teko (SIL OFL 1.1, bundled in res/font, licence in assets/licenses/teko-OFL.txt), a variable
 * font with a single weight axis 300..700. Its default instance is the Light (300) one, so every
 * weight sets the axis explicitly.
 */
val TekoFamily = FontFamily(
    tekoFont(FontWeight.Light),
    tekoFont(FontWeight.Normal),
    tekoFont(FontWeight.Medium),
    tekoFont(FontWeight.SemiBold),
    tekoFont(FontWeight.Bold),
)

private fun tekoFont(weight: FontWeight) = Font(
    R.font.teko_variable,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

/**
 * Display typography. Teko is used only for hero numbers, one-word state labels, the wordmark and
 * START, Home card values and Summary figures; everything else stays on the Wear Material 3 type.
 */
object JrType {
    /** Forward slant for display text: negative skewX leans the tops of the glyphs to the right. */
    const val SLANT_SKEW_X = -0.15f

    /** Height of Teko's digits and capitals above the baseline, in em (from the font's glyph bounds). */
    fun capHeightEm(weight: FontWeight): Float {
        // Measured from Teko[wght].ttf: 0.622 em at wght 300, 0.642 em at wght 700, close to linear.
        val t = ((weight.weight - 300) / 400f).coerceIn(0f, 1f)
        return 0.622f + 0.020f * t
    }

    /** A Teko display style. [slanted] applies the forward slant. */
    fun display(size: TextUnit, weight: FontWeight = FontWeight.Bold, slanted: Boolean = false) = TextStyle(
        fontFamily = TekoFamily,
        fontWeight = weight,
        fontSize = size,
        textGeometricTransform = if (slanted) TextGeometricTransform(skewX = SLANT_SKEW_X) else null,
    )

    /** Short uppercase state label (MOTION, TAP, REST, READY, PAUSED). Follows the font scale. */
    val label = TextStyle(
        fontFamily = TekoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = 0.1.em,
    )
}

/**
 * [size] as a font size the system font scale does not change, for text that belongs to a fixed
 * layout (the Home wordmark, START and card values). Supporting text keeps following the scale.
 */
@Composable
@ReadOnlyComposable
fun fixedSp(size: Dp): TextUnit = (size.value / LocalDensity.current.fontScale).sp

/** Numbers never jump around as digits change (system font, which honours tnum). */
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
            // Selected radio button container: the active green at the static band alpha, over black.
            primaryContainer = JrColors.Active.copy(alpha = JrColors.BAND_STATIC_ALPHA).compositeOver(JrColors.Background),
            onPrimaryContainer = JrColors.Active,
            secondary = JrColors.Rest,
            onSecondary = Color.Black,
            background = JrColors.Background,
            onBackground = JrColors.Primary,
            onSurface = JrColors.Primary,
            onSurfaceVariant = JrColors.Secondary,
            surfaceContainer = JrColors.Surface,
            surfaceContainerLow = Color(0xFF121212),
            surfaceContainerHigh = Color(0xFF262626),
            error = JrColors.Danger,
            // M3 draws interactive boundaries with `outline`: outlined button borders, unselected
            // radio rings, unchecked switch thumbs and track borders. The #303030 track token is
            // only ~1.6:1 on black (1.3:1 on the surface), too faint for a control's edge, so
            // `outline` uses the secondary text grey (8.7:1 on black). The track token goes to
            // `outlineVariant` (decorative; used here only by disabled slider parts).
            outline = JrColors.Secondary,
            outlineVariant = JrColors.Track,
        ),
        content = content,
    )
}
