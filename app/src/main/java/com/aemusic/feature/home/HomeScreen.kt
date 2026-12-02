package com.aemusic.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.LocalCoverOverrides
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.data.firstValidTrackArtwork
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeSectionHeader
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.LocalTrackContextActions
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.rememberLocalArtworkPainter
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.library.FAVORITES_PLAYLIST_ID
import com.aemusic.feature.library.OFFLINE_LIBRARY_PLAYLIST_ID
import com.aemusic.feature.playlist.onlinePlaylistOrgId
import com.aemusic.feature.settings.localized

internal const val MAX_HOME_SHORTCUTS = 9
private const val HOME_PREVIEW_TRACK_LIMIT = 5

data class HomeShortcutItem(
    val key: String,
    val title: String,
    val subtitle: String = "",
    val artwork: ArtworkRef = ArtworkRef.Missing,
    val icon: ImageVector? = null,
    val onClick: () -> Unit,
)

data class HomeShortcutCandidate(
    val key: String,
    val title: String,
    val subtitle: String = "",
)

/**
 * Resolves the active Home shortcut keys.
 * First launch (savedKeys == null) defaults to the first 6 available items;
 * explicit user selections (including empty list) are respected up to MAX_HOME_SHORTCUTS (9).
 */
internal fun resolveHomeShortcuts(
    savedKeys: List<String>?,
    availableKeys: List<String>,
): List<String> {
    if (savedKeys == null) return availableKeys.take(6)
    val availableSet = availableKeys.toSet()
    return savedKeys.distinct().filter { it in availableSet }.take(MAX_HOME_SHORTCUTS)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    padding: PaddingValues,
    track: Track?,
    isPlaying: Boolean,
    favorites: List<Track>,
    recent: List<Track>,
    mostPlayed: List<Track> = emptyList(),
    playCounts: Map<TrackKey, Long> = emptyMap(),
    trackedPlaylists: List<TrackedPlaylist> = emptyList(),
    localTracks: List<Track>,
    onTrack: (List<Track>, Int) -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    immersiveTitles: Boolean,
    isBuffering: Boolean = false,
    onOpenPlayer: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    onAddTrackedPlaylist: () -> Unit = {},
    onOpenTrackedPlaylist: (TrackedPlaylist) -> Unit = {},
    savedShortcutKeys: List<String>? = null,
    onSaveShortcuts: (List<String>) -> Unit = {},
    dailyRecommendations: List<Track> = emptyList(),
    onPlayDaily: () -> Unit = {},
    onPlayFm: () -> Unit = {},
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    localPlaylists: List<LocalPlaylist> = emptyList(),
    offlineTrackCount: Int = localTracks.size,
    offlinePreviewTracks: List<Track> = localTracks,
    knownTracksByKey: Map<TrackKey, Track> = emptyMap(),
    onOpenLibraryPlaylist: (String) -> Unit = { onOpenLibrary() },
    onPlayTrackWithTitle: ((List<Track>, Int, String) -> Unit)? = null,
) {
    var showManageShortcutsDialog by remember { mutableStateOf(false) }
    val orgState = LocalTrackOrganization.current
    val coverOverrides = LocalCoverOverrides.current

    val playSectionTracks: (List<Track>, Int, String) -> Unit = { list, index, title ->
        if (list.isNotEmpty()) {
            onPlayTrackWithTitle?.invoke(list, index, title) ?: onTrack(list, index)
        }
    }

    val mergedKnownByKey = remember(knownTracksByKey, favorites, recent, localTracks, mostPlayed) {
        if (knownTracksByKey.isNotEmpty()) knownTracksByKey
        else (localTracks + favorites + recent + mostPlayed).associateBy(Track::key)
    }

    val likedSongsText = localized("Liked songs", "收藏歌曲")
    val offlineLibraryText = localized("Local & Cached", "本地与已缓存")
    val daily30Text = localized("Daily 30", "今日推荐")
    val dailyRecText = localized("Daily recommendations", "每日推荐")
    val personalFmText = localized("Personal FM", "私人 FM")
    val personalRadarText = localized("Personal radar", "私人漫游")
    val personalizedText = localized("Personalized", "每日专属")
    val radarText = localized("Radar", "随心漫游")
    val neteaseName = localized("NetEase", "网易云")
    val bilibiliName = localized("Bilibili", "哔哩哔哩")
    val songsUnit = localized("songs", "首")
    val favoritesCountText = localized("${favorites.size} songs", "${favorites.size} 首")
    val offlineCountText = localized("${offlineTrackCount} songs", "${offlineTrackCount} 首")
    val dailyCountText = localized("${dailyRecommendations.size} songs", "${dailyRecommendations.size} 首")

    val allCandidates = remember(
        favorites.size,
        dailyRecommendations.size,
        offlineTrackCount,
        trackedPlaylists,
        localPlaylists,
        orgState.playlistAliases,
        likedSongsText,
        offlineLibraryText,
        daily30Text,
        dailyRecText,
        personalFmText,
        personalRadarText,
        favoritesCountText,
        offlineCountText,
        neteaseName,
        bilibiliName,
        songsUnit,
    ) {
        buildList {
            add(
                HomeShortcutCandidate(
                    key = FAVORITES_PLAYLIST_ID,
                    title = orgState.playlistDisplayTitle(FAVORITES_PLAYLIST_ID, likedSongsText),
                    subtitle = favoritesCountText,
                ),
            )
            add(HomeShortcutCandidate("system:daily", daily30Text, dailyRecText))
            add(HomeShortcutCandidate("system:fm", personalFmText, personalRadarText))
            add(
                HomeShortcutCandidate(
                    key = OFFLINE_LIBRARY_PLAYLIST_ID,
                    title = orgState.playlistDisplayTitle(OFFLINE_LIBRARY_PLAYLIST_ID, offlineLibraryText),
                    subtitle = offlineCountText,
                ),
            )
            trackedPlaylists.forEach { p ->
                val platform = if (p.source == "netease") neteaseName else bilibiliName
                val orgId = onlinePlaylistOrgId(p.source, p.id)
                add(
                    HomeShortcutCandidate(
                        key = trackedHomeShortcutKey(p),
                        title = orgState.playlistDisplayTitle(orgId, p.title),
                        subtitle = "$platform · ${p.trackCount}",
                    ),
                )
            }
            localPlaylists.forEach { p ->
                add(
                    HomeShortcutCandidate(
                        key = "local:${p.id}",
                        title = orgState.playlistDisplayTitle(p.id, p.name),
                        subtitle = "${p.trackKeys.size} $songsUnit",
                    ),
                )
            }
        }
    }

    val migratedShortcutKeys = remember(savedShortcutKeys, trackedPlaylists) {
        migrateTrackedShortcutKeys(savedShortcutKeys, trackedPlaylists)
    }
    LaunchedEffect(migratedShortcutKeys, savedShortcutKeys) {
        if (migratedShortcutKeys != null && migratedShortcutKeys != savedShortcutKeys) onSaveShortcuts(migratedShortcutKeys)
    }
    val activeKeys = remember(migratedShortcutKeys, allCandidates) {
        resolveHomeShortcuts(migratedShortcutKeys, allCandidates.map { it.key })
    }

    val activeShortcuts = remember(
        activeKeys,
        favorites,
        offlinePreviewTracks,
        offlineTrackCount,
        dailyRecommendations,
        trackedPlaylists,
        localPlaylists,
        mergedKnownByKey,
        orgState,
        coverOverrides,
        likedSongsText,
        offlineLibraryText,
        daily30Text,
        personalizedText,
        personalFmText,
        radarText,
        favoritesCountText,
        offlineCountText,
        dailyCountText,
        neteaseName,
        bilibiliName,
        songsUnit,
    ) {
        activeKeys.mapNotNull { key ->
            when {
                key == FAVORITES_PLAYLIST_ID -> {
                    val customCover = orgState.playlistCovers[FAVORITES_PLAYLIST_ID]
                        ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                    val title = orgState.playlistDisplayTitle(FAVORITES_PLAYLIST_ID, likedSongsText)
                    HomeShortcutItem(
                        key = key,
                        title = title,
                        subtitle = favoritesCountText,
                        artwork = customCover ?: firstValidTrackArtwork(favorites, coverOverrides, orgState),
                        icon = AeIcons.Favorite,
                        onClick = {
                            if (favorites.isNotEmpty()) playSectionTracks(favorites, 0, title)
                            else onOpenLibraryPlaylist(FAVORITES_PLAYLIST_ID)
                        },
                    )
                }
                key == "system:daily" -> HomeShortcutItem(
                    key = key,
                    title = daily30Text,
                    subtitle = if (dailyRecommendations.isNotEmpty()) dailyCountText else personalizedText,
                    artwork = dailyRecommendations.firstOrNull()?.artwork ?: ArtworkRef.Missing,
                    icon = AeIcons.Music,
                    onClick = onPlayDaily,
                )
                key == "system:fm" -> HomeShortcutItem(
                    key = key,
                    title = personalFmText,
                    subtitle = radarText,
                    artwork = ArtworkRef.Missing,
                    icon = AeIcons.Radio,
                    onClick = onPlayFm,
                )
                key == OFFLINE_LIBRARY_PLAYLIST_ID -> {
                    val customCover = orgState.playlistCovers[OFFLINE_LIBRARY_PLAYLIST_ID]
                        ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                    val title = orgState.playlistDisplayTitle(OFFLINE_LIBRARY_PLAYLIST_ID, offlineLibraryText)
                    HomeShortcutItem(
                        key = key,
                        title = title,
                        subtitle = offlineCountText,
                        artwork = customCover ?: firstValidTrackArtwork(offlinePreviewTracks, coverOverrides, orgState),
                        icon = AeIcons.Library,
                        onClick = { onOpenLibraryPlaylist(OFFLINE_LIBRARY_PLAYLIST_ID) },
                    )
                }
                key.startsWith("local:") -> {
                    val localId = key.removePrefix("local:")
                    localPlaylists.firstOrNull { it.id == localId }?.let { playlist ->
                        val pTracks = playlist.trackKeys.mapNotNull(mergedKnownByKey::get)
                        val customCover = orgState.playlistCovers[playlist.id]
                            ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                        HomeShortcutItem(
                            key = key,
                            title = orgState.playlistDisplayTitle(playlist.id, playlist.name),
                            subtitle = "${playlist.trackKeys.size} $songsUnit",
                            artwork = customCover ?: firstValidTrackArtwork(pTracks, coverOverrides, orgState),
                            icon = AeIcons.Music,
                            onClick = { onOpenLibraryPlaylist(playlist.id) },
                        )
                    }
                }
                key.startsWith("tracked:") -> {
                    trackedPlaylists.firstOrNull { trackedHomeShortcutKey(it) == key }?.let { tracked ->
                        val platform = if (tracked.source == "netease") neteaseName else bilibiliName
                        val orgId = onlinePlaylistOrgId(tracked.source, tracked.id)
                        val customCover = orgState.playlistCovers[orgId]
                            ?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                        val defaultCover = tracked.coverUrl?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference)
                            ?: ArtworkRef.Missing
                        HomeShortcutItem(
                            key = key,
                            title = orgState.playlistDisplayTitle(orgId, tracked.title),
                            subtitle = "$platform · ${tracked.trackCount}",
                            artwork = customCover ?: defaultCover,
                            onClick = { onOpenTrackedPlaylist(tracked) },
                        )
                    }
                }
                else -> null
            }
        }
    }

    val recentTitle = localized("Recently played", "最近播放")
    val likedSectionTitle = localized("Liked songs", "收藏歌曲")
    val localSectionTitle = localized("Local library", "本地曲库")
    val mostPlayedSectionTitle = localized("Most played", "收听排行")

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = pagePadding(padding),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.lg),
            ) {
            item(key = "home-header") {
                Text(
                    text = localized("Home", "首页"),
                    style = if (immersiveTitles) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                )
            }

            item(key = "home-sleeve") {
                HomeListeningSleeve(
                    track = track,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    resumeTrack = recent.firstOrNull(),
                    firstLocalTrack = localTracks.firstOrNull(),
                    onOpenPlayer = onOpenPlayer,
                    onPlayPause = onPlayPause,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onResumeRecent = { if (recent.isNotEmpty()) playSectionTracks(recent, 0, recentTitle) },
                    onOpenSearch = onOpenSearch,
                    onOpenLibrary = onOpenLibrary,
                )
            }

            if (recent.isNotEmpty()) {
                item(key = "home-recent") {
                    TrackSection(
                        title = recentTitle,
                        visibleTracks = recent.take(6),
                        playbackQueue = recent,
                        currentTrack = track,
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        onTrack = { q, idx -> playSectionTracks(q, idx, recentTitle) },
                    )
                }
            }

            item(key = "home-shortcuts") {
                HomeShortcutsSection(
                    shortcuts = activeShortcuts,
                    onManage = { showManageShortcutsDialog = true },
                )
            }

            if (mostPlayed.isNotEmpty()) {
                item(key = "home-most-played") {
                    MostPlayedSection(
                        tracks = mostPlayed,
                        currentTrack = track,
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        playCounts = playCounts,
                        onTrack = { q, idx -> playSectionTracks(q, idx, mostPlayedSectionTitle) },
                    )
                }
            }

            if (favorites.isNotEmpty()) {
                item(key = "home-favorites") {
                    TrackSection(
                        title = likedSectionTitle,
                        actionLabel = localized("All ${favorites.size}", "全部 ${favorites.size} 首"),
                        onAction = { onOpenLibraryPlaylist(FAVORITES_PLAYLIST_ID) },
                        visibleTracks = favorites.take(HOME_PREVIEW_TRACK_LIMIT),
                        playbackQueue = favorites,
                        currentTrack = track,
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        onTrack = { q, idx -> playSectionTracks(q, idx, likedSectionTitle) },
                    )
                }
            }

            if (localTracks.isNotEmpty()) {
                val totalOffline = offlineTrackCount.coerceAtLeast(localTracks.size)
                item(key = "home-local") {
                    TrackSection(
                        title = localSectionTitle,
                        actionLabel = localized("All $totalOffline", "全部 $totalOffline 首"),
                        onAction = { onOpenLibraryPlaylist(OFFLINE_LIBRARY_PLAYLIST_ID) },
                        visibleTracks = localTracks.take(HOME_PREVIEW_TRACK_LIMIT),
                        playbackQueue = localTracks,
                        currentTrack = track,
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        onTrack = { q, idx -> playSectionTracks(q, idx, localSectionTitle) },
                    )
                }
            }
        }
        }

        if (showManageShortcutsDialog) {
            ManageHomeShortcutsDialog(
                allCandidates = allCandidates,
                initiallySelectedKeys = activeKeys,
                onDismiss = { showManageShortcutsDialog = false },
                onSave = { selected ->
                    onSaveShortcuts(selected)
                    showManageShortcutsDialog = false
                },
                onAddTracked = {
                    showManageShortcutsDialog = false
                    onAddTrackedPlaylist()
                },
            )
        }
    }
}

