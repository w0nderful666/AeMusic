package com.aemusic.design.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Atelier Vinyl & Liquid Prism palette:
 * - Light: Warm ivory paper canvas with deep royal amethyst, burnished bronze, and celadon accents.
 * - Dark: Obsidian studio canvas with luminous prism lavender, champagne gold, and seafoam jade.
 * - OLED: True-black canvas preserving every foreground contrast ratio >= 4.5:1.
 */
internal val AeLightColorScheme = lightColorScheme(
    primary = Color(0xFF5D3FD3),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE9E2FF),
    onPrimaryContainer = Color(0xFF21105C),
    secondary = Color(0xFF7A4E32),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E2D4),
    onSecondaryContainer = Color(0xFF2D190C),
    tertiary = Color(0xFF1F6357),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD0ECE3),
    onTertiaryContainer = Color(0xFF0A2A24),
    inversePrimary = Color(0xFFCBB9FF),
    background = Color(0xFFFAF6F0),
    onBackground = Color(0xFF1A1715),
    surface = Color(0xFFFFFCF7),
    onSurface = Color(0xFF1A1715),
    surfaceTint = Color(0xFF5D3FD3),
    surfaceDim = Color(0xFFE7DFD3),
    surfaceBright = Color(0xFFFFFCF7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F1E9),
    surfaceContainer = Color(0xFFEFE8DE),
    surfaceContainerHigh = Color(0xFFE8E0D4),
    surfaceContainerHighest = Color(0xFFE0D7C9),
    surfaceVariant = Color(0xFFE5DDD0),
    onSurfaceVariant = Color(0xFF544D46),
    outline = Color(0xFF7A7168),
    outlineVariant = Color(0xFFD4CBBF),
    inverseSurface = Color(0xFF2B2724),
    inverseOnSurface = Color(0xFFF7F2EA),
)

internal val AeDarkColorScheme = darkColorScheme(
    primary = Color(0xFFCBB9FF),
    onPrimary = Color(0xFF261266),
    primaryContainer = Color(0xFF3B287E),
    onPrimaryContainer = Color(0xFFECE4FF),
    secondary = Color(0xFFE6C49F),
    onSecondary = Color(0xFF392612),
    secondaryContainer = Color(0xFF4B3723),
    onSecondaryContainer = Color(0xFFFAE5CE),
    tertiary = Color(0xFF9FD4C6),
    onTertiary = Color(0xFF0E342C),
    tertiaryContainer = Color(0xFF214A40),
    onTertiaryContainer = Color(0xFFCFF3E9),
    inversePrimary = Color(0xFF5D3FD3),
    background = Color(0xFF0E0D11),
    onBackground = Color(0xFFF2EDE6),
    surface = Color(0xFF151419),
    onSurface = Color(0xFFF2EDE6),
    surfaceTint = Color(0xFFCBB9FF),
    surfaceDim = Color(0xFF0E0D11),
    surfaceBright = Color(0xFF3B3645),
    surfaceContainerLowest = Color(0xFF09080C),
    surfaceContainerLow = Color(0xFF18171D),
    surfaceContainer = Color(0xFF1F1D24),
    surfaceContainerHigh = Color(0xFF27242E),
    surfaceContainerHighest = Color(0xFF322E3B),
    surfaceVariant = Color(0xFF2E2A36),
    onSurfaceVariant = Color(0xFFC8C0CB),
    outline = Color(0xFF948B96),
    outlineVariant = Color(0xFF433E4A),
    inverseSurface = Color(0xFFF2EDE6),
    inverseOnSurface = Color(0xFF1E1C22),
)

internal val AeOledColorScheme = AeDarkColorScheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF23202A),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF070709),
    surfaceContainer = Color(0xFF0E0D11),
    surfaceContainerHigh = Color(0xFF15141A),
    surfaceContainerHighest = Color(0xFF1C1A22),
)
