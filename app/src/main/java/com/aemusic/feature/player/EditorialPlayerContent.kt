package com.aemusic.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.model.PlaybackReference
import com.aemusic.design.component.AeFavoriteButton
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.settings.localized
import com.aemusic.playback.AeRepeatMode
import com.aemusic.playback.NightListeningState
import com.aemusic.playback.PlaybackUiState

/** Presentation only: the screen owns gestures, sheets and playback callbacks. */
@Composable
internal fun EditorialPlayerContent(
    state: PlaybackUiState,
    nightState: NightListeningState,
    isFavorite: Boolean,
    isCachedOffline: Boolean,
    showSourceReplacementBadge: Boolean,
    progress: () -> Float,
    actions: NowPlayingActions,
    onFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onProgressChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onSheet: (PlayerSheet) -> Unit,
    artwork: @Composable (Modifier) -> Unit,
    errorContent: @Composable () -> Unit,
    minimumArtworkHeight: Dp = 120.dp,
) {
    val canvas = LocalAeCanvasPalette.current
    val textPrimary = canvas.content.takeUnless { it == Color.Unspecified } ?: MaterialTheme.colorScheme.onBackground
    val textVariant = canvas.contentVariant.takeUnless { it == Color.Unspecified } ?: MaterialTheme.colorScheme.onSurfaceVariant

    val details: @Composable () -> Unit = {
        PlayerDetails(
            state = state,
            nightState = nightState,
            isFavorite = isFavorite,
            isCachedOffline = isCachedOffline,
            showSourceReplacementBadge = showSourceReplacementBadge,
            progress = progress,
            textPrimary = textPrimary,
            textVariant = textVariant,
            actions = actions,
            onFavorite = onFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onProgressChange = onProgressChange,
            onSeekFinished = onSeekFinished,
            onSheet = onSheet,
            errorContent = errorContent,
        )
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val haptics = LocalAeHaptics.current
        val twoColumns = maxWidth >= 600.dp && maxWidth > maxHeight
        val landscapeCover = minOf((maxWidth - 72.dp) / 2, (maxHeight - 72.dp).coerceAtLeast(64.dp), 320.dp)
        Column(
            Modifier
                .fillMaxSize(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AeSpacing.lg)
                    .padding(top = AeSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    haptics.perform(AeHapticEvent.LightClick)
                    actions.back()
                }) {
                    Icon(AeIcons.Down, localized("Close player", "关闭播放器"), tint = textPrimary)
                }
                val playingStatus = when {
                    state.isBuffering -> localized("Buffering", "缓冲中")
                    state.isPlaying -> localized("Now playing", "正在播放")
                    else -> localized("Paused", "已暂停")
                }
                Text(
                    text = playingStatus,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    letterSpacing = 0.6.sp,
                    color = textVariant,
                )
                IconButton(onClick = {
                    haptics.perform(AeHapticEvent.LightClick)
                    onSheet(PlayerSheet.More)
                }) {
                    Icon(AeIcons.More, localized("More actions", "更多操作"), tint = textPrimary)
                }
            }

            if (twoColumns) {
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = AeSpacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        artwork(Modifier.fillMaxWidth().height(landscapeCover))
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = AeSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
                    ) {
                        details()
                    }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    PortraitPlayerLayout(
                        viewportHeight = maxHeight,
                        artwork = artwork,
                        details = details,
                        minimumArtworkHeight = minimumArtworkHeight,
                    )
                }
            }
        }
    }
}

@Composable
private fun PortraitPlayerLayout(
    viewportHeight: androidx.compose.ui.unit.Dp,
    artwork: @Composable (Modifier) -> Unit,
    details: @Composable () -> Unit,
    minimumArtworkHeight: Dp,
) {
    Layout(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        content = {
            Box(Modifier.fillMaxWidth()) { artwork(Modifier.fillMaxSize()) }
            Box { details() }
        },
    ) { measurables, constraints ->
        val sidePadding = AeSpacing.lg.roundToPx()
        val gap = AeSpacing.md.roundToPx()
        val bottomPadding = AeSpacing.xs.roundToPx()
        val detailsWidth = (constraints.maxWidth - sidePadding * 2).coerceIn(0, 480.dp.roundToPx())
        val measuredDetails = measurables[1].measure(Constraints.fixedWidth(detailsWidth))
        val geometry = portraitPlayerGeometry(
            viewportHeight = viewportHeight.roundToPx(),
            detailsHeight = measuredDetails.height,
            minimumArtworkHeight = minimumArtworkHeight.roundToPx(),
            gap = gap,
            bottomPadding = bottomPadding,
        )
        val measuredArtwork = measurables[0].measure(Constraints.fixed(constraints.maxWidth, geometry.artworkHeight))
        layout(constraints.maxWidth, geometry.height) {
            measuredArtwork.placeRelative(0, 0)
            measuredDetails.placeRelative((constraints.maxWidth - measuredDetails.width) / 2, geometry.detailsTop)
        }
    }
}

