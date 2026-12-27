package de.onemultimedia.oneenergie

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Die drei Farben sind auch bei Farbfehlsichtigkeit unterscheidbar und stehen immer neben Symbol und Name. */
class Palette(
    val bg: Color, val card: Color, val track: Color, val line: Color, val ink: Color, val ink2: Color,
    val strom: Color, val heizung: Color, val wasser: Color, val accent: Color, val onAccent: Color, val error: Color,
    val good: Color, val warn: Color, val bad: Color, val hero: Color
) {
    fun of(l: Level) = when (l) { Level.GUT -> good; Level.MITTEL -> warn; Level.SCHLECHT -> bad }
    fun of(k: Kind) = when (k) { Kind.STROM -> strom; Kind.HEIZUNG -> heizung; Kind.WASSER -> wasser }
}

val LightPalette = Palette(
    Color(0xFFF3F5F4), Color(0xFFFFFFFF), Color(0xFFE4EAE8), Color(0xFFDDE3E1), Color(0xFF14201D), Color(0xFF566561),
    Color(0xFF00B894), Color(0xFFF47230), Color(0xFF257DE0), Color(0xFF12302B), Color(0xFFFFFFFF), Color(0xFFB3261E),
    Color(0xFF1FA35B), Color(0xFFF2B01E), Color(0xFFD13A2F), Color(0xFF12302B)
)
val DarkPalette = Palette(
    Color(0xFF0F1413), Color(0xFF191F1E), Color(0xFF2B3331), Color(0xFF303937), Color(0xFFEDF2F0), Color(0xFFA0ADA9),
    Color(0xFF00A888), Color(0xFFE76624), Color(0xFF338CED), Color(0xFFBFE8DD), Color(0xFF0B2620), Color(0xFFFF9B93),
    Color(0xFF35B36E), Color(0xFFF0B93A), Color(0xFFE5594E), Color(0xFF17332D)
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

val Kind.icon get() = when (this) {
    Kind.STROM -> R.drawable.i_bolt; Kind.HEIZUNG -> R.drawable.i_local_fire_department; Kind.WASSER -> R.drawable.i_water_drop
}

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) DarkPalette else LightPalette
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        base.copy(
            primary = p.accent, onPrimary = p.onAccent, secondaryContainer = p.track, onSecondaryContainer = p.ink,
            background = p.bg, onBackground = p.ink, surface = p.bg, onSurface = p.ink, onSurfaceVariant = p.ink2,
            surfaceContainer = p.card, surfaceContainerHigh = p.card, surfaceContainerHighest = p.track, surfaceContainerLow = p.card,
            outline = p.ink2, outlineVariant = p.line, error = p.error
        ),
        // Ziffern gleicher Breite, damit Zahlen beim Aktualisieren nicht wackeln
        typography = Typography().let { t -> t.copy(bodyLarge = t.bodyLarge.copy(letterSpacing = 0.sp, fontFeatureSettings = "tnum"), labelLarge = t.labelLarge.copy(letterSpacing = 0.sp)) }
    ) {
        // Zeilenhöhe passend zur Schriftgröße, sonst stehen kleine Texte zu weit auseinander
        CompositionLocalProvider(LocalPalette provides p, LocalTextStyle provides LocalTextStyle.current.copy(lineHeight = 1.35.em), content = content)
    }
}
