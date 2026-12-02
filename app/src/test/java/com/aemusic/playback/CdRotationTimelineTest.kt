package com.aemusic.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class CdRotationTimelineTest {
    @Test
    fun pauseKeepsAngleAndResumeContinuesFromIt() {
        val timeline = CdRotationTimeline()
        timeline.update("song", true, 1_000)
        val paused = timeline.update("song", false, 4_000)
        assertEquals(90f, paused.angleAt(100_000), 0.001f)
        val resumed = timeline.update("song", true, 20_000)
        assertEquals(90f, resumed.angleAt(20_000), 0.001f)
        assertEquals(180f, resumed.angleAt(23_000), 0.001f)
    }

    @Test
    fun hiddenPlayerDoesNotNeedFramesOrPositionUpdates() {
        val timeline = CdRotationTimeline()
        val playing = timeline.update("song", true, 1_000)
        assertEquals(90f, playing.angleAt(40_000), 0.001f)
        val published = timeline.update("song", true, 40_000)
        assertEquals(90f, published.angleAt(40_000), 0.001f)
        assertEquals(180f, published.angleAt(43_000), 0.001f)
    }

    @Test
    fun newTrackResetsAndInactiveStateDoesNotSpin() {
        val timeline = CdRotationTimeline()
        timeline.update("one", true, 0)
        assertEquals(0f, timeline.update("two", true, 3_000).angleAt(3_000), 0.001f)
        assertEquals(0f, timeline.update(null, true, 5_000).angleAt(50_000), 0.001f)
    }

    @Test
    fun samplingSameSongPreservesAccumulationAndClockRollbackCannotReverseDisc() {
        val timeline = CdRotationTimeline()
        timeline.update("song", true, 1_000)
        val sample = timeline.update("song", true, 4_000)
        assertEquals(90f, sample.angleAt(2_000), 0.001f)
        assertEquals(180f, timeline.update("song", false, 7_000).angleAt(50_000), 0.001f)
    }
}
