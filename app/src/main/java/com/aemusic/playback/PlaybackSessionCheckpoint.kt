package com.aemusic.playback

import com.aemusic.core.model.Track

/** Main-thread checkpoint for the immutable queue owned by PlaybackConnection. */
internal class PlaybackSessionCheckpoint(private val intervalMs: Long = 5_000) {
    init { require(intervalMs > 0) }

    private var previous: Key? = null
    private var lastSavedPosition = -1L

    fun invalidate() {
        previous = null
    }

    fun capture(
        queue: List<Track>,
        queueGeneration: Long,
        currentIndex: Int,
        positionMs: Long,
        shuffleEnabled: Boolean,
        repeatMode: Int,
        settledPosition: Boolean = false,
    ): PlaybackSessionWrite? {
        if (currentIndex !in queue.indices) return null
        val position = positionMs.coerceAtLeast(0)
        val key = Key(queueGeneration, currentIndex, position / intervalMs, shuffleEnabled, repeatMode)
        if (key == previous && (!settledPosition || position == lastSavedPosition)) return null
        previous = key
        lastSavedPosition = position
        return PlaybackSessionWrite(queue, currentIndex, position, shuffleEnabled, repeatMode)
    }

    private data class Key(
        val queueGeneration: Long,
        val currentIndex: Int,
        val positionBucket: Long,
        val shuffleEnabled: Boolean,
        val repeatMode: Int,
    )
}

/** Contains values captured before crossing into the persistence dispatcher. */
internal data class PlaybackSessionWrite(
    val queue: List<Track>,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: Int,
)
