package com.aemusic.core.backup

import com.aemusic.BuildConfig
import com.aemusic.core.data.CoverArtRepository
import com.aemusic.core.data.OrganizationImportPreview
import com.aemusic.core.data.TrackOrganizationBackup
import com.aemusic.core.data.TrackOrganizationState
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.data.TrackedPlaylistStore
import com.aemusic.core.data.previewOrganizationImport
import com.aemusic.core.data.toPortableTrackId
import com.aemusic.core.database.FavoriteTrackEntity
import com.aemusic.core.database.LibraryDataRepository
import com.aemusic.core.database.LocalPlaylistEntity
import com.aemusic.core.database.LocalPlaylistTrackEntity
import com.aemusic.core.database.LyricBindingEntity
import com.aemusic.core.database.PlayHistoryEntity
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.TrackSnapshotEntity
import com.aemusic.design.haptic.AeHapticProfile
import com.aemusic.design.theme.AeColorMode
import com.aemusic.design.theme.ArtworkBackdropStyle
import com.aemusic.design.theme.ArtworkColorStrategy
import com.aemusic.feature.search.SearchPreferences
import com.aemusic.feature.settings.AppUiPreferences
import com.aemusic.feature.player.LyricsAppearance
import com.aemusic.feature.player.LyricsAppearancePreferences
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.updates.SourceBundle
import com.aemusic.core.updates.MAX_SOURCE_CONFIGURATION_CHARS
import com.aemusic.core.updates.sourcesJson
import com.aemusic.core.updates.validateBundle
import com.aemusic.core.updates.validateHttpAddress
import com.aemusic.playback.AudioListeningBackup
import com.aemusic.playback.DEFAULT_QUEUE_PAGE_SIZE
import com.aemusic.playback.NightPlaybackController
import com.aemusic.playback.PlaybackCachePreferences
import com.aemusic.playback.normalizeQueuePageSize
import com.aemusic.provider.lyrics.LyricsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

@Serializable
data class UiPreferencesBackup(
    val language: String? = null,
    val colorMode: String? = null,
    val fourTabs: Boolean = true,
    val immersiveTitles: Boolean = true,
    val artworkColors: Boolean = true,
    val artworkBackdropStyle: String = ArtworkBackdropStyle.GRADIENT.name,
    val appArtworkBackdropStyle: String = ArtworkBackdropStyle.GRADIENT.name,
    val artworkColorStrategy: String = ArtworkColorStrategy.BALANCED.name,
    val colorStrength: Float = 0.72f,
    val glassEnabled: Boolean = true,
    val glassClarity: Float = 0.78f,
    val glassBlurRadius: Float = 24f,
    val glassWaterFilm: Float = 0.55f,
    val glassRefractionStrength: Float = 0.65f,
    val glassTintStrength: Float = 0.12f,
    val glassBorderWidth: Float = 1.2f,
    val glassShadowElevation: Float = 6f,
    val artworkBackground: Boolean = true,
    val cdArtworkEnabled: Boolean = false,
    val longPressCoverPreviewEnabled: Boolean = false,
    val defaultStreamQuality: String = "Auto",
    val nextTrackPrefetch: Boolean = true,
    val bilibiliBatchCount: Int = 15,
    val queueDisplayPageSize: Int = DEFAULT_QUEUE_PAGE_SIZE,
    val preferredLyricsSource: String = "Auto",
    val showSourceReplacementBadge: Boolean = true,
    val webDavServerUrl: String = "",
    val webDavUsername: String = "",
    val webDavPath: String = "/AeMusic/playlists.json",
    val webDavMusicPath: String = "",
    val navidromeServerUrl: String = "",
    val navidromeUsername: String = "",
    val homeShortcutPlaylists: List<String>? = null,
    val hapticEnabled: Boolean = true,
    val hapticStrength: Float = 0.80f,
    val hapticProfile: String? = null,
    val sliderHapticsEnabled: Boolean = true,
    val sliderStepGranularity: Float = 0.02f,
)

@Serializable
data class SettingsBackupBundle(
    val formatVersion: Int = 1,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val appVersion: String = "",
    val preferences: UiPreferencesBackup = UiPreferencesBackup(),
    val trackedPlaylists: List<TrackedPlaylist> = emptyList(),
    val favorites: List<FavoriteTrackEntity> = emptyList(),
    val playlists: List<LocalPlaylistEntity> = emptyList(),
    val playlistTracks: List<LocalPlaylistTrackEntity> = emptyList(),
    val snapshots: List<TrackSnapshotEntity> = emptyList(),
    val lyricBindings: List<LyricBindingEntity> = emptyList(),
    val lyricsAppearance: LyricsAppearance? = null,
    val customSourcesJson: String? = null,
    val sourceSubscriptionUrl: String? = null,
    val trackOrganization: TrackOrganizationBackup? = null,
    val coverOverrides: Map<String, String> = emptyMap(),
    val playHistory: List<PlayHistoryEntity> = emptyList(),
    val audioListening: AudioListeningBackup? = null,
    val lyricOffsets: Map<String, Long> = emptyMap(),
    val searchSources: List<String>? = null,
    val searchHistory: List<String> = emptyList(),
    val playbackCacheMaxBytes: Long? = null,
    val portableSnapshotIds: Map<String, String> = emptyMap(),
)

