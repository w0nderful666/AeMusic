package com.aemusic.provider

import com.aemusic.provider.lyrics.parseTimedLyrics
import com.aemusic.provider.lyrics.lyricsMatchScore
import com.aemusic.provider.lyrics.activeLyricIndex
import com.aemusic.provider.lyrics.lyricSeekPosition
import com.aemusic.provider.lyrics.lyricsSearchSources
import com.aemusic.provider.lyrics.LyricsSource
import com.aemusic.core.model.*
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsParserTest {
    @Test
    fun parsesFractionPrecisionAndSortsLines() {
        val result = parseTimedLyrics("[01:02.3]Later\n[00:01.25]First\n[00:03.125]Third")

        assertEquals(listOf(1_250L, 3_125L, 62_300L), result.map { it.timeMs })
        assertEquals(listOf("First", "Third", "Later"), result.map { it.text })
    }

    @Test
    fun supportsMultipleTimestampsAndIgnoresMetadata() {
        val result = parseTimedLyrics("[ar:Artist]\n[00:04.00][00:08.00]Chorus")

        assertEquals(listOf(4_000L, 8_000L), result.map { it.timeMs })
        assertEquals(listOf("Chorus", "Chorus"), result.map { it.text })
    }

    @Test
    fun exactMetadataAndDurationOutrankWrongVersion() {
        val track = sampleTrack("Night Drive", 180_000)
        val exact = lyricsMatchScore(track, "Night Drive (Official Audio)", listOf("Ae Artist"), "Ae Album", 181_000)
        val live = lyricsMatchScore(track, "Night Drive Live", listOf("Ae Artist"), "Ae Album", 240_000)

        assertTrue(exact >= 85)
        assertTrue(exact > live)
    }

    @Test
    fun titleOnlyCandidateCannotBecomeAutomaticMatch() {
        val track = sampleTrack("Same Name", 200_000)
        val score = lyricsMatchScore(track, "Same Name", listOf("Another Artist"), null, null)

        assertTrue(score < 85)
    }

    @Test
    fun mergesTranslationAtSameTimestampAndKeepsInstrumentalBreak() {
        val result = parseTimedLyrics("[00:01]Original\n[00:01]译文\n[00:02]\n[00:03]Next")
        assertEquals(listOf(1_000L, 2_000L, 3_000L), result.map { it.timeMs })
        assertEquals("Original\n译文", result.first().text)
        assertEquals("", result[1].text)
    }

    @Test
    fun appliesEmbeddedOffsetAndRemovesEnhancedWordTags() {
        val result = parseTimedLyrics("[offset:250]\n[00:02.500]<00:02.500>Hello <00:03.000>world")
        assertEquals(2_250L, result.single().timeMs)
        assertEquals("Hello world", result.single().text)
    }

    @Test
    fun ignoresInvalidSecondsAndUnstampedMetadata() {
        val result = parseTimedLyrics("[ar:Artist]\n[00:72]Bad\n[00:01]Good")
        assertEquals("Good", result.single().text)
    }

    @Test
    fun delayUsesSameTimelineForHighlightingAndSeeking() {
        val lines = parseTimedLyrics("[00:01]First\n[00:02]Second")
        assertEquals(-1, activeLyricIndex(lines, 1_199, 200))
        assertEquals(0, activeLyricIndex(lines, 1_200, 200))
        assertEquals(1, activeLyricIndex(lines, 2_200, 200))
        assertEquals(2_200L, lyricSeekPosition(lines[1].timeMs, 200, 10_000))
        assertEquals(0L, lyricSeekPosition(lines[0].timeMs, -2_000, 10_000))
    }

    @Test
    fun seekClampsToTrackEndAndEarlyLyricsCanAdvance() {
        val lines = parseTimedLyrics("[00:01]First\n[00:02]Second")
        assertEquals(1, activeLyricIndex(lines, 1_800, -200))
        assertEquals(2_100L, lyricSeekPosition(2_000, 500, 2_100))
        assertEquals(-1, activeLyricIndex(emptyList(), 0))
    }

    @Test
    fun automaticSearchIncludesNeteaseForEveryAudioSource() {
        assertEquals(
            listOf(LyricsSource.Netease, LyricsSource.Qq, LyricsSource.Migu, LyricsSource.Lrclib, LyricsSource.Kugou, LyricsSource.Kuwo, LyricsSource.Custom),
            lyricsSearchSources(LyricsSource.Auto, false),
        )
        assertEquals(LyricsSource.BilibiliCc, lyricsSearchSources(LyricsSource.Auto, true).first())
        assertEquals(listOf(LyricsSource.Lrclib), lyricsSearchSources(LyricsSource.Lrclib, true))
    }

    private fun sampleTrack(title: String, durationMs: Long) = Track(
        TrackId("track"), MusicSourceId("test"), title, listOf(Artist("Ae Artist")), Album("Ae Album"),
        TrackDuration.ofMilliseconds(durationMs), ArtworkRef.Missing,
        PlaybackReference.Provider(MusicSourceId("test"), "track"),
    )
}
