package com.aemusic.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackedPlaylistMergeTest {
    @Test fun cloudMergePreservesManualOrderAndAddsOnlyNewLists() {
        val first = TrackedPlaylist("2", "netease", "Second", pinnedAtEpochMs = 2)
        val second = TrackedPlaylist("1", "netease", "First", pinnedAtEpochMs = 1)
        val fresh = TrackedPlaylist("3", "netease", "New", pinnedAtEpochMs = 3)
        val result = mergeTrackedPlaylists(listOf(first, second), listOf(second.copy(title = "Updated"), fresh))
        assertEquals(listOf("2", "1", "3"), result.map { it.id })
        assertEquals("Updated", result[1].title)
    }

    @Test fun sameRemoteIdFromDifferentSourcesDoesNotEraseLocalPlaylist() {
        val netease = TrackedPlaylist("same", "netease", "NetEase")
        val bilibili = TrackedPlaylist("same", "bilibili", "Bilibili")
        assertEquals(listOf(netease, bilibili), mergeTrackedPlaylists(listOf(netease), listOf(bilibili, bilibili)))
    }
}
