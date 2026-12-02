package com.aemusic.feature.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.aemusic.core.data.LocalCoverOverrides
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.PlaylistSortMode
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.data.TrackedPlaylistStore
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.data.firstValidTrackArtwork
import com.aemusic.core.data.sortByFrequentVisits
import com.aemusic.core.data.sortPlaylistTracks
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeAlphabetFastScroller
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeFavoriteButton
import com.aemusic.design.component.AeFilterChip
import com.aemusic.design.component.AeStatePane
import com.aemusic.design.component.AeStatePaneState
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.component.LocateCurrentFloatingPill
import com.aemusic.design.component.LocateCurrentIconButton
import com.aemusic.design.component.PredictiveBackContainer
import com.aemusic.design.component.horizontalScrollBoundary
import com.aemusic.design.component.isTrackItemVisible
import com.aemusic.design.component.locateTargetListIndex
import com.aemusic.design.component.scrollToLocatedTrack
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.LocalTrackContextActions
import com.aemusic.feature.common.PlaylistEditorHost
import com.aemusic.feature.common.PlaylistEditorTarget
import com.aemusic.feature.common.PlaylistSortBar
import com.aemusic.feature.common.QueueWindowPagerBar
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.rememberLocalArtworkPainter
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.common.sourceDisplayName
import com.aemusic.feature.playlist.PlaylistNameDialog
import com.aemusic.feature.playlist.PlaylistPicker
import com.aemusic.feature.playlist.onlinePlaylistOrgId
import com.aemusic.feature.settings.localized
import com.aemusic.playback.DEFAULT_QUEUE_PAGE_SIZE
import com.aemusic.playback.PlaybackCacheState
import com.aemusic.playback.clampQueueWindow
import com.aemusic.playback.computeInitialQueueWindow
import com.aemusic.playback.ensureIndexInQueueWindow
import com.aemusic.playback.expandQueueWindowAll
import com.aemusic.playback.expandQueueWindowBackward
import com.aemusic.playback.expandQueueWindowForward
import com.aemusic.playback.queueItemLazyListIndex
import com.aemusic.playback.queueNextStepCount
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class LibraryPlaylistActions(
    val create: (String) -> Unit,
    val rename: (String, String) -> Unit,
    val delete: (String) -> Unit,
    val add: (String, Track) -> Unit,
    val remove: (String, Track) -> Unit,
    val createAndAdd: (String, Track) -> Unit,
)

data class LibraryUserData(
    val favoriteKeys: Set<TrackKey>,
    val savedTracks: List<Track>,
    val playlists: List<LocalPlaylist>,
    val playlistActions: LibraryPlaylistActions,
    val trackedPlaylists: List<TrackedPlaylist> = emptyList(),
    val onOpenTrackedPlaylist: (TrackedPlaylist) -> Unit = {},
)

internal const val LIBRARY_HEADER_ITEM_COUNT = 4
internal const val FAVORITES_PLAYLIST_ID = "system:favorites"
internal const val OFFLINE_LIBRARY_PLAYLIST_ID = "system:offline_library"
private const val WEBDAV_PLAYLIST_ID = "cloud:webdav"
private const val EXPANDED_GRID_CAP = 9

private enum class OfflineFilterMode { All, LocalOnly, CachedOnly }

private data class PendingQueueUndo(
    val index: Int,
    val track: Track,
)

private data class LibraryEditorMeta(
    val target: PlaylistEditorTarget,
    val userPlaylistId: String? = null,
    val trackedPlaylist: TrackedPlaylist? = null,
)

