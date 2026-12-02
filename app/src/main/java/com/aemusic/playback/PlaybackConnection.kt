package com.aemusic.playback

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.database.LibraryDataRepository
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import com.aemusic.provider.PlaybackResolver
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.ResolvedStream
import com.aemusic.provider.StreamQuality
import com.aemusic.provider.SourceCandidate
import com.aemusic.provider.SourceSelectionEngine
import com.aemusic.provider.isUsableForPlayback
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.TrackTrimSpec
import com.aemusic.core.diagnostics.DiagnosticEventStore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AeRepeatMode { Off, All, One }

data class PlaybackUiState(
    val connected: Boolean = false,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffleEnabled: Boolean = false,
    val repeatMode: AeRepeatMode = AeRepeatMode.Off,
    val error: String? = null,
    val technicalInfo: PlaybackTechnicalInfo? = null,
    val preferredQuality: StreamQuality = StreamQuality.Auto,
    val originalTrack: Track? = null,
    val cdRotation: CdRotationState = CdRotationState(),
    val canCacheCurrentTrack: Boolean = false,
    val queueTitle: String? = null,
) {
    val currentTrack: Track? get() = queue.getOrNull(currentIndex)
    val favoriteTargetTrack: Track? get() = originalTrack ?: currentTrack
}

data class PlaybackTechnicalInfo(
    val source: String,
    val bitrate: Long? = null,
    val mimeType: String? = null,
    val codec: String? = null,
    val qualityLabel: String? = null,
    val replacementSource: String? = null,
    val cacheFallbackReason: ProviderFailure? = null,
    val replacementSuspectedNonOriginal: Boolean = false,
    val staticReplayGainDb: Float? = null,
)

