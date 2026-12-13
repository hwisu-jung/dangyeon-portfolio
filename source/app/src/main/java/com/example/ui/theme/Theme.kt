package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColorScheme = lightColorScheme(
    primary = AppleBlue,
    onPrimary = White,
    primaryContainer = AppleTeal.copy(alpha = 0.2f),
    onPrimaryContainer = AppleBlue,
    secondary = Slate500,
    onSecondary = White,
    secondaryContainer = Slate100,
    onSecondaryContainer = Slate800,
    tertiary = ApplePurple,
    onTertiary = White,
    tertiaryContainer = ApplePurple.copy(alpha = 0.2f),
    onTertiaryContainer = ApplePurple,
    background = BackgroundColor,
    onBackground = Slate900,
    surface = White,
    onSurface = Slate900,
    surfaceVariant = White,
    onSurfaceVariant = Slate500,
    outline = Slate200
)

@Composable
fun YakSokDMTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = LightColorScheme, typography = Typography, content = content)
}
