package com.aemusic.playback

import com.aemusic.core.model.Track
import com.aemusic.provider.SourceSelectionEngine
import com.aemusic.provider.StreamQuality
import com.aemusic.provider.lyrics.LyricsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun shouldStartBackgroundPreload(
    hasTrack: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    hasError: Boolean,
): Boolean = hasTrack && isPlaying && !isBuffering && !hasError

class BackgroundTrackPreloader(
    private val lyricsRepository: LyricsRepository,
    private val sourceSelectionEngine: SourceSelectionEngine,
) {
    private val attemptedKeys = LinkedHashSet<String>()

    suspend fun preloadIfNeeded(
        track: Track,
        quality: StreamQuality,
        sourcesRevision: Long,
        delayMs: Long = DEFAULT_DELAY_MS,
    ) {
        val key = "${track.sourceId.value}:${track.id.value}:${quality.name}:$sourcesRevision"
        val alreadyAttempted = synchronized(attemptedKeys) { key in attemptedKeys }
        if (alreadyAttempted) return

        delay(delayMs)

        val shouldRun = synchronized(attemptedKeys) {
            if (!attemptedKeys.add(key)) return@synchronized false
            while (attemptedKeys.size > MAX_TRACKED) {
                val oldest = attemptedKeys.firstOrNull() ?: break
                attemptedKeys.remove(oldest)
            }
            true
        }
        if (!shouldRun) return

        withContext(Dispatchers.IO) {
            supervisorScope {
                launch {
                    try {
                        lyricsRepository.preloadForTrack(track)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Silent background preload never disrupts active playback.
                    }
                }
                launch {
                    try {
                        sourceSelectionEngine.candidates(track, quality = quality)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Silent background preload never disrupts active playback.
                    }
                }
            }
        }
    }

    private companion object {
        const val DEFAULT_DELAY_MS = 1_800L
        const val MAX_TRACKED = 64
    }
}