class PlaybackConnection(
    context: Context,
    private val libraryDataRepository: LibraryDataRepository,
    private val playbackResolver: PlaybackResolver,
    private val diagnostics: DiagnosticEventStore,
    private val sourceSelectionEngine: SourceSelectionEngine? = null,
    private val cacheManager: PlaybackCacheManager? = null,
    private val metadataLookup: (suspend (Track) -> Track)? = null,
    private val trackOrganizationStore: TrackOrganizationStore? = null,
    private val loudnessNormalizer: LoudnessNormalizerAudioProcessor? = null,
    private val loudnessTagLookup: (suspend (Track) -> TrackLoudnessHint?)? = null,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cdRotationTimeline = CdRotationTimeline()
    private val _state = MutableStateFlow(PlaybackUiState())
    /** Transport events include a position sample. Advancing time alone updates [positionMs]. */
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()
    private var controller: MediaController? = null
    private val pendingActions = mutableListOf<(MediaController) -> Unit>()
    private var queue: List<Track> = emptyList()
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playCountTracker = PlayCountTracker()
    private var metadataRequest: Pair<Long, TrackKey>? = null
    private var metadataJob: Job? = null
    private var loudnessRequest: Pair<Long, TrackKey>? = null
    private var loudnessJob: Job? = null
    private var restored = false
    private val sessionCheckpoint = PlaybackSessionCheckpoint()
    private var pendingSessionWrite: PlaybackSessionWrite? = null
    private var sessionWriteJob: Job? = null
    private var technicalInfo: PlaybackTechnicalInfo? = null
    private var preferredQuality = StreamQuality.Auto
    private var activeQueueTitle: String? = null
    private var queueGeneration = 0L
    private var selectionGeneration = 0L
    private val resolvedStreams = mutableMapOf<Int, ResolvedStream>()
    private val fallbackPositions = mutableMapOf<Int, Int>()
    private val streamRefreshAttempts = mutableMapOf<Int, Int>()
    private val autoFallbackAttempts = mutableMapOf<Int, Int>()
    private val resolutionJobs = mutableMapOf<Int, Job>()
    private var resolvingIndex: Int? = null
    private var playWhenResolved = false
    private var resolutionError: String? = null
    private val activeReplacements = mutableMapOf<Int, Track>()
    private val activeReplacementSuspect = mutableMapOf<Int, Boolean>()
    private val originalTrackMap = mutableMapOf<TrackKey, Track>()
    private var nextTrackPrefetchEnabled = true
    private val playbackHistory = mutableListOf<Int>()
    private var userSoughtBeforeTrimStart = false
    private var outroTriggeredMediaToken: String? = null
    // Applies only to the explicit rendition selected for this queue entry. Keep its offline rollback
    // separate from resolvedStreams, which now holds the replacement handed to Media3.
    private data class ManualRendition(val index: Int, val previousTrack: Track, val offline: ResolvedStream?)
    private var manualRendition: ManualRendition? = null
    @Volatile private var trackCatalogProvider: () -> Map<TrackKey, Track> = { emptyMap() }

    fun setTrackCatalogProvider(provider: () -> Map<TrackKey, Track>) {
        trackCatalogProvider = provider
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            playCountTracker.onTransition(mediaItem?.mediaId)
            userSoughtBeforeTrimStart = false
            outroTriggeredMediaToken = null
            resetTrackLoudnessHint()
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (player !== controller) return
            val index = player.currentMediaItemIndex
            if (index in queue.indices) updateTechnicalInfo(index)
            val settledPosition = events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && !player.isPlaying)
            publish(player, settledPosition)

            if (index !in queue.indices || !player.playWhenReady) return
            val entering = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) || events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
            if (manualRendition?.index != index) manualRendition = null
            if (queue[index].playbackRef is PlaybackReference.Provider &&
                (!hasUsableStream(index) || (entering && shouldInstallIndexedCache(index)))) {
                player.pause()
                selectIndex(index, player.currentPosition, shouldPlay = true)
            } else {
                val trim = activeTrim(index)
                if (player.playbackState == Player.STATE_READY && trim != null && trim.startMs > 0L &&
                    !userSoughtBeforeTrimStart && player.currentPosition < trim.startMs - 400L
                ) {
                    player.seekTo(trim.startMs)
                }
                prefetch(player.nextMediaItemIndex)
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            val index = controller?.currentMediaItemIndex ?: -1
            val player = controller ?: return
            val transportFailure = player.playWhenReady &&
                (error.errorCodeName.contains("IO_") || error.errorCodeName.contains("BAD_HTTP_STATUS"))
            val pos = controller?.currentPosition ?: 0L
            val currentItem = queue.getOrNull(index)
            val fallbackOriginal = currentItem?.let { originalTrackMap[it.key()] }
            val manual = manualRendition?.takeIf { it.index == index }
            val offline = manual?.offline ?: currentItem?.let { indexedStream(it) }
            val activeStream = resolvedStreams[index]
            if (offline != null && offline.cacheKey != activeStream?.cacheKey && currentItem != null) {
                manualRendition = null
                cancelResolutions()
                ++selectionGeneration
                if (manual?.offline != null) {
                    queue = queue.toMutableList().apply { this[index] = manual.previousTrack }
                    activeReplacements.remove(index)
                    activeReplacementSuspect.remove(index)
                }
                rememberResolvedStream(index, offline)
                resolutionError = null
                installStream(player, index, offline, pos, player.playWhenReady)
                return
            }
            if (activeStream == null && currentItem?.playbackRef is PlaybackReference.Provider && player.playWhenReady) {
                if (index != resolvingIndex) selectIndex(index, pos, shouldPlay = true)
                return
            }
            if (currentItem?.playbackRef is PlaybackReference.Local && fallbackOriginal != null &&
                (autoFallbackAttempts[index] ?: 0) < 1
            ) {
                autoFallbackAttempts[index] = 1
                activeReplacements.remove(index)
                activeReplacementSuspect.remove(index)
                resolvedStreams.remove(index)
                fallbackPositions.remove(index)
                queue = queue.toMutableList().apply { this[index] = fallbackOriginal }
                diagnostics.record(
                    "playback",
                    "merged-local-error-fallback",
                    fallbackOriginal.sourceId.value,
                    fallbackOriginal.id.value,
                    "retry",
                    error.errorCodeName,
                )
                selectIndex(index, pos, shouldPlay = true, allowLocalSibling = false)
                return
            } else if (transportFailure && index in queue.indices && tryNextFallback(index, pos)) {
                return
            } else if (transportFailure && index in queue.indices && queue[index].playbackRef is PlaybackReference.Provider &&
                (streamRefreshAttempts[index] ?: 0) < MAX_STREAM_REFRESH_ATTEMPTS
            ) {
                streamRefreshAttempts[index] = (streamRefreshAttempts[index] ?: 0) + 1
                resolvedStreams.remove(index)
                fallbackPositions.remove(index)
                selectIndex(index, pos, shouldPlay = true, preferCached = false)
            } else if (transportFailure && index in queue.indices &&
                queue[index].playbackRef is PlaybackReference.Provider &&
                queue[index].sourceId.value != "webdav" &&
                sourceSelectionEngine != null &&
                (autoFallbackAttempts[index] ?: 0) < 1
            ) {
                autoFallbackAttempts[index] = 1
                tryAutoFallbackOnError(index, pos, error.errorCodeName)
            } else {
                resolutionError = error.errorCodeName
                currentDiagnosticTrack()?.let { diagnostics.record("playback", "media3", it.sourceId.value, it.id.value, "failure", error.errorCodeName) }
                _state.value = _state.value.copy(error = resolutionError, isBuffering = false)
            }
        }
    }

    private val progressTicker = object : Runnable {
        override fun run() {
            val player = controller ?: return
            val transport = _state.value
            if (!player.isPlaying || transport.currentIndex != player.currentMediaItemIndex ||
                transport.canCacheCurrentTrack != canCacheTrack(player.currentMediaItemIndex)
            ) {
                publish(player)
                return
            }
            val pos = publishPosition(player, transport.durationMs)
            val trimEnd = activeTrim(player.currentMediaItemIndex)?.endMs
            val interval = if (trimEnd != null && trimEnd - pos <= 2_500L) 150L else PROGRESS_INTERVAL_MS
            mainHandler.postDelayed(this, interval)
        }
    }

    private var connecting = false
    private var connectionGeneration = 0L

    init { ensureConnected() }

    fun ensureConnected() {
        if (controller != null || connecting) return
        connecting = true
        val connection = ++connectionGeneration
        val token = SessionToken(appContext, ComponentName(appContext, AePlaybackService::class.java))
        val future = MediaController.Builder(appContext, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(disconnectedController: MediaController) {
                    if (connection != connectionGeneration || controller !== disconnectedController) return
                    controller = null
                    resetDisconnectedState()
                }
            })
            .buildAsync()
        future.addListener(
            {
                val connectedController = try {
                    future.get()
                } catch (error: Exception) {
                    if (connection != connectionGeneration) return@addListener
                    connecting = false
                    Log.e(TAG, "Unable to connect to playback service", error)
                    _state.value = _state.value.copy(error = "PLAYBACK_CONNECTION_FAILED")
                    return@addListener
                }
                if (connection != connectionGeneration) { connectedController.release(); return@addListener }
                connecting = false
                if (!connectedController.isConnected) {
                    _state.value = _state.value.copy(connected = false, error = "PLAYBACK_CONNECTION_FAILED")
                    return@addListener
                }
                controller = connectedController.also {
                    it.addListener(playerListener)
                }
                _state.value = _state.value.copy(connected = true)
                pendingActions.toList().also { pendingActions.clear() }.forEach { it(connectedController) }
                publish(connectedController)
                if (connectedController.mediaItemCount == 0) {
                    restorePlaybackSession()
                }
            },
            { command -> mainHandler.post(command) },
        )
    }

    fun play(requestedQueue: List<Track>, startIndex: Int) =
        playAt(requestedQueue, startIndex, 0, shouldPlay = true, queueTitle = null)

    fun play(requestedQueue: List<Track>, startIndex: Int, queueTitle: String?) =
        playAt(requestedQueue, startIndex, 0, shouldPlay = true, queueTitle = queueTitle)

    private fun playAt(
        requestedQueue: List<Track>,
        startIndex: Int,
        startPositionMs: Long,
        shouldPlay: Boolean,
        restoredShuffle: Boolean? = null,
        restoredRepeatMode: Int? = null,
        fromCheckpoint: Boolean = false,
        queueTitle: String? = activeQueueTitle,
    ) {
        if (requestedQueue.isEmpty()) return
        val playableIndex = startIndex.coerceIn(requestedQueue.indices)
        val generation = ++queueGeneration
        activeQueueTitle = queueTitle
        playCountTracker.resetForNewPlayback()
        cancelResolutions()
        resetTrackLoudnessHint()
        resolvedStreams.clear()
        fallbackPositions.clear()
        streamRefreshAttempts.clear()
        autoFallbackAttempts.clear()
        activeReplacements.clear()
        activeReplacementSuspect.clear()
        userSoughtBeforeTrimStart = false
        outroTriggeredMediaToken = null
        manualRendition = null
        queue = requestedQueue.toList()
        val durationMs = queue[playableIndex].duration.milliseconds
        val startPosition = effectiveTrackStartMs(startPositionMs, activeTrim(playableIndex), durationMs)
        resolutionError = null
        updateTechnicalInfo(playableIndex)
        _positionMs.value = startPosition
        _state.value = _state.value.copy(
            queue = queue,
            currentIndex = playableIndex,
            positionMs = startPosition,
            durationMs = durationMs,
            isPlaying = false,
            isBuffering = shouldPlay,
            error = null,
            canCacheCurrentTrack = false,
            queueTitle = activeQueueTitle,
        )
        withController { player ->
            if (generation != queueGeneration) return@withController
            player.pause()
            player.stop()
            player.setMediaItems(initialMediaItems(queue), playableIndex, startPosition)
            restoredShuffle?.let { player.shuffleModeEnabled = it }
            restoredRepeatMode?.takeIf(::isValidRepeatMode)?.let { player.repeatMode = it }
            if (fromCheckpoint) {
                // Disk already has this checkpoint. The first changed state will write the next one.
                sessionCheckpoint.capture(queue, generation, playableIndex, startPosition, player.shuffleModeEnabled, player.repeatMode)
            }
            // A restored session only installs its queue and position. Opening it stays idle.
            if (shouldPlay) selectIndex(playableIndex, startPosition, shouldPlay = true)
            else publish(player)
        }
    }

    fun setPreferredQuality(quality: StreamQuality, refreshCurrent: Boolean = true) {
        if (!refreshCurrent && preferredQuality == quality) return
        preferredQuality = quality
        _state.value = _state.value.copy(preferredQuality = quality)
        if (!refreshCurrent) return
        val current = _state.value
        val shouldPlay = current.isPlaying || controller?.playWhenReady == true || (resolvingIndex != null && playWhenResolved)
        val rollback = current.currentTrack?.let { manualSelection(current.currentIndex, it) }
        val position = controller?.currentPosition ?: _positionMs.value
        invalidateProviderStreams()
        manualRendition = rollback
        if (current.currentIndex in queue.indices) {
            selectIndex(current.currentIndex, position, shouldPlay = shouldPlay, preferCached = false)
        }
    }

    fun setNextTrackPrefetchEnabled(enabled: Boolean) {
        nextTrackPrefetchEnabled = enabled
        if (!enabled) {
            resolutionJobs.keys.filter { it != resolvingIndex }.forEach { index ->
                resolutionJobs.remove(index)?.cancel()
            }
        } else {
            controller?.takeIf { it.playWhenReady }?.nextMediaItemIndex?.let(::prefetch)
        }
    }

    fun invalidateProviderStreams() {
        manualRendition = null
        sourceSelectionEngine?.clearCache()
        activeReplacements.clear()
        activeReplacementSuspect.clear()
        resolvedStreams.keys.filter { index -> queue.getOrNull(index)?.playbackRef is PlaybackReference.Provider }.forEach { index ->
            resolvedStreams.remove(index)
            fallbackPositions.remove(index)
            streamRefreshAttempts.remove(index)
            autoFallbackAttempts.remove(index)
        }
        cancelResolutions()
        controller?.let { publish(it) }
    }

    fun restorePlaybackSession() {
        if (restored) return
        restored = true
        val generation = queueGeneration
        val pendingWrites = sessionWriteJob
        persistenceScope.launch {
            try {
                pendingWrites?.join()
                val restoredData = libraryDataRepository.restorePlaybackSessionWithTracks() ?: return@launch
                val stored = restoredData.first
                val restoredQueue = restoredData.second
                val currentKey = TrackKey(stored.session.currentSourceId, stored.session.currentTrackId)
                val restoredIndex = restoredQueue.indexOfFirst { it.key() == currentKey }.takeIf { it >= 0 } ?: 0
                if (restoredIndex !in restoredQueue.indices) return@launch
                mainHandler.post {
                    // A user selection made while Room was loading takes precedence.
                    if (generation != queueGeneration || queue.isNotEmpty()) return@post
                    playAt(
                        restoredQueue,
                        restoredIndex,
                        stored.session.positionMs,
                        shouldPlay = false,
                        restoredShuffle = stored.session.shuffleEnabled,
                        restoredRepeatMode = stored.session.repeatMode,
                        fromCheckpoint = true,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Unable to restore playback session", error)
            }
        }
    }

    fun restoreWhenAvailable(tracks: List<Track> = emptyList()) {
        restorePlaybackSession()
    }

    fun playPause() = withController { player ->
        val index = player.currentMediaItemIndex
        when (playPauseAction(index == resolvingIndex, player.playWhenReady, player.playbackState)) {
            PlayPauseAction.TogglePending -> {
                playWhenResolved = !playWhenResolved
                publish(player)
            }
            PlayPauseAction.Pause -> player.pause()
            PlayPauseAction.Play -> {
                if (index in queue.indices && (!hasUsableStream(index) || shouldInstallIndexedCache(index))) {
                    val position = if (player.playbackState == Player.STATE_ENDED) 0L else player.currentPosition
                    selectIndex(index, position, shouldPlay = true)
                } else {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                    player.play()
                }
            }
        }
    }
    fun seekTo(positionMs: Long) = withController { player ->
        val durationMs = player.duration.takeIf { it > 0 }
        val safePos = safeSeekPosition(positionMs, durationMs)
        val trim = activeTrim(player.currentMediaItemIndex)
        userSoughtBeforeTrimStart = trim != null && safePos < trim.startMs
        if (trim?.endMs == null || safePos < trim.endMs - 1_000L) {
            outroTriggeredMediaToken = null
        }
        player.seekTo(safePos)
    }
    fun seekToIndex(index: Int) = selectIndex(index, 0, shouldPlay = true)
    fun replaceCurrentSource(candidate: SourceCandidate) {
        val current = _state.value
        val index = current.currentIndex
        if (index !in queue.indices) return
        val generation = queueGeneration
        val selection = ++selectionGeneration
        val original = queue[index]
        val manual = manualSelection(index, original)
        manualRendition = manual
        resetTrackLoudnessHint()
        val rootOriginal = originalTrackMap[original.key()] ?: original
        originalTrackMap[candidate.track.key()] = rootOriginal
        activeReplacements[index] = candidate.track
        activeReplacementSuspect[index] = candidate.isSuspectedNonOriginal
        queue = queue.toMutableList().apply { this[index] = candidate.track }
        fallbackPositions[index] = 0
        streamRefreshAttempts.remove(index)
        autoFallbackAttempts.remove(index)
        val preservedPos = _positionMs.value.coerceAtLeast(0L)
        val shouldPlay = current.isPlaying || current.error != null || controller?.playWhenReady == true ||
            (resolvingIndex == index && playWhenResolved)
        if (candidate.stream.isUsableForPlayback()) {
            resolutionJobs.remove(index)?.cancel()
            if (resolvingIndex == index) resolvingIndex = null
            playWhenResolved = shouldPlay
            resolutionError = null
            val stream = candidate.stream.forCacheSource(candidate.track)
            rememberResolvedStream(index, stream)
            diagnostics.record(
                "playback",
                "manual-source-hotswap",
                rootOriginal.sourceId.value,
                rootOriginal.id.value,
                "success",
                "target=${candidate.track.sourceId.value}; score=${candidate.matchScore}",
            )
            withController { player ->
                if (generation != queueGeneration || selection != selectionGeneration) return@withController
                if (index < player.mediaItemCount) {
                    player.replaceMediaItem(index, candidate.track.toMediaItem(stream))
                }
                player.seekTo(index, preservedPos)
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                if (shouldPlay) player.play() else player.pause()
                updateTechnicalInfo(index)
                publish(player)
            }
        } else {
            resolvedStreams.remove(index)
            cancelResolutions()
            selectIndex(index, preservedPos, shouldPlay = shouldPlay, preferCached = false)
        }
    }

    fun replaceCurrentTrack(track: Track) {
        val current = _state.value
        val index = current.currentIndex
        if (index !in queue.indices) return
        val original = queue[index]
        val rootOriginal = originalTrackMap[original.key()] ?: original
        originalTrackMap[track.key()] = rootOriginal
        val updated = queue.toMutableList().apply { this[index] = track }
        playAt(updated, index, _positionMs.value, shouldPlay = current.isPlaying || current.error != null)
    }
    fun previous() = withController { player ->
        val index = player.currentMediaItemIndex
        val trimStart = activeTrim(index)?.startMs ?: 0L
        if (shouldRestartCurrentTrack(player.currentPosition, trimStart)) {
            player.seekTo(trimStart)
        } else if (player.shuffleModeEnabled && playbackHistory.isNotEmpty()) {
            val prevIndex = playbackHistory.removeLastOrNull()
            if (prevIndex != null && prevIndex in queue.indices) {
                selectIndex(prevIndex, 0, true)
            } else {
                player.previousMediaItemIndex.takeIf { it >= 0 }?.let { selectIndex(it, 0, true) }
            }
        } else {
            player.previousMediaItemIndex.takeIf { it >= 0 }?.let { selectIndex(it, 0, true) }
        }
    }
    fun next() = withController { player ->
        val currentIdx = player.currentMediaItemIndex
        if (currentIdx in queue.indices) {
            playbackHistory.add(currentIdx)
            if (playbackHistory.size > 50) playbackHistory.removeAt(0)
        }
        val nextIndex = if (player.shuffleModeEnabled) {
            val candidate = player.nextMediaItemIndex.takeIf { it >= 0 }
            if (candidate != null) {
                candidate
            } else if (queue.size > 1) {
                (queue.indices.toList() - currentIdx).randomOrNull()
            } else null
        } else {
            player.nextMediaItemIndex.takeIf { it >= 0 }
                ?: if (player.repeatMode == Player.REPEAT_MODE_ALL && queue.isNotEmpty()) 0 else null
        }
        nextIndex?.let { selectIndex(it, 0, true) }
    }
    fun retry() {
        val current = _state.value
        if (current.currentIndex in queue.indices) {
            resolvedStreams.remove(current.currentIndex)
            fallbackPositions.remove(current.currentIndex)
            streamRefreshAttempts.remove(current.currentIndex)
            autoFallbackAttempts.remove(current.currentIndex)
            activeReplacements.remove(current.currentIndex)
            activeReplacementSuspect.remove(current.currentIndex)
            selectIndex(current.currentIndex, _positionMs.value, shouldPlay = true)
        }
    }
    fun removeFromQueue(index: Int) {
        if (index !in queue.indices || queue.size <= 1) return
        val current = _state.value
        val currentIndex = current.currentIndex
        if (index == currentIndex) {
            val updated = removeQueueItem(queue, index)
            val restoredIndex = index.coerceAtMost(updated.lastIndex)
            playAt(updated, restoredIndex, 0L, shouldPlay = current.isPlaying, queueTitle = activeQueueTitle)
            return
        }
        val generation = queueGeneration
        val updated = removeQueueItem(queue, index)
        if (updated.size == queue.size) return
        removeIndexedMapsForRemove(index)
        val nextCurrentIndex = if (currentIndex >= 0 && index < currentIndex) currentIndex - 1 else currentIndex
        queue = updated
        _state.value = _state.value.copy(queue = queue, currentIndex = nextCurrentIndex)
        withController { player ->
            if (generation != queueGeneration) return@withController
            if (index < player.mediaItemCount) {
                player.removeMediaItem(index)
            }
            publish(player)
        }
    }

    fun insertQueueItem(index: Int, track: Track) {
        if (queue.isEmpty()) {
            play(listOf(track), 0, activeQueueTitle)
            return
        }
        val insertIndex = index.coerceIn(0, queue.size)
        val generation = queueGeneration
        val currentIndex = _state.value.currentIndex
        val nextCurrentIndex = if (currentIndex >= 0 && insertIndex <= currentIndex) currentIndex + 1 else currentIndex
        val mutable = queue.toMutableList()
        mutable.add(insertIndex, track)
        shiftIndexedMapsForInsert(insertIndex)
        queue = mutable.toList()
        _state.value = _state.value.copy(queue = queue, currentIndex = nextCurrentIndex)
        withController { player ->
            if (generation != queueGeneration) return@withController
            val cached = indexedStream(track)
            if (cached != null) resolvedStreams[insertIndex] = cached
            val safeAddAt = insertIndex.coerceIn(0, player.mediaItemCount)
            player.addMediaItem(safeAddAt, track.toMediaItem(cached ?: placeholderStream(track)))
            publish(player)
        }
    }

    private fun removeIndexedMapsForRemove(removeIndex: Int) {
        shiftIntKeysAfterRemove(resolvedStreams, removeIndex)
        shiftIntKeysAfterRemove(fallbackPositions, removeIndex)
        shiftIntKeysAfterRemove(streamRefreshAttempts, removeIndex)
        shiftIntKeysAfterRemove(autoFallbackAttempts, removeIndex)
        shiftIntKeysAfterRemove(activeReplacements, removeIndex)
        shiftIntKeysAfterRemove(activeReplacementSuspect, removeIndex)
        resolutionJobs.remove(removeIndex)?.cancel()
        shiftIntKeysAfterRemove(resolutionJobs, removeIndex)
        resolvingIndex = resolvingIndex?.let { idx ->
            when {
                idx == removeIndex -> null
                idx > removeIndex -> idx - 1
                else -> idx
            }
        }
        manualRendition = manualRendition?.let {
            when {
                it.index == removeIndex -> null
                it.index > removeIndex -> it.copy(index = it.index - 1)
                else -> it
            }
        }
        val remappedHistory = playbackHistory.mapNotNull { idx ->
            when {
                idx == removeIndex -> null
                idx > removeIndex -> idx - 1
                else -> idx
            }
        }
        playbackHistory.clear()
        playbackHistory.addAll(remappedHistory)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) return
        val generation = queueGeneration
        queue = moveQueueItemInList(queue, fromIndex, toIndex)
        moveIndexedMapsForMove(fromIndex, toIndex)
        val currentIndex = _state.value.currentIndex
        val nextCurrentIndex = moveIndexAfterReorder(currentIndex, fromIndex, toIndex)
        _state.value = _state.value.copy(queue = queue, currentIndex = nextCurrentIndex)
        withController { player ->
            if (generation != queueGeneration) return@withController
            if (fromIndex < player.mediaItemCount && toIndex < player.mediaItemCount) {
                player.moveMediaItem(fromIndex, toIndex)
            }
            publish(player)
        }
    }

    fun applyTrimToCurrentTrack(track: Track) {
        val current = _state.value
        val index = current.currentIndex
        if (index !in queue.indices) return
        val currentTrack = queue[index]
        if (currentTrack.key() != track.key() && originalTrackMap[currentTrack.key()]?.key() != track.key()) return
        val trim = activeTrim(index) ?: return
        val position = _positionMs.value
        val duration = current.durationMs
        if (trim.startMs > 0L && position < trim.startMs) {
            seekTo(trim.startMs)
        } else if (trim.endMs != null && position >= trim.endMs) {
            val previewTarget = (trim.endMs - 2_000L).coerceAtLeast(trim.startMs)
            if (duration <= 0L || previewTarget < duration) {
                seekTo(previewTarget)
            }
        }
    }

    fun playNext(track: Track) {
        if (queue.isEmpty()) {
            play(listOf(track), 0)
            return
        }
        val current = _state.value
        val (updated, insertIndex) = insertPlayNext(queue, current.currentIndex, track)
        val generation = queueGeneration
        shiftIndexedMapsForInsert(insertIndex)
        queue = updated
        _state.value = _state.value.copy(queue = queue)
        withController { player ->
            if (generation != queueGeneration) return@withController
            val cached = indexedStream(track)
            if (cached != null) resolvedStreams[insertIndex] = cached
            player.addMediaItem(insertIndex, track.toMediaItem(cached ?: placeholderStream(track)))
            publish(player)
        }
    }

    private fun shiftIndexedMapsForInsert(insertIndex: Int) {
        shiftIntKeysAfterInsert(resolvedStreams, insertIndex)
        shiftIntKeysAfterInsert(fallbackPositions, insertIndex)
        shiftIntKeysAfterInsert(streamRefreshAttempts, insertIndex)
        shiftIntKeysAfterInsert(autoFallbackAttempts, insertIndex)
        shiftIntKeysAfterInsert(activeReplacements, insertIndex)
        shiftIntKeysAfterInsert(activeReplacementSuspect, insertIndex)
        shiftIntKeysAfterInsert(resolutionJobs, insertIndex)
        resolvingIndex?.let { idx -> if (idx >= insertIndex) resolvingIndex = idx + 1 }
        manualRendition?.let { if (it.index >= insertIndex) manualRendition = it.copy(index = it.index + 1) }
    }

    private fun moveIndexedMapsForMove(fromIndex: Int, toIndex: Int) {
        moveIntMapKey(resolvedStreams, fromIndex, toIndex)
        moveIntMapKey(fallbackPositions, fromIndex, toIndex)
        moveIntMapKey(streamRefreshAttempts, fromIndex, toIndex)
        moveIntMapKey(autoFallbackAttempts, fromIndex, toIndex)
        moveIntMapKey(activeReplacements, fromIndex, toIndex)
        moveIntMapKey(activeReplacementSuspect, fromIndex, toIndex)
        moveIntMapKey(resolutionJobs, fromIndex, toIndex)
        resolvingIndex = resolvingIndex?.let { moveIndexAfterReorder(it, fromIndex, toIndex) }
        manualRendition = manualRendition?.let { it.copy(index = moveIndexAfterReorder(it.index, fromIndex, toIndex)) }
    }
    fun setShuffle(enabled: Boolean) = withController { it.shuffleModeEnabled = enabled }
    fun cycleRepeat() = withController { player ->
        player.repeatMode = nextRepeatMode(player.repeatMode)
    }

    fun prepareForSleepAction() {
        cancelResolutions()
        playWhenResolved = false
        pendingActions.clear()
        // Update the client's optimistic playWhenReady mask before the service pause is delivered.
        controller?.let { player ->
            player.pause()
            // The sleep action may release the controller before its pause event is delivered.
            publishPosition(player, _state.value.durationMs, settledPosition = true)
        }
        if (controller == null && queue.isNotEmpty()) {
            val generation = queueGeneration
            val tracks = queue
            val index = _state.value.currentIndex.coerceIn(tracks.indices)
            val position = _positionMs.value
            pendingActions.add { player ->
                if (generation == queueGeneration) {
                    player.setMediaItems(initialMediaItems(tracks), index, position)
                    player.pause()
                }
            }
        }
        _state.value = _state.value.copy(isPlaying = false, isBuffering = false)
    }

    fun disconnectForSleep() {
        prepareForSleepAction()
        val disconnectedController = controller
        controller = null
        disconnectedController?.removeListener(playerListener)
        resetDisconnectedState()
        disconnectedController?.release()
    }

    private fun resetDisconnectedState() {
        metadataJob?.cancel()
        metadataRequest = null
        resetTrackLoudnessHint()
        pendingActions.clear()
        ++connectionGeneration
        ++queueGeneration
        ++selectionGeneration
        connecting = false
        restored = false
        manualRendition = null
        mainHandler.removeCallbacks(progressTicker)
        cancelResolutions()
        playWhenResolved = false
        queue = emptyList()
        resolvedStreams.clear()
        fallbackPositions.clear()
        streamRefreshAttempts.clear()
        autoFallbackAttempts.clear()
        activeReplacements.clear()
        activeReplacementSuspect.clear()
        userSoughtBeforeTrimStart = false
        outroTriggeredMediaToken = null
        originalTrackMap.clear()
        technicalInfo = null
        cdRotationTimeline.update(null, false, SystemClock.elapsedRealtime())
        _positionMs.value = 0L
        _state.value = PlaybackUiState(preferredQuality = preferredQuality)
    }

    fun cacheCurrentTrack() {
        val index = _state.value.currentIndex
        val track = queue.getOrNull(index) ?: return
        val stream = resolvedStreams[index] ?: return
        val protected = manualRendition?.takeIf { it.index == index }?.offline?.cacheKey?.let { oldKey ->
            cacheManager?.indexedOfflineStreams()?.entries?.firstOrNull { it.value.cacheKey == oldKey }?.key
        }
        cacheManager?.cacheTrack(track, stream, protected)
    }

    fun preloadAndCacheTrack(track: Track, onComplete: ((Boolean) -> Unit)? = null) {
        val cache = cacheManager ?: run { onComplete?.invoke(false); return }
        if (track.playbackRef is PlaybackReference.Local) {
            onComplete?.invoke(true)
            return
        }
        val quality = preferredQuality
        persistenceScope.launch {
            var success = false
            try {
                val existing = cache.offlineStream(track.playbackRef)
                if (existing != null) {
                    success = true
                } else {
                    val stream = when (val result = playbackResolver.resolve(track.playbackRef, quality, preferCached = true)) {
                        is ProviderResult.Success -> result.value
                        is ProviderResult.Failure -> sourceSelectionEngine?.findBestReplacement(track, quality = quality)
                            ?.let { it.stream.forCacheSource(it.track) }
                    }
                    if (stream != null && stream.isUsableForPlayback()) {
                        cache.cacheTrack(track, stream)
                        success = true
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                success = false
            }
            mainHandler.post { onComplete?.invoke(success) }
        }
    }

    fun clearTrackCache(track: Track, onComplete: (() -> Unit)? = null) {
        val cache = cacheManager ?: run { onComplete?.invoke(); return }
        val catalog = trackCatalogProvider()
        val references = buildList {
            add(track.playbackRef)
            trackOrganizationStore?.state?.value?.siblingKeys(track.key()).orEmpty().forEach { siblingKey ->
                val known = catalog[siblingKey]?.playbackRef
                (cachedMemberReference(siblingKey, known, cache.state.value.completeReferences) ?: known)?.let(::add)
            }
        }.filterIsInstance<PlaybackReference.Provider>().distinct()
        if (references.isEmpty()) {
            onComplete?.invoke()
            return
        }
        persistenceScope.launch {
            references.forEach { ref ->
                cache.removeCachedTrack(ref)
            }
            mainHandler.post {
                references.forEach(::invalidateCachedStream)
                onComplete?.invoke()
            }
        }
    }

    fun invalidateCachedStream(reference: PlaybackReference) {
        val indexes = resolvedStreams.filter { (index, stream) -> queue.getOrNull(index)?.playbackRef == reference && stream.cacheKey != null }.keys.toList()
        indexes.forEach { index ->
            resolvedStreams.remove(index)
            fallbackPositions.remove(index)
            streamRefreshAttempts.remove(index)
            autoFallbackAttempts.remove(index)
        }
    }

    private fun rememberResolvedStream(index: Int, stream: ResolvedStream) {
        resolvedStreams[index] = stream
        queue.getOrNull(index)?.let { cacheManager?.rememberStream(it, stream) }
    }

    private fun withController(action: (MediaController) -> Unit) {
        controller?.let(action) ?: run { pendingActions.add(action); ensureConnected() }
    }

    private fun cancelResolutions() {
        resolutionJobs.values.forEach(Job::cancel)
        resolutionJobs.clear()
        resolvingIndex = null
        playWhenResolved = false
    }

    private fun indexedStream(track: Track): ResolvedStream? =
        cacheManager?.indexedOfflineStreams()?.get(track.playbackRef)

    private fun shouldInstallIndexedCache(index: Int): Boolean {
        if (resolvingIndex == index || manualRendition?.index == index) return false
        val cached = queue.getOrNull(index)?.let(::indexedStream) ?: return false
        return cached.cacheKey != resolvedStreams[index]?.cacheKey
    }

    private fun initialMediaItems(tracks: List<Track>): List<MediaItem> {
        val cached = cacheManager?.indexedOfflineStreams().orEmpty()
        return tracks.mapIndexed { index, track ->
            val stream = cached[track.playbackRef]
            if (stream != null) resolvedStreams[index] = stream
            track.toMediaItem(stream ?: placeholderStream(track))
        }
    }

    private fun manualSelection(index: Int, current: Track): ManualRendition {
        val offline = resolvedStreams[index]?.takeIf { it.cacheKey != null } ?: indexedStream(current)
        if (offline == null) manualRendition?.takeIf { it.index == index && it.offline != null }?.let { return it }
        return ManualRendition(index, current, offline)
    }

    private fun installStream(player: MediaController, index: Int, stream: ResolvedStream, position: Long, shouldPlay: Boolean) {
        if (index !in queue.indices || index >= player.mediaItemCount) return
        player.replaceMediaItem(index, queue[index].toMediaItem(stream))
        player.seekTo(index, position.coerceAtLeast(0))
        if (player.playbackState == Player.STATE_IDLE || player.playerError != null) player.prepare()
        if (shouldPlay) player.play() else player.pause()
        updateTechnicalInfo(index)
        publish(player)
    }

    private fun selectIndex(
        index: Int,
        positionMs: Long,
        shouldPlay: Boolean,
        preferCached: Boolean = true,
        allowLocalSibling: Boolean = true,
    ) {
        if (index !in queue.indices) return
        if (resolvingIndex == index) {
            playWhenResolved = shouldPlay
            controller?.let { publish(it) }
            return
        }
        val generation = queueGeneration
        val selection = ++selectionGeneration
        val manual = manualRendition?.takeIf { it.index == index }
        if (manual == null) manualRendition = null
        val cacheFirst = preferCached && manual == null
        cancelResolutions()
        resetTrackLoudnessHint()
        playWhenResolved = shouldPlay
        userSoughtBeforeTrimStart = false
        outroTriggeredMediaToken = null
        val existing = resolvedStreams[index]
        val selected = queue[index]
        val effectivePos = effectiveTrackStartMs(positionMs, activeTrim(index), selected.duration.milliseconds)
        val indexed = if (cacheFirst) indexedStream(selected) else null
        val immediate = indexed ?: existing?.takeIf {
            preferCached && manual != null && it.isUsableForPlayback()
        }
        if (selected.playbackRef is PlaybackReference.Local || immediate != null) {
            resolvingIndex = null
            resolutionError = null
            withController { player ->
                if (generation != queueGeneration || selection != selectionGeneration) return@withController
                if (immediate != null) {
                    rememberResolvedStream(index, immediate)
                    installStream(player, index, immediate, effectivePos, shouldPlay)
                    return@withController
                }
                player.seekTo(index, effectivePos.coerceAtLeast(0))
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                if (shouldPlay) player.play() else player.pause()
                updateTechnicalInfo(index)
                publish(player)
            }
            return
        }
        resolvingIndex = index
        resolutionError = null
        withController { player ->
            if (generation != queueGeneration || selection != selectionGeneration) return@withController
            player.pause()
            player.stop()
            player.seekTo(index, effectivePos.coerceAtLeast(0))
            updateTechnicalInfo(index)
            publish(player)
        }
        val quality = preferredQuality
        val orgState = trackOrganizationStore?.state?.value
        val catalogSnapshot = trackCatalogProvider()
        resolutionJobs[index] = persistenceScope.launch {
            val request = coroutineContext.job
            fun finish(stream: ResolvedStream, restoring: ManualRendition? = null) = mainHandler.post {
                if (generation != queueGeneration || selection != selectionGeneration || resolutionJobs[index] !== request) return@post
                resolutionJobs.remove(index)
                resolvingIndex = null
                resolutionError = null
                if (restoring != null) {
                    queue = queue.toMutableList().apply { this[index] = restoring.previousTrack }
                    activeReplacements.remove(index)
                    activeReplacementSuspect.remove(index)
                    manualRendition = null
                }
                val chosen = if (cacheFirst && stream.cacheKey == null) indexedStream(selected) ?: stream else stream
                rememberResolvedStream(index, chosen)
                fallbackPositions[index] = 0
                withController { player -> installStream(player, index, chosen, effectivePos, playWhenResolved) }
            }
            // The initial Media3 queue can be created before the persistent cache inventory is ready.
            // Await its authoritative lookup before any local-sibling probe, prefetch reuse or provider call.
            if (cacheFirst) {
                cacheManager?.offlineStream(selected.playbackRef)?.let { finish(it); return@launch }
                existing?.takeIf { it.cacheKey == null && it.isUsableForPlayback() }?.let { finish(it); return@launch }
            }
            if (cacheFirst && allowLocalSibling && orgState != null) {
                val localSiblingKey = orgState.preferredLocalSiblingKey(selected.key())
                val localSibling = localSiblingKey?.let(catalogSnapshot::get)
                if (localSibling != null && isLocalTrackReadable(appContext, localSibling)) {
                    mainHandler.post {
                        if (generation != queueGeneration || selection != selectionGeneration || resolutionJobs[index] !== request) return@post
                        resolutionJobs.remove(index)
                        resolvingIndex = null
                        resolutionError = null
                        val rootOriginal = originalTrackMap[selected.key()] ?: selected
                        originalTrackMap[localSibling.key()] = rootOriginal
                        activeReplacements[index] = localSibling
                        activeReplacementSuspect.remove(index)
                        queue = queue.toMutableList().apply { this[index] = localSibling }
                        diagnostics.record("playback", "merged-local-first", rootOriginal.sourceId.value, rootOriginal.id.value, "success", localSibling.id.value)
                        withController { player ->
                            if (index < player.mediaItemCount) player.replaceMediaItem(index, localSibling.toMediaItem(placeholderStream(localSibling)))
                            player.seekTo(index, effectivePos.coerceAtLeast(0))
                            if (player.playbackState == Player.STATE_IDLE) player.prepare()
                            if (playWhenResolved) player.play() else player.pause()
                            updateTechnicalInfo(index)
                            publish(player)
                        }
                    }
                    return@launch
                } else if (localSiblingKey != null) {
                    diagnostics.record("playback", "merged-local-missing-fallback", selected.sourceId.value, selected.id.value, "retry", localSiblingKey.trackId)
                }
            }
            if (cacheFirst && orgState != null && cacheManager != null) {
                val sharedCached = findSiblingCachedStream(selected, orgState, catalogSnapshot, cacheManager)
                if (sharedCached != null && sharedCached.isUsableForPlayback()) {
                    mainHandler.post {
                        if (generation != queueGeneration || selection != selectionGeneration || resolutionJobs[index] !== request) return@post
                        resolutionJobs.remove(index)
                        rememberResolvedStream(index, sharedCached)
                        fallbackPositions[index] = 0
                        resolvingIndex = null
                        resolutionError = null
                        diagnostics.record("playback", "merged-cache-reuse", selected.sourceId.value, selected.id.value, "success", sharedCached.qualityLabel)
                        withController { player ->
                            if (index < player.mediaItemCount) player.replaceMediaItem(index, queue[index].toMediaItem(sharedCached))
                            player.seekTo(index, effectivePos.coerceAtLeast(0))
                            if (player.playbackState == Player.STATE_IDLE) player.prepare()
                            if (playWhenResolved) player.play() else player.pause()
                            updateTechnicalInfo(index)
                            publish(player)
                        }
                    }
                    return@launch
                }
            }
            when (val result = playbackResolver.resolve(selected.playbackRef, quality, preferCached = cacheFirst)) {
                is ProviderResult.Success -> {
                    val restore = manual?.takeIf { result.value.cacheFallbackReason != null && it.offline != null }
                    finish(restore?.offline ?: result.value, restore)
                }
                is ProviderResult.Failure -> {
                    manual?.offline?.let { finish(it, manual); return@launch }
                    val original = selected
                    val replacement = if (original.playbackRef is PlaybackReference.Provider && original.sourceId.value != "webdav") {
                        sourceSelectionEngine?.findBestReplacement(original, quality = quality)
                    } else null
                    mainHandler.post {
                        if (generation != queueGeneration || selection != selectionGeneration || resolutionJobs[index] !== request) return@post
                        resolutionJobs.remove(index)
                        resolvingIndex = null
                        if (replacement != null) {
                            activeReplacements[index] = replacement.track
                            activeReplacementSuspect[index] = replacement.isSuspectedNonOriginal
                            val stream = replacement.stream.forCacheSource(replacement.track)
                            rememberResolvedStream(index, stream)
                            fallbackPositions[index] = 0
                            resolutionError = null
                            diagnostics.record("playback", "auto-source", original.sourceId.value, original.id.value, "success", "resolved=${replacement.track.sourceId.value}; score=${replacement.matchScore}")
                            withController { player ->
                                if (index < player.mediaItemCount) player.replaceMediaItem(index, original.toMediaItem(stream))
                                player.seekTo(index, effectivePos.coerceAtLeast(0))
                                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                                if (playWhenResolved) player.play() else player.pause()
                                updateTechnicalInfo(index)
                                publish(player)
                            }
                        } else {
                            resolutionError = result.reason.userCode()
                            diagnostics.record("playback", "select-resolve", original.sourceId.value, original.id.value, "failure", result.reason.detail())
                            _state.value = _state.value.copy(isBuffering = false, error = resolutionError)
                        }
                    }
                }
            }
        }
    }

    private fun prefetch(index: Int) {
        if (!nextTrackPrefetchEnabled) return
        val track = queue.getOrNull(index) ?: return
        if (index == resolvingIndex || index == controller?.currentMediaItemIndex || resolutionJobs[index]?.isActive == true) return
        val indexed = indexedStream(track)
        if (indexed != null && indexed.cacheKey != resolvedStreams[index]?.cacheKey) {
            rememberResolvedStream(index, indexed)
            controller?.let { if (index < it.mediaItemCount) it.replaceMediaItem(index, track.toMediaItem(indexed)) }
            return
        }
        if (hasUsableStream(index)) return
        val generation = queueGeneration
        val quality = preferredQuality
        resolutionJobs[index] = persistenceScope.launch {
            val request = coroutineContext.job
            val result = playbackResolver.resolve(track.playbackRef, quality)
            mainHandler.post {
                if (generation != queueGeneration || resolutionJobs[index] !== request || queue.getOrNull(index)?.key() != track.key()) return@post
                resolutionJobs.remove(index)
                if (result is ProviderResult.Success) {
                    val stream = indexedStream(track) ?: result.value
                    rememberResolvedStream(index, stream)
                    fallbackPositions[index] = 0
                    withController { player -> if (index < player.mediaItemCount) player.replaceMediaItem(index, track.toMediaItem(stream)) }
                }
            }
        }
    }

    private fun hasUsableStream(index: Int): Boolean =
        queue.getOrNull(index)?.playbackRef is PlaybackReference.Local || resolvedStreams[index]?.isUsableForPlayback() == true

    private fun tryNextFallback(index: Int, positionMs: Long): Boolean {
        val stream = resolvedStreams[index] ?: return false
        val next = (fallbackPositions[index] ?: 0) + 1
        val uri = stream.fallbackUris.getOrNull(next - 1) ?: return false
        fallbackPositions[index] = next
        val replacement = stream.copy(uri = uri)
        rememberResolvedStream(index, replacement)
        queue.getOrNull(index)?.let { track ->
            diagnostics.record("playback", "cdn-fallback", track.sourceId.value, track.id.value, "retry", "candidate=$next")
            withController { player ->
                player.replaceMediaItem(index, track.toMediaItem(replacement))
                player.seekTo(index, positionMs.coerceAtLeast(0))
                player.prepare()
                player.play()
            }
        }
        return true
    }

    private fun tryAutoFallbackOnError(index: Int, positionMs: Long, originalError: String) {
        val original = queue.getOrNull(index) ?: return
        val generation = queueGeneration
        val selection = selectionGeneration
        val quality = preferredQuality
        val rootOriginal = originalTrackMap[original.key()] ?: original
        resolvingIndex = index
        playWhenResolved = true
        resolutionError = null
        controller?.let { publish(it) }
        resolutionJobs[index]?.cancel()
        resolutionJobs[index] = persistenceScope.launch {
            val request = coroutineContext.job
            val replacement = sourceSelectionEngine?.findBestReplacement(rootOriginal, quality = quality)
            mainHandler.post {
                if (generation != queueGeneration || selection != selectionGeneration || resolutionJobs[index] !== request) return@post
                resolutionJobs.remove(index)
                resolvingIndex = null
                if (replacement != null && index in queue.indices) {
                    activeReplacements[index] = replacement.track
                    activeReplacementSuspect[index] = replacement.isSuspectedNonOriginal
                    val stream = replacement.stream.forCacheSource(replacement.track)
                    rememberResolvedStream(index, stream)
                    fallbackPositions[index] = 0
                    resolutionError = null
                    diagnostics.record(
                        "playback",
                        "error-auto-fallback",
                        rootOriginal.sourceId.value,
                        rootOriginal.id.value,
                        "success",
                        "from=$originalError; resolved=${replacement.track.sourceId.value}; score=${replacement.matchScore}",
                    )
                    withController { player ->
                        if (index < player.mediaItemCount) player.replaceMediaItem(index, original.toMediaItem(stream))
                        player.seekTo(index, positionMs.coerceAtLeast(0L))
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        if (playWhenResolved) player.play() else player.pause()
                        updateTechnicalInfo(index)
                        publish(player)
                    }
                } else {
                    resolutionError = originalError
                    currentDiagnosticTrack()?.let {
                        diagnostics.record("playback", "media3", it.sourceId.value, it.id.value, "failure", originalError)
                    }
                    _state.value = _state.value.copy(error = resolutionError, isBuffering = false)
                }
            }
        }
    }

    private fun activeTrim(index: Int): TrackTrimSpec? {
        val current = queue.getOrNull(index) ?: return null
        val state = trackOrganizationStore?.state?.value ?: return null
        return state.trimFor(current) ?: originalTrackMap[current.key()]?.let(state::trimFor)
    }

    private fun updateTechnicalInfo(index: Int) {
        val track = queue.getOrNull(index) ?: return
        val stream = resolvedStreams[index]
        val replacement = activeReplacements[index]
        technicalInfo = PlaybackTechnicalInfo(
            source = track.sourceId.value,
            bitrate = stream?.bitrate,
            mimeType = stream?.mimeType,
            codec = stream?.codec,
            qualityLabel = stream?.qualityLabel,
            replacementSource = replacement?.sourceId?.value,
            cacheFallbackReason = stream?.cacheFallbackReason,
            replacementSuspectedNonOriginal = activeReplacementSuspect[index] == true,
            staticReplayGainDb = loudnessNormalizer?.activeStaticGainDb(),
        )
    }

    private fun currentDiagnosticTrack(): Track? = queue.getOrNull(controller?.currentMediaItemIndex ?: -1)

    private fun publishPosition(player: Player, durationMs: Long, settledPosition: Boolean = false): Long {
        val position = player.currentPosition.coerceAtLeast(0)
        _positionMs.value = position
        val index = player.currentMediaItemIndex
        val mediaId = player.currentMediaItem?.mediaId
        val trim = activeTrim(index)
        if (
            index in queue.indices &&
            playCountTracker.onProgress(mediaId, player.isPlaying, position, durationMs, trim)
        ) {
            val track = queue[index]
            launchPersistence("record play history") { libraryDataRepository.recordPlayed(track) }
        }
        persistPlaybackSnapshot(player, durationMs, position, settledPosition)
        if (index in queue.indices && shouldSkipOutro(position, player.isPlaying, trim, durationMs)) {
            val token = "$queueGeneration:$index:${mediaId.orEmpty()}"
            if (outroTriggeredMediaToken != token) {
                outroTriggeredMediaToken = token
                val trimStart = trim?.startMs ?: 0L
                when {
                    player.repeatMode == Player.REPEAT_MODE_ONE -> {
                        if (playCountTracker.forceRecordIfPending(mediaId)) {
                            val track = queue[index]
                            launchPersistence("record play history") { libraryDataRepository.recordPlayed(track) }
                        }
                        playCountTracker.onTransition(mediaId)
                        userSoughtBeforeTrimStart = false
                        outroTriggeredMediaToken = null
                        player.seekTo(trimStart)
                    }
                    (player.shuffleModeEnabled && queue.size > 1) ||
                        player.nextMediaItemIndex >= 0 ||
                        (player.repeatMode == Player.REPEAT_MODE_ALL && queue.isNotEmpty()) -> {
                        next()
                    }
                    else -> {
                        player.pause()
                        player.seekTo(trimStart)
                    }
                }
            }
        }
        return position
    }

    private fun canCacheTrack(index: Int): Boolean = resolvedStreams[index]?.isUsableForPlayback() == true

    private fun publish(player: Player, settledPosition: Boolean = false) {
        val current = queue.getOrNull(player.currentMediaItemIndex)
        val durationMs = player.duration.takeIf { it > 0 } ?: current?.duration?.milliseconds ?: 0L
        val position = publishPosition(player, durationMs, settledPosition)
        val orig = current?.let { originalTrackMap[it.key()] }
        _state.value = PlaybackUiState(
            connected = true,
            queue = queue,
            currentIndex = player.currentMediaItemIndex.takeIf { it >= 0 } ?: -1,
            isPlaying = player.isPlaying,
            isBuffering = reportsBuffering(resolvingIndex != null && playWhenResolved, player.playWhenReady, player.playbackState),
            positionMs = position,
            durationMs = durationMs,
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> AeRepeatMode.All
                Player.REPEAT_MODE_ONE -> AeRepeatMode.One
                else -> AeRepeatMode.Off
            },
            error = resolutionError ?: player.playerError?.errorCodeName,
            technicalInfo = technicalInfo,
            preferredQuality = preferredQuality,
            originalTrack = orig,
            cdRotation = cdRotationTimeline.update(
                current?.let { "${it.sourceId.value.length}:${it.sourceId.value}${it.id.value}" },
                player.isPlaying,
                SystemClock.elapsedRealtime(),
            ),
            canCacheCurrentTrack = canCacheTrack(player.currentMediaItemIndex),
            queueTitle = activeQueueTitle,
        )
        // Player events publish paused/buffering states; only advancing playback needs polling.
        if (player.playbackState == Player.STATE_READY && hasUsableStream(player.currentMediaItemIndex)) {
            requestTrackMetadata(current)
            requestTrackLoudnessHint(current)
        }
        mainHandler.removeCallbacks(progressTicker)
        if (player.isPlaying) {
            val trimEnd = activeTrim(player.currentMediaItemIndex)?.endMs
            val interval = if (trimEnd != null && trimEnd - position <= 2_500L) 150L else PROGRESS_INTERVAL_MS
            mainHandler.postDelayed(progressTicker, interval)
        }
    }

    private fun resetTrackLoudnessHint() {
        loudnessJob?.cancel()
        loudnessJob = null
        loudnessRequest = null
        loudnessNormalizer?.setTrackLoudnessHint(null)
    }

    private fun requestTrackLoudnessHint(track: Track?) {
        val normalizer = loudnessNormalizer ?: return
        val lookup = loudnessTagLookup ?: return
        if (track == null) return
        val request = queueGeneration to track.key()
        if (loudnessRequest == request) return
        loudnessRequest = request
        loudnessJob?.cancel()
        normalizer.setTrackLoudnessHint(null)
        loudnessJob = persistenceScope.launch {
            val hint = try {
                lookup(track)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val activeKey = _state.value.currentTrack?.key()
            if (loudnessRequest == request && queueGeneration == request.first && activeKey == track.key()) {
                normalizer.setTrackLoudnessHint(hint)
                mainHandler.post {
                    if (loudnessRequest == request && queueGeneration == request.first) {
                        val player = controller ?: return@post
                        val idx = player.currentMediaItemIndex
                        if (idx in queue.indices && queue[idx].key() == track.key()) {
                            updateTechnicalInfo(idx)
                            publish(player)
                        }
                    }
                }
            }
        }
    }

    private fun requestTrackMetadata(track: Track?) {
        val lookup = metadataLookup ?: return
        if (track == null) return
        val request = queueGeneration to track.key()
        if (metadataRequest == request) return
        metadataRequest = request
        metadataJob?.cancel()
        metadataJob = persistenceScope.launch {
            val enriched = try {
                lookup(track)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@launch
            }
            if (enriched == track || enriched.key() != track.key() || enriched.playbackRef != track.playbackRef) return@launch
            mainHandler.post {
                if (metadataRequest != request || queueGeneration != request.first) return@post
                val target = controller ?: return@post
                queue = queue.map { if (it.key() == enriched.key()) enriched else it }
                queue.forEachIndexed { index, item ->
                    if (item.key() == enriched.key() && index < target.mediaItemCount) {
                        val mediaItem = target.getMediaItemAt(index)
                        target.replaceMediaItem(index, mediaItem.buildUpon().setMediaMetadata(enriched.toMediaMetadata()).build())
                    }
                }
                launchPersistence("save embedded metadata") { libraryDataRepository.rememberMetadata(enriched) }
                publish(target)
            }
        }
    }

    private fun persistPlaybackSnapshot(player: Player, durationMs: Long, sampledPosition: Long, settledPosition: Boolean) {
        val index = player.currentMediaItemIndex
        if (index !in queue.indices) return
        val position = safeSeekPosition(sampledPosition, durationMs.takeIf { it > 0 })
        val shuffleEnabled = player.shuffleModeEnabled
        val repeatMode = player.repeatMode
        val snapshot = sessionCheckpoint.capture(
            queue = queue,
            queueGeneration = queueGeneration,
            currentIndex = index,
            positionMs = position,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            settledPosition = settledPosition,
        ) ?: return
        // Capture and dequeue on main in selection order. While Room is busy keep the newest checkpoint.
        pendingSessionWrite = snapshot
        if (sessionWriteJob?.isActive == true) return
        sessionWriteJob = persistenceScope.launch(Dispatchers.Main.immediate) {
            while (true) {
                val next = pendingSessionWrite ?: break
                pendingSessionWrite = null
                try {
                    libraryDataRepository.savePlaybackSession(
                        next.queue, next.currentIndex, next.positionMs, next.shuffleEnabled, next.repeatMode,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (pendingSessionWrite == null) sessionCheckpoint.invalidate()
                    Log.e(TAG, "Unable to save playback session", error)
                }
            }
        }
    }

    private fun launchPersistence(operation: String, block: suspend () -> Unit) {
        persistenceScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Unable to $operation", error)
            }
        }
    }

    private companion object {
        const val PROGRESS_INTERVAL_MS = 500L
        const val MAX_STREAM_REFRESH_ATTEMPTS = 1
        const val TAG = "PlaybackConnection"
    }
}

internal fun shouldRestartCurrentTrack(positionMs: Long, trimStartMs: Long = 0L): Boolean =
    positionMs > trimStartMs + 3_000L

internal enum class PlayPauseAction { TogglePending, Pause, Play }

internal fun playPauseAction(hasPendingResolution: Boolean, playWhenReady: Boolean, playbackState: Int): PlayPauseAction = when {
    hasPendingResolution -> PlayPauseAction.TogglePending
    playWhenReady && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED -> PlayPauseAction.Pause
    else -> PlayPauseAction.Play
}

internal fun reportsBuffering(pendingPlay: Boolean, playWhenReady: Boolean, playbackState: Int): Boolean =
    pendingPlay || (playWhenReady && playbackState == Player.STATE_BUFFERING)

internal fun <T> removeQueueItem(queue: List<T>, index: Int): List<T> =
    if (index !in queue.indices || queue.size <= 1) queue else queue.filterIndexed { itemIndex, _ -> itemIndex != index }

internal fun <T> insertPlayNext(queue: List<T>, currentIndex: Int, item: T): Pair<List<T>, Int> {
    if (queue.isEmpty()) return listOf(item) to 0
    val insertIndex = (currentIndex + 1).coerceIn(0, queue.size)
    val mutable = queue.toMutableList()
    mutable.add(insertIndex, item)
    return mutable.toList() to insertIndex
}

internal fun <T> moveQueueItemInList(queue: List<T>, fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) return queue
    val mutable = queue.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable.toList()
}

