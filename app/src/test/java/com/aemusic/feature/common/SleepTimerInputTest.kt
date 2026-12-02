package com.aemusic.feature.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepTimerInputTest {
    @Test fun durationCombinesHoursMinutesAndSeconds() {
        assertEquals(3_661, sleepDurationFromInput("1", "1", "1"))
        assertEquals(1, sleepDurationFromInput("", "", "1"))
        assertEquals(86_400, sleepDurationFromInput("24", "0", "0"))
    }

    @Test fun invalidOrZeroInputCannotStartATimer() {
        assertNull(sleepDurationFromInput("", "", ""))
        assertNull(sleepDurationFromInput("0", "0", "0"))
        assertNull(sleepDurationFromInput("-1", "0", "0"))
        assertNull(sleepDurationFromInput("x", "0", "0"))
        assertNull(sleepDurationFromInput("99999999999", "0", "0"))
    }

    @Test fun durationRefusesOverflowingFieldsAndMoreThanOneDay() {
        assertNull(sleepDurationFromInput("0", "60", "0"))
        assertNull(sleepDurationFromInput("0", "0", "60"))
        assertNull(sleepDurationFromInput("24", "0", "1"))
        assertNull(sleepDurationFromInput("25", "0", "0"))
    }

    @Test fun fineAdjustmentClampsAtBothEndsWithoutOverflow() {
        assertEquals(1, adjustSleepDuration(1, -60))
        assertEquals(61, adjustSleepDuration(1, 60))
        assertEquals(86_400, adjustSleepDuration(86_399, 10))
        assertEquals(86_400, adjustSleepDuration(1, Int.MAX_VALUE))
    }

    @Test fun displayIncludesHoursForLongTimersAndNeverShowsNegativeTime() {
        assertEquals("0:00", formatSleepDuration(-1))
        assertEquals("0:01", formatSleepDuration(1))
        assertEquals("59:59", formatSleepDuration(3_599))
        assertEquals("1:00:00", formatSleepDuration(3_600))
        assertEquals("24:00:00", formatSleepDuration(86_400))
    }
}