internal data class PortraitPlayerGeometry(val height: Int, val artworkHeight: Int, val detailsTop: Int)

internal fun portraitPlayerGeometry(
    viewportHeight: Int,
    detailsHeight: Int,
    minimumArtworkHeight: Int,
    gap: Int,
    bottomPadding: Int,
): PortraitPlayerGeometry {
    val height = maxOf(viewportHeight, detailsHeight + minimumArtworkHeight + gap + bottomPadding)
    val artworkHeight = height - detailsHeight - gap - bottomPadding
    return PortraitPlayerGeometry(height, artworkHeight, artworkHeight + gap)
}

@Composable
private fun PlayerDetails(
    state: PlaybackUiState,
    nightState: NightListeningState,
    isFavorite: Boolean,
    isCachedOffline: Boolean,
    showSourceReplacementBadge: Boolean,
    progress: () -> Float,
    textPrimary: Color,
    textVariant: Color,
    actions: NowPlayingActions,
    onFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onProgressChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onSheet: (PlayerSheet) -> Unit,
    errorContent: @Composable () -> Unit,
) {
    val track = state.currentTrack ?: return
    val nightActive = nightState.enabled || nightState.timer.active
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val titleStyle = if (maxWidth < 260.dp) {
                    MaterialTheme.typography.headlineSmall
                } else {
                    MaterialTheme.typography.headlineMedium
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AeSpacing.xxs)) {
                    Text(
                        track.effectiveTitle(LocalTrackOrganization.current),
                        style = titleStyle,
                        color = textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(
                            track.artistLabel(localized("Unknown artist", "未知艺人")),
                            track.album?.title?.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = textVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (showSourceReplacementBadge) {
                        SourceReplacementBadge(state)
                    }
                    if (isCachedOffline || track.playbackRef is PlaybackReference.Local) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xxs),
                        ) {
                            Icon(AeIcons.Check, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.tertiary)
                            Text(
                                if (track.playbackRef is PlaybackReference.Local) {
                                    localized("On this device", "设备上的音乐")
                                } else {
                                    localized("Available offline", "已完整缓存 · 可离线播放")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = textVariant,
                            )
                        }
                    }
                    state.technicalInfo?.cacheFallbackReason?.let { reason ->
                        Text(
                            cacheFallbackLabel(reason),
                            style = MaterialTheme.typography.labelMedium,
                            color = textVariant,
                        )
                    }
                }
            }
            AeFavoriteButton(
                isFavorite = isFavorite,
                contentDescription = localized("Favorite", "收藏"),
                addToPlaylistDescription = localized("Add to playlist", "添加到歌单"),
                onClick = onFavorite,
                onLongClick = onAddToPlaylist,
            )
        }

        PlayerSeekBar(progress, state.durationMs, textVariant, onProgressChange, onSeekFinished)
        PlayerTransport(state, textPrimary, textVariant, actions)
        errorContent()
        PlayerUtilities(nightActive, onSheet)
    }
}

@Composable
private fun PlayerSeekBar(
    readProgress: () -> Float,
    durationMs: Long,
    textVariant: Color,
    onProgressChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
) {
    val haptics = LocalAeHaptics.current
    val seekDescription = localized("Playback position", "播放进度")
    val progress = readProgress()
    Column {
        Slider(
            value = progress.coerceIn(0f, 1f),
            onValueChange = { next ->
                haptics.onSliderMove(next)
                onProgressChange(next)
            },
            onValueChangeFinished = {
                haptics.resetSliderTracking()
                haptics.perform(AeHapticEvent.ConfirmClick)
                onSeekFinished()
            },
            enabled = durationMs > 0,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = seekDescription },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                formatPlayerTime((progress * durationMs).toLong()),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = textVariant,
            )
            Text(
                if (durationMs > 0) formatPlayerTime(durationMs) else "–:––",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = textVariant,
            )
        }
    }
}

