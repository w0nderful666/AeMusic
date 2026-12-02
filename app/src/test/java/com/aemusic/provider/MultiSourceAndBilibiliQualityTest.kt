package com.aemusic.provider

import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.lyrics.LyricsSource
import com.aemusic.provider.lyrics.lyricsSearchSources
import com.aemusic.provider.migu.MiguFormat
import com.aemusic.provider.migu.MiguProvider
import com.aemusic.provider.migu.orderMiguFormats
import com.aemusic.provider.migu.parseMiguSearchTrack
import com.aemusic.provider.netease.mergeBilingualLrc
import com.aemusic.provider.qq.QqMusicProvider
import com.aemusic.provider.qq.decodeQqLyricEntities
import com.aemusic.provider.qq.parseQqSearchTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiSourceAndBilibiliQualityTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `bilibili playurl includes qn 127 for high or lossless and 64 for standard`() {
        val highAnon = BilibiliProvider.buildPlayUrlParameters("BV1test", "123", anonymous = true, quality = StreamQuality.High)
        val stdAnon = BilibiliProvider.buildPlayUrlParameters("BV1test", "123", anonymous = true, quality = StreamQuality.Standard)
        val losslessAuthed = BilibiliProvider.buildPlayUrlParameters("BV1test", "123", anonymous = false, quality = StreamQuality.Lossless)

        assertEquals("127", highAnon["qn"])
        assertEquals("1", highAnon["try_look"])
        assertEquals("64", stdAnon["qn"])
        assertEquals("127", losslessAuthed["qn"])
        assertNull(losslessAuthed["try_look"])
    }

    @Test
    fun `bilibili cdn order prefers mirror then akamaized or bilivideo and deprioritizes pcdn mcdn`() {
        val sorted = BilibiliProvider.sortCdnCandidates(
            listOf(
                "https://cn-szbdyd.bilivideo.com/test.m4s",
                "https://upos-sz-pcdn.bilivideo.com:8082/test.m4s",
                "https://upos-hz-mirrorakam.akamaized.net/upgcxcode/test.m4s",
                "https://upos-sz-mirrorali.bilivideo.com/test.m4s",
            ),
        )
        assertEquals("https://upos-sz-mirrorali.bilivideo.com/test.m4s", sorted.first())
        assertTrue(sorted.last().contains("szbdyd") || sorted.last().contains(":8082"))
    }

    @Test
    fun `migu track parsing and quality ordering prioritize requested tier`() {
        val raw = json.parseToJsonElement(
            """
            {
              "id": "60054701934",
              "name": "晴天",
              "duration": 269,
              "singers": [{"name": "周杰伦"}],
              "albums": [{"name": "叶惠美"}],
              "imgItems": [{"img": "http://d.musicapp.migu.cn/cover.jpg"}],
              "newRateFormats": [
                {"formatType": "PQ", "url": "http://freetyst.nf.migu.cn/128.mp3"},
                {"formatType": "HQ", "url": "https://freetyst.nf.migu.cn/320.mp3"},
                {"formatType": "SQ", "url": "https://freetyst.nf.migu.cn/flac.flac"}
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val track = parseMiguSearchTrack(raw)!!
        assertEquals(MiguProvider.SOURCE, track.sourceId)
        assertEquals("60054701934", track.id.value)
        assertEquals(269_000L, track.duration.milliseconds)
        assertEquals(ArtworkRef.Reference("https://d.musicapp.migu.cn/cover.jpg"), track.artwork)

        val formats = listOf(
            MiguFormat("https://example.test/128.mp3", "PQ"),
            MiguFormat("https://example.test/320.mp3", "HQ"),
            MiguFormat("https://example.test/flac.flac", "SQ"),
        )
        assertEquals("SQ", orderMiguFormats(formats, StreamQuality.Lossless).first().formatType)
        assertEquals("HQ", orderMiguFormats(formats, StreamQuality.High).first().formatType)
        assertEquals("PQ", orderMiguFormats(formats, StreamQuality.Standard).first().formatType)
    }

    @Test
    fun `qq track parsing entity decoding and bilingual lyrics merge cleanly`() {
        val raw = json.parseToJsonElement(
            """
            {
              "songmid": "0039MnYb0qxYhV",
              "songname": "You &amp; Me",
              "singer": [{"name": "Artist&#39;s"}],
              "albumname": "Album &quot;1&quot;",
              "albummid": "000MkM SYN01",
              "interval": 215
            }
            """.trimIndent(),
        ).jsonObject
        val parsed = parseQqSearchTrack(raw)!!
        assertEquals(QqMusicProvider.SOURCE, parsed.sourceId)
        assertEquals("You & Me", parsed.title)
        assertEquals("Artist's", parsed.artists.first().name)
        assertEquals(215_000L, parsed.duration.milliseconds)

        val decoded = decodeQqLyricEntities("[00:10.00]I&apos;m fine &amp; well")
        assertEquals("[00:10.00]I'm fine & well", decoded)
        val merged = mergeBilingualLrc(decoded, "[00:10.00]我很好").orEmpty()
        assertTrue(merged.contains("I'm fine & well"))
        assertTrue(merged.contains("我很好"))
    }

    @Test
    fun `compositeCandidateRank favors 192k or lossless over 64k among confident matches`() {
        val sample = Track(
            id = TrackId("1"),
            sourceId = MusicSourceId("netease"),
            title = "晴天",
            artists = listOf(Artist("周杰伦")),
            album = Album("叶惠美"),
            duration = TrackDuration.ofMilliseconds(269_000L),
            artwork = ArtworkRef.Missing,
            playbackRef = PlaybackReference.Provider(MusicSourceId("netease"), "1"),
        )
        val low64k = SourceCandidate(
            sample,
            ResolvedStream("https://example.test/64.m4s", bitrate = 64_000L, qualityLabel = "B站 AAC · ID 30216 · 64 kbps"),
            matchScore = 82,
        )
        val high192k = SourceCandidate(
            sample,
            ResolvedStream("https://example.test/192.m4s", bitrate = 192_000L, qualityLabel = "B站 AAC · ID 30280 · 192 kbps"),
            matchScore = 80,
        )
        val lowConfidenceFlac = SourceCandidate(
            sample,
            ResolvedStream("https://example.test/noise.flac", bitrate = 900_000L, codec = "flac", qualityLabel = "FLAC"),
            matchScore = 45,
        )
        assertTrue(
            SourceSelectionEngine.compositeCandidateRank(high192k) >
                SourceSelectionEngine.compositeCandidateRank(low64k),
        )
        assertEquals(45, SourceSelectionEngine.compositeCandidateRank(lowConfidenceFlac))
    }

    @Test
    fun `searchRelevance penalizes short clips and boosts bilibili hi-res tags`() {
        fun biliTrack(title: String, durationMs: Long) = Track(
            id = TrackId("BV1test"),
            sourceId = BilibiliProvider.SOURCE,
            title = title,
            artists = listOf(Artist("音乐搬运")),
            album = Album("B站音轨"),
            duration = TrackDuration.ofMilliseconds(durationMs),
            artwork = ArtworkRef.Missing,
            playbackRef = PlaybackReference.Provider(BilibiliProvider.SOURCE, "BV1test"),
        )
        val studioFull = biliTrack("【Hi-Res无损】稻香 - 周杰伦 官方音频", 223_000L)
        val shortClip = biliTrack("稻香 片段试听", 18_000L)
        assertTrue(searchRelevance(studioFull, "稻香") > searchRelevance(shortClip, "稻香"))
        assertTrue(LyricsSource.Qq in lyricsSearchSources(LyricsSource.Auto, isBilibili = false))
        assertTrue(LyricsSource.Migu in lyricsSearchSources(LyricsSource.Auto, isBilibili = false))
    }

    @Test
    fun `findBestReplacement races fast provider without waiting for hung slow provider`(): Unit = runBlocking {
        val original = Track(
            id = TrackId("orig"),
            sourceId = MusicSourceId("netease"),
            title = "晴天",
            artists = listOf(Artist("周杰伦")),
            album = Album("叶惠美"),
            duration = TrackDuration.ofMilliseconds(269_000L),
            artwork = ArtworkRef.Missing,
            playbackRef = PlaybackReference.Provider(MusicSourceId("netease"), "orig"),
        )
        val fastProvider = object : SearchProvider, StreamProvider {
            override val descriptor = ProviderDescriptor(MusicSourceId("migu"), "Migu", ProviderCapabilities(true, true, false))
            override suspend fun search(query: String, limit: Int) = ProviderResult.Success(
                listOf(
                    original.copy(
                        id = TrackId("fast1"),
                        sourceId = descriptor.id,
                        playbackRef = PlaybackReference.Provider(descriptor.id, "fast1"),
                    ),
                ),
            )
            override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality) =
                ProviderResult.Success(ResolvedStream("https://example.test/fast.mp3", bitrate = 320_000L, qualityLabel = "HQ 320k"))
        }
        val hungGate = CompletableDeferred<Unit>()
        val hungProvider = object : SearchProvider, StreamProvider {
            override val descriptor = ProviderDescriptor(MusicSourceId("slow"), "Slow", ProviderCapabilities(true, true, false))
            override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> {
                hungGate.await()
                return ProviderResult.Success(emptyList())
            }
            override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality) =
                ProviderResult.Failure(ProviderFailure.Unavailable("never"))
        }

        val engine = SourceSelectionEngine(ProviderRegistry(listOf(fastProvider, hungProvider)))
        val winner = withTimeout(1_500L) {
            engine.findBestReplacement(original, quality = StreamQuality.High, graceWindowMs = 80L)
        }
        assertEquals("migu", winner?.track?.sourceId?.value)

        val progressive = withTimeout(1_500L) {
            engine.candidatesFlow(original).take(1).toList()
        }
        assertEquals("migu", progressive.first().first().track.sourceId.value)
        hungGate.complete(Unit)
    }
}
