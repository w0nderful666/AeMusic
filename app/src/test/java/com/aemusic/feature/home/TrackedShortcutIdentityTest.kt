package com.aemusic.feature.home

import com.aemusic.core.data.TrackedPlaylist
import org.junit.Assert.*
import org.junit.Test

class TrackedShortcutIdentityTest {
    private val playlists = listOf(
        TrackedPlaylist("123", "netease", "NetEase"),
        TrackedPlaylist("123", "bilibili", "Bilibili"),
    )

    @Test fun collidingSourcesHaveDistinctKeysAndBothRemainSelected() {
        val keys = playlists.map(::trackedHomeShortcutKey)
        assertEquals(listOf("tracked:netease:123", "tracked:bilibili:123"), keys)
        assertEquals(keys, migrateTrackedShortcutKeys(keys, playlists))
    }

    @Test fun legacySelectionPreservesItsPreviousFirstMatchAndNewOrder() {
        val migrated = migrateTrackedShortcutKeys(listOf("system:daily", "tracked:123", "tracked:bilibili:123"), playlists)
        assertEquals(listOf("system:daily", "tracked:netease:123", "tracked:bilibili:123"), migrated)
    }

    @Test fun migrationWaitsForTrackedDataAndPreservesEmptyPreferences() {
        val legacy = listOf("tracked:123")
        assertEquals(legacy, migrateTrackedShortcutKeys(legacy, emptyList()))
        assertNull(migrateTrackedShortcutKeys(null, playlists))
        assertEquals(emptyList<String>(), migrateTrackedShortcutKeys(emptyList(), playlists))
    }
}
