package com.aemusic.feature.library

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.data.TrackedPlaylistStore
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.Track
import com.aemusic.design.component.LocalBackBlocked
import com.aemusic.feature.common.loadTrackedPlaylist
import com.aemusic.feature.common.peekTrackedPlaylist
import com.aemusic.feature.playlist.TrackedPlaylistOverlay
import com.aemusic.feature.playlist.onlinePlaylistOrgId
import com.aemusic.feature.playlist.rememberTrackedPlaylistOverlayController
import com.aemusic.playback.DEFAULT_QUEUE_PAGE_SIZE
import com.aemusic.playback.PlaybackCacheState
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.netease.NeteaseDiscoveryRepository

@Composable
fun LibraryRoute(
    padding: PaddingValues,
    repository: LocalMusicRepository,
    settingsEntry: Boolean,
    immersiveTitles: Boolean,
    onSettings: () -> Unit,
    currentTrack: Track?,
    isPlaying: Boolean = false,
    isBuffering: Boolean = false,
    onPlayTrack: (List<Track>, Int) -> Unit,
    onShowNowPlaying: () -> Unit,
    favoriteKeys: Set<TrackKey>,
    savedTracks: List<Track>,
    onToggleFavorite: (Track) -> Unit,
    playlists: List<LocalPlaylist>,
    playlistActions: LibraryPlaylistActions,
    trackedPlaylists: List<TrackedPlaylist> = emptyList(),
    discoveryRepository: NeteaseDiscoveryRepository? = null,
    bilibiliProvider: BilibiliProvider? = null,
    trackedPlaylistStore: TrackedPlaylistStore? = null,
    trackOrganizationStore: TrackOrganizationStore? = null,
    onWebDavMusic: () -> Unit = {},
    cacheState: PlaybackCacheState = PlaybackCacheState(),
    favoriteAddedAtMs: Map<TrackKey, Long> = emptyMap(),
    playbackQueue: List<Track> = emptyList(),
    currentQueueIndex: Int = -1,
    queueTitle: String? = null,
    queueDisplayPageSize: Int = DEFAULT_QUEUE_PAGE_SIZE,
    onSelectQueueIndex: (Int) -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveQueueItem: (Int) -> Unit = {},
    onUndoRemoveQueueItem: (Int, Track) -> Unit = { _, _ -> },
    onPlayTrackWithTitle: ((List<Track>, Int, String) -> Unit)? = null,
    onCreateLocalPlaylistWithTracks: (suspend (String, List<Track>) -> String)? = null,
    initialPlaylistId: String? = null,
    onConsumeInitialPlaylist: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(repository))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var localAddedAtMs by remember { mutableStateOf<Map<TrackKey, Long>>(emptyMap()) }
    LaunchedEffect(state) {
        if (state is LibraryUiState.Content) {
            localAddedAtMs = repository.trackAddedTimes()
        }
    }
    val permission = audioPermission()
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh(context.hasAudioPermission())
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val trackedOverlay = rememberTrackedPlaylistOverlayController(
        discoveryRepository = discoveryRepository,
        bilibiliProvider = bilibiliProvider,
        trackedPlaylistStore = trackedPlaylistStore,
    )
    val trackedIds = remember(trackedPlaylists) {
        trackedPlaylists.mapTo(hashSetOf()) { "${it.source}:${it.id}" }
    }
    val onCopyTrackedToLocal: (suspend (String, List<Track>) -> Result<Int>)? = onCreateLocalPlaylistWithTracks?.let { creator ->
        { title, playlistTracks ->
            runCatching {
                if (playlistTracks.isEmpty()) error("歌单为空")
                creator(title, playlistTracks)
                playlistTracks.size
            }
        }
    }
    val onLoadTrackedTracksForCover: suspend (TrackedPlaylist) -> List<Track> = { tracked ->
        when {
            tracked.source == "bilibili" && bilibiliProvider != null -> {
                bilibiliProvider.peekTrackedPlaylist(tracked)?.tracks
                    ?: when (val res = bilibiliProvider.loadTrackedPlaylist(tracked, forceRefresh = false)) {
                        is ProviderResult.Success -> res.value.tracks
                        else -> emptyList()
                    }
            }
            discoveryRepository != null -> {
                discoveryRepository.peekPlaylistDetail(tracked.id)?.tracks
                    ?: (discoveryRepository.fetchPlaylistDetail(tracked.id, forceRefresh = false) as? ProviderResult.Success)
                        ?.value?.tracks.orEmpty()
            }
            else -> emptyList()
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh(context.hasAudioPermission())
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val ensureNotificationPermission = {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val playOrOpenTrack: (List<Track>, Int) -> Unit = { tracks, index ->
        val selected = tracks[index]
        if (currentTrack?.key() == selected.key()) {
            onShowNowPlaying()
        } else {
            ensureNotificationPermission()
            onPlayTrack(tracks, index)
        }
    }
    val playOrOpenWithTitle: (List<Track>, Int, String) -> Unit = { tracks, index, title ->
        val selected = tracks[index]
        if (currentTrack?.key() == selected.key()) {
            onShowNowPlaying()
        } else {
            ensureNotificationPermission()
            onPlayTrackWithTitle?.invoke(tracks, index, title) ?: onPlayTrack(tracks, index)
        }
    }

    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalBackBlocked provides (LocalBackBlocked.current || trackedOverlay.isVisible),
        ) {
            LibraryScreen(
                onWebDavMusic = onWebDavMusic,
                padding = padding,
                settingsEntry = settingsEntry,
                immersiveTitles = immersiveTitles,
                onSettings = onSettings,
                state = state,
                onRequestPermission = { permissionLauncher.launch(permission) },
                onRetry = { viewModel.refresh(context.hasAudioPermission()) },
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                onToggleFavorite = onToggleFavorite,
                userData = LibraryUserData(
                    favoriteKeys = favoriteKeys,
                    savedTracks = savedTracks,
                    playlists = playlists,
                    playlistActions = playlistActions,
                    trackedPlaylists = trackedPlaylists,
                    onOpenTrackedPlaylist = { tracked ->
                        trackOrganizationStore?.recordPlaylistVisit(onlinePlaylistOrgId(tracked.source, tracked.id))
                        trackedOverlay.open(tracked)
                    },
                ),
                onPlayTrack = playOrOpenTrack,
                trackOrganizationStore = trackOrganizationStore,
                cacheState = cacheState,
                favoriteAddedAtMs = favoriteAddedAtMs,
                localAddedAtMs = localAddedAtMs,
                playbackQueue = playbackQueue,
                currentQueueIndex = currentQueueIndex,
                queueTitle = queueTitle,
                queueDisplayPageSize = queueDisplayPageSize,
                onSelectQueueIndex = onSelectQueueIndex,
                onMoveQueueItem = onMoveQueueItem,
                onRemoveQueueItem = onRemoveQueueItem,
                onUndoRemoveQueueItem = onUndoRemoveQueueItem,
                onPlayTrackWithTitle = playOrOpenWithTitle,
                trackedPlaylistStore = trackedPlaylistStore,
                onCopyTrackedToLocal = onCopyTrackedToLocal,
                onLoadTrackedTracksForCover = onLoadTrackedTracksForCover,
                initialPlaylistId = initialPlaylistId,
                onConsumeInitialPlaylist = onConsumeInitialPlaylist,
            )
        }

        val activeTracked = trackedOverlay.activeTracked
        val isActiveTracked = activeTracked != null && "${activeTracked.source}:${activeTracked.id}" in trackedIds
        TrackedPlaylistOverlay(
            controller = trackedOverlay,
            padding = padding,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            onTrackSelected = playOrOpenTrack,
            onPlayAll = { pTracks -> if (pTracks.isNotEmpty()) playOrOpenTrack(pTracks, 0) },
            trackOrganizationStore = trackOrganizationStore,
            trackedPlaylistStore = trackedPlaylistStore,
            isTrackedInLibrary = isActiveTracked,
            onCopyToLocalPlaylist = onCopyTrackedToLocal,
            onTrackSelectedWithTitle = playOrOpenWithTitle,
        )
    }
}

private fun audioPermission(): String =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

private fun Context.hasAudioPermission(): Boolean =
    checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED
