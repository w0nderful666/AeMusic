package com.aemusic.provider

import com.aemusic.core.data.coverMatchScore
import com.aemusic.core.data.effectiveArtwork
import com.aemusic.core.data.normalizeCoverUrl
import com.aemusic.core.data.upgradeItunesCoverUrl
import com.aemusic.core.database.key
import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.playback.shouldStartBackgroundPreload
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.lyrics.parseTimedLyrics
import com.aemusic.provider.netease.mergeBilingualLrc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesCoverAndPreloadTest {
    private fun sampleTrack(
        title: String = "七里香",
        artist: String = "周杰伦",
        album: String? = "七里香",
        sourceId: MusicSourceId = MusicSourceId("netease"),
        id: String = "1",
    ) = Track(
        id = TrackId(id),
        sourceId = sourceId,
        title = title,
        artists = if (artist.isBlank()) emptyList() else listOf(Artist(artist)),
        album = album?.let(::Album),
        duration = TrackDuration.ofMilliseconds(240_000L),
        artwork = ArtworkRef.Reference("https://example.com/orig.jpg"),
        playbackRef = PlaybackReference.Provider(sourceId, id),
    )

    @Test
    fun `bilibili anonymous playurl adds try_look and cdn sort deprioritizes pcdn and mcdn`() {
        val anonParams = BilibiliProvider.buildPlayUrlParameters("BV1test", "123", anonymous = true)
        val authedParams = BilibiliProvider.buildPlayUrlParameters("BV1test", "123", anonymous = false)
        assertEquals("1", anonParams["try_look"])
        assertNull(authedParams["try_look"])

        val sorted = BilibiliProvider.sortCdnCandidates(
            listOf(
                "https://upos-sz-estgoss.bilivideo.com:8082/test.m4s",
                "https://cn-gd-pcdn.bilivideo.com/test.m4s",
                "https://upos-sz-mirrorali.bilivideo.com/test.m4s",
            ),
        )
        assertEquals("https://upos-sz-mirrorali.bilivideo.com/test.m4s", sorted.first())
        assertTrue(sorted.last().contains(":8082") || sorted.last().contains("pcdn"))
    }

    @Test
    fun `mergeBilingualLrc combines matching timestamps cleanly for timed lyrics parser`() {
        val orig = "[00:12.34]Hello world\n[00:20.00]Second line"
        val trans = "[00:12.340]你好世界\n[00:20.00]//"
        val merged = mergeBilingualLrc(orig, trans).orEmpty()
        val parsed = parseTimedLyrics(merged)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].text.contains("Hello world"))
        assertTrue(parsed[0].text.contains("你好世界"))
        assertEquals("Second line", parsed[1].text)
    }

    @Test
    fun `searchRelevance cleans bracketed titles and penalizes unintended dj or cover noise`() {
        val clean = sampleTrack("【Hi-Res】晴天 (Live现场版)", "周杰伦")
        assertTrue(searchRelevance(clean, "晴天") >= 75)

        val official = sampleTrack("晴天", "周杰伦")
        val djVersion = sampleTrack("晴天 (DJ版)", "某DJ")
        assertTrue(searchRelevance(official, "晴天") > searchRelevance(djVersion, "晴天"))
        assertEquals(0, searchRelevance(sampleTrack("七里香", "周杰伦"), "七里香 陈奕迅"))
    }

    @Test
    fun `source selection builds cleaned fallback queries when raw title differs`() {
        val noisyBili = sampleTrack(
            title = "【无损音质】七里香 - 周杰伦 [Official MV]",
            artist = "音乐搬运UP主",
            sourceId = MusicSourceId("bilibili"),
            id = "BV123",
        )
        val primary = SourceSelectionEngine.defaultQuery(noisyBili)
        val fallbacks = SourceSelectionEngine.fallbackQueries(noisyBili, primary)
        assertTrue(fallbacks.isNotEmpty())
        assertTrue(fallbacks.any { it.contains("七里香") })
    }

    @Test
    fun `cover art helpers upgrade urls score candidates and resolve effective artwork override`() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/600x600bb.jpg",
            upgradeItunesCoverUrl("http://is1-ssl.mzstatic.com/image/thumb/Music/v4/100x100bb.jpg"),
        )
        assertNull(normalizeCoverUrl("not-a-url"))

        val track = sampleTrack("七里香", "周杰伦", "七里香")
        val exactScore = coverMatchScore(track, "七里香", "周杰伦", "七里香", sourceBonus = 4)
        val mismatchScore = coverMatchScore(track, "浮夸", "陈奕迅", "U87", sourceBonus = 0)
        assertTrue(exactScore > mismatchScore)

        val overridden = track.effectiveArtwork(mapOf(track.key() to "https://cdn.example.com/custom.jpg"))
        assertEquals(ArtworkRef.Reference("https://cdn.example.com/custom.jpg"), overridden)
    }

    @Test
    fun `background preload starts only when track is actively playing without buffering or error`() {
        assertTrue(shouldStartBackgroundPreload(hasTrack = true, isPlaying = true, isBuffering = false, hasError = false))
        assertFalse(shouldStartBackgroundPreload(hasTrack = false, isPlaying = true, isBuffering = false, hasError = false))
        assertFalse(shouldStartBackgroundPreload(hasTrack = true, isPlaying = false, isBuffering = false, hasError = false))
        assertFalse(shouldStartBackgroundPreload(hasTrack = true, isPlaying = true, isBuffering = true, hasError = false))
        assertFalse(shouldStartBackgroundPreload(hasTrack = true, isPlaying = true, isBuffering = false, hasError = true))
    }
}