data class ImportSummary(
    val favoritesCount: Int,
    val playlistsCount: Int,
    val trackedPlaylistsCount: Int,
    val lyricBindingsCount: Int,
    val playHistoryCount: Int = 0,
    val lyricOffsetsCount: Int = 0,
    val trimsCount: Int = 0,
)

data class BackupImportPreview(
    val appVersion: String,
    val favoritesCount: Int,
    val playlistsCount: Int,
    val trackedPlaylistsCount: Int,
    val lyricBindingsCount: Int,
    val organization: OrganizationImportPreview? = null,
    val playHistoryCount: Int = 0,
    val lyricOffsetsCount: Int = 0,
    val hasAudioListening: Boolean = false,
    val trimsCount: Int = 0,
)

internal fun decodeSettingsBackup(payload: String): SettingsBackupBundle {
    val parser = Json { ignoreUnknownKeys = true }
    val root = parser.parseToJsonElement(payload) as? JsonObject
        ?: error("Invalid AeMusic backup")
    require((root["formatVersion"] as? JsonPrimitive)?.intOrNull == 1 && root["preferences"] is JsonObject) {
        "Invalid or unsupported AeMusic backup"
    }
    return parser.decodeFromString<SettingsBackupBundle>(payload)
}

internal fun TrackSnapshotEntity.forBackup(): TrackSnapshotEntity =
    if (sourceId == "navidrome") copy(artworkKey = null) else this

private fun TrackSnapshotEntity.portableKeyForBackup(): String = toPortableTrackId(
    key = TrackKey(sourceId, trackId),
    ref = if (playbackKind == "local") null else PlaybackReference.Provider(MusicSourceId(sourceId), playbackValue, playbackPartId),
).portableKey()

