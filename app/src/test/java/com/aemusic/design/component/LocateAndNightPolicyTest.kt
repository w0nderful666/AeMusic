package com.aemusic.design.component

import com.aemusic.feature.common.snapSleepSliderMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocateAndNightPolicyTest {
    @Test
    fun locateTargetListIndexAccountsForHeaderItems() {
        assertNull(locateTargetListIndex(trackIndex = -1, headerItemCount = 4))
        assertNull(locateTargetListIndex(trackIndex = 0, headerItemCount = -1))
        assertEquals(1, locateTargetListIndex(trackIndex = 0, headerItemCount = 1))
        assertEquals(7, locateTargetListIndex(trackIndex = 3, headerItemCount = 4))
    }

    @Test
    fun isTrackItemVisibleChecksViewportIndices() {
        assertTrue(isTrackItemVisible(listOf(2, 3, 4, 5), targetIndex = 4))
        assertFalse(isTrackItemVisible(listOf(2, 3, 4, 5), targetIndex = 7))
        assertFalse(isTrackItemVisible(emptyList(), targetIndex = 0))
    }

    @Test
    fun sleepSliderSnapsToFiveMinuteIncrementsWithinRange() {
        assertEquals(5, snapSleepSliderMinutes(0f))
        assertEquals(5, snapSleepSliderMinutes(6f))
        assertEquals(15, snapSleepSliderMinutes(14f))
        assertEquals(30, snapSleepSliderMinutes(31.5f))
        assertEquals(60, snapSleepSliderMinutes(58f))
        assertEquals(120, snapSleepSliderMinutes(150f))
    }
}
