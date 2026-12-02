package com.aemusic.feature.home

import com.aemusic.core.data.TrackedPlaylist

internal fun trackedHomeShortcutKey(playlist: TrackedPlaylist): String = "tracked:${playlist.source}:${playlist.id}"

internal fun migrateTrackedShortcutKeys(saved: List<String>?, playlists: List<TrackedPlaylist>): List<String>? {
    val qualifiedKeys = playlists.mapTo(hashSetOf(), ::trackedHomeShortcutKey)
    return saved?.map { key ->
        if (!key.startsWith("tracked:") || key in qualifiedKeys) key else {
            playlists.firstOrNull { it.id == key.removePrefix("tracked:") }?.let(::trackedHomeShortcutKey) ?: key
        }
    }?.distinct()
}
