package com.aemusic.playback

data class CdRotationState(
    val elapsedPlayingMs: Long = 0,
    val sampledAtMs: Long = 0,
    val isPlaying: Boolean = false,
) {
    fun angleAt(nowMs: Long): Float {
        val advancing = if (isPlaying) (nowMs - sampledAtMs).coerceAtLeast(0) else 0
        return ((elapsedPlayingMs % REVOLUTION_MS + advancing % REVOLUTION_MS) % REVOLUTION_MS) * 360f / REVOLUTION_MS
    }

    companion object {
        const val REVOLUTION_MS = 12_000L
    }
}

class CdRotationTimeline {
    private var trackKey: String? = null
    private var snapshot = CdRotationState()

    fun update(trackKey: String?, isPlaying: Boolean, nowMs: Long): CdRotationState {
        val sameTrack = trackKey != null && trackKey == this.trackKey
        val elapsed = if (sameTrack) {
            val advancing = if (snapshot.isPlaying) (nowMs - snapshot.sampledAtMs).coerceAtLeast(0) else 0
            (snapshot.elapsedPlayingMs + advancing % CdRotationState.REVOLUTION_MS) % CdRotationState.REVOLUTION_MS
        } else {
            0L
        }
        this.trackKey = trackKey
        snapshot = CdRotationState(elapsed, nowMs, trackKey != null && isPlaying)
        return snapshot
    }
}
