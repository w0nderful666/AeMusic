package com.aemusic.feature.search

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.provider.ProviderCapabilities
import com.aemusic.provider.ProviderDescriptor
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.SearchProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSearchTest {
    @Test(timeout = 5_000)
    fun fastSourceAppearsBeforeSlowSourceAndFinalOrderIsStable() = runBlocking {
        val slowResponse = CompletableDeferred<ProviderResult<List<Track>>>()
        val slowTrack = track("slow")
        val fastTrack = track("fast")
        val providers = listOf(
            provider("first") { _, _ -> slowResponse.await() },
            provider("second") { _, _ -> ProviderResult.Success(listOf(fastTrack)) },
        )
        val states = Channel<RemoteSearchState>(Channel.UNLIMITED)
        val search = launch { searchProviders(providers, "song", 20).collect { states.send(it) } }

        withTimeout(2_000) {
            assertEquals(RemoteSearchState(isLoading = true), states.receive())
            assertEquals(RemoteSearchState(listOf(fastTrack), isLoading = true), states.receive())
            slowResponse.complete(ProviderResult.Success(listOf(slowTrack, fastTrack)))
            assertEquals(RemoteSearchState(listOf(slowTrack, fastTrack)), states.receive())
        }
        search.join()
    }

    @Test(timeout = 5_000)
    fun failedOrThrowingSourcesDoNotCancelSuccessfulSources() = runBlocking {
        val expected = track("success")
        val providers = listOf(
            provider("failed") { _, _ -> ProviderResult.Failure(ProviderFailure.Unavailable(null)) },
            provider("throwing") { _, _ -> throw IllegalStateException("broken provider") },
            provider("successful") { _, _ -> ProviderResult.Success(listOf(expected)) },
        )

        val states = searchProviders(providers, "song", 20).toList()

        assertEquals(listOf(expected), states.last().tracks)
        assertTrue(states.last().hasError)
        assertEquals(listOf("failed", "throwing"), states.last().failedSources)
        assertFalse(states.last().isLoading)
    }

    @Test(timeout = 5_000)
    fun hungSourceTimesOutWithoutLosingCompletedResults() = runBlocking {
        val expected = track("success")
        val states = searchProviders(
            listOf(
                provider("hung") { _, _ -> awaitCancellation() },
                provider("successful") { _, _ -> ProviderResult.Success(listOf(expected)) },
            ),
            "song",
            20,
            sourceTimeoutMs = 100,
        ).toList()

        assertTrue(states.any { it.isLoading && it.tracks == listOf(expected) })
        assertEquals(RemoteSearchState(listOf(expected), hasError = true, failedSources = listOf("hung"), failureKinds = mapOf("hung" to SearchFailureKind.Network)), states.last())
    }

    @Test(timeout = 5_000)
    fun cancellingSearchCancelsProvidersWithoutPublishingAnError() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val states = mutableListOf<RemoteSearchState>()
        val providers = listOf(provider("pending") { _, _ ->
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        })
        val search = launch(start = CoroutineStart.UNDISPATCHED) {
            searchProviders(providers, "old query", 20).collect { states += it }
        }

        withTimeout(2_000) { started.await() }
        search.cancelAndJoin()

        assertTrue(cancelled.isCompleted)
        assertEquals(listOf(RemoteSearchState(isLoading = true)), states)
    }

    @Test(timeout = 5_000)
    fun cancelledSearchCannotOverwriteTheNextSearch() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val oldProvider = provider("old") { _, _ ->
            started.complete(Unit)
            awaitCancellation()
        }
        var state = RemoteSearchState()
        val oldSearch = launch { searchProviders(listOf(oldProvider), "old", 20).collect { state = it } }
        withTimeout(2_000) { started.await() }
        oldSearch.cancelAndJoin()

        val newTrack = track("new")
        searchProviders(listOf(provider("new") { _, _ -> ProviderResult.Success(listOf(newTrack)) }), "new", 20)
            .collect { state = it }

        assertEquals(RemoteSearchState(listOf(newTrack)), state)
    }

    @Test(timeout = 5_000)
    fun providerCancellationPropagatesAndCancelsSiblingRequests() = runBlocking {
        val siblingStarted = CompletableDeferred<Unit>()
        val siblingCancelled = CompletableDeferred<Unit>()
        val providers = listOf(
            provider("cancelled") { _, _ ->
                siblingStarted.await()
                throw CancellationException("provider cancelled")
            },
            provider("sibling") { _, _ ->
                siblingStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    siblingCancelled.complete(Unit)
                }
            },
        )
        var cancellation: CancellationException? = null

        try {
            withTimeout(2_000) { searchProviders(providers, "song", 20).toList() }
        } catch (cancelled: CancellationException) {
            cancellation = cancelled
        }

        assertEquals("provider cancelled", cancellation?.message)
        assertTrue(siblingCancelled.isCompleted)
    }

    @Test
    fun blankQueryOrNoSelectedProvidersProducesAnIdleState() = runBlocking {
        val unused = provider("unused") { _, _ -> error("Blank queries must not call a provider") }

        assertEquals(listOf(RemoteSearchState()), searchProviders(listOf(unused), "  ", 20).toList())
        assertEquals(listOf(RemoteSearchState()), searchProviders(emptyList(), "song", 20).toList())
    }

    @Test
    fun passesQueryAndRequestedLimitToEachSource() = runBlocking {
        val requests = mutableListOf<Pair<String, Int>>()
        val provider = provider("source") { query, limit ->
            requests += query to limit
            ProviderResult.Success(emptyList())
        }

        val states = searchProviders(listOf(provider), "requested song", 35).toList()

        assertEquals(listOf("requested song" to 35), requests)
        assertEquals(RemoteSearchState(), states.last())
    }

    @Test fun normalizedKeywordIsSentOnceAndSourceFailuresStayDistinct() = runBlocking {
        val requests = mutableListOf<String>()
        val states = searchProviders(listOf(provider("source") { query, _ ->
            requests += query
            throw java.io.IOException("HTTP 412")
        }), "  Ｓｏｎｇ\u3000(Live)\tArtist\u200b  ", 20).toList()

        assertEquals(listOf("Song (Live) Artist"), requests)
        assertEquals(mapOf("source" to SearchFailureKind.RateLimited), states.last().failureKinds)
        assertTrue(states.last().hasError)
    }

    @Test fun sourceTimeoutBudgetAllowsEachAdditionalPageToFinish() {
        assertEquals(20_000L, searchSourceTimeoutMs(20))
        assertEquals(32_000L, searchSourceTimeoutMs(40))
        assertEquals(68_000L, searchSourceTimeoutMs(Int.MAX_VALUE))
    }

    @Test fun loadingMoreKeepsExistingSourceResultsOnFailure() = runBlocking {
        val previous = track("previous").copy(sourceId = MusicSourceId("source"))
        val states = searchProviders(
            listOf(provider("source") { _, _ -> ProviderResult.Failure(ProviderFailure.RateLimited(null)) }),
            "song", 40, previousTracks = listOf(previous),
        ).toList()
        assertEquals(RemoteSearchState(listOf(previous), isLoading = true), states.first())
        assertEquals(RemoteSearchState(listOf(previous), hasError = true, failedSources = listOf("source"), failureKinds = mapOf("source" to SearchFailureKind.RateLimited)), states.last())
    }

    @Test fun successfulRefreshReplacesItsOldResultsAndDropsDeselectedSources() = runBlocking {
        val old = track("old").copy(sourceId = MusicSourceId("source"))
        val deselected = track("deselected")
        val fresh = track("fresh").copy(sourceId = MusicSourceId("source"))
        val states = searchProviders(
            listOf(provider("source") { _, _ -> ProviderResult.Success(listOf(fresh)) }),
            "song", 40, previousTracks = listOf(old, deselected),
        ).toList()
        assertEquals(listOf(old), states.first().tracks)
        assertEquals(listOf(fresh), states.last().tracks)
    }

    @Test fun partialProviderResultsRemainVisibleWithRetryState() = runBlocking {
        val available = track("available")
        val states = searchProviders(
            listOf(provider("source") { _, _ -> ProviderResult.Success(listOf(available), isPartial = true) }),
            "song", 40,
        ).toList()
        assertEquals(RemoteSearchState(listOf(available), hasError = true, failedSources = listOf("source"), failureKinds = mapOf("source" to SearchFailureKind.Partial)), states.last())
    }

    @Test fun partialPaginationKeepsPreviouslyLoadedLaterPagesAndRefreshesMatchingTracks() = runBlocking {
        val first = track("first").copy(sourceId = MusicSourceId("source"))
        val later = track("later").copy(sourceId = MusicSourceId("source"))
        val refreshed = first.copy(title = "Fresh metadata")
        val states = searchProviders(
            listOf(provider("source") { _, _ -> ProviderResult.Success(listOf(refreshed), isPartial = true) }),
            "song", 60, previousTracks = listOf(first, later),
        ).toList()

        assertEquals(listOf(refreshed, later), states.last().tracks)
        assertTrue(states.last().hasError)
        assertEquals(listOf("source"), states.last().failedSources)
    }

    private fun provider(
        id: String,
        search: suspend (String, Int) -> ProviderResult<List<Track>>,
    ) = object : SearchProvider {
        override val descriptor = ProviderDescriptor(
            MusicSourceId(id),
            id,
            ProviderCapabilities(search = true, streaming = false, login = false),
        )

        override suspend fun search(query: String, limit: Int) = search.invoke(query, limit)
    }

    private fun track(id: String) = Track(
        id = TrackId(id),
        sourceId = MusicSourceId("fixture"),
        title = id,
        artists = emptyList(),
        album = null,
        duration = TrackDuration.Zero,
        artwork = ArtworkRef.Missing,
        playbackRef = PlaybackReference.Provider(MusicSourceId("fixture"), id),
    )
}
