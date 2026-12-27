package com.aria.stream.ui.theme

import android.os.Build
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.rememberPlatformOverscrollFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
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
    primaryContainer = PalettePrimaryContainer,
    onPrimaryContainer = PaletteOnPrimaryContainer,
    secondary = PaletteSecondary,
    onSecondary = PaletteOnPrimary,
    secondaryContainer = PaletteSecondaryContainer,
    onSecondaryContainer = PaletteOnSecondaryContainer,
    tertiary = PaletteTertiary,
    onTertiary = PaletteOnBackground,
    tertiaryContainer = PaletteTertiaryContainer,
    onTertiaryContainer = PaletteOnTertiaryContainer,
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
    onError = PaletteOnPrimary,
    errorContainer = PaletteErrorContainer,
    onErrorContainer = PaletteOnErrorContainer,
    outline = PaletteOutline,
    outlineVariant = PaletteOutlineVariant,
    scrim = PaletteScrim,
    inverseSurface = PaletteInverseSurface,
    inverseOnSurface = PaletteInverseOnSurface,
    inversePrimary = PaletteInversePrimary,
    surfaceTint = PalettePrimary
)

private val ComfortDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnPrimary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnPrimary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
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
    onError = DarkOnPrimary,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    scrim = DarkScrim,
    inverseSurface = DarkInverseSurface,
    inverseOnSurface = DarkInverseOnSurface,
    inversePrimary = DarkInversePrimary,
    surfaceTint = DarkPrimary
)

/** One corner scale for the whole app (design-system: 10-12 small, 16-22 cards/sheets). */
private val AriaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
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
        typography = Typography,
        shapes = AriaShapes
    ) {
        // No ripple anywhere (1.4.0): press feedback is the shared
        // scale-and-fade from ui/components/Feel.kt, for foundation
        // clickables and Material components alike. LocalIndication is
        // non-null in this Compose version, so it gets a no-op.
        // One overscroll for the whole app: Android 12+ already
        // stretches content at the edge, so it keeps the platform
        // effect; below that the platform only draws the old glow,
        // so every scrolling container gets the stretch backport
        // from StretchOverscroll.kt instead. Providing the factory
        // here covers lazy lists, grids, rows, scroll modifiers,
        // pagers, sheets and menus alike — nothing opts in per
        // screen, so nothing can be missed.
        val platformOverscroll = rememberPlatformOverscrollFactory()
        CompositionLocalProvider(
            LocalIndication provides NoIndication,
            LocalRippleConfiguration provides null,
            LocalOverscrollFactory provides
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) platformOverscroll
                else StretchOverscrollFactory,
            content = content
        )
    }
}

/**
 * An indication that draws nothing: the app's press feel is the shared
 * scale-and-fade, so the default indication must stay silent.
 */
private val NoIndication = object : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() {
                drawContent()
            }
        }

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = System.identityHashCode(this)
}
