package com.aemusic.playback

/** Deadline policy independent of Android scheduling and wall-clock changes. */
internal class SleepTimerSchedule(initialSettings: SleepTimerState = SleepTimerState()) {
    var state: SleepTimerState = initialSettings.copy(active = false, remainingSeconds = 0, waitingForTrackEnd = false)
        private set
    private var deadlineElapsedMs = 0L

    fun start(durationSeconds: Int, action: SleepTimerAction, finishCurrentTrack: Boolean, nowElapsedMs: Long) {
        require(durationSeconds in 0..MAX_SLEEP_TIMER_SECONDS)
        require(durationSeconds > 0 || finishCurrentTrack)
        val durationMs = durationSeconds * 1_000L
        deadlineElapsedMs = if (nowElapsedMs > Long.MAX_VALUE - durationMs) Long.MAX_VALUE else nowElapsedMs + durationMs
        state = SleepTimerState(
            active = true,
            durationSeconds = durationSeconds,
            remainingSeconds = durationSeconds,
            finishCurrentTrack = finishCurrentTrack,
            action = action,
        )
    }

    fun poll(nowElapsedMs: Long, canFinishCurrentTrack: Boolean): SleepTimerAction? {
        if (!state.active || state.waitingForTrackEnd) return null
        val remainingMs = (deadlineElapsedMs - nowElapsedMs).coerceAtLeast(0)
        state = state.copy(remainingSeconds = (remainingMs / 1_000L + if (remainingMs % 1_000L == 0L) 0 else 1).toInt())
        if (remainingMs > 0) return null
        if (state.finishCurrentTrack && canFinishCurrentTrack) {
            state = state.copy(waitingForTrackEnd = true)
            return null
        }
        return complete()
    }

    fun trackEnded(): SleepTimerAction? = if (state.active && state.waitingForTrackEnd) complete() else null

    fun cancel() {
        state = state.copy(active = false, remainingSeconds = 0, waitingForTrackEnd = false)
    }

    private fun complete(): SleepTimerAction {
        val action = state.action
        cancel()
        return action
    }
}

/** Distinguishes a new queue selection from replacing the current item's stream. */
internal class SleepTimerTrackAnchor {
    private var mediaId: String? = null
    private var mediaItemIndex = -1

    fun arm(mediaId: String?, mediaItemIndex: Int) {
        this.mediaId = mediaId
        this.mediaItemIndex = mediaItemIndex
    }

    fun clear() {
        mediaId = null
        mediaItemIndex = -1
    }

    fun changedTo(mediaId: String?, mediaItemIndex: Int, playlistChanged: Boolean): Boolean {
        val anchoredId = this.mediaId ?: return false
        if (mediaId == anchoredId && mediaItemIndex >= 0 &&
            (mediaItemIndex == this.mediaItemIndex || playlistChanged)) {
            // A playlist edit can shift this same song's index without replacing the song.
            this.mediaItemIndex = mediaItemIndex
            return false
        }
        return true
    }
}
