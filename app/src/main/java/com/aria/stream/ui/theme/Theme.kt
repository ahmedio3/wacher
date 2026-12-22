package com.aria.stream.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode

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
        // clickables and Material components alike. LocalIndication is
        // non-null in this Compose version, so it gets a no-op.
        CompositionLocalProvider(
            LocalIndication provides NoIndication,
            LocalRippleConfiguration provides null,
            content = content
        )
    }
}

/**
 * An indication that draws nothing: the app's press feel is the shared
 * scale-and-fade, so the default indication must stay silent.
 */
private val NoIndication = object : IndicationNodeFactory() {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() {
                drawContent()
            }
        }

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = System.identityHashCode(this)
}
