package com.aemusic.feature.player

import com.aemusic.design.component.horizontalScrollBoundary
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.core.net.toUri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aemusic.core.data.CoverArtRepository
import com.aemusic.core.data.LocalCoverOverrides
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.TrackOrganizationState
import com.aemusic.core.data.effectiveArtwork
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.database.TrackKey
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeModalBottomSheet
import com.aemusic.design.component.AeStatePane
import com.aemusic.design.component.AeStatePaneState
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.component.ReversibleBackHandler
import com.aemusic.design.component.LocalBackBlocked
import com.aemusic.design.component.routeOwnership
import com.aemusic.design.component.rememberReversibleTransition
import com.aemusic.design.component.scrollToLocatedTrack
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeMotion
import com.aemusic.design.theme.AeSpacing
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.artworkBackdrop
import com.aemusic.feature.common.CompactNightListeningControls
import com.aemusic.feature.common.NightListeningActions
import com.aemusic.feature.common.QueueWindowPagerBar
import com.aemusic.feature.common.TrackTrimPane
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.formatTrimSummary
import com.aemusic.feature.common.playbackPagerSemantics
import com.aemusic.feature.common.rememberPlaybackPager
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.playlist.PlaylistPicker
import com.aemusic.feature.playlist.PlaylistPickerModel
import com.aemusic.feature.settings.localized
import com.aemusic.playback.DEFAULT_QUEUE_PAGE_SIZE
import com.aemusic.playback.NightListeningState
import com.aemusic.playback.PlaybackUiState
import com.aemusic.playback.CdRotationState
import com.aemusic.playback.clampQueueWindow
import com.aemusic.playback.computeInitialQueueWindow
import com.aemusic.playback.ensureIndexInQueueWindow
import com.aemusic.playback.expandQueueWindowAll
import com.aemusic.playback.expandQueueWindowBackward
import com.aemusic.playback.expandQueueWindowForward
import com.aemusic.playback.queueItemLazyListIndex
import com.aemusic.playback.queueNextStepCount
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.SourceCandidate
import com.aemusic.provider.SourceSelectionEngine
import com.aemusic.provider.StreamQuality
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.lyrics.LyricsRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class PlayerSheet { Lyrics, Queue, Source, Night, Cover, Trim, More }

