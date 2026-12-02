package com.aemusic.feature.playlist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.data.TrackedPlaylistStore
import com.aemusic.core.model.Track
import com.aemusic.design.component.PredictiveBackContainer
import com.aemusic.feature.common.loadTrackedPlaylist
import com.aemusic.feature.common.peekTrackedPlaylist
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.netease.NeteaseDiscoveryRepository
import com.aemusic.provider.netease.OnlinePlaylistDetail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun onlinePlaylistOrgId(source: String, id: String): String = when (source) {
    "netease" -> "netease:playlist:$id"
    "bilibili" -> "bilibili:collection:$id"
    else -> "tracked:$source:$id"
}

@Stable
internal class TrackedPlaylistOverlayController(
    private val scope: CoroutineScope,
    private val discoveryRepository: NeteaseDiscoveryRepository?,
    private val bilibiliProvider: BilibiliProvider?,
    private val trackedPlaylistStore: TrackedPlaylistStore?,
) {
    var activeTracked by mutableStateOf<TrackedPlaylist?>(null)
        private set
    var detail by mutableStateOf<OnlinePlaylistDetail?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var loadJob: Job? = null

    val isVisible: Boolean
        get() = detail != null || isLoading || error != null

    fun open(tracked: TrackedPlaylist, forceRefresh: Boolean = false) {
        loadJob?.cancel()
        activeTracked = tracked
        if (!forceRefresh) {
            val cached = when {
                tracked.source == "bilibili" && bilibiliProvider != null ->
                    bilibiliProvider.peekTrackedPlaylist(tracked)
                discoveryRepository != null ->
                    discoveryRepository.peekPlaylistDetail(tracked.id)
                else -> null
            }
            if (cached != null) {
                detail = cached
                error = null
                isLoading = false
                return
            }
            detail = null
        }
        error = null
        isLoading = true
        loadJob = scope.launch {
            val result = when {
                tracked.source == "bilibili" && bilibiliProvider != null ->
                    bilibiliProvider.loadTrackedPlaylist(tracked, forceRefresh = forceRefresh)
                discoveryRepository != null ->
                    discoveryRepository.fetchPlaylistDetail(tracked.id, forceRefresh = forceRefresh)
                else -> null
            }
            when (result) {
                is ProviderResult.Success -> {
                    val loaded = result.value
                    detail = loaded
                    if (loaded.coverUrl.isNotBlank() && tracked.coverUrl.isNullOrBlank()) {
                        trackedPlaylistStore?.updateMetadata(
                            source = tracked.source,
                            id = tracked.id,
                            coverUrl = loaded.coverUrl,
                            trackCount = loaded.trackCount,
                        )
                    }
                }
                is ProviderResult.Failure -> {
                    error = result.reason.detail ?: if (tracked.source == "bilibili") "加载 B 站收藏失败" else "加载歌单详情失败"
                }
                null -> {
                    error = "数据源未就绪"
                }
            }
            isLoading = false
        }
    }

    fun refresh() {
        val current = activeTracked ?: return
        open(current, forceRefresh = true)
    }

    fun dismiss() {
        loadJob?.cancel()
        activeTracked = null
        detail = null
        isLoading = false
        error = null
    }
}

@Composable
internal fun rememberTrackedPlaylistOverlayController(
    discoveryRepository: NeteaseDiscoveryRepository?,
    bilibiliProvider: BilibiliProvider?,
    trackedPlaylistStore: TrackedPlaylistStore?,
): TrackedPlaylistOverlayController {
    val scope = rememberCoroutineScope()
    return remember(scope, discoveryRepository, bilibiliProvider, trackedPlaylistStore) {
        TrackedPlaylistOverlayController(
            scope = scope,
            discoveryRepository = discoveryRepository,
            bilibiliProvider = bilibiliProvider,
            trackedPlaylistStore = trackedPlaylistStore,
        )
    }
}

@Composable
internal fun TrackedPlaylistOverlay(
    controller: TrackedPlaylistOverlayController,
    currentTrack: Track?,
    isPlaying: Boolean,
    onTrackSelected: (List<Track>, Int) -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    padding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(),
    isBuffering: Boolean = false,
    trackOrganizationStore: TrackOrganizationStore? = null,
    trackedPlaylistStore: TrackedPlaylistStore? = null,
    isTrackedInLibrary: Boolean = true,
    onCopyToLocalPlaylist: (suspend (title: String, tracks: List<Track>) -> Result<Int>)? = null,
    onTrackSelectedWithTitle: ((List<Track>, Int, String) -> Unit)? = null,
) {
    val active = controller.activeTracked
    val orgId = active?.let { onlinePlaylistOrgId(it.source, it.id) }
    val detail = controller.detail
    PredictiveBackContainer(
        visible = controller.isVisible,
        onBack = controller::dismiss,
    ) {
        PlaylistDetailScreen(
            detail = detail,
            isLoading = controller.isLoading,
            error = controller.error,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            bottomPadding = padding.calculateBottomPadding(),
            onBack = controller::dismiss,
            onTrackSelected = onTrackSelected,
            onPlayAll = onPlayAll,
            onRefresh = controller::refresh,
            playlistOrgId = orgId,
            trackOrganizationStore = trackOrganizationStore,
            isTrackedInLibrary = isTrackedInLibrary,
            onToggleTrackInLibrary = if (active != null && trackedPlaylistStore != null) {
                {
                    if (isTrackedInLibrary) {
                        trackedPlaylistStore.removeTracked(active.source, active.id)
                    } else {
                        trackedPlaylistStore.addExplicit(active)
                    }
                }
            } else null,
            onCopyToLocalPlaylist = if (detail != null && onCopyToLocalPlaylist != null) {
                { onCopyToLocalPlaylist(detail.name, detail.tracks) }
            } else null,
            onRenamePlaylist = if (active != null && trackedPlaylistStore != null) {
                { newName -> trackedPlaylistStore.updateMetadata(active.source, active.id, title = newName) }
            } else null,
            onTrackSelectedWithTitle = onTrackSelectedWithTitle,
        )
    }
}
