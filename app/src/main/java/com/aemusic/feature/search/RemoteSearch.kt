package com.aemusic.feature.search

import com.aemusic.core.database.key
import com.aemusic.core.model.Track
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.SearchProvider
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.searchRequestFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

internal data class RemoteSearchState(
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val hasError: Boolean = false,
    val failedSources: List<String> = emptyList(),
    val failureKinds: Map<String, SearchFailureKind> = emptyMap(),
)

internal enum class SearchFailureKind { Network, Authentication, RateLimited, Unavailable, Parse, Partial }

internal data class RemoteSearchCacheKey(
    val query: String,
    val providerIds: List<String>,
    val limit: Int,
    val sourceRevision: Long,
)

internal class RemoteSearchCache(
    private val ttlMs: Long = 3 * 60_000L,
    private val maxEntries: Int = 30,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(val state: RemoteSearchState, val savedAtMs: Long)

    private val entries = LinkedHashMap<RemoteSearchCacheKey, Entry>(16, 0.75f, true)

    @Synchronized
    fun get(key: RemoteSearchCacheKey): RemoteSearchState? {
        val entry = entries[key] ?: return null
        if (clockMs() - entry.savedAtMs >= ttlMs) {
            entries.remove(key)
            return null
        }
        return entry.state
    }

    @Synchronized
    fun put(key: RemoteSearchCacheKey, state: RemoteSearchState) {
        if (state.isLoading || state.hasError) return
        entries[key] = Entry(state, clockMs())
        while (entries.size > maxEntries) {
            val eldest = entries.entries.firstOrNull()?.key ?: break
            entries.remove(eldest)
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}

/** Publishes each source as it completes, keeping the registry's result order. */
internal fun searchProviders(
    providers: List<SearchProvider>,
    query: String,
    limit: Int,
    sourceTimeoutMs: Long = searchSourceTimeoutMs(limit),
    previousTracks: List<Track> = emptyList(),
    forceRefresh: Boolean = false,
    cache: RemoteSearchCache? = null,
    sourceRevision: Long = 0L,
): Flow<RemoteSearchState> = flow {
    val term = normalizeSearchQuery(query)
    if (term.isBlank() || providers.isEmpty()) {
        emit(RemoteSearchState())
        return@flow
    }
    val cacheKey = RemoteSearchCacheKey(
        query = term,
        providerIds = providers.map { it.descriptor.id.value }.sorted(),
        limit = limit,
        sourceRevision = sourceRevision,
    )
    if (cache != null && !forceRefresh) {
        cache.get(cacheKey)?.let { cached ->
            emit(cached)
            return@flow
        }
    }
    val retainedTracks = previousTracks.filter { track -> providers.any { it.descriptor.id == track.sourceId } }
    emit(RemoteSearchState(retainedTracks, isLoading = true))

    coroutineScope {
        val pending = providers.mapIndexed { index, provider ->
            async {
                val response = try {
                    withTimeoutOrNull(sourceTimeoutMs) { provider.search(term, limit) }
                        ?: ProviderResult.Failure(ProviderFailure.Network(null))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    ProviderResult.Failure(searchRequestFailure(error))
                }
                IndexedValue(index, response)
            }
        }.toMutableList()

        val completed = MutableList<ProviderResult<List<Track>>?>(providers.size) { null }
        repeat(providers.size) { responseIndex ->
            val (request, response) = select {
                pending.forEach { request -> request.onAwait { request to it } }
            }
            pending.remove(request)
            completed[response.index] = response.value
            val failedSources = completed.mapIndexedNotNull { idx, result ->
                if (result is ProviderResult.Failure || (result is ProviderResult.Success && result.isPartial)) {
                    providers[idx].descriptor.name
                } else null
            }
            val failureKinds = completed.mapIndexedNotNull { idx, result ->
                val kind = when (result) {
                    is ProviderResult.Failure -> when (result.reason) {
                        is ProviderFailure.Network -> SearchFailureKind.Network
                        is ProviderFailure.Authentication -> SearchFailureKind.Authentication
                        is ProviderFailure.RateLimited -> SearchFailureKind.RateLimited
                        is ProviderFailure.Unavailable -> SearchFailureKind.Unavailable
                        is ProviderFailure.Parse -> SearchFailureKind.Parse
                    }
                    is ProviderResult.Success -> SearchFailureKind.Partial.takeIf { result.isPartial }
                    else -> null
                }
                kind?.let { providers[idx].descriptor.id.value to it }
            }.toMap()
            val finalState = RemoteSearchState(
                tracks = completed.flatMapIndexed { index, result ->
                    val retained = retainedTracks.filter { it.sourceId == providers[index].descriptor.id }
                    when (result) {
                        is ProviderResult.Success -> if (result.isPartial) result.value + retained else result.value
                        else -> retained
                    }
                }
                    .distinctBy(Track::key),
                isLoading = responseIndex + 1 < providers.size,
                hasError = failedSources.isNotEmpty(),
                failedSources = failedSources,
                failureKinds = failureKinds,
            )
            if (!finalState.isLoading && !finalState.hasError) {
                cache?.put(cacheKey, finalState)
            }
            emit(finalState)
        }
    }
}

internal fun searchSourceTimeoutMs(limit: Int): Long =
    20_000L + ((limit.coerceIn(1, 100) - 1) / 20) * 12_000L
