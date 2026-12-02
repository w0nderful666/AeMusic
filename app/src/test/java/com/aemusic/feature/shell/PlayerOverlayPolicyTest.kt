package com.aemusic.feature.shell

import com.aemusic.design.component.predictiveProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerOverlayPolicyTest {
    @Test fun predictiveProgressIsClamped() {
        assertEquals(0f, predictiveProgress(-1f))
        assertEquals(.5f, predictiveProgress(.5f))
        assertEquals(1f, predictiveProgress(2f))
    }

    @Test fun invalidPredictiveProgressReturnsToExpandedState() {
        assertEquals(0f, predictiveProgress(Float.NaN))
        assertEquals(0f, predictiveProgress(Float.POSITIVE_INFINITY))
    }

    @Test fun onlyExposeDockWhenUnderlyingScreenOwnsIt() {
        assertEquals(PlayerSurface.Dock, playerBackgroundSurface(dockAvailable = true))
        assertEquals(PlayerSurface.Hidden, playerBackgroundSurface(dockAvailable = false))
    }

    @Test fun interruptingCancelledBackContinuesFromItsCurrentFraction() {
        assertEquals(.25f, predictiveProgress(0f, .25f))
        assertEquals(.625f, predictiveProgress(.5f, .25f))
        assertEquals(1f, predictiveProgress(1f, .25f))
    }
}
