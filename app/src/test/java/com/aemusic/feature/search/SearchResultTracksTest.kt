package com.aemusic.feature.search

import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.feature.library.LibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchResultTracksTest {
    @Test
    fun onlineSearchResultsRemainAvailableWithoutLocalMusicPermission() {
        val onlineTrack = track("online", "song")

        assertEquals(
            listOf(onlineTrack),
            searchResultTracks(LibraryUiState.PermissionRequired, listOf(onlineTrack), "song", setOf("online")),
        )
    }

    @Test
    fun mixedSearchShowsPartialOnlineResultsWhileLocalLibraryIsUnavailable() {
        val onlineTrack = track("online", "song")
        val localStates = listOf(LibraryUiState.Loading, LibraryUiState.PermissionRequired, LibraryUiState.Error("unavailable"))

        localStates.forEach { state ->
            assertEquals(
                listOf(onlineTrack),
                searchResultTracks(state, listOf(onlineTrack), "song", setOf("local", "online")),
            )
        }
    }

    @Test
    fun mixedSearchMatchesLocalMetadataAndKeepsLocalResultsBeforeOnlineResults() {
        val byTitle = track("local", "SONG title")
        val byArtist = track("local", "other title").copy(artists = listOf(Artist("song artist")))
        val byAlbum = track("local", "another title").copy(album = Album("song album"))
        val unmatched = track("local", "unmatched")
        val onlineTrack = track("online", "song")

        assertEquals(
            listOf(byTitle, byArtist, byAlbum, onlineTrack),
            searchResultTracks(
                LibraryUiState.Content(listOf(byTitle, byArtist, byAlbum, unmatched)),
                listOf(onlineTrack, onlineTrack),
                "song",
                setOf("local", "online"),
            ),
        )
    }

    @Test
    fun changingSourcesImmediatelyHidesResultsFromDeselectedSources() {
        val localTrack = track("local", "song")
        val onlineTrack = track("online", "song")

        assertEquals(
            listOf(localTrack),
            searchResultTracks(LibraryUiState.Content(listOf(localTrack)), listOf(onlineTrack), "song", setOf("local")),
        )
        assertEquals(
            listOf(onlineTrack),
            searchResultTracks(LibraryUiState.Content(listOf(localTrack)), listOf(onlineTrack), "song", setOf("online")),
        )
    }

    @Test
    fun emptyQueryDoesNotDisplayStaleSearchResults() {
        val onlineTrack = track("online", "song")

        assertEquals(
            emptyList<Track>(),
            searchResultTracks(LibraryUiState.Empty, listOf(onlineTrack), " ", setOf("online")),
        )
    }

    private fun track(source: String, title: String) = Track(
        id = TrackId(title),
        sourceId = MusicSourceId(source),
        title = title,
        artists = emptyList(),
        album = null,
        duration = TrackDuration.Zero,
        artwork = ArtworkRef.Missing,
        playbackRef = PlaybackReference.Provider(MusicSourceId(source), title),
    )
}
