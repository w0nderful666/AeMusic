package com.aemusic.playback

import org.junit.Assert.*
import org.junit.Test

class NightListeningPolicyTest {
    @Test fun disabledModePreservesOriginalVolume() {
        assertEquals(1f, nightVolumeGain(false, -80f), 0f)
    }
    @Test fun decibelStepsReachBelowOnePercent() {
        assertEquals(0.01f, nightVolumeGain(true, -40f), 0.000001f)
        assertEquals(0.0001f, nightVolumeGain(true, -80f), 0.0000001f)
        assertTrue(nightVolumeGain(true, -40.1f) < nightVolumeGain(true, -40f))
    }
    @Test fun gainInputClampsAndRejectsNonFiniteValues() {
        assertEquals(-80f, normalizedNightAttenuationDb(-100f), 0f)
        assertEquals(0f, normalizedNightAttenuationDb(10f), 0f)
        assertEquals(-30f, normalizedNightAttenuationDb(Float.NaN), 0f)
        assertEquals(-30.1f, normalizedNightAttenuationDb(-30.12f), 0.001f)
    }
    @Test fun deadlineDoesNotDriftWhenCallbacksAreLate() {
        val timer = SleepTimerSchedule()
        timer.start(60, SleepTimerAction.Pause, false, 1000)
        assertNull(timer.poll(31_500, true))
        assertEquals(30, timer.state.remainingSeconds)
        assertEquals(SleepTimerAction.Pause, timer.poll(90_000, true))
        assertFalse(timer.state.active)
    }
    @Test fun finishTrackOnlyWaitsAfterTheDeadline() {
        val timer = SleepTimerSchedule()
        timer.start(10, SleepTimerAction.StopAndClose, true, 0)
        assertNull(timer.trackEnded())
        assertNull(timer.poll(10_000, true))
        assertTrue(timer.state.waitingForTrackEnd)
        assertNull(timer.poll(30_000, true))
        assertEquals(SleepTimerAction.StopAndClose, timer.trackEnded())
        assertNull(timer.trackEnded())
    }
    @Test fun pausedOrMissingTrackDoesNotWaitForever() {
        val timer = SleepTimerSchedule()
        timer.start(1, SleepTimerAction.Pause, true, 0)
        assertEquals(SleepTimerAction.Pause, timer.poll(1000, false))
    }
    @Test fun cancelAndReplacementDiscardOldDeadlines() {
        val timer = SleepTimerSchedule()
        timer.start(1, SleepTimerAction.StopAndClose, false, 0)
        timer.start(60, SleepTimerAction.Pause, false, 500)
        assertNull(timer.poll(1000, true))
        timer.cancel()
        assertNull(timer.poll(100_000, true))
    }
    @Test fun currentTrackShortcutAndFullDayAreSupported() {
        val timer = SleepTimerSchedule()
        timer.start(0, SleepTimerAction.Pause, true, 100)
        assertNull(timer.poll(100, true))
        assertTrue(timer.state.waitingForTrackEnd)
        timer.start(86_400, SleepTimerAction.Pause, false, 100)
        assertNull(timer.poll(100, true))
        assertEquals(86_400, timer.state.remainingSeconds)
        assertThrows(IllegalArgumentException::class.java) { timer.start(86_401, SleepTimerAction.Pause, false, 0) }
        assertThrows(IllegalArgumentException::class.java) { timer.start(0, SleepTimerAction.Pause, false, 0) }
    }

    @Test fun rememberedTimerSettingsNeverResumeAnActiveDeadline() {
        val previous = SleepTimerState(
            active = true,
            durationSeconds = 7_231,
            remainingSeconds = 1,
            finishCurrentTrack = true,
            waitingForTrackEnd = true,
            action = SleepTimerAction.StopAndClose,
        )
        val timer = SleepTimerSchedule(previous)
        assertEquals(7_231, timer.state.durationSeconds)
        assertTrue(timer.state.finishCurrentTrack)
        assertEquals(SleepTimerAction.StopAndClose, timer.state.action)
        assertFalse(timer.state.active)
        assertFalse(timer.state.waitingForTrackEnd)
        assertEquals(0, timer.state.remainingSeconds)
        assertNull(timer.poll(Long.MAX_VALUE, true))
    }

    @Test fun currentTrackAnchorIgnoresQualityReplacementAndIndexShifts() {
        val anchor = SleepTimerTrackAnchor()
        anchor.arm("source:song", 2)
        assertFalse(anchor.changedTo("source:song", 2, playlistChanged = true))
        assertFalse(anchor.changedTo("source:song", 1, playlistChanged = true))
        assertFalse(anchor.changedTo("source:song", 1, playlistChanged = false))
        assertTrue(anchor.changedTo("source:other", 1, playlistChanged = true))
    }

    @Test fun skippingToAnotherOccurrenceOrRemovingCurrentTrackEndsWaiting() {
        val anchor = SleepTimerTrackAnchor()
        anchor.arm("source:song", 0)
        assertTrue(anchor.changedTo("source:song", 1, playlistChanged = false))
        assertTrue(anchor.changedTo(null, -1, playlistChanged = true))
        anchor.clear()
        assertFalse(anchor.changedTo("source:new", 0, playlistChanged = false))
    }

    @Test fun repeatOneCanFinishFromNativeEndWithoutAnIndexChange() {
        val timer = SleepTimerSchedule()
        val anchor = SleepTimerTrackAnchor()
        timer.start(0, SleepTimerAction.Pause, true, 100)
        timer.poll(100, true)
        anchor.arm("source:song", 0)
        assertFalse(anchor.changedTo("source:song", 0, playlistChanged = false))
        assertEquals(SleepTimerAction.Pause, timer.trackEnded())
        assertFalse(timer.state.active)
    }
}