@Composable
private fun HomeShortcutsSection(
    shortcuts: List<HomeShortcutItem>,
    onManage: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
        AeSectionHeader(
            title = localized("Quick Shortcuts", "快捷歌单"),
            actionLabel = localized("Manage", "管理"),
            onAction = onManage,
        )

        when {
            shortcuts.isEmpty() -> {
                val haptics = LocalAeHaptics.current
                AeSurface(
                    role = AeSurfaceRole.Raised,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable {
                            haptics.perform(AeHapticEvent.LightClick)
                            onManage()
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        Icon(
                            imageVector = AeIcons.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = localized("Choose quick playlists", "选择快捷歌单"),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            shortcuts.size == 1 -> {
                CompactShortcutCard(item = shortcuts.first(), modifier = Modifier.fillMaxWidth())
            }
            else -> {
                val columns = if (shortcuts.size <= 2 || shortcuts.size == 4) 2 else 3
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    shortcuts.chunked(columns).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                        ) {
                            rowItems.forEach { item ->
                                if (columns == 2) {
                                    CompactShortcutCard(item = item, modifier = Modifier.weight(1f))
                                } else {
                                    SquareShortcutTile(item = item, modifier = Modifier.weight(1f))
                                }
                            }
                            repeat(columns - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactShortcutCard(
    item: HomeShortcutItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = LocalAeHaptics.current
    AeSurface(
        role = AeSurfaceRole.Content,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.clickable {
            haptics.perform(AeHapticEvent.LightClick)
            item.onClick()
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AeSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
        ) {
            if (item.artwork != ArtworkRef.Missing) {
                AeArtwork(
                    painter = rememberLocalArtworkPainter(context, item.artwork),
                    contentDescription = null,
                    fallbackKey = item.title,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.size(48.dp),
                )
            } else {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = item.icon ?: AeIcons.Disc,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SquareShortcutTile(
    item: HomeShortcutItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = LocalAeHaptics.current
    AeSurface(
        role = AeSurfaceRole.Content,
        modifier = modifier
            .aspectRatio(1f)
            .clickable {
                haptics.perform(AeHapticEvent.LightClick)
                item.onClick()
            },
        shape = MaterialTheme.shapes.medium,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (item.artwork != ArtworkRef.Missing) {
                AeArtwork(
                    painter = rememberLocalArtworkPainter(context, item.artwork),
                    contentDescription = null,
                    fallbackKey = item.title,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.secondaryContainer,
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = item.icon ?: AeIcons.Disc,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f)),
                        ),
                    )
                    .padding(start = 8.dp, top = 22.dp, end = 8.dp, bottom = 8.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ManageHomeShortcutsDialog(
    allCandidates: List<HomeShortcutCandidate>,
    initiallySelectedKeys: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
    onAddTracked: () -> Unit,
) {
    var selectedKeys by remember { mutableStateOf(initiallySelectedKeys.take(MAX_HOME_SHORTCUTS).toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(localized("Manage Quick Shortcuts", "管理快捷歌单")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                Text(
                    localized(
                        "Select up to $MAX_HOME_SHORTCUTS playlists for Home (${selectedKeys.size}/$MAX_HOME_SHORTCUTS):",
                        "最多勾选 $MAX_HOME_SHORTCUTS 个显示在首页（已选 ${selectedKeys.size}/$MAX_HOME_SHORTCUTS）：",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(AeSpacing.xs))
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                ) {
                    items(allCandidates, key = { it.key }) { candidate ->
                        val isChecked = selectedKeys.contains(candidate.key)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isChecked) {
                                        selectedKeys = selectedKeys - candidate.key
                                    } else if (selectedKeys.size < MAX_HOME_SHORTCUTS) {
                                        selectedKeys = selectedKeys + candidate.key
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    if (checked && selectedKeys.size < MAX_HOME_SHORTCUTS) {
                                        selectedKeys = selectedKeys + candidate.key
                                    } else if (!checked) {
                                        selectedKeys = selectedKeys - candidate.key
                                    }
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    candidate.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (candidate.subtitle.isNotBlank()) {
                                    Text(
                                        candidate.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(AeSpacing.xs))
                TextButton(
                    onClick = onAddTracked,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(AeIcons.Add, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(localized("Track new link...", "追踪新链接/ID..."))
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selectedKeys.toList()) }) {
                Text(localized("Save (${selectedKeys.size}/$MAX_HOME_SHORTCUTS)", "保存 (${selectedKeys.size}/$MAX_HOME_SHORTCUTS)"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(localized("Cancel", "取消"))
            }
        },
    )
}

@Composable
private fun MostPlayedSection(
    tracks: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    playCounts: Map<TrackKey, Long>,
    onTrack: (List<Track>, Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
        AeSectionHeader(
            title = localized("Most played", "收听排行"),
        )
        val haptics = LocalAeHaptics.current
        val orgState = LocalTrackOrganization.current
        val contextActions = LocalTrackContextActions.current
        val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        tracks.take(10).forEachIndexed { index, item ->
            val count = playCounts[item.key()] ?: 0L
            val isCurrent = currentTrack?.key() == item.key()
            val rankColor = when (index) {
                0 -> if (isDark) Color(0xFFFFD166) else Color(0xFF9C6B00)
                1 -> if (isDark) Color(0xFFD8DEE9) else Color(0xFF4C566A)
                2 -> if (isDark) Color(0xFFE6A168) else Color(0xFF8C4A19)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            AeTrackRow(
                title = item.effectiveTitle(orgState),
                metadata = item.artistLabel(localized("Unknown artist", "未知艺人")),
                onClick = { onTrack(tracks, index) },
                onLongClick = contextActions?.let { actions ->
                    {
                        haptics.perform(AeHapticEvent.HeavyImpact)
                        actions.onLongPressTrack(item)
                    }
                },
                artwork = rememberTrackArtworkPainter(LocalContext.current, item),
                isCurrent = isCurrent,
                isPlaying = isCurrent && isPlaying,
                isBuffering = isCurrent && isBuffering,
                leadingBadge = "%02d".format(index + 1),
                leadingBadgeColor = rankColor,
                trailingContent = if (count > 0) {
                    {
                        Text(
                            text = localized("$count plays", "$count 次"),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(end = AeSpacing.xs),
                        )
                    }
                } else null,
            )
        }
    }
}

@Composable
private fun TrackSection(
    title: String,
    visibleTracks: List<Track>,
    playbackQueue: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    onTrack: (List<Track>, Int) -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
        val haptics = LocalAeHaptics.current
        val orgState = LocalTrackOrganization.current
        val contextActions = LocalTrackContextActions.current
        AeSectionHeader(
            title = title,
            actionLabel = actionLabel,
            onAction = onAction,
        )
        visibleTracks.forEach { item ->
            val isCurrent = currentTrack?.key() == item.key()
            AeTrackRow(
                title = item.effectiveTitle(orgState),
                metadata = item.artistLabel(localized("Unknown artist", "未知艺人")),
                onClick = {
                    val index = playbackQueue.indexOfFirst { it.id == item.id && it.sourceId == item.sourceId }
                    if (index >= 0) onTrack(playbackQueue, index)
                },
                onLongClick = contextActions?.let { actions ->
                    {
                        haptics.perform(AeHapticEvent.HeavyImpact)
                        actions.onLongPressTrack(item)
                    }
                },
                artwork = rememberTrackArtworkPainter(LocalContext.current, item),
                isCurrent = isCurrent,
                isPlaying = isCurrent && isPlaying,
                isBuffering = isCurrent && isBuffering,
            )
        }
    }
}

private fun pagePadding(padding: PaddingValues) = PaddingValues(
    start = AeSpacing.md,
    top = AeSpacing.sm,
    end = AeSpacing.md,
    bottom = padding.calculateBottomPadding() + AeSpacing.xl,
)
