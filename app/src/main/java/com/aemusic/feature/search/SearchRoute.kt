package com.aemusic.feature.search

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.aemusic.core.model.Track
import com.aemusic.design.component.PredictiveBackContainer
import com.aemusic.feature.home.HomeViewModel
import com.aemusic.feature.library.LibraryViewModel
import com.aemusic.feature.library.LocalMusicRepository
import com.aemusic.feature.playlist.PlaylistDetailScreen
import com.aemusic.feature.playlist.onlinePlaylistOrgId
import com.aemusic.provider.ProviderRegistry
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.MAX_SEARCH_RESULTS_PER_SOURCE
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.feature.settings.localized
import com.aemusic.provider.netease.NeteaseDiscoveryRepository
import kotlinx.coroutines.flow.collect

@Composable
fun SearchRoute(
    padding: PaddingValues,
    repository: LocalMusicRepository,
    providerRegistry: ProviderRegistry,
    discoveryRepository: NeteaseDiscoveryRepository,
    currentTrack: Track?,
    isPlaying: Boolean = false,
    isBuffering: Boolean = false,
    immersiveTitles: Boolean = true,
    onTrack: (List<Track>, Int) -> Unit,
    sourceRevision: Long = 0L,
    preferencesRevision: Int = 0,
    trackOrganizationStore: TrackOrganizationStore? = null,
    trackedPlaylistStore: TrackedPlaylistStore? = null,
    trackedPlaylists: List<TrackedPlaylist> = emptyList(),
    onCreateLocalPlaylistWithTracks: (suspend (String, List<Track>) -> Unit)? = null,
    onPlayTrackWithTitle: ((List<Track>, Int, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val model: LibraryViewModel = viewModel(key = "search-library", factory = LibraryViewModel.factory(repository))
    val state by model.state.collectAsStateWithLifecycle()
    val discoveryModel: HomeViewModel = viewModel(key = "search-discovery", factory = HomeViewModel.factory(discoveryRepository))
    val discoveryState by discoveryModel.discoveryState.collectAsStateWithLifecycle()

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

    val searchPreferences = remember(context) { SearchPreferences(context.applicationContext) }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var searchNonce by rememberSaveable { mutableIntStateOf(0) }
    var forceSearchNonce by rememberSaveable { mutableIntStateOf(0) }
    var handledForceNonce by remember { mutableIntStateOf(forceSearchNonce) }
    var remoteRefreshing by remember { mutableStateOf(false) }
    val searchCache = remember(sourceRevision) { RemoteSearchCache() }
    var history by remember(preferencesRevision) { mutableStateOf(searchPreferences.history) }
    var selectedSources by remember(preferencesRevision) { mutableStateOf(searchPreferences.selectedSources) }
    var remoteLimit by rememberSaveable { mutableIntStateOf(INITIAL_REMOTE_LIMIT) }
    val remoteProviders = remember(providerRegistry, selectedSources, sourceRevision) {
        providerRegistry.searchable.filter { it.descriptor.id.value in selectedSources }
    }
    var remoteState by remember(submittedQuery, remoteProviders) {
        mutableStateOf(RemoteSearchState(isLoading = submittedQuery.isNotBlank() && remoteProviders.isNotEmpty()))
    }
    val sourceOptions = remember(providerRegistry, sourceRevision) {
        listOf(SearchSourceOption("local", "Local", "本地")) + providerRegistry.searchable.map {
            SearchSourceOption(it.descriptor.id.value, it.descriptor.name, it.descriptor.name)
        }
    }
    val failureLabels = mapOf(
        SearchFailureKind.Network to localized("network unavailable", "网络暂不可用"),
        SearchFailureKind.Authentication to localized("check sign-in or configuration", "请检查登录或配置"),
        SearchFailureKind.RateLimited to localized("rate limited, try later", "源站限流，请稍后重试"),
        SearchFailureKind.Unavailable to localized("temporarily unavailable", "服务暂不可用"),
        SearchFailureKind.Parse to localized("response format changed", "响应格式异常"),
        SearchFailureKind.Partial to localized("partial results, retry remaining pages", "已保留部分结果，可重试补齐"),
    )
    val sourceFailureSummary = remoteState.failureKinds.entries.joinToString(" · ") { (id, kind) ->
        val name = sourceOptions.firstOrNull { it.id == id }?.englishName ?: id
        name + " " + failureLabels.getValue(kind)
    }
    LaunchedEffect(submittedQuery, remoteProviders, remoteLimit, searchNonce, forceSearchNonce, sourceRevision) {
        val forceRefresh = forceSearchNonce != handledForceNonce
        handledForceNonce = forceSearchNonce
        try {
            searchProviders(
                providers = remoteProviders,
                query = submittedQuery,
                limit = remoteLimit,
                previousTracks = remoteState.tracks,
                forceRefresh = forceRefresh,
                cache = searchCache,
                sourceRevision = sourceRevision,
            ).collect {
                remoteState = it
                if (!it.isLoading) remoteRefreshing = false
            }
        } finally {
            remoteRefreshing = false
        }
    }
    val isDetailVisible = discoveryState.requestedPlaylistId != null ||
        discoveryState.selectedPlaylistDetail != null ||
        discoveryState.isDetailLoading ||
        discoveryState.detailError != null

    val trackedIds = remember(trackedPlaylists) {
        trackedPlaylists.filter { it.source == "netease" }.mapTo(hashSetOf()) { it.id }
    }
    val onToggleTrackedPlaylist: ((String, String, String?, Int, String?) -> Unit)? = trackedPlaylistStore?.let { store ->
        { playlistId, title, coverUrl, trackCount, creator ->
            if (playlistId in trackedIds) {
                store.removeTracked("netease", playlistId)
            } else {
                store.addExplicit(
                    TrackedPlaylist(
                        id = playlistId,
                        source = "netease",
                        title = title,
                        coverUrl = coverUrl,
                        trackCount = trackCount,
                        creator = creator,
                    ),
                )
            }
        }
    }
    val onCopyPlaylistToLocal: (suspend (String, String) -> Result<Int>)? = onCreateLocalPlaylistWithTracks?.let { creator ->
        { title, playlistId ->
            runCatching {
                val detail = discoveryRepository.peekPlaylistDetail(playlistId)
                    ?: when (val res = discoveryRepository.fetchPlaylistDetail(playlistId)) {
                        is ProviderResult.Success -> res.value
                        is ProviderResult.Failure -> error(res.reason.detail ?: "加载歌单失败")
                    }
                if (detail.tracks.isEmpty()) error("歌单为空")
                creator(title, detail.tracks)
                detail.tracks.size
            }
        }
    }
    val onLoadTracksForCover: suspend (String) -> List<Track> = { playlistId ->
        discoveryRepository.peekPlaylistDetail(playlistId)?.tracks
            ?: (discoveryRepository.fetchPlaylistDetail(playlistId) as? ProviderResult.Success)?.value?.tracks.orEmpty()
    }

    val dailyTitle = localized("Daily Recommendations", "每日推荐")
    val fmTitle = localized("Personal FM", "私人 FM")

    Box(Modifier.fillMaxSize()) {
        SearchScreen(
            padding = padding,
            state = state,
            query = query,
            onQuery = { next ->
                query = next
                if (next.isBlank()) submittedQuery = ""
            },
            submittedQuery = submittedQuery,
            onSearch = {
                val term = normalizeSearchQuery(query)
                if (term.isNotBlank()) {
                    remoteLimit = INITIAL_REMOTE_LIMIT
                    submittedQuery = term
                    searchNonce++
                    history = searchPreferences.record(term)
                } else {
                    submittedQuery = ""
                }
            },
            onRetryRemote = {
                if (submittedQuery.isNotBlank()) forceSearchNonce++
            },
            onCancelSearch = {
                remoteRefreshing = false
                submittedQuery = ""
            },
            isRefreshing = if (submittedQuery.isBlank()) discoveryState.isRefreshing else remoteRefreshing,
            onRefresh = {
                if (submittedQuery.isBlank()) {
                    discoveryModel.refreshDiscovery()
                } else {
                    remoteRefreshing = true
                    forceSearchNonce++
                }
            },
            onClearSearch = {
                remoteRefreshing = false
                query = ""
                submittedQuery = ""
            },
            history = history,
            onHistory = { term ->
                remoteLimit = INITIAL_REMOTE_LIMIT
                query = normalizeSearchQuery(term)
                submittedQuery = normalizeSearchQuery(term)
                searchNonce++
                history = searchPreferences.record(term)
            },
            sourceOptions = sourceOptions,
            selectedSources = selectedSources,
            onToggleSource = { id ->
                remoteLimit = INITIAL_REMOTE_LIMIT
                selectedSources = if (id == "all") {
                    val available = sourceOptions.map { it.id }.toSet()
                    if (selectedSources.containsAll(available)) setOf("local") else available
                } else {
                    (if (id in selectedSources) selectedSources - id else selectedSources + id).ifEmpty { setOf("local") }
                }
                searchPreferences.selectedSources = selectedSources
            },
            remoteResults = remoteState.tracks,
            remoteLoading = remoteState.isLoading,
            remoteError = remoteState.hasError,
            failedSources = remoteState.failedSources,
            sourceFailureSummary = sourceFailureSummary,
            canLoadMore = submittedQuery.isNotBlank() && remoteLimit < MAX_SEARCH_RESULTS_PER_SOURCE &&
                remoteState.tracks.groupingBy { it.sourceId }.eachCount().values.any { it >= remoteLimit },
            onLoadMore = { remoteLimit = (remoteLimit + REMOTE_LIMIT_STEP).coerceAtMost(MAX_SEARCH_RESULTS_PER_SOURCE) },
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            immersiveTitles = immersiveTitles,
            onTrack = onTrack,
            discoveryState = discoveryState,
            onCategorySelect = discoveryModel::selectCategory,
            onOpenPlaylist = { playlistId ->
                trackOrganizationStore?.recordPlaylistVisit(onlinePlaylistOrgId("netease", playlistId))
                discoveryModel.openPlaylist(playlistId)
            },
            onPlayDaily = { dailyTracks ->
                if (dailyTracks.isNotEmpty()) {
                    onPlayTrackWithTitle?.invoke(dailyTracks, 0, dailyTitle)
                        ?: onTrack(dailyTracks, 0)
                }
            },
            onPlayFm = {
                discoveryModel.loadPersonalFm { fmTracks ->
                    if (fmTracks.isNotEmpty()) {
                        onPlayTrackWithTitle?.invoke(fmTracks, 0, fmTitle)
                            ?: onTrack(fmTracks, 0)
                    }
                }
            },
            trackOrganizationStore = trackOrganizationStore,
            trackedPlaylistIds = trackedIds,
            onToggleTrackPlaylist = onToggleTrackedPlaylist,
            onCopyPlaylistToLocal = onCopyPlaylistToLocal,
            onLoadPlaylistTracksForCover = onLoadTracksForCover,
        )

        val openedDetail = discoveryState.selectedPlaylistDetail
        val openedId = openedDetail?.id
        val isOpenedTracked = openedId != null && openedId in trackedIds
        PredictiveBackContainer(
            visible = isDetailVisible,
            onBack = discoveryModel::closePlaylistDetail,
        ) {
            PlaylistDetailScreen(
                detail = openedDetail,
                isLoading = discoveryState.isDetailLoading,
                error = discoveryState.detailError,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                bottomPadding = padding.calculateBottomPadding(),
                onBack = discoveryModel::closePlaylistDetail,
                onTrackSelected = onTrack,
                onPlayAll = { playlistTracks -> if (playlistTracks.isNotEmpty()) onTrack(playlistTracks, 0) },
                onRefresh = discoveryModel::retryPlaylistDetail,
                playlistOrgId = openedId?.let { onlinePlaylistOrgId("netease", it) },
                trackOrganizationStore = trackOrganizationStore,
                isTrackedInLibrary = isOpenedTracked,
                onToggleTrackInLibrary = if (openedDetail != null && onToggleTrackedPlaylist != null) {
                    {
                        onToggleTrackedPlaylist(
                            openedDetail.id,
                            openedDetail.name,
                            openedDetail.coverUrl,
                            openedDetail.tracks.size,
                            openedDetail.creator,
                        )
                    }
                } else null,
                onCopyToLocalPlaylist = if (openedDetail != null && onCreateLocalPlaylistWithTracks != null && openedDetail.tracks.isNotEmpty()) {
                    {
                        runCatching {
                            onCreateLocalPlaylistWithTracks(openedDetail.name, openedDetail.tracks)
                            openedDetail.tracks.size
                        }
                    }
                } else null,
                onRenamePlaylist = if (openedId != null && isOpenedTracked && trackedPlaylistStore != null) {
                    { newName -> trackedPlaylistStore.updateMetadata("netease", openedId, title = newName) }
                } else null,
                onTrackSelectedWithTitle = onPlayTrackWithTitle,
            )
        }
    }
}

data class SearchSourceOption(val id: String, val englishName: String, val chineseName: String)

private const val INITIAL_REMOTE_LIMIT = 20
private const val REMOTE_LIMIT_STEP = 20
