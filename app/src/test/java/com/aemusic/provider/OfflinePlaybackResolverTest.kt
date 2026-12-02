package com.aemusic.provider

import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OfflinePlaybackResolverTest {
    private val reference = PlaybackReference.Provider(MusicSourceId("fixture"), "song")
    @Test fun completeOfflineCacheBypassesProviderEvenIfLinkExpired() = runBlocking {
        val provider = FixtureProvider()
        val cached = ResolvedStream("aemusic-cache://song", cacheKey = "stable-key")
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { cached }
        assertEquals(ProviderResult.Success(cached), resolver.resolve(reference))
        assertEquals(0, provider.calls)
    }
    @Test fun missingCacheFallsBackAndPreservesRequestedQuality() = runBlocking {
        val provider = FixtureProvider()
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { null }
        assertTrue(resolver.resolve(reference, StreamQuality.Lossless) is ProviderResult.Success)
        assertEquals(1, provider.calls)
        assertEquals(StreamQuality.Lossless, provider.quality)
    }
    @Test fun standardQualityKeepsCompleteCachePriority() = runBlocking {
        val provider = FixtureProvider()
        val cached = ResolvedStream("aemusic-cache://song", cacheKey = "stable-key")
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { cached }
        assertEquals(ProviderResult.Success(cached), resolver.resolve(reference, StreamQuality.Standard))
        assertEquals(0, provider.calls)
    }
    @Test fun higherDefaultQualityNeverDelaysACompleteCachedTrack() = runBlocking {
        listOf(StreamQuality.High, StreamQuality.Lossless).forEach { quality ->
            val provider = FixtureProvider()
            val cached = ResolvedStream("aemusic-cache://standard", cacheKey = "standard", bitrate = 128_000)
            val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { cached }
            val result = resolver.resolve(reference, quality)
            assertEquals(ProviderResult.Success(cached), result)
            assertEquals(0, provider.calls)
        }
    }
    @Test fun continuingSavedTrackUsesCompleteCacheWithHighOrLosslessDefault() = runBlocking {
        val provider = FixtureProvider()
        val cached = ResolvedStream("aemusic-cache://standard", cacheKey = "standard", bitrate = 128_000)
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { cached }
        for (quality in listOf(StreamQuality.High, StreamQuality.Lossless)) {
            assertEquals(ProviderResult.Success(cached), resolver.resolve(reference, quality))
        }
        assertEquals(0, provider.calls)
    }
    @Test fun continuingSavedTrackWithoutCompleteCacheKeepsRequestedQuality() = runBlocking {
        val provider = FixtureProvider()
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { null }
        assertTrue(resolver.resolve(reference, StreamQuality.Lossless) is ProviderResult.Success)
        assertEquals(StreamQuality.Lossless, provider.quality)
    }
    @Test fun localFilesDoNotConsultProviderOrOfflineIndex() = runBlocking {
        val resolver = PlaybackResolver(ProviderRegistry(emptyList())) { error("Local files must not query the cache index") }
        assertEquals(ProviderResult.Success(ResolvedStream("content://fixture")), resolver.resolve(PlaybackReference.Local("content://fixture")))
    }
    @Test fun cancellationDoesNotTriggerNetworkFallback() = runBlocking {
        val provider = FixtureProvider()
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { throw CancellationException() }
        try { resolver.resolve(reference); fail("Expected cancellation") } catch (_: CancellationException) { }
        assertEquals(0, provider.calls)
    }
    @Test fun explicitQualityChangeCanRefreshInsteadOfReusingLowerCachedQuality() = runBlocking {
        val provider = FixtureProvider()
        val cached = ResolvedStream("aemusic-cache://standard", cacheKey = "standard")
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { cached }
        val result = resolver.resolve(reference, StreamQuality.Lossless, preferCached = false)
        assertEquals(ProviderResult.Success(ResolvedStream("https://fixture.test/audio")), result)
        assertEquals(StreamQuality.Lossless, provider.quality)
        assertEquals(1, provider.calls)
    }
    @Test fun explicitQualityChangeStillFallsBackToCompleteCacheWhenOffline() = runBlocking {
        val provider = FixtureProvider().apply { response = ProviderResult.Failure(ProviderFailure.Network(null)) }
        val cached = ResolvedStream("aemusic-cache://standard", cacheKey = "standard")
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { cached }
        assertEquals(
            ProviderResult.Success(cached.copy(cacheFallbackReason = ProviderFailure.Network(null))),
            resolver.resolve(reference, StreamQuality.Lossless, preferCached = false),
        )
        assertEquals(1, provider.calls)
    }
    @Test fun cacheFallbackPreservesActualQualityAndExplainsAuthenticationFailure() = runBlocking {
        val failure = ProviderFailure.Authentication("fixture session expired")
        val provider = FixtureProvider().apply { response = ProviderResult.Failure(failure) }
        val cached = ResolvedStream(
            "aemusic-cache://standard", cacheKey = "standard", bitrate = 128_000,
            qualityLabel = "Standard AAC",
        )
        val resolver = PlaybackResolver(ProviderRegistry(listOf(provider))) { cached }
        assertEquals(
            ProviderResult.Success(cached.copy(cacheFallbackReason = failure)),
            resolver.resolve(reference, StreamQuality.Lossless, preferCached = false),
        )
        assertEquals(StreamQuality.Lossless, provider.quality)
    }
    private class FixtureProvider : StreamProvider {
        override val descriptor = ProviderDescriptor(MusicSourceId("fixture"), "Fixture", ProviderCapabilities(false, true, false))
        var calls = 0
        var quality: StreamQuality? = null
        var response: ProviderResult<ResolvedStream> = ProviderResult.Success(ResolvedStream("https://fixture.test/audio"))
        override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> {
            calls++; this.quality = quality
            return response
        }
    }
}
