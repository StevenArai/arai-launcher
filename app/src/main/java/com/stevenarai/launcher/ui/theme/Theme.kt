package com.stevenarai.launcher.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val PrismDarkColorScheme = darkColorScheme(
    primary = PrismCyan,
    onPrimary = ObsidianNight,
    secondary = PrismViolet,
    onSecondary = ObsidianNight,
    tertiary = PrismRose,
    background = ObsidianNight,
    onBackground = PureWhite,
    surface = DeepIndigoSurface,
    onSurface = PureWhite,
    surfaceVariant = GlassTintDark,
    onSurfaceVariant = SoftWhite,
    outline = GlassBorderSubtle
)

@Composable
fun PrismTvTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = PrismDarkColorScheme,
        typography = AppTypography,
        content = content
    )
}