@Composable
private fun PlayerUtilities(nightActive: Boolean, onSheet: (PlayerSheet) -> Unit) {
    val entries = listOf(
        Triple(PlayerSheet.Source, localized("Source", "音源"), AeIcons.Search),
        Triple(PlayerSheet.Night, localized("Night", "夜间"), AeIcons.Night),
        Triple(PlayerSheet.Queue, localized("Queue", "队列"), AeIcons.Queue),
    )
    val haptics = LocalAeHaptics.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val labelWidth = entries.maxOf { (_, label, _) -> measurer.measure(label, style).size.width }
    val minCellWidth = maxOf(48.dp, with(LocalDensity.current) { labelWidth.toDp() } + 32.dp)
    AeSurface(
        role = AeSurfaceRole.Raised,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(4.dp)) {
            val columns = (maxWidth / minCellWidth).toInt().coerceIn(1, entries.size)
            Column {
                entries.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth()) {
                        group.forEach { (sheet, label, icon) ->
                            PlayerUtility(
                                label, icon, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f),
                                active = sheet == PlayerSheet.Night && nightActive,
                            ) {
                                haptics.perform(AeHapticEvent.LightClick)
                                onSheet(sheet)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerTransport(
    state: PlaybackUiState,
    textPrimary: Color,
    textVariant: Color,
    actions: NowPlayingActions,
) {
    val haptics = LocalAeHaptics.current
    val bufferingLabel = localized("Buffering", "缓冲中")
    val playDescription = if (state.isPlaying || state.isBuffering) localized("Pause", "暂停") else localized("Play", "播放")
    val repeatDescription = when (state.repeatMode) {
        AeRepeatMode.Off -> localized("Repeat off", "关闭循环")
        AeRepeatMode.All -> localized("Repeat all", "列表循环")
        AeRepeatMode.One -> localized("Repeat one", "单曲循环")
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconToggleButton(
            checked = state.shuffleEnabled,
            onCheckedChange = { enabled ->
                haptics.perform(AeHapticEvent.ToggleSwitch)
                actions.shuffle(enabled)
            },
        ) {
            Icon(
                AeIcons.Shuffle,
                localized("Shuffle", "随机播放"),
                tint = if (state.shuffleEnabled) MaterialTheme.colorScheme.primary else textVariant,
            )
        }
        IconButton(
            onClick = {
                haptics.perform(AeHapticEvent.ConfirmClick)
                actions.previous()
            },
            modifier = Modifier.size(50.dp),
        ) {
            Icon(AeIcons.Previous, localized("Previous", "上一曲"), Modifier.size(24.dp), tint = textPrimary)
        }
        FilledIconButton(
            onClick = {
                haptics.perform(AeHapticEvent.ConfirmClick)
                actions.playPause()
            },
            modifier = Modifier
                .size(68.dp)
                .semantics {
                    contentDescription = playDescription
                    if (state.isBuffering) stateDescription = bufferingLabel
                },
            shape = CircleShape,
        ) {
            if (state.isBuffering) {
                CircularProgressIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
            } else {
                Icon(if (state.isPlaying) AeIcons.Pause else AeIcons.Play, null, Modifier.size(30.dp))
            }
        }
        IconButton(
            onClick = {
                haptics.perform(AeHapticEvent.ConfirmClick)
                actions.next()
            },
            modifier = Modifier.size(50.dp),
        ) {
            Icon(AeIcons.Next, localized("Next", "下一曲"), Modifier.size(24.dp), tint = textPrimary)
        }
        IconButton(
            onClick = {
                haptics.perform(AeHapticEvent.ToggleSwitch)
                actions.cycleRepeat()
            },
            modifier = Modifier.semantics { stateDescription = repeatDescription },
        ) {
            val tint = if (state.repeatMode == AeRepeatMode.Off) textVariant else MaterialTheme.colorScheme.primary
            Box(contentAlignment = Alignment.Center) {
                Icon(AeIcons.Repeat, repeatDescription, tint = tint)
                if (state.repeatMode == AeRepeatMode.One) {
                    Text("1", style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
        }
    }
}

@Composable
private fun PlayerUtility(
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val contentTint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else tint
    val pillBackground = if (active) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.80f)
    } else {
        Color.Transparent
    }
    val enabledLabel = localized("Active", "已启用")
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(pillBackground)
            .semantics { if (active) stateDescription = enabledLabel }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = contentTint)
        Text(
            label,
            Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = contentTint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatPlayerTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1_000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
