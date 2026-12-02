package com.aemusic.provider

import com.aemusic.core.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class SearchPagingTest {
    @Test fun twentyThenFortyHaveTheSamePrefixAndUseDistinctPages() = runBlocking {
        val requests = mutableListOf<Int>()
        suspend fun page(page: Int, size: Int): ProviderResult<SearchTrackPage> {
            requests += page
            return ProviderResult.Success(SearchTrackPage(List(size) { track(page * size + it) }, true))
        }
        val first = (searchTrackPages(20, fetchPage = ::page) as ProviderResult.Success).value
        val more = (searchTrackPages(40, fetchPage = ::page) as ProviderResult.Success).value
        assertEquals(40, more.size)
        assertEquals(first, more.take(20))
        assertEquals(listOf(0, 0, 1), requests)
    }

    @Test fun exhaustedAndRepeatedPagesStopRequests() = runBlocking {
        var requests = 0
        val result = searchTrackPages(100) { _, size ->
            requests++
            ProviderResult.Success(SearchTrackPage(List(size) { track(it) }, true))
        } as ProviderResult.Success
        assertEquals(20, result.value.size)
        assertEquals(2, requests)
        requests = 0
        searchTrackPages(100) { _, _ ->
            requests++
            ProviderResult.Success(SearchTrackPage(listOf(track(0)), false))
        }
        assertEquals(1, requests)
    }

    @Test fun laterPageFailurePreservesEarlierRowsAndMarksThemPartial() = runBlocking {
        val failure = ProviderResult.Failure(ProviderFailure.RateLimited("fixture"))
        val response = searchTrackPages(40) { page, size ->
            if (page == 0) ProviderResult.Success(SearchTrackPage(List(size) { track(it) }, true)) else failure
        }
        response as ProviderResult.Success
        assertEquals(20, response.value.size)
        assertTrue(response.isPartial)
    }

    @Test fun laterPageExceptionsPreserveRowsAndInitialFailureRemainsFailure() = runBlocking {
        val response = searchTrackPages(40) { page, size ->
            if (page == 0) ProviderResult.Success(SearchTrackPage(List(size) { track(it) }, true)) else error("fixture")
        } as ProviderResult.Success
        assertEquals(20, response.value.size)
        assertTrue(response.isPartial)
        assertTrue(searchTrackPages(20) { _, _ -> error("fixture") } is ProviderResult.Failure)
    }

    @Test fun largeRequestsStayBounded() = runBlocking {
        var requests = 0
        val result = searchTrackPages(Int.MAX_VALUE) { page, size ->
            requests++
            ProviderResult.Success(SearchTrackPage(List(size) { track(page * size + it) }, true))
        } as ProviderResult.Success
        assertEquals(100, result.value.size)
        assertEquals(5, requests)
    }

    @Test(timeout = 5_000) fun slowLaterPageReturnsEarlierRowsAndCanBeRetried() = runBlocking {
        val response = searchTrackPages(40, pageTimeoutMs = 50) { page, size ->
            if (page == 0) ProviderResult.Success(SearchTrackPage(List(size) { track(it) }, true))
            else awaitCancellation()
        } as ProviderResult.Success
        assertEquals(20, response.value.size)
        assertTrue(response.isPartial)
    }

    @Test(timeout = 5_000) fun outerCancellationDoesNotBecomePartialSuccess() = runBlocking {
        var cancelled = false
        try {
            withTimeout(50) {
                searchTrackPages(40) { page, size ->
                    if (page == 0) ProviderResult.Success(SearchTrackPage(List(size) { track(it) }, true))
                    else awaitCancellation()
                }
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    private fun track(index: Int) = Track(
        TrackId("$index"), MusicSourceId("fixture"), "Song $index", emptyList(), null,
        TrackDuration.Zero, ArtworkRef.Missing, PlaybackReference.Provider(MusicSourceId("fixture"), "$index"),
    )
}
