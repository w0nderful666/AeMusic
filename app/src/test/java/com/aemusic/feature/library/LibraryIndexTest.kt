package com.aemusic.feature.library

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryIndexTest {
    @Test fun latinTitles_useUppercaseSection() { assertEquals('G', sectionFor(track("gee"))) }
    @Test fun nonLatinAndSymbols_useFallbackSection() { assertEquals('#', sectionFor(track("少女时代"))); assertEquals('#', sectionFor(track("2026"))) }

    @Test fun indexPointsToFirstMatchingSongAfterThePlaylistShelf() {
        val tracks = listOf("Amber", "Atlas", "Blues", "晨光").map(::track)
        assertEquals(mapOf('A' to 1, 'B' to 3, '#' to 4), librarySectionIndexes(tracks))
        assertEquals(mapOf('A' to 4, 'B' to 6, '#' to 7), librarySectionIndexes(tracks, LIBRARY_HEADER_ITEM_COUNT))
    }

    private fun track(title: String) = Track(
        TrackId(title),
        MusicSourceId.Local,
        title,
        emptyList(),
        null,
        TrackDuration.Zero,
        ArtworkRef.Missing,
        PlaybackReference.Local("content://$title"),
    )
}
