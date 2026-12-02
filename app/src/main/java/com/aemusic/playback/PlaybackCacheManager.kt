package com.aemusic.playback

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.provider.ResolvedStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PlaybackCacheState(
    val sizeBytes: Long = 0,
    val maxBytes: Long = PlaybackCachePreferences.DEFAULT_BYTES,
    val completeReferences: Set<PlaybackReference> = emptySet(),
    val isBusy: Boolean = false,
    val error: String? = null,
    val cachingReference: PlaybackReference? = null,
    val progressBytes: Long = 0,
    val totalBytes: Long? = null,
    val cachedSongs: List<CachedSong> = emptyList(),
) {
    val completeTracks: Int get() = completeReferences.size
    val isCaching: Boolean get() = cachingReference != null
}

data class CachedSong(
    val reference: PlaybackReference,
    val cachedBytes: Long,
    val complete: Boolean,
)

/** The application owns one cache, shared by streaming, offline reads and settings. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PlaybackCacheManager(context: Context, private val preferences: PlaybackCachePreferences) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(PlaybackCacheState(maxBytes = preferences.maxBytes, isBusy = true))
    val state: StateFlow<PlaybackCacheState> = _state.asStateFlow()
    private val ready = CompletableDeferred<Unit>()
    // Inventory rebuilds and cache-content mutations hold the cache monitor.
    @Volatile private var complete: Map<PlaybackReference, ResolvedStream> = emptyMap()
    private val keysByReference = mutableMapOf<PlaybackReference.Provider, MutableSet<String>>()
    private val stagingKeys = mutableSetOf<String>()
    @Volatile private var inventoryDirty = true
    private val operations = Mutex()
    private val maintenance = Mutex()
    private val writerLock = Any()
    private var clearing = false
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private var writerJob: Job? = null
    private var writer: CacheWriter? = null
    private val evictor = MutableCacheEvictor(preferences.maxBytes, ::scheduleRefresh)
    private val cache: SimpleCache by lazy {
        val target = File(appContext.filesDir, "media-playback")
        val legacy = File(appContext.cacheDir, "media-playback")
        // Move the closed legacy cache on the same private filesystem; never delete an open cache.
        val directory = if (!target.exists() && legacy.exists() && !legacy.renameTo(target)) legacy else target
        SimpleCache(directory, evictor, StandaloneDatabaseProvider(appContext))
    }
    private val writableCache: Cache by lazy {
        object : Cache by cache {
            override fun applyContentMetadataMutations(key: String, mutations: ContentMetadataMutations) {
                synchronized(cache) {
                    val previousLength = ContentMetadata.getContentLength(cache.getContentMetadata(key))
                    cache.applyContentMetadataMutations(key, mutations)
                    val currentLength = ContentMetadata.getContentLength(cache.getContentMetadata(key))
                    // An EOF can establish the full size without adding a new span.
                    if (currentLength != previousLength) scheduleRefresh()
                }
            }
        }
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "max_bytes") scope.launch {
            try {
                // Read the latest preference after taking the cache monitor, so rapid
                // changes cannot leave an older asynchronous request's limit installed.
                synchronized(cache) { evictor.setLimit(cache, preferences.maxBytes); refreshNow() }
            }
            catch (_: Exception) { _state.update { it.copy(error = "CACHE_STORAGE_ERROR") } }
        }
        if (key == "clear_requested" && preferences.clearRequested) scope.launch { clear() }
    }

    init {
        preferences.addListener(listener)
        scope.launch {
            try { cache.checkInitialization(); refreshNow() }
            catch (_: Exception) { _state.update { it.copy(error = "CACHE_STORAGE_ERROR") } }
            finally { _state.update { it.copy(isBusy = false) }; ready.complete(Unit) }
            if (preferences.clearRequested) clear()
        }
        scope.launch {
            ready.await()
            for (request in refreshRequests) {
                delay(750)
                if (inventoryDirty) refreshSafely()
            }
        }
    }

    fun dataSourceFactory(): DataSource.Factory = DataSource.Factory {
        try {
            cache.checkInitialization()
            CacheRoutingDataSource(newCacheDataSource(), CacheDataSource.Factory().setCache(cache).createDataSource(),
                DefaultDataSource.Factory(appContext).createDataSource(), ::retainForPlayback)
        } catch (_: Exception) {
            _state.update { it.copy(error = "CACHE_STORAGE_ERROR") }
            upstreamFactory().createDataSource()
        }
    }

    /** Published after index refresh; safe for constructing a queue on the main thread without any I/O. */
    fun indexedOfflineStreams(): Map<PlaybackReference, ResolvedStream> = complete

    private fun retainForPlayback(key: String, offline: Boolean): () -> Unit {
        val held = synchronized(cache) {
            val keys = buildSet {
                if (offline) add(key)
                cacheReferences(key, cache.getContentMetadata(key)).forEach { reference ->
                    findComplete(reference)?.cacheKey?.let(::add)
                }
            }
            keys.forEach { evictor.retain(cache, it) }
            keys
        }
        return { synchronized(cache) { held.forEach { evictor.release(cache, it) } } }
    }

    private fun upstreamFactory(): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory().setUserAgent("Mozilla/5.0 (Linux; Android) AeMusic/0.1")
            .setConnectTimeoutMs(12_000).setReadTimeoutMs(15_000)
        return ResolvingDataSource.Factory(DefaultDataSource.Factory(appContext, http)) { spec ->
            val headers = StreamRequestHeaders.get(spec.key).ifEmpty { StreamRequestHeaders.get(spec.uri.toString()) }
                .ifEmpty { StreamRequestHeaders.getForUri(spec.uri) }
            if (headers.isEmpty()) spec else spec.withAdditionalHeaders(headers + spec.httpRequestHeaders)
        }
    }

    private fun newCacheDataSource(): CacheDataSource = CacheDataSource.Factory().setCache(writableCache)
        .setUpstreamDataSourceFactory(upstreamFactory()).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()

    private fun newDownloadDataSource(): CacheDataSource = CacheDataSource.Factory().setCache(writableCache)
        .setUpstreamDataSourceFactory(upstreamFactory()).createDataSourceForDownloading()

    fun setMaxBytes(bytes: Long) {
        val bounded = bytes.coerceIn(PlaybackCachePreferences.MIN_BYTES, PlaybackCachePreferences.MAX_BYTES)
        _state.update { it.copy(maxBytes = bounded, error = null) }
        preferences.maxBytes = bounded
    }
    fun refresh() { scope.launch { ready.await(); refreshSafely() } }

    fun rememberStream(track: Track, stream: ResolvedStream) {
        val reference = track.playbackRef as? PlaybackReference.Provider ?: return
        if (stream.cacheKey != null) return
        scope.launch {
            try { ready.await(); remember(reference, playbackCacheKey(track, stream), stream) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _state.update { it.copy(error = "CACHE_STORAGE_ERROR") } }
        }
    }

    private fun remember(reference: PlaybackReference.Provider, key: String, stream: ResolvedStream) {
        synchronized(cache) {
            val owner = physicalCacheReference(key) ?: reference
            val refs = cacheReferences(key, cache.getContentMetadata(key)) + reference + owner
            val aliases = refs.filter { it != owner }.joinToString(",") { encodeCacheReference(it) }
            cache.applyContentMetadataMutations(key, ContentMetadataMutations()
                .set("custom_aemusic_source", owner.sourceId.value).set("custom_aemusic_media", owner.mediaId)
                .set("custom_aemusic_part", owner.partId.orEmpty()).set("custom_aemusic_aliases", aliases)
                .set("custom_aemusic_mime", stream.mimeType.orEmpty())
                .set("custom_aemusic_codec", stream.codec.orEmpty()).set("custom_aemusic_bitrate", stream.bitrate ?: 0)
                .set("custom_aemusic_quality", stream.qualityLabel.orEmpty()))
            refs.forEach { keysByReference.getOrPut(it) { mutableSetOf() }.add(key) }
            scheduleRefresh()
        }
    }

    suspend fun offlineStream(reference: PlaybackReference): ResolvedStream? = withContext(Dispatchers.IO) {
        if (reference !is PlaybackReference.Provider) return@withContext null
        ready.await()
        try {
            synchronized(cache) { findComplete(reference) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { _state.update { it.copy(error = "CACHE_STORAGE_ERROR") }; null }
    }

    suspend fun readCachedPrefix(reference: PlaybackReference, maxBytes: Int = 4 * 1024 * 1024): ByteArray? = withContext(Dispatchers.IO) {
        if (reference !is PlaybackReference.Provider || maxBytes <= 0) return@withContext null
        ready.await()
        var source: DataSource? = null
        try {
            val cachedSource = CacheDataSource.Factory().setCache(cache).createDataSource()
            source = cachedSource
            val snapshot = synchronized(cache) {
                findComplete(reference)?.let { stream ->
                    val length = ContentMetadata.getContentLength(cache.getContentMetadata(stream.cacheKey!!))
                    stream to minOf(length, maxBytes.toLong(), 4L * 1024 * 1024).toInt()
                }
            } ?: return@withContext null
            val (stream, limit) = snapshot
            if (limit <= 0) return@withContext null
            val bytes = ByteArray(limit)
            cachedSource.open(DataSpec.Builder().setUri(stream.uri).setKey(stream.cacheKey).setLength(limit.toLong()).build())
            var read = 0
            while (read < limit) {
                currentCoroutineContext().ensureActive()
                val count = cachedSource.read(bytes, read, minOf(64 * 1024, limit - read))
                if (count <= 0) break
                read += count
            }
            if (read == bytes.size) bytes else bytes.copyOf(read)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            runCatching { source?.close() }
        }
    }

    fun cacheTrack(track: Track, stream: ResolvedStream, protectedReference: PlaybackReference? = null) {
        val reference = track.playbackRef as? PlaybackReference.Provider ?: return
        if (stream.cacheKey != null) { refresh(); return }
        val job = synchronized(writerLock) {
            if (clearing) return
            cancelWriterLocked()
            _state.update { it.copy(cachingReference = reference, progressBytes = 0, totalBytes = null, error = null) }
            scope.launch(start = CoroutineStart.LAZY) {
                writeTrack(track, reference, stream, protectedReference as? PlaybackReference.Provider)
            }.also { writerJob = it }
        }
        job.start()
    }

    private suspend fun writeTrack(
        track: Track,
        reference: PlaybackReference.Provider,
        stream: ResolvedStream,
        protectedReference: PlaybackReference.Provider? = null,
    ) {
        val request = currentCoroutineContext().job
        val key = "${playbackCacheKey(track, stream)}:offline"
        var pinnedKeys: Set<String> = emptySet()
        try {
            ready.await()
            operations.withLock {
                request.ensureActive()
                pinnedKeys = synchronized(cache) {
                    val keys = buildSet {
                        findComplete(reference)?.cacheKey?.takeIf { it != key }?.let(::add)
                        protectedReference?.let(::findComplete)?.cacheKey?.takeIf { it != key }?.let(::add)
                    }
                    keys.forEach { evictor.retain(cache, it) }
                    stagingKeys += key
                    keys
                }
                // A paused progressive player can retain the streaming key's hole lock.
                // Keep explicit whole-song writes independent, in this same bounded cache.
                remember(reference, key, stream)
                val spec = DataSpec.Builder().setUri(stream.uri).setKey(key).setHttpRequestHeaders(stream.headers).build()
                val cacheWriter = CacheWriter(newDownloadDataSource(), spec, null) { total, bytes, _ ->
                    val allowed = evictor.availableFor(cache, key)
                    if (total > allowed || bytes > allowed) throw CacheCapacityException()
                    synchronized(writerLock) {
                        if (writerJob === request && request.isActive) {
                            _state.update { it.copy(progressBytes = bytes, totalBytes = total.takeIf { size -> size > 0 }) }
                        }
                    }
                }
                synchronized(writerLock) {
                    request.ensureActive()
                    if (writerJob !== request || clearing) throw CancellationException()
                    writer = cacheWriter
                }
                // The download data source waits for streaming's cache-hole locks.
                // Interrupt that wait as well as setting CacheWriter's cancel flag.
                runInterruptible(Dispatchers.IO) { cacheWriter.cache() }
                request.ensureActive()
                synchronized(cache) {
                    stagingKeys.remove(key)
                    refreshNow()
                    val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
                    if (length <= 0 || !cache.isCached(key, 0, length) || reference !in complete) {
                        throw IOException("Incomplete cache")
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            cleanupFailedStaging(key)
            throw cancelled
        } catch (_: CacheCapacityException) {
            cleanupFailedStaging(key)
            synchronized(writerLock) {
                if (writerJob === request && request.isActive) _state.update { it.copy(error = "CACHE_LIMIT_TOO_SMALL") }
            }
        } catch (_: Exception) {
            cleanupFailedStaging(key)
            synchronized(writerLock) {
                if (writerJob === request && request.isActive) _state.update { it.copy(error = "CACHE_WRITE_FAILED") }
            }
        } finally {
            synchronized(cache) {
                stagingKeys.remove(key)
                pinnedKeys.forEach { evictor.release(cache, it) }
            }
            synchronized(writerLock) {
                if (writerJob === request) {
                    writer = null
                    writerJob = null
                    _state.update { it.copy(cachingReference = null) }
                }
            }
            scheduleRefresh()
        }
    }

    private fun cleanupFailedStaging(key: String) {
        synchronized(cache) {
            if (stagingKeys.remove(key)) {
                runCatching { cache.removeResource(key) }
                scheduleRefresh()
            }
        }
    }

    fun cancelCaching() { synchronized(writerLock) { cancelWriterLocked() } }

    private fun cancelWriterLocked(): Job? {
        val previous = writerJob
        writer?.cancel()
        previous?.cancel()
        writer = null
        writerJob = null
        _state.update { it.copy(cachingReference = null) }
        return previous
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        ready.await()
        maintenance.withLock {
            val job = synchronized(writerLock) {
                clearing = true
                _state.update { it.copy(isBusy = true, error = null) }
                cancelWriterLocked()
            }
            try {
                job?.cancelAndJoin()
                operations.withLock {
                    synchronized(cache) {
                        stagingKeys.clear()
                        keysByReference.clear()
                        cache.keys.toList().forEach(cache::removeResource)
                        refreshNow()
                    }
                }
                preferences.clearRequested = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _state.update { it.copy(error = "CACHE_CLEAR_FAILED") } }
            finally {
                synchronized(writerLock) { clearing = false; _state.update { it.copy(isBusy = false) } }
            }
        }
    }

    suspend fun removeCachedTrack(reference: PlaybackReference) = withContext(Dispatchers.IO) {
        if (reference !is PlaybackReference.Provider) return@withContext
        ready.await()
        maintenance.withLock {
            val pendingWriter = synchronized(writerLock) {
                clearing = true
                _state.update { it.copy(isBusy = true, error = null) }
                if (_state.value.cachingReference == reference) cancelWriterLocked() else null
            }
            try {
                pendingWriter?.cancelAndJoin()
                synchronized(cache) {
                    for (key in cache.keys.toList()) {
                        val metadata = cache.getContentMetadata(key)
                        val refs = cacheReferences(key, metadata)
                        if (reference !in refs) continue
                        val remaining = refs - reference
                        if (remaining.isEmpty()) {
                            stagingKeys.remove(key)
                            cache.removeResource(key)
                        } else {
                            val nextOwner = physicalCacheReference(key)?.takeIf { it in remaining } ?: remaining.first()
                            val nextAliases = remaining.filter { it != nextOwner }.joinToString(",") { encodeCacheReference(it) }
                            cache.applyContentMetadataMutations(
                                key,
                                ContentMetadataMutations()
                                    .set("custom_aemusic_source", nextOwner.sourceId.value)
                                    .set("custom_aemusic_media", nextOwner.mediaId)
                                    .set("custom_aemusic_part", nextOwner.partId.orEmpty())
                                    .set("custom_aemusic_aliases", nextAliases),
                            )
                        }
                    }
                    refreshNow()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { it.copy(error = "CACHE_REMOVE_FAILED") }
            } finally {
                synchronized(writerLock) { clearing = false; _state.update { it.copy(isBusy = false) } }
            }
        }
    }

    private fun scheduleRefresh() {
        inventoryDirty = true
        refreshRequests.trySend(Unit)
    }
    private fun refreshSafely() {
        try { refreshNow() } catch (_: Exception) { _state.update { it.copy(error = "CACHE_STORAGE_ERROR") } }
    }
    private fun findComplete(reference: PlaybackReference): ResolvedStream? {
        complete[reference]?.takeIf(::isComplete)?.let { return it }
        // Recheck after a mutation to find newly completed or alternate renditions.
        // An ordinary miss in an unchanged inventory needs no scan.
        if (!inventoryDirty) return null
        refreshNow()
        return complete[reference]?.takeIf(::isComplete)
    }

    private fun isComplete(stream: ResolvedStream): Boolean {
        val key = stream.cacheKey ?: return false
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length > 0 && cache.isCached(key, 0, length)
    }
    private fun refreshNow() = synchronized(cache) {
        val found = mutableMapOf<PlaybackReference, ResolvedStream>()
        val inventory = mutableListOf<CachedSong>()
        keysByReference.clear()
        for (key in cache.keys) {
            val metadata = cache.getContentMetadata(key)
            val refs = cacheReferences(key, metadata)
            if (refs.isEmpty()) continue
            val owner = cacheReference(metadata) ?: physicalCacheReference(key) ?: refs.first()
            refs.forEach { ref -> keysByReference.getOrPut(ref) { mutableSetOf() }.add(key) }
            val length = ContentMetadata.getContentLength(metadata)
            val bytes = cache.getCachedSpans(key).sumOf { it.length }
            val completeSong = key !in stagingKeys && length > 0 && cache.isCached(key, 0, length)
            if (bytes > 0) inventory += CachedSong(owner, bytes, completeSong)
            if (!completeSong) continue
            val stream = ResolvedStream(
                uri = Uri.Builder().scheme("aemusic-cache").authority("song").appendPath(key).build().toString(),
                mimeType = metadata.get("custom_aemusic_mime", "")?.takeIf(String::isNotEmpty),
                codec = metadata.get("custom_aemusic_codec", "")?.takeIf(String::isNotEmpty),
                bitrate = metadata.get("custom_aemusic_bitrate", 0L).takeIf { it > 0 },
                qualityLabel = metadata.get("custom_aemusic_quality", "")?.takeIf(String::isNotEmpty), cacheKey = key,
            )
            for (reference in refs) {
                val existing = found[reference]
                if (existing == null || cachedRenditionOrder.compare(stream, existing) > 0) {
                    found[reference] = stream
                }
            }
        }
        complete = found.toMap()
        inventoryDirty = false
        _state.update { it.copy(sizeBytes = cache.cacheSpace, maxBytes = preferences.maxBytes, completeReferences = found.keys.toSet(), cachedSongs = aggregateCachedSongs(inventory)) }
    }

    private fun cacheReferences(key: String, metadata: ContentMetadata): Set<PlaybackReference.Provider> = buildSet {
        cacheReference(metadata)?.let(::add)
        physicalCacheReference(key)?.let(::add)
        metadata.get("custom_aemusic_aliases", "").orEmpty()
            .split(',')
            .filter(String::isNotBlank)
            .mapNotNull(::decodeCacheReference)
            .forEach(::add)
    }

    private fun cacheReference(metadata: ContentMetadata): PlaybackReference.Provider? {
        val source = metadata.get("custom_aemusic_source", "").orEmpty()
        val media = metadata.get("custom_aemusic_media", "").orEmpty()
        if (source.isBlank() || media.isBlank()) return null
        return PlaybackReference.Provider(MusicSourceId(source), media, metadata.get("custom_aemusic_part", "")?.takeIf(String::isNotEmpty))
    }

    private class CacheCapacityException : IOException()
}

internal fun aggregateCachedSongs(entries: List<CachedSong>): List<CachedSong> = entries
    .filter { it.cachedBytes > 0 }
    .groupBy(CachedSong::reference)
    .map { (reference, renditions) -> CachedSong(reference, renditions.sumOf { it.cachedBytes }, renditions.any { it.complete }) }
    .sortedWith(compareByDescending<CachedSong> { it.complete }.thenByDescending { it.cachedBytes })

/** A cache-only URI never falls back to a network URL, even after eviction. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private class CacheRoutingDataSource(
    private val online: DataSource,
    private val offline: DataSource,
    private val local: DataSource,
    private val retain: (String, Boolean) -> () -> Unit = { _, _ -> {} },
) : DataSource {
    private var active: DataSource = online
    private var releasePin: (() -> Unit)? = null
    override fun addTransferListener(transferListener: TransferListener) { online.addTransferListener(transferListener); offline.addTransferListener(transferListener); local.addTransferListener(transferListener) }
    override fun open(dataSpec: DataSpec): Long {
        releasePin?.invoke()
        releasePin = null
        val scheme = dataSpec.uri.scheme
        val isOffline = scheme == "aemusic-cache"
        active = when (scheme) { "aemusic-cache" -> offline; "http", "https" -> online; else -> local }
        val pin = dataSpec.key?.takeIf { isOffline || scheme == "http" || scheme == "https" }?.let { retain(it, isOffline) }
        return try {
            active.open(dataSpec).also { releasePin = pin }
        } catch (error: Throwable) {
            pin?.invoke()
            throw error
        }
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active.read(buffer, offset, length)
    override fun getUri(): Uri? = active.uri
    override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders
    override fun close() {
        try {
            active.close()
        } finally {
            releasePin?.invoke()
            releasePin = null
        }
    }
}
