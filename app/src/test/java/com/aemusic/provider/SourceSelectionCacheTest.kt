package com.aemusic.provider

import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SourceSelectionCacheTest {
    @Test fun slowSiblingDoesNotHoldBackAnAlreadyResolvedMatchOrCacheAPartialList() = runBlocking {
        val releaseSlow = CompletableDeferred<Unit>()
        val source = MusicSourceId("fixture")
        val provider = object : SearchProvider, StreamProvider {
            override val descriptor = ProviderDescriptor(source, "Fixture", ProviderCapabilities(true, true, false))
            override suspend fun search(query: String, limit: Int) = ProviderResult.Success(
                listOf("slow", "fast").map { id -> original.copy(
                    sourceId = source, id = TrackId(id), playbackRef = PlaybackReference.Provider(source, id),
                ) },
            )
            override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> {
                if (reference.mediaId == "slow") releaseSlow.await()
                return ProviderResult.Success(ResolvedStream("https://fixture.test/${reference.mediaId}"))
            }
        }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider)))
        val first = kotlinx.coroutines.withTimeout(2_000) { engine.findBestReplacement(original, graceWindowMs = 0) }
        assertEquals("fast", first?.track?.id?.value)
        assertNull(engine.peekCachedCandidates(original))
        releaseSlow.complete(Unit)
        assertEquals(setOf("fast", "slow"), engine.candidates(original).map { it.track.id.value }.toSet())
    }

    @Test fun requestedQualitySeparatesCandidateCachesAndReachesResolver() = runBlocking {
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { 1_000_000L }

        engine.candidates(original)
        engine.candidates(original, quality = StreamQuality.Lossless)
        engine.candidates(original, quality = StreamQuality.Lossless)
        engine.candidates(original)

        assertEquals(2, provider.searches)
        assertEquals(listOf(StreamQuality.High, StreamQuality.Lossless), provider.qualities)
    }
    @Test fun cachedStreamsRefreshAtExpirySafetyBoundary() = runBlocking {
        var now = 1_000_000L
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio", expiresAtEpochMs = now + 60_000) }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { now }

        engine.candidates(original)
        now += 29_999
        engine.candidates(original)
        assertEquals(1, provider.searches)
        now++
        engine.candidates(original)
        assertEquals(2, provider.searches)
        assertEquals(2, provider.resolutions)
    }

    @Test fun unknownStreamExpiryStillHasFiniteCacheLifetime() = runBlocking {
        var now = 1_000_000L
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { now }

        engine.candidates(original)
        now += SourceSelectionEngine.CANDIDATE_CACHE_TTL_MS - 1
        engine.candidates(original)
        assertEquals(1, provider.searches)
        now++
        engine.candidates(original)
        assertEquals(2, provider.searches)
    }

    @Test fun newlyResolvedExpiredStreamsAreNotReturnedOrCached() = runBlocking {
        val now = 1_000_000L
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio", expiresAtEpochMs = now + 30_000) }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { now }

        assertTrue(engine.candidates(original).isEmpty())
        assertTrue(engine.candidates(original).isEmpty())
        assertEquals(2, provider.searches)
    }

    @Test fun changedMatchingMetadataDoesNotReuseSameIdAndQuery() = runBlocking {
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { 1_000_000L }
        val versions = listOf(
            original,
            original.copy(title = "Fixture live"),
            original.copy(artists = listOf(Artist("Different artist"))),
            original.copy(duration = TrackDuration.ofMilliseconds(240_000)),
        )

        versions.forEach { engine.candidates(it, query = "same query") }
        assertEquals(versions.size, provider.searches)
    }

    @Test fun capacityEvictsLeastRecentlyUsedQuery() = runBlocking {
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { 1_000_000L }
        val capacity = SourceSelectionEngine.CANDIDATE_CACHE_MAX_ENTRIES

        repeat(capacity) { engine.candidates(original, "query $it") }
        engine.candidates(original, "query 0")
        engine.candidates(original, "overflow")
        assertEquals(capacity + 1, provider.searches)
        engine.candidates(original, "query 0")
        assertEquals(capacity + 1, provider.searches)
        engine.candidates(original, "query 1")
        assertEquals(capacity + 2, provider.searches)
    }

    @Test fun clearCacheForcesFreshSearch() = runBlocking {
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { 1_000_000L }

        engine.candidates(original)
        engine.clearCache()
        engine.candidates(original)
        assertEquals(2, provider.searches)
    }

    @Test fun clearCacheDoesNotLetInflightSearchRepopulateCache() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }.apply {
            beforeSearch = {
                started.complete(Unit)
                finish.await()
            }
        }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { 1_000_000L }
        val pending = async { engine.candidates(original) }

        started.await()
        engine.clearCache()
        finish.complete(Unit)
        assertEquals(1, pending.await().size)
        engine.candidates(original)
        assertEquals(2, provider.searches)
    }

    @Test fun cancellationIsPropagatedEvenForCachedResults() = runBlocking {
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { 1_000_000L }
        engine.candidates(original)
        var returned = false
        val cancelled = async {
            currentCoroutineContext().cancel()
            engine.candidates(original)
            returned = true
        }

        try {
            cancelled.await()
            fail("Expected cancellation")
        } catch (_: CancellationException) {
            assertFalse(returned)
        }
        assertEquals(1, provider.searches)
    }

    @Test fun cancelledSearchDoesNotPopulateCache() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val provider = FixtureProvider { ResolvedStream("https://fixture.test/audio") }.apply {
            beforeSearch = {
                started.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
        }
        val engine = SourceSelectionEngine(ProviderRegistry(listOf(provider))) { 1_000_000L }
        val pending = async { engine.candidates(original) }
        started.await()
        pending.cancel()
        try {
            pending.await()
            fail("Expected cancellation")
        } catch (_: CancellationException) {
            // The cancelled request must not leave a reusable cache entry.
        }

        provider.beforeSearch = {}
        assertEquals(1, engine.candidates(original).size)
        assertEquals(2, provider.searches)
    }

    @Test fun throwingSearchAndStreamDoNotDiscardOtherProviderMatches() = runBlocking {
        val brokenSearch = object : SearchProvider {
            override val descriptor = ProviderDescriptor(MusicSourceId("broken"), "Broken", ProviderCapabilities(true, false, false))
            override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> = error("fixture search error")
        }
        val brokenStream = FixtureProvider { error("fixture stream error") }
        val good = object : SearchProvider, StreamProvider {
            override val descriptor = ProviderDescriptor(MusicSourceId("good"), "Good", ProviderCapabilities(true, true, false))
            override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> {
                assertTrue(limit > 5)
                return ProviderResult.Success(listOf(original.copy(
                    id = TrackId("good"), sourceId = descriptor.id,
                    playbackRef = PlaybackReference.Provider(descriptor.id, "good"),
                )))
            }
            override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality) =
                ProviderResult.Success(ResolvedStream("https://fixture.test/audio"))
        }
        val results = SourceSelectionEngine(ProviderRegistry(listOf(brokenSearch, brokenStream, good))) { 1_000_000L }
            .candidates(original)
        assertEquals(listOf("good"), results.map { it.track.sourceId.value })
    }

    private class FixtureProvider(private val stream: () -> ResolvedStream) : SearchProvider, StreamProvider {
        override val descriptor = ProviderDescriptor(MusicSourceId("fixture"), "Fixture", ProviderCapabilities(true, true, false))
        var searches = 0
        var resolutions = 0
        val qualities = mutableListOf<StreamQuality>()
        var beforeSearch: suspend () -> Unit = {}

        override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> {
            searches++
            beforeSearch()
            return ProviderResult.Success(listOf(original.copy(
                id = TrackId("candidate"),
                sourceId = descriptor.id,
                playbackRef = PlaybackReference.Provider(descriptor.id, "candidate"),
            )))
        }

        override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> {
            resolutions++
            qualities += quality
            return ProviderResult.Success(stream())
        }
    }

    companion object {
        private val original = Track(
            TrackId("original"), MusicSourceId("original"), "Fixture", listOf(Artist("Artist")), null,
            TrackDuration.ofMilliseconds(180_000), ArtworkRef.Missing,
            PlaybackReference.Provider(MusicSourceId("original"), "original"),
        )
    }
}
