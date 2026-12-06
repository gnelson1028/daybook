package app.daybook.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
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
)

fun listColor(i: Int) = ListColors[Math.floorMod(i, ListColors.size)]

val Overdue = Color(0xFFD64535)

@Composable
fun DaybookTheme(mode: ThemeMode?, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
}

