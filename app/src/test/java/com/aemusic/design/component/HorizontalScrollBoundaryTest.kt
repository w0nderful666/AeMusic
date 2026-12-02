package com.aemusic.design.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class HorizontalScrollBoundaryTest {
    private val boundary = HorizontalScrollBoundaryConnection

    @Test
    fun childKeepsFirstOpportunityToScrollAndFling() = runBlocking {
        assertEquals(Offset.Zero, boundary.onPreScroll(Offset(80f, 30f), NestedScrollSource.UserInput))
        assertEquals(Velocity.Zero, boundary.onPreFling(Velocity(-1_000f, 500f)))
    }

    @Test
    fun edgeDragsInBothDirectionsLeaveOnlyVerticalMotionForParent() {
        for (horizontal in listOf(-80f, 80f)) {
            for (vertical in listOf(-30f, 30f)) {
                val available = Offset(horizontal, vertical)
                val consumed = boundary.onPostScroll(Offset(20f, 10f), available, NestedScrollSource.UserInput)
                assertEquals(Offset(0f, vertical), available - consumed)
            }
        }
    }

    @Test
    fun settlingScrollCannotMoveParentHorizontally() {
        val available = Offset(-12f, 7f)
        val consumed = boundary.onPostScroll(Offset(-30f, 0f), available, NestedScrollSource.SideEffect)
        assertEquals(Offset(0f, 7f), available - consumed)
    }

    @Test
    fun remainingFlingInBothDirectionsLeavesVerticalVelocityForParent() = runBlocking {
        for (horizontal in listOf(-1_000f, 1_000f)) {
            for (vertical in listOf(-500f, 500f)) {
                val available = Velocity(horizontal, vertical)
                val consumed = boundary.onPostFling(Velocity(200f, -100f), available)
                assertEquals(Velocity(0f, vertical), available - consumed)
            }
        }
    }

    @Test
    fun fullyConsumedHorizontalMotionDoesNotInventParentConsumption() = runBlocking {
        assertEquals(
            Offset.Zero,
            boundary.onPostScroll(Offset(60f, 0f), Offset(0f, 25f), NestedScrollSource.UserInput),
        )
        assertEquals(Velocity.Zero, boundary.onPostFling(Velocity(800f, 0f), Velocity(0f, -300f)))
    }
}
