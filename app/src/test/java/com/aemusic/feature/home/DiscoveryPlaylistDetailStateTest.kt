package com.aemusic.feature.home

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.netease.OnlinePlaylistDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryPlaylistDetailStateTest {
    @Test
    fun initialFailureRetainsRequestedPlaylistIdForRetry() {
        val loading = beginPlaylistDetailLoad(HomeDiscoveryUiState(), playlistId = "pl-100")
        assertEquals("pl-100", loading.requestedPlaylistId)
        assertTrue(loading.isDetailLoading)
        assertNull(loading.selectedPlaylistDetail)

        val failed = finishPlaylistDetailLoad(
            current = loading,
            playlistId = "pl-100",
            result = ProviderResult.Failure(ProviderFailure.Network(null)),
        )
        assertEquals("pl-100", failed.requestedPlaylistId)
        assertFalse(failed.isDetailLoading)
        assertNotNull(failed.detailError)
        assertNull(failed.selectedPlaylistDetail)
    }

    @Test
    fun refreshingSamePlaylistPreservesTracksAcrossLoadingAndFailure() {
        val existing = sampleDetail("pl-100", "Night Vinyl")
        val initial = HomeDiscoveryUiState(
            requestedPlaylistId = "pl-100",
            selectedPlaylistDetail = existing,
        )

        val refreshing = beginPlaylistDetailLoad(initial, playlistId = "pl-100")
        assertEquals(existing, refreshing.selectedPlaylistDetail)
        assertTrue(refreshing.isDetailLoading)
        assertNull(refreshing.detailError)

        val failedRefresh = finishPlaylistDetailLoad(
            current = refreshing,
            playlistId = "pl-100",
            result = ProviderResult.Failure(ProviderFailure.Network(null)),
        )
        assertEquals(existing, failedRefresh.selectedPlaylistDetail)
        assertFalse(failedRefresh.isDetailLoading)
        assertNotNull(failedRefresh.detailError)
    }

    @Test
    fun switchingPlaylistClearsPreviousDetailAndIgnoresStaleResponse() {
        val detailA = sampleDetail("pl-A", "Playlist A")
        val detailB = sampleDetail("pl-B", "Playlist B")
        val showingA = HomeDiscoveryUiState(
            requestedPlaylistId = "pl-A",
            selectedPlaylistDetail = detailA,
        )

        val loadingB = beginPlaylistDetailLoad(showingA, playlistId = "pl-B")
        assertEquals("pl-B", loadingB.requestedPlaylistId)
        assertNull(loadingB.selectedPlaylistDetail)

        val afterStaleA = finishPlaylistDetailLoad(
            current = loadingB,
            playlistId = "pl-A",
            result = ProviderResult.Success(detailA),
        )
        assertEquals("pl-B", afterStaleA.requestedPlaylistId)
        assertNull(afterStaleA.selectedPlaylistDetail)
        assertTrue(afterStaleA.isDetailLoading)

        val afterFreshB = finishPlaylistDetailLoad(
            current = afterStaleA,
            playlistId = "pl-B",
            result = ProviderResult.Success(detailB),
        )
        assertEquals(detailB, afterFreshB.selectedPlaylistDetail)
        assertFalse(afterFreshB.isDetailLoading)
        assertNull(afterFreshB.detailError)
    }

    private fun sampleDetail(id: String, name: String) = OnlinePlaylistDetail(
        id = id,
        name = name,
        coverUrl = "",
        description = "",
        creator = "Curator",
        playCount = 100L,
        trackCount = 1,
        tracks = listOf(
            Track(
                id = TrackId("t-$id"),
                sourceId = MusicSourceId("netease"),
                title = "Track $name",
                artists = emptyList(),
                album = null,
                duration = TrackDuration.ofMilliseconds(180_000),
                artwork = ArtworkRef.Missing,
                playbackRef = PlaybackReference.Provider(MusicSourceId("netease"), "t-$id"),
            ),
        ),
    )
}
