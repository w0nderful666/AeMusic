package com.aemusic.feature.settings

import com.aemusic.design.component.horizontalScrollBoundary
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.theme.AeSpacing
import com.aemusic.playback.PlaybackCachePreferences
import com.aemusic.playback.PlaybackCacheState
import com.aemusic.playback.CachedSong

@Composable
fun PlaybackCacheSettingsCard(
    state: PlaybackCacheState,
    onSetMaxBytes: (Long) -> Unit,
    onClear: () -> Unit,
    onRefresh: () -> Unit,
    availableTracks: List<Track> = emptyList(),
    onRemoveCachedTrack: ((PlaybackReference) -> Unit)? = null,
    protectedReference: PlaybackReference? = null,
) {
    var confirmClear by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var pendingRemoval by remember { mutableStateOf<CachedSong?>(null) }
    val tracks = remember(availableTracks) { availableTracks.associateBy(Track::playbackRef) }
    val cachedSongs = remember(state.cachedSongs, tracks, query) {
        state.cachedSongs.filter { cached ->
            val track = tracks[cached.reference]
            val label = listOfNotNull(track?.title, track?.artists?.joinToString { it.name }, track?.album?.title).joinToString(" ")
            query.isBlank() || label.contains(query.trim(), true) || cachedSongFallback(cached.reference).contains(query.trim(), true)
        }
    }
    pendingRemoval?.let { song ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(localized("Remove this song's cache?", "清理这首歌的缓存？")) },
            text = { Text(tracks[song.reference]?.title ?: cachedSongFallback(song.reference)) },
            confirmButton = {
                TextButton(
                    enabled = !state.isBusy && song.reference != protectedReference && song.reference != state.cachingReference,
                    onClick = { pendingRemoval = null; onRemoveCachedTrack?.invoke(song.reference) },
                ) { Text(localized("Remove cache", "清理缓存")) }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text(localized("Cancel", "取消")) } },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(localized("Clear song cache?", "清除歌曲缓存？")) },
            text = {
                Text(
                    localized(
                        "This removes complete offline songs and playback fragments. Your library and playlists remain.",
                        "会移除完整离线歌曲和播放片段，保留曲库与歌单。",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClear() }) {
                    Text(localized("Clear cache", "清除缓存"))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }
    AeSurface(role = AeSurfaceRole.Raised, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(AeSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
        ) {
            Text(
                localized("Song cache & offline playback", "歌曲缓存与离线播放"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                localized(
                    "${formatBytes(state.sizeBytes)} / ${formatBytes(state.maxBytes)} · ${state.completeTracks} complete songs",
                    "${formatBytes(state.sizeBytes)} / ${formatBytes(state.maxBytes)} · ${state.completeTracks} 首完整缓存",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            LinearProgressIndicator(
                progress = { if (state.maxBytes > 0) (state.sizeBytes.toFloat() / state.maxBytes).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(localized("Cache capacity", "容量上限"), style = MaterialTheme.typography.labelLarge)
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScrollBoundary()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                PlaybackCachePreferences.OPTIONS.forEach { limit ->
                    FilterChip(
                        selected = state.maxBytes == limit,
                        enabled = !state.isBusy,
                        onClick = { onSetMaxBytes(limit) },
                        shape = CircleShape,
                        label = { Text(formatBytes(limit)) },
                    )
                }
            }
            Text(
                localized(
                    "Limits apply immediately. Older cache is removed when space is needed. Only complete songs can play offline; save a song from the player's menu.",
                    "上限即时生效，空间不足时淘汰较旧缓存。只有完整缓存才能离线播放；可在播放器更多菜单中缓存整曲。",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                OutlinedButton(onClick = onRefresh, enabled = !state.isBusy, shape = CircleShape) {
                    Text(localized("Refresh", "刷新"))
                }
                TextButton(onClick = { confirmClear = true }, enabled = !state.isBusy && state.sizeBytes > 0) {
                    Text(localized("Clear cache", "清除缓存"))
                }
            }
            if (state.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.isCaching) CacheWriteProgress(state)
            if (onRemoveCachedTrack != null) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) localized("Hide cached songs", "收起缓存歌曲") else localized("View ${state.cachedSongs.size} cached songs", "查看 ${state.cachedSongs.size} 首缓存歌曲"))
                }
                if (expanded) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(localized("Find cached songs", "查找缓存歌曲")) })
                    if (cachedSongs.isEmpty()) Text(localized("No cached songs match", "暂无匹配的缓存歌曲"), style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        items(cachedSongs, key = { it.reference.toString() }) { song ->
                            val track = tracks[song.reference]
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                                Column(Modifier.weight(1f).padding(vertical = AeSpacing.xs), verticalArrangement = Arrangement.spacedBy(AeSpacing.xxs)) {
                                    Text(track?.title ?: cachedSongFallback(song.reference), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val source = (song.reference as? PlaybackReference.Provider)?.sourceId?.value
                                    val sourceLabel = when (source) {
                                        "netease" -> localized("NetEase", "网易云")
                                        "bilibili" -> localized("Bilibili", "哔哩哔哩")
                                        "kuwo" -> localized("Kuwo", "酷我")
                                        "webdav" -> "WebDAV"
                                        "navidrome" -> "Navidrome"
                                        else -> source
                                    }
                                    val details = listOfNotNull(track?.artists?.joinToString { it.name }?.takeIf(String::isNotBlank), track?.album?.title, sourceLabel).joinToString(" · ")
                                    if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${formatBytes(song.cachedBytes)} · " + if (song.complete) localized("Complete · offline", "完整 · 可离线") else localized("Playback fragments", "播放片段 · 未完整"),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (song.reference == protectedReference) Text(localized("Current song · switch songs before removing", "当前播放项，请切换歌曲后清理"), style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(
                                    enabled = !state.isBusy && song.reference != protectedReference && song.reference != state.cachingReference,
                                    onClick = { pendingRemoval = song },
                                ) { Text(localized("Remove", "清理")) }
                            }
                        }
                    }
                }
            }
            state.error?.let {
                Text(cacheErrorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun CurrentTrackCacheControls(
    track: Track?,
    state: PlaybackCacheState,
    onCacheCurrent: () -> Unit,
    onCancel: () -> Unit,
    canCache: Boolean = true,
) {
    if (track == null) return
    val local = track.playbackRef is PlaybackReference.Local
    val complete = local || track.playbackRef in state.completeReferences
    val savingCurrent = state.cachingReference == track.playbackRef
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
        Text(
            localized("Offline playback", "离线播放"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            when {
                local -> localized("This song is already on your device.", "本地歌曲可直接离线播放。")
                complete -> localized("Complete cache is ready for offline playback.", "整曲已完整缓存，可离线播放。")
                savingCurrent -> localized("Saving the complete song…", "正在缓存整曲…")
                else -> localized(
                    "Playback fragments may be incomplete. Cache this song for offline listening.",
                    "播放片段可能不完整，缓存整曲后才能离线收听。",
                )
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (savingCurrent) CacheWriteProgress(state)
        if (!complete) {
            if (state.isCaching) {
                if (!savingCurrent) {
                    Text(localized("Another song is being cached.", "正在缓存另一首歌曲。"), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = onCancel, shape = CircleShape) {
                    Text(localized("Cancel caching", "取消缓存"))
                }
            } else {
                Button(onClick = onCacheCurrent, enabled = !state.isBusy && canCache, shape = CircleShape) {
                    Text(localized("Cache complete song", "缓存本曲供离线"))
                }
                if (!canCache) {
                    Text(localized("Start playback before caching this song.", "开始播放后可缓存本曲。"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        state.error?.let {
            Text(cacheErrorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CacheWriteProgress(state: PlaybackCacheState) {
    val total = state.totalBytes
    if (total != null && total > 0) {
        LinearProgressIndicator(progress = { (state.progressBytes.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        Text("${formatBytes(state.progressBytes)} / ${formatBytes(total)}", style = MaterialTheme.typography.bodySmall)
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(localized("${formatBytes(state.progressBytes)} cached", "已缓存 ${formatBytes(state.progressBytes)}"), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun cacheErrorText(code: String): String = when (code) {
    "CACHE_REMOVE_FAILED" -> localized("This song's cache could not be removed. Try again after playback stops.", "本曲缓存未能清理，请停止播放后重试。")
    "CACHE_LIMIT_TOO_SMALL" -> localized("This song exceeds the cache limit. Increase the limit to save it completely.", "本曲超过缓存上限，请增大容量后重新缓存整曲。")
    "CACHE_CLEAR_FAILED" -> localized("Cache could not be cleared. Try again after playback stops.", "缓存未能清除，请暂停播放后重试。")
    "CACHE_WRITE_FAILED" -> localized("Could not cache the complete song. Check the connection and available storage, then try again.", "整曲缓存未完成，请检查网络及可用空间后重试。")
    else -> localized("Song cache is unavailable. Online playback can continue.", "歌曲缓存暂不可用，仍可继续在线播放。")
}

private fun cachedSongFallback(reference: PlaybackReference): String = when (reference) {
    is PlaybackReference.Provider -> "${reference.sourceId.value} · ${reference.mediaId.substringAfterLast('/').substringBefore('?').take(128)}"
    is PlaybackReference.Local -> reference.contentUri.substringAfterLast('/').take(128)
}
