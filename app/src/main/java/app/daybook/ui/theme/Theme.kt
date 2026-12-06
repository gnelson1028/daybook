package app.daybook.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.daybook.data.prefs.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFFB85C38),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBCC),
    onPrimaryContainer = Color(0xFF3A1606),
    secondary = Color(0xFF6E7B4F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5EDCB),
    onSecondaryContainer = Color(0xFF1F2610),
    tertiary = Color(0xFFB7862B),
    tertiaryContainer = Color(0xFFFFE6B5),
    onTertiaryContainer = Color(0xFF3A2800),
    background = Color(0xFFFBF6EF),
    onBackground = Color(0xFF2B2119),
    surface = Color(0xFFFBF6EF),
    onSurface = Color(0xFF2B2119),
    surfaceVariant = Color(0xFFF1E6DA),
    onSurfaceVariant = Color(0xFF6B5D51),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFBF6),
    surfaceContainer = Color(0xFFF7EFE6),
    surfaceContainerHigh = Color(0xFFF2E8DD),
    surfaceContainerHighest = Color(0xFFECE1D5),
    outline = Color(0xFFB5A596),
    outlineVariant = Color(0xFFE4D7CA),
    error = Color(0xFFC0392B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF2A27E),
    onPrimary = Color(0xFF4F1E09),
    primaryContainer = Color(0xFF6E3218),
    onPrimaryContainer = Color(0xFFFFDBCC),
    secondary = Color(0xFFC3CFA0),
    onSecondary = Color(0xFF2E3618),
    secondaryContainer = Color(0xFF444E2B),
    onSecondaryContainer = Color(0xFFE1E9C5),
    tertiary = Color(0xFFE8C07A),
    tertiaryContainer = Color(0xFF5A4110),
    onTertiaryContainer = Color(0xFFFFE6B5),
    background = Color(0xFF1C1814),
    onBackground = Color(0xFFF1E7DD),
    surface = Color(0xFF1C1814),
    onSurface = Color(0xFFF1E7DD),
    surfaceVariant = Color(0xFF3A322B),
    onSurfaceVariant = Color(0xFFD2C4B6),
    surfaceContainerLowest = Color(0xFF16130F),
    surfaceContainerLow = Color(0xFF221D18),
    surfaceContainer = Color(0xFF26211C),
    surfaceContainerHigh = Color(0xFF302A24),
    surfaceContainerHighest = Color(0xFF3B342D),
    outline = Color(0xFF8C7E72),
    outlineVariant = Color(0xFF4A4138),
    error = Color(0xFFFF8A7A),
)

private val base = Typography()
private val Type = base.copy(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Light),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

/** Colours for list tags, picked by TaskList.color. */
val ListColors = listOf(
    Color(0xFFB85C38), Color(0xFF6E7B4F), Color(0xFF4F7CA8), Color(0xFFB7862B),
    Color(0xFF8E5BA8), Color(0xFF3F8F86), Color(0xFFC04F6B), Color(0xFF7A6A5A),
    Color(0xFFD9822B), Color(0xFF2E7D5B), Color(0xFF5B6FD6), Color(0xFFB0476E),
)

fun listColor(i: Int) = ListColors[Math.floorMod(i, ListColors.size)]

val Overdue = Color(0xFFD64535)

/** Colour themes offered in Settings → Theme. WARM is the hand-tuned default. */
enum class Palette(val label: String, val primary: Color, val secondary: Color, val tertiary: Color) {
    WARM("Warm", Color(0xFFB85C38), Color(0xFF6E7B4F), Color(0xFFB7862B)),
    SAGE("Sage", Color(0xFF4E7D5B), Color(0xFF7A6A4F), Color(0xFF3F7F86)),
    OCEAN("Ocean", Color(0xFF2F6FA3), Color(0xFF4F7C8A), Color(0xFFC0812F)),
    LAVENDER("Lavender", Color(0xFF7459A8), Color(0xFF8A6F8F), Color(0xFF4F7CA8)),
    ROSE("Rose", Color(0xFFB5476B), Color(0xFF8A6A6F), Color(0xFFC28A3A)),
    SUNNY("Sunny", Color(0xFFB9800F), Color(0xFF6E7B4F), Color(0xFFB85C38)),
    GRAPHITE("Graphite", Color(0xFF4A5260), Color(0xFF6B7280), Color(0xFFB85C38)),
    DEVICE("Device", Color(0xFF6750A4), Color(0xFF625B71), Color(0xFF7D5260));

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: WARM
    }
}

