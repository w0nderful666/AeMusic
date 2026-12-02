package com.aemusic.feature.shell

/** Accumulates intentional vertical travel, with a shorter path back to navigation. */
internal class DockScrollPolicy(private val collapseDistance: Float, private val expandDistance: Float) {
    private var travel = 0f

    init {
        require(collapseDistance.isFinite() && collapseDistance > 0)
        require(expandDistance.isFinite() && expandDistance > 0)
    }

    fun reset() { travel = 0f }

    fun onScroll(deltaY: Float, expanded: Boolean): Boolean {
        if (!deltaY.isFinite() || deltaY == 0f) return expanded
        if ((travel < 0f && deltaY > 0f) || (travel > 0f && deltaY < 0f)) travel = 0f
        travel = (travel + deltaY).coerceIn(-collapseDistance, expandDistance)
        return when {
            expanded && travel <= -collapseDistance -> false.also { reset() }
            !expanded && travel >= expandDistance -> true.also { reset() }
            else -> expanded
        }
    }
}
