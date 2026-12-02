package com.aemusic.playback

import androidx.media3.common.Player
import com.aemusic.core.data.TrackTrimSpec
import com.aemusic.provider.ResolvedStream
import com.aemusic.provider.isUsableForPlayback
import com.aemusic.provider.normalizeExpiryEpochMs
import com.aemusic.provider.parseUrlDeadlineEpochMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun idleRestoredSessionOffersPlayAndDoesNotReportBuffering() {
        assertEquals(PlayPauseAction.Play, playPauseAction(false, false, Player.STATE_IDLE))
        assertFalse(reportsBuffering(false, false, Player.STATE_IDLE))
    }

    @Test fun playPauseDuringResolutionUpdatesPendingIntent() {
        assertEquals(PlayPauseAction.TogglePending, playPauseAction(true, false, Player.STATE_IDLE))
        assertTrue(reportsBuffering(true, false, Player.STATE_IDLE))
        assertFalse(reportsBuffering(false, false, Player.STATE_IDLE))
    }

    @Test fun playPauseDuringMediaBufferingPausesAndHidesSpinner() {
        assertEquals(PlayPauseAction.Pause, playPauseAction(false, true, Player.STATE_BUFFERING))
        assertTrue(reportsBuffering(false, true, Player.STATE_BUFFERING))
        assertFalse(reportsBuffering(false, false, Player.STATE_BUFFERING))
    }

    @Test fun previous_beforeThreshold_movesToPreviousItem() {
        assertFalse(shouldRestartCurrentTrack(3_000))
    }

    @Test fun previous_afterThreshold_restartsCurrentItem() {
        assertTrue(shouldRestartCurrentTrack(3_001))
    }

    @Test fun repeatCyclesOffAllOne() {
        assertEquals(Player.REPEAT_MODE_ALL, nextRepeatMode(Player.REPEAT_MODE_OFF))
        assertEquals(Player.REPEAT_MODE_ONE, nextRepeatMode(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, nextRepeatMode(Player.REPEAT_MODE_ONE))
    }

    @Test fun historyRequiresThirtySecondsForRegularTracks() {
        assertFalse(qualifiesForPlayHistory(29_999, 240_000))
        assertTrue(qualifiesForPlayHistory(30_000, 240_000))
    }

    @Test fun historyUsesHalfDurationForShortTracks() {
        assertFalse(qualifiesForPlayHistory(9_999, 20_000))
        assertTrue(qualifiesForPlayHistory(10_000, 20_000))
    }

    @Test fun seekPositionIsClampedToKnownDuration() {
        assertEquals(0L, safeSeekPosition(-1, 120_000))
        assertEquals(120_000L, safeSeekPosition(150_000, 120_000))
        assertEquals(45_000L, safeSeekPosition(45_000, null))
    }

    @Test fun restoredRepeatModeMustBeAPlayerMode() {
        assertTrue(isValidRepeatMode(Player.REPEAT_MODE_OFF))
        assertTrue(isValidRepeatMode(Player.REPEAT_MODE_ALL))
        assertTrue(isValidRepeatMode(Player.REPEAT_MODE_ONE))
        assertFalse(isValidRepeatMode(99))
    }

    @Test fun queueRemovalKeepsEveryOtherItemInOrder() {
        assertEquals(listOf("first", "third"), removeQueueItem(listOf("first", "second", "third"), 1))
    }

    @Test fun queueRemovalRefusesToCreateAnEmptyQueue() {
        assertEquals(listOf("only"), removeQueueItem(listOf("only"), 0))
    }

    @Test fun streamExpiryParsesDeadlinesNormalizesUnitsAndRespectsSafetyMargin() {
        val biliUrl = "https://upos-hz-mirrorakam.akamaized.net/upgcxcode/123.m4s?deadline=1800000000&gen=playurl"
        assertEquals(1_800_000_000_000L, parseUrlDeadlineEpochMs(biliUrl))
        assertNull(parseUrlDeadlineEpochMs("https://example.com/audio.mp3?deadline=123"))

        val now = 1_750_000_000_000L
        assertEquals(1_750_000_900_000L, normalizeExpiryEpochMs(1_750_000_900_000L, now))
        assertEquals(1_750_000_900_000L, normalizeExpiryEpochMs(1_750_000_900L, now))
        assertEquals(now + 120_000L, normalizeExpiryEpochMs(120L, now))
        assertNull(normalizeExpiryEpochMs(0L, now))

        assertTrue(ResolvedStream("https://a", expiresAtEpochMs = now + 31_000L).isUsableForPlayback(now))
        assertFalse(ResolvedStream("https://a", expiresAtEpochMs = now + 30_000L).isUsableForPlayback(now))
        assertFalse(ResolvedStream("https://a", expiresAtEpochMs = now - 1_000L).isUsableForPlayback(now))
        assertTrue(ResolvedStream("https://a", expiresAtEpochMs = null).isUsableForPlayback(now))
    }

    @Test fun effectiveTrackStartMs_honorsIntroTrimWithThreeSecondGuard() {
        val trim = TrackTrimSpec(startMs = 12_000L, endMs = null)
        assertEquals(12_000L, effectiveTrackStartMs(0L, trim, 180_000L))
        assertEquals(45_000L, effectiveTrackStartMs(45_000L, trim, 180_000L))
        assertEquals(7_000L, effectiveTrackStartMs(0L, TrackTrimSpec(startMs = 12_000L), 10_000L))
    }

    @Test fun shouldSkipOutro_respectsPlayingMinSpanAndDurationTolerance() {
        val trim = TrackTrimSpec(startMs = 5_000L, endMs = 150_000L)
        assertFalse(shouldSkipOutro(150_000L, isPlaying = false, trim = trim, durationMs = 200_000L))
        assertFalse(shouldSkipOutro(149_999L, isPlaying = true, trim = trim, durationMs = 200_000L))
        assertTrue(shouldSkipOutro(150_000L, isPlaying = true, trim = trim, durationMs = 200_000L))
        assertFalse(shouldSkipOutro(199_800L, isPlaying = true, trim = TrackTrimSpec(0L, 199_800L), durationMs = 200_000L))
    }

    @Test fun qualifiesForPlayHistory_measuresWithinTrimWindowAndPreviousUsesTrimAnchor() {
        val trim = TrackTrimSpec(startMs = 20_000L, endMs = 60_000L)
        // Trimmed span is 40s => threshold is min(30s, 40s / 2) = 20s after trim start (i.e. 40_000ms).
        assertFalse(qualifiesForPlayHistory(39_999L, 180_000L, trim))
        assertTrue(qualifiesForPlayHistory(40_000L, 180_000L, trim))

        assertFalse(shouldRestartCurrentTrack(23_000L, trimStartMs = 20_000L))
        assertTrue(shouldRestartCurrentTrack(23_001L, trimStartMs = 20_000L))
    }

    @Test fun shiftIntKeysAfterRemove_shiftsHigherKeysDownAndDropsRemovedIndex() {
        val map = mutableMapOf(0 to "q0", 1 to "q1", 2 to "q2", 4 to "q4")
        shiftIntKeysAfterRemove(map, removeIndex = 1)
        assertEquals(mapOf(0 to "q0", 1 to "q2", 3 to "q4"), map)
    }
}
