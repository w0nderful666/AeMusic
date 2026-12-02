package com.aemusic.design.component

import androidx.compose.ui.geometry.Size
import com.aemusic.feature.player.computeCropDrawPlacement
import com.aemusic.feature.player.normalizedCdAngle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscGeometryTest {
    @Test fun thumbnailDiscFitsInsideAllFourSquareEdges() {
        for (side in listOf(24f, 54f, 320f)) {
            val disc = centeredDiscGeometry(Size(side, side), side * 0.07f)
            assertEquals(side / 2f, disc.center.x, 0.001f)
            assertEquals(side / 2f, disc.center.y, 0.001f)
            assertTrue(disc.center.x - disc.radius > 0f)
            assertTrue(disc.center.y - disc.radius > 0f)
            assertTrue(disc.center.x + disc.radius < side)
            assertTrue(disc.center.y + disc.radius < side)
        }
    }

    @Test fun cdAndSquareFallbackShareTheSameRotationAxis() {
        val size = Size(300f, 300f)
        val square = centeredDiscGeometry(size, 21f)
        val cd = centeredDiscGeometry(size)
        assertEquals(square.center, cd.center)
        assertEquals(150f, cd.radius, 0.001f)
        assertEquals(9.75f, cd.holeRadius, 0.001f)
    }

    @Test fun rectangularBoundsRemainCenteredAndCannotProduceNegativeRadii() {
        val disc = centeredDiscGeometry(Size(120f, 80f))
        assertEquals(60f, disc.center.x, 0.001f)
        assertEquals(40f, disc.center.y, 0.001f)
        assertEquals(40f, disc.radius, 0.001f)
        assertEquals(0f, centeredDiscGeometry(Size.Zero).radius, 0f)
        assertEquals(0f, centeredDiscGeometry(Size(24f, 24f), 100f).radius, 0f)
    }

    @Test fun cropPlacementRemainsExactCenteredAcrossAspectRatiosAndInvalidSizes() {
        val dst = Size(200f, 200f)
        for (src in listOf(Size(500f, 500f), Size(1600f, 900f), Size(900f, 1600f))) {
            val (offset, drawn) = computeCropDrawPlacement(src, dst)
            assertEquals(dst.width / 2f, offset.x + drawn.width / 2f, 0.01f)
            assertEquals(dst.height / 2f, offset.y + drawn.height / 2f, 0.01f)
            assertTrue(drawn.width >= dst.width - 0.01f)
            assertTrue(drawn.height >= dst.height - 0.01f)
        }
        val (unspecOffset, unspecSize) = computeCropDrawPlacement(Size.Unspecified, dst)
        assertEquals(0f, unspecOffset.x, 0f)
        assertEquals(0f, unspecOffset.y, 0f)
        assertEquals(dst, unspecSize)

        val (zeroOffset, zeroSize) = computeCropDrawPlacement(Size.Zero, dst)
        assertEquals(0f, zeroOffset.x, 0f)
        assertEquals(dst, zeroSize)
    }

    @Test fun cdAngleNormalizationHandlesNegativeOverflowAndNonFinite() {
        assertEquals(0f, normalizedCdAngle(0f), 0.001f)
        assertEquals(45f, normalizedCdAngle(405f), 0.001f)
        assertEquals(315f, normalizedCdAngle(-45f), 0.001f)
        assertEquals(0f, normalizedCdAngle(Float.NaN), 0f)
        assertEquals(0f, normalizedCdAngle(Float.POSITIVE_INFINITY), 0f)
    }
}
