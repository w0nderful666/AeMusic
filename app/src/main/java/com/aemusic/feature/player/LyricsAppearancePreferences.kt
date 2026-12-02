package com.aemusic.feature.player

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class LyricsAppearance(
    val fontSizeSp: Float = 24f,
    val weight: Int = 600,
    val shadow: Boolean = true,
    val colorMode: String = "Auto",
    val centered: Boolean = true,
) {
    fun normalized(): LyricsAppearance = copy(
        fontSizeSp = fontSizeSp.takeIf(Float::isFinite)?.coerceIn(16f, 44f) ?: 24f,
        weight = weight.coerceIn(400, 800),
        colorMode = colorMode.takeIf { it in listOf("Auto", "White", "Ivory", "Mint", "Pink", "Dark") } ?: "Auto",
    )
}

class LyricsAppearancePreferences(context: Context) {
    private val preferences = context.getSharedPreferences("lyrics_appearance", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    var value: LyricsAppearance
        get() = runCatching {
            json.decodeFromString<LyricsAppearance>(preferences.getString("appearance", "{}").orEmpty()).normalized()
        }.getOrDefault(LyricsAppearance())
        set(value) { preferences.edit { putString("appearance", json.encodeToString(value.normalized())) } }
}
