package com.aemusic.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackedPlaylistPolicyTest {
    private val playlists = listOf(
        TrackedPlaylist("a", "netease", "A"),
        TrackedPlaylist("b", "bilibili", "B"),
        TrackedPlaylist("c", "netease", "C"),
    )

    @Test fun movesPlaylistWithinBounds() {
        assertEquals(listOf("b", "a", "c"), reorderTracked(playlists, "netease", "a", 1).map { it.id })
        assertEquals(listOf("a", "c", "b"), reorderTracked(playlists, "netease", "c", -1).map { it.id })
    }

    @Test fun boundaryAndUnknownMovesAreNoOps() {
        assertEquals(playlists, reorderTracked(playlists, "netease", "a", -1))
        assertEquals(playlists, reorderTracked(playlists, "netease", "missing", 1))
    }

    @Test fun metadataRemovalAndReorderingPreserveSameIdOnAnotherSource() {
        val netease = TrackedPlaylist("123", "netease", "NetEase", coverUrl = "https://fixture.test/n.jpg")
        val bilibili = TrackedPlaylist("123", "bilibili", "Bilibili", coverUrl = "https://fixture.test/b.jpg")
        val current = listOf(netease, bilibili)
        val updated = updateTrackedMetadata(current, "bilibili", "123", title = "New B", trackCount = 9)
        assertEquals(netease, updated.first())
        assertEquals(bilibili.copy(title = "New B", trackCount = 9), updated.last())
        assertEquals(listOf(netease), removeTrackedPlaylist(current, "bilibili", "123"))
        assertEquals(listOf(bilibili, netease), reorderTracked(current, "bilibili", "123", -1))
        assertEquals(current, reorderTracked(current, "unknown", "123", 1))
    }
}
