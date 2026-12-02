package com.aemusic.feature.webdav

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeAlphabetFastScroller
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.feature.common.LocalTrackContextActions
import com.aemusic.design.component.AeStatePane
import com.aemusic.design.component.AeStatePaneState
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.component.LocalBackBlocked
import com.aemusic.design.component.LocateCurrentFloatingPill
import com.aemusic.design.component.LocateCurrentIconButton
import com.aemusic.design.component.isTrackItemVisible
import com.aemusic.design.component.locateTargetListIndex
import com.aemusic.design.component.scrollToLocatedTrack
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.library.librarySectionIndexes
import com.aemusic.feature.library.sectionFor
import com.aemusic.feature.settings.localized
import com.aemusic.provider.webdav.WebDavListing
import com.aemusic.provider.webdav.WebDavMetadataRepository
import com.aemusic.provider.webdav.WebDavProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class WebDavFolderLocation(val url: String? = null, val name: String? = null)

@Composable
fun WebDavMusicScreen(
    padding: PaddingValues,
    provider: WebDavProvider,
    currentTrack: Track?,
    onBack: () -> Unit,
    onTrack: (List<Track>, Int) -> Unit,
    configurationRevision: Int = 0,
    onConfigure: (() -> Unit)? = null,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    backEnabled: Boolean = true,
    metadataRepository: WebDavMetadataRepository? = null,
    isPlaying: Boolean = false,
    isBuffering: Boolean = false,
) {
    key(provider, configurationRevision) {
        WebDavFolderBrowser(
            padding = padding,
            provider = provider,
            currentTrack = currentTrack,
            onBack = onBack,
            onTrack = onTrack,
            onConfigure = onConfigure,
            onAddToPlaylist = onAddToPlaylist,
            backEnabled = backEnabled,
            metadataRepository = metadataRepository,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebDavFolderBrowser(
    padding: PaddingValues,
    provider: WebDavProvider,
    currentTrack: Track?,
    onBack: () -> Unit,
    onTrack: (List<Track>, Int) -> Unit,
    onConfigure: (() -> Unit)?,
    onAddToPlaylist: ((Track) -> Unit)?,
    backEnabled: Boolean,
    metadataRepository: WebDavMetadataRepository?,
    isPlaying: Boolean,
    isBuffering: Boolean,
) {
    val scope = rememberCoroutineScope()
    var folders by remember { mutableStateOf(listOf(WebDavFolderLocation())) }
    val directory = folders.last().url
    val initialCached = remember(directory) { provider.peekCachedListing(directory) }
    var listing by remember(directory) { mutableStateOf<WebDavListing?>(initialCached) }
    var loadedDirectory by remember(directory) { mutableStateOf<String?>(if (initialCached != null) directory else null) }
    var loading by remember(directory) { mutableStateOf(initialCached == null) }
    var failed by remember(directory) { mutableStateOf(false) }
    var query by remember(directory) { mutableStateOf("") }
    var refresh by remember(directory) { mutableIntStateOf(0) }
    val refreshedTracks = remember(directory, refresh) { mutableSetOf<TrackKey>() }
    var enriched by remember(directory) { mutableStateOf(emptyMap<TrackKey, Track>()) }
    val listState = key(directory) { rememberLazyListState() }

    val leaveFolder = {
        if (folders.size > 1) {
            folders = folders.dropLast(1)
        } else {
            onBack()
        }
    }
    BackHandler(enabled = backEnabled && !LocalBackBlocked.current && folders.size > 1, onBack = leaveFolder)

    LaunchedEffect(directory, refresh) {
        val forceRefresh = refresh > 0
        if (!forceRefresh) {
            val cached = provider.peekCachedListing(directory)
            if (cached != null) {
                loadedDirectory = directory
                listing = cached
                loading = false
                failed = false
                return@LaunchedEffect
            }
        }
        loading = true
        failed = false
        try {
            provider.list(directory, forceRefresh = forceRefresh).fold(
                onSuccess = {
                    loadedDirectory = directory
                    listing = it
                },
                onFailure = { failed = true },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    val fingerprints = remember(listing) {
        listing?.entries.orEmpty().mapNotNull { entry ->
            entry.track?.let { track ->
                track.key() to listOfNotNull(
                    entry.sizeBytes?.toString(),
                    entry.etag?.take(256),
                    entry.modified?.take(128),
                ).joinToString(":").ifBlank { null }
            }
        }.toMap()
    }

    LaunchedEffect(listing, metadataRepository) {
        enriched = emptyMap()
        val repository = metadataRepository ?: return@LaunchedEffect
        for (entry in listing?.entries.orEmpty()) {
            val track = entry.track ?: continue
            val cached = repository.cached(track, fingerprints[track.key()])
            if (cached != track) enriched = enriched + (track.key() to cached)
        }
    }

    val changingDirectory = listing != null && loadedDirectory != directory
    val entries = remember(listing, query, changingDirectory, enriched) {
        if (changingDirectory) emptyList()
        else listing?.entries.orEmpty().filter { entry ->
            val track = entry.track?.let { enriched[it.key()] ?: it }
            val term = query.trim()
            if (term.isEmpty()) true
            else listOfNotNull(entry.name, track?.title, track?.artists?.joinToString { it.name }, track?.album?.title)
                .any { it.contains(term, ignoreCase = true) }
        }
    }
    val directories = remember(entries) { entries.filter { it.isDirectory } }
    val songs = remember(entries, enriched) {
        entries.mapNotNull { it.track?.let { track -> enriched[track.key()] ?: track } }.distinctBy(Track::key)
    }
    val folderTitle = folders.last().name ?: localized("WebDAV Music", "WebDAV 音乐库")
    val hasRefreshErrorBanner = failed && listing != null && !changingDirectory
    val songHeaderItemCount = 1 +
        (if (hasRefreshErrorBanner) 1 else 0) +
        directories.size +
        (if (directories.isNotEmpty() && songs.isNotEmpty()) 1 else 0)

    val currentKey = currentTrack?.key()
    val currentSongIndex = remember(songs, currentKey) {
        if (currentKey == null) -1 else songs.indexOfFirst { it.key() == currentKey }
    }
    val targetSongListIndex = locateTargetListIndex(currentSongIndex, songHeaderItemCount)
    val isLocatedVisible by remember(targetSongListIndex) {
        derivedStateOf {
            targetSongListIndex != null && isTrackItemVisible(
                listState.layoutInfo.visibleItemsInfo.map { it.index },
                targetSongListIndex,
            )
        }
    }
    val onLocateCurrent: () -> Unit = {
        targetSongListIndex?.let { index ->
            scope.launch { scrollToLocatedTrack(listState, index) }
        }
    }

    val hasFastScroller = !changingDirectory && listing != null && songs.size >= 12
    val sections = remember(songs) { songs.map(::sectionFor).distinct() }
    val sectionIndexes = remember(songs, songHeaderItemCount) {
        librarySectionIndexes(songs, songHeaderItemCount)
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
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AeSpacing.sm, vertical = AeSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = leaveFolder) {
                    Icon(AeIcons.Back, localized("Back", "返回"))
                }
                Text(
                    text = folderTitle,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = AeSpacing.xs),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (targetSongListIndex != null) {
                    LocateCurrentIconButton(
                        onClick = onLocateCurrent,
                        highlighted = !isLocatedVisible,
                    )
                }
                if (folders.size > 1) {
                    TextButton(onClick = { folders = listOf(WebDavFolderLocation()) }) {
                        Text(localized("Root", "根目录"))
                    }
                }
                if (onConfigure != null) {
                    IconButton(onClick = onConfigure) {
                        Icon(AeIcons.Settings, localized("Configure WebDAV", "配置 WebDAV"))
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = loading && listing != null,
                onRefresh = { refresh++ },
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    (loading && listing == null) || changingDirectory -> {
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
                                    text = localized("Opening folder…", "正在打开文件夹…"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = leaveFolder,
                                    shape = CircleShape,
                                ) {
                                    Text(localized("Cancel & go back", "取消并返回"))
                                }
                            }
                        }
                    }
                    failed && listing == null -> {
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
                                AeStatePane(
                                    AeStatePaneState.Error(
                                        localized("Could not open WebDAV music", "无法打开 WebDAV 音乐库"),
                                        localized(
                                            "Check your saved server, account and folder permissions in Cloud settings, then try again.",
                                            "请在云端设置中检查已保存的服务器、账号和目录访问权限，然后重试。",
                                        ),
                                    ),
                                    actionLabel = localized("Retry", "重试"),
                                    onAction = { refresh++ },
                                )
                                if (onConfigure != null) {
                                    OutlinedButton(onClick = onConfigure, shape = CircleShape) {
                                        Text(localized("Cloud settings", "前往云端设置"))
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            state = listState,
                            contentPadding = PaddingValues(
                                start = AeSpacing.md,
                                end = AeSpacing.md,
                                top = AeSpacing.xs,
                                bottom = padding.calculateBottomPadding() + AeSpacing.xl,
                            ),
                            verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                        ) {
                            item(key = "webdav-hero") {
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
                                        verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Surface(
                                                shape = MaterialTheme.shapes.medium,
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(56.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = AeIcons.Cloud,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(26.dp),
                                                    )
                                                }
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = folderTitle,
                                                    style = MaterialTheme.typography.titleLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = localized(
                                                        "${directories.size} folders · ${songs.size} songs",
                                                        "${directories.size} 个文件夹 · ${songs.size} 首歌曲",
                                                    ),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        if (listing?.isTruncated == true) {
                                            Text(
                                                text = localized(
                                                    "This folder exceeds the listing limit. Organize files into subfolders to see more.",
                                                    "当前目录超过列表上限，可将文件分到子目录中浏览。",
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }

                                        if (songs.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                            ) {
                                                Button(
                                                    onClick = { onTrack(songs, 0) },
                                                    modifier = Modifier.weight(1f),
                                                    shape = CircleShape,
                                                ) {
                                                    Icon(AeIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(localized("Play all", "播放全部"), fontWeight = FontWeight.SemiBold)
                                                }
                                                OutlinedButton(
                                                    onClick = { onTrack(songs.shuffled(), 0) },
                                                    shape = CircleShape,
                                                ) {
                                                    Icon(AeIcons.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(localized("Shuffle", "随机"))
                                                }
                                            }
                                        }

                                        OutlinedTextField(
                                            value = query,
                                            onValueChange = { query = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            shape = CircleShape,
                                            placeholder = { Text(localized("Filter this folder", "筛选当前文件夹")) },
                                            leadingIcon = { Icon(AeIcons.Search, contentDescription = null) },
                                            trailingIcon = if (query.isNotEmpty()) {
                                                {
                                                    IconButton(onClick = { query = "" }) {
                                                        Icon(AeIcons.Close, localized("Clear filter", "清空筛选"))
                                                    }
                                                }
                                            } else null,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f),
                                            ),
                                        )
                                    }
                                }
                            }

                            if (hasRefreshErrorBanner) {
                                item(key = "webdav-refresh-error") {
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
                                                text = localized("Could not refresh folder. Showing cached list.", "刷新失败，当前显示缓存列表。"),
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(onClick = { refresh++ }) {
                                                Text(localized("Retry", "重试"))
                                            }
                                        }
                                    }
                                }
                            }

                            if (directories.isEmpty() && songs.isEmpty()) {
                                item(key = "empty") {
                                    AeStatePane(
                                        AeStatePaneState.Empty(
                                            if (query.isBlank()) localized("No music in this folder", "此文件夹没有可播放歌曲")
                                            else localized("No matching files", "没有匹配的文件"),
                                            localized("Choose another folder or clear the filter.", "可返回选择其他文件夹，或清空筛选。"),
                                        ),
                                    )
                                }
                            }

                            items(directories, key = { "folder:${it.url}" }) { entry ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                folders = folders + WebDavFolderLocation(entry.url, entry.name)
                                            }
                                            .padding(horizontal = AeSpacing.md, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                                    ) {
                                        Icon(AeIcons.Library, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(
                                            text = entry.name,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(AeIcons.ChevronRight, localized("Open folder", "打开文件夹"))
                                    }
                                }
                            }

                            if (directories.isNotEmpty() && songs.isNotEmpty()) {
                                item(key = "divider") {
                                    HorizontalDivider(Modifier.padding(vertical = AeSpacing.xs))
                                }
                            }

                            itemsIndexed(songs, key = { _, track -> "song:${track.sourceId.value}:${track.id.value}" }) { index, track ->
                                LaunchedEffect(track.key(), fingerprints[track.key()], metadataRepository, refresh) {
                                    val repository = metadataRepository ?: return@LaunchedEffect
                                    val trackKey = track.key()
                                    val forceRefresh = refresh > 0 && trackKey !in refreshedTracks
                                    val updated = repository.enrich(track, fingerprints[trackKey], forceRefresh = forceRefresh)
                                    // Mark only completed requests, so cancellation can retry when the row returns.
                                    if (forceRefresh) refreshedTracks += trackKey
                                    if (updated != track) enriched = enriched + (track.key() to updated)
                                }
                                val isCurrent = currentKey == track.key()
                                val haptics = LocalAeHaptics.current
                                val orgState = LocalTrackOrganization.current
                                val contextActions = LocalTrackContextActions.current
                                AeTrackRow(
                                    title = track.effectiveTitle(orgState),
                                    metadata = listOfNotNull(
                                        track.artists.joinToString { it.name }.takeIf(String::isNotBlank),
                                        track.album?.title,
                                    ).joinToString(" · ").ifBlank { localized("WebDAV audio", "WebDAV 音频") },
                                    artwork = rememberTrackArtworkPainter(LocalContext.current, track),
                                    onClick = { onTrack(songs, index) },
                                    onLongClick = contextActions?.let { actions ->
                                        {
                                            haptics.perform(AeHapticEvent.HeavyImpact)
                                            actions.onLongPressTrack(track)
                                        }
                                    },
                                    isCurrent = isCurrent,
                                    isPlaying = isPlaying && isCurrent,
                                    isBuffering = isBuffering && isCurrent,
                                    leadingBadge = "%02d".format(index + 1),
                                    trailingContent = if (onAddToPlaylist != null) {
                                        {
                                            IconButton(onClick = { onAddToPlaylist(track) }) {
                                                Icon(AeIcons.Add, localized("Add to playlist", "添加到歌单"))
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
                                    .padding(
                                        top = AeSpacing.sm,
                                        bottom = padding.calculateBottomPadding() + AeSpacing.md,
                                    ),
                            )
                        }

                        LocateCurrentFloatingPill(
                            visible = targetSongListIndex != null && !isLocatedVisible,
                            onClick = onLocateCurrent,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = AeSpacing.md, bottom = padding.calculateBottomPadding() + AeSpacing.md),
                        )
                    }
                }
            }
        }
    }
}
