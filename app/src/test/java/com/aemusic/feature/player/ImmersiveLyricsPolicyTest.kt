package com.aemusic.feature.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveLyricsPolicyTest {
    @Test
    fun compactPortraitKeepsItsTransportLayoutEvenWhenLandscapeRequestIsPending() {
        assertFalse(useLyricsTwoPane(360, 800, false))
        assertFalse(useLyricsTwoPane(360, 800, true))
        assertTrue(useLyricsTwoPane(568, 320, true))
    }

    @Test
    fun tabletSupportsTwoPanesWithoutDependingOnAnOrientationRequestBeingHonored() {
        assertTrue(useLyricsTwoPane(840, 1100, false))
        assertFalse(useLyricsTwoPane(700, 1000, false))
        assertTrue(useLyricsTwoPane(700, 1000, true))
    }

    @Test
    fun accessibilityAndOngoingInteractionKeepControlsReachable() {
        assertTrue(shouldHidePlayerControls(true, false, false, false))
        assertFalse(shouldHidePlayerControls(false, false, false, false))
        assertFalse(shouldHidePlayerControls(true, true, false, false))
        assertFalse(shouldHidePlayerControls(true, false, true, false))
        assertFalse(shouldHidePlayerControls(true, false, false, true))
    }

    @Test
    fun importedAppearanceIsBoundedAndOlderRecordsUseDefaults() {
        assertEquals(LyricsAppearance(), Json.decodeFromString<LyricsAppearance>("{}"))
        val malformed = LyricsAppearance(Float.NaN, 9000, colorMode = "unknown").normalized()
        assertEquals(24f, malformed.fontSizeSp, 0f)
        assertEquals(800, malformed.weight)
        assertEquals("Auto", malformed.colorMode)
        assertEquals(16f, LyricsAppearance(fontSizeSp = 1f).normalized().fontSizeSp, 0f)
        assertEquals(44f, LyricsAppearance(fontSizeSp = 100f).normalized().fontSizeSp, 0f)
    }
}
