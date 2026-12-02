package com.aemusic.feature.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DockScrollPolicyTest {
    @Test fun slowDragsAccumulateAndReverseDirectionExpandsSooner() {
        val policy = DockScrollPolicy(48f, 24f)
        repeat(15) { assertTrue(policy.onScroll(-3f, true)) }
        assertFalse(policy.onScroll(-3f, true))
        repeat(7) { assertFalse(policy.onScroll(3f, false)) }
        assertTrue(policy.onScroll(3f, false))
    }

    @Test fun directionChangesDoNotAddOpposingTravel() {
        val policy = DockScrollPolicy(48f, 24f)
        assertTrue(policy.onScroll(-40f, true))
        assertTrue(policy.onScroll(10f, true))
        assertTrue(policy.onScroll(-10f, true))
        assertFalse(policy.onScroll(-38f, true))
    }

    @Test fun resetAndInvalidInputDoNotCarryOldTravelIntoAnotherPage() {
        val policy = DockScrollPolicy(48f, 24f)
        policy.onScroll(-45f, true)
        policy.reset()
        assertTrue(policy.onScroll(Float.NaN, true))
        assertTrue(policy.onScroll(Float.NEGATIVE_INFINITY, true))
        assertTrue(policy.onScroll(-10f, true))
    }
}
