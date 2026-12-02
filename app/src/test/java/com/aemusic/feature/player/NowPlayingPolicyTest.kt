package com.aemusic.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingPolicyTest {
    @Test fun queueHighlightUsesPositionAndActualTransportState() {
        assertNull(queueItemStatus(index = 1, currentIndex = 2, playing = true, buffering = false))
        assertEquals(QueueItemStatus.Paused, queueItemStatus(2, 2, playing = false, buffering = false))
        assertEquals(QueueItemStatus.Playing, queueItemStatus(2, 2, playing = true, buffering = false))
        assertEquals(QueueItemStatus.Buffering, queueItemStatus(2, 2, playing = true, buffering = true))
    }

    @Test fun seekFractionRejectsUnknownDurationAndInvalidInput() {
        assertNull(seekPositionFromFraction(.5f, 0))
        assertNull(seekPositionFromFraction(Float.NaN, 100_000))
    }

    @Test fun seekFractionClampsToMediaBounds() {
        assertEquals(0L, seekPositionFromFraction(-.2f, 100_000))
        assertEquals(50_000L, seekPositionFromFraction(.5f, 100_000))
        assertEquals(100_000L, seekPositionFromFraction(1.2f, 100_000))
    }
}
