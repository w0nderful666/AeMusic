package com.aemusic.core.data

import com.aemusic.core.database.key
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistSortAndVisitPolicyTest {
    private fun track(
        id: String,
        title: String,
        artist: String = "Artist",
        source: String = "netease",
        artwork: ArtworkRef = ArtworkRef.Missing,
    ): Track = Track(
        id = TrackId(id),
        sourceId = MusicSourceId(source),
        title = title,
        artists = listOf(Artist(artist)),
        album = null,
        duration = TrackDuration.ofMilliseconds(180_000),
        artwork = artwork,
        playbackRef = PlaybackReference.Provider(MusicSourceId(source), id),
    )

    @Test
    fun sortPlaylistTracks_handlesAllModesAndAliases() {
        val t1 = track("1", "晴天", artist = "周杰伦")
        val t2 = track("2", "夜曲", artist = "周杰伦")
        val t3 = track("3", "Blue", artist = "Aimer")
        val tracks = listOf(t1, t2, t3)
        val orgState = TrackOrganizationState(
            aliases = mapOf(
                encodeTrackOrgKey(t2.key()) to TrackAliasEntry("Aloha", 1L),
            ),
        )
        val addedAt = mapOf(
            t1.key() to 100L,
            t2.key() to 300L,
            t3.key() to 200L,
        )

        assertEquals(listOf(t1, t2, t3), sortPlaylistTracks(tracks, PlaylistSortMode.Default, orgState, addedAt))
        assertEquals(listOf(t2, t3, t1), sortPlaylistTracks(tracks, PlaylistSortMode.TitleAsc, orgState, addedAt))
        assertEquals(listOf(t3, t2, t1), sortPlaylistTracks(tracks, PlaylistSortMode.ArtistAsc, orgState, addedAt))
        assertEquals(listOf(t2, t3, t1), sortPlaylistTracks(tracks, PlaylistSortMode.TimeDesc, orgState, addedAt))
        assertEquals(listOf(t1, t3, t2), sortPlaylistTracks(tracks, PlaylistSortMode.TimeAsc, orgState, addedAt))
    }

    @Test
    fun sortByFrequentVisits_ordersByCountThenRecencyThenOriginalOrder() {
        val visits = mapOf(
            "b" to PlaylistVisitStat(count = 5, lastVisitedAtMs = 100L),
            "c" to PlaylistVisitStat(count = 5, lastVisitedAtMs = 200L),
            "d" to PlaylistVisitStat(count = 2, lastVisitedAtMs = 999L),
        )
        val items = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("c", "b", "d", "a", "e"), sortByFrequentVisits(items, { it }, visits))
    }

    @Test
    fun firstValidTrackArtwork_picksOverrideOrFirstNonMissingTrackArt() {
        val noArt = track("1", "NoArt")
        val valid = track("2", "WithArt", artwork = ArtworkRef.Reference("https://img.test/2.jpg"))
        val third = track("3", "AlsoArt", artwork = ArtworkRef.Reference("https://img.test/3.jpg"))

        assertEquals(
            ArtworkRef.Reference("https://img.test/2.jpg"),
            firstValidTrackArtwork(listOf(noArt, valid, third), emptyMap(), TrackOrganizationState()),
        )
        assertEquals(
            ArtworkRef.Reference("content://override/1"),
            firstValidTrackArtwork(
                listOf(noArt, valid),
                mapOf(noArt.key() to "content://override/1"),
                TrackOrganizationState(),
            ),
        )
        assertEquals(
            ArtworkRef.Missing,
            firstValidTrackArtwork(listOf(noArt), emptyMap(), TrackOrganizationState()),
        )
    }
}
