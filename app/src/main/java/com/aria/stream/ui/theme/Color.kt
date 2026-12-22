package com.aria.stream.ui.theme

import androidx.compose.ui.graphics.Color

// Light mode comfort beige palette
val PaletteBackground = Color(0xFFF9F5EE)   // Soft beige/alabaster background
val PaletteSurface = Color(0xFFEFECE4)      // Oatmeal surface card background
val PaletteSurfaceVariant = Color(0xFFE5E0D5) // Slightly darker borders/dividers
val PalettePrimary = Color(0xFF8C6D4F)      // Elegant warm caramel-brown primary
val PaletteSecondary = Color(0xFFAC8B6A)    // Softer auxiliary brown accent
val PaletteTertiary = Color(0xFFD6A45C)     // Warm gold rating indicator / accent
val PaletteOnBackground = Color(0xFF2C241E) // Premium dark espresso-charcoal text
val PaletteOnSurface = Color(0xFF352B24)    // Accent body/title text
val PaletteOnPrimary = Color(0xFFFDFBF7)    // Cozy white/cream text on buttons
val PaletteNeutralGray = Color(0xFFE5E5EA)  // Neutral system-gray (reference header circles/pills)

// Light mode container tones — the beige family, so the Material defaults
// (which are lavender) never show up on a card, a sheet or the menu.
val PaletteSurfaceContainerLowest = Color(0xFFFDFBF7)
val PaletteSurfaceContainerLow = Color(0xFFF5F1E9)
val PaletteSurfaceContainer = Color(0xFFEFECE4)
val PaletteSurfaceContainerHigh = Color(0xFFE9E4D9)
val PaletteSurfaceContainerHighest = Color(0xFFE3DCD0)
val PaletteSurfaceBright = Color(0xFFFDFBF7)
val PaletteSurfaceDim = Color(0xFFE3DCD0)

// Dark mode palette — GitHub-dark inspired
val DarkBackground = Color(0xFF0D1117)       // GitHub dark bg
val DarkSurface = Color(0xFF161B22)          // GitHub dark card/surface
val DarkSurfaceVariant = Color(0xFF21262D)   // Slightly lighter for borders/dividers
// Light enough to read as text on the dark surfaces (about 7.9:1 on the
// background, 6.4:1 on surfaceVariant); the old 0xFF3B4A6B sat near 1.8:1.
// It stays a container colour too, so onPrimary below is dark, not cream.
val DarkPrimary = Color(0xFF8FA8D8)           // Light blue primary (text-safe on dark)
val DarkSecondary = Color(0xFF8B7A6A)         // Muted warm taupe secondary
val DarkTertiary = Color(0xFFE3B86E)          // Warm gold accent remains
val DarkOnBackground = Color(0xFFE1D9D0)     // Off-white text on dark bg
val DarkOnSurface = Color(0xFFF0EAE2)         // Brighter text for titles
val DarkOnPrimary = Color(0xFF0D1526)         // Dark navy text on the light primary
val DarkPrimaryContainer = Color(0xFF3B4A6B)  // The old deep blue, container-only now
val DarkOnPrimaryContainer = Color(0xFFFDFBF7) // Cream text on the deep blue container
val DarkNeutralGray = Color(0xFF404854)       // Dark mode neutral gray

// Dark mode container tones — GitHub dark, a step lighter than the surface.
val DarkSurfaceContainerLowest = Color(0xFF090C10)
val DarkSurfaceContainerLow = Color(0xFF12161C)
val DarkSurfaceContainer = Color(0xFF161B22)
val DarkSurfaceContainerHigh = Color(0xFF1E242D)
val DarkSurfaceContainerHighest = Color(0xFF21262D)
val DarkSurfaceBright = Color(0xFF2A3038)
val DarkSurfaceDim = Color(0xFF0D1117)

// The menu and the capsule carry a surface of their own, so they read on the
// page without a border or a shadow: near-black on the dark theme, white on
// the beige one.
val MenuSurfaceDark = Color(0xFF0E1116)
val MenuSurfaceLight = Color(0xFFFFFFFF)
val MenuDestructiveLight = Color(0xFFD70015) // the iOS red, readable on white

// Remaining roles (1.4.1): every Material role is set from the palette, so
// the lavender defaults never leak into borders (outline), switches
// (outline + containers), error banners (errorContainer) or scrims.
val PalettePrimaryContainer = Color(0xFFEAD9C4)
val PaletteOnPrimaryContainer = Color(0xFF4A3826)
val PaletteSecondaryContainer = Color(0xFFE7DAC8)
val PaletteOnSecondaryContainer = Color(0xFF4E3E2C)
val PaletteTertiaryContainer = Color(0xFFF0DFC0)
val PaletteOnTertiaryContainer = Color(0xFF5A4318)
val PaletteErrorContainer = Color(0xFFF6D9D2)
val PaletteOnErrorContainer = Color(0xFF7A2318)
val PaletteOutline = Color(0xFFB8AB98)
val PaletteOutlineVariant = Color(0xFFD8CFBE)
val PaletteScrim = Color(0xFF2C241E)
val PaletteInverseSurface = Color(0xFF352B24)
val PaletteInverseOnSurface = Color(0xFFF5F1E9)
val PaletteInversePrimary = Color(0xFFD9B98F)

val DarkSecondaryContainer = Color(0xFF3A332B)
val DarkOnSecondaryContainer = Color(0xFFE8DCCB)
val DarkTertiaryContainer = Color(0xFF4A3A1E)
val DarkOnTertiaryContainer = Color(0xFFF0DFC0)
val DarkErrorContainer = Color(0xFF5A241C)
val DarkOnErrorContainer = Color(0xFFF6D9D2)
val DarkOutline = Color(0xFF5A6472)
val DarkOutlineVariant = Color(0xFF30363D)
val DarkScrim = Color(0xFF000000)
val DarkInverseSurface = Color(0xFFE1D9D0)
val DarkInverseOnSurface = Color(0xFF161B22)
val DarkInversePrimary = Color(0xFF3B4A6B)

// Accent colors
val PaletteAppleBlue = Color(0xFF007AFF)    // Classic iOS style blue highlight
val PaletteAppleRed = Color(0xFFFF3B30)     // Classic iOS error/delete red
val PaletteMutedRed = Color(0xFFB35447)      // Muted warm clay/brick red — less jarring delete action
val PaletteSuccess = Color(0xFF34C759)      // Classic iOS success green
