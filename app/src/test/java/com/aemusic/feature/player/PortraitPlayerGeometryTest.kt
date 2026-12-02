package com.aemusic.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortraitPlayerGeometryTest {
    @Test
    fun shortAndTallMetadataBothKeepControlsAtBottom() {
        listOf(300, 420).forEach { details ->
            val geometry = portraitPlayerGeometry(800, details, 120, 16, 8)
            assertEquals(800, geometry.height)
            assertEquals(792, geometry.detailsTop + details)
        }
    }

    @Test
    fun SmallViewportAllowsScrollingRatherThanClippingDetails() {
        val geometry = portraitPlayerGeometry(400, 500, 120, 16, 8)
        assertTrue(geometry.height > 400)
        assertEquals(120, geometry.artworkHeight)
        assertEquals(geometry.height - 8, geometry.detailsTop + 500)
    }
}
