package com.aemusic.playback

import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CachedSongInventoryTest {
    private fun song(account: String = "account") = PlaybackReference.Provider(MusicSourceId("webdav"), "Album/Song.flac", account)

    @Test fun completeAndStreamingRenditionsCountTheirRealPhysicalBytesOncePerSong() {
        val result = aggregateCachedSongs(listOf(CachedSong(song(), 1_000, true), CachedSong(song(), 200, false)))
        assertEquals(1, result.size)
        assertEquals(1_200L, result.single().cachedBytes)
        assertTrue(result.single().complete)
    }

    @Test fun partialCopiesNeverBecomeAnOfflineSongByAddingTheirSizes() {
        val result = aggregateCachedSongs(listOf(CachedSong(song(), 500, false), CachedSong(song(), 500, false)))
        assertFalse(result.single().complete)
        assertEquals(1_000L, result.single().cachedBytes)
    }

    @Test fun sameFilenameUnderDifferentAccountsRemainsSeparatelyManageable() {
        val first = song("first")
        val second = song("second")
        val result = aggregateCachedSongs(listOf(CachedSong(first, 1_000, true), CachedSong(second, 300, false), CachedSong(first, 0, false)))
        assertEquals(2, result.size)
        assertEquals(first, result.first().reference)
        assertEquals(1_000L, result.first().cachedBytes)
        assertEquals(second, result.last().reference)
    }
}
