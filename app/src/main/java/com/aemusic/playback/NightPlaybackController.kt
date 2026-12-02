package com.aemusic.playback

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class AudioListeningBackup(
    val nightModeEnabled: Boolean = false,
    val nightAttenuationDb: Float = DEFAULT_NIGHT_ATTENUATION_DB,
    val loudnessNormalizationEnabled: Boolean = false,
    val sleepTimerDurationSeconds: Int = 30 * 60,
    val sleepTimerFinishCurrentTrack: Boolean = false,
    val sleepTimerAction: String = SleepTimerAction.Pause.name,
)

/** One application-scoped owner of night gain and the service's sleep deadline. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class NightPlaybackController(
    context: Context,
    private val loudnessNormalizer: LoudnessNormalizerAudioProcessor? = null,
) {
    private val preferences = context.applicationContext.getSharedPreferences("night_listening", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var rememberedTimerSettings = SleepTimerState(
        durationSeconds = preferences.getInt("timer_duration_seconds", 30 * 60).coerceIn(1, MAX_SLEEP_TIMER_SECONDS),
        finishCurrentTrack = preferences.getBoolean("timer_finish_current_track", false),
        action = SleepTimerAction.entries.firstOrNull { it.name == preferences.getString("timer_action", null) }
            ?: SleepTimerAction.Pause,
    )
    private val schedule = SleepTimerSchedule(rememberedTimerSettings)
    private val trackAnchor = SleepTimerTrackAnchor()
    private val initialLoudnessEnabled = preferences.getBoolean("loudness_normalization_enabled", false).also {
        loudnessNormalizer?.setEnabled(it)
    }
    private val _state = MutableStateFlow(
        NightListeningState(
            enabled = preferences.getBoolean("enabled", false),
            attenuationDb = normalizedNightAttenuationDb(preferences.getFloat("attenuation_db", DEFAULT_NIGHT_ATTENUATION_DB)),
            timer = schedule.state,
            loudnessNormalizationEnabled = initialLoudnessEnabled,
        ),
    )
    val state: StateFlow<NightListeningState> = _state.asStateFlow()
    private val _closeRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val closeRequests: SharedFlow<Unit> = _closeRequests.asSharedFlow()
    private var player: ExoPlayer? = null
    private var onSleepAction: ((SleepTimerAction) -> Unit)? = null
    private var onClosePlayback: (() -> Unit)? = null
    private var timerJob: Job? = null
    private var volumeJob: Job? = null
    private var saveJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val activePlayer = player ?: return
            if (schedule.state.waitingForTrackEnd && trackAnchor.changedTo(
                    mediaItem?.mediaId,
                    activePlayer.currentMediaItemIndex,
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
                )) {
                schedule.trackEnded()?.let(::finish)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)) {
                schedule.trackEnded()?.let(::finish)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) schedule.trackEnded()?.let(::finish)
        }

        override fun onPlayerError(error: PlaybackException) {
            // A failed stream cannot finish normally; do not keep a sleep timer waiting indefinitely.
            schedule.trackEnded()?.let(::finish)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (player.mediaItemCount == 0) schedule.trackEnded()?.let(::finish)
        }
    }

    fun attachPlayer(player: ExoPlayer, onSleepAction: (SleepTimerAction) -> Unit, onClosePlayback: () -> Unit) {
        this.player?.removeListener(listener)
        volumeJob?.cancel()
        this.player = player
        this.onSleepAction = onSleepAction
        this.onClosePlayback = onClosePlayback
        player.volume = state.value.gain
        player.addListener(listener)
        refreshTimer()
    }

    fun detachPlayer(player: ExoPlayer) {
        if (this.player !== player) return
        player.removeListener(listener)
        volumeJob?.cancel()
        this.player = null
        onSleepAction = null
        onClosePlayback = null
        cancelSleepTimer()
    }

    fun setNightModeEnabled(enabled: Boolean) {
        if (_state.value.enabled == enabled) return
        _state.value = _state.value.copy(enabled = enabled)
        applyGain()
        persistSettingsLater()
    }

    fun setNightAttenuationDb(attenuationDb: Float) {
        val normalized = normalizedNightAttenuationDb(attenuationDb)
        if (_state.value.attenuationDb == normalized) return
        _state.value = _state.value.copy(attenuationDb = normalized)
        applyGain()
        persistSettingsLater()
    }

    fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        if (_state.value.loudnessNormalizationEnabled == enabled) return
        _state.value = _state.value.copy(loudnessNormalizationEnabled = enabled)
        loudnessNormalizer?.setEnabled(enabled)
        persistSettingsLater()
    }

    /** Zero seconds with finishCurrentTrack means the Spotify-style "end of this track" shortcut. */
    fun startSleepTimer(durationSeconds: Int, action: SleepTimerAction, finishCurrentTrack: Boolean) {
        // Validate and replace the policy before cancelling the existing runnable timer.
        schedule.start(durationSeconds, action, finishCurrentTrack, SystemClock.elapsedRealtime())
        timerJob?.cancel()
        trackAnchor.clear()
        player?.setPauseAtEndOfMediaItems(false)
        if (durationSeconds > 0) {
            rememberedTimerSettings = SleepTimerState(durationSeconds = durationSeconds, action = action, finishCurrentTrack = finishCurrentTrack)
            persistSettingsLater()
        }
        refreshTimer()
        if (schedule.state.active && !schedule.state.waitingForTrackEnd) {
            timerJob = scope.launch {
                while (schedule.state.active && !schedule.state.waitingForTrackEnd) {
                    delay(250)
                    refreshTimer()
                }
            }
        }
    }

    fun cancelSleepTimer() {
        timerJob?.cancel()
        timerJob = null
        trackAnchor.clear()
        schedule.cancel()
        player?.setPauseAtEndOfMediaItems(false)
        publishTimer()
    }

    private fun refreshTimer() {
        val activePlayer = player
        val canFinish = activePlayer != null && activePlayer.mediaItemCount > 0 &&
            activePlayer.playbackState != Player.STATE_ENDED &&
            (activePlayer.playWhenReady || schedule.state.durationSeconds == 0)
        val wasWaiting = schedule.state.waitingForTrackEnd
        val action = schedule.poll(SystemClock.elapsedRealtime(), canFinish)
        if (!wasWaiting && schedule.state.waitingForTrackEnd) {
            trackAnchor.arm(activePlayer?.currentMediaItem?.mediaId, activePlayer?.currentMediaItemIndex ?: -1)
        }
        activePlayer?.setPauseAtEndOfMediaItems(schedule.state.waitingForTrackEnd)
        publishTimer()
        if (action != null) finish(action)
    }

    private fun finish(action: SleepTimerAction) {
        timerJob?.cancel()
        timerJob = null
        trackAnchor.clear()
        val activePlayer = player
        activePlayer?.setPauseAtEndOfMediaItems(false)
        publishTimer()
        // Cancel client-side resolution before its queued result can start playback again.
        onSleepAction?.invoke(action)
        activePlayer?.pause()
        if (action == SleepTimerAction.StopAndClose) {
            activePlayer?.stop()
            activePlayer?.clearMediaItems()
            onClosePlayback?.invoke()
            _closeRequests.tryEmit(Unit)
        }
    }

    private fun publishTimer() {
        _state.value = _state.value.copy(timer = schedule.state)
    }

    private fun applyGain() {
        volumeJob?.cancel()
        val activePlayer = player ?: return
        val from = activePlayer.volume
        val target = _state.value.gain
        volumeJob = scope.launch {
            // A short ramp avoids a discontinuity while keeping slider audition responsive.
            for (step in 1..6) {
                if (player !== activePlayer) return@launch
                activePlayer.volume = from + (target - from) * (step / 6f)
                if (step < 6) delay(16)
            }
        }
    }

    private fun persistSettingsLater() {
        saveJob?.cancel()
        val timerSettings = rememberedTimerSettings
        saveJob = scope.launch(Dispatchers.IO) {
            delay(250)
            persistNow(timerSettings)
        }
    }

    private fun persistNow(timerSettings: SleepTimerState) {
        val settings = _state.value
        preferences.edit {
            putBoolean("enabled", settings.enabled)
            putFloat("attenuation_db", settings.attenuationDb)
            putBoolean("loudness_normalization_enabled", settings.loudnessNormalizationEnabled)
            putInt("timer_duration_seconds", timerSettings.durationSeconds)
            putString("timer_action", timerSettings.action.name)
            putBoolean("timer_finish_current_track", timerSettings.finishCurrentTrack)
        }
    }

    fun exportSettingsBackup(): AudioListeningBackup {
        val current = _state.value
        return AudioListeningBackup(
            nightModeEnabled = current.enabled,
            nightAttenuationDb = current.attenuationDb,
            loudnessNormalizationEnabled = current.loudnessNormalizationEnabled,
            sleepTimerDurationSeconds = rememberedTimerSettings.durationSeconds,
            sleepTimerFinishCurrentTrack = rememberedTimerSettings.finishCurrentTrack,
            sleepTimerAction = rememberedTimerSettings.action.name,
        )
    }

    fun importSettingsBackup(backup: AudioListeningBackup) {
        val cleanAttenuation = normalizedNightAttenuationDb(backup.nightAttenuationDb)
        val cleanAction = SleepTimerAction.entries.firstOrNull { it.name == backup.sleepTimerAction }
            ?: SleepTimerAction.Pause
        val cleanTimer = SleepTimerState(
            durationSeconds = backup.sleepTimerDurationSeconds.coerceIn(1, MAX_SLEEP_TIMER_SECONDS),
            finishCurrentTrack = backup.sleepTimerFinishCurrentTrack,
            action = cleanAction,
        )
        rememberedTimerSettings = cleanTimer
        loudnessNormalizer?.setEnabled(backup.loudnessNormalizationEnabled)
        _state.value = _state.value.copy(
            enabled = backup.nightModeEnabled,
            attenuationDb = cleanAttenuation,
            loudnessNormalizationEnabled = backup.loudnessNormalizationEnabled,
            timer = if (_state.value.timer.active) _state.value.timer else cleanTimer,
        )
        mainHandlerOrScopeApply(cleanTimer)
    }

    private fun mainHandlerOrScopeApply(timerSettings: SleepTimerState) {
        scope.launch {
            applyGain()
        }
        persistNow(timerSettings)
    }
}