class SettingsBackupManager(
    private val preferences: AppUiPreferences,
    private val trackedPlaylistStore: TrackedPlaylistStore,
    private val libraryDataRepository: LibraryDataRepository,
    private val lyricsAppearancePreferences: LyricsAppearancePreferences? = null,
    private val exportSources: () -> String? = { null },
    private val importSources: suspend (String) -> Unit = {},
    private val exportSubscription: () -> String? = { null },
    private val importSubscription: suspend (String) -> Unit = {},
    private val trackOrganizationStore: TrackOrganizationStore? = null,
    private val coverArtRepository: CoverArtRepository? = null,
    private val nightPlaybackController: NightPlaybackController? = null,
    private val lyricsRepository: LyricsRepository? = null,
    private val playbackCachePreferences: PlaybackCachePreferences? = null,
    private val searchPreferences: SearchPreferences? = null,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val prefBackup = UiPreferencesBackup(
            language = preferences.language,
            colorMode = preferences.colorMode.name,
            fourTabs = preferences.fourTabs,
            immersiveTitles = preferences.immersiveTitles,
            artworkColors = preferences.artworkColors,
            artworkBackdropStyle = preferences.artworkBackdropStyle.name,
            appArtworkBackdropStyle = preferences.appArtworkBackdropStyle.name,
            artworkColorStrategy = preferences.artworkColorStrategy.name,
            colorStrength = preferences.colorStrength,
            glassEnabled = preferences.glassEnabled,
            glassClarity = preferences.glassClarity,
            glassBlurRadius = preferences.glassBlurRadius,
            glassWaterFilm = preferences.glassWaterFilm,
            glassRefractionStrength = preferences.glassRefractionStrength,
            glassTintStrength = preferences.glassTintStrength,
            glassBorderWidth = preferences.glassBorderWidth,
            glassShadowElevation = preferences.glassShadowElevation,
            artworkBackground = preferences.artworkBackground,
            cdArtworkEnabled = preferences.cdArtworkEnabled,
            longPressCoverPreviewEnabled = preferences.longPressCoverPreviewEnabled,
            defaultStreamQuality = preferences.defaultStreamQuality,
            nextTrackPrefetch = preferences.nextTrackPrefetch,
            bilibiliBatchCount = preferences.bilibiliBatchCount,
            queueDisplayPageSize = preferences.queueDisplayPageSize,
            preferredLyricsSource = preferences.preferredLyricsSource,
            showSourceReplacementBadge = preferences.showSourceReplacementBadge,
            webDavServerUrl = preferences.webDavServerUrl,
            webDavUsername = preferences.webDavUsername,
            webDavPath = preferences.webDavPath,
            webDavMusicPath = preferences.webDavMusicPath,
            navidromeServerUrl = preferences.navidromeServerUrl,
            navidromeUsername = preferences.navidromeUsername,
            homeShortcutPlaylists = preferences.homeShortcutPlaylists,
            hapticEnabled = preferences.hapticEnabled,
            hapticStrength = preferences.hapticStrength,
            hapticProfile = preferences.hapticProfile.name,
            sliderHapticsEnabled = preferences.sliderHapticsEnabled,
            sliderStepGranularity = preferences.sliderStepGranularity,
        )

        val snapshots = libraryDataRepository.allTrackSnapshots().map { it.forBackup() }
        val portableIds = snapshots.associate { row ->
            "${row.sourceId}:${row.trackId}" to row.portableKeyForBackup()
        }

        val bundle = SettingsBackupBundle(
            formatVersion = 1,
            exportedAtEpochMs = System.currentTimeMillis(),
            appVersion = BuildConfig.VERSION_NAME,
            preferences = prefBackup,
            trackedPlaylists = trackedPlaylistStore.playlists.value,
            favorites = libraryDataRepository.allFavorites(),
            playlists = libraryDataRepository.allPlaylists(),
            playlistTracks = libraryDataRepository.allPlaylistTracks(),
            snapshots = snapshots,
            lyricBindings = libraryDataRepository.allLyricBindings(),
            lyricsAppearance = lyricsAppearancePreferences?.value,
            customSourcesJson = exportSources(),
            sourceSubscriptionUrl = exportSubscription(),
            trackOrganization = trackOrganizationStore?.exportBackup(),
            coverOverrides = coverArtRepository?.exportOverrides().orEmpty(),
            playHistory = libraryDataRepository.allPlayHistory(),
            audioListening = nightPlaybackController?.exportSettingsBackup(),
            lyricOffsets = lyricsRepository?.exportOffsets().orEmpty(),
            searchSources = searchPreferences?.selectedSources?.toList(),
            searchHistory = searchPreferences?.history.orEmpty(),
            playbackCacheMaxBytes = playbackCachePreferences?.maxBytes,
            portableSnapshotIds = portableIds,
        )

        json.encodeToString(bundle)
    }

    suspend fun previewBackupJson(jsonString: String): Result<BackupImportPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val bundle = decodeSettingsBackup(jsonString)
            bundle.customSourcesJson?.let {
                require(it.length <= MAX_SOURCE_CONFIGURATION_CHARS) { "Source configuration is too large" }
                validateBundle(sourcesJson.decodeFromString<SourceBundle>(it))
            }
            bundle.sourceSubscriptionUrl?.takeIf(String::isNotBlank)?.let(::validateHttpAddress)
            val orgPreview = bundle.trackOrganization?.let { incoming ->
                previewOrganizationImport(
                    current = trackOrganizationStore?.state?.value ?: TrackOrganizationState(),
                    incoming = incoming,
                )
            }
            BackupImportPreview(
                appVersion = bundle.appVersion,
                favoritesCount = bundle.favorites.size,
                playlistsCount = bundle.playlists.size,
                trackedPlaylistsCount = bundle.trackedPlaylists.size,
                lyricBindingsCount = bundle.lyricBindings.size,
                organization = orgPreview,
                playHistoryCount = bundle.playHistory.size,
                lyricOffsetsCount = bundle.lyricOffsets.size,
                hasAudioListening = bundle.audioListening != null,
                trimsCount = bundle.trackOrganization?.trackTrims?.size ?: 0,
            )
        }
    }

    suspend fun importBackupJson(jsonString: String): Result<ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val bundle = decodeSettingsBackup(jsonString)
            bundle.customSourcesJson?.let {
                require(it.length <= MAX_SOURCE_CONFIGURATION_CHARS) { "Source configuration is too large" }
                validateBundle(sourcesJson.decodeFromString<SourceBundle>(it))
            }
            bundle.sourceSubscriptionUrl?.takeIf(String::isNotBlank)?.let(::validateHttpAddress)

            val p = bundle.preferences
            p.language?.let { preferences.language = it }
            p.colorMode?.let { raw ->
                AeColorMode.entries.firstOrNull { it.name == raw }?.let { preferences.colorMode = it }
            }
            preferences.fourTabs = p.fourTabs
            preferences.immersiveTitles = p.immersiveTitles
            preferences.artworkColors = p.artworkColors
            preferences.artworkBackdropStyle = ArtworkBackdropStyle.entries.firstOrNull { it.name == p.artworkBackdropStyle }
                ?: ArtworkBackdropStyle.GRADIENT
            preferences.appArtworkBackdropStyle = ArtworkBackdropStyle.entries.firstOrNull { it.name == p.appArtworkBackdropStyle }
                ?: ArtworkBackdropStyle.GRADIENT
            preferences.artworkColorStrategy = ArtworkColorStrategy.entries.firstOrNull { it.name == p.artworkColorStrategy }
                ?: ArtworkColorStrategy.BALANCED
            preferences.colorStrength = p.colorStrength
            preferences.glassEnabled = p.glassEnabled
            preferences.glassClarity = p.glassClarity
            preferences.glassBlurRadius = p.glassBlurRadius
            preferences.glassWaterFilm = p.glassWaterFilm
            preferences.glassRefractionStrength = p.glassRefractionStrength
            preferences.glassTintStrength = p.glassTintStrength
            preferences.glassBorderWidth = p.glassBorderWidth
            preferences.glassShadowElevation = p.glassShadowElevation
            preferences.artworkBackground = p.artworkBackground
            preferences.cdArtworkEnabled = p.cdArtworkEnabled
            preferences.longPressCoverPreviewEnabled = p.longPressCoverPreviewEnabled
            preferences.defaultStreamQuality = p.defaultStreamQuality
            preferences.nextTrackPrefetch = p.nextTrackPrefetch
            preferences.bilibiliBatchCount = p.bilibiliBatchCount
            preferences.queueDisplayPageSize = normalizeQueuePageSize(p.queueDisplayPageSize)
            preferences.preferredLyricsSource = p.preferredLyricsSource
            preferences.showSourceReplacementBadge = p.showSourceReplacementBadge
            if (preferences.webDavServerUrl.isBlank() && p.webDavServerUrl.isNotBlank()) {
                preferences.webDavServerUrl = p.webDavServerUrl
                preferences.webDavUsername = p.webDavUsername
                preferences.webDavPath = p.webDavPath.ifBlank { preferences.webDavPath }
                preferences.webDavMusicPath = p.webDavMusicPath
            }
            if (preferences.navidromeServerUrl.isBlank() && p.navidromeServerUrl.isNotBlank()) {
                preferences.navidromeServerUrl = p.navidromeServerUrl
                preferences.navidromeUsername = p.navidromeUsername
            }
            p.homeShortcutPlaylists?.let { preferences.homeShortcutPlaylists = it }
            preferences.hapticEnabled = p.hapticEnabled
            preferences.hapticStrength = p.hapticStrength
            p.hapticProfile?.let { raw ->
                AeHapticProfile.entries.firstOrNull { it.name == raw }?.let { preferences.hapticProfile = it }
            }
            preferences.sliderHapticsEnabled = p.sliderHapticsEnabled
            preferences.sliderStepGranularity = p.sliderStepGranularity

            if (bundle.trackedPlaylists.isNotEmpty()) {
                trackedPlaylistStore.mergePlaylists(bundle.trackedPlaylists)
            }

            libraryDataRepository.restoreBackup(
                snapshots = bundle.snapshots,
                favorites = bundle.favorites,
                playlists = bundle.playlists,
                playlistTracks = bundle.playlistTracks,
                lyricBindings = bundle.lyricBindings,
            )
            if (bundle.playHistory.isNotEmpty()) {
                libraryDataRepository.restorePlayHistory(bundle.playHistory)
            }
            bundle.audioListening?.let { nightPlaybackController?.importSettingsBackup(it) }
            if (bundle.lyricOffsets.isNotEmpty()) {
                lyricsRepository?.importOffsets(bundle.lyricOffsets)
            }
            bundle.searchSources?.takeIf { it.isNotEmpty() }?.let {
                searchPreferences?.selectedSources = it.toSet()
            }
            if (bundle.searchHistory.isNotEmpty()) {
                val mergedHistory = (bundle.searchHistory + searchPreferences?.history.orEmpty()).distinct().take(8)
                searchPreferences?.history = mergedHistory
            }
            bundle.playbackCacheMaxBytes?.let { playbackCachePreferences?.maxBytes = it }
            bundle.lyricsAppearance?.let { lyricsAppearancePreferences?.value = it.normalized() }
            bundle.customSourcesJson?.let { importSources(it) }
            bundle.sourceSubscriptionUrl?.let { importSubscription(it) }
            bundle.trackOrganization?.let { trackOrganizationStore?.importBackup(it) }
            if (bundle.coverOverrides.isNotEmpty()) {
                coverArtRepository?.importOverrides(bundle.coverOverrides)
            }

            ImportSummary(
                favoritesCount = bundle.favorites.size,
                playlistsCount = bundle.playlists.size,
                trackedPlaylistsCount = bundle.trackedPlaylists.size,
                lyricBindingsCount = bundle.lyricBindings.size,
                playHistoryCount = bundle.playHistory.size,
                lyricOffsetsCount = bundle.lyricOffsets.size,
                trimsCount = bundle.trackOrganization?.trackTrims?.size ?: 0,
            )
        }
    }
}
