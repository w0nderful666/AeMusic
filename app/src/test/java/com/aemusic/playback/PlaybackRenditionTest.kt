package com.aemusic.playback

import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.provider.ResolvedStream
import com.aemusic.provider.STREAM_EXPIRY_SAFETY_MARGIN_MS
import com.aemusic.provider.isUsableForPlayback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRenditionTest {
    private fun trackFor(ref: PlaybackReference.Provider) = Track(
        id = TrackId(ref.mediaId),
        sourceId = ref.sourceId,
        title = "Song",
        artists = listOf(Artist("Artist")),
        album = Album("Album"),
        duration = TrackDuration.ofMilliseconds(180_000),
        artwork = ArtworkRef.Missing,
        playbackRef = ref,
    )

    @Test
    fun encodeDecodeCacheReferencePreservesPartsAndScopes() {
        val bili = PlaybackReference.Provider(MusicSourceId("bilibili"), "BV1xx411c7mD", "987654")
        val dav = PlaybackReference.Provider(MusicSourceId("webdav"), "中文/a.b:c/song.flac", "alice@cloud")
        for (ref in listOf(bili, dav)) {
            val encoded = encodeCacheReference(ref)
            assertEquals(ref, decodeCacheReference(encoded))
            val key = renditionCacheKey(trackFor(ref), ResolvedStream("https://cdn.example/s", mimeType = "audio/flac", bitrate = 900_000))
            assertEquals(ref, physicalCacheReference(key))
            assertEquals(ref, physicalCacheReference("$key:offline"))
        }
    }

    @Test
    fun renditionCacheKeySeparatesDifferentBitratesAndUnknownBitrateUris() {
        val ref = PlaybackReference.Provider(MusicSourceId("netease"), "186016")
        val track = trackFor(ref)
        val k128 = renditionCacheKey(track, ResolvedStream("https://cdn/128", mimeType = "audio/mpeg", bitrate = 128_000))
        val k320 = renditionCacheKey(track, ResolvedStream("https://cdn/320", mimeType = "audio/mpeg", bitrate = 320_000))
        val kUnknownA = renditionCacheKey(track, ResolvedStream("https://cdn/a", mimeType = "audio/mp4"))
        val kUnknownB = renditionCacheKey(track, ResolvedStream("https://cdn/b", mimeType = "audio/mp4"))
        assertNotEquals(k128, k320)
        assertNotEquals(kUnknownA, kUnknownB)
    }

    @Test
    fun cachedRenditionOrderPrefersHighestQualityLosslessOverLowBitrateOffline() {
        val lowOffline = ResolvedStream("aemusic-cache://1", mimeType = "audio/mpeg", bitrate = 128_000, cacheKey = "k1:offline")
        val flac = ResolvedStream("aemusic-cache://2", mimeType = "audio/flac", codec = "flac", bitrate = 920_000, qualityLabel = "SQ Lossless", cacheKey = "k2")
        assertTrue(cachedRenditionOrder.compare(flac, lowOffline) > 0)
    }

    @Test
    fun streamExpiryBoundaryRespectsSafetyMargin() {
        val now = 1_000_000L
        assertTrue(ResolvedStream("https://cdn/a", expiresAtEpochMs = null).isUsableForPlayback(now))
        assertTrue(ResolvedStream("https://cdn/a", expiresAtEpochMs = now + STREAM_EXPIRY_SAFETY_MARGIN_MS + 1_000L).isUsableForPlayback(now))
        assertFalse(ResolvedStream("https://cdn/a", expiresAtEpochMs = now + STREAM_EXPIRY_SAFETY_MARGIN_MS).isUsableForPlayback(now))
        assertFalse(ResolvedStream("https://cdn/a", expiresAtEpochMs = now - 1L).isUsableForPlayback(now))
    }
}
