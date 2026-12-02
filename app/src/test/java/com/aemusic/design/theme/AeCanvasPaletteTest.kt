package com.aemusic.design.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import com.aemusic.design.component.readableSheetColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AeCanvasPaletteTest {
    private val artworks = listOf(
        listOf(Color(0xFF7656E8), Color(0xFFD5529A)),
        listOf(Color(0xFF168A75), Color(0xFF74B956)),
        listOf(Color(0xFFD34867), Color(0xFF8548BD)),
        listOf(Color(0xFF3677CE), Color(0xFF44B8C9)),
        listOf(Color(0xFFF06B47), Color(0xFFF3B34C)),
        listOf(Color.Black, Color.White),
    )

    @Test
    fun lightCanvas_allStopsKeepBodyTextContrast() {
        verify(
            canvas = AeLightColorScheme.background,
            content = AeLightColorScheme.onBackground,
        )
    }

    @Test
    fun darkCanvas_allStopsKeepBodyTextContrast() {
        verify(
            canvas = AeDarkColorScheme.background,
            content = AeDarkColorScheme.onBackground,
        )
    }

    @Test
    fun oledCanvas_allStopsKeepBodyTextContrast() {
        verify(
            canvas = AeOledColorScheme.background,
            content = AeOledColorScheme.onBackground,
        )
    }

    @Test
    fun disabledArtworkBackground_returnsThemeCanvas() {
        val canvas = Color(0xFFFAF8FC)
        val palette = artworkCanvasPalette(artworks.first(), canvas, Color(0xFF19171D), 1f, false)
        assertTrue(palette.backgroundStops.all { it == canvas })
    }

    @Test
    fun zeroStrength_looksTheSameAsDisablingArtworkColor() {
        listOf(AeLightColorScheme, AeDarkColorScheme, AeOledColorScheme).forEach { scheme ->
            val artwork = artworks.first()
            val disabled = artworkCanvasPalette(artwork, scheme.background, scheme.onBackground, 1f, false)
            val zero = artworkCanvasPalette(artwork, scheme.background, scheme.onBackground, 0f, true)
            assertEquals(disabled, zero)
        }
    }

    @Test
    fun themedSurfaces_keepBodyTextAndPrimaryControlsReadable() {
        listOf(AeLightColorScheme, AeDarkColorScheme, AeOledColorScheme).forEach { scheme ->
            val pairs = listOf(
                scheme.background to scheme.onBackground,
                scheme.surface to scheme.onSurface,
                scheme.surfaceContainerLow to scheme.onSurface,
                scheme.surfaceContainer to scheme.onSurface,
                scheme.surfaceContainerHigh to scheme.onSurface,
                scheme.surfaceContainerHighest to scheme.onSurfaceVariant,
                scheme.primary to scheme.onPrimary,
                scheme.primaryContainer to scheme.onPrimaryContainer,
                scheme.secondary to scheme.onSecondary,
                scheme.secondaryContainer to scheme.onSecondaryContainer,
                scheme.tertiary to scheme.onTertiary,
                scheme.tertiaryContainer to scheme.onTertiaryContainer,
                scheme.inverseSurface to scheme.inverseOnSurface,
            )
            pairs.forEach { (background, foreground) ->
                assertTrue(
                    "Unreadable theme pair: ${contrastRatio(background, foreground)}",
                    contrastRatio(background, foreground) >= 4.5f,
                )
            }
        }
    }

    @Test
    fun neutralArtwork_remainsNeutralOnAppCanvas() {
        val palette = artworkCanvasPalette(
            artworkColors = listOf(Color(0xFF282828), Color(0xFF686868)),
            canvas = Color(0xFF111014),
            onCanvas = Color(0xFFE9E4EC),
            strength = 1f,
            enabled = true,
        )
        palette.backgroundStops.take(2).forEach { stop ->
            assertTrue(kotlin.math.abs(stop.red - stop.green) < 0.02f)
            assertTrue(kotlin.math.abs(stop.green - stop.blue) < 0.02f)
        }
    }

    @Test
    fun maxExtendedStrength_keepsContrastAndAccentReadability() {
        listOf(AeLightColorScheme, AeDarkColorScheme, AeOledColorScheme).forEach { scheme ->
            artworks.forEach { artwork ->
                val palette = artworkCanvasPalette(artwork, scheme.background, scheme.onBackground, 1.5f, true)
                palette.backgroundStops.forEach { bg ->
                    assertTrue(contrastRatio(palette.content, bg) >= 4.5f)
                    assertTrue(contrastRatio(palette.contentVariant, bg) >= 4.5f)
                }
                val accented = scheme.withArtworkAccent(artwork.first(), 1.5f)
                assertTrue(contrastRatio(accented.primary, accented.onPrimary) >= 4.5f)
                assertTrue(contrastRatio(accented.primaryContainer, accented.onPrimaryContainer) >= 4.5f)
                assertTrue(contrastRatio(accented.secondaryContainer, accented.onSecondaryContainer) >= 4.5f)
            }
        }
    }

    @Test
    fun artworkStrength_continuesToChangeColorAboveOneHundredPercent() {
        listOf(AeLightColorScheme, AeDarkColorScheme, AeOledColorScheme).forEach { scheme ->
            val artwork = listOf(Color(0xFF2442A6), Color(0xFFE95990))
            val full = artworkCanvasPalette(artwork, scheme.background, scheme.onBackground, 1.5f, true)
            val standard = artworkCanvasPalette(artwork, scheme.background, scheme.onBackground, 1f, true)
            val first = full.backgroundStops.first()
            val second = standard.backgroundStops.first()
            val change = maxOf(kotlin.math.abs(first.red - second.red), kotlin.math.abs(first.green - second.green),
                kotlin.math.abs(first.blue - second.blue))
            assertTrue("High strength still changes at least one channel: $change", change > 0.03f)
            assertTrue(standard.backgroundStops.first() != standard.backgroundStops.last())
        }
    }

    @Test
    fun edgeBackdrop_appliesSpatialColorsOnlyInEdgeMode() {
        val scheme = AeDarkColorScheme
        val artwork = listOf(Color.Blue)
        val edges = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow)
        val vertical = artworkCanvasPalette(artwork, scheme.background, scheme.onBackground, 1.5f, true,
            ArtworkBackdropStyle.GRADIENT, edges)
        val edge = artworkCanvasPalette(artwork, scheme.background, scheme.onBackground, 1.5f, true,
            ArtworkBackdropStyle.EDGE, edges)
        assertTrue(edge.backgroundStops[0].red > vertical.backgroundStops[0].red)
        assertTrue(edge.backgroundStops[1].green > vertical.backgroundStops[1].green)
        edge.backgroundStops.forEach { assertTrue(contrastRatio(edge.contentVariant, it) >= 4.5f) }
    }

    @Test
    fun glassSheet_keepsBothTextRolesReadableOverBrightAndDarkBackdrops() {
        val scrim = Color.Black.copy(alpha = 0.32f)
        listOf(AeLightColorScheme, AeDarkColorScheme, AeOledColorScheme).forEach { scheme ->
            val surface = readableSheetColor(scheme.surfaceContainerLow, scheme.onSurface, scheme.onSurfaceVariant, scrim, 0.72f)
            assertTrue(surface.alpha < 1f)
            listOf(Color.White, Color.Black).forEach { backdrop ->
                val visible = surface.compositeOver(scrim.compositeOver(backdrop))
                assertTrue(contrastRatio(visible, scheme.onSurface) >= 4.5f)
                assertTrue(contrastRatio(visible, scheme.onSurfaceVariant) >= 4.5f)
            }
        }
    }

    private fun verify(canvas: Color, content: Color) {
        artworks.forEach { artwork ->
            listOf(0f, 0.5f, 1f, 1.5f).forEach { strength ->
                val palette = artworkCanvasPalette(artwork, canvas, content, strength, true)
                val stops = palette.backgroundStops
                val mixes = stops.flatMap { first -> stops.map { second -> lerp(first, second, 0.5f) } }
                (stops + mixes).forEach { background ->
                    assertTrue(
                        "main contrast=${contrastRatio(palette.content, background)} background=$background",
                        contrastRatio(palette.content, background) >= 4.5f,
                    )
                    assertTrue(
                        "variant contrast=${contrastRatio(palette.contentVariant, background)} background=$background",
                        contrastRatio(palette.contentVariant, background) >= 4.5f,
                    )
                }
            }
        }
    }
}
