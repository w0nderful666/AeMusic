package com.aemusic.core.database

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PlaybackSessionWriteTest {
    private val track = Track(
        TrackId("fixture"), MusicSourceId.Local, "Title", emptyList(), null,
        TrackDuration.ofMilliseconds(180_000), ArtworkRef.Missing, PlaybackReference.Local("content://fixture/audio"),
    )

    @Test fun aMinuteOfProgressWritesOnlyTheSessionRowAfterTheFirstCommit() = runBlocking {
        val writes = RecordingDao()
        val repository = LibraryDataRepository(writes.dao)
        var trackReads = 0
        val queue = object : AbstractList<Track>() {
            override val size = 1_000
            override fun get(index: Int): Track {
                trackReads++
                return track
            }
        }
        repository.savePlaybackSession(queue, 0, 0, false, 0)
        val initialReads = trackReads
        repeat(12) { tick ->
            repository.savePlaybackSession(queue, tick, (tick + 1) * 5_000L, false, 0)
        }
        assertEquals(listOf(1_000), writes.queueSizes)
        assertEquals(12, writes.positionWrites.size)
        assertEquals(60_000L, writes.positionWrites.last())
        assertEquals(12, trackReads - initialReads)
    }

    @Test fun aFailedQueueReplacementStillGetsAFullRetry() {
        val writes = RecordingDao()
        val repository = LibraryDataRepository(writes.dao)
        val original = listOf(track)
        val updated = listOf(track.copy(title = "New metadata"))
        runBlocking { repository.savePlaybackSession(original, 0, 0, false, 0) }
        writes.failNextReplacement = true
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.savePlaybackSession(updated, 0, 500, false, 0) }
        }
        runBlocking {
            repository.savePlaybackSession(updated, 0, 5_000, false, 0)
            repository.savePlaybackSession(updated, 0, 10_000, false, 0)
        }
        assertEquals(listOf(1, 1), writes.queueSizes)
        assertEquals(listOf(10_000L), writes.positionWrites)
    }

    /** Records the actual Room DAO calls, including the materialized list sent to the transaction. */
    private class RecordingDao {
        val queueSizes = mutableListOf<Int>()
        val positionWrites = mutableListOf<Long>()
        var failNextReplacement = false
        val dao = Proxy.newProxyInstance(
            LibraryDataDao::class.java.classLoader, arrayOf(LibraryDataDao::class.java),
        ) { _, method, args ->
            when (method.name) {
                "replacePlaybackSessionWithSnapshots" -> {
                    if (failNextReplacement) {
                        failNextReplacement = false
                        error("Simulated transaction failure")
                    }
                    val queueSize = (args[1] as List<*>).size
                    assertEquals(queueSize, (args[2] as List<*>).size)
                    queueSizes.add(queueSize)
                    Unit
                }
                "putPlaybackSession" -> {
                    positionWrites.add((args[0] as PlaybackSessionEntity).positionMs)
                    Unit
                }
                "favorites", "recent", "mostPlayed", "trackSnapshots", "playlists", "playlistTracks" -> emptyFlow<Any>()
                else -> error("Unexpected DAO call: ${method.name}")
            }
        } as LibraryDataDao
    }
}
