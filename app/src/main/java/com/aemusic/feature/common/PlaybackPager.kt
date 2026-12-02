package com.aemusic.feature.common

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.pageLeft
import androidx.compose.ui.semantics.pageRight
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import com.aemusic.design.theme.AeMotion
import com.aemusic.feature.settings.localized
import com.aemusic.playback.PlaybackUiState

/** Programmatic playback updates never become new user track selections. */
@Composable
internal fun rememberPlaybackPager(state: PlaybackUiState, onTrackSelected: (Int) -> Unit): PagerState {
    val pager = rememberPagerState(initialPage = state.currentIndex.coerceAtLeast(0), pageCount = { state.queue.size })
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val latestIndex by rememberUpdatedState(state.currentIndex)
    val selectTrack by rememberUpdatedState(onTrackSelected)
    val gesture = remember(state.queue) { PlaybackPagerGesture() }
    var synchronizedQueue by remember { mutableStateOf(state.queue) }

    LaunchedEffect(pager, state.queue, state.currentIndex) {
        if (state.currentIndex in state.queue.indices) {
            val queueReplaced = synchronizedQueue !== state.queue
            synchronizedQueue = state.queue
            if (queueReplaced || pager.isScrollInProgress) {
                // A new playback owner cancels an old drag/fling even if its settled index is equal.
                pager.requestScrollToPage(state.currentIndex)
            } else if (pager.settledPage != state.currentIndex) {
                pager.animateScrollToPage(state.currentIndex, animationSpec = AeMotion.navigationSpring())
            }
        }
    }
    LaunchedEffect(pager, gesture) {
        // A replacement queue must not adopt a drag already in progress on the old queue.
        var wasDragged = dragged
        var previousPlaybackIndex = latestIndex
        snapshotFlow { PagerObservation(dragged, pager.isScrollInProgress, pager.settledPage, latestIndex) }
            .collect { observation ->
                if (observation.playbackIndex != previousPlaybackIndex) gesture.cancel()
                if (observation.dragged && !wasDragged) gesture.start(observation.playbackIndex)
                if (!observation.dragged && !observation.scrolling) {
                    gesture.settle(observation.page, observation.playbackIndex, pager.pageCount)?.let(selectTrack)
                }
                wasDragged = observation.dragged
                previousPlaybackIndex = observation.playbackIndex
            }
    }
    return pager
}

/** Route assistive/keyboard page actions to playback, rather than silently scrolling only the artwork. */
@Composable
internal fun Modifier.playbackPagerSemantics(
    state: PlaybackUiState,
    onTrackSelected: (Int) -> Unit,
    onOpenPlayer: (() -> Unit)? = null,
    onOpenLabel: String? = null,
): Modifier {
    val track = state.currentTrack ?: return this
    val previous = localized("Previous track", "上一曲")
    val next = localized("Next track", "下一曲")
    val open = onOpenLabel ?: localized("Open player", "打开播放器")
    val description = "${track.title} · ${track.artistLabel(localized("Unknown artist", "未知艺人"))}"
    val position = localized("Track %d of %d", "第%d首，共%d首").format(state.currentIndex + 1, state.queue.size)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun select(delta: Int): Boolean {
        val target = state.currentIndex + delta
        if (target !in state.queue.indices) return false
        onTrackSelected(target)
        return true
    }
    return onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) false
        else when (event.key) {
            Key.DirectionLeft -> select(if (rtl) 1 else -1)
            Key.DirectionRight -> select(if (rtl) -1 else 1)
            else -> false
        }
    }.clearAndSetSemantics {
        contentDescription = description
        stateDescription = position
        pageLeft { select(if (rtl) 1 else -1) }
        pageRight { select(if (rtl) -1 else 1) }
        customActions = buildList {
            if (state.currentIndex > 0) add(CustomAccessibilityAction(previous) { select(-1) })
            if (state.currentIndex < state.queue.lastIndex) add(CustomAccessibilityAction(next) { select(1) })
        }
        if (onOpenPlayer != null) onClick(open) { onOpenPlayer(); true }
    }
}

private data class PagerObservation(val dragged: Boolean, val scrolling: Boolean, val page: Int, val playbackIndex: Int)

internal class PlaybackPagerGesture {
    private var origin: Int? = null
    fun start(playbackIndex: Int) { origin = playbackIndex }
    fun cancel() { origin = null }
    fun settle(page: Int, playbackIndex: Int, pageCount: Int): Int? {
        val startedAt = origin
        origin = null
        return page.takeIf { startedAt == playbackIndex && it in 0 until pageCount && it != playbackIndex }
    }
}
