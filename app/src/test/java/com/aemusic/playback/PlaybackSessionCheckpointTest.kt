package com.aemusic.playback

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaybackSessionCheckpointTest {
    @Test fun repeatedProgressIsSavedAtFiveSecondBoundaries() {
        val checkpoint = PlaybackSessionCheckpoint()
        assertEquals(0L, checkpoint.capture(queue, 1, 0, 0, false, 0)?.positionMs)
        assertNull(checkpoint.capture(queue, 1, 0, 4_999, false, 0))
        assertEquals(5_000L, checkpoint.capture(queue, 1, 0, 5_000, false, 0)?.positionMs)
        assertNull(checkpoint.capture(queue, 1, 0, 5_500, false, 0))
        assertEquals(1_000L, checkpoint.capture(queue, 1, 0, 1_000, false, 0)?.positionMs)
    }

    @Test fun replacingTheQueueSavesEvenWhenTrackIdsAndPositionMatch() {
        val checkpoint = PlaybackSessionCheckpoint()
        checkpoint.capture(queue, 1, 0, 100, false, 0)
        val updated = listOf(track.copy(title = "Updated metadata"))
        val write = checkpoint.capture(updated, 2, 0, 100, false, 0)
        assertSame(updated, write?.queue)
    }

    @Test fun selectionShuffleAndRepeatChangesAreSavedImmediately() {
        val checkpoint = PlaybackSessionCheckpoint()
        val tracks = listOf(track, track.copy(id = TrackId("second")))
        checkpoint.capture(tracks, 1, 0, 100, false, 0)
        assertNotNull(checkpoint.capture(tracks, 1, 1, 100, false, 0))
        assertEquals(true, checkpoint.capture(tracks, 1, 1, 100, true, 0)?.shuffleEnabled)
        assertEquals(1, checkpoint.capture(tracks, 1, 1, 100, true, 1)?.repeatMode)
    }

    @Test fun seekOrPauseSavesTheExactPositionWithinThePollingBucket() {
        val checkpoint = PlaybackSessionCheckpoint()
        checkpoint.capture(queue, 1, 0, 5_000, false, 0)
        assertNull(checkpoint.capture(queue, 1, 0, 6_300, false, 0))
        assertEquals(6_300L, checkpoint.capture(queue, 1, 0, 6_300, false, 0, settledPosition = true)?.positionMs)
        assertNull(checkpoint.capture(queue, 1, 0, 6_300, false, 0, settledPosition = true))
        checkpoint.invalidate()
        assertEquals(6_300L, checkpoint.capture(queue, 1, 0, 6_300, false, 0)?.positionMs)
    }

    @Test fun invalidSelectionDoesNotConsumeAValidCheckpoint() {
        val checkpoint = PlaybackSessionCheckpoint()
        assertNull(checkpoint.capture(emptyList(), 1, 0, 100, false, 0))
        assertNull(checkpoint.capture(queue, 1, -1, 100, false, 0))
        assertNull(checkpoint.capture(queue, 1, queue.size, 100, false, 0))
        assertNotNull(checkpoint.capture(queue, 1, 0, 100, false, 0))
    }

    @Test fun checkpointDoesNotTraverseOrCopyALargeQueue() {
        val tracks = object : AbstractList<Track>() {
            override val size = 10_000
            override fun get(index: Int): Track = error("Checkpoint must not scan queue entries")
        }
        val checkpoint = PlaybackSessionCheckpoint()
        val write = checkpoint.capture(tracks, 1, 9_999, -100, false, 0)
        assertSame(tracks, write?.queue)
        assertEquals(0L, write?.positionMs)
        assertNull(checkpoint.capture(tracks, 1, 9_999, 500, false, 0))
    }

    companion object {
        private val track = Track(
            TrackId("fixture"), MusicSourceId.Local, "Fixture", emptyList(), null,
            TrackDuration.ofMilliseconds(180_000), ArtworkRef.Missing, PlaybackReference.Local("content://fixture/audio"),
        )
        private val queue = listOf(track)
    }
}
