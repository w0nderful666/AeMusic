package com.aemusic.design.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * Keeps a child horizontal list's edge drag and remaining fling inside its own area.
 * Apply before horizontalScroll, or to the modifier supplied to LazyRow.
 * Vertical deltas remain available to the surrounding page.
 */
internal fun Modifier.horizontalScrollBoundary(): Modifier = nestedScroll(HorizontalScrollBoundaryConnection)

internal object HorizontalScrollBoundaryConnection : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(available.x, 0f)
}
