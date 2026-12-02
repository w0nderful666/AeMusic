package com.aemusic.provider

import com.aemusic.core.database.key
import com.aemusic.core.database.TrackKey
import com.aemusic.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal data class SearchTrackPage(val tracks: List<Track>, val hasMore: Boolean)

internal suspend fun searchTrackPages(
    limit: Int,
    pageTimeoutMs: Long = 12_000L,
    fetchPage: suspend (page: Int, pageSize: Int) -> ProviderResult<SearchTrackPage>,
): ProviderResult<List<Track>> {
    val target = limit.coerceIn(1, MAX_SEARCH_RESULTS_PER_SOURCE)
    val tracks = linkedMapOf<TrackKey, Track>()
    val pageSize = 20
    repeat((target + pageSize - 1) / pageSize) { page ->
        val response = try {
            withTimeoutOrNull(pageTimeoutMs) { fetchPage(page, pageSize) }
                ?: ProviderResult.Failure(ProviderFailure.Network("Search page timed out"))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ProviderResult.Failure(searchRequestFailure(error))
        }
        when (response) {
            is ProviderResult.Failure -> return if (tracks.isEmpty()) response else {
                ProviderResult.Success(tracks.values.take(target), isPartial = true)
            }
            is ProviderResult.Success -> {
                val previousSize = tracks.size
                response.value.tracks.forEach { tracks[it.key()] = it }
                if (response.isPartial) return ProviderResult.Success(tracks.values.take(target), isPartial = true)
                if (tracks.size >= target || !response.value.hasMore || tracks.size == previousSize) {
                    return ProviderResult.Success(tracks.values.take(target))
                }
            }
        }
    }
    return ProviderResult.Success(tracks.values.take(target))
}

const val MAX_SEARCH_RESULTS_PER_SOURCE = 100

internal fun searchRequestFailure(error: Exception): ProviderFailure {
    val status = Regex("^HTTP (\\d{3})").find(error.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return when (status) {
        401, 403 -> ProviderFailure.Authentication("Search session could not be verified")
        412, 429 -> ProviderFailure.RateLimited("Search requests are temporarily limited")
        in 500..599 -> ProviderFailure.Unavailable("Search service is temporarily unavailable")
        else -> ProviderFailure.Network("Search request could not be completed")
    }
}
