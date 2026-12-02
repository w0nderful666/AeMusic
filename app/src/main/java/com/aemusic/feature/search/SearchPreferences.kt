package com.aemusic.feature.search

import android.content.Context
import androidx.core.content.edit
import com.aemusic.provider.normalizeSearchQuery

class SearchPreferences(context: Context) {
    private val preferences = context.getSharedPreferences("search_preferences", Context.MODE_PRIVATE)
    var selectedSources: Set<String>
        get() = preferences.getStringSet("sources", DEFAULT_SOURCES)?.toSet().orEmpty().ifEmpty { setOf("local") }
        set(value) = preferences.edit { putStringSet("sources", value) }
    var history: List<String>
        get() = preferences.getString("history", "").orEmpty().split(SEPARATOR).filter(String::isNotBlank)
        set(value) = preferences.edit { putString("history", value.take(MAX_HISTORY).joinToString(SEPARATOR)) }

    fun record(query: String): List<String> = (listOf(normalizeSearchQuery(query)) + history.filterNot { it.equals(normalizeSearchQuery(query), true) })
        .filter(String::isNotBlank).take(MAX_HISTORY).also { history = it }

    private companion object {
        const val MAX_HISTORY = 8
        const val SEPARATOR = "\u001f"
        val DEFAULT_SOURCES = setOf("local", "netease", "qq", "migu", "kuwo", "bilibili")
    }
}
