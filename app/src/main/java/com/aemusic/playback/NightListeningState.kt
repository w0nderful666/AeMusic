package com.aemusic.playback

import kotlin.math.pow
import kotlin.math.round

enum class SleepTimerAction { Pause, StopAndClose }

data class SleepTimerState(
    val active: Boolean = false,
    val durationSeconds: Int = 30 * 60,
    val remainingSeconds: Int = 0,
    val finishCurrentTrack: Boolean = false,
    val waitingForTrackEnd: Boolean = false,
    val action: SleepTimerAction = SleepTimerAction.Pause,
)

data class NightListeningState(
    val enabled: Boolean = false,
    val attenuationDb: Float = DEFAULT_NIGHT_ATTENUATION_DB,
    val timer: SleepTimerState = SleepTimerState(),
    val loudnessNormalizationEnabled: Boolean = false,
) {
    val gain: Float get() = nightVolumeGain(enabled, attenuationDb)
}

const val MIN_NIGHT_ATTENUATION_DB = -80f
const val MAX_NIGHT_ATTENUATION_DB = 0f
const val DEFAULT_NIGHT_ATTENUATION_DB = -30f
const val MAX_SLEEP_TIMER_SECONDS = 24 * 60 * 60

internal fun normalizedNightAttenuationDb(value: Float): Float =
    if (value.isFinite()) round(value.coerceIn(MIN_NIGHT_ATTENUATION_DB, MAX_NIGHT_ATTENUATION_DB) * 10f) / 10f
    else DEFAULT_NIGHT_ATTENUATION_DB

internal fun nightVolumeGain(enabled: Boolean, attenuationDb: Float): Float =
    if (enabled) 10.0.pow(normalizedNightAttenuationDb(attenuationDb) / 20.0).toFloat() else 1f