internal fun moveIndexAfterReorder(index: Int, fromIndex: Int, toIndex: Int): Int = when {
    index == fromIndex -> toIndex
    fromIndex < toIndex && index in (fromIndex + 1)..toIndex -> index - 1
    toIndex < fromIndex && index in toIndex until fromIndex -> index + 1
    else -> index
}

private fun <V> shiftIntKeysAfterInsert(map: MutableMap<Int, V>, insertIndex: Int) {
    val entries = map.entries.map { (k, v) -> (if (k >= insertIndex) k + 1 else k) to v }
    map.clear()
    entries.forEach { (k, v) -> map[k] = v }
}

internal fun <V> shiftIntKeysAfterRemove(map: MutableMap<Int, V>, removeIndex: Int) {
    val entries = map.entries.mapNotNull { (k, v) ->
        when {
            k == removeIndex -> null
            k > removeIndex -> (k - 1) to v
            else -> k to v
        }
    }
    map.clear()
    entries.forEach { (k, v) -> map[k] = v }
}

internal fun <V> moveIntMapKey(map: MutableMap<Int, V>, fromIndex: Int, toIndex: Int) {
    val entries = map.entries.map { (k, v) -> moveIndexAfterReorder(k, fromIndex, toIndex) to v }
    map.clear()
    entries.forEach { (k, v) -> map[k] = v }
}

