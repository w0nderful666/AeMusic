package com.aemusic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayCountRepeatTest {
    @Test
    fun `records once per cycle and increments on transition or loop-back`() {
        val tracker = PlayCountTracker()
        val id = "netease:12345"

        // Not enough playback progress yet
        assertFalse(tracker.onProgress(id, isPlaying = true, positionMs = 5_000L, durationMs = 200_000L))
        // Crosses 30s threshold -> records once
        assertTrue(tracker.onProgress(id, isPlaying = true, positionMs = 31_000L, durationMs = 200_000L))
        // Further progress in the same cycle does not double count
        assertFalse(tracker.onProgress(id, isPlaying = true, positionMs = 95_000L, durationMs = 200_000L))

        // Repeat-one transition of the same mediaId starts a new cycle
        tracker.onTransition(id)
        assertFalse(tracker.onProgress(id, isPlaying = true, positionMs = 1_000L, durationMs = 200_000L))
        assertTrue(tracker.onProgress(id, isPlaying = true, positionMs = 30_500L, durationMs = 200_000L))

        // Loop-back via position jump without transition callback also starts a new cycle
        assertFalse(tracker.onProgress(id, isPlaying = true, positionMs = 1_500L, durationMs = 200_000L))
        assertTrue(tracker.onProgress(id, isPlaying = true, positionMs = 32_000L, durationMs = 200_000L))
    }

    @Test
    fun `explicit reset allows recounting the same track when re-selected`() {
        val tracker = PlayCountTracker()
        val id = "bilibili:BV1xx411c7mD"
        var recorded = 0

        if (tracker.onProgress(id, isPlaying = true, positionMs = 25_000L, durationMs = 40_000L)) recorded++
        tracker.resetForNewPlayback()
        if (tracker.onProgress(id, isPlaying = true, positionMs = 25_000L, durationMs = 40_000L)) recorded++

        assertEquals(2, recorded)
    }

    @Test
    fun `does not record when paused even past threshold`() {
        val tracker = PlayCountTracker()
        assertFalse(tracker.onProgress("kuwo:999", isPlaying = false, positionMs = 45_000L, durationMs = 180_000L))
    }
}
