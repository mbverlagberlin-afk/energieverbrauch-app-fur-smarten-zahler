package de.onemultimedia.oneenergie

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Die drei Farben sind auch bei Farbfehlsichtigkeit unterscheidbar und stehen immer neben Symbol und Name. */
data class Palette(
    val bg: Color, val card: Color, val track: Color, val line: Color, val ink: Color, val ink2: Color,
    val strom: Color, val heizung: Color, val wasser: Color, val accent: Color, val onAccent: Color, val error: Color,
    val good: Color, val warn: Color, val bad: Color, val hero: Color,
    /** Nebentext auf [hero]. */
    val soft: Color = Color(0xFFA9C4BD)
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

/** Farben zur Auswahl. Alle sind auf Kontrast und Farbfehlsichtigkeit geprüft, hell und dunkel getrennt. Die Namen stehen in den Einstellungen. */
enum class Colors(val title: String, val light: Palette, val dark: Palette) {
    ORIGINAL("Original", LightPalette, DarkPalette),
    BEERE("Beere",
        LightPalette.copy(strom = Color(0xFFC2399A), heizung = Color(0xFFE08A00), wasser = Color(0xFF3A6FD8), accent = Color(0xFF4A1942), hero = Color(0xFF3B1736), soft = Color(0xFFDDBFD6)),
        DarkPalette.copy(strom = Color(0xFFD256AC), heizung = Color(0xFFC98A1B), wasser = Color(0xFF4F86E8), accent = Color(0xFFF2C4E6), onAccent = Color(0xFF34112E), hero = Color(0xFF3A1D35), soft = Color(0xFFDDBFD6))),
    SONNE("Sonne",
        LightPalette.copy(strom = Color(0xFFE0A100), heizung = Color(0xFFD1432F), wasser = Color(0xFF1F8FA8), accent = Color(0xFF4A2C0A), hero = Color(0xFF43290C), soft = Color(0xFFE0CBAC)),
        DarkPalette.copy(strom = Color(0xFFC08C00), heizung = Color(0xFFD23F4B), wasser = Color(0xFF2A9DB6), accent = Color(0xFFF6D79A), onAccent = Color(0xFF3A2405), hero = Color(0xFF3A2810), soft = Color(0xFFE0CBAC))),
    MEER("Meer",
        LightPalette.copy(strom = Color(0xFF00A5C4), heizung = Color(0xFFE0457B), wasser = Color(0xFF5A4FCF), accent = Color(0xFF14274E), hero = Color(0xFF14274E), soft = Color(0xFFB4C4E4)),
        DarkPalette.copy(strom = Color(0xFF1199B8), heizung = Color(0xFFDE4F82), wasser = Color(0xFF7F74EE), accent = Color(0xFFBFD2FA), onAccent = Color(0xFF0E1D3D), hero = Color(0xFF1B2C50), soft = Color(0xFFB4C4E4)));

    fun palette(dark: Boolean) = if (dark) this.dark else light
}

/** Hell, dunkel oder wie das Handy. */
enum class Mode(val title: String) { HANDY("Wie das Handy"), HELL("Hell"), DUNKEL("Dunkel") }

val LocalPalette = staticCompositionLocalOf { LightPalette }

val Kind.icon get() = when (this) {
    Kind.STROM -> R.drawable.i_bolt; Kind.HEIZUNG -> R.drawable.i_local_fire_department; Kind.WASSER -> R.drawable.i_water_drop
}

@Composable
fun isDark(): Boolean {
    val version by Db.version.collectAsState(); val ctx = LocalContext.current
    return when (remember(version) { Settings(ctx).mode }) { Mode.HANDY -> isSystemInDarkTheme(); Mode.HELL -> false; Mode.DUNKEL -> true }
}

@Composable
fun AppTheme(dark: Boolean = isDark(), content: @Composable () -> Unit) {
    val version by Db.version.collectAsState(); val ctx = LocalContext.current
    val p = remember(version, dark) { Settings(ctx).colors.palette(dark) }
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