internal fun effectiveTrackStartMs(
    requestedStartMs: Long,
    trim: TrackTrimSpec?,
    durationMs: Long,
): Long {
    val cleanDuration = durationMs.takeIf { it > 0L }
    val safe = safeSeekPosition(requestedStartMs, cleanDuration)
    val trimStart = trim?.startMs?.coerceAtLeast(0L) ?: 0L
    if (trimStart <= 0L) return safe
    val maxValid = cleanDuration?.let { (it - 3_000L).coerceAtLeast(0L) } ?: trimStart
    return maxOf(safe, trimStart.coerceAtMost(maxValid))
}

internal fun shouldSkipOutro(
    positionMs: Long,
    isPlaying: Boolean,
    trim: TrackTrimSpec?,
    durationMs: Long,
): Boolean {
    if (!isPlaying || trim == null) return false
    val trimEnd = trim.endMs ?: return false
    if (trimEnd <= trim.startMs + 2_500L) return false
    if (durationMs > 0L && trimEnd >= durationMs - 250L) return false
    return positionMs >= trimEnd
}

private suspend fun findSiblingCachedStream(
    track: Track,
    orgState: com.aemusic.core.data.TrackOrganizationState,
    catalog: Map<TrackKey, Track>,
    cacheManager: PlaybackCacheManager,
): ResolvedStream? {
    for (siblingKey in orgState.siblingKeys(track.key())) {
        val ref = cachedMemberReference(siblingKey, catalog[siblingKey]?.playbackRef, cacheManager.state.value.completeReferences)
        if (ref is PlaybackReference.Provider) {
            cacheManager.offlineStream(ref)?.let { return it }
        }
    }
    return null
}

