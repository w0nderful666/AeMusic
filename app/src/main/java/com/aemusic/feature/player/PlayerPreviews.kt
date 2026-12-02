package com.aemusic.feature.player

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.theme.AeTheme
import com.aemusic.playback.NightListeningState
import com.aemusic.playback.PlaybackUiState
import com.aemusic.playback.SleepTimerState

@Preview(name = "Player light", widthDp = 360, heightDp = 800)
@Preview(name = "Player dark", widthDp = 360, heightDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Player short large font", widthDp = 320, heightDp = 568, fontScale = 1.5f)
@Preview(name = "Player narrow double font", widthDp = 320, heightDp = 568, fontScale = 2f)
@Preview(name = "Player landscape", widthDp = 700, heightDp = 400)
@Composable
private fun EditorialPlayerPreview() {
    val source = MusicSourceId("preview")
    val track = Track(
        TrackId("night"), source, "晚风 · A quiet evening", listOf(Artist("Ae Sessions")),
        Album("After Hours"), TrackDuration.ofMilliseconds(244_000), ArtworkRef.Missing,
        PlaybackReference.Provider(source, "night"),
    )
    AeTheme {
        EditorialPlayerContent(
            state = PlaybackUiState(queue = listOf(track), currentIndex = 0, isPlaying = true, durationMs = 244_000),
            nightState = NightListeningState(enabled = true, timer = SleepTimerState(active = true, remainingSeconds = 1_800)),
            isFavorite = true, isCachedOffline = true, showSourceReplacementBadge = true, progress = { 0.42f },
            actions = NowPlayingActions(
                back = {}, playPause = {}, previous = {}, next = {}, selectTrack = {}, seek = {},
                shuffle = {}, cycleRepeat = {}, retry = {}, removeFromQueue = {}, changeQuality = {},
                replaceCurrentTrack = {}, playQueue = {},
            ),
            onFavorite = {}, onAddToPlaylist = {}, onProgressChange = {}, onSeekFinished = {}, onSheet = {},
            artwork = { AeArtwork(null, "Preview artwork", it) }, errorContent = {},
        )
    }
}
