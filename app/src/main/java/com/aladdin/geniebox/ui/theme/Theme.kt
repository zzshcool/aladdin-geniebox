package com.aladdin.geniebox.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = ConsoleAccentDark,
    onPrimary = ConsoleOnAccentDark,
    primaryContainer = Color(0xFF1A3836),
    onPrimaryContainer = Color(0xFFD2F4F0),
    secondary = Color(0xFFB3B9C4),
    onSecondary = ConsoleCharcoal,
    tertiary = Color(0xFF34B877),
    onTertiary = ConsoleCharcoal,
    error = Color(0xFFEF5A5A),
    onError = Color.White,
    background = ConsoleCharcoal,
    onBackground = ConsoleTextDark,
    surface = ConsoleSurfaceDark,
    onSurface = ConsoleTextDark,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = ConsoleRailDark,
    surfaceContainerLow = ConsoleRailDark,
    surfaceContainer = ConsoleSurfaceDark,
    surfaceContainerHigh = Color(0xFF282B31),
    surfaceContainerHighest = ConsoleSurfaceVariantDark,
    surfaceVariant = ConsoleSurfaceVariantDark,
    onSurfaceVariant = ConsoleTextMutedDark,
    outline = ConsoleOutlineDark,
    secondaryContainer = Color(0xFF2D3139),
    onSecondaryContainer = ConsoleTextDark
)

private val LightColorScheme = lightColorScheme(
    primary = ConsoleAccentLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2ECE9),
    onPrimaryContainer = Color(0xFF0A332E),
    secondary = Color(0xFF555C69),
    onSecondary = Color.White,
    tertiary = Color(0xFF1B6E46),
    onTertiary = Color.White,
    error = Color(0xFFC62828),
    onError = Color.White,
    background = ConsolePaper,
    onBackground = ConsoleTextLight,
    surface = ConsoleSurfaceLight,
    onSurface = ConsoleTextLight,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = ConsoleSurfaceLight,
    surfaceContainerLow = ConsoleRailLight,
    surfaceContainer = ConsoleSurfaceLight,
    surfaceContainerHigh = ConsoleSurfaceLight,
    surfaceContainerHighest = ConsoleSurfaceVariantLight,
    surfaceVariant = ConsoleSurfaceVariantLight,
    onSurfaceVariant = ConsoleTextMutedLight,
    outline = ConsoleOutlineLight,
    secondaryContainer = Color(0xFFE1E5EC),
    onSecondaryContainer = ConsoleTextLight
)

@Composable
fun AladdinGenieBoxTheme(themeMode: Int = 0, content: @Composable () -> Unit) {
    val darkTheme = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(20.dp)
        ),
        content = content
    )
}
