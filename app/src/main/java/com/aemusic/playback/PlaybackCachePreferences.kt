package com.aemusic.playback

import android.content.Context
import androidx.core.content.edit

class PlaybackCachePreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("playback_cache", Context.MODE_PRIVATE)
    var maxBytes: Long
        get() = preferences.getLong("max_bytes", DEFAULT_BYTES).coerceIn(MIN_BYTES, MAX_BYTES)
        set(value) = preferences.edit { putLong("max_bytes", value.coerceIn(MIN_BYTES, MAX_BYTES)) }
    var clearRequested: Boolean
        get() = preferences.getBoolean("clear_requested", false)
        set(value) = preferences.edit { putBoolean("clear_requested", value) }

    fun addListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = preferences.registerOnSharedPreferenceChangeListener(listener)

    companion object {
        const val DEFAULT_BYTES = 256L * 1024 * 1024
        const val MIN_BYTES = 64L * 1024 * 1024
        const val MAX_BYTES = 16L * 1024 * 1024 * 1024
        val OPTIONS = listOf(64L, 128L, 256L, 512L, 1024L, 2048L, 4096L, 8192L, 16384L).map { it * 1024 * 1024 }
    }
}
