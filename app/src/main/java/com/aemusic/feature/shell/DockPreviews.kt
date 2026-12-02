package com.aemusic.feature.shell

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.design.theme.AeTheme
import com.aemusic.design.theme.AeVisualStyle
import com.aemusic.playback.PlaybackUiState

@Preview(name = "Dock 320 light / four tabs", widthDp = 320, heightDp = 250)
@Preview(name = "Dock large font", widthDp = 320, heightDp = 300, fontScale = 2f)
@Composable
private fun DockPlayerPreview() {
    AeTheme { PreviewDock(navigationExpanded = true) }
}

@Preview(name = "Dock dark / navigation collapsed", widthDp = 320, heightDp = 200, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DockCollapsedPreview() {
    AeTheme { PreviewDock(navigationExpanded = false) }
}

@Preview(name = "Dock GLASS content height", widthDp = 320, heightDp = 800)
@Composable
private fun DockGlassExpandedPreview() {
    AeTheme(visualStyle = AeVisualStyle.GLASS) { PreviewDock(navigationExpanded = true) }
}

@Preview(name = "Dock GLASS collapsed", widthDp = 320, heightDp = 800, fontScale = 2f)
@Composable
private fun DockGlassCollapsedPreview() {
    AeTheme(visualStyle = AeVisualStyle.GLASS) { PreviewDock(navigationExpanded = false) }
}

@Preview(name = "Dock no player / three tabs", widthDp = 320, heightDp = 180)
@Composable
private fun DockNavigationOnlyPreview() {
    AeTheme {
        BottomDock(
            tabs = listOf(RootDestination.Home, RootDestination.Search, RootDestination.Library),
            selected = RootDestination.Library,
            playback = PlaybackUiState(),
            onSelected = {}, onPlayer = {}, onPlayPause = {}, onTrackSelected = {}, selectionPosition = { 2f },
            navigationExpanded = false,
        )
    }
}

@Composable
private fun PreviewDock(navigationExpanded: Boolean) {
    val source = MusicSourceId("preview")
    val track = Track(
        TrackId("night"), source, "晚风与月光 / A long title for a quiet evening", listOf(Artist("Ae Sessions · 夜间特别录音")),
        null, TrackDuration.ofMilliseconds(244_000), ArtworkRef.Missing, PlaybackReference.Provider(source, "night"),
    )
    BottomDock(
        tabs = RootDestination.entries,
        selected = RootDestination.Search,
        playback = PlaybackUiState(
            connected = true, queue = listOf(track, track), currentIndex = 0,
            isPlaying = true, positionMs = 102_000, durationMs = 244_000,
        ),
        onSelected = {}, onPlayer = {}, onPlayPause = {}, onTrackSelected = {}, selectionPosition = { 1f },
        navigationExpanded = navigationExpanded,
    )
}
