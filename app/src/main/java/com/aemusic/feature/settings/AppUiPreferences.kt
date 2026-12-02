package com.aemusic.feature.settings

import android.content.Context
import androidx.core.content.edit
import com.aemusic.design.effect.AeGlassSpec
import com.aemusic.design.haptic.AeHapticProfile
import com.aemusic.design.haptic.AeHapticSpec
import com.aemusic.design.theme.AeColorMode
import com.aemusic.design.theme.ArtworkBackdropStyle
import com.aemusic.design.theme.ArtworkColorStrategy
import com.aemusic.playback.DEFAULT_QUEUE_PAGE_SIZE
import com.aemusic.playback.normalizeQueuePageSize

/** Small persistence boundary for UI preferences and cloud sync configuration. */
class AppUiPreferences(context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    private val lyricsPreferences = context.getSharedPreferences("lyrics_preferences", Context.MODE_PRIVATE)

    var language: String?
        get() = preferences.getString(KEY_LANGUAGE, null)
        set(value) { preferences.edit { putString(KEY_LANGUAGE, value) } }

    var colorMode: AeColorMode
        get() = preferences.getString(KEY_COLOR_MODE, null)
            ?.let { raw -> AeColorMode.entries.firstOrNull { it.name == raw } }
            ?: AeColorMode.SYSTEM
        set(value) { preferences.edit { putString(KEY_COLOR_MODE, value.name) } }

    var fourTabs: Boolean
        get() = preferences.getBoolean(KEY_FOUR_TABS, true)
        set(value) { preferences.edit { putBoolean(KEY_FOUR_TABS, value) } }

    var immersiveTitles: Boolean
        get() = preferences.getBoolean(KEY_IMMERSIVE_TITLES, true)
        set(value) { preferences.edit { putBoolean(KEY_IMMERSIVE_TITLES, value) } }

    var artworkColors: Boolean
        get() = preferences.getBoolean(KEY_ARTWORK_COLORS, true)
        set(value) { preferences.edit { putBoolean(KEY_ARTWORK_COLORS, value) } }

    var artworkBackdropStyle: ArtworkBackdropStyle
        get() = ArtworkBackdropStyle.entries.firstOrNull { it.name == preferences.getString(KEY_ARTWORK_STYLE, null) }
            ?: ArtworkBackdropStyle.GRADIENT
        set(value) { preferences.edit { putString(KEY_ARTWORK_STYLE, value.name) } }

    var appArtworkBackdropStyle: ArtworkBackdropStyle
        get() = ArtworkBackdropStyle.entries.firstOrNull { it.name == preferences.getString(KEY_APP_ARTWORK_STYLE, null) }
            ?: ArtworkBackdropStyle.GRADIENT
        set(value) { preferences.edit { putString(KEY_APP_ARTWORK_STYLE, value.name) } }

    var artworkColorStrategy: ArtworkColorStrategy
        get() = ArtworkColorStrategy.entries.firstOrNull { it.name == preferences.getString(KEY_ARTWORK_STRATEGY, null) }
            ?: ArtworkColorStrategy.BALANCED
        set(value) { preferences.edit { putString(KEY_ARTWORK_STRATEGY, value.name) } }

    var colorStrength: Float
        get() = preferences.getFloat(KEY_COLOR_STRENGTH, 0.85f)
        set(value) { preferences.edit { putFloat(KEY_COLOR_STRENGTH, value.coerceIn(0f, 1.5f)) } }

    var glassClarity: Float
        get() = preferences.getFloat(KEY_GLASS_CLARITY, AeGlassSpec.Default.surfaceOpacity)
        set(value) { preferences.edit { putFloat(KEY_GLASS_CLARITY, value.coerceIn(AeGlassSpec.MinSurfaceOpacity, AeGlassSpec.MaxSurfaceOpacity)) } }

    var glassBlurRadius: Float
        get() = preferences.getFloat(KEY_GLASS_BLUR_RADIUS, AeGlassSpec.Default.blurRadiusDp)
        set(value) { preferences.edit { putFloat(KEY_GLASS_BLUR_RADIUS, value.coerceIn(AeGlassSpec.MinBlurRadius, AeGlassSpec.MaxBlurRadius)) } }

    var glassWaterFilm: Float
        get() = preferences.getFloat(KEY_GLASS_WATER_FILM, AeGlassSpec.Default.waterFilmStrength)
        set(value) { preferences.edit { putFloat(KEY_GLASS_WATER_FILM, value.coerceIn(0f, 1f)) } }

    var glassRefractionStrength: Float
        get() = preferences.getFloat(KEY_GLASS_REFRACTION, AeGlassSpec.Default.refractionStrength)
        set(value) { preferences.edit { putFloat(KEY_GLASS_REFRACTION, value.coerceIn(0f, 1f)) } }

    var glassTintStrength: Float
        get() = preferences.getFloat(KEY_GLASS_TINT_STRENGTH, AeGlassSpec.Default.tintStrength)
        set(value) { preferences.edit { putFloat(KEY_GLASS_TINT_STRENGTH, value.coerceIn(0f, AeGlassSpec.MaxTintStrength)) } }

    var glassBorderWidth: Float
        get() = preferences.getFloat(KEY_GLASS_BORDER_WIDTH, AeGlassSpec.Default.borderWidthDp)
        set(value) { preferences.edit { putFloat(KEY_GLASS_BORDER_WIDTH, value.coerceIn(AeGlassSpec.MinBorderWidth, AeGlassSpec.MaxBorderWidth)) } }

    var glassShadowElevation: Float
        get() = preferences.getFloat(KEY_GLASS_SHADOW_ELEVATION, AeGlassSpec.Default.shadowElevationDp)
        set(value) { preferences.edit { putFloat(KEY_GLASS_SHADOW_ELEVATION, value.coerceIn(0f, AeGlassSpec.MaxShadowElevation)) } }

    var glassSpec: AeGlassSpec
        get() = AeGlassSpec(
            enabled = glassEnabled,
            blurRadiusDp = glassBlurRadius,
            surfaceOpacity = glassClarity,
            tintStrength = glassTintStrength,
            waterFilmStrength = glassWaterFilm,
            refractionStrength = glassRefractionStrength,
            borderWidthDp = glassBorderWidth,
            shadowElevationDp = glassShadowElevation,
        ).normalized()
        set(value) {
            val spec = value.normalized()
            preferences.edit {
                putBoolean(KEY_GLASS_ENABLED, spec.enabled)
                putFloat(KEY_GLASS_BLUR_RADIUS, spec.blurRadiusDp)
                putFloat(KEY_GLASS_CLARITY, spec.surfaceOpacity)
                putFloat(KEY_GLASS_TINT_STRENGTH, spec.tintStrength)
                putFloat(KEY_GLASS_WATER_FILM, spec.waterFilmStrength)
                putFloat(KEY_GLASS_REFRACTION, spec.refractionStrength)
                putFloat(KEY_GLASS_BORDER_WIDTH, spec.borderWidthDp)
                putFloat(KEY_GLASS_SHADOW_ELEVATION, spec.shadowElevationDp)
            }
        }

    var artworkBackground: Boolean
        get() = preferences.getBoolean(KEY_ARTWORK_BACKGROUND, true)
        set(value) { preferences.edit { putBoolean(KEY_ARTWORK_BACKGROUND, value) } }

    var cdArtworkEnabled: Boolean
        get() = preferences.getBoolean("cd_artwork_enabled", false)
        set(value) { preferences.edit { putBoolean("cd_artwork_enabled", value) } }

    var longPressCoverPreviewEnabled: Boolean
        get() = preferences.getBoolean(KEY_LONG_PRESS_COVER_PREVIEW, false)
        set(value) { preferences.edit { putBoolean(KEY_LONG_PRESS_COVER_PREVIEW, value) } }

    var glassEnabled: Boolean
        get() = preferences.getBoolean(KEY_GLASS_ENABLED, true)
        set(value) { preferences.edit { putBoolean(KEY_GLASS_ENABLED, value) } }

    var hapticEnabled: Boolean
        get() = preferences.getBoolean(KEY_HAPTIC_ENABLED, AeHapticSpec.Default.enabled)
        set(value) { preferences.edit { putBoolean(KEY_HAPTIC_ENABLED, value) } }

    var hapticStrength: Float
        get() = preferences.getFloat(KEY_HAPTIC_STRENGTH, AeHapticSpec.Default.strength)
        set(value) {
            preferences.edit {
                putFloat(KEY_HAPTIC_STRENGTH, value.coerceIn(AeHapticSpec.MinStrength, AeHapticSpec.MaxStrength))
            }
        }

    var hapticProfile: AeHapticProfile
        get() = preferences.getString(KEY_HAPTIC_PROFILE, null)
            ?.let { raw -> AeHapticProfile.entries.firstOrNull { it.name == raw } }
            ?: AeHapticSpec.Default.profile
        set(value) { preferences.edit { putString(KEY_HAPTIC_PROFILE, value.name) } }

    var sliderHapticsEnabled: Boolean
        get() = preferences.getBoolean(KEY_SLIDER_HAPTICS_ENABLED, AeHapticSpec.Default.sliderHapticsEnabled)
        set(value) { preferences.edit { putBoolean(KEY_SLIDER_HAPTICS_ENABLED, value) } }

    var sliderStepGranularity: Float
        get() = preferences.getFloat(KEY_SLIDER_STEP_GRANULARITY, AeHapticSpec.Default.sliderStepGranularity)
        set(value) {
            preferences.edit {
                putFloat(KEY_SLIDER_STEP_GRANULARITY, value.coerceIn(AeHapticSpec.MinGranularity, AeHapticSpec.MaxGranularity))
            }
        }

    var hapticSpec: AeHapticSpec
        get() = AeHapticSpec(
            enabled = hapticEnabled,
            strength = hapticStrength,
            profile = hapticProfile,
            sliderHapticsEnabled = sliderHapticsEnabled,
            sliderStepGranularity = sliderStepGranularity,
        ).normalized()
        set(value) {
            val spec = value.normalized()
            preferences.edit {
                putBoolean(KEY_HAPTIC_ENABLED, spec.enabled)
                putFloat(KEY_HAPTIC_STRENGTH, spec.strength)
                putString(KEY_HAPTIC_PROFILE, spec.profile.name)
                putBoolean(KEY_SLIDER_HAPTICS_ENABLED, spec.sliderHapticsEnabled)
                putFloat(KEY_SLIDER_STEP_GRANULARITY, spec.sliderStepGranularity)
            }
        }

    var defaultStreamQuality: String
        get() = preferences.getString(KEY_DEFAULT_STREAM_QUALITY, "Auto") ?: "Auto"
        set(value) { preferences.edit { putString(KEY_DEFAULT_STREAM_QUALITY, value) } }

    var nextTrackPrefetch: Boolean
        get() = preferences.getBoolean(KEY_NEXT_TRACK_PREFETCH, true)
        set(value) { preferences.edit { putBoolean(KEY_NEXT_TRACK_PREFETCH, value) } }

    var bilibiliBatchCount: Int
        get() = preferences.getInt(KEY_BILIBILI_BATCH_COUNT, 15)
        set(value) { preferences.edit { putInt(KEY_BILIBILI_BATCH_COUNT, value) } }

    var queueDisplayPageSize: Int
        get() = normalizeQueuePageSize(preferences.getInt(KEY_QUEUE_DISPLAY_PAGE_SIZE, DEFAULT_QUEUE_PAGE_SIZE))
        set(value) { preferences.edit { putInt(KEY_QUEUE_DISPLAY_PAGE_SIZE, normalizeQueuePageSize(value)) } }

    var preferredLyricsSource: String
        get() = lyricsPreferences.getString("source", null)
            ?: preferences.getString(KEY_PREFERRED_LYRICS_SOURCE, "Auto") ?: "Auto"
        set(value) {
            lyricsPreferences.edit { putString("source", value) }
            preferences.edit { putString(KEY_PREFERRED_LYRICS_SOURCE, value) }
        }

    var showSourceReplacementBadge: Boolean
        get() = preferences.getBoolean(KEY_SHOW_SOURCE_BADGE, true)
        set(value) { preferences.edit { putBoolean(KEY_SHOW_SOURCE_BADGE, value) } }

    var webDavServerUrl: String
        get() = preferences.getString(KEY_WEBDAV_SERVER_URL, "") ?: ""
        set(value) { preferences.edit { putString(KEY_WEBDAV_SERVER_URL, value) } }

    var webDavUsername: String
        get() = preferences.getString(KEY_WEBDAV_USERNAME, "") ?: ""
        set(value) { preferences.edit { putString(KEY_WEBDAV_USERNAME, value) } }

    var webDavPassword: String
        get() = preferences.getString(KEY_WEBDAV_PASSWORD, "") ?: ""
        set(value) { preferences.edit { putString(KEY_WEBDAV_PASSWORD, value) } }

    var webDavPath: String
        get() = preferences.getString(KEY_WEBDAV_PATH, "/AeMusic/playlists.json") ?: "/AeMusic/playlists.json"
        set(value) { preferences.edit { putString(KEY_WEBDAV_PATH, value) } }

    var webDavMusicPath: String
        get() = initialWebDavMusicPath(preferences.getString(KEY_WEBDAV_MUSIC_PATH, null), webDavPath)
        set(value) { preferences.edit { putString(KEY_WEBDAV_MUSIC_PATH, value.trim()) } }

    var navidromeServerUrl: String
        get() = preferences.getString(KEY_NAVIDROME_SERVER_URL, "") ?: ""
        set(value) { preferences.edit { putString(KEY_NAVIDROME_SERVER_URL, value) } }

    var navidromeUsername: String
        get() = preferences.getString(KEY_NAVIDROME_USERNAME, "") ?: ""
        set(value) { preferences.edit { putString(KEY_NAVIDROME_USERNAME, value) } }

    var navidromeToken: String
        get() = preferences.getString(KEY_NAVIDROME_TOKEN, "") ?: ""
        set(value) { preferences.edit { putString(KEY_NAVIDROME_TOKEN, value) } }

    fun clearLegacyWebDavPassword() = preferences.edit { remove(KEY_WEBDAV_PASSWORD) }

    fun clearLegacyNavidromeToken() = preferences.edit { remove(KEY_NAVIDROME_TOKEN) }

    var homeShortcutPlaylists: List<String>?
        get() = preferences.getString(KEY_HOME_SHORTCUT_PLAYLISTS, null)
            ?.split(",")?.filter(String::isNotBlank)
        set(value) {
            preferences.edit {
                if (value == null) remove(KEY_HOME_SHORTCUT_PLAYLISTS)
                else putString(KEY_HOME_SHORTCUT_PLAYLISTS, value.joinToString(","))
            }
        }

    private companion object {
        const val FILE_NAME = "aemusic_ui"
        const val KEY_LANGUAGE = "language"
        const val KEY_COLOR_MODE = "color_mode"
        const val KEY_FOUR_TABS = "four_tabs"
        const val KEY_IMMERSIVE_TITLES = "immersive_titles"
        const val KEY_ARTWORK_COLORS = "artwork_colors"
        const val KEY_COLOR_STRENGTH = "color_strength"
        const val KEY_ARTWORK_STYLE = "artwork_backdrop_style"
        const val KEY_APP_ARTWORK_STYLE = "app_artwork_backdrop_style"
        const val KEY_ARTWORK_STRATEGY = "artwork_color_strategy"
        const val KEY_GLASS_CLARITY = "glass_clarity"
        const val KEY_GLASS_BLUR_RADIUS = "glass_blur_radius"
        const val KEY_GLASS_WATER_FILM = "glass_water_film"
        const val KEY_GLASS_REFRACTION = "glass_refraction"
        const val KEY_GLASS_TINT_STRENGTH = "glass_tint_strength"
        const val KEY_GLASS_BORDER_WIDTH = "glass_border_width"
        const val KEY_GLASS_SHADOW_ELEVATION = "glass_shadow_elevation"
        const val KEY_ARTWORK_BACKGROUND = "artwork_background"
        const val KEY_LONG_PRESS_COVER_PREVIEW = "long_press_cover_preview_enabled"
        const val KEY_GLASS_ENABLED = "glass_enabled"
        const val KEY_DEFAULT_STREAM_QUALITY = "default_stream_quality"
        const val KEY_NEXT_TRACK_PREFETCH = "next_track_prefetch"
        const val KEY_BILIBILI_BATCH_COUNT = "bilibili_batch_count"
        const val KEY_QUEUE_DISPLAY_PAGE_SIZE = "queue_display_page_size"
        const val KEY_PREFERRED_LYRICS_SOURCE = "preferred_lyrics_source"
        const val KEY_SHOW_SOURCE_BADGE = "show_source_replacement_badge"
        const val KEY_WEBDAV_SERVER_URL = "webdav_server_url"
        const val KEY_WEBDAV_USERNAME = "webdav_username"
        const val KEY_WEBDAV_PASSWORD = "webdav_password"
        const val KEY_WEBDAV_PATH = "webdav_path"
        const val KEY_WEBDAV_MUSIC_PATH = "webdav_music_path"
        const val KEY_NAVIDROME_SERVER_URL = "navidrome_server_url"
        const val KEY_NAVIDROME_USERNAME = "navidrome_username"
        const val KEY_NAVIDROME_TOKEN = "navidrome_token"
        const val KEY_HOME_SHORTCUT_PLAYLISTS = "home_shortcut_playlists"
        const val KEY_HAPTIC_ENABLED = "haptic_enabled"
        const val KEY_HAPTIC_STRENGTH = "haptic_strength"
        const val KEY_HAPTIC_PROFILE = "haptic_profile"
        const val KEY_SLIDER_HAPTICS_ENABLED = "slider_haptics_enabled"
        const val KEY_SLIDER_STEP_GRANULARITY = "slider_step_granularity"
    }
}

internal fun initialWebDavMusicPath(explicit: String?, legacyPath: String): String =
    explicit?.trim() ?: legacyPath.trim().takeUnless { it.trimEnd('/').endsWith(".json", ignoreCase = true) }.orEmpty()