private val White = Color.White
private val Black = Color.Black
private val Gray = Color(0xFF8A8A8A)

private fun generated(p: Palette, dark: Boolean): ColorScheme {
    val pr = p.primary; val se = p.secondary; val te = p.tertiary
    return if (!dark) lightColorScheme(
        primary = pr, onPrimary = White,
        primaryContainer = lerp(pr, White, 0.78f), onPrimaryContainer = lerp(pr, Black, 0.65f),
        secondary = se, onSecondary = White,
        secondaryContainer = lerp(se, White, 0.80f), onSecondaryContainer = lerp(se, Black, 0.65f),
        tertiary = te, onTertiary = White,
        tertiaryContainer = lerp(te, White, 0.78f), onTertiaryContainer = lerp(te, Black, 0.65f),
        background = lerp(pr, White, 0.965f), onBackground = lerp(pr, Black, 0.86f),
        surface = lerp(pr, White, 0.965f), onSurface = lerp(pr, Black, 0.86f),
        surfaceVariant = lerp(pr, White, 0.88f), onSurfaceVariant = lerp(pr, Black, 0.58f),
        surfaceContainerLowest = White,
        surfaceContainerLow = lerp(pr, White, 0.975f),
        surfaceContainer = lerp(pr, White, 0.94f),
        surfaceContainerHigh = lerp(pr, White, 0.92f),
        surfaceContainerHighest = lerp(pr, White, 0.90f),
        outline = lerp(pr, Gray, 0.65f), outlineVariant = lerp(pr, White, 0.84f),
        error = Color(0xFFC0392B),
    ) else darkColorScheme(
        primary = lerp(pr, White, 0.45f), onPrimary = lerp(pr, Black, 0.70f),
        primaryContainer = lerp(pr, Black, 0.45f), onPrimaryContainer = lerp(pr, White, 0.82f),
        secondary = lerp(se, White, 0.45f), onSecondary = lerp(se, Black, 0.70f),
        secondaryContainer = lerp(se, Black, 0.50f), onSecondaryContainer = lerp(se, White, 0.82f),
        tertiary = lerp(te, White, 0.45f), onTertiary = lerp(te, Black, 0.70f),
        tertiaryContainer = lerp(te, Black, 0.50f), onTertiaryContainer = lerp(te, White, 0.82f),
        background = lerp(pr, Black, 0.90f), onBackground = lerp(pr, White, 0.90f),
        surface = lerp(pr, Black, 0.90f), onSurface = lerp(pr, White, 0.90f),
        surfaceVariant = lerp(pr, Black, 0.74f), onSurfaceVariant = lerp(pr, White, 0.72f),
        surfaceContainerLowest = lerp(pr, Black, 0.93f),
        surfaceContainerLow = lerp(pr, Black, 0.88f),
        surfaceContainer = lerp(pr, Black, 0.86f),
        surfaceContainerHigh = lerp(pr, Black, 0.82f),
        surfaceContainerHighest = lerp(pr, Black, 0.78f),
        outline = lerp(pr, Gray, 0.55f), outlineVariant = lerp(pr, Black, 0.66f),
        error = Color(0xFFFF8A7A),
    )
}

@Composable
fun DaybookTheme(mode: ThemeMode?, palette: Palette = Palette.WARM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme = when {
        palette == Palette.WARM -> if (dark) Dark else Light
        palette == Palette.DEVICE && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> generated(palette, dark)
    }
    MaterialTheme(colorScheme = scheme, typography = Type, content = content)
}

