package com.aemusic.core.data

import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

class TrackDeduplicationEngineTest {
    private fun track(
        source: String,
        id: String,
        title: String,
        artists: List<String> = listOf("周杰伦"),
        durationMs: Long = 269_000L,
        album: String? = "叶惠美",
    ): Track {
        val ref = if (source == "local") {
            PlaybackReference.Local("content://media/external/audio/media/$id")
        } else {
            PlaybackReference.Provider(MusicSourceId(source), id)
        }
        return Track(
            id = TrackId(id),
            sourceId = MusicSourceId(source),
            title = title,
            artists = artists.map(::Artist),
            album = album?.let(::Album),
            duration = TrackDuration.ofMilliseconds(durationMs),
            artwork = ArtworkRef.Missing,
            playbackRef = ref,
        )
    }

    @Test
    fun `matches local FLAC and online copy with High confidence and puts local first`() {
        val online = track("netease", "186016", "晴天 (Official Audio)", listOf("周杰伦"), 269_500L)
        val local = track("local", "1042", "晴天", listOf("Jay Chou", "周杰伦"), 269_000L)
        val bili = track("bilibili", "BV1xx", "【4K Hi-Res】晴天", listOf("周杰伦"), 270_200L)

        val suggestions = findDuplicateTrackSuggestions(listOf(online, local, bili), TrackOrganizationState())
        assertEquals(1, suggestions.size)
        val suggestion = suggestions.single()
        assertEquals(DuplicateConfidence.High, suggestion.confidence)
        assertTrue(suggestion.hasLocalSource)
        assertEquals("local", suggestion.primary.sourceId.value)
        assertEquals(3, suggestion.members.size)
    }

    @Test
    fun `version guards never auto-merge studio with live instrumental remix cover or sped up`() {
        val studio = track("local", "1", "稻香", listOf("周杰伦"), 223_000L)
        val live = track("netease", "2", "稻香 (Live)", listOf("周杰伦"), 224_000L)
        val instrumental = track("qq", "3", "稻香 (伴奏)", listOf("周杰伦"), 223_000L)
        val remix = track("bilibili", "4", "稻香 (DJ Remix)", listOf("周杰伦"), 223_500L)
        val cover = track("bilibili", "5", "稻香 (翻唱)", listOf("周杰伦"), 223_000L)
        val spedUp = track("netease", "6", "稻香 (Sped Up)", listOf("周杰伦"), 223_000L)

        val suggestions = findDuplicateTrackSuggestions(
            listOf(studio, live, instrumental, remix, cover, spedUp),
            TrackOrganizationState(),
        )
        assertTrue("Expected zero cross-version suggestions, got $suggestions", suggestions.isEmpty())
    }

    @Test
    fun `artist contradiction and excessive duration mismatch are rejected`() {
        val jay = track("local", "1", "晴天", listOf("周杰伦"), 269_000L)
        val coverArtist = track("netease", "2", "晴天", listOf("林俊杰"), 269_000L)
        val durationMismatch = track("qq", "3", "晴天", listOf("周杰伦"), 285_000L)

        val suggestions = findDuplicateTrackSuggestions(
            listOf(jay, coverArtist, durationMismatch),
            TrackOrganizationState(),
        )
        assertTrue(suggestions.isEmpty())
    }

    @Test
    fun `missing artist with close duration yields Medium confidence while missing both is rejected`() {
        val local = track("local", "10", "夜曲", listOf("周杰伦"), 226_000L)
        val unknownArtistClose = track("bilibili", "BV9", "夜曲", listOf("Unknown artist"), 227_000L)
        val suggestions = findDuplicateTrackSuggestions(listOf(local, unknownArtistClose), TrackOrganizationState())
        assertEquals(1, suggestions.size)
        assertEquals(DuplicateConfidence.Medium, suggestions.single().confidence)

        val noArtistA = track("local", "11", "神秘曲", emptyList(), 0L)
        val noArtistB = track("netease", "12", "神秘曲", listOf("未知艺人"), 0L)
        assertTrue(findDuplicateTrackSuggestions(listOf(noArtistA, noArtistB), TrackOrganizationState()).isEmpty())
    }

    @Test
    fun `already merged and dismissed suggestions are excluded cleanly`() {
        val a = track("local", "1", "七里香", listOf("周杰伦"), 299_000L)
        val b = track("netease", "2", "七里香", listOf("周杰伦"), 299_500L)

        val initial = findDuplicateTrackSuggestions(listOf(a, b), TrackOrganizationState())
        assertEquals(1, initial.size)
        val sig = initial.single().signature

        val afterDismiss = findDuplicateTrackSuggestions(
            listOf(a, b),
            TrackOrganizationState(dismissedSuggestions = setOf(sig)),
        )
        assertTrue(afterDismiss.isEmpty())

        val (mergedState, _) = applyMergeTracks(TrackOrganizationState(), a, b, nowMs = 100L)
        val afterMerge = findDuplicateTrackSuggestions(listOf(a, b), mergedState)
        assertTrue(afterMerge.isEmpty())
    }

    @Test
    fun `v1 backup JSON without dismissedSuggestions deserializes cleanly`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val legacyJson = """
            {
              "schemaVersion": 1,
              "aliases": {},
              "mergeGroups": [],
              "playlistCovers": {},
              "playlistOrder": []
            }
        """.trimIndent()
        val decoded = json.decodeFromString<TrackOrganizationBackup>(legacyJson)
        assertTrue(decoded.dismissedSuggestions.isEmpty())
        assertFalse(decoded.schemaVersion != 1)
    }

    @Test
    fun `scanning 1000 tracks completes quickly within 500ms`() {
        val library = buildList {
            repeat(500) { idx ->
                add(track("local", "loc_$idx", "Song Title $idx", listOf("Artist $idx"), 200_000L + idx * 100L))
                add(track("netease", "ne_$idx", "Song Title $idx", listOf("Artist $idx"), 200_400L + idx * 100L))
            }
        }
        var results: List<DuplicateSuggestion> = emptyList()
        val elapsedMs = measureTimeMillis {
            results = findDuplicateTrackSuggestions(library, TrackOrganizationState(), maxGroups = 500)
        }
        assertEquals(500, results.size)
        assertTrue("Expected < 500ms for 1000 tracks, took ${elapsedMs}ms", elapsedMs < 500L)
    }
}