private suspend fun isLocalTrackReadable(context: Context, track: Track): Boolean = withContext(Dispatchers.IO) {
    val ref = track.playbackRef as? PlaybackReference.Local ?: return@withContext false
    runCatching {
        context.contentResolver.openAssetFileDescriptor(ref.contentUri.toUri(), "r")?.use { true } ?: false
    }.getOrDefault(false)
}

internal fun safeSeekPosition(requestedMs: Long, durationMs: Long?): Long =
    requestedMs.coerceAtLeast(0).let { requested -> durationMs?.takeIf { it > 0 }?.let(requested::coerceAtMost) ?: requested }

internal fun isValidRepeatMode(mode: Int): Boolean = mode in setOf(
    Player.REPEAT_MODE_OFF,
    Player.REPEAT_MODE_ONE,
    Player.REPEAT_MODE_ALL,
)

internal fun qualifiesForPlayHistory(positionMs: Long, durationMs: Long): Boolean =
    qualifiesForPlayHistory(positionMs, durationMs, null)

internal fun qualifiesForPlayHistory(positionMs: Long, durationMs: Long, trim: TrackTrimSpec?): Boolean {
    val startMs = trim?.startMs?.coerceAtLeast(0L) ?: 0L
    val effectiveEnd = when {
        trim?.endMs != null && durationMs > 0L -> minOf(trim.endMs, durationMs)
        trim?.endMs != null -> trim.endMs
        else -> durationMs
    }
    val listenedMs = (positionMs - startMs).coerceAtLeast(0L)
    if (effectiveEnd <= startMs) return listenedMs >= 30_000L
    val span = (effectiveEnd - startMs).coerceAtLeast(1L)
    return listenedMs >= minOf(30_000L, span / 2L)
}