internal fun librarySectionIndexes(
    tracks: List<Track>,
    headerItemCount: Int = 1,
): Map<Char, Int> {
    val indexes = LinkedHashMap<Char, Int>()
    tracks.forEachIndexed { offset, track ->
        val section = sectionFor(track)
        if (section !in indexes) indexes[section] = headerItemCount + offset
    }
    return indexes
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    padding: PaddingValues,
    settingsEntry: Boolean,
    immersiveTitles: Boolean,
    onSettings: () -> Unit,
    state: LibraryUiState,
    onRequestPermission: () -> Unit,
    onRetry: () -> Unit,
    currentTrack: Track?,
    onPlayTrack: (List<Track>, Int) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    userData: LibraryUserData,
    isPlaying: Boolean = false,
    isBuffering: Boolean = false,
    onWebDavMusic: () -> Unit = {},
    trackOrganizationStore: TrackOrganizationStore? = null,
    cacheState: PlaybackCacheState = PlaybackCacheState(),
    favoriteAddedAtMs: Map<TrackKey, Long> = emptyMap(),
    localAddedAtMs: Map<TrackKey, Long> = emptyMap(),
    playbackQueue: List<Track> = emptyList(),
    currentQueueIndex: Int = -1,
    queueTitle: String? = null,
    queueDisplayPageSize: Int = DEFAULT_QUEUE_PAGE_SIZE,
    onSelectQueueIndex: (Int) -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveQueueItem: (Int) -> Unit = {},
    onUndoRemoveQueueItem: (Int, Track) -> Unit = { _, _ -> },
    onPlayTrackWithTitle: ((List<Track>, Int, String) -> Unit)? = null,
    trackedPlaylistStore: TrackedPlaylistStore? = null,
    onCopyTrackedToLocal: (suspend (String, List<Track>) -> Result<Int>)? = null,
    onLoadTrackedTracksForCover: (suspend (TrackedPlaylist) -> List<Track>)? = null,
    initialPlaylistId: String? = null,
    onConsumeInitialPlaylist: () -> Unit = {},
) {
    val haptics = LocalAeHaptics.current
    val orgState = LocalTrackOrganization.current
    val coverOverrides = LocalCoverOverrides.current
    val contextActions = LocalTrackContextActions.current
    val favoriteKeys = userData.favoriteKeys
    val playlistActions = userData.playlistActions
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val orderedPlaylists = remember(userData.playlists, orgState.playlistOrder, orgState.playlistVisits) {
        val pinnedById = userData.playlists.associateBy { it.id }
        val pinned = orgState.playlistOrder.mapNotNull(pinnedById::get)
        val pinnedIds = pinned.mapTo(hashSetOf()) { it.id }
        val remaining = sortByFrequentVisits(
            userData.playlists.filterNot { it.id in pinnedIds },
            { it.id },
            orgState.playlistVisits,
        )
        pinned + remaining
    }
    val orderedTracked = remember(userData.trackedPlaylists, orgState.playlistVisits) {
        sortByFrequentVisits(
            userData.trackedPlaylists,
            { onlinePlaylistOrgId(it.source, it.id) },
            orgState.playlistVisits,
        )
    }

    val contentTracks = (state as? LibraryUiState.Content)?.tracks.orEmpty()
    val tracksByKey = remember(contentTracks, userData.savedTracks, playbackQueue) {
        (contentTracks + userData.savedTracks + playbackQueue).associateBy(Track::key)
    }
    val cachedOnlineTracks = remember(cacheState.completeReferences, userData.savedTracks, playbackQueue) {
        if (cacheState.completeReferences.isEmpty()) emptyList()
        else (userData.savedTracks + playbackQueue)
            .filter { it.sourceId != MusicSourceId.Local && it.playbackRef in cacheState.completeReferences }
            .distinctBy(Track::key)
    }
    val offlineAllTracks = remember(contentTracks, cachedOnlineTracks) {
        (contentTracks + cachedOnlineTracks).distinctBy(Track::key)
    }
    val favoriteTracks = remember(favoriteKeys, tracksByKey) {
        favoriteKeys.mapNotNull(tracksByKey::get)
    }

    var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var createPlaylist by remember { mutableStateOf(false) }
    var pickerTrack by remember { mutableStateOf<Track?>(null) }
    var editorMeta by remember { mutableStateOf<LibraryEditorMeta?>(null) }
    var shelfExpanded by rememberSaveable { mutableStateOf(false) }
    var showAllExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(initialPlaylistId) {
        val target = initialPlaylistId?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        trackOrganizationStore?.recordPlaylistVisit(target)
        selectedPlaylistId = target
        onConsumeInitialPlaylist()
    }

    var pendingUndo by remember { mutableStateOf<PendingQueueUndo?>(null) }
    LaunchedEffect(pendingUndo) {
        if (pendingUndo != null) {
            delay(5_000L)
            pendingUndo = null
        }
    }

    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(160f) }

    val queueRowKeys = remember(playbackQueue) {
        val seen = HashMap<String, Int>()
        playbackQueue.map { item ->
            val base = "${item.sourceId.value}:${item.id.value}"
            val count = (seen[base] ?: 0) + 1
            seen[base] = count
            if (count == 1) "queue:$base" else "queue:$base#$count"
        }
    }
    val validCurrentQueueIndex = currentQueueIndex.takeIf { it in playbackQueue.indices } ?: -1
    var queueWindow by remember(queueDisplayPageSize) {
        mutableStateOf(
            computeInitialQueueWindow(
                totalCount = playbackQueue.size,
                currentIndex = validCurrentQueueIndex,
                pageSize = queueDisplayPageSize,
            ),
        )
    }
    var lastTrackedQueueSize by remember { mutableIntStateOf(playbackQueue.size) }
    var lastTrackedQueueTitle by remember { mutableStateOf(queueTitle) }
    var pendingLocateQueueIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(playbackQueue.size, queueTitle, queueDisplayPageSize) {
        val sizeDelta = kotlin.math.abs(playbackQueue.size - lastTrackedQueueSize)
        val replacedQueue = queueTitle != lastTrackedQueueTitle || lastTrackedQueueSize == 0 || sizeDelta > 2
        queueWindow = if (replacedQueue) {
            computeInitialQueueWindow(playbackQueue.size, validCurrentQueueIndex, queueDisplayPageSize)
        } else {
            clampQueueWindow(queueWindow, playbackQueue.size, validCurrentQueueIndex, queueDisplayPageSize)
        }
        lastTrackedQueueSize = playbackQueue.size
        lastTrackedQueueTitle = queueTitle
    }
    val activeWindow = remember(queueWindow, playbackQueue.size, validCurrentQueueIndex, queueDisplayPageSize) {
        clampQueueWindow(queueWindow, playbackQueue.size, validCurrentQueueIndex, queueDisplayPageSize)
    }

    val targetLibraryIndex = queueItemLazyListIndex(
        realQueueIndex = validCurrentQueueIndex,
        window = activeWindow,
        headerItemCount = LIBRARY_HEADER_ITEM_COUNT,
    )
    val isCurrentLibraryVisible by remember(targetLibraryIndex) {
        derivedStateOf {
            targetLibraryIndex != null && isTrackItemVisible(
                listState.layoutInfo.visibleItemsInfo.map { it.index },
                targetLibraryIndex,
            )
        }
    }
    LaunchedEffect(pendingLocateQueueIndex, activeWindow) {
        val locateIdx = pendingLocateQueueIndex ?: return@LaunchedEffect
        val target = queueItemLazyListIndex(locateIdx, activeWindow, LIBRARY_HEADER_ITEM_COUNT)
        if (target != null) {
            pendingLocateQueueIndex = null
            scrollToLocatedTrack(listState, target)
        }
    }

    val neteaseName = localized("NetEase", "网易云")
    val bilibiliName = localized("Bilibili", "哔哩哔哩")
    val offlineFallbackName = localized("Local & Cached", "本地与已缓存")
    val offlineSubtitle = localized(
        "${contentTracks.size} local · ${cachedOnlineTracks.size} cached",
        "本地 ${contentTracks.size} · 缓存 ${cachedOnlineTracks.size}",
    )
    val favoritesFallbackName = localized("Liked songs", "收藏歌曲")
    val songsUnit = localized("songs", "首")
    val defaultQueueTitle = localized("Playback Queue", "当前播放队列")

    val openEditorForOffline: () -> Unit = {
        editorMeta = LibraryEditorMeta(
            target = PlaylistEditorTarget(
                playlistId = OFFLINE_LIBRARY_PLAYLIST_ID,
                fallbackTitle = offlineFallbackName,
                subtitle = offlineSubtitle,
                tracks = offlineAllTracks,
                defaultCover = firstValidTrackArtwork(offlineAllTracks, coverOverrides, orgState),
                canRenameDirectly = false,
                canPinOrder = false,
                canDelete = false,
            ),
        )
    }
    val openEditorForFavorites: () -> Unit = {
        editorMeta = LibraryEditorMeta(
            target = PlaylistEditorTarget(
                playlistId = FAVORITES_PLAYLIST_ID,
                fallbackTitle = favoritesFallbackName,
                subtitle = "${favoriteTracks.size} $songsUnit",
                tracks = favoriteTracks,
                defaultCover = firstValidTrackArtwork(favoriteTracks, coverOverrides, orgState),
                canRenameDirectly = false,
                canPinOrder = false,
                canDelete = false,
            ),
        )
    }
    val openEditorForUserPlaylist: (LocalPlaylist) -> Unit = { playlist ->
        val tracks = playlist.trackKeys.mapNotNull(tracksByKey::get)
        editorMeta = LibraryEditorMeta(
            target = PlaylistEditorTarget(
                playlistId = playlist.id,
                fallbackTitle = playlist.name,
                subtitle = "${tracks.size} $songsUnit",
                tracks = tracks,
                defaultCover = firstValidTrackArtwork(tracks, coverOverrides, orgState),
                canRenameDirectly = true,
                canPinOrder = true,
                canDelete = true,
            ),
            userPlaylistId = playlist.id,
        )
    }
    val openEditorForTracked: (TrackedPlaylist, String) -> Unit = { tracked, platformName ->
        val orgId = onlinePlaylistOrgId(tracked.source, tracked.id)
        editorMeta = LibraryEditorMeta(
            target = PlaylistEditorTarget(
                playlistId = orgId,
                fallbackTitle = tracked.title,
                subtitle = "$platformName · ${tracked.trackCount}",
                defaultCover = tracked.coverUrl?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                    ?: ArtworkRef.Missing,
                isTrackedInLibrary = true,
                canToggleTrackInLibrary = trackedPlaylistStore != null,
                canCopyToLocalPlaylist = onCopyTrackedToLocal != null,
            ),
            trackedPlaylist = tracked,
        )
    }

    val playlistEntries = buildList {
        val offlineCustomCover = orgState.playlistCovers[OFFLINE_LIBRARY_PLAYLIST_ID]
            ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
        add(
            LibraryPlaylistTileModel(
                id = OFFLINE_LIBRARY_PLAYLIST_ID,
                name = orgState.playlistDisplayTitle(OFFLINE_LIBRARY_PLAYLIST_ID, offlineFallbackName),
                subtitle = localized(
                    "${contentTracks.size} local · ${cachedOnlineTracks.size} cached",
                    "本地 ${contentTracks.size} · 缓存 ${cachedOnlineTracks.size}",
                ),
                artwork = offlineCustomCover
                    ?: firstValidTrackArtwork(offlineAllTracks, coverOverrides, orgState),
                onClick = {
                    trackOrganizationStore?.recordPlaylistVisit(OFFLINE_LIBRARY_PLAYLIST_ID)
                    selectedPlaylistId = OFFLINE_LIBRARY_PLAYLIST_ID
                },
                onLongClick = if (trackOrganizationStore != null) openEditorForOffline else null,
            ),
        )
        val favCustomCover = orgState.playlistCovers[FAVORITES_PLAYLIST_ID]
            ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
        add(
            LibraryPlaylistTileModel(
                id = FAVORITES_PLAYLIST_ID,
                name = orgState.playlistDisplayTitle(FAVORITES_PLAYLIST_ID, favoritesFallbackName),
                subtitle = localized("${favoriteTracks.size} songs", "${favoriteTracks.size} 首"),
                artwork = favCustomCover
                    ?: firstValidTrackArtwork(favoriteTracks, coverOverrides, orgState),
                onClick = {
                    trackOrganizationStore?.recordPlaylistVisit(FAVORITES_PLAYLIST_ID)
                    selectedPlaylistId = FAVORITES_PLAYLIST_ID
                },
                onLongClick = if (trackOrganizationStore != null) openEditorForFavorites else null,
            ),
        )
        add(
            LibraryPlaylistTileModel(
                id = WEBDAV_PLAYLIST_ID,
                name = localized("WebDAV music", "WebDAV 音乐库"),
                subtitle = localized("Browse folders & play", "浏览目录并播放歌曲"),
                artwork = ArtworkRef.Missing,
                onClick = onWebDavMusic,
            ),
        )
        orderedPlaylists.forEach { playlist ->
            val pTracks = playlist.trackKeys.mapNotNull(tracksByKey::get)
            val customCover = orgState.playlistCovers[playlist.id]
                ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
            add(
                LibraryPlaylistTileModel(
                    id = playlist.id,
                    name = orgState.playlistDisplayTitle(playlist.id, playlist.name),
                    subtitle = localized("${playlist.trackKeys.size} songs", "${playlist.trackKeys.size} 首"),
                    artwork = customCover
                        ?: firstValidTrackArtwork(pTracks, coverOverrides, orgState),
                    onClick = {
                        trackOrganizationStore?.recordPlaylistVisit(playlist.id)
                        selectedPlaylistId = playlist.id
                    },
                    onLongClick = if (trackOrganizationStore != null) {
                        { openEditorForUserPlaylist(playlist) }
                    } else null,
                ),
            )
        }
        orderedTracked.forEach { tracked ->
            val sourceName = if (tracked.source == "netease") neteaseName else bilibiliName
            val orgId = onlinePlaylistOrgId(tracked.source, tracked.id)
            val customCover = orgState.playlistCovers[orgId]
                ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
            val defaultCover = tracked.coverUrl?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                ?: ArtworkRef.Missing
            add(
                LibraryPlaylistTileModel(
                    id = "tracked:${tracked.source}:${tracked.id}",
                    name = orgState.playlistDisplayTitle(orgId, tracked.title),
                    subtitle = "$sourceName · ${tracked.trackCount}",
                    artwork = customCover ?: defaultCover,
                    onClick = {
                        trackOrganizationStore?.recordPlaylistVisit(orgId)
                        userData.onOpenTrackedPlaylist(tracked)
                    },
                    onLongClick = if (trackOrganizationStore != null) {
                        { openEditorForTracked(tracked, sourceName) }
                    } else null,
                ),
            )
        }
    }

    val selectedPlaylist = orderedPlaylists.firstOrNull { it.id == selectedPlaylistId }
    val detailPlaylistId = selectedPlaylistId
    val detailFallbackName = when (detailPlaylistId) {
        OFFLINE_LIBRARY_PLAYLIST_ID -> offlineFallbackName
        FAVORITES_PLAYLIST_ID -> favoritesFallbackName
        else -> selectedPlaylist?.name.orEmpty()
    }
    val detailTracks = when (detailPlaylistId) {
        OFFLINE_LIBRARY_PLAYLIST_ID -> offlineAllTracks
        FAVORITES_PLAYLIST_ID -> favoriteTracks
        else -> selectedPlaylist?.trackKeys?.mapNotNull(tracksByKey::get).orEmpty()
    }
    val detailAddedAtMs = when (detailPlaylistId) {
        OFFLINE_LIBRARY_PLAYLIST_ID -> localAddedAtMs
        FAVORITES_PLAYLIST_ID -> favoriteAddedAtMs
        else -> selectedPlaylist?.trackAddedAtMs.orEmpty()
    }

    val playTracksWithPlaylistTitle: (List<Track>, Int, String) -> Unit = { tracks, index, title ->
        if (tracks.isNotEmpty()) {
            onPlayTrackWithTitle?.invoke(tracks, index, title) ?: onPlayTrack(tracks, index)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = pagePadding(padding),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
            ) {
                item(key = "library-header") {
                    LibraryTitle(settingsEntry, immersiveTitles, onSettings)
                }
                item(key = "library-playlists-header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = localized("Playlists", "歌单"),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (playlistEntries.size > 3) {
                            TextButton(
                                onClick = {
                                    haptics.perform(AeHapticEvent.LightClick)
                                    shelfExpanded = !shelfExpanded
                                    if (!shelfExpanded) showAllExpanded = false
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                            ) {
                                Text(
                                    text = if (shelfExpanded) localized("Collapse", "收起")
                                    else localized("Expand (${playlistEntries.size})", "展开 (${playlistEntries.size})"),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                haptics.perform(AeHapticEvent.LightClick)
                                createPlaylist = true
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                        ) {
                            Text(
                                text = localized("New", "新建"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                item(key = "library-playlists-shelf") {
                    LibraryPlaylistShelf(
                        entries = playlistEntries,
                        expanded = shelfExpanded,
                        showAllExpanded = showAllExpanded,
                        onToggleShowAll = { showAllExpanded = !showAllExpanded },
                    )
                }
                item(key = "library-songs-header") {
                    Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        val headerTitle = if (!queueTitle.isNullOrBlank()) {
                            localized("Queue · $queueTitle (${playbackQueue.size})", "当前队列 · $queueTitle (${playbackQueue.size})")
                        } else {
                            localized("Playback Queue (${playbackQueue.size})", "当前播放队列 (${playbackQueue.size})")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = headerTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (activeWindow.isWindowed) {
                                    Text(
                                        text = localized(
                                            "Showing ${activeWindow.startIndex + 1}–${activeWindow.endExclusive} of ${playbackQueue.size} · Swipe to remove · Drag handle",
                                            "当前显示第 ${activeWindow.startIndex + 1}–${activeWindow.endExclusive} 首 / 共 ${playbackQueue.size} 首 · 左右滑移出 · 拖动排序",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else if (playbackQueue.size > 1) {
                                    Text(
                                        text = localized(
                                            "Swipe to remove · Drag right handle to reorder",
                                            "左右滑移出队列 · 按住右侧手柄拖动排序",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (playbackQueue.size > 1) {
                                TextButton(
                                    onClick = {
                                        haptics.perform(AeHapticEvent.LightClick)
                                        val shuffledTitle = queueTitle ?: defaultQueueTitle
                                        playTracksWithPlaylistTitle(playbackQueue.shuffled(), 0, shuffledTitle)
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                ) {
                                    Text(
                                        text = localized("Shuffle", "随机播放"),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        val undoEntry = pendingUndo
                        if (undoEntry != null) {
                            AeSurface(
                                role = AeSurfaceRole.Raised,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = AeSpacing.md, vertical = AeSpacing.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                ) {
                                    Text(
                                        text = localized(
                                            "Removed \"${undoEntry.track.effectiveTitle(orgState)}\"",
                                            "已移出「${undoEntry.track.effectiveTitle(orgState)}」",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = {
                                            haptics.perform(AeHapticEvent.LightClick)
                                            onUndoRemoveQueueItem(undoEntry.index, undoEntry.track)
                                            pendingUndo = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = localized("Undo", "撤销"),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (playbackQueue.isEmpty()) {
                    item(key = "library-queue-empty") {
                        when (state) {
                            LibraryUiState.PermissionRequired -> AeStatePane(
                                state = AeStatePaneState.Empty(
                                    localized("No active queue yet", "暂无正在播放的队列"),
                                    localized(
                                        "Allow audio access to scan local music or open Playlists above.",
                                        "授权读取本地音乐，或直接打开上方歌单开始播放。",
                                    ),
                                ),
                                actionLabel = localized("Allow access", "允许读取"),
                                onAction = onRequestPermission,
                            )
                            else -> AeStatePane(
                                state = AeStatePaneState.Empty(
                                    localized("Playback queue is empty", "当前播放队列为空"),
                                    localized(
                                        "Open \"Local & Cached\" or any playlist above to start playing.",
                                        "点击上方「本地与已缓存」或任意歌单点播曲目，队列会实时同步在这里。",
                                    ),
                                ),
                                actionLabel = localized("Open Local & Cached", "打开本地与已缓存"),
                                onAction = {
                                    trackOrganizationStore?.recordPlaylistVisit(OFFLINE_LIBRARY_PLAYLIST_ID)
                                    selectedPlaylistId = OFFLINE_LIBRARY_PLAYLIST_ID
                                },
                            )
                        }
                    }
                } else {
                    if (activeWindow.hasPrevious) {
                        item(key = "library-queue-load-prev") {
                            val step = queueNextStepCount(activeWindow.remainingBefore, queueDisplayPageSize)
                            QueueWindowPagerBar(
                                primaryLabel = localized(
                                    "Load previous $step (${activeWindow.remainingBefore} above)",
                                    "加载前面 $step 首（上方还有 ${activeWindow.remainingBefore} 首）",
                                ),
                                onPrimaryClick = {
                                    queueWindow = expandQueueWindowBackward(activeWindow, queueDisplayPageSize)
                                },
                                secondaryLabel = if (activeWindow.remainingBefore > step) {
                                    localized("Show all", "展开全部")
                                } else null,
                                onSecondaryClick = if (activeWindow.remainingBefore > step) {
                                    { queueWindow = expandQueueWindowAll(playbackQueue.size) }
                                } else null,
                            )
                        }
                    }
                    items(
                        count = activeWindow.visibleCount,
                        key = { offset -> queueRowKeys[activeWindow.startIndex + offset] },
                    ) { offset ->
                        val index = activeWindow.startIndex + offset
                        val track = playbackQueue[index]
                        val rowKey = queueRowKeys[index]
                        val isCurrent = index == validCurrentQueueIndex
                        val isDragging = draggingKey == rowKey
                        val currentIndexState = rememberUpdatedState(index)
                        val queueSizeState = rememberUpdatedState(playbackQueue.size)
                        val windowStartState = rememberUpdatedState(activeWindow.startIndex)
                        val windowEndState = rememberUpdatedState(activeWindow.endExclusive - 1)

                        DisposableEffect(rowKey) {
                            onDispose {
                                if (draggingKey == rowKey) {
                                    draggingKey = null
                                    dragOffsetY = 0f
                                }
                            }
                        }

                        val dismissState = rememberSwipeToDismissBoxState(
                            initialValue = SwipeToDismissBoxValue.Settled,
                            positionalThreshold = SwipeToDismissBoxDefaults.positionalThreshold,
                        )
                        LaunchedEffect(rowKey, playbackQueue.size) {
                            if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                                dismissState.reset()
                            }
                        }

                        val isSwiping = dismissState.dismissDirection != SwipeToDismissBoxValue.Settled ||
                            dismissState.targetValue != SwipeToDismissBoxValue.Settled

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                    scaleX = if (isDragging) 1.02f else 1f
                                    scaleY = if (isDragging) 1.02f else 1f
                                    shadowElevation = if (isDragging) 12f else 0f
                                }
                                .onGloballyPositioned { coords ->
                                    val h = coords.size.height.toFloat()
                                    if (h > 0f) rowHeightPx = h
                                },
                        ) {
                            SwipeToDismissBox(
                                state = dismissState,
                                enableDismissFromStartToEnd = playbackQueue.size > 1,
                                enableDismissFromEndToStart = playbackQueue.size > 1,
                                gesturesEnabled = playbackQueue.size > 1 && draggingKey == null,
                                onDismiss = { direction ->
                                    if (direction != SwipeToDismissBoxValue.Settled && playbackQueue.size > 1) {
                                        val removedIdx = currentIndexState.value
                                        val removedTrack = track
                                        haptics.perform(AeHapticEvent.HeavyImpact)
                                        pendingUndo = PendingQueueUndo(removedIdx, removedTrack)
                                        onRemoveQueueItem(removedIdx)
                                    }
                                },
                                backgroundContent = {
                                    if (isSwiping) {
                                        val fromStart = dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(MaterialTheme.shapes.medium)
                                                .background(MaterialTheme.colorScheme.errorContainer)
                                                .padding(horizontal = AeSpacing.lg),
                                            contentAlignment = if (fromStart) Alignment.CenterStart else Alignment.CenterEnd,
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                                            ) {
                                                Icon(
                                                    imageVector = AeIcons.Delete,
                                                    contentDescription = localized("Remove from queue", "移出队列"),
                                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                                )
                                                Text(
                                                    text = localized("Remove", "移出队列"),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                )
                                            }
                                        }
                                    } else {
                                        Box(Modifier.fillMaxSize())
                                    }
                                },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.medium)
                                        .background(
                                            if (isSwiping || isDragging) {
                                                MaterialTheme.colorScheme.surfaceContainerLow
                                            } else {
                                                Color.Transparent
                                            },
                                        ),
                                ) {
                                    QueueTrackRow(
                                    track = track,
                                    index = index,
                                    isCurrent = isCurrent,
                                    isPlaying = isCurrent && isPlaying,
                                    isBuffering = isCurrent && isBuffering,
                                    isFavorite = favoriteKeys.contains(track.key()),
                                    canReorder = playbackQueue.size > 1,
                                    onClick = { onSelectQueueIndex(index) },
                                    onLongClick = contextActions?.let { actions ->
                                        {
                                            haptics.perform(AeHapticEvent.HeavyImpact)
                                            actions.onLongPressTrack(track)
                                        }
                                    },
                                    onToggleFavorite = { onToggleFavorite(track) },
                                    onAddToPlaylist = { pickerTrack = track },
                                    dragHandle = if (playbackQueue.size > 1) {
                                        {
                                            Box(
                                                modifier = Modifier
                                                    .size(width = 40.dp, height = 44.dp)
                                                    .pointerInput(rowKey) {
                                                        detectVerticalDragGestures(
                                                            onDragStart = {
                                                                haptics.perform(AeHapticEvent.LightClick)
                                                                draggingKey = rowKey
                                                                dragOffsetY = 0f
                                                            },
                                                            onDragEnd = {
                                                                draggingKey = null
                                                                dragOffsetY = 0f
                                                            },
                                                            onDragCancel = {
                                                                draggingKey = null
                                                                dragOffsetY = 0f
                                                            },
                                                            onVerticalDrag = { change, dragAmount ->
                                                                change.consume()
                                                                if (draggingKey != rowKey) draggingKey = rowKey
                                                                dragOffsetY += dragAmount
                                                                val step = rowHeightPx.coerceAtLeast(96f)
                                                                val threshold = step * 0.65f
                                                                val cur = currentIndexState.value
                                                                val maxIdx = queueSizeState.value - 1
                                                                val minWin = windowStartState.value
                                                                val maxWin = windowEndState.value
                                                                if (dragOffsetY > threshold && cur < maxWin && cur in 0 until maxIdx) {
                                                                    onMoveQueueItem(cur, cur + 1)
                                                                    dragOffsetY -= step
                                                                    haptics.perform(AeHapticEvent.LightClick)
                                                                } else if (dragOffsetY < -threshold && cur > minWin && cur > 0) {
                                                                    onMoveQueueItem(cur, cur - 1)
                                                                    dragOffsetY += step
                                                                    haptics.perform(AeHapticEvent.LightClick)
                                                                }
                                                            },
                                                        )
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = AeIcons.DragHandle,
                                                    contentDescription = localized("Drag to reorder", "拖动调整队列顺序"),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    } else null,
                                )
                                }
                            }
                        }
                    }
                    if (activeWindow.hasMore) {
                        item(key = "library-queue-load-more") {
                            val step = queueNextStepCount(activeWindow.remainingAfter, queueDisplayPageSize)
                            QueueWindowPagerBar(
                                primaryLabel = localized(
                                    "Load $step more (${activeWindow.remainingAfter} left)",
                                    "继续加载 $step 首（剩余 ${activeWindow.remainingAfter} 首）",
                                ),
                                onPrimaryClick = {
                                    queueWindow = expandQueueWindowForward(activeWindow, queueDisplayPageSize)
                                },
                                secondaryLabel = if (activeWindow.remainingAfter > step) {
                                    localized("Show all", "展开全部")
                                } else null,
                                onSecondaryClick = if (activeWindow.remainingAfter > step) {
                                    { queueWindow = expandQueueWindowAll(playbackQueue.size) }
                                } else null,
                            )
                        }
                    }
                }
            }

            LocateCurrentFloatingPill(
                visible = validCurrentQueueIndex in playbackQueue.indices && !isCurrentLibraryVisible,
                onClick = {
                    if (validCurrentQueueIndex !in playbackQueue.indices) return@LocateCurrentFloatingPill
                    if (validCurrentQueueIndex in activeWindow) {
                        targetLibraryIndex?.let { index ->
                            scope.launch { scrollToLocatedTrack(listState, index) }
                        }
                    } else {
                        queueWindow = ensureIndexInQueueWindow(activeWindow, validCurrentQueueIndex, queueDisplayPageSize)
                        pendingLocateQueueIndex = validCurrentQueueIndex
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = AeSpacing.lg, bottom = padding.calculateBottomPadding() + AeSpacing.md),
            )
        }

        PredictiveBackContainer(
            visible = detailPlaylistId != null,
            onBack = { selectedPlaylistId = null },
        ) {
            if (detailPlaylistId != null) {
                LocalPlaylistDetailScreen(
                    playlistId = detailPlaylistId,
                    fallbackName = detailFallbackName,
                    tracks = detailTracks,
                    addedAtMsByKey = detailAddedAtMs,
                    isOfflineLibrary = detailPlaylistId == OFFLINE_LIBRARY_PLAYLIST_ID,
                    offlineLocalCount = contentTracks.size,
                    offlineCachedCount = cachedOnlineTracks.size,
                    localLibraryState = state,
                    onRequestPermission = onRequestPermission,
                    onRetryLocal = onRetry,
                    canRemoveTracks = selectedPlaylist != null,
                    currentTrack = currentTrack,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    bottomPadding = padding.calculateBottomPadding(),
                    onBack = { selectedPlaylistId = null },
                    onPlayTracksWithTitle = playTracksWithPlaylistTitle,
                    onOpenEditor = {
                        when (detailPlaylistId) {
                            OFFLINE_LIBRARY_PLAYLIST_ID -> openEditorForOffline()
                            FAVORITES_PLAYLIST_ID -> openEditorForFavorites()
                            else -> selectedPlaylist?.let(openEditorForUserPlaylist)
                        }
                    },
                    onRemoveTrack = { track ->
                        selectedPlaylist?.let { playlistActions.remove(it.id, track) }
                    },
                    trackOrganizationStore = trackOrganizationStore,
                )
            }
        }
    }

    if (createPlaylist) {
        PlaylistNameDialog(localized("New playlist", "新建歌单"), "", { createPlaylist = false }) {
            playlistActions.create(it)
            createPlaylist = false
        }
    }
    pickerTrack?.let { track ->
        PlaylistPicker(
            playlists = orderedPlaylists,
            onDismiss = { pickerTrack = null },
            onAdd = { playlistActions.add(it, track) },
            onCreateAndAdd = { playlistActions.createAndAdd(it, track) },
        )
    }
    val activeEditor = editorMeta
    if (activeEditor != null && trackOrganizationStore != null) {
        val orderedIds = remember(orderedPlaylists) { orderedPlaylists.map { it.id } }
        PlaylistEditorHost(
            target = activeEditor.target,
            trackOrganizationStore = trackOrganizationStore,
            onDismiss = { editorMeta = null },
            orderedLocalPlaylistIds = orderedIds,
            onRenameDirect = activeEditor.userPlaylistId?.let { id ->
                { newName -> playlistActions.rename(id, newName) }
            },
            onDeleteDirect = activeEditor.userPlaylistId?.let { id ->
                {
                    playlistActions.delete(id)
                    if (selectedPlaylistId == id) selectedPlaylistId = null
                    editorMeta = null
                }
            },
            onToggleTrackInLibrary = activeEditor.trackedPlaylist?.let { tracked ->
                if (trackedPlaylistStore != null) {
                    {
                        trackedPlaylistStore.removeTracked(tracked.source, tracked.id)
                        editorMeta = null
                    }
                } else null
            },
            onCopyToLocalPlaylist = activeEditor.trackedPlaylist?.let { tracked ->
                onCopyTrackedToLocal?.let { copyFn ->
                    {
                        val tracks = onLoadTrackedTracksForCover?.invoke(tracked).orEmpty()
                        val title = orgState.playlistDisplayTitle(activeEditor.target.playlistId, tracked.title)
                        copyFn(title, tracks)
                    }
                }
            },
            onLoadTracksForCover = activeEditor.trackedPlaylist?.let { tracked ->
                onLoadTrackedTracksForCover?.let { loader -> { loader(tracked) } }
            },
        )
    }
}

internal fun sectionFor(track: Track): Char =
    track.title.trim().firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'

@Composable
private fun LibraryTitle(settingsEntry: Boolean, immersiveTitles: Boolean, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            localized("Library", "曲库"),
            Modifier.weight(1f),
            style = if (immersiveTitles) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
        )
        if (settingsEntry) {
            IconButton(onClick = onSettings) {
                Icon(AeIcons.Settings, localized("Settings", "设置"))
            }
        }
    }
}

@Composable
private fun QueueTrackRow(
    track: Track,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isFavorite: Boolean,
    canReorder: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    dragHandle: (@Composable () -> Unit)? = null,
) {
    val orgState = LocalTrackOrganization.current
    val artwork = rememberTrackArtworkPainter(LocalContext.current, track)
    val artist = track.artistLabel(localized("Unknown artist", "未知艺人"))
    val metadata = listOfNotNull(
        artist,
        sourceDisplayName(track.sourceId.value),
        formatDuration(track.duration.milliseconds),
    ).joinToString(" · ")
    AeTrackRow(
        title = track.effectiveTitle(orgState),
        metadata = metadata,
        onClick = onClick,
        onLongClick = onLongClick,
        artwork = artwork,
        isCurrent = isCurrent,
        isPlaying = isPlaying,
        isBuffering = isBuffering,
        leadingBadge = "%02d".format(index + 1),
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AeFavoriteButton(
                    isFavorite = isFavorite,
                    contentDescription = localized("Favorite", "收藏"),
                    addToPlaylistDescription = localized("Add to playlist", "添加到歌单"),
                    onClick = onToggleFavorite,
                    onLongClick = onAddToPlaylist,
                )
                if (canReorder && dragHandle != null) {
                    dragHandle()
                }
            }
        },
    )
}

private data class LibraryPlaylistTileModel(
    val id: String,
    val name: String,
    val subtitle: String,
    val artwork: ArtworkRef,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null,
)

@Composable
private fun LibraryPlaylistShelf(
    entries: List<LibraryPlaylistTileModel>,
    expanded: Boolean,
    showAllExpanded: Boolean,
    onToggleShowAll: () -> Unit,
) {
    if (!expanded) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScrollBoundary(),
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
            contentPadding = PaddingValues(end = AeSpacing.lg),
        ) {
            items(entries, key = { it.id }) { entry ->
                LibraryPlaylistCard(entry = entry, fillGridCell = false)
            }
        }
    } else {
        val visible = if (showAllExpanded || entries.size <= EXPANDED_GRID_CAP) {
            entries
        } else {
            entries.take(EXPANDED_GRID_CAP)
        }
        Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.md)) {
            visible.chunked(3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                ) {
                    row.forEach { entry ->
                        LibraryPlaylistCard(
                            entry = entry,
                            fillGridCell = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (entries.size > EXPANDED_GRID_CAP) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = onToggleShowAll) {
                        Text(
                            if (showAllExpanded) {
                                localized("Show top 9", "收起至前 9 个")
                            } else {
                                localized("Show all (${entries.size})", "显示全部 ${entries.size} 个")
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryPlaylistCard(
    entry: LibraryPlaylistTileModel,
    fillGridCell: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = LocalAeHaptics.current
    val cardModifier = if (fillGridCell) modifier else modifier.width(136.dp)
    val artModifier = if (fillGridCell) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier.size(136.dp)
    Column(
        modifier = cardModifier
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onClick = {
                    haptics.perform(AeHapticEvent.LightClick)
                    entry.onClick()
                },
                onLongClick = entry.onLongClick?.let { longClick ->
                    {
                        haptics.perform(AeHapticEvent.HeavyImpact)
                        longClick()
                    }
                },
            )
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AeArtwork(
            painter = rememberLocalArtworkPainter(context, entry.artwork, targetPx = 400),
            contentDescription = null,
            fallbackKey = entry.name,
            shape = MaterialTheme.shapes.medium,
            modifier = artModifier,
        )
        Text(
            text = entry.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = entry.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LocalPlaylistDetailScreen(
    playlistId: String,
    fallbackName: String,
    tracks: List<Track>,
    addedAtMsByKey: Map<TrackKey, Long>,
    isOfflineLibrary: Boolean,
    offlineLocalCount: Int,
    offlineCachedCount: Int,
    localLibraryState: LibraryUiState,
    onRequestPermission: () -> Unit,
    onRetryLocal: () -> Unit,
    canRemoveTracks: Boolean,
    currentTrack: Track?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlayTracksWithTitle: (List<Track>, Int, String) -> Unit,
    onOpenEditor: () -> Unit,
    onRemoveTrack: (Track) -> Unit,
    trackOrganizationStore: TrackOrganizationStore?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val orgState = LocalTrackOrganization.current
    val coverOverrides = LocalCoverOverrides.current
    val displayTitle = orgState.playlistDisplayTitle(playlistId, fallbackName)

    var offlineFilter by rememberSaveable(playlistId) { mutableStateOf(OfflineFilterMode.All) }
    val filteredTracks = remember(tracks, isOfflineLibrary, offlineFilter) {
        if (!isOfflineLibrary) {
            tracks
        } else {
            when (offlineFilter) {
                OfflineFilterMode.All -> tracks
                OfflineFilterMode.LocalOnly -> tracks.filter { it.sourceId == MusicSourceId.Local }
                OfflineFilterMode.CachedOnly -> tracks.filter { it.sourceId != MusicSourceId.Local }
            }
        }
    }
    val sortMode = if (trackOrganizationStore != null) {
        orgState.sortModeFor(playlistId)
    } else {
        PlaylistSortMode.Default
    }
    val displayedTracks = remember(filteredTracks, sortMode, orgState, addedAtMsByKey) {
        sortPlaylistTracks(filteredTracks, sortMode, orgState, addedAtMsByKey)
    }
    val showLocalStatusBanner = isOfflineLibrary &&
        offlineFilter != OfflineFilterMode.CachedOnly &&
        localLibraryState !is LibraryUiState.Content
    val detailHeaderCount = 1 + (if (showLocalStatusBanner) 1 else 0)

    val sections = remember(displayedTracks, sortMode) {
        if (sortMode == PlaylistSortMode.TitleAsc) displayedTracks.map(::sectionFor).distinct() else emptyList()
    }
    val sectionIndexes = remember(displayedTracks, sortMode, detailHeaderCount) {
        if (sortMode == PlaylistSortMode.TitleAsc) librarySectionIndexes(displayedTracks, detailHeaderCount)
        else emptyMap()
    }
    val hasFastScroller = sortMode == PlaylistSortMode.TitleAsc && displayedTracks.size >= 12

    val showCompactTitle by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val currentKey = currentTrack?.key()
    val currentTrackIndex = remember(displayedTracks, currentKey) {
        if (currentKey == null) -1 else displayedTracks.indexOfFirst { it.key() == currentKey }
    }
    val targetListIndex = locateTargetListIndex(currentTrackIndex, headerItemCount = detailHeaderCount)
    val isLocatedVisible by remember(targetListIndex) {
        derivedStateOf {
            targetListIndex != null && isTrackItemVisible(
                listState.layoutInfo.visibleItemsInfo.map { it.index },
                targetListIndex,
            )
        }
    }
    val onLocateCurrent: () -> Unit = {
        targetListIndex?.let { index ->
            scope.launch { scrollToLocatedTrack(listState, index) }
        }
    }
    val headerGlow = Brush.verticalGradient(
        listOf(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
            MaterialTheme.colorScheme.background,
        ),
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(headerGlow)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AeSpacing.sm, vertical = AeSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(AeIcons.Back, localized("Back", "返回"))
                }
                CompactLocalDetailTitle(
                    visible = showCompactTitle,
                    title = displayTitle,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = AeSpacing.xs),
                )
                if (targetListIndex != null) {
                    LocateCurrentIconButton(
                        onClick = onLocateCurrent,
                        highlighted = !isLocatedVisible,
                    )
                }
                if (trackOrganizationStore != null) {
                    IconButton(onClick = onOpenEditor) {
                        Icon(AeIcons.Edit, localized("Edit playlist", "管理歌单"))
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AeSpacing.md,
                        end = AeSpacing.md,
                        top = AeSpacing.xs,
                        bottom = bottomPadding + AeSpacing.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                ) {
                    item(key = "local-playlist-hero") {
                        AeSurface(
                            role = AeSurfaceRole.Raised,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = AeSpacing.sm),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(AeSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
                            ) {
                                val customCover = orgState.playlistCovers[playlistId]
                                    ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                                val heroCover = customCover
                                    ?: firstValidTrackArtwork(displayedTracks, coverOverrides, orgState)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AeArtwork(
                                        painter = rememberLocalArtworkPainter(context, heroCover, targetPx = 480),
                                        contentDescription = null,
                                        fallbackKey = displayTitle,
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier.size(108.dp),
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = displayTitle,
                                            style = MaterialTheme.typography.headlineSmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (isOfflineLibrary) {
                                                localized(
                                                    "$offlineLocalCount local · $offlineCachedCount cached",
                                                    "本地 $offlineLocalCount 首 · 已缓存 $offlineCachedCount 首",
                                                )
                                            } else {
                                                localized("${displayedTracks.size} tracks", "${displayedTracks.size} 首曲目")
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (isOfflineLibrary) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                                    ) {
                                        AeFilterChip(
                                            selected = offlineFilter == OfflineFilterMode.All,
                                            label = localized("All (${tracks.size})", "全部离线 (${tracks.size})"),
                                            onClick = { offlineFilter = OfflineFilterMode.All },
                                        )
                                        AeFilterChip(
                                            selected = offlineFilter == OfflineFilterMode.LocalOnly,
                                            label = localized("Local ($offlineLocalCount)", "本地文件 ($offlineLocalCount)"),
                                            onClick = { offlineFilter = OfflineFilterMode.LocalOnly },
                                        )
                                        AeFilterChip(
                                            selected = offlineFilter == OfflineFilterMode.CachedOnly,
                                            label = localized("Cached ($offlineCachedCount)", "已缓存 ($offlineCachedCount)"),
                                            onClick = { offlineFilter = OfflineFilterMode.CachedOnly },
                                        )
                                    }
                                }
                                if (trackOrganizationStore != null) {
                                    PlaylistSortBar(
                                        selectedMode = sortMode,
                                        onSelectMode = { mode -> trackOrganizationStore.setPlaylistSortMode(playlistId, mode) },
                                    )
                                }
                                if (displayedTracks.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                    ) {
                                        Button(
                                            onClick = { onPlayTracksWithTitle(displayedTracks, 0, displayTitle) },
                                            modifier = Modifier.weight(1f),
                                            shape = CircleShape,
                                        ) {
                                            Icon(AeIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(localized("Play all", "播放全部"))
                                        }
                                        OutlinedButton(
                                            onClick = { onPlayTracksWithTitle(displayedTracks.shuffled(), 0, displayTitle) },
                                            shape = CircleShape,
                                        ) {
                                            Icon(AeIcons.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(localized("Shuffle", "随机"))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (showLocalStatusBanner) {
                        item(key = "local-playlist-banner") {
                            when (localLibraryState) {
                                LibraryUiState.PermissionRequired -> AeStatePane(
                                    state = AeStatePaneState.Empty(
                                        localized("Allow access to device music", "允许读取本机音乐"),
                                        localized(
                                            "Grant audio permission to include songs stored on this device.",
                                            "授权后即可扫描设备中的音频文件并与已缓存歌曲统一浏览。",
                                        ),
                                    ),
                                    actionLabel = localized("Allow access", "允许读取"),
                                    onAction = onRequestPermission,
                                )
                                LibraryUiState.Loading -> Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(AeSpacing.md),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(AeSpacing.sm))
                                    Text(localized("Scanning device audio…", "正在扫描本机音频…"))
                                }
                                is LibraryUiState.Error -> AeStatePane(
                                    state = AeStatePaneState.Error(
                                        localized("Could not scan local audio", "本机音频扫描失败"),
                                        localLibraryState.message,
                                    ),
                                    actionLabel = localized("Retry", "重试"),
                                    onAction = onRetryLocal,
                                )
                                LibraryUiState.Empty -> AeStatePane(
                                    state = AeStatePaneState.Empty(
                                        localized("No local audio found", "设备中还没有本机音频"),
                                        localized("Add files to Music folder and rescan.", "把音频放入 Music 目录后重新扫描即可发现。"),
                                    ),
                                    actionLabel = localized("Rescan", "重新扫描"),
                                    onAction = onRetryLocal,
                                )
                                is LibraryUiState.Content -> Unit
                            }
                        }
                    }
                    if (displayedTracks.isEmpty() && !showLocalStatusBanner) {
                        item(key = "local-playlist-empty") {
                            AeStatePane(
                                AeStatePaneState.Empty(
                                    localized("Empty playlist", "空歌单"),
                                    if (isOfflineLibrary) {
                                        localized(
                                            "Scan local music or cache online tracks while playing.",
                                            "可扫描本地音频，或在听歌时缓存喜欢的在线歌曲。",
                                        )
                                    } else {
                                        localized("Long-press a heart to add songs.", "长按红心或长按歌曲即可添加曲目。")
                                    },
                                ),
                            )
                        }
                    }
                    itemsIndexed(
                        items = displayedTracks,
                        key = { _, track -> "playlist:${track.sourceId.value}:${track.id.value}" },
                    ) { index, track ->
                        val haptics = LocalAeHaptics.current
                        val contextActions = LocalTrackContextActions.current
                        val isCurrent = currentTrack?.key() == track.key()
                        val artist = track.artistLabel(localized("Unknown artist", "未知艺人"))
                        val meta = if (isOfflineLibrary) {
                            "$artist · ${sourceDisplayName(track.sourceId.value)} · ${formatDuration(track.duration.milliseconds)}"
                        } else {
                            artist
                        }
                        AeTrackRow(
                            title = track.effectiveTitle(orgState),
                            metadata = meta,
                            onClick = { onPlayTracksWithTitle(displayedTracks, index, displayTitle) },
                            onLongClick = contextActions?.let { actions ->
                                {
                                    haptics.perform(AeHapticEvent.HeavyImpact)
                                    actions.onLongPressTrack(track)
                                }
                            },
                            artwork = rememberTrackArtworkPainter(context, track),
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            isBuffering = isCurrent && isBuffering,
                            leadingBadge = "%02d".format(index + 1),
                            trailingContent = if (canRemoveTracks) {
                                {
                                    IconButton(onClick = { onRemoveTrack(track) }) {
                                        Icon(AeIcons.Delete, localized("Remove from playlist", "从歌单移除"))
                                    }
                                }
                            } else null,
                        )
                    }
                }
                if (hasFastScroller) {
                    AeAlphabetFastScroller(
                        sections = sections,
                        expanded = listState.isScrollInProgress,
                        onSection = { section ->
                            sectionIndexes[section]?.let { index ->
                                scope.launch { listState.scrollToItem(index) }
                            }
                        },
                        modifier = Modifier
                            .matchParentSize()
                            .padding(top = AeSpacing.sm, bottom = bottomPadding + 16.dp),
                    )
                }
            }
        }
        LocateCurrentFloatingPill(
            visible = targetListIndex != null && !isLocatedVisible,
            onClick = onLocateCurrent,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = AeSpacing.md, bottom = bottomPadding + AeSpacing.md),
        )
    }
}

@Composable
private fun CompactLocalDetailTitle(
    visible: Boolean,
    title: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatDuration(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun pagePadding(padding: PaddingValues) = PaddingValues(
    start = AeSpacing.md,
    top = AeSpacing.sm,
    end = AeSpacing.md,
    bottom = padding.calculateBottomPadding() + AeSpacing.xl,
)
