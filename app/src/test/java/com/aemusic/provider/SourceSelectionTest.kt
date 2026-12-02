package com.aemusic.provider

import com.aemusic.core.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSelectionTest {
    @Test fun exactArtistTitleAndDurationAreHighConfidence() {
        val expected = track("晴天", "周杰伦", 269_000)
        val candidate = track("晴天 Official Audio", "周杰伦", 270_000)
        assertTrue(sourceMatchScore(expected, candidate) >= SourceSelectionEngine.HIGH_CONFIDENCE_SCORE)
    }

    @Test fun liveCoverWithWrongDurationCannotAutoMatch() {
        val expected = track("晴天", "周杰伦", 269_000)
        val candidate = track("晴天 Live 翻唱", "其他歌手", 330_000)
        assertTrue(sourceMatchScore(expected, candidate) < SourceSelectionEngine.HIGH_CONFIDENCE_SCORE)
    }

    @Test fun assessNonOriginalReasons_detectsCoverLiveRemixInstrumentalSpeedArtistAndDuration() {
        val expected = track("晴天", "周杰伦", 269_000L)

        val coverReasons = assessNonOriginalReasons(expected, track("晴天 (吉他翻唱 Cover)", "路人歌手", 269_000L))
        assertTrue(NonOriginalReason.Cover in coverReasons)
        assertTrue(NonOriginalReason.ArtistMismatch in coverReasons)

        val liveRemixReasons = assessNonOriginalReasons(expected, track("晴天 (Live Remix)", "周杰伦", 269_000L))
        assertTrue(NonOriginalReason.Live in liveRemixReasons)
        assertTrue(NonOriginalReason.Remix in liveRemixReasons)

        val instSpeedReasons = assessNonOriginalReasons(expected, track("晴天 伴奏 Sped Up", "周杰伦", 269_000L))
        assertTrue(NonOriginalReason.Instrumental in instSpeedReasons)
        assertTrue(NonOriginalReason.SpeedMod in instSpeedReasons)

        val durationReasons = assessNonOriginalReasons(expected, track("晴天", "周杰伦", 300_000L))
        assertEquals(setOf(NonOriginalReason.DurationMismatch), durationReasons)
    }

    @Test fun assessNonOriginalReasons_allowsBilibiliUploaderWhenOriginalArtistMentionedInTitle() {
        val expected = track("晴天", "周杰伦", 269_000L)
        val bili = Track(
            id = TrackId("BV1test"),
            sourceId = MusicSourceId("bilibili"),
            title = "【Hi-Res无损】晴天 - 周杰伦 官方音频",
            artists = listOf(Artist("音乐搬运UP主")),
            album = null,
            duration = TrackDuration.ofMilliseconds(269_500L),
            artwork = ArtworkRef.Missing,
            playbackRef = PlaybackReference.Provider(MusicSourceId("bilibili"), "BV1test"),
        )
        val reasons = assessNonOriginalReasons(expected, bili)
        assertTrue("Expected empty non-original reasons, got $reasons", reasons.isEmpty())
    }

    @Test fun findBestReplacement_prefersCleanOriginalOverSuspectedCover() = runBlocking {
        val expected = track("晴天", "周杰伦", 269_000L)
        val coverProvider = object : SearchProvider, StreamProvider {
            override val descriptor = ProviderDescriptor(MusicSourceId("migu"), "Migu", ProviderCapabilities(true, true, false))
            override suspend fun search(query: String, limit: Int) = ProviderResult.Success(
                listOf(
                    Track(
                        id = TrackId("cover-1"),
                        sourceId = descriptor.id,
                        title = "晴天 (翻唱 Cover)",
                        artists = listOf(Artist("路人")),
                        album = null,
                        duration = TrackDuration.ofMilliseconds(269_000L),
                        artwork = ArtworkRef.Missing,
                        playbackRef = PlaybackReference.Provider(descriptor.id, "cover-1"),
                    ),
                ),
            )
            override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality) =
                ProviderResult.Success(ResolvedStream("https://example.test/cover.flac", bitrate = 900_000L, codec = "flac", qualityLabel = "FLAC"))
        }
        val studioProvider = object : SearchProvider, StreamProvider {
            override val descriptor = ProviderDescriptor(MusicSourceId("qq"), "QQ", ProviderCapabilities(true, true, false))
            override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> {
                delay(20L)
                return ProviderResult.Success(
                    listOf(
                        Track(
                            id = TrackId("studio-1"),
                            sourceId = descriptor.id,
                            title = "晴天",
                            artists = listOf(Artist("周杰伦")),
                            album = null,
                            duration = TrackDuration.ofMilliseconds(269_000L),
                            artwork = ArtworkRef.Missing,
                            playbackRef = PlaybackReference.Provider(descriptor.id, "studio-1"),
                        ),
                    ),
                )
            }
            override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality) =
                ProviderResult.Success(ResolvedStream("https://example.test/studio.mp3", bitrate = 320_000L, qualityLabel = "HQ 320k"))
        }

        val engine = SourceSelectionEngine(ProviderRegistry(listOf(coverProvider, studioProvider)))
        val winner = withTimeout(1_500L) {
            engine.findBestReplacement(expected, quality = StreamQuality.High, graceWindowMs = 150L)
        }
        assertEquals("qq", winner?.track?.sourceId?.value)
        assertFalse(winner?.isSuspectedNonOriginal ?: true)
    }

    private fun track(title: String, artist: String, duration: Long) = Track(
        TrackId("$title:$artist:$duration"), MusicSourceId("netease"), title, listOf(Artist(artist)), null,
        TrackDuration.ofMilliseconds(duration), ArtworkRef.Missing, PlaybackReference.Provider(MusicSourceId("netease"), title),
    )
}
