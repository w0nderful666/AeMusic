package com.aemusic.provider

import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track

data class ProviderCapabilities(val search: Boolean, val streaming: Boolean, val login: Boolean)
data class ProviderDescriptor(val id: MusicSourceId, val name: String, val capabilities: ProviderCapabilities)
enum class StreamQuality { Auto, Standard, High, Lossless }
data class ResolvedStream(
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
    val fallbackUris: List<String> = emptyList(),
    val expiresAtEpochMs: Long? = null,
    val bitrate: Long? = null,
    val mimeType: String? = null,
    val codec: String? = null,
    val qualityLabel: String? = null,
    val cacheKey: String? = null,
    val cacheFallbackReason: ProviderFailure? = null,
    val physicalCacheKey: String? = null,
)

sealed interface ProviderFailure {
    val detail: String?
    data class Network(override val detail: String?) : ProviderFailure
    data class Authentication(override val detail: String?) : ProviderFailure
    data class RateLimited(override val detail: String?) : ProviderFailure
    data class Unavailable(override val detail: String?) : ProviderFailure
    data class Parse(override val detail: String?) : ProviderFailure
}

sealed interface ProviderResult<out T> {
    data class Success<T>(val value: T, val isPartial: Boolean = false) : ProviderResult<T>
    data class Failure(val reason: ProviderFailure) : ProviderResult<Nothing>
}

interface MusicProvider { val descriptor: ProviderDescriptor }
interface SearchProvider : MusicProvider { suspend fun search(query: String, limit: Int = 20): ProviderResult<List<Track>> }
interface StreamProvider : MusicProvider { suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality = StreamQuality.Auto): ProviderResult<ResolvedStream> }
interface LoginProvider : MusicProvider {
    val loginUrl: String
    val cookieUrl: String
    suspend fun validate(cookie: String): ProviderResult<String>
}

class ProviderRegistry(
    providers: List<MusicProvider>,
    private val extraProviders: () -> List<MusicProvider> = { emptyList() },
) {
    private val byId = providers.associateBy { it.descriptor.id }
    private fun currentProviders() = byId + extraProviders()
        .filterNot { it.descriptor.id in byId }
        .associateBy { it.descriptor.id }
    val searchable: List<SearchProvider>
        get() = currentProviders().values.filterIsInstance<SearchProvider>().filter { it.descriptor.capabilities.search }
    fun stream(id: MusicSourceId) = (currentProviders()[id] as? StreamProvider)?.takeIf { it.descriptor.capabilities.streaming }
    fun login(id: MusicSourceId) = byId[id] as? LoginProvider
}

class PlaybackResolver(
    private val registry: ProviderRegistry,
    private val offlineStream: suspend (PlaybackReference) -> ResolvedStream? = { null },
) {
    suspend fun resolve(
        reference: PlaybackReference,
        quality: StreamQuality = StreamQuality.Auto,
        preferCached: Boolean = true,
    ): ProviderResult<ResolvedStream> = when (reference) {
        is PlaybackReference.Local -> ProviderResult.Success(ResolvedStream(reference.contentUri))
        is PlaybackReference.Provider -> {
            // The quality preference describes the next network request. Only an explicit
            // change of rendition should put that request ahead of already complete audio.
            val cached = if (preferCached) offlineStream(reference) else null
            if (cached != null) ProviderResult.Success(cached) else {
                val online = registry.stream(reference.sourceId)?.resolve(reference, quality)
                    ?: ProviderResult.Failure(ProviderFailure.Unavailable("Source does not support playback"))
                if (online is ProviderResult.Failure) {
                    offlineStream(reference)?.let {
                        ProviderResult.Success(it.copy(cacheFallbackReason = online.reason))
                    } ?: online
                } else online
            }
        }
    }
}