data class NowPlayingActions(
    val back: () -> Unit,
    val playPause: () -> Unit,
    val previous: () -> Unit,
    val next: () -> Unit,
    val selectTrack: (Int) -> Unit,
    val seek: (Long) -> Unit,
    val shuffle: (Boolean) -> Unit,
    val cycleRepeat: () -> Unit,
    val retry: () -> Unit,
    val removeFromQueue: (Int) -> Unit,
    val moveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    val changeQuality: (StreamQuality) -> Unit,
    val replaceCurrentTrack: (Track) -> Unit,
    val replaceCurrentSource: (SourceCandidate) -> Unit = { replaceCurrentTrack(it.track) },
    val playQueue: (List<Track>) -> Unit,
    val setTrackTrim: (Track, Long, Long?, Long?) -> Unit = { _, _, _, _ -> },
    val clearTrackTrim: (Track) -> Unit = {},
    val night: NightListeningActions = NightListeningActions(),
    val openNightSettings: () -> Unit = {},
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
fun NowPlayingScreen(
    state: PlaybackUiState,
    isFavorite: Boolean,
    isCachedOffline: Boolean = false,
    artworkModifier: @Composable (Track) -> Modifier = { Modifier },
    onToggleFavorite: () -> Unit,
    actions: NowPlayingActions,
    playlistPicker: PlaylistPickerModel,
    lyricsRepository: LyricsRepository,
    sourceSelectionEngine: SourceSelectionEngine,
    bilibiliProvider: BilibiliProvider,
    showSourceReplacementBadge: Boolean = true,
    cdArtworkEnabled: Boolean = false,
    longPressCoverPreviewEnabled: Boolean = false,
    queueDisplayPageSize: Int = DEFAULT_QUEUE_PAGE_SIZE,
    cdRotation: CdRotationState = CdRotationState(),
    nightState: NightListeningState = NightListeningState(),
    cacheContent: @Composable () -> Unit = {},
    sourceRevision: Long = 0L,
    playbackPosition: StateFlow<Long>? = null,
    coverArtRepository: CoverArtRepository? = null,
) {
    val track = state.currentTrack
    val canvas = LocalAeCanvasPalette.current
    if (track == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.Center) {
            AeStatePane(
                AeStatePaneState.Empty(localized("Nothing playing", "当前没有播放"), localized("Choose a song from your Library.", "请从曲库中选择一首歌曲。")),
                actionLabel = localized("Close", "关闭"), onAction = actions.back,
            )
        }
        return
    }
    var activeSheet by rememberSaveable { mutableStateOf<PlayerSheet?>(null) }
    var showPlaylistPicker by rememberSaveable { mutableStateOf(false) }
    var showUnfavoriteConfirm by remember { mutableStateOf(false) }
    var fullCoverPreviewTrack by remember { mutableStateOf<Track?>(null) }
    var lyricsVisible by rememberSaveable { mutableStateOf(false) }
    var landscapeRequested by rememberSaveable { mutableStateOf(false) }
    var quickControlsExpanded by rememberSaveable { mutableStateOf(false) }
    val quickControlState = rememberPlayerQuickControls()
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var touching by remember { mutableStateOf(false) }
    var dragging by remember(track.sourceId, track.id, state.currentIndex) { mutableStateOf(false) }
    var scrubFraction by remember(track.sourceId, track.id, state.currentIndex) { mutableFloatStateOf(0f) }
    val clock = playbackPosition?.collectAsStateWithLifecycle()
    val positionMs = { clock?.value ?: state.positionMs }
    val sliderValue = {
        when {
            dragging -> scrubFraction
            state.durationMs > 0 -> (positionMs().toDouble() / state.durationMs).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }
    }
    val context = LocalContext.current
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var exploring by remember { mutableStateOf(accessibility?.isTouchExplorationEnabled == true) }
    DisposableEffect(accessibility) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { exploring = it }
        accessibility?.addTouchExplorationStateChangeListener(listener)
        onDispose { accessibility?.removeTouchExplorationStateChangeListener(listener) }
    }
    val onInteraction: () -> Unit = { controlsVisible = true; interaction++ }
    val lyrics = rememberLyricsSession(track, lyricsRepository, lyricsVisible, sourceRevision)
    val (appearance, onAppearance) = rememberLyricsAppearance()
    val pager = rememberPlaybackPager(state, actions.selectTrack)
    val haptics = LocalAeHaptics.current
    var lastSettledPage by remember { mutableIntStateOf(pager.settledPage) }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != lastSettledPage) {
            if (pager.currentPage == pager.settledPage) haptics.perform(AeHapticEvent.LightClick)
            lastSettledPage = pager.settledPage
        }
    }
    val seekFinished: () -> Unit = {
        if (dragging) {
            seekPositionFromFraction(scrubFraction, state.durationMs)?.let(actions.seek)
            dragging = false
        }
    }
    val changeProgress: (Float) -> Unit = { value ->
        if (!dragging) onInteraction()
        dragging = true
        scrubFraction = value
    }
    val openSheet: (PlayerSheet) -> Unit = {
        onInteraction()
        if (it == PlayerSheet.Lyrics) lyricsVisible = true else activeSheet = it
    }
    val exitLyrics: () -> Unit = {
        onInteraction()
        landscapeRequested = false
        lyricsVisible = false
        lyrics.optionsOpen = false
        quickControlsExpanded = false
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().artworkBackdrop(canvas).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.any { it.pressed }
                    if (touching != pressed) {
                        touching = pressed
                        onInteraction()
                    }
                }
            }
        },
    ) {
        val twoPane = lyricsVisible && useLyricsTwoPane(maxWidth.value.toInt(), maxHeight.value.toInt(), landscapeRequested)
        val lyricScene = rememberReversibleTransition(lyricsVisible, "player-lyrics")
        val lyricsOwnBack = lyricsVisible && activeSheet == null && !showPlaylistPicker && !LocalBackBlocked.current
        val hasLyricOverlay = lyrics.optionsOpen || quickControlsExpanded
        ReversibleBackHandler(lyricScene, lyricsOwnBack && !twoPane && !hasLyricOverlay, false, exitLyrics)
        BackHandler(enabled = lyricsOwnBack && (twoPane || hasLyricOverlay)) {
            onInteraction()
            when {
                lyrics.optionsOpen -> lyrics.optionsOpen = false
                quickControlsExpanded -> quickControlsExpanded = false
                else -> exitLyrics()
            }
        }
        val landscape = maxWidth > maxHeight
        val canHide = shouldHidePlayerControls(twoPane && landscape, exploring, touching || dragging,
            activeSheet != null || showPlaylistPicker || lyrics.optionsOpen || state.error != null)
        LaunchedEffect(canHide, interaction, track.id, track.sourceId) {
            controlsVisible = true
            if (canHide) { delay(5_000); quickControlsExpanded = false; controlsVisible = false }
        }
        PlayerWindowMode(landscapeRequested, twoPane && landscape && !controlsVisible)
        val coverContent: @Composable (Modifier) -> Unit = { modifier ->
            val cdAngle = if (cdArtworkEnabled) rememberCdAngle(cdRotation) else null
            HorizontalPager(
                state = pager,
                modifier = modifier.playbackPagerSemantics(
                    state, actions.selectTrack,
                    onOpenPlayer = { onInteraction(); if (!twoPane) lyricsVisible = true },
                    onOpenLabel = if (twoPane) localized("Show playback controls", "显示播放控制") else localized("Show lyrics", "显示歌词"),
                ),
                key = { index ->
                    val item = state.queue.getOrNull(index)
                    if (item != null) "$index:${item.sourceId.value}:${item.id.value}" else "empty:$index"
                },
            ) { page ->
                val pageTrack = state.queue.getOrNull(page) ?: return@HorizontalPager
                val transition = if (page == state.currentIndex) artworkModifier(pageTrack) else Modifier
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val coverSize = minOf((maxWidth - AeSpacing.lg * 2).coerceAtLeast(0.dp), maxHeight, 500.dp)
                    val cover = rememberTrackArtworkPainter(context, pageTrack, targetPx = 960)
                    val orgState = LocalTrackOrganization.current
                    val pageTitle = pageTrack.effectiveTitle(orgState)
                    val coverShape = if (cdAngle != null) CircleShape else MaterialTheme.shapes.large
                    @OptIn(ExperimentalFoundationApi::class)
                    Box(
                        Modifier
                            .size(coverSize)
                            .then(transition)
                            .clip(coverShape)
                            .combinedClickable(
                                role = Role.Button,
                                onClickLabel = if (twoPane) localized("Show playback controls", "显示播放控制") else localized("Show lyrics", "显示歌词"),
                                onLongClickLabel = if (longPressCoverPreviewEnabled) localized("View full artwork", "查看完整封面") else null,
                                onClick = {
                                    onInteraction()
                                    if (!twoPane) lyricsVisible = true
                                },
                                onLongClick = if (longPressCoverPreviewEnabled) {
                                    {
                                        haptics.perform(AeHapticEvent.HeavyImpact)
                                        onInteraction()
                                        fullCoverPreviewTrack = pageTrack
                                    }
                                } else null,
                            ),
                    ) {
                        if (cdAngle != null) {
                            CdArtwork(cover, pageTitle, { if (page == state.currentIndex) cdAngle.floatValue else 0f }, Modifier.fillMaxSize())
                        } else {
                            AeArtwork(cover, null, fallbackKey = pageTitle, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        val lyricsContent: @Composable (Modifier) -> Unit = { modifier ->
            LyricsPanel(
                track, positionMs, actions.seek, lyricsRepository, lyrics, appearance, onAppearance,
                modifier = modifier, controlsVisible = controlsVisible || !twoPane,
                onInteraction = onInteraction,
                onBackToCover = if (twoPane) null else exitLyrics,
                onLandscape = if (twoPane) null else { { onInteraction(); landscapeRequested = true; lyricsVisible = true } },
            )
        }
        if (twoPane) {
            ImmersivePlayerContent(
                state, actions, sliderValue, changeProgress, seekFinished, controlsVisible, onInteraction, exitLyrics,
                openSheet, coverContent, lyricsContent, quickControlsExpanded,
                { onInteraction(); quickControlsExpanded = !quickControlsExpanded }, quickControlState,
                showSourceReplacementBadge = showSourceReplacementBadge,
            )
        } else {
            val enterOffset = with(LocalDensity.current) { 8.dp.roundToPx() }
            val lyricsPaneTitle = localized("Lyrics", "歌词")
            lyricScene.transition.AnimatedContent(
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val offset = if (targetState) enterOffset else -enterOffset
                    (fadeIn(tween(AeMotion.FadeMillis, delayMillis = 20)) +
                        slideInVertically(tween(AeMotion.StandardMillis)) { offset }) togetherWith
                        (fadeOut(tween(AeMotion.FastMillis)) +
                            slideOutVertically(tween(AeMotion.FadeMillis)) { -offset / 2 })
                },
            ) { showingLyrics ->
                val paneSemantics = when {
                    showingLyrics != lyricsVisible -> Modifier.routeOwnership(false)
                    showingLyrics -> Modifier.semantics { paneTitle = lyricsPaneTitle }
                    else -> Modifier
                }
                Box(Modifier.fillMaxSize().then(paneSemantics)) {
                    if (showingLyrics) {
                        lyricsContent(Modifier.fillMaxSize().safeDrawingPadding().imePadding())
                    } else {
                        EditorialPlayerContent(
                            state = state, nightState = nightState, isFavorite = isFavorite, isCachedOffline = isCachedOffline,
                            showSourceReplacementBadge = showSourceReplacementBadge,
                            progress = sliderValue, actions = actions,
                            onFavorite = {
                                if (isFavorite) showUnfavoriteConfirm = true else onToggleFavorite()
                            },
                            onAddToPlaylist = { showPlaylistPicker = true }, onProgressChange = changeProgress,
                            onSeekFinished = seekFinished, onSheet = openSheet, artwork = coverContent,
                            errorContent = { PlaybackErrorNotice(state, actions) { activeSheet = PlayerSheet.Source } },
                        )
                    }
                }
            }
        }
        activeSheet?.let { sheet ->
            AeModalBottomSheet(
                onDismissRequest = { activeSheet = null },
            ) {
                PlayerSheetContent(sheet, state, positionMs, actions, lyricsRepository, sourceSelectionEngine, bilibiliProvider,
                    coverArtRepository, nightState, queueDisplayPageSize, cacheContent, onOpenSheet = { activeSheet = it }) { activeSheet = null }
            }
        }
        if (showPlaylistPicker) {
            PlaylistPicker(playlists = playlistPicker.playlists, onDismiss = { showPlaylistPicker = false },
                onAdd = playlistPicker.onAdd, onCreateAndAdd = playlistPicker.onCreateAndAdd)
        }
        if (showUnfavoriteConfirm) {
            val targetTitle = (state.favoriteTargetTrack ?: track).effectiveTitle(LocalTrackOrganization.current)
            AlertDialog(
                onDismissRequest = { showUnfavoriteConfirm = false },
                title = { Text(localized("Remove from favorites?", "取消收藏这首歌？")) },
                text = {
                    Text(
                        localized(
                            "Remove \"$targetTitle\" from your liked songs?",
                            "确定将「$targetTitle」移出收藏歌曲吗？",
                        ),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showUnfavoriteConfirm = false
                        onToggleFavorite()
                    }) {
                        Text(localized("Remove", "取消收藏"))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showUnfavoriteConfirm = false }) {
                        Text(localized("Keep", "保留"))
                    }
                },
            )
        }
        fullCoverPreviewTrack?.let { previewTrack ->
            FullCoverArtworkDialog(
                track = previewTrack,
                onDismiss = { fullCoverPreviewTrack = null },
            )
        }
    }
}

@Composable
@Suppress("DEPRECATION")
private fun PlaybackErrorNotice(state: PlaybackUiState, actions: NowPlayingActions, onSource: () -> Unit) {
    val track = state.currentTrack ?: return
    if (state.error != null) {
        val (errorTitle, errorDetail) = friendlyErrorMessage(state.error)
        val clipboardManager = LocalClipboardManager.current
        val context = LocalContext.current
        val copiedToastText = localized("Diagnostic log copied", "已复制诊断日志到剪贴板")
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.90f),
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = AeSpacing.xs),
        ) {
            Column(
                modifier = Modifier.padding(AeSpacing.md),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                ) {
                    Icon(AeIcons.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(errorTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                Text(errorDetail, style = MaterialTheme.typography.bodySmall)
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = AeSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                ) {
                    Button(
                        onClick = actions.retry,
                        shape = CircleShape,
                    ) {
                        Text(localized("Retry", "重试"))
                    }
                    if (track.sourceId.value != "local") {
                        OutlinedButton(
                            onClick = onSource,
                            shape = CircleShape,
                        ) {
                            Text(localized("Source", "换源"))
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val diagnosticText = buildString {
                                appendLine("【AeMusic 播放诊断日志】")
                                appendLine("歌曲: ${track.title}")
                                appendLine("艺人: ${track.artistLabel("未知艺人")}")
                                appendLine("来源: ${track.sourceId.value} (ID: ${track.id.value})")
                                appendLine("错误代码: ${state.error}")
                                state.technicalInfo?.let {
                                    appendLine("解析源: ${it.source}")
                                    appendLine("码率: ${it.bitrate?.let { b -> "${b / 1000} kbps" } ?: "未知"}")
                                    appendLine("媒体类型: ${it.mimeType ?: "未知"}")
                                    appendLine("替换音源: ${it.replacementSource ?: "无"}")
                                }
                                val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                                appendLine("记录时间: $timeStr")
                            }
                            clipboardManager.setText(AnnotatedString(diagnosticText))
                            Toast.makeText(context, copiedToastText, Toast.LENGTH_SHORT).show()
                        },
                        shape = CircleShape,
                    ) {
                        Text(localized("Copy Log", "复制日志"))
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerSheetContent(
    sheet: PlayerSheet,
    state: PlaybackUiState,
    positionMs: () -> Long,
    actions: NowPlayingActions,
    lyricsRepository: LyricsRepository,
    sourceSelectionEngine: SourceSelectionEngine,
    bilibiliProvider: BilibiliProvider,
    coverArtRepository: CoverArtRepository?,
    nightState: NightListeningState,
    queueDisplayPageSize: Int,
    cacheContent: @Composable () -> Unit,
    onOpenSheet: (PlayerSheet) -> Unit,
    onDismiss: () -> Unit,
) {
    val track = state.currentTrack ?: return
    val scroll = rememberScrollState()
    val originalSource = (state.originalTrack ?: track).sourceId.value
    val activeSource = state.technicalInfo?.replacementSource ?: track.sourceId.value
    val contentModifier = Modifier
        .fillMaxWidth()
        .then(if (sheet == PlayerSheet.Night || sheet == PlayerSheet.More) Modifier.verticalScroll(scroll) else Modifier)
        .padding(horizontal = AeSpacing.lg, vertical = AeSpacing.md)
    Column(contentModifier, verticalArrangement = Arrangement.spacedBy(AeSpacing.md)) {
        when (sheet) {
            PlayerSheet.Night -> {
                CompactNightListeningControls(
                    state = nightState,
                    actions = actions.night,
                    onOpenFullSettings = {
                        onDismiss()
                        actions.openNightSettings()
                    },
                )
            }
            PlayerSheet.Lyrics -> key(track.sourceId.value, track.id.value) {
                LyricsSearchPane(track, positionMs, actions.seek, lyricsRepository)
            }
            PlayerSheet.Source -> key(track.sourceId.value, track.id.value) {
                SourceSelectionPane(track, originalSource, activeSource, sourceSelectionEngine, quality = state.preferredQuality) { candidate ->
                    actions.replaceCurrentSource(candidate)
                    onDismiss()
                }
            }
            PlayerSheet.Cover -> key(track.sourceId.value, track.id.value) {
                if (coverArtRepository != null) {
                    CoverPickerPane(
                        track = track,
                        repository = coverArtRepository,
                        currentOverrideUrl = coverArtRepository.overrideUrl(track),
                        onSelectCover = { url ->
                            coverArtRepository.setOverride(track, url)
                            onDismiss()
                        },
                        onResetCover = {
                            coverArtRepository.clearOverride(track)
                            onDismiss()
                        },
                    )
                }
            }
            PlayerSheet.Trim -> key(track.sourceId.value, track.id.value) {
                val trimOrgState = LocalTrackOrganization.current
                val existingTrim = trimOrgState.trimFor(track)
                val trimDuration = state.durationMs.takeIf { it > 0L } ?: track.duration.milliseconds
                TrackTrimPane(
                    track = track,
                    initialTrim = existingTrim,
                    durationMs = trimDuration,
                    isCurrentTrack = true,
                    currentPositionMs = positionMs(),
                    onSeekCurrent = actions.seek,
                    onSave = { startMs, endMs ->
                        actions.setTrackTrim(track, startMs, endMs, trimDuration.takeIf { it > 0L })
                    },
                    onClear = { actions.clearTrackTrim(track) },
                    onCancel = onDismiss,
                )
            }
            PlayerSheet.Queue -> {
                var queueWindow by remember(queueDisplayPageSize) {
                    mutableStateOf(
                        computeInitialQueueWindow(
                            totalCount = state.queue.size,
                            currentIndex = state.currentIndex,
                            pageSize = queueDisplayPageSize,
                        ),
                    )
                }
                var lastQueueSize by remember { mutableIntStateOf(state.queue.size) }
                LaunchedEffect(state.queue.size, queueDisplayPageSize) {
                    val delta = kotlin.math.abs(state.queue.size - lastQueueSize)
                    queueWindow = if (lastQueueSize == 0 || delta > 2) {
                        computeInitialQueueWindow(state.queue.size, state.currentIndex, queueDisplayPageSize)
                    } else {
                        clampQueueWindow(queueWindow, state.queue.size, state.currentIndex, queueDisplayPageSize)
                    }
                    lastQueueSize = state.queue.size
                }
                val activeWindow = remember(queueWindow, state.queue.size, state.currentIndex, queueDisplayPageSize) {
                    clampQueueWindow(queueWindow, state.queue.size, state.currentIndex, queueDisplayPageSize)
                }
                val initialScrollIdx = remember(queueDisplayPageSize) {
                    queueItemLazyListIndex(state.currentIndex, activeWindow, headerItemCount = 0) ?: 0
                }
                val queueListState = rememberLazyListState(initialFirstVisibleItemIndex = initialScrollIdx)
                val queueScope = rememberCoroutineScope()
                var pendingLocateIdx by remember { mutableStateOf<Int?>(null) }
                LaunchedEffect(pendingLocateIdx, activeWindow) {
                    val targetQueueIdx = pendingLocateIdx ?: return@LaunchedEffect
                    val listIdx = queueItemLazyListIndex(targetQueueIdx, activeWindow, headerItemCount = 0)
                    if (listIdx != null) {
                        pendingLocateIdx = null
                        scrollToLocatedTrack(queueListState, listIdx)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(localized("Queue · ${state.queue.size}", "播放队列 · ${state.queue.size}"), style = MaterialTheme.typography.headlineSmall)
                        if (activeWindow.isWindowed) {
                            Text(
                                text = localized(
                                    "Showing ${activeWindow.startIndex + 1}–${activeWindow.endExclusive} of ${state.queue.size}",
                                    "当前显示第 ${activeWindow.startIndex + 1}–${activeWindow.endExclusive} 首 / 共 ${state.queue.size} 首",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.currentIndex in state.queue.indices && activeWindow.isWindowed) {
                        TextButton(
                            onClick = {
                                val target = state.currentIndex
                                if (target in activeWindow) {
                                    queueItemLazyListIndex(target, activeWindow, headerItemCount = 0)?.let { idx ->
                                        queueScope.launch { scrollToLocatedTrack(queueListState, idx) }
                                    }
                                } else {
                                    queueWindow = ensureIndexInQueueWindow(activeWindow, target, queueDisplayPageSize)
                                    pendingLocateIdx = target
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = localized("Locate", "定位当前"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    state = queueListState,
                    contentPadding = PaddingValues(bottom = AeSpacing.xl),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (activeWindow.hasPrevious) {
                        item(key = "player-queue-load-prev") {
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
                                    { queueWindow = expandQueueWindowAll(state.queue.size) }
                                } else null,
                            )
                        }
                    }
                    items(
                        count = activeWindow.visibleCount,
                        key = { offset ->
                            val realIndex = activeWindow.startIndex + offset
                            val item = state.queue[realIndex]
                            "queue:$realIndex:${item.sourceId.value}:${item.id.value}"
                        },
                    ) { offset ->
                        val index = activeWindow.startIndex + offset
                        val item = state.queue[index]
                        val status = queueItemStatus(index, state.currentIndex, state.isPlaying, state.isBuffering)
                        AeTrackRow(
                            title = item.effectiveTitle(LocalTrackOrganization.current),
                            metadata = item.artistLabel(localized("Unknown artist", "未知艺人")),
                            onClick = {
                                if (index != state.currentIndex) actions.selectTrack(index)
                                onDismiss()
                            },
                            artwork = rememberTrackArtworkPainter(LocalContext.current, item),
                            isCurrent = status != null,
                            isPlaying = status == QueueItemStatus.Playing,
                            isBuffering = status == QueueItemStatus.Buffering,
                            leadingBadge = "%02d".format(index + 1),
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (state.queue.size > 1) {
                                        if (index > 0) {
                                            IconButton(
                                                onClick = {
                                                    actions.moveQueueItem(index, index - 1)
                                                    if (index - 1 !in activeWindow) {
                                                        queueWindow = ensureIndexInQueueWindow(activeWindow, index - 1, queueDisplayPageSize)
                                                    }
                                                },
                                                modifier = Modifier.size(34.dp),
                                            ) {
                                                Icon(AeIcons.Up, localized("Move up", "上移"), modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        if (index < state.queue.lastIndex) {
                                            IconButton(
                                                onClick = {
                                                    actions.moveQueueItem(index, index + 1)
                                                    if (index + 1 !in activeWindow) {
                                                        queueWindow = ensureIndexInQueueWindow(activeWindow, index + 1, queueDisplayPageSize)
                                                    }
                                                },
                                                modifier = Modifier.size(34.dp),
                                            ) {
                                                Icon(AeIcons.Down, localized("Move down", "下移"), modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                    if (status != null) {
                                        Text(
                                            when (status) {
                                                QueueItemStatus.Playing -> localized("Playing", "播放中")
                                                QueueItemStatus.Paused -> localized("Paused", "已暂停")
                                                QueueItemStatus.Buffering -> localized("Buffering", "缓冲中")
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(end = AeSpacing.xs),
                                        )
                                    } else {
                                        IconButton(onClick = { actions.removeFromQueue(index) }) {
                                            Icon(AeIcons.Delete, localized("Remove from queue", "从队列移除"))
                                        }
                                    }
                                }
                            },
                        )
                    }
                    if (activeWindow.hasMore) {
                        item(key = "player-queue-load-more") {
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
                                    { queueWindow = expandQueueWindowAll(state.queue.size) }
                                } else null,
                            )
                        }
                    }
                }
            }
            PlayerSheet.More -> {
                val orgState = LocalTrackOrganization.current
                val existingTrim = orgState.trimFor(track)
                Text(track.effectiveTitle(orgState), style = MaterialTheme.typography.titleLarge)
                Text(track.artistLabel(localized("Unknown artist", "未知艺人")), color = MaterialTheme.colorScheme.onSurfaceVariant)
                val info = state.technicalInfo
                DetailLine(localized("Source", "来源"), sourceLabel(originalSource))
                if (originalSource != activeSource) {
                    DetailLine(
                        localized("Playing via", "实际播放源"),
                        if (info?.replacementSuspectedNonOriginal == true) {
                            "${sourceLabel(activeSource)} · " + localized("Suspected alt", "疑似非原版")
                        } else {
                            sourceLabel(activeSource)
                        },
                    )
                }
                track.album?.title?.let { DetailLine(localized("Album", "专辑"), it) }
                DetailLine(localized("Duration", "时长"), formatTime(track.duration.milliseconds))
                info?.qualityLabel?.let { DetailLine(localized("Quality", "音质"), it) }
                info?.bitrate?.takeIf { it > 0 }?.let { DetailLine(localized("Source bitrate", "来源码率"), "${it / 1_000} kbps") }
                info?.codec?.let { DetailLine(localized("Codec", "编码"), it) }
                info?.mimeType?.let { DetailLine(localized("Media type", "媒体类型"), it) }
                if (nightState.loudnessNormalizationEnabled) {
                    val loudnessLabel = info?.staticReplayGainDb?.let { db ->
                        String.format(Locale.ROOT, "ReplayGain / R128 (%+.1f dB)", db)
                    } ?: localized("PCM16 dynamic balance", "PCM16 动态均衡")
                    DetailLine(localized("Loudness", "响度均衡"), loudnessLabel)
                }
                info?.cacheFallbackReason?.let {
                    Text(cacheFallbackLabel(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (track.sourceId.value != "local") {
                    DetailLine(localized("Requested quality", "目标音质"), qualityLabel(state.preferredQuality))
                    Text(localized("Preferred quality", "首选音质"), style = MaterialTheme.typography.titleMedium)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScrollBoundary()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                    ) {
                        StreamQuality.entries.forEach { quality ->
                            FilterChip(
                                selected = state.preferredQuality == quality,
                                onClick = { actions.changeQuality(quality) },
                                shape = CircleShape,
                                label = { Text(qualityLabel(quality)) },
                            )
                        }
                    }
                    Text(
                        localized(
                            "Changing quality re-resolves the current stream and keeps the current position when possible.",
                            "切换音质会重新解析当前音频，并尽量保持当前进度。",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                cacheContent()

                OutlinedButton(
                    onClick = { onOpenSheet(PlayerSheet.Trim) },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(AeIcons.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (existingTrim == null) {
                            localized("Skip intro & outro", "跳过片头片尾")
                        } else {
                            localized(
                                "Skip intro & outro (${formatTrimSummary(existingTrim, state.durationMs)})",
                                "跳过片头片尾 (${formatTrimSummary(existingTrim, state.durationMs)})",
                            )
                        },
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }

                if (coverArtRepository != null) {
                    val hasCoverOverride = coverArtRepository.overrideUrl(track) != null
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        OutlinedButton(
                            onClick = { onOpenSheet(PlayerSheet.Cover) },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(AeIcons.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                localized("Change cover", "更换封面"),
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                        if (hasCoverOverride) {
                            OutlinedButton(
                                onClick = {
                                    coverArtRepository.clearOverride(track)
                                    onDismiss()
                                },
                                shape = CircleShape,
                            ) {
                                Text(localized("Reset cover", "恢复默认"))
                            }
                        }
                    }
                }

                if (track.sourceId == BilibiliProvider.SOURCE) {
                    BilibiliPartsPane(track, bilibiliProvider) { tracks ->
                        actions.playQueue(tracks)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun BilibiliPartsPane(track: Track, provider: BilibiliProvider, onPlayAll: (List<Track>) -> Unit) {
    var loading by remember(track.id) { mutableStateOf(false) }
    var parts by remember(track.id) { mutableStateOf(emptyList<Track>()) }
    var checked by remember(track.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Button(
        enabled = !loading,
        shape = CircleShape,
        onClick = {
            loading = true
            scope.launch {
                val reference = track.playbackRef as? com.aemusic.core.model.PlaybackReference.Provider
                val result = reference?.let { provider.collection(it.mediaId) }
                parts = (result as? ProviderResult.Success)?.value?.let(provider::tracks).orEmpty()
                checked = true
                loading = false
            }
        },
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else Text(localized("Check video parts", "检测视频分P"))
    }
    if (checked && parts.size <= 1) {
        Text(
            localized("This video has no multi-part music queue.", "当前视频没有可展开的多分P队列。"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (parts.size > 1) {
        Text(localized("${parts.size} parts detected", "检测到 ${parts.size} 个分P"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Button(onClick = { onPlayAll(parts) }, shape = CircleShape) {
            Text(localized("Play all parts", "播放全部分P"))
        }
        parts.take(20).forEachIndexed { index, part ->
            Text("P${index + 1} · ${part.title}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (parts.size > 20) {
            Text(
                localized("${parts.size - 20} more parts will be added to the queue.", "其余 ${parts.size - 20} 个分P会一并加入队列。"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal enum class QueueItemStatus { Playing, Paused, Buffering }

@Composable
internal fun cacheFallbackLabel(reason: ProviderFailure): String = when (reason) {
    is ProviderFailure.Network -> localized("Network unavailable · playing full cache", "网络不可用 · 正在播放完整缓存")
    is ProviderFailure.Authentication -> localized("Online sign-in expired · playing full cache", "在线登录已失效 · 正在播放完整缓存")
    is ProviderFailure.RateLimited -> localized("Online source rate limited · playing full cache", "在线音源暂时限流 · 正在播放完整缓存")
    is ProviderFailure.Unavailable -> localized("Online source unavailable · playing full cache", "在线音源不可用 · 正在播放完整缓存")
    is ProviderFailure.Parse -> localized("Online response could not be parsed · playing full cache", "音源响应无法解析 · 正在播放完整缓存")
}

internal fun queueItemStatus(index: Int, currentIndex: Int, playing: Boolean, buffering: Boolean): QueueItemStatus? = when {
    index != currentIndex -> null
    buffering -> QueueItemStatus.Buffering
    playing -> QueueItemStatus.Playing
    else -> QueueItemStatus.Paused
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
        Text(label, Modifier.weight(0.34f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.66f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun sourceLabel(id: String) = when (id) {
    "local" -> localized("Local music", "本地音乐")
    "netease" -> localized("NetEase", "网易云音乐")
    "qq" -> localized("QQ Music", "QQ 音乐")
    "migu" -> localized("Migu Music", "咪咕音乐")
    "bilibili" -> localized("Bilibili", "哔哩哔哩")
    "kuwo" -> localized("Kuwo", "酷我音乐")
    "navidrome" -> "Navidrome"
    "webdav" -> "WebDAV"
    else -> id
}

@Composable
private fun qualityLabel(quality: StreamQuality) = when (quality) {
    StreamQuality.Auto -> localized("Auto", "自动")
    StreamQuality.Standard -> localized("Standard", "标准")
    StreamQuality.High -> localized("High", "高音质")
    StreamQuality.Lossless -> localized("Lossless", "无损优先")
}

internal fun formatTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1_000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

internal fun seekPositionFromFraction(fraction: Float, durationMs: Long): Long? {
    if (!fraction.isFinite() || durationMs <= 0) return null
    return (fraction.coerceIn(0f, 1f) * durationMs).toLong().coerceIn(0, durationMs)
}

@Composable
internal fun friendlyErrorMessage(error: String?): Pair<String, String> {
    if (error == null) return "" to ""
    return when {
        error.contains("403") || error.contains("BAD_HTTP_STATUS") ->
            localized("Audio source access restricted (403)", "音源访问受限或鉴权失效 (403)") to
                localized("The audio stream could not be loaded. Try switching source or retry.", "当前播放链接无法访问 (HTTP 403 Forbidden)，防盗链或链接过期，可尝试换源。")
        error.contains("NETWORK") || error.contains("TIMEOUT") || error.contains("IO_") ->
            localized("Network timeout", "网络连接不稳定") to
                localized("Audio request timed out. Please check your internet connection.", "请求音频流超时，请检查网络连接后重试。")
        error.contains("PARSING") || error.contains("DECODER") || error.contains("MALFORMED") ->
            localized("Decoding error", "音频流解析失败") to
                localized("Unable to parse audio stream. The format may be unsupported.", "音频编码异常或格式不受支持。")
        error.contains("UNSUPPORTED") ->
            localized("Format unsupported", "暂不支持该格式") to
                localized("Audio format or DRM protection is not supported.", "该歌曲格式或加密方式暂时无法解码。")
        else ->
            localized("Playback exception", "播放遇到问题") to
                localized("Error code: $error", "错误代码: $error")
    }
}

@Composable
private fun FullCoverArtworkDialog(
    track: Track,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val coverOverrides = LocalCoverOverrides.current
    val orgState = LocalTrackOrganization.current
    val displayTitle = track.effectiveTitle(orgState)
    val painter = rememberTrackArtworkPainter(context, track, targetPx = 1600)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val savedMsg = localized("Original cover saved to gallery", "已保存原图到相册")
    val failedMsg = localized("Failed to save original cover", "原图保存失败或暂无可保存图片")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .clickable(onClick = onDismiss),
        ) {
            if (painter != null) {
                Image(
                    painter = painter,
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 72.dp)
                        .align(Alignment.Center),
                )
            } else {
                Text(
                    text = localized("No artwork available", "当前歌曲暂无封面图"),
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 32.dp, start = 20.dp, end = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
            ) {
                if (painter != null) {
                    Button(
                        onClick = {
                            if (saving) return@Button
                            saving = true
                            scope.launch {
                                val ok = saveArtworkToGallery(context, track, coverOverrides, orgState)
                                saving = false
                                Toast.makeText(context, if (ok) savedMsg else failedMsg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = !saving,
                        shape = CircleShape,
                    ) {
                        if (saving) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(localized("Save original", "保存原图"))
                        }
                    }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                ) {
                    Text(localized("Close", "关闭"), color = Color.White)
                }
            }
        }
    }
}

private const val MAX_COVER_SAVE_BYTES = 20 * 1024 * 1024

private fun detectImageFormat(bytes: ByteArray): Pair<String, String> = when {
    bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png" to "png"
    bytes.size >= 12 &&
        bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
        bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
        bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "image/webp" to "webp"
    else -> "image/jpeg" to "jpg"
}

private suspend fun saveArtworkToGallery(
    context: Context,
    track: Track,
    coverOverrides: Map<TrackKey, String>,
    orgState: TrackOrganizationState,
): Boolean = withContext(Dispatchers.IO) {
    val ref = track.effectiveArtwork(coverOverrides, orgState)
    val bytes: ByteArray? = when (ref) {
        is ArtworkRef.Reference -> loadReferenceBytes(context, ref.key)
        ArtworkRef.Missing -> null
    }
    if (bytes == null || bytes.isEmpty()) return@withContext false

    val (mimeType, extension) = detectImageFormat(bytes)
    val safeTitle = track.effectiveTitle(orgState)
        .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
        .trim()
        .take(40)
        .ifBlank { "cover" }
    val filename = "AeMusic_${safeTitle}_${System.currentTimeMillis()}.$extension"

    return@withContext runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AeMusic")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { out -> out.write(bytes) } ?: return@runCatching false
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
            val targetDir = File(baseDir, "AeMusic").apply { mkdirs() }
            val outFile = File(targetDir, filename)
            outFile.writeBytes(bytes)
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            true
        }
    }.getOrDefault(false)
}

private fun loadReferenceBytes(context: Context, key: String): ByteArray? = runCatching {
    when {
        key.startsWith("http://", ignoreCase = true) || key.startsWith("https://", ignoreCase = true) -> {
            var currentUrl = URL(key)
            repeat(4) {
                val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AeMusic/0.3")
                    if (currentUrl.host.contains("hdslb.com", ignoreCase = true) ||
                        currentUrl.host.contains("bilibili.com", ignoreCase = true)
                    ) {
                        setRequestProperty("Referer", "https://www.bilibili.com/")
                    }
                }
                try {
                    val code = conn.responseCode
                    if (code in 300..308 && code != 304) {
                        val location = conn.getHeaderField("Location") ?: return@runCatching null
                        val nextUrl = URL(currentUrl, location)
                        if (currentUrl.protocol.equals("https", true) && nextUrl.protocol.equals("http", true)) {
                            return@runCatching null
                        }
                        currentUrl = nextUrl
                    } else if (code in 200..299) {
                        val declared = conn.contentLengthLong
                        if (declared > MAX_COVER_SAVE_BYTES) return@runCatching null
                        return@runCatching conn.inputStream.use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            var total = 0
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                total += read
                                if (total > MAX_COVER_SAVE_BYTES) return@use null
                                out.write(buf, 0, read)
                            }
                            out.toByteArray()
                        }
                    } else {
                        return@runCatching null
                    }
                } finally {
                    conn.disconnect()
                }
            }
            null
        }
        key.startsWith("file://", ignoreCase = true) -> {
            val file = File(URI(key))
            if (file.isFile && file.length() in 1L..MAX_COVER_SAVE_BYTES.toLong()) file.readBytes() else null
        }
        else -> context.contentResolver.openInputStream(key.toUri())?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > MAX_COVER_SAVE_BYTES) return@use null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }
}.getOrNull()
