package com.aemusic.feature.shell

import com.aemusic.design.component.PREDICTIVE_BACK_TOUCH_EPSILON
import com.aemusic.design.component.TouchDispatch
import com.aemusic.design.component.TransitionTouchSources
import com.aemusic.design.component.TransitionTouchStream
import com.aemusic.design.component.isPredictiveBackBlockingTouches
import com.aemusic.design.component.isReversibleTransitionBlockingTouches
import com.aemusic.design.theme.AeMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionTouchGuardTest {
    @Test fun tapStartingOnLastAnimationFrameCannotClickEitherPageOnRelease() {
        val stream = TransitionTouchStream()
        assertEquals(TouchDispatch.Drop, stream.next(down = true, end = false, moving = true))
        assertEquals(TouchDispatch.Drop, stream.next(down = false, end = true, moving = false))
        assertEquals(TouchDispatch.Deliver, stream.next(down = true, end = false, moving = false))
        assertEquals(TouchDispatch.Deliver, stream.next(down = false, end = true, moving = false))
    }

    @Test fun navigationInterruptingAnExistingPressCancelsItsOriginalTargetExactlyOnce() {
        val stream = TransitionTouchStream()
        assertEquals(TouchDispatch.Deliver, stream.next(true, false, false))
        assertEquals(TouchDispatch.CancelTarget, stream.next(false, false, true))
        assertEquals(TouchDispatch.Drop, stream.next(false, false, true))
        assertEquals(TouchDispatch.Drop, stream.next(false, true, false))
    }

    @Test fun anotherFingerOrWindowHandoffCannotStartAnActionWithoutANewDown() {
        val stream = TransitionTouchStream()
        assertEquals(TouchDispatch.Drop, stream.next(true, false, true))
        assertEquals(TouchDispatch.Drop, stream.next(false, false, false))
        assertEquals(TouchDispatch.Drop, stream.next(false, true, false))
        val nextWindow = TransitionTouchStream()
        assertEquals(TouchDispatch.Drop, nextWindow.next(false, true, false))
        assertEquals(TouchDispatch.Deliver, nextWindow.next(true, false, false))
    }

    @Test fun zeroDurationAndCancelledBackAllowFirstNewTapAsSoonAsSettled() {
        val first = TransitionTouchStream()
        assertEquals(TouchDispatch.Deliver, first.next(true, false, false))
        assertEquals(TouchDispatch.Deliver, first.next(false, true, false))
        val second = TransitionTouchStream()
        assertEquals(TouchDispatch.Drop, second.next(true, false, true))
        assertEquals(TouchDispatch.Drop, second.next(false, true, false))
        assertEquals(TouchDispatch.Deliver, second.next(true, false, false))
    }

    @Test fun lastSharedArtworkFrameKeepsGuardEvenAfterThePageSettles() {
        val sources = TransitionTouchSources()
        var pageMoving = true
        var artworkMoving = true
        val page = { pageMoving }
        val artwork = { artworkMoving }
        sources.add(page)
        sources.add(artwork)
        pageMoving = false
        assertTrue(sources.isMoving())
        sources.remove(page)
        artworkMoving = false
        assertFalse(sources.isMoving())
        sources.remove(artwork)
        assertFalse(sources.isMoving())
    }

    @Test fun remainingExitDurationShrinksProportionallyWithoutDroppingBelowMinDismissFloor() {
        assertEquals(AeMotion.FadeMillis, AeMotion.remainingExitDurationMs(0f, AeMotion.FadeMillis))
        assertEquals(AeMotion.FadeMillis / 2, AeMotion.remainingExitDurationMs(0.5f, AeMotion.FadeMillis))
        assertEquals(AeMotion.MinDismissMillis, AeMotion.remainingExitDurationMs(0.9f, AeMotion.FadeMillis))
        assertEquals(AeMotion.MinDismissMillis, AeMotion.remainingExitDurationMs(1f, AeMotion.FadeMillis))
    }

    @Test fun predictiveBackReleasesTouchesImmediatelyAtEpsilonAndWhenIdle() {
        // Active drag blocks touches.
        assertTrue(
            isPredictiveBackBlockingTouches(
                currentState = true,
                targetState = true,
                isIdle = true,
                latestVisible = true,
                backCommitted = false,
                backProgress = 0.25f,
            ),
        )
        // Cancelled rollback near zero (<= epsilon) releases touches without waiting for final frame.
        assertFalse(
            isPredictiveBackBlockingTouches(
                currentState = true,
                targetState = true,
                isIdle = true,
                latestVisible = true,
                backCommitted = false,
                backProgress = PREDICTIVE_BACK_TOUCH_EPSILON,
            ),
        )
        // Exiting still blocks while transition is running, then releases immediately once idle.
        assertTrue(
            isPredictiveBackBlockingTouches(
                currentState = true,
                targetState = false,
                isIdle = false,
                latestVisible = false,
                backCommitted = true,
                backProgress = 0.4f,
            ),
        )
        assertFalse(
            isPredictiveBackBlockingTouches(
                currentState = false,
                targetState = false,
                isIdle = true,
                latestVisible = false,
                backCommitted = true,
                backProgress = 0.4f,
            ),
        )
    }

    @Test fun reversibleTransitionReleasesTouchesOnceSettled() {
        assertTrue(
            isReversibleTransitionBlockingTouches(
                committing = false,
                currentState = PlayerSurface.Player,
                targetState = PlayerSurface.Dock,
                requestedState = PlayerSurface.Dock,
                transitionRunning = true,
            ),
        )
        assertFalse(
            isReversibleTransitionBlockingTouches(
                committing = false,
                currentState = PlayerSurface.Dock,
                targetState = PlayerSurface.Dock,
                requestedState = PlayerSurface.Dock,
                transitionRunning = false,
            ),
        )
    }
}
