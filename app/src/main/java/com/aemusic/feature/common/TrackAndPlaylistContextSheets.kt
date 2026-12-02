package com.aemusic.feature.common

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.aemusic.playback.cachedMemberReference
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.CoverArtRepository
import com.aemusic.core.data.LocalCoverOverrides
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.PlaylistSortMode
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.decodeTrackOrgKey
import com.aemusic.core.data.effectiveArtwork
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.data.encodeTrackOrgKey
import com.aemusic.core.data.firstValidTrackArtwork
import kotlinx.coroutines.launch
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeFilterChip
import com.aemusic.design.component.AeModalBottomSheet
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.player.CoverPickerPane
import com.aemusic.feature.playlist.PlaylistNameDialog
import com.aemusic.feature.playlist.PlaylistPicker
import com.aemusic.feature.settings.localized

data class TrackContextActions(
    val onLongPressTrack: (Track) -> Unit,
)

val LocalTrackContextActions = staticCompositionLocalOf<TrackContextActions?> { null }

private enum class TrackContextSubDialog { Rename, Cover, Merge, Playlist, Trim }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackContextHost(
    track: Track?,
    onDismiss: () -> Unit,
    onPlayNext: (Track) -> Unit,
    trackOrganizationStore: TrackOrganizationStore,
    coverArtRepository: CoverArtRepository,
    availableTracks: List<Track>,
    completeCachedRefs: Set<PlaybackReference>,
    playlists: List<LocalPlaylist>,
    onAddToPlaylist: (String, Track) -> Unit,
    onCreateAndAddPlaylist: (String, Track) -> Unit,
    onPreloadTrack: (Track) -> Unit,
    onClearTrackCache: (Track) -> Unit,
    currentPlayingTrackKey: TrackKey? = null,
    currentPositionMs: Long = 0L,
    currentDurationMs: Long = 0L,
    onSeekCurrent: ((Long) -> Unit)? = null,
    onTrimApplied: ((Track) -> Unit)? = null,
) {
    if (track == null) return
    val context = LocalContext.current
    val orgState = LocalTrackOrganization.current
    var subDialog by remember(track.key()) { mutableStateOf<TrackContextSubDialog?>(null) }

    val trackKey = track.key()
    val encodedKey = encodeTrackOrgKey(trackKey)
    val mergeGroup = orgState.groupFor(trackKey)
    val siblingKeys = orgState.siblingKeys(trackKey)
    val existingTrim = orgState.trimFor(trackKey)
    val isCurrentPlaying = currentPlayingTrackKey == trackKey
    val isLocal = track.playbackRef is PlaybackReference.Local
    val hasOwnCache = track.playbackRef in completeCachedRefs
    val hasSiblingCache = remember(siblingKeys, availableTracks, completeCachedRefs) {
        siblingKeys.any { sibling ->
            cachedMemberReference(sibling, availableTracks.firstOrNull { it.key() == sibling }?.playbackRef, completeCachedRefs) != null
        }
    }
    val hasAnyCache = hasOwnCache || hasSiblingCache
    val displayTitle = track.effectiveTitle(orgState)
    val hasCustomTitle = orgState.aliases[encodedKey]?.displayTitle?.isNotBlank() == true ||
        mergeGroup?.canonicalTitle?.isNotBlank() == true

    if (subDialog == null) {
        AeModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = AeSpacing.lg, end = AeSpacing.lg, top = AeSpacing.xs, bottom = AeSpacing.md)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = AeSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                ) {
                    AeArtwork(
                        painter = rememberTrackArtworkPainter(context, track),
                        contentDescription = null,
                        fallbackKey = displayTitle,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.size(48.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val artistText = track.artists.joinToString { it.name }.ifBlank { localized("Unknown artist", "未知艺人") }
                        val badges = buildList {
                            add(artistText)
                            add(sourceDisplayName(track.sourceId.value))
                            if (mergeGroup != null) add(localized("Merged · ${mergeGroup.memberKeys.size}", "已合并 ${mergeGroup.memberKeys.size} 源"))
                            if (existingTrim != null) add(localized("Trimmed", "已剪片头尾"))
                            if (hasAnyCache) add(localized("Cached", "已缓存"))
                        }
                        Text(
                            text = badges.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                val addedNextMsg = localized("Added to play next", "已加入下一首播放")
                ContextActionRow(
                    icon = AeIcons.Queue,
                    label = localized("Play next", "下一首播放"),
                    onClick = {
                        onPlayNext(track)
                        Toast.makeText(context, addedNextMsg, Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                )
                ContextActionRow(
                    icon = AeIcons.Music,
                    label = localized("Rename display title", "修改歌曲显示名称"),
                    onClick = { subDialog = TrackContextSubDialog.Rename },
                )
                ContextActionRow(
                    icon = AeIcons.Settings,
                    label = if (existingTrim == null) {
                        localized("Skip intro & outro", "跳过片头片尾")
                    } else {
                        localized(
                            "Skip intro & outro (${formatTrimSummary(existingTrim, track.duration.milliseconds)})",
                            "跳过片头片尾 (${formatTrimSummary(existingTrim, track.duration.milliseconds)})",
                        )
                    },
                    onClick = { subDialog = TrackContextSubDialog.Trim },
                )
                ContextActionRow(
                    icon = AeIcons.Palette,
                    label = localized("Change cover art", "更换歌曲封面"),
                    onClick = { subDialog = TrackContextSubDialog.Cover },
                )
                ContextActionRow(
                    icon = AeIcons.Disc,
                    label = if (mergeGroup == null) {
                        localized("Merge with another song", "合并为同一首歌曲")
                    } else {
                        localized("Link another source to this song", "继续合并关联其他音源")
                    },
                    onClick = { subDialog = TrackContextSubDialog.Merge },
                )
                ContextActionRow(
                    icon = AeIcons.Add,
                    label = localized("Add to playlist", "添加到歌单"),
                    onClick = { subDialog = TrackContextSubDialog.Playlist },
                )
                if (!isLocal && !hasOwnCache) {
                    ContextActionRow(
                        icon = AeIcons.Storage,
                        label = localized("Preload & cache song", "立即预加载并缓存"),
                        onClick = {
                            onPreloadTrack(track)
                            onDismiss()
                        },
                    )
                }
                if (hasAnyCache) {
                    ContextActionRow(
                        icon = AeIcons.Delete,
                        label = localized("Clear cached audio for this song", "清除该曲已缓存内容"),
                        tint = MaterialTheme.colorScheme.error,
                        onClick = {
                            onClearTrackCache(track)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }

    when (subDialog) {
        TrackContextSubDialog.Rename -> {
            var input by rememberSaveable { mutableStateOf(displayTitle) }
            AlertDialog(
                onDismissRequest = { subDialog = null },
                title = { Text(localized("Rename display title", "修改歌曲显示名称")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            singleLine = true,
                            label = { Text(localized("Display title", "显示名称")) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (displayTitle != track.title) {
                            Text(
                                text = localized("Original: ${track.title}", "原始名称：${track.title}"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = input.trim().isNotBlank(),
                        onClick = {
                            trackOrganizationStore.setDisplayTitle(track, input)
                            subDialog = null
                            onDismiss()
                        },
                    ) {
                        Text(localized("Save", "保存"))
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        if (hasCustomTitle) {
                            TextButton(onClick = {
                                trackOrganizationStore.clearDisplayTitle(track)
                                mergeGroup?.let { trackOrganizationStore.setGroupCanonicalTitle(it.id, null) }
                                subDialog = null
                                onDismiss()
                            }) {
                                Text(localized("Reset", "恢复原名"))
                            }
                        }
                        TextButton(onClick = { subDialog = null }) {
                            Text(localized("Cancel", "取消"))
                        }
                    }
                },
            )
        }

        TrackContextSubDialog.Cover -> {
            AeModalBottomSheet(onDismissRequest = { subDialog = null }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AeSpacing.lg, vertical = AeSpacing.sm)
                        .navigationBarsPadding(),
                ) {
                    CoverPickerPane(
                        track = track,
                        repository = coverArtRepository,
                        currentOverrideUrl = coverArtRepository.overrideUrl(track),
                        onSelectCover = { url ->
                            coverArtRepository.setOverride(track, url)
                            subDialog = null
                            onDismiss()
                        },
                        onResetCover = {
                            coverArtRepository.clearOverride(track)
                            subDialog = null
                            onDismiss()
                        },
                    )
                }
            }
        }

        TrackContextSubDialog.Merge -> {
            val mergedToastMsg = localized(
                "Merged into one song (local source prioritized automatically)",
                "已合并为同一首歌曲（有本地高音质源时将自动优先使用）",
            )
            TrackMergePickerSheet(
                sourceTrack = track,
                candidates = availableTracks,
                onDismiss = { subDialog = null },
                onPickTarget = { target ->
                    trackOrganizationStore.mergeTracks(track, target)
                    Toast.makeText(context, mergedToastMsg, Toast.LENGTH_SHORT).show()
                    subDialog = null
                    onDismiss()
                },
            )
        }

        TrackContextSubDialog.Playlist -> {
            PlaylistPicker(
                playlists = playlists,
                onDismiss = { subDialog = null },
                onAdd = { id ->
                    onAddToPlaylist(id, track)
                    subDialog = null
                    onDismiss()
                },
                onCreateAndAdd = { name ->
                    onCreateAndAddPlaylist(name, track)
                    subDialog = null
                    onDismiss()
                },
            )
        }

        TrackContextSubDialog.Trim -> {
            val trimDuration = if (isCurrentPlaying && currentDurationMs > 0L) {
                currentDurationMs
            } else {
                track.duration.milliseconds
            }
            val savedTrimMsg = localized("Intro & outro trim saved", "已保存片头片尾跳过区间")
            val clearedTrimMsg = localized("Restored full playback", "已恢复完整播放")
            TrackTrimSheet(
                track = track,
                initialTrim = existingTrim,
                durationMs = trimDuration,
                isCurrentTrack = isCurrentPlaying,
                currentPositionMs = currentPositionMs,
                onSeekCurrent = onSeekCurrent,
                onSave = { startMs, endMs ->
                    trackOrganizationStore.setTrackTrim(
                        track,
                        startMs,
                        endMs,
                        trimDuration.takeIf { it > 0L },
                    )
                    onTrimApplied?.invoke(track)
                    Toast.makeText(context, savedTrimMsg, Toast.LENGTH_SHORT).show()
                },
                onClear = {
                    trackOrganizationStore.clearTrackTrim(track)
                    Toast.makeText(context, clearedTrimMsg, Toast.LENGTH_SHORT).show()
                },
                onDismiss = {
                    subDialog = null
                    onDismiss()
                },
            )
        }

        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackMergePickerSheet(
    sourceTrack: Track,
    candidates: List<Track>,
    onDismiss: () -> Unit,
    onPickTarget: (Track) -> Unit,
) {
    val context = LocalContext.current
    val orgState = LocalTrackOrganization.current
    var filter by rememberSaveable { mutableStateOf("") }
    val sourceKey = sourceTrack.key()
    val sourceTokens = remember(sourceTrack) {
        sourceTrack.title.lowercase().split(Regex("[\\s\\-_()\\[\\]【】]+")).filter { it.length >= 2 }
    }

    val ranked = remember(candidates, filter, sourceKey, orgState) {
        val term = filter.trim().lowercase()
        candidates
            .asSequence()
            .filter { it.key() != sourceKey }
            .filter { candidate ->
                if (term.isBlank()) true else {
                    val label = "${candidate.effectiveTitle(orgState)} ${candidate.title} ${candidate.artists.joinToString { a -> a.name }}"
                    label.lowercase().contains(term)
                }
            }
            .distinctBy { it.key() }
            .sortedWith(
                compareByDescending<Track> { candidate ->
                    val candidateTitle = candidate.title.lowercase()
                    val titleMatches = sourceTokens.count { token -> candidateTitle.contains(token) }
                    val localBonus = if (candidate.sourceId.value == "local") 100 else 0
                    localBonus + titleMatches * 20
                }.thenBy { it.effectiveTitle(orgState) },
            )
            .take(80)
            .toList()
    }

    AeModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = AeSpacing.lg, vertical = AeSpacing.sm)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
        ) {
            Text(
                text = localized("Merge with another song", "选择要合并的关联歌曲"),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = localized(
                    "Choose a local or alternate-source copy of “${sourceTrack.effectiveTitle(orgState)}”. Play counts and cache are shared, and readable local files play first.",
                    "为「${sourceTrack.effectiveTitle(orgState)}」绑定本地或其它音源副本。合并后播放次数互通，优先走高音质本地源，本地失效自动切回线上。",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                singleLine = true,
                placeholder = { Text(localized("Filter library tracks...", "搜索曲库/本地歌曲名或艺人...")) },
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = AeSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (ranked.isEmpty()) {
                    item {
                        Text(
                            text = localized("No matching tracks in library", "曲库中暂无可合并的匹配歌曲"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = AeSpacing.md),
                        )
                    }
                } else {
                    items(ranked, key = { "merge:${it.sourceId.value}:${it.id.value}" }) { candidate ->
                        val artist = candidate.artists.joinToString { it.name }.ifBlank { localized("Unknown artist", "未知艺人") }
                        AeTrackRow(
                            title = candidate.effectiveTitle(orgState),
                            metadata = "$artist · ${sourceDisplayName(candidate.sourceId.value)}",
                            artwork = rememberTrackArtworkPainter(context, candidate),
                            onClick = { onPickTarget(candidate) },
                        )
                    }
                }
            }
        }
    }
}

data class PlaylistEditorTarget(
    val playlistId: String,
    val fallbackTitle: String,
    val subtitle: String = "",
    val tracks: List<Track> = emptyList(),
    val defaultCover: ArtworkRef = ArtworkRef.Missing,
    val canRenameDirectly: Boolean = false,
    val canPinOrder: Boolean = false,
    val canDelete: Boolean = false,
    val isTrackedInLibrary: Boolean = false,
    val canToggleTrackInLibrary: Boolean = false,
    val canCopyToLocalPlaylist: Boolean = false,
)

private enum class PlaylistContextSubDialog { Rename, Cover, ConfirmDelete }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistContextHost(
    playlist: LocalPlaylist?,
    orderedPlaylists: List<LocalPlaylist>,
    tracksByKey: Map<TrackKey, Track>,
    trackOrganizationStore: TrackOrganizationStore,
    onDismiss: () -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
) {
    if (playlist == null) return
    val tracks = remember(playlist, tracksByKey) {
        playlist.trackKeys.mapNotNull(tracksByKey::get)
    }
    val orderedIds = remember(orderedPlaylists) { orderedPlaylists.map { it.id } }
    PlaylistEditorHost(
        target = PlaylistEditorTarget(
            playlistId = playlist.id,
            fallbackTitle = playlist.name,
            subtitle = localized("${playlist.trackKeys.size} songs", "${playlist.trackKeys.size} 首歌曲"),
            tracks = tracks,
            canRenameDirectly = true,
            canPinOrder = true,
        ),
        orderedLocalPlaylistIds = orderedIds,
        trackOrganizationStore = trackOrganizationStore,
        onDismiss = onDismiss,
        onRenameDirect = { newName -> onRenamePlaylist(playlist.id, newName) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistEditorHost(
    target: PlaylistEditorTarget?,
    trackOrganizationStore: TrackOrganizationStore?,
    onDismiss: () -> Unit,
    orderedLocalPlaylistIds: List<String> = emptyList(),
    onRenameDirect: ((String) -> Unit)? = null,
    onDeleteDirect: (() -> Unit)? = null,
    onToggleTrackInLibrary: (() -> Unit)? = null,
    onCopyToLocalPlaylist: (suspend () -> Result<Int>)? = null,
    onLoadTracksForCover: (suspend () -> List<Track>)? = null,
) {
    if (target == null) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orgState = LocalTrackOrganization.current
    val coverOverrides = LocalCoverOverrides.current
    var subDialog by remember(target.playlistId) { mutableStateOf<PlaylistContextSubDialog?>(null) }
    var copyingLocal by remember(target.playlistId) { mutableStateOf(false) }
    var lazyCoverTracks by remember(target.playlistId) { mutableStateOf<List<Track>?>(null) }
    var loadingCoverTracks by remember(target.playlistId) { mutableStateOf(false) }

    val effectiveTracks = lazyCoverTracks ?: target.tracks
    val displayTitle = orgState.playlistDisplayTitle(target.playlistId, target.fallbackTitle)
    val customCoverUrl = orgState.playlistCovers[target.playlistId]
    val fallbackArtwork = customCoverUrl?.let(ArtworkRef::Reference)
        ?: firstValidTrackArtwork(effectiveTracks, coverOverrides, orgState).takeIf { it != ArtworkRef.Missing }
        ?: target.defaultCover
    val index = orderedLocalPlaylistIds.indexOf(target.playlistId)
    val copiedToastFormat = localized("Copied to local playlists (%d songs)", "已复制到本地歌单（共 %d 首）")
    val copyFailedToast = localized("Could not copy playlist", "复制到本地歌单失败")

    if (subDialog == null) {
        AeModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = AeSpacing.lg, end = AeSpacing.lg, top = AeSpacing.xs, bottom = AeSpacing.md)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = AeSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                ) {
                    AeArtwork(
                        painter = rememberLocalArtworkPainter(context, fallbackArtwork, targetPx = 240),
                        contentDescription = null,
                        fallbackKey = displayTitle,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.size(48.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (target.subtitle.isNotBlank()) {
                            Text(
                                text = target.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                if (target.canRenameDirectly || trackOrganizationStore != null) {
                    ContextActionRow(
                        icon = AeIcons.Edit,
                        label = localized("Rename playlist", "重命名歌单"),
                        onClick = { subDialog = PlaylistContextSubDialog.Rename },
                    )
                }
                if (trackOrganizationStore != null) {
                    ContextActionRow(
                        icon = AeIcons.Palette,
                        label = localized("Change playlist cover", "更换歌单封面"),
                        onClick = { subDialog = PlaylistContextSubDialog.Cover },
                    )
                }
                if (target.canToggleTrackInLibrary && onToggleTrackInLibrary != null) {
                    ContextActionRow(
                        icon = if (target.isTrackedInLibrary) AeIcons.Delete else AeIcons.Add,
                        label = if (target.isTrackedInLibrary) {
                            localized("Remove from Library shortcuts", "从曲库歌单栏移除")
                        } else {
                            localized("Add shortcut to Library", "添加到曲库歌单栏")
                        },
                        onClick = {
                            onToggleTrackInLibrary()
                            onDismiss()
                        },
                    )
                }
                if (target.canCopyToLocalPlaylist && onCopyToLocalPlaylist != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(enabled = !copyingLocal) {
                                copyingLocal = true
                                scope.launch {
                                    val res = onCopyToLocalPlaylist()
                                    copyingLocal = false
                                    res.fold(
                                        onSuccess = { count ->
                                            Toast.makeText(context, copiedToastFormat.format(count), Toast.LENGTH_SHORT).show()
                                            onDismiss()
                                        },
                                        onFailure = {
                                            Toast.makeText(context, copyFailedToast, Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                }
                            }
                            .padding(horizontal = AeSpacing.sm, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                    ) {
                        if (copyingLocal) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(AeIcons.Library, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                        Text(
                            text = localized("Copy to local playlists", "复制到本地歌单"),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (target.canPinOrder && trackOrganizationStore != null) {
                    if (index > 0) {
                        ContextActionRow(
                            icon = AeIcons.Locate,
                            label = localized("Pin to top", "置顶歌单"),
                            onClick = {
                                trackOrganizationStore.pinPlaylist(target.playlistId, orderedLocalPlaylistIds)
                                onDismiss()
                            },
                        )
                        ContextActionRow(
                            icon = AeIcons.Back,
                            label = localized("Move left / up", "排序前移一位"),
                            onClick = {
                                trackOrganizationStore.movePlaylist(target.playlistId, orderedLocalPlaylistIds, -1)
                                onDismiss()
                            },
                        )
                    }
                    if (index in 0 until orderedLocalPlaylistIds.lastIndex) {
                        ContextActionRow(
                            icon = AeIcons.ChevronRight,
                            label = localized("Move right / down", "排序后移一位"),
                            onClick = {
                                trackOrganizationStore.movePlaylist(target.playlistId, orderedLocalPlaylistIds, +1)
                                onDismiss()
                            },
                        )
                    }
                }
                if (target.canDelete && onDeleteDirect != null) {
                    ContextActionRow(
                        icon = AeIcons.Delete,
                        label = localized("Delete playlist", "删除歌单"),
                        tint = MaterialTheme.colorScheme.error,
                        onClick = { subDialog = PlaylistContextSubDialog.ConfirmDelete },
                    )
                }
            }
        }
    }

    when (subDialog) {
        PlaylistContextSubDialog.Rename -> {
            PlaylistNameDialog(
                title = localized("Rename playlist", "重命名歌单"),
                initialName = displayTitle,
                onDismiss = { subDialog = null },
                onConfirm = { newName ->
                    if (target.canRenameDirectly && onRenameDirect != null) {
                        onRenameDirect(newName)
                    } else {
                        trackOrganizationStore?.setPlaylistAlias(target.playlistId, newName)
                        onRenameDirect?.invoke(newName)
                    }
                    subDialog = null
                    onDismiss()
                },
            )
        }
        PlaylistContextSubDialog.ConfirmDelete -> {
            AlertDialog(
                onDismissRequest = { subDialog = null },
                title = { Text(localized("Delete playlist?", "删除歌单？")) },
                text = { Text(localized("Songs will stay in your library.", "歌曲仍会保留在曲库中。")) },
                confirmButton = {
                    TextButton(onClick = {
                        onDeleteDirect?.invoke()
                        subDialog = null
                        onDismiss()
                    }) {
                        Text(localized("Delete", "删除"), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { subDialog = null }) {
                        Text(localized("Cancel", "取消"))
                    }
                },
            )
        }
        PlaylistContextSubDialog.Cover -> {
            LaunchedEffect(target.playlistId, effectiveTracks.isEmpty(), onLoadTracksForCover) {
                if (effectiveTracks.isEmpty() && onLoadTracksForCover != null && !loadingCoverTracks) {
                    loadingCoverTracks = true
                    lazyCoverTracks = onLoadTracksForCover()
                    loadingCoverTracks = false
                }
            }
            var urlInput by rememberSaveable { mutableStateOf(customCoverUrl.orEmpty()) }
            val firstTrackCoverUrl = remember(effectiveTracks, coverOverrides, orgState) {
                (firstValidTrackArtwork(effectiveTracks, coverOverrides, orgState) as? ArtworkRef.Reference)?.key
            }
            val candidateUrls = remember(effectiveTracks, coverOverrides, orgState) {
                effectiveTracks.mapNotNull { track ->
                    (track.effectiveArtwork(coverOverrides, orgState) as? ArtworkRef.Reference)
                        ?.key
                        ?.takeIf { it.startsWith("http", ignoreCase = true) || it.startsWith("content://", ignoreCase = true) }
                }.distinct().take(16)
            }
            AlertDialog(
                onDismissRequest = { subDialog = null },
                title = { Text(localized("Change playlist cover", "更换歌单封面")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            singleLine = true,
                            label = { Text(localized("Image URL or local artwork URI", "封面图片链接")) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (loadingCoverTracks) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    localized("Loading track covers…", "正在读取歌单内歌曲封面…"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else if (firstTrackCoverUrl != null) {
                            OutlinedButton(
                                onClick = {
                                    trackOrganizationStore?.setPlaylistCover(target.playlistId, firstTrackCoverUrl)
                                    subDialog = null
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = CircleShape,
                            ) {
                                Text(localized("Use first song's cover", "一键使用歌单内第一首歌封面"))
                            }
                        }
                        if (candidateUrls.isNotEmpty()) {
                            Text(
                                text = localized("Or pick from playlist tracks:", "或从歌单内歌曲封面选用："),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            ) {
                                candidateUrls.forEach { url ->
                                    val selected = urlInput.trim() == url
                                    Surface(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable { urlInput = url },
                                        shape = MaterialTheme.shapes.small,
                                        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                    ) {
                                        AeArtwork(
                                            painter = rememberLocalArtworkPainter(context, ArtworkRef.Reference(url), targetPx = 200),
                                            contentDescription = null,
                                            fallbackKey = displayTitle,
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.size(56.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = urlInput.trim().isNotBlank(),
                        onClick = {
                            trackOrganizationStore?.setPlaylistCover(target.playlistId, urlInput)
                            subDialog = null
                            onDismiss()
                        },
                    ) {
                        Text(localized("Save", "保存"))
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        if (customCoverUrl != null) {
                            TextButton(onClick = {
                                trackOrganizationStore?.clearPlaylistCover(target.playlistId)
                                subDialog = null
                                onDismiss()
                            }) {
                                Text(localized("Reset", "恢复默认"))
                            }
                        }
                        TextButton(onClick = { subDialog = null }) {
                            Text(localized("Cancel", "取消"))
                        }
                    }
                },
            )
        }
        null -> Unit
    }
}

@Composable
internal fun PlaylistSortBar(
    selectedMode: PlaylistSortMode,
    onSelectMode: (PlaylistSortMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        PlaylistSortMode.Default to localized("Default", "默认"),
        PlaylistSortMode.TitleAsc to localized("Title", "歌名"),
        PlaylistSortMode.ArtistAsc to localized("Artist", "歌手"),
        PlaylistSortMode.TimeDesc to localized("Newest", "最新"),
        PlaylistSortMode.TimeAsc to localized("Oldest", "最早"),
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = AeIcons.Sort,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        options.forEach { (mode, label) ->
            AeFilterChip(
                selected = selectedMode == mode,
                label = label,
                onClick = { onSelectMode(mode) },
            )
        }
    }
}

@Composable
private fun ContextActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    val haptics = LocalAeHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable {
                haptics.perform(AeHapticEvent.LightClick)
                onClick()
            }
            .padding(horizontal = AeSpacing.xs, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun sourceDisplayName(sourceId: String): String = when (sourceId) {
    "local" -> localized("Local", "本地")
    "netease" -> localized("NetEase", "网易云")
    "qq" -> localized("QQ Music", "QQ 音乐")
    "migu" -> localized("Migu", "咪咕")
    "bilibili" -> localized("Bilibili", "B 站")
    "kuwo" -> localized("Kuwo", "酷我")
    "navidrome" -> "Navidrome"
    "webdav" -> "WebDAV"
    else -> sourceId
}
