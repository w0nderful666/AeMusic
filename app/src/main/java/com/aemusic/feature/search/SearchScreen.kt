package com.aemusic.feature.search

import com.aemusic.design.component.horizontalScrollBoundary
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.data.sortByFrequentVisits
import com.aemusic.core.database.key
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeFilterChip
import com.aemusic.design.component.AeSectionHeader
import com.aemusic.design.component.AeStatePane
import com.aemusic.design.component.AeStatePaneState
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.feature.common.LocalTrackContextActions
import com.aemusic.feature.common.PlaylistEditorHost
import com.aemusic.feature.common.PlaylistEditorTarget
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.home.HomeDiscoveryUiState
import com.aemusic.feature.library.LibraryUiState
import com.aemusic.feature.playlist.onlinePlaylistOrgId
import com.aemusic.feature.settings.localized
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.searchRelevance
import com.aemusic.provider.suggestedSearchQueries

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    padding: PaddingValues,
    state: LibraryUiState,
    query: String,
    onQuery: (String) -> Unit,
    submittedQuery: String,
    onSearch: () -> Unit,
    history: List<String>,
    onHistory: (String) -> Unit,
    sourceOptions: List<SearchSourceOption>,
    selectedSources: Set<String>,
    onToggleSource: (String) -> Unit,
    remoteResults: List<Track>,
    remoteLoading: Boolean,
    remoteError: Boolean,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    currentTrack: Track?,
    onTrack: (List<Track>, Int) -> Unit,
    isPlaying: Boolean = false,
    isBuffering: Boolean = false,
    failedSources: List<String> = emptyList(),
    sourceFailureSummary: String = "",
    onRetryRemote: () -> Unit = onSearch,
    onClearSearch: () -> Unit = { onQuery("") },
    immersiveTitles: Boolean = true,
    discoveryState: HomeDiscoveryUiState = HomeDiscoveryUiState(),
    onCategorySelect: (String) -> Unit = {},
    onOpenPlaylist: (String) -> Unit = {},
    onPlayDaily: (List<Track>) -> Unit = {},
    onPlayFm: () -> Unit = {},
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    onCancelSearch: () -> Unit = {},
    trackOrganizationStore: TrackOrganizationStore? = null,
    trackedPlaylistIds: Set<String> = emptySet(),
    onToggleTrackPlaylist: ((playlistId: String, title: String, coverUrl: String?, trackCount: Int, creator: String?) -> Unit)? = null,
    onCopyPlaylistToLocal: (suspend (title: String, playlistId: String) -> Result<Int>)? = null,
    onLoadPlaylistTracksForCover: (suspend (playlistId: String) -> List<Track>)? = null,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val canvasPalette = LocalAeCanvasPalette.current
    val orgState = LocalTrackOrganization.current
    var toplistsExpanded by rememberSaveable { mutableStateOf(false) }
    var squareExpanded by rememberSaveable { mutableStateOf(false) }
    var editorTarget by remember { mutableStateOf<PlaylistEditorTarget?>(null) }
    var editorMeta by remember { mutableStateOf<Triple<String, String?, Int>?>(null) }

    val orderedToplists = remember(discoveryState.toplists, orgState.playlistVisits) {
        sortByFrequentVisits(discoveryState.toplists, { onlinePlaylistOrgId("netease", it.id) }, orgState.playlistVisits)
    }
    val orderedPlaylists = remember(discoveryState.playlists, orgState.playlistVisits) {
        sortByFrequentVisits(discoveryState.playlists, { onlinePlaylistOrgId("netease", it.id) }, orgState.playlistVisits)
    }
    val results = remember(state, submittedQuery, selectedSources, remoteResults) {
        searchResultTracks(state, remoteResults, submittedQuery, selectedSources)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = pagePadding(padding),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
            ) {
        item(key = "search-header") {
            Text(
                text = localized("Search", "发现与搜索"),
                style = if (immersiveTitles) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
            )
        }

        item(key = "search-field") {
            AeSurface(
                role = AeSurfaceRole.Raised,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextField(
                    value = query,
                    onValueChange = onQuery,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(AeIcons.Search, contentDescription = null) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (query.isNotEmpty() || submittedQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    focusManager.clearFocus()
                                    onClearSearch()
                                }) {
                                    Icon(AeIcons.Close, contentDescription = localized("Clear", "清空"))
                                }
                            }
                            IconButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    onSearch()
                                },
                                enabled = query.isNotBlank(),
                            ) {
                                Icon(AeIcons.ChevronRight, contentDescription = localized("Search", "开始搜索"))
                            }
                        }
                    },
                    placeholder = {
                        Text(localized("Search songs, artists and albums", "搜索歌曲、艺人与专辑"))
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            onSearch()
                        },
                    ),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                )
            }
        }

        if (sourceOptions.isNotEmpty()) {
            item(key = "search-sources") {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScrollBoundary()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                    ) {
                        AeFilterChip(
                            selected = sourceOptions.all { it.id in selectedSources },
                            label = localized("All sources", "全部来源"),
                            onClick = { onToggleSource("all") },
                        )
                        sourceOptions.forEach { source ->
                            AeFilterChip(
                                selected = source.id in selectedSources,
                                label = localized(source.englishName, source.chineseName),
                                onClick = { onToggleSource(source.id) },
                            )
                        }
                    }
                    if (selectedSources == setOf("local")) {
                        Text(
                            text = localized(
                                "Searching your local library only. Select an online source to explore more.",
                                "当前仅搜索本地曲库，选择在线来源可查找更多歌曲。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = canvasPalette.contentVariant,
                        )
                    }
                }
            }
        }

        if (query.isNotBlank()) {
            item(key = "search-query-help") {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                    if (submittedQuery.isNotBlank() && normalizeSearchQuery(query) != submittedQuery) {
                        Text(
                            localized("Keywords changed. Search again to update results.", "关键词已修改，点击搜索后更新结果。"),
                            style = MaterialTheme.typography.bodySmall,
                            color = canvasPalette.contentVariant,
                        )
                    }
                    val suggestions = suggestedSearchQueries(query)
                    if (suggestions.isNotEmpty()) {
                        Text(
                            localized("Try another keyword combination", "也可尝试这些关键词组合"),
                            style = MaterialTheme.typography.labelMedium,
                            color = canvasPalette.contentVariant,
                        )
                        LazyRow(
                            modifier = Modifier.horizontalScrollBoundary(),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                        ) {
                            items(suggestions, key = { it }) { suggestion ->
                                AeFilterChip(
                                    selected = false,
                                    label = suggestion,
                                    onClick = { focusManager.clearFocus(); onHistory(suggestion) },
                                )
                            }
                        }
                    } else if (submittedQuery.isBlank()) {
                        Text(
                            localized("Use a song title, an artist, or both. Version words such as Live are kept.", "可输入曲名、歌手或两者组合；Live、现场等版本关键词会保留。"),
                            style = MaterialTheme.typography.bodySmall,
                            color = canvasPalette.contentVariant,
                        )
                    }
                }
            }
        }

        if (submittedQuery.isBlank() && history.isNotEmpty()) {
            item(key = "search-history") {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                    Text(
                        text = localized("Recent searches", "最近搜索"),
                        style = MaterialTheme.typography.labelLarge,
                        color = canvasPalette.contentVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScrollBoundary()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                    ) {
                        history.forEach { term ->
                            AeFilterChip(
                                selected = false,
                                label = term,
                                onClick = { onHistory(term) },
                            )
                        }
                    }
                }
            }
        }

        if ("local" in selectedSources && submittedQuery.isNotBlank()) {
            when (state) {
                LibraryUiState.Loading -> item(key = "local-loading") {
                    AeStatePane(AeStatePaneState.Loading(localized("Loading local music", "正在加载本地音乐")))
                }
                LibraryUiState.PermissionRequired -> item(key = "local-permission") {
                    AeSurface(
                        role = AeSurfaceRole.Raised,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = localized(
                                "Local music permission not granted. Open Library to enable local search.",
                                "未授予本机音乐权限，可前往曲库开启本地搜索。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(AeSpacing.md),
                        )
                    }
                }
                is LibraryUiState.Error -> item(key = "local-error") {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = localized("Local search unavailable: ${state.message}", "本地搜索暂不可用：${state.message}"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(AeSpacing.md),
                        )
                    }
                }
                LibraryUiState.Empty, is LibraryUiState.Content -> Unit
            }
        }

        when {
            submittedQuery.isBlank() -> {
                if (discoveryState.dailyRecommendations.isNotEmpty()) {
                    item(key = "discovery-daily") {
                        DailyRecommendationCard(
                            tracks = discoveryState.dailyRecommendations,
                            onPlayAll = { onPlayDaily(discoveryState.dailyRecommendations) },
                        )
                    }
                }

                item(key = "discovery-fm") {
                    PersonalFmCard(
                        onPlayFm = onPlayFm,
                        isLoading = discoveryState.isFmLoading,
                    )
                }

                if (orderedToplists.isNotEmpty()) {
                    item(key = "discovery-toplists") {
                        Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                            AeSectionHeader(
                                title = localized("Toplists", "排行榜"),
                                actionLabel = if (orderedToplists.size > 3) {
                                    if (toplistsExpanded) localized("Collapse", "收起")
                                    else localized("Expand (${orderedToplists.size})", "展开全部 (${orderedToplists.size})")
                                } else null,
                                onAction = { toplistsExpanded = !toplistsExpanded },
                            )
                            val openToplistEditor: (com.aemusic.provider.netease.OnlineToplist) -> Unit = { toplist ->
                                val orgId = onlinePlaylistOrgId("netease", toplist.id)
                                editorMeta = Triple(
                                    toplist.id,
                                    toplist.coverUrl,
                                    0,
                                )
                                editorTarget = PlaylistEditorTarget(
                                    playlistId = orgId,
                                    fallbackTitle = toplist.name,
                                    subtitle = toplist.updateFrequency.ifBlank { formatPlayCount(toplist.playCount) },
                                    defaultCover = toplist.coverUrl.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                                        ?: ArtworkRef.Missing,
                                    isTrackedInLibrary = toplist.id in trackedPlaylistIds,
                                    canToggleTrackInLibrary = onToggleTrackPlaylist != null,
                                    canCopyToLocalPlaylist = onCopyPlaylistToLocal != null,
                                )
                            }
                            if (!toplistsExpanded) {
                                LazyRow(
                                    modifier = Modifier.horizontalScrollBoundary(),
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                                    contentPadding = PaddingValues(horizontal = 2.dp),
                                ) {
                                    items(orderedToplists, key = { it.id }) { toplist ->
                                        val orgId = onlinePlaylistOrgId("netease", toplist.id)
                                        val customCover = orgState.playlistCovers[orgId]?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                                        ToplistCard(
                                            toplist = toplist,
                                            modifier = Modifier.width(136.dp),
                                            customTitle = orgState.playlistAliases[orgId],
                                            customCover = customCover,
                                            onClick = { onOpenPlaylist(toplist.id) },
                                            onLongClick = { openToplistEditor(toplist) },
                                        )
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.md)) {
                                    orderedToplists.chunked(3).forEach { row ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                        ) {
                                            row.forEach { toplist ->
                                                val orgId = onlinePlaylistOrgId("netease", toplist.id)
                                                val customCover = orgState.playlistCovers[orgId]?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                                                ToplistCard(
                                                    toplist = toplist,
                                                    modifier = Modifier.weight(1f),
                                                    customTitle = orgState.playlistAliases[orgId],
                                                    customCover = customCover,
                                                    onClick = { onOpenPlaylist(toplist.id) },
                                                    onLongClick = { openToplistEditor(toplist) },
                                                )
                                            }
                                            repeat(3 - row.size) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (discoveryState.categories.isNotEmpty() || orderedPlaylists.isNotEmpty()) {
                    item(key = "discovery-square") {
                        Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                            AeSectionHeader(
                                title = localized("Playlist Square", "歌单广场"),
                                actionLabel = if (orderedPlaylists.size > 3) {
                                    if (squareExpanded) localized("Collapse", "收起")
                                    else localized("Expand (${orderedPlaylists.size})", "展开全部 (${orderedPlaylists.size})")
                                } else null,
                                onAction = { squareExpanded = !squareExpanded },
                            )
                            if (discoveryState.categories.isNotEmpty()) {
                                LazyRow(
                                    modifier = Modifier.horizontalScrollBoundary(),
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                                    contentPadding = PaddingValues(horizontal = 2.dp),
                                ) {
                                    items(discoveryState.categories) { cat ->
                                        val selected = cat == discoveryState.selectedCategory
                                        AeFilterChip(
                                            selected = selected,
                                            label = cat,
                                            onClick = { onCategorySelect(cat) },
                                        )
                                    }
                                }
                            }

                            if (discoveryState.isPlaylistsLoading && orderedPlaylists.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                }
                            } else if (orderedPlaylists.isNotEmpty()) {
                                val openSquareEditor: (com.aemusic.provider.netease.OnlinePlaylist) -> Unit = { playlist ->
                                    val orgId = onlinePlaylistOrgId("netease", playlist.id)
                                    editorMeta = Triple(
                                        playlist.id,
                                        playlist.coverUrl,
                                        playlist.trackCount,
                                    )
                                    editorTarget = PlaylistEditorTarget(
                                        playlistId = orgId,
                                        fallbackTitle = playlist.name,
                                        subtitle = formatPlayCount(playlist.playCount),
                                        defaultCover = playlist.coverUrl.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                                            ?: ArtworkRef.Missing,
                                        isTrackedInLibrary = playlist.id in trackedPlaylistIds,
                                        canToggleTrackInLibrary = onToggleTrackPlaylist != null,
                                        canCopyToLocalPlaylist = onCopyPlaylistToLocal != null,
                                    )
                                }
                                if (!squareExpanded) {
                                    LazyRow(
                                        modifier = Modifier.horizontalScrollBoundary(),
                                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                                        contentPadding = PaddingValues(horizontal = 2.dp),
                                    ) {
                                        items(orderedPlaylists, key = { it.id }) { playlist ->
                                            val orgId = onlinePlaylistOrgId("netease", playlist.id)
                                            val customCover = orgState.playlistCovers[orgId]?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                                            PlaylistCard(
                                                playlist = playlist,
                                                modifier = Modifier.width(136.dp),
                                                customTitle = orgState.playlistAliases[orgId],
                                                customCover = customCover,
                                                onClick = { onOpenPlaylist(playlist.id) },
                                                onLongClick = { openSquareEditor(playlist) },
                                            )
                                        }
                                    }
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.md)) {
                                        orderedPlaylists.chunked(3).forEach { row ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                            ) {
                                                row.forEach { playlist ->
                                                    val orgId = onlinePlaylistOrgId("netease", playlist.id)
                                                    val customCover = orgState.playlistCovers[orgId]?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                                                    PlaylistCard(
                                                        playlist = playlist,
                                                        modifier = Modifier.weight(1f),
                                                        customTitle = orgState.playlistAliases[orgId],
                                                        customCover = customCover,
                                                        onClick = { onOpenPlaylist(playlist.id) },
                                                        onLongClick = { openSquareEditor(playlist) },
                                                    )
                                                }
                                                repeat(3 - row.size) {
                                                    Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            results.isEmpty() && !remoteLoading && !remoteError && ("local" !in selectedSources || state == LibraryUiState.Empty || state is LibraryUiState.Content) -> {
                item(key = "search-empty") {
                    AeStatePane(
                        AeStatePaneState.Empty(
                            localized("No results for “$submittedQuery”", "未找到与“$submittedQuery”相关的歌曲"),
                            if (selectedSources == setOf("local")) {
                                localized("No local matches. Select All sources above to search online.", "本地曲库未找到匹配歌曲，请选择上方“全部来源”搜索在线歌曲。")
                            } else localized("Try another title, artist, album or source.", "请尝试其他歌曲、艺人、专辑或切换音源。"),
                        ),
                    )
                }
            }
            else -> {
                items(results, key = { "${it.sourceId.value}:${it.id.value}" }) { track ->
                    val haptics = LocalAeHaptics.current
                    val orgState = LocalTrackOrganization.current
                    val contextActions = LocalTrackContextActions.current
                    val sourceLabel = sourceOptions.firstOrNull { it.id == track.sourceId.value }?.let {
                        localized(it.englishName, it.chineseName)
                    }
                    val isCurrent = currentTrack?.key() == track.key()
                    AeTrackRow(
                        title = track.effectiveTitle(orgState),
                        metadata = listOfNotNull(
                            track.artistLabel(localized("Unknown artist", "未知艺人")),
                            sourceLabel,
                        ).joinToString(" · "),
                        onClick = {
                            val idx = results.indexOf(track)
                            if (idx >= 0) onTrack(results, idx)
                        },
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
                    )
                }
            }
        }

        if (remoteLoading) {
            item(key = "search-loading") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = AeSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = if (results.isEmpty()) {
                            localized("Searching online sources…", "正在搜索在线音源…")
                        } else {
                            localized("Loading more online results…", "正在补充更多在线结果…")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onCancelSearch) {
                        Text(localized("Cancel", "取消"))
                    }
                }
            }
        }

        if (remoteError && submittedQuery.isNotBlank()) {
            item(key = "search-error") {
                val errorText = if (sourceFailureSummary.isNotBlank()) {
                    sourceFailureSummary
                } else if (failedSources.isNotEmpty()) {
                    val joined = failedSources.joinToString(" / ")
                    localized(
                        "Some sources are temporarily unavailable ($joined).",
                        "部分音源暂不可用（$joined）。",
                    )
                } else {
                    localized(
                        "Some sources are temporarily unavailable.",
                        "部分音源暂不可用。",
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRetryRemote, enabled = !remoteLoading) {
                            Text(localized("Retry", "重试"))
                        }
                    }
                }
            }
        }

        if (canLoadMore && !remoteLoading && results.isNotEmpty()) {
            item(key = "search-load-more") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(
                        onClick = onLoadMore,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text(
                            text = localized("Show more results", "加载更多结果"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        }
        }

        val currentEditorTarget = editorTarget
        val currentEditorMeta = editorMeta
        if (currentEditorTarget != null && currentEditorMeta != null) {
            PlaylistEditorHost(
                target = currentEditorTarget,
                trackOrganizationStore = trackOrganizationStore,
                onDismiss = {
                    editorTarget = null
                    editorMeta = null
                },
                onToggleTrackInLibrary = onToggleTrackPlaylist?.let { toggle ->
                    {
                        toggle(
                            currentEditorMeta.first,
                            orgState.playlistDisplayTitle(currentEditorTarget.playlistId, currentEditorTarget.fallbackTitle),
                            currentEditorMeta.second,
                            currentEditorMeta.third,
                            null,
                        )
                        editorTarget = currentEditorTarget.copy(
                            isTrackedInLibrary = !currentEditorTarget.isTrackedInLibrary,
                        )
                    }
                },
                onCopyToLocalPlaylist = onCopyPlaylistToLocal?.let { copyFn ->
                    {
                        copyFn(
                            orgState.playlistDisplayTitle(currentEditorTarget.playlistId, currentEditorTarget.fallbackTitle),
                            currentEditorMeta.first,
                        )
                    }
                },
                onLoadTracksForCover = onLoadPlaylistTracksForCover?.let { loader ->
                    { loader(currentEditorMeta.first) }
                },
            )
        }
    }
}

internal fun searchResultTracks(
    localState: LibraryUiState,
    remoteTracks: List<Track>,
    query: String,
    selectedSources: Set<String>,
): List<Track> {
    if (query.isBlank()) return emptyList()
    val localTracks = if ("local" in selectedSources) (localState as? LibraryUiState.Content)?.tracks.orEmpty() else emptyList()
    val localResults = localTracks.filter { searchRelevance(it, query) > 0 }
        .sortedByDescending { searchRelevance(it, query) }
    val onlineResults = remoteTracks.filter { it.sourceId.value in selectedSources }
        .sortedByDescending { searchRelevance(it, query) }
    return (localResults + onlineResults).distinctBy(Track::key)
}

private fun pagePadding(padding: PaddingValues) = PaddingValues(
    start = AeSpacing.md,
    top = AeSpacing.sm,
    end = AeSpacing.md,
    bottom = padding.calculateBottomPadding() + AeSpacing.xl,
)
