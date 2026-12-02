package com.aemusic.feature.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackPagerGestureTest {
    @Test fun programmaticSynchronizationNeverSelectsAnotherTrack() {
        assertNull(PlaybackPagerGesture().settle(1, 0, 3))
    }

    @Test fun aCompletedDragSelectsOnce() {
        val gesture = PlaybackPagerGesture()
        gesture.start(0)
        assertEquals(1, gesture.settle(1, 0, 3))
        assertNull(gesture.settle(1, 0, 3))
    }

    @Test fun externalPlaybackChangeOrCancellationDiscardsOldDrag() {
        val gesture = PlaybackPagerGesture()
        gesture.start(0)
        assertNull(gesture.settle(2, 1, 3))
        gesture.start(0)
        gesture.cancel()
        assertNull(gesture.settle(2, 0, 3))
    }

    @Test fun aRemovedQueuePageAndReturningToOriginDoNotSelect() {
        val gesture = PlaybackPagerGesture()
        gesture.start(0)
        assertNull(gesture.settle(2, 0, 2))
        gesture.start(0)
        assertNull(gesture.settle(0, 0, 3))
    }
}
