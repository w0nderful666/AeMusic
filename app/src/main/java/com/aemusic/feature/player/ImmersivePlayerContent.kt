package com.aemusic.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.effectiveTitle
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.feature.settings.localized
import com.aemusic.playback.PlaybackUiState

internal fun useLyricsTwoPane(widthDp: Int, heightDp: Int, landscapeRequested: Boolean): Boolean =
    (widthDp >= 480 && widthDp > heightDp) || (widthDp >= 600 && (landscapeRequested || widthDp >= 840))

internal fun shouldHidePlayerControls(wideLandscape: Boolean, exploring: Boolean, touching: Boolean, optionsOpen: Boolean): Boolean =
    wideLandscape && !exploring && !touching && !optionsOpen

@Composable
internal fun ImmersivePlayerContent(
    state: PlaybackUiState,
    actions: NowPlayingActions,
    progress: () -> Float,
    onProgressChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    controlsVisible: Boolean,
    onInteraction: () -> Unit,
    onExit: () -> Unit,
    onSheet: (PlayerSheet) -> Unit,
    artwork: @Composable (Modifier) -> Unit,
    lyrics: @Composable (Modifier) -> Unit,
    quickControls: Boolean,
    onToggleQuickControls: () -> Unit,
    quickControlState: PlayerQuickControlsState,
    showSourceReplacementBadge: Boolean,
) {
    val haptics = LocalAeHaptics.current
    val seekDescription = localized("Playback position", "播放进度")
    val playPauseDescription = if (state.isPlaying || state.isBuffering) localized("Pause", "暂停")
        else localized("Play", "播放")
    val bufferingDescription = localized("Buffering", "正在缓冲")
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onInteraction(); onExit() }) { Icon(AeIcons.Back, localized("Exit landscape lyrics", "退出横屏歌词")) }
                Column(Modifier.weight(1f)) {
                    Text(state.currentTrack?.effectiveTitle(LocalTrackOrganization.current).orEmpty(), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (showSourceReplacementBadge) SourceReplacementBadge(state)
                }
                TextButton(onClick = { onInteraction(); onSheet(PlayerSheet.Source) }) { Text(localized("Source", "音源")) }
                TextButton(onClick = { onInteraction(); onSheet(PlayerSheet.Night) }) { Text(localized("Night", "夜间")) }
                IconButton(onClick = { onInteraction(); onSheet(PlayerSheet.Queue) }) { Icon(AeIcons.Queue, localized("Queue", "队列")) }
                IconButton(onClick = { onInteraction(); onToggleQuickControls() }) {
                    Icon(AeIcons.Settings, localized("Volume and brightness", "音量与亮度"))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.weight(0.44f).fillMaxSize(), contentAlignment = Alignment.Center) { artwork(Modifier.fillMaxSize()) }
            Box(Modifier.weight(0.56f).fillMaxSize()) { lyrics(Modifier.fillMaxSize()) }
        }
        AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut()) {
            AeSurface(role = AeSurfaceRole.Raised) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onInteraction(); actions.previous() }) { Icon(AeIcons.Previous, localized("Previous", "上一曲")) }
                        FilledIconButton(
                            onClick = { onInteraction(); actions.playPause() },
                            modifier = Modifier.size(48.dp).semantics {
                                contentDescription = playPauseDescription
                                if (state.isBuffering) stateDescription = bufferingDescription
                            },
                        ) {
                            if (state.isBuffering) CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary)
                            else Icon(if (state.isPlaying) AeIcons.Pause else AeIcons.Play, contentDescription = null)
                        }
                        IconButton(onClick = { onInteraction(); actions.next() }) { Icon(AeIcons.Next, localized("Next", "下一曲")) }
                        Slider(
                            value = progress().coerceIn(0f, 1f),
                            onValueChange = {
                                haptics.onSliderMove(it)
                                onProgressChange(it)
                            },
                            onValueChangeFinished = {
                                haptics.resetSliderTracking()
                                haptics.perform(AeHapticEvent.ConfirmClick)
                                onSeekFinished()
                            },
                            enabled = state.durationMs > 0,
                            modifier = Modifier.weight(1f).semantics { contentDescription = seekDescription },
                        )
                    }
                    if (state.error != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(friendlyErrorMessage(state.error).first, Modifier.weight(1f), maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { onInteraction(); actions.retry() }) { Text(localized("Retry", "重试")) }
                            TextButton(onClick = { onInteraction(); onSheet(PlayerSheet.More) }) { Text(localized("Details", "详情")) }
                        }
                    }
                    if (quickControls) PlayerQuickControls(quickControlState, onInteraction)
                }
            }
        }
    }
}

@Composable
internal fun SourceReplacementBadge(state: PlaybackUiState) {
    val track = state.currentTrack ?: return
    val originalSource = (state.originalTrack ?: track).sourceId.value
    val activeSource = state.technicalInfo?.replacementSource ?: track.sourceId.value
    val suspectedAlt = state.technicalInfo?.replacementSuspectedNonOriginal == true
    if (activeSource != originalSource || suspectedAlt) {
        val label = sourceLabel(activeSource)
        val badgeText = when {
            activeSource != originalSource && suspectedAlt ->
                localized("Playing via $label · Suspected alt", "已切换至 $label 音源 · 疑似非原版")
            suspectedAlt ->
                localized("Suspected non-original version", "当前音源 · 疑似非原版")
            else ->
                localized("Playing via $label", "已切换至 $label 音源")
        }
        Text(
            badgeText,
            style = MaterialTheme.typography.labelMedium,
            color = if (suspectedAlt) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
