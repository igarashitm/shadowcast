package io.github.igarashitm.shadowcast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Brand colors, matching the launcher icon (res/values/colors.xml). */
object Brand {
    val Midnight = Color(0xFF14202E)
    val Coral = Color(0xFFF07E5A)
}

// Light: midnight for primary actions, coral for the word being spoken.
private val LightColors = lightColorScheme(
    primary = Brand.Midnight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCF),
    onPrimaryContainer = Color(0xFF3B0A00),
    secondary = Color(0xFF8F3D22),
    onSecondary = Color.White,
    tertiary = Brand.Coral,
    onTertiary = Brand.Midnight,
    tertiaryContainer = Color(0xFFDCE6F2),
    onTertiaryContainer = Brand.Midnight,
    background = Color(0xFFFBF8F6),
    onBackground = Color(0xFF1B1B1F),
    surface = Color(0xFFFBF8F6),
    onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFFEDE6E2),
    onSurfaceVariant = Color(0xFF4F4541),
)

// Dark: midnight surfaces with coral accents.
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB59E),
    onPrimary = Color(0xFF5D1900),
    primaryContainer = Color(0xFF8F3D22),
    onPrimaryContainer = Color(0xFFFFDBCF),
    secondary = Brand.Coral,
    onSecondary = Brand.Midnight,
    tertiary = Color(0xFFB9C8DA),
    onTertiary = Brand.Midnight,
    tertiaryContainer = Color(0xFF2C3E52),
    onTertiaryContainer = Color(0xFFDCE6F2),
    background = Color(0xFF0E1621),
    onBackground = Color(0xFFE3E2E6),
    surface = Color(0xFF0E1621),
    onSurface = Color(0xFFE3E2E6),
    surfaceVariant = Brand.Midnight,
    onSurfaceVariant = Color(0xFFC3C7CE),
)

@Composable
fun ShadowcastTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
