package com.aemusic.design.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkPalettePolicyTest {
    @Test fun neutralArtwork_staysNeutralInEveryStrategy() {
        val swatches = ArtworkSwatches(Color.Gray, emptyList())
        ArtworkColorStrategy.entries.forEach { strategy ->
            assertTrue(swatches.colors(strategy).all { !it.isChromatic() })
        }
    }

    @Test fun balancedStrategy_skipsDuplicateHueAndDominantKeepsAreaWinner() {
        val blue = Color(0xFF1767AC)
        val darkerBlue = Color(0xFF103C62)
        val orange = Color(0xFFF7AE54)
        val swatches = ArtworkSwatches(Color.White, listOf(blue, darkerBlue, orange), vibrant = orange)
        assertEquals(listOf(Color.White), swatches.colors(ArtworkColorStrategy.DOMINANT))
        assertEquals(listOf(blue, orange), swatches.colors(ArtworkColorStrategy.BALANCED).take(2))
        assertEquals(orange, swatches.colors(ArtworkColorStrategy.VIBRANT).first())
        assertTrue(swatches.colors(ArtworkColorStrategy.MUTED).first().toHsl()[1] < blue.toHsl()[1] / 2)
    }

    @Test fun largeArtwork_isDecodedNearTargetSize() { assertEquals(8, artworkSampleSize(3200, 3200, 320)) }

    @Test fun coverEdgeSampling_keepsQuadrantsAndIgnoresInteriorAndTransparency() {
        val side = 8
        val pixels = IntArray(side * side) { 0xFF0000FF.toInt() }
        for (y in 0 until side) for (x in 0 until side) {
            if (x == 0 || x == side - 1 || y == 0 || y == side - 1) {
                pixels[y * side + x] = when {
                    x < 4 && y < 4 -> 0xFFFF0000.toInt()
                    x >= 4 && y < 4 -> 0xFF00FF00.toInt()
                    x >= 4 -> 0xFFFFFF00.toInt()
                    else -> 0x00000000
                }
            }
        }
        assertEquals(listOf(Color.Red, Color.Green, null, Color.Yellow), artworkEdgeColors(pixels, side))
    }
}
