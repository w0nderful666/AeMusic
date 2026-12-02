package com.aemusic.feature.playlist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.LocalCoverOverrides
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.PlaylistSortMode
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.data.firstValidTrackArtwork
import com.aemusic.core.data.sortPlaylistTracks
import com.aemusic.core.database.key
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.feature.common.LocalTrackContextActions
import com.aemusic.feature.common.PlaylistEditorHost
import com.aemusic.feature.common.PlaylistEditorTarget
import com.aemusic.feature.common.PlaylistSortBar
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeStatePane
import com.aemusic.design.component.AeStatePaneState
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.component.LocateCurrentFloatingPill
import com.aemusic.design.component.LocateCurrentIconButton
import com.aemusic.design.component.isTrackItemVisible
import com.aemusic.design.component.locateTargetListIndex
import com.aemusic.design.component.scrollToLocatedTrack
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.rememberLocalArtworkPainter
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.settings.localized
import com.aemusic.provider.netease.OnlinePlaylistDetail
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    detail: OnlinePlaylistDetail?,
    isLoading: Boolean,
    error: String?,
    currentTrack: Track?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onTrackSelected: (List<Track>, Int) -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    modifier: Modifier = Modifier,
    isBuffering: Boolean = false,
    bottomPadding: Dp = 0.dp,
    onRefresh: () -> Unit = {},
    playlistOrgId: String? = null,
    trackOrganizationStore: TrackOrganizationStore? = null,
    isTrackedInLibrary: Boolean = false,
    onToggleTrackInLibrary: (() -> Unit)? = null,
    onCopyToLocalPlaylist: (suspend () -> Result<Int>)? = null,
    onRenamePlaylist: ((String) -> Unit)? = null,
    onTrackSelectedWithTitle: ((List<Track>, Int, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val orgState = LocalTrackOrganization.current
    val coverOverrides = LocalCoverOverrides.current
    val resolvedOrgId = playlistOrgId ?: detail?.id?.let { "netease:playlist:$it" }.orEmpty()
    val displayTitle = if (detail == null) {
        localized("Playlist", "歌单")
    } else if (resolvedOrgId.isNotBlank()) {
        orgState.playlistDisplayTitle(resolvedOrgId, detail.name)
    } else {
        detail.name
    }
    val sortMode = if (trackOrganizationStore != null && resolvedOrgId.isNotBlank()) {
        orgState.sortModeFor(resolvedOrgId)
    } else {
        PlaylistSortMode.Default
    }
    val sortedTracks = remember(detail?.tracks, sortMode, orgState) {
        sortPlaylistTracks(detail?.tracks.orEmpty(), sortMode, orgState)
    }
    var showPlaylistEditor by remember { mutableStateOf(false) }

    val showCompactTitle by remember(detail?.id) {
        derivedStateOf { detail != null && listState.firstVisibleItemIndex > 0 }
    }
    val currentKey = currentTrack?.key()
    val currentTrackIndex = remember(sortedTracks, currentKey) {
        if (detail == null || currentKey == null) -1
        else sortedTracks.indexOfFirst { it.key() == currentKey }
    }
    val targetListIndex = locateTargetListIndex(
        trackIndex = currentTrackIndex,
        headerItemCount = 1 + (if (error != null) 1 else 0),
    )
    val isLocatedTrackVisible by remember(targetListIndex) {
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
        modifier = modifier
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
                    Icon(
                        imageVector = AeIcons.Back,
                        contentDescription = localized("Back", "返回"),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                CompactDetailTopBarTitle(
                    visible = showCompactTitle || detail == null,
                    title = displayTitle,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = AeSpacing.xs),
                )
                if (targetListIndex != null) {
                    LocateCurrentIconButton(
                        onClick = onLocateCurrent,
                        highlighted = !isLocatedTrackVisible,
                    )
                }
                if (detail != null && (trackOrganizationStore != null || onToggleTrackInLibrary != null || onCopyToLocalPlaylist != null)) {
                    IconButton(onClick = { showPlaylistEditor = true }) {
                        Icon(
                            imageVector = AeIcons.Edit,
                            contentDescription = localized("Manage playlist", "编辑歌单"),
                        )
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = isLoading && detail != null,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    isLoading && detail == null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(AeSpacing.lg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                            ) {
                                CircularProgressIndicator(strokeWidth = 2.5.dp)
                                Spacer(Modifier.height(AeSpacing.xs))
                                Text(
                                    text = localized("Loading playlist…", "正在加载歌单…"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = onBack,
                                    shape = CircleShape,
                                ) {
                                    Text(localized("Cancel & go back", "取消并返回"))
                                }
                            }
                        }
                    }
                    error != null && detail == null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(AeSpacing.lg),
                            contentAlignment = Alignment.Center,
                        ) {
                            AeStatePane(
                                state = AeStatePaneState.Error(
                                    title = localized("Could not load playlist", "歌单加载失败"),
                                    message = error,
                                ),
                                actionLabel = localized("Retry", "重试"),
                                onAction = onRefresh,
                            )
                        }
                    }
                    detail != null -> {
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
                            item(key = "playlist-hero") {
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
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val customCover = orgState.playlistCovers[resolvedOrgId]
                                                ?.takeIf(String::isNotBlank)
                                                ?.let(ArtworkRef::Reference)
                                            val firstSongCover = firstValidTrackArtwork(sortedTracks, coverOverrides, orgState)
                                                .takeIf { it != ArtworkRef.Missing }
                                            val detailCover = detail.coverUrl.takeIf(String::isNotBlank)
                                                ?.let(ArtworkRef::Reference)
                                            val coverArt = customCover ?: detailCover ?: firstSongCover ?: ArtworkRef.Missing
                                            AeArtwork(
                                                painter = rememberLocalArtworkPainter(context, coverArt, targetPx = 480),
                                                contentDescription = null,
                                                fallbackKey = displayTitle,
                                                shape = MaterialTheme.shapes.medium,
                                                modifier = Modifier.size(116.dp),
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
                                                if (detail.creator.isNotBlank()) {
                                                    Text(
                                                        text = detail.creator,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                val playCountText = formatPlayCount(detail.playCount)
                                                Text(
                                                    text = buildString {
                                                        append(localized("${detail.tracks.size} tracks", "${detail.tracks.size} 首曲目"))
                                                        if (playCountText.isNotBlank()) append(" · $playCountText")
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        if (detail.description.isNotBlank()) {
                                            Text(
                                                text = detail.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                        ) {
                                            Button(
                                                onClick = {
                                                    if (sortedTracks.isNotEmpty()) {
                                                        onTrackSelectedWithTitle?.invoke(sortedTracks, 0, displayTitle)
                                                            ?: onPlayAll(sortedTracks)
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = CircleShape,
                                                enabled = sortedTracks.isNotEmpty(),
                                            ) {
                                                Icon(
                                                    imageVector = AeIcons.Play,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = localized("Play all", "播放全部"),
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val shuffled = sortedTracks.shuffled()
                                                    if (shuffled.isNotEmpty()) {
                                                        onTrackSelectedWithTitle?.invoke(shuffled, 0, displayTitle)
                                                            ?: onPlayAll(shuffled)
                                                    }
                                                },
                                                shape = CircleShape,
                                                enabled = sortedTracks.isNotEmpty(),
                                            ) {
                                                Icon(
                                                    imageVector = AeIcons.Shuffle,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(localized("Shuffle", "随机"))
                                            }
                                        }

                                        if (trackOrganizationStore != null && resolvedOrgId.isNotBlank() && sortedTracks.size > 1) {
                                            PlaylistSortBar(
                                                selectedMode = sortMode,
                                                onSelectMode = { mode -> trackOrganizationStore.setPlaylistSortMode(resolvedOrgId, mode) },
                                            )
                                        }
                                    }
                                }
                            }

                            if (error != null) {
                                item(key = "playlist-refresh-error") {
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = AeSpacing.xs),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = AeSpacing.md, vertical = AeSpacing.xs),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                        ) {
                                            Text(
                                                text = error,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(onClick = onRefresh) {
                                                Text(localized("Retry", "重试"))
                                            }
                                        }
                                    }
                                }
                            }

                            itemsIndexed(
                                items = sortedTracks,
                                key = { index, track -> "detail:$index:${track.sourceId.value}:${track.id.value}" },
                            ) { index, track ->
                                val haptics = LocalAeHaptics.current
                                val trackOrgState = LocalTrackOrganization.current
                                val contextActions = LocalTrackContextActions.current
                                val isCurrent = currentTrack?.key() == track.key()
                                AeTrackRow(
                                    title = track.effectiveTitle(trackOrgState),
                                    metadata = track.artistLabel(localized("Unknown artist", "未知艺人")),
                                    artwork = rememberTrackArtworkPainter(context, track),
                                    isCurrent = isCurrent,
                                    isPlaying = isCurrent && isPlaying,
                                    isBuffering = isCurrent && isBuffering,
                                    leadingBadge = "%02d".format(index + 1),
                                    onClick = {
                                        onTrackSelectedWithTitle?.invoke(sortedTracks, index, displayTitle)
                                            ?: onTrackSelected(sortedTracks, index)
                                    },
                                    onLongClick = contextActions?.let { actions ->
                                        {
                                            haptics.perform(AeHapticEvent.HeavyImpact)
                                            actions.onLongPressTrack(track)
                                        }
                                    },
                                    trailingContent = {
                                        Text(
                                            text = formatDuration(track.duration.milliseconds),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(end = AeSpacing.xs),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                LocateCurrentFloatingPill(
                    visible = targetListIndex != null && !isLocatedTrackVisible,
                    onClick = onLocateCurrent,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = AeSpacing.md, bottom = bottomPadding + AeSpacing.md),
                )
            }
        }
    }

    if (showPlaylistEditor && detail != null) {
        val detailCover = detail.coverUrl.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing
        PlaylistEditorHost(
            target = PlaylistEditorTarget(
                playlistId = resolvedOrgId,
                fallbackTitle = detail.name,
                subtitle = localized("${detail.tracks.size} tracks", "${detail.tracks.size} 首曲目"),
                tracks = detail.tracks,
                defaultCover = detailCover,
                canRenameDirectly = false,
                canPinOrder = false,
                canDelete = false,
                isTrackedInLibrary = isTrackedInLibrary,
                canToggleTrackInLibrary = onToggleTrackInLibrary != null,
                canCopyToLocalPlaylist = onCopyToLocalPlaylist != null && detail.tracks.isNotEmpty(),
            ),
            trackOrganizationStore = trackOrganizationStore,
            onDismiss = { showPlaylistEditor = false },
            onRenameDirect = onRenamePlaylist,
            onToggleTrackInLibrary = onToggleTrackInLibrary,
            onCopyToLocalPlaylist = onCopyToLocalPlaylist,
        )
    }
}

@Composable
private fun CompactDetailTopBarTitle(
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

@Composable
private fun formatPlayCount(count: Long): String {
    if (count <= 0) return ""
    return when {
        count >= 100_000_000 -> localized("%.1fB plays", "%.1f亿次播放").format(count / 100_000_000.0)
        count >= 10_000 -> localized("%.1fK plays", "%.1f万次播放").format(count / 10_000.0)
        else -> localized("$count plays", "${count}次播放")
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
