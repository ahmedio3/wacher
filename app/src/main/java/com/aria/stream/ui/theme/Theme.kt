package com.aria.stream.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private val ComfortBeigeColorScheme = lightColorScheme(
    primary = PalettePrimary,
    onPrimary = PaletteOnPrimary,
    secondary = PaletteSecondary,
    onSecondary = PaletteOnPrimary,
    tertiary = PaletteTertiary,
    onTertiary = PaletteOnBackground,
    background = PaletteBackground,
    onBackground = PaletteOnBackground,
    surface = PaletteSurface,
    onSurface = PaletteOnSurface,
    surfaceVariant = PaletteSurfaceVariant,
    onSurfaceVariant = PaletteOnBackground,
    surfaceContainerLowest = PaletteSurfaceContainerLowest,
    surfaceContainerLow = PaletteSurfaceContainerLow,
    surfaceContainer = PaletteSurfaceContainer,
    surfaceContainerHigh = PaletteSurfaceContainerHigh,
    surfaceContainerHighest = PaletteSurfaceContainerHighest,
    surfaceBright = PaletteSurfaceBright,
    surfaceDim = PaletteSurfaceDim,
    error = PaletteAppleRed,
    onError = PaletteOnPrimary
)

private val ComfortDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnPrimary,
    tertiary = DarkTertiary,
    onTertiary = DarkOnPrimary,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnBackground,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    surfaceBright = DarkSurfaceBright,
    surfaceDim = DarkSurfaceDim,
    error = PaletteAppleRed,
    onError = DarkOnPrimary
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ComfortDarkColorScheme else ComfortBeigeColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography
    ) {
        // No ripple anywhere (1.4.0): press feedback is the shared
        // scale-and-fade from ui/components/Feel.kt, for foundation
        // clickables and Material components alike.
        CompositionLocalProvider(
            LocalIndication provides null,
            LocalRippleConfiguration provides null,
            content = content
        )
    }
}