internal class PlayCountTracker {
    private var cycleToken: Long = 0L
    private var lastRecordedToken: Long = -1L
    private var lastMediaId: String? = null
    private var lastPositionMs: Long = 0L

    fun onTransition(mediaId: String?) {
        lastMediaId = mediaId
        lastPositionMs = 0L
        cycleToken++
    }

    fun resetForNewPlayback() {
        lastMediaId = null
        lastPositionMs = 0L
        cycleToken++
    }

    fun forceRecordIfPending(mediaId: String?): Boolean {
        if (mediaId == null || cycleToken == lastRecordedToken) return false
        lastRecordedToken = cycleToken
        return true
    }

    fun onProgress(
        mediaId: String?,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
        trim: TrackTrimSpec? = null,
    ): Boolean {
        if (mediaId == null) return false
        val rewindFloor = (trim?.startMs ?: 0L) + 3_000L
        if (mediaId != lastMediaId) {
            lastMediaId = mediaId
            cycleToken++
            lastPositionMs = positionMs
        } else if (cycleToken == lastRecordedToken && lastPositionMs >= (trim?.startMs ?: 0L) + 15_000L && positionMs < rewindFloor) {
            cycleToken++
            lastPositionMs = positionMs
        } else {
            lastPositionMs = positionMs
        }
        if (isPlaying && cycleToken != lastRecordedToken && qualifiesForPlayHistory(positionMs, durationMs, trim)) {
            lastRecordedToken = cycleToken
            return true
        }
        return false
    }
}

