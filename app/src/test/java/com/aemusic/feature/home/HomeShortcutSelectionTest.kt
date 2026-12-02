package com.aemusic.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeShortcutSelectionTest {
    private val available = listOf("liked", "daily", "fm", "a", "b", "c", "d")

    @Test fun firstLaunchShowsSixDefaultsButExplicitEmptyStaysEmpty() {
        assertEquals(available.take(6), resolveHomeShortcuts(null, available))
        assertEquals(emptyList<String>(), resolveHomeShortcuts(emptyList(), available))
    }

    @Test fun unpinAndRemovedPlaylistsDoNotBringOtherPinsBack() {
        assertEquals(listOf("b", "fm"), resolveHomeShortcuts(listOf("b", "removed", "fm", "b"), available))
    }

    @Test fun explicitSelectionSupportsUpToNineShortcutsAndTruncatesPastNine() {
        val expandedAvailable = (1..12).map { "k$it" }
        assertEquals(expandedAvailable.take(6), resolveHomeShortcuts(null, expandedAvailable))
        assertEquals(
            expandedAvailable.take(MAX_HOME_SHORTCUTS),
            resolveHomeShortcuts(expandedAvailable, expandedAvailable),
        )
        assertEquals(9, MAX_HOME_SHORTCUTS)
    }
}
