package com.aemusic.feature.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.TrackedPlaylistStore
import com.aemusic.core.data.aggregateMergedPlayHistory
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.PlayHistoryEntity
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.Track
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.library.LibraryUiState
import com.aemusic.feature.library.LibraryViewModel
import com.aemusic.feature.library.LocalMusicRepository
import com.aemusic.feature.playlist.TrackedPlaylistOverlay
import com.aemusic.feature.playlist.onlinePlaylistOrgId
import com.aemusic.feature.playlist.rememberTrackedPlaylistOverlayController
import com.aemusic.feature.settings.AppUiPreferences
import com.aemusic.feature.settings.localized
import com.aemusic.playback.PlaybackCacheState
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.netease.NeteaseDiscoveryRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun HomeRoute(
    padding: PaddingValues,
    repository: LocalMusicRepository,
    discoveryRepository: NeteaseDiscoveryRepository,
    bilibiliProvider: BilibiliProvider,
    trackedPlaylistStore: TrackedPlaylistStore,
    favoriteKeys: Set<TrackKey>,
    recentKeys: List<TrackKey>,
    mostPlayedKeys: List<TrackKey>,
    playHistory: List<PlayHistoryEntity> = emptyList(),
    savedTracks: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    immersiveTitles: Boolean,
    preferencesRevision: Int = 0,
    onOpenPlayer: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    onTrack: (List<Track>, Int) -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onLibraryAvailable: (List<Track>) -> Unit,
    playlists: List<LocalPlaylist> = emptyList(),
    favoriteAddedAtMs: Map<TrackKey, Long> = emptyMap(),
    cacheState: PlaybackCacheState = PlaybackCacheState(),
    trackOrganizationStore: TrackOrganizationStore? = null,
    onOpenLibraryPlaylist: (String) -> Unit = { onOpenLibrary() },
    onPlayTrackWithTitle: ((List<Track>, Int, String) -> Unit)? = null,
    onCreateLocalPlaylistWithTracks: (suspend (String, List<Track>) -> String)? = null,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val model: LibraryViewModel = viewModel(key = "home-library", factory = LibraryViewModel.factory(repository))
    val state by model.state.collectAsStateWithLifecycle()
    val homeModel: HomeViewModel = viewModel(
        key = "home-discovery",
        factory = HomeViewModel.factory(discoveryRepository),
    )
    val discoveryState by homeModel.discoveryState.collectAsStateWithLifecycle()
    val trackedPlaylists by trackedPlaylistStore.playlists.collectAsStateWithLifecycle()
    val preferences = remember(context) { AppUiPreferences(context) }
    var savedShortcutKeys by remember(preferencesRevision) { mutableStateOf(preferences.homeShortcutPlaylists) }
    var localAddedAtMs by remember { mutableStateOf<Map<TrackKey, Long>>(emptyMap()) }

    var showAddDialog by remember { mutableStateOf(false) }
    var addInput by remember { mutableStateOf("") }
    var addLoading by remember { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var addJob by remember { mutableStateOf<Job?>(null) }
    val closeAddDialog = {
        addJob?.cancel()
        addJob = null
        showAddDialog = false
        addInput = ""
        addError = null
        addLoading = false
    }

    val trackedOverlay = rememberTrackedPlaylistOverlayController(
        discoveryRepository = discoveryRepository,
        bilibiliProvider = bilibiliProvider,
        trackedPlaylistStore = trackedPlaylistStore,
    )

    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
                model.refresh(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val tracks = (state as? LibraryUiState.Content)?.tracks.orEmpty()
    LaunchedEffect(tracks) {
        if (tracks.isNotEmpty()) {
            onLibraryAvailable(tracks)
            localAddedAtMs = repository.trackAddedTimes()
        }
    }
    val sortedLocalTracks = remember(tracks, localAddedAtMs) {
        if (localAddedAtMs.isEmpty()) tracks
        else tracks.sortedByDescending { localAddedAtMs[it.key()] ?: 0L }
    }
    val byKey = remember(sortedLocalTracks, savedTracks) {
        (sortedLocalTracks + savedTracks).associateBy(Track::key)
    }
    val rawFavorites = remember(favoriteKeys, byKey) {
        favoriteKeys.mapNotNull(byKey::get)
    }
    val sortedFavorites = remember(rawFavorites, favoriteAddedAtMs) {
        if (favoriteAddedAtMs.isEmpty()) rawFavorites
        else rawFavorites.sortedByDescending { favoriteAddedAtMs[it.key()] ?: 0L }
    }
    val cachedOnlineTracks = remember(cacheState.completeReferences, savedTracks) {
        if (cacheState.completeReferences.isEmpty()) emptyList()
        else savedTracks.filter { it.sourceId != MusicSourceId.Local && it.playbackRef in cacheState.completeReferences }
            .distinctBy(Track::key)
    }
    val offlineAllTracks = remember(sortedLocalTracks, cachedOnlineTracks) {
        (sortedLocalTracks + cachedOnlineTracks).distinctBy(Track::key)
    }
    val orgState = LocalTrackOrganization.current
    val mergedHistory = remember(playHistory, byKey, orgState) {
        aggregateMergedPlayHistory(playHistory, byKey, orgState)
    }
    val dailyTitle = localized("Daily Recommendations", "每日推荐")
    val fmTitle = localized("Personal FM", "私人 FM")
    val playWithTitleOrFallback: (List<Track>, Int, String) -> Unit = { queue, idx, title ->
        if (queue.isNotEmpty()) {
            onPlayTrackWithTitle?.invoke(queue, idx, title) ?: onTrack(queue, idx)
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = closeAddDialog,
            title = { Text(localized("Track Playlist", "添加首页追踪歌单")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    Text(
                        localized(
                            "Paste NetEase or Bilibili share link, URL, or playlist ID:",
                            "支持粘贴网易云或 B 站分享链接、网址或歌单 ID：",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = addInput,
                        onValueChange = { addInput = it; addError = null },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("https://music.163.com/... 或 BV...") },
                        singleLine = true,
                    )
                    if (addError != null) {
                        Text(addError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = addInput.isNotBlank() && !addLoading,
                    onClick = {
                        addJob?.cancel()
                        addLoading = true
                        addJob = scope.launch {
                            try {
                                val res = trackedPlaylistStore.addTracked(addInput)
                                res.fold(
                                    onSuccess = { closeAddDialog() },
                                    onFailure = {
                                        addError = it.message ?: "解析失败，请检查链接"
                                        addLoading = false
                                    },
                                )
                            } finally {
                                addLoading = false
                            }
                        }
                    },
                ) {
                    if (addLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(localized("Track", "确认追踪"))
                }
            },
            dismissButton = {
                TextButton(onClick = closeAddDialog) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        HomeScreen(
            padding = padding,
            track = currentTrack,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            favorites = sortedFavorites,
            recent = recentKeys.mapNotNull(byKey::get),
            mostPlayed = mergedHistory.mostPlayedTracks.ifEmpty { mostPlayedKeys.mapNotNull(byKey::get) },
            playCounts = mergedHistory.playCounts,
            trackedPlaylists = trackedPlaylists,
            localTracks = sortedLocalTracks,
            onTrack = onTrack,
            onPlayPause = onPlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            immersiveTitles = immersiveTitles,
            onOpenPlayer = onOpenPlayer,
            onOpenSearch = onOpenSearch,
            onOpenLibrary = onOpenLibrary,
            onAddTrackedPlaylist = { showAddDialog = true },
            onOpenTrackedPlaylist = { tracked ->
                trackOrganizationStore?.recordPlaylistVisit(onlinePlaylistOrgId(tracked.source, tracked.id))
                trackedOverlay.open(tracked)
            },
            savedShortcutKeys = savedShortcutKeys,
            onSaveShortcuts = { keys ->
                savedShortcutKeys = keys
                preferences.homeShortcutPlaylists = keys
            },
            dailyRecommendations = discoveryState.dailyRecommendations,
            onPlayDaily = {
                playWithTitleOrFallback(discoveryState.dailyRecommendations, 0, dailyTitle)
            },
            onPlayFm = {
                homeModel.loadPersonalFm { fmTracks ->
                    playWithTitleOrFallback(fmTracks, 0, fmTitle)
                }
            },
            isRefreshing = discoveryState.isRefreshing,
            onRefresh = homeModel::refreshDiscovery,
            localPlaylists = playlists,
            offlineTrackCount = offlineAllTracks.size,
            offlinePreviewTracks = offlineAllTracks,
            knownTracksByKey = byKey,
            onOpenLibraryPlaylist = onOpenLibraryPlaylist,
            onPlayTrackWithTitle = onPlayTrackWithTitle,
        )

        val activeTracked = trackedOverlay.activeTracked
        val trackedIds = remember(trackedPlaylists) {
            trackedPlaylists.mapTo(hashSetOf()) { "${it.source}:${it.id}" }
        }
        val isActiveTracked = activeTracked != null && "${activeTracked.source}:${activeTracked.id}" in trackedIds
        val onCopyTrackedToLocal: (suspend (String, List<Track>) -> Result<Int>)? = onCreateLocalPlaylistWithTracks?.let { creator ->
            { title, playlistTracks ->
                runCatching {
                    if (playlistTracks.isEmpty()) error("歌单为空")
                    creator(title, playlistTracks)
                    playlistTracks.size
                }
            }
        }
        TrackedPlaylistOverlay(
            controller = trackedOverlay,
            padding = padding,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            onTrackSelected = onTrack,
            onPlayAll = { playlistTracks -> if (playlistTracks.isNotEmpty()) onTrack(playlistTracks, 0) },
            trackOrganizationStore = trackOrganizationStore,
            trackedPlaylistStore = trackedPlaylistStore,
            isTrackedInLibrary = isActiveTracked,
            onCopyToLocalPlaylist = onCopyTrackedToLocal,
            onTrackSelectedWithTitle = playWithTitleOrFallback,
        )
    }
}