internal fun nextRepeatMode(current: Int): Int = when (current) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
    else -> Player.REPEAT_MODE_OFF
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun Track.toMediaItem(stream: ResolvedStream): MediaItem {
    val metadata = toMediaMetadata()
    val cacheKey = playbackCacheKey(this, stream)
    if (stream.headers.isNotEmpty() || playbackRef is PlaybackReference.Provider) {
        StreamRequestHeaders.put(cacheKey, stream.headers)
        StreamRequestHeaders.put(stream.uri, stream.headers)
        stream.fallbackUris.forEach { StreamRequestHeaders.put(it, stream.headers) }
    }
    return MediaItem.Builder()
        .setMediaId("${sourceId.value}:${id.value}")
        .setUri(stream.uri.toUri())
        .apply {
            if (playbackRef is PlaybackReference.Provider) {
                setCustomCacheKey(cacheKey)
            }
        }
        .setMediaMetadata(metadata)
        .build()
}

private fun Track.toMediaMetadata(): MediaMetadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artists.joinToString { it.name })
        .setAlbumTitle(album?.title)
        .apply { if (artwork is ArtworkRef.Reference) setArtworkUri(artwork.key.toUri()) }
        .build()

internal fun playbackCacheKey(track: Track, stream: ResolvedStream): String = renditionCacheKey(track, stream)

private fun placeholderStream(track: Track): ResolvedStream = when (val reference = track.playbackRef) {
    is PlaybackReference.Local -> ResolvedStream(reference.contentUri)
    is PlaybackReference.Provider -> ResolvedStream("aemusic-unresolved://${reference.sourceId.value}/${reference.mediaId}")
}

private fun ProviderFailure.userCode(): String = when (this) {
    is ProviderFailure.Authentication -> "SOURCE_LOGIN_REQUIRED"
    is ProviderFailure.Network -> "SOURCE_NETWORK_ERROR"
    is ProviderFailure.RateLimited -> "SOURCE_RATE_LIMITED"
    is ProviderFailure.Unavailable -> "SOURCE_UNAVAILABLE"
    is ProviderFailure.Parse -> "SOURCE_RESPONSE_INVALID"
}

private fun ProviderFailure.detail(): String? = when (this) {
    is ProviderFailure.Authentication -> detail
    is ProviderFailure.Network -> detail
    is ProviderFailure.RateLimited -> detail
    is ProviderFailure.Unavailable -> detail
    is ProviderFailure.Parse -> detail
}
