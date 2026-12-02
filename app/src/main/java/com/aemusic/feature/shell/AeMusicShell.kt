package com.aemusic.feature.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aemusic.app.AppContainer
import com.aemusic.core.data.LocalCoverOverrides
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.data.effectiveArtwork
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.PlayHistoryEntity
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.Track
import com.aemusic.design.component.LocalBackBlocked
import com.aemusic.design.component.GuardTouchesWhile
import com.aemusic.design.component.PredictiveBackContainer
import com.aemusic.design.component.rememberReversibleTransition
import com.aemusic.design.haptic.AeHapticSpec
import com.aemusic.design.theme.AeColorMode
import com.aemusic.design.theme.AeMotion
import com.aemusic.design.theme.AeTheme
import com.aemusic.design.theme.AeVisualStyle
import com.aemusic.design.theme.ArtworkPlayerAppearance
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.animateArtworkCanvas
import com.aemusic.design.theme.artworkBackdrop
import com.aemusic.design.theme.artworkCanvasPalette
import com.aemusic.feature.common.LocalTrackContextActions
import com.aemusic.feature.common.NightListeningActions
import com.aemusic.feature.common.TrackContextActions
import com.aemusic.feature.common.TrackContextHost
import com.aemusic.feature.common.rememberArtworkSwatches
import com.aemusic.feature.home.HomeRoute
import com.aemusic.feature.library.LibraryPlaylistActions
import com.aemusic.feature.library.LibraryRoute
import com.aemusic.feature.player.NowPlayingActions
import com.aemusic.feature.player.NowPlayingScreen
import com.aemusic.feature.playlist.PlaylistPickerModel
import com.aemusic.feature.search.SearchRoute
import com.aemusic.feature.settings.AppLanguage
import com.aemusic.feature.settings.AppUiPreferences
import com.aemusic.feature.settings.AppearanceSettingsScreen
import com.aemusic.feature.settings.AudioPlaybackSettingsScreen
import com.aemusic.feature.settings.BackupStorageSettingsScreen
import com.aemusic.feature.settings.CloudSyncSettingsScreen
import com.aemusic.feature.settings.CurrentTrackCacheControls
import com.aemusic.feature.settings.DeveloperSettingsScreen
import com.aemusic.feature.settings.GlassSettingsScreen
import com.aemusic.feature.settings.LocalAppLanguage
import com.aemusic.feature.settings.PlaybackCacheSettingsCard
import com.aemusic.feature.settings.ProviderAccountsScreen
import com.aemusic.feature.settings.SettingsAction
import com.aemusic.feature.settings.SettingsScreen
import com.aemusic.feature.settings.SettingsUiState
import com.aemusic.feature.settings.TrackOrganizationSettingsScreen
import com.aemusic.feature.settings.localized
import com.aemusic.feature.sources.SourcesSettingsScreen
import com.aemusic.playback.PlaybackUiState
import com.aemusic.playback.normalizeQueuePageSize
import com.aemusic.provider.StreamQuality
import com.aemusic.provider.account.ProviderCredentialStore
import com.aemusic.provider.lyrics.LyricsSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val CLOUD_WEBDAV_PASSWORD = ProviderCredentialStore.WEBDAV_PASSWORD
private const val CLOUD_NAVIDROME_TOKEN = ProviderCredentialStore.NAVIDROME_PASSWORD
private val LegacyTrackedJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

private data class PlayerArtworkKey(val track: TrackKey, val queueIndex: Int)

@Composable
fun AeMusicShell(container: AppContainer) {
    val playback by container.playbackConnection.state.collectAsStateWithLifecycle()
    val favoriteKeys by container.libraryDataRepository.favoriteKeys.collectAsStateWithLifecycle()
    val favoriteAddedAtMs by container.libraryDataRepository.favoriteAddedAtMs.collectAsStateWithLifecycle()
    val recentKeys by container.libraryDataRepository.recentKeys.collectAsStateWithLifecycle()
    val mostPlayedKeys by container.libraryDataRepository.mostPlayedKeys.collectAsStateWithLifecycle()
    val mostPlayed by container.libraryDataRepository.mostPlayed.collectAsStateWithLifecycle()
    val savedTracks by container.libraryDataRepository.savedTracks.collectAsStateWithLifecycle()
    val playlists by container.libraryDataRepository.playlists.collectAsStateWithLifecycle()
    val trackedPlaylists by container.trackedPlaylistStore.playlists.collectAsStateWithLifecycle()
    val persistenceScope = rememberCoroutineScope()
    RootShell(
        container = container,
        playback = playback,
        favoriteKeys = favoriteKeys,
        favoriteAddedAtMs = favoriteAddedAtMs,
        recentKeys = recentKeys,
        mostPlayedKeys = mostPlayedKeys,
        mostPlayed = mostPlayed,
        savedTracks = savedTracks,
        playlists = playlists,
        trackedPlaylists = trackedPlaylists,
        persistenceScope = persistenceScope,
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun RootShell(
    container: AppContainer,
    playback: PlaybackUiState,
    favoriteKeys: Set<TrackKey>,
    favoriteAddedAtMs: Map<TrackKey, Long>,
    recentKeys: List<TrackKey>,
    mostPlayedKeys: List<TrackKey>,
    mostPlayed: List<PlayHistoryEntity>,
    savedTracks: List<Track>,
    playlists: List<LocalPlaylist>,
    trackedPlaylists: List<TrackedPlaylist>,
    persistenceScope: CoroutineScope,
) {
    val context = LocalContext.current
    val sourcesState by container.sourcesRepository.state.collectAsStateWithLifecycle()
    val cacheState by container.playbackCacheManager.state.collectAsStateWithLifecycle()
    val coverOverrides by container.coverArtRepository.overrides.collectAsStateWithLifecycle()
    val trackOrgState by container.trackOrganizationStore.state.collectAsStateWithLifecycle()
    val nightState by container.nightPlaybackController.state.collectAsStateWithLifecycle()
    val nightActions = remember(container) {
        NightListeningActions(
            container.nightPlaybackController::setNightModeEnabled,
            container.nightPlaybackController::setNightAttenuationDb,
            container.nightPlaybackController::startSleepTimer,
            container.nightPlaybackController::cancelSleepTimer,
            container.nightPlaybackController::setLoudnessNormalizationEnabled,
        )
    }
    val cacheContent: @Composable () -> Unit = {
        PlaybackCacheSettingsCard(
            cacheState,
            container.playbackCacheManager::setMaxBytes,
            { persistenceScope.launch { container.playbackCacheManager.clear() } },
            container.playbackCacheManager::refresh,
            availableTracks = savedTracks + playback.queue,
            protectedReference = playback.currentTrack?.playbackRef,
            onRemoveCachedTrack = { reference -> persistenceScope.launch {
                if (reference != container.playbackConnection.state.value.currentTrack?.playbackRef) {
                    container.playbackCacheManager.removeCachedTrack(reference)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                        container.playbackConnection.invalidateCachedStream(reference)
                    }
                }
            } },
        )
    }
    val preferences = remember(context) { AppUiPreferences(context) }
    var preferencesRevision by remember { mutableIntStateOf(0) }
    var fourTabs by remember { mutableStateOf(preferences.fourTabs) }
    var settingsPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showWebDavMusic by rememberSaveable { mutableStateOf(false) }
    var pendingLibraryPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var webDavPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var contextMenuTrack by remember { mutableStateOf<Track?>(null) }
    var localTracksSnapshot by remember { mutableStateOf<List<Track>>(emptyList()) }
    SideEffect {
        val snapshot = (localTracksSnapshot + savedTracks + playback.queue).associateBy(Track::key)
        container.playbackConnection.setTrackCatalogProvider { snapshot }
    }
    var appliedSourceRevision by remember { mutableLongStateOf(sourcesState.revision) }
    LaunchedEffect(sourcesState.revision) {
        if (appliedSourceRevision != sourcesState.revision) {
            appliedSourceRevision = sourcesState.revision
            container.playbackConnection.invalidateProviderStreams()
        }
    }
    LaunchedEffect(
        playback.currentTrack?.key(),
        playback.isPlaying,
        playback.isBuffering,
        playback.error,
        playback.preferredQuality,
        sourcesState.revision,
    ) {
        val activeTrack = playback.currentTrack ?: return@LaunchedEffect
        if (
            com.aemusic.playback.shouldStartBackgroundPreload(
                hasTrack = true,
                isPlaying = playback.isPlaying,
                isBuffering = playback.isBuffering,
                hasError = playback.error != null,
            )
        ) {
            container.backgroundTrackPreloader.preloadIfNeeded(
                track = activeTrack,
                quality = playback.preferredQuality,
                sourcesRevision = sourcesState.revision,
            )
        }
    }
    var playerFromDock by rememberSaveable { mutableStateOf(false) }
    val onShowNowPlaying = { playerFromDock = false; showNowPlaying = true }

    var language by remember {
        mutableStateOf(
            AppLanguage.entries.firstOrNull { it.name == preferences.language } ?: AppLanguage.System,
        )
    }
    var colorMode by remember { mutableStateOf(preferences.colorMode) }
    var immersiveTitles by remember { mutableStateOf(preferences.immersiveTitles) }
    var artworkColors by remember { mutableStateOf(preferences.artworkColors) }
    var artworkBackdropStyle by remember { mutableStateOf(preferences.artworkBackdropStyle) }
    var appArtworkBackdropStyle by remember { mutableStateOf(preferences.appArtworkBackdropStyle) }
    var artworkColorStrategy by remember { mutableStateOf(preferences.artworkColorStrategy) }
    var colorStrength by remember { mutableFloatStateOf(preferences.colorStrength) }
    var glassSpec by remember { mutableStateOf(preferences.glassSpec) }
    var hapticSpec by remember { mutableStateOf(preferences.hapticSpec) }
    var artworkBackground by remember { mutableStateOf(preferences.artworkBackground) }
    var cdArtworkEnabled by remember { mutableStateOf(preferences.cdArtworkEnabled) }
    var longPressCoverPreviewEnabled by remember { mutableStateOf(preferences.longPressCoverPreviewEnabled) }

    var defaultStreamQuality by remember { mutableStateOf(preferences.defaultStreamQuality) }
    var nextTrackPrefetch by remember { mutableStateOf(preferences.nextTrackPrefetch) }
    var bilibiliBatchCount by remember { mutableIntStateOf(preferences.bilibiliBatchCount) }
    var queueDisplayPageSize by remember { mutableIntStateOf(preferences.queueDisplayPageSize) }
    var preferredLyricsSource by remember { mutableStateOf(preferences.preferredLyricsSource) }
    LaunchedEffect(showNowPlaying) {
        if (!showNowPlaying) preferredLyricsSource = preferences.preferredLyricsSource
    }
    var showSourceReplacementBadge by remember { mutableStateOf(preferences.showSourceReplacementBadge) }
    var webDavServerUrl by remember { mutableStateOf(preferences.webDavServerUrl) }
    var webDavUsername by remember { mutableStateOf(preferences.webDavUsername) }
    var webDavPassword by remember {
        mutableStateOf(
            container.credentialStore.secret(CLOUD_WEBDAV_PASSWORD) ?: preferences.webDavPassword,
        )
    }
    var webDavPath by remember { mutableStateOf(preferences.webDavPath) }
    var webDavMusicPath by remember { mutableStateOf(preferences.webDavMusicPath) }
    var navidromeServerUrl by remember { mutableStateOf(preferences.navidromeServerUrl) }
    var navidromeUsername by remember { mutableStateOf(preferences.navidromeUsername) }
    var navidromeToken by remember {
        mutableStateOf(
            container.credentialStore.secret(CLOUD_NAVIDROME_TOKEN) ?: preferences.navidromeToken,
        )
    }

    fun applyPlaybackEnginePreferences() {
        container.playbackConnection.setPreferredQuality(parseStreamQuality(preferences.defaultStreamQuality), refreshCurrent = false)
        container.playbackConnection.setNextTrackPrefetchEnabled(preferences.nextTrackPrefetch)
        container.bilibiliProvider.candidateLimit = preferences.bilibiliBatchCount
        container.lyricsRepository.preferredSource = runCatching {
            LyricsSource.valueOf(preferences.preferredLyricsSource)
        }.getOrDefault(LyricsSource.Auto)
    }

    fun syncStateFromPreferences() {
        fourTabs = preferences.fourTabs
        language = AppLanguage.entries.firstOrNull { it.name == preferences.language } ?: AppLanguage.System
        colorMode = preferences.colorMode
        immersiveTitles = preferences.immersiveTitles
        artworkColors = preferences.artworkColors
        artworkBackdropStyle = preferences.artworkBackdropStyle
        appArtworkBackdropStyle = preferences.appArtworkBackdropStyle
        artworkColorStrategy = preferences.artworkColorStrategy
        colorStrength = preferences.colorStrength
        glassSpec = preferences.glassSpec
        hapticSpec = preferences.hapticSpec
        artworkBackground = preferences.artworkBackground
        cdArtworkEnabled = preferences.cdArtworkEnabled
        longPressCoverPreviewEnabled = preferences.longPressCoverPreviewEnabled
        defaultStreamQuality = preferences.defaultStreamQuality
        nextTrackPrefetch = preferences.nextTrackPrefetch
        bilibiliBatchCount = preferences.bilibiliBatchCount
        queueDisplayPageSize = preferences.queueDisplayPageSize
        preferredLyricsSource = preferences.preferredLyricsSource
        showSourceReplacementBadge = preferences.showSourceReplacementBadge
        webDavServerUrl = preferences.webDavServerUrl
        webDavUsername = preferences.webDavUsername
        webDavPath = preferences.webDavPath
        webDavMusicPath = preferences.webDavMusicPath
        navidromeServerUrl = preferences.navidromeServerUrl
        navidromeUsername = preferences.navidromeUsername
        preferencesRevision++
        applyPlaybackEnginePreferences()
    }

    LaunchedEffect(Unit) {
        preferences.webDavPassword.takeIf(String::isNotBlank)?.let {
            container.credentialStore.saveSecret(CLOUD_WEBDAV_PASSWORD, it)
            preferences.clearLegacyWebDavPassword()
        }
        preferences.navidromeToken.takeIf(String::isNotBlank)?.let {
            container.credentialStore.saveSecret(CLOUD_NAVIDROME_TOKEN, it)
            preferences.clearLegacyNavidromeToken()
        }
        applyPlaybackEnginePreferences()
    }

    val locales = LocalConfiguration.current.locales
    val systemLanguage = if (locales.isEmpty) "" else locales[0]?.language.orEmpty()
    val resolvedLanguage = when (language) {
        AppLanguage.System -> if (systemLanguage.startsWith("zh")) AppLanguage.Chinese else AppLanguage.English
        else -> language
    }
    val tabs = if (fourTabs) RootDestination.entries else RootDestination.entries.dropLast(1)
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val destination = tabs.getOrElse(pagerState.settledPage.coerceIn(0, tabs.lastIndex)) { RootDestination.Home }

    var isDockExpanded by rememberSaveable { mutableStateOf(true) }
    val density = LocalDensity.current
    val scrollPolicy = remember(density.density) {
        with(density) { DockScrollPolicy(48.dp.toPx(), 24.dp.toPx()) }
    }
    var navigationJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(pagerState.settledPage, scrollPolicy) {
        isDockExpanded = true
        scrollPolicy.reset()
    }
    val nestedScrollConnection = remember(scrollPolicy, pagerState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (settingsPage == null && !showNowPlaying && source == NestedScrollSource.UserInput &&
                    abs(available.y) > abs(available.x) && !pagerState.isScrollInProgress
                ) {
                    isDockExpanded = scrollPolicy.onScroll(available.y, isDockExpanded)
                }
                return Offset.Zero
            }
        }
    }
    val selectRoot: (RootDestination) -> Unit = { target ->
        settingsPage = null
        isDockExpanded = true
        scrollPolicy.reset()
        navigationJob?.cancel()
        navigationJob = scope.launch {
            pagerState.animateScrollToPage(
                page = tabs.indexOf(target).coerceAtLeast(0),
                animationSpec = AeMotion.navigationSpring(),
            )
        }
    }
    val playTrackWithTitle: (List<Track>, Int, String) -> Unit = { queue, index, title ->
        val selectedTrack = queue[index]
        if (playback.currentTrack?.key() == selectedTrack.key()) onShowNowPlaying()
        else container.playbackConnection.play(queue, index, title)
    }
    val openLibraryPlaylist: (String) -> Unit = { playlistId ->
        pendingLibraryPlaylistId = playlistId
        selectRoot(RootDestination.Library)
    }

    val onTestWebDav: suspend (String, String, String) -> Result<String> = { url, user, pass ->
        container.cloudSyncRepository.testWebDav(url, user, pass)
    }

    val onTestNavidrome: suspend (String, String, String) -> Result<String> = { url, user, password ->
        container.cloudSyncRepository.testNavidrome(url, user, password)
    }

    val onBackupWebDav: suspend () -> Result<String> = {
        runCatching {
            val backupJson = container.settingsBackupManager.exportBackupJson()
            container.cloudSyncRepository.uploadBackupJson(
                webDavServerUrl,
                webDavUsername,
                webDavPassword,
                webDavPath,
                backupJson,
            ).getOrThrow()
            if (resolvedLanguage == AppLanguage.Chinese) {
                "完整备份已同步至 WebDAV（含歌单、设置、跳过片头片尾与改名记录，不含账号密码）"
            } else {
                "Full backup uploaded to WebDAV (playlists, settings, trims & customizations; secrets excluded)"
            }
        }
    }

    val onRestoreWebDav: suspend () -> Result<String> = {
        runCatching {
            val payload = container.cloudSyncRepository.downloadBackupJson(
                webDavServerUrl,
                webDavUsername,
                webDavPassword,
                webDavPath,
            ).getOrThrow().trim()
            if (payload.startsWith("[")) {
                val items = LegacyTrackedJson
                    .decodeFromString<List<com.aemusic.core.data.TrackedPlaylist>>(payload)
                container.trackedPlaylistStore.mergePlaylists(items)
                if (resolvedLanguage == AppLanguage.Chinese) "恢复成功 (已合并导入 ${items.size} 个旧版歌单)"
                else "Restored and merged ${items.size} legacy playlists"
            } else {
                val summary = container.settingsBackupManager.importBackupJson(payload).getOrThrow()
                syncStateFromPreferences()
                if (resolvedLanguage == AppLanguage.Chinese) {
                    "完整恢复成功！已同步 ${summary.favoritesCount} 收藏、${summary.playlistsCount} 歌单、${summary.trackedPlaylistsCount} 追踪、${summary.playHistoryCount} 播放统计、${summary.trimsCount} 首片头片尾设定"
                } else {
                    "Restored ${summary.favoritesCount} favorites, ${summary.playlistsCount} playlists, ${summary.trackedPlaylistsCount} tracked, ${summary.playHistoryCount} history items, ${summary.trimsCount} trims"
                }
            }
        }
    }

    val settingsState = SettingsUiState(
        fourTabs = fourTabs,
        language = language,
        immersiveTitles = immersiveTitles,
        artworkColors = artworkColors,
        artworkBackground = artworkBackground,
        artworkBackdropStyle = artworkBackdropStyle,
        appArtworkBackdropStyle = appArtworkBackdropStyle,
        artworkColorStrategy = artworkColorStrategy,
        cdArtworkEnabled = cdArtworkEnabled,
        longPressCoverPreviewEnabled = longPressCoverPreviewEnabled,
        trackMergeCount = trackOrgState.mergeGroups.size,
        trackAliasCount = trackOrgState.aliases.size,
        colorStrength = colorStrength,
        glassEnabled = glassSpec.enabled,
        glassClarity = glassSpec.surfaceOpacity,
        colorMode = colorMode,
        defaultStreamQuality = defaultStreamQuality,
        nextTrackPrefetch = nextTrackPrefetch,
        bilibiliBatchCount = bilibiliBatchCount,
        queueDisplayPageSize = queueDisplayPageSize,
        preferredLyricsSource = preferredLyricsSource,
        showSourceReplacementBadge = showSourceReplacementBadge,
        webDavServerUrl = webDavServerUrl,
        webDavUsername = webDavUsername,
        webDavPassword = webDavPassword,
        webDavPath = webDavPath,
        webDavMusicPath = webDavMusicPath,
        navidromeServerUrl = navidromeServerUrl,
        navidromeUsername = navidromeUsername,
        navidromeToken = navidromeToken,
        cacheSizeBytes = cacheState.sizeBytes,
        trackedPlaylists = trackedPlaylists,
        hapticSpec = hapticSpec,
    )

    val onSettingsAction: (SettingsAction) -> Unit = { action ->
        when (action) {
            is SettingsAction.SetCdArtworkEnabled -> {
                cdArtworkEnabled = action.enabled
                preferences.cdArtworkEnabled = action.enabled
            }
            is SettingsAction.SetLongPressCoverPreview -> {
                longPressCoverPreviewEnabled = action.enabled
                preferences.longPressCoverPreviewEnabled = action.enabled
            }
            is SettingsAction.SetFourTabs -> {
                if (action.enabled) {
                    fourTabs = true
                    preferences.fourTabs = true
                    settingsPage = null
                    scope.launch {
                        pagerState.scrollToPage(RootDestination.Settings.ordinal)
                    }
                } else {
                    scope.launch {
                        if (pagerState.currentPage >= RootDestination.Library.ordinal) {
                            pagerState.scrollToPage(RootDestination.Library.ordinal)
                        }
                        fourTabs = false
                        preferences.fourTabs = false
                    }
                }
            }
            is SettingsAction.SetLanguage -> {
                language = action.language
                preferences.language = action.language.name
            }
            is SettingsAction.SetColorMode -> {
                colorMode = action.mode
                preferences.colorMode = action.mode
            }
            is SettingsAction.SetImmersiveTitles -> {
                immersiveTitles = action.enabled
                preferences.immersiveTitles = action.enabled
            }
            is SettingsAction.SetArtworkColors -> {
                artworkColors = action.enabled
                preferences.artworkColors = action.enabled
            }
            is SettingsAction.SetArtworkBackground -> {
                artworkBackground = action.enabled
                preferences.artworkBackground = action.enabled
            }
            is SettingsAction.SetArtworkBackdropStyle -> {
                artworkBackdropStyle = action.style
                preferences.artworkBackdropStyle = action.style
            }
            is SettingsAction.SetAppArtworkBackdropStyle -> {
                appArtworkBackdropStyle = action.style
                preferences.appArtworkBackdropStyle = action.style
            }
            is SettingsAction.SetArtworkColorStrategy -> {
                artworkColorStrategy = action.strategy
                preferences.artworkColorStrategy = action.strategy
            }
            is SettingsAction.SetColorStrength -> {
                colorStrength = action.strength
                preferences.colorStrength = action.strength
            }
            is SettingsAction.SetGlassEnabled -> {
                val updated = glassSpec.copy(enabled = action.enabled).normalized()
                glassSpec = updated
                preferences.glassSpec = updated
            }
            is SettingsAction.SetGlassClarity -> {
                val updated = glassSpec.copy(surfaceOpacity = action.clarity).normalized()
                glassSpec = updated
                preferences.glassSpec = updated
            }
            is SettingsAction.SetHapticSpec -> {
                val normalized = action.spec.normalized()
                hapticSpec = normalized
                preferences.hapticSpec = normalized
            }
            is SettingsAction.SetDefaultStreamQuality -> {
                defaultStreamQuality = action.quality
                preferences.defaultStreamQuality = action.quality
                container.playbackConnection.setPreferredQuality(parseStreamQuality(action.quality))
            }
            is SettingsAction.SetNextTrackPrefetch -> {
                nextTrackPrefetch = action.enabled
                preferences.nextTrackPrefetch = action.enabled
                container.playbackConnection.setNextTrackPrefetchEnabled(action.enabled)
            }
            is SettingsAction.SetBilibiliBatchCount -> {
                bilibiliBatchCount = action.count
                preferences.bilibiliBatchCount = action.count
                container.bilibiliProvider.candidateLimit = action.count
            }
            is SettingsAction.SetQueueDisplayPageSize -> {
                val normalized = normalizeQueuePageSize(action.pageSize)
                queueDisplayPageSize = normalized
                preferences.queueDisplayPageSize = normalized
            }
            is SettingsAction.SetPreferredLyricsSource -> {
                preferredLyricsSource = action.source
                preferences.preferredLyricsSource = action.source
                container.lyricsRepository.preferredSource = runCatching {
                    LyricsSource.valueOf(action.source)
                }.getOrDefault(LyricsSource.Auto)
            }
            is SettingsAction.SetShowSourceReplacementBadge -> {
                showSourceReplacementBadge = action.enabled
                preferences.showSourceReplacementBadge = action.enabled
            }
            is SettingsAction.SaveWebDavConfig -> {
                webDavServerUrl = action.serverUrl
                webDavUsername = action.username
                webDavPassword = action.password
                webDavPath = action.path
                webDavMusicPath = action.musicPath
                preferences.webDavServerUrl = action.serverUrl
                preferences.webDavUsername = action.username
                if (action.password.isBlank()) container.credentialStore.clearSecret(CLOUD_WEBDAV_PASSWORD)
                else container.credentialStore.saveSecret(CLOUD_WEBDAV_PASSWORD, action.password)
                preferences.webDavPath = action.path
                preferences.webDavMusicPath = action.musicPath
                container.webDavProvider.clearListingCache()
                container.playbackConnection.invalidateProviderStreams()
            }
            is SettingsAction.SaveNavidromeConfig -> {
                navidromeServerUrl = action.serverUrl
                navidromeUsername = action.username
                navidromeToken = action.token
                preferences.navidromeServerUrl = action.serverUrl
                preferences.navidromeUsername = action.username
                if (action.token.isBlank()) container.credentialStore.clearSecret(CLOUD_NAVIDROME_TOKEN)
                else container.credentialStore.saveSecret(CLOUD_NAVIDROME_TOKEN, action.token)
                container.sourceSelectionEngine.clearCache()
            }
            SettingsAction.ClearPlaybackCache -> {
                persistenceScope.launch { container.playbackCacheManager.clear() }
            }
            is SettingsAction.RemoveTrackedPlaylist -> {
                container.trackedPlaylistStore.removeTracked(action.source, action.id)
            }
            is SettingsAction.MoveTrackedPlaylist -> {
                container.trackedPlaylistStore.moveTracked(action.source, action.id, action.offset)
            }
            SettingsAction.OpenGlassSettings -> settingsPage = SettingsPage.Glass
            SettingsAction.OpenSources -> settingsPage = SettingsPage.Sources
            SettingsAction.OpenDeveloperOptions -> settingsPage = SettingsPage.Developer
            SettingsAction.OpenAudioSettings -> settingsPage = SettingsPage.Audio
            SettingsAction.OpenAppearanceSettings -> settingsPage = SettingsPage.Appearance
            SettingsAction.OpenCloudSyncSettings -> settingsPage = SettingsPage.CloudSync
            SettingsAction.OpenBackupStorageSettings -> settingsPage = SettingsPage.Backup
            SettingsAction.OpenUpdatesSettings -> settingsPage = SettingsPage.Updates
            SettingsAction.OpenTrackOrganizationSettings -> settingsPage = SettingsPage.TrackOrganization
        }
    }

    val artworkSwatches = rememberArtworkSwatches(
        container.artworkPaletteStore,
        playback.currentTrack?.effectiveArtwork(coverOverrides, trackOrgState)?.takeIf { artworkBackground || artworkColors },
    )
    val activeArtworkColors = remember(artworkSwatches, artworkColorStrategy) {
        artworkSwatches?.colors(artworkColorStrategy).orEmpty()
    }
    val artworkEdges = artworkSwatches?.edgeColors.orEmpty()

    AeTheme(
        colorMode = colorMode,
        visualStyle = if (glassSpec.enabled) AeVisualStyle.GLASS else AeVisualStyle.MATERIAL,
        glassSpec = glassSpec,
        hapticSpec = hapticSpec,
        accentSeed = activeArtworkColors.firstOrNull()?.takeIf { artworkBackground },
        accentStrength = colorStrength,
    ) {
        val view = LocalView.current
        val isLightTheme = MaterialTheme.colorScheme.background.luminance() >= 0.5f
        if (!view.isInEditMode) {
            SideEffect {
                val window = view.context.findActivity()?.window ?: return@SideEffect
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = isLightTheme
                controller.isAppearanceLightNavigationBars = isLightTheme
            }
        }

        val scheme = MaterialTheme.colorScheme
        val animatedCanvasPalette = animateArtworkCanvas(
            remember(activeArtworkColors, scheme.background, scheme.onBackground, colorStrength, artworkBackground, appArtworkBackdropStyle, artworkEdges) {
                artworkCanvasPalette(
                    activeArtworkColors, scheme.background, scheme.onBackground, colorStrength, artworkBackground,
                    appArtworkBackdropStyle, artworkEdges,
                )
            },
        )

        CompositionLocalProvider(
            LocalAppLanguage provides resolvedLanguage,
            LocalAeCanvasPalette provides animatedCanvasPalette,
            LocalCoverOverrides provides coverOverrides,
            LocalTrackOrganization provides trackOrgState,
            LocalTrackContextActions provides TrackContextActions { contextMenuTrack = it },
        ) {
            SharedTransitionLayout {
                val sharedTransitionScope = this
                GuardTouchesWhile { sharedTransitionScope.isTransitionActive }
                val returnTo = playerBackgroundSurface(settingsPage == null && !showWebDavMusic)
                val playerScene = rememberReversibleTransition(if (showNowPlaying) PlayerSurface.Player else returnTo, "player")
                val currentArtwork = playback.currentTrack?.let { PlayerArtworkKey(it.key(), playback.currentIndex) }
                var settledArtwork by remember { mutableStateOf(currentArtwork) }
                if (playerScene.transition.currentState == playerScene.transition.targetState) {
                    SideEffect { settledArtwork = currentArtwork }
                }
                // A queue replacement mid-flight drops its old match. A settled player may return the new cover.
                val sharedArtwork = currentArtwork?.takeIf { it == settledArtwork }
                Box(
                    Modifier
                        .fillMaxSize()
                        .artworkBackdrop(animatedCanvasPalette),
                ) {
                    Scaffold(
                        modifier = Modifier
                            .nestedScroll(nestedScrollConnection)
                            .then(if (showNowPlaying || showWebDavMusic) Modifier.clearAndSetSemantics { } else Modifier),
                        containerColor = Color.Transparent,
                        contentColor = animatedCanvasPalette.content,
                        bottomBar = {
                            playerScene.transition.AnimatedVisibility(
                                visible = { it == PlayerSurface.Dock },
                                enter = fadeIn(tween(AeMotion.FadeMillis, easing = FastOutSlowInEasing)),
                                exit = fadeOut(tween(AeMotion.FadeMillis, easing = FastOutSlowInEasing)),
                            ) {
                                val dockVisibilityScope = this
                                BottomDock(
                                    tabs = tabs,
                                    selected = destination,
                                    playback = playback,
                                    playbackPosition = container.playbackConnection.positionMs,
                                    onSelected = selectRoot,
                                    onPlayer = { playerFromDock = true; showNowPlaying = true },
                                    onPlayPause = container.playbackConnection::playPause,
                                    onTrackSelected = container.playbackConnection::seekToIndex,
                                    selectionPosition = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                                    cdArtworkEnabled = cdArtworkEnabled,
                                    navigationExpanded = isDockExpanded,
                                    onExpandNavigation = { isDockExpanded = true; scrollPolicy.reset() },
                                    artworkModifier = { track ->
                                        if (sharedArtwork != null && sharedArtwork.track == track.key()) with(sharedTransitionScope) {
                                            Modifier.sharedElement(
                                                sharedContentState = rememberSharedContentState(sharedArtwork),
                                                animatedVisibilityScope = dockVisibilityScope,
                                                boundsTransform = { _, _ ->
                                                    sharedArtworkBoundsSpec(
                                                        closingPlayer = !showNowPlaying || playerScene.transition.targetState != PlayerSurface.Player,
                                                        exitFraction = playerScene.state.fraction,
                                                    )
                                                },
                                                clipInOverlayDuringTransition = OverlayClip(
                                                    if (cdArtworkEnabled) CircleShape else MaterialTheme.shapes.large,
                                                ),
                                            )
                                        } else Modifier
                                    },
                                )
                            }
                        },
                    ) { padding ->
                        CompositionLocalProvider(
                            LocalBackBlocked provides (showNowPlaying || showWebDavMusic || webDavPlaylistTrack != null || contextMenuTrack != null),
                        ) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (settingsPage != null) Modifier.clearAndSetSemantics { } else Modifier),
                                key = { tabs.getOrNull(it) ?: it },
                                pageNestedScrollConnection = remember { object : NestedScrollConnection {} },
                                userScrollEnabled = true,
                            ) { page ->
                                CompositionLocalProvider(
                                    LocalBackBlocked provides (LocalBackBlocked.current || settingsPage != null || page != pagerState.currentPage),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                val distance = abs(
                                                    pagerState.currentPage - page + pagerState.currentPageOffsetFraction,
                                                ).coerceIn(0f, 1f)
                                                alpha = 1f - 0.12f * distance
                                                scaleY = 1f - 0.018f * distance
                                            },
                                    ) {
                                        Box(Modifier.align(Alignment.TopCenter).widthIn(max = 1040.dp).fillMaxSize()) {
                                            when (tabs.getOrNull(page) ?: RootDestination.Home) {
                                        RootDestination.Home -> HomeRoute(
                                            padding = padding,
                                            repository = container.localMusicRepository,
                                            discoveryRepository = container.neteaseDiscoveryRepository,
                                            bilibiliProvider = container.bilibiliProvider,
                                            trackedPlaylistStore = container.trackedPlaylistStore,
                                            favoriteKeys = favoriteKeys,
                                            recentKeys = recentKeys,
                                            mostPlayedKeys = mostPlayedKeys,
                                            playHistory = mostPlayed,
                                            savedTracks = savedTracks,
                                            currentTrack = playback.currentTrack,
                                            isPlaying = playback.isPlaying,
                                            isBuffering = playback.isBuffering,
                                            immersiveTitles = immersiveTitles,
                                            preferencesRevision = preferencesRevision,
                                            onOpenPlayer = onShowNowPlaying,
                                            onOpenSearch = { selectRoot(RootDestination.Search) },
                                            onOpenLibrary = { selectRoot(RootDestination.Library) },
                                            onTrack = { queue, index ->
                                                val selectedTrack = queue[index]
                                                if (playback.currentTrack?.key() == selectedTrack.key()) onShowNowPlaying()
                                                else container.playbackConnection.play(queue, index)
                                            },
                                            onPlayPause = container.playbackConnection::playPause,
                                            onPrevious = container.playbackConnection::previous,
                                            onNext = container.playbackConnection::next,
                                            onLibraryAvailable = { localTracks ->
                                                localTracksSnapshot = localTracks
                                                container.playbackConnection.restoreWhenAvailable(
                                                    (localTracks + savedTracks).distinctBy(Track::key),
                                                )
                                            },
                                            playlists = playlists,
                                            favoriteAddedAtMs = favoriteAddedAtMs,
                                            cacheState = cacheState,
                                            trackOrganizationStore = container.trackOrganizationStore,
                                            onOpenLibraryPlaylist = openLibraryPlaylist,
                                            onPlayTrackWithTitle = playTrackWithTitle,
                                            onCreateLocalPlaylistWithTracks = container.libraryDataRepository::createPlaylistWithTracks,
                                        )
                                        RootDestination.Search -> SearchRoute(
                                            sourceRevision = sourcesState.revision,
                                            padding = padding,
                                            repository = container.localMusicRepository,
                                            providerRegistry = container.providerRegistry,
                                            discoveryRepository = container.neteaseDiscoveryRepository,
                                            currentTrack = playback.currentTrack,
                                            isPlaying = playback.isPlaying,
                                            isBuffering = playback.isBuffering,
                                            immersiveTitles = immersiveTitles,
                                            onTrack = { queue, index ->
                                                val selectedTrack = queue[index]
                                                if (playback.currentTrack?.key() == selectedTrack.key()) onShowNowPlaying()
                                                else container.playbackConnection.play(queue, index)
                                            },
                                            preferencesRevision = preferencesRevision,
                                            trackOrganizationStore = container.trackOrganizationStore,
                                            trackedPlaylistStore = container.trackedPlaylistStore,
                                            trackedPlaylists = trackedPlaylists,
                                            onCreateLocalPlaylistWithTracks = { name, tracks ->
                                                container.libraryDataRepository.createPlaylistWithTracks(name, tracks)
                                            },
                                            onPlayTrackWithTitle = playTrackWithTitle,
                                        )
                                        RootDestination.Library -> LibraryRoute(
                                            onWebDavMusic = { showWebDavMusic = true },
                                            padding = padding,
                                            repository = container.localMusicRepository,
                                            settingsEntry = !fourTabs,
                                            immersiveTitles = immersiveTitles,
                                            onSettings = { settingsPage = SettingsPage.Root },
                                            currentTrack = playback.currentTrack,
                                            isPlaying = playback.isPlaying,
                                            isBuffering = playback.isBuffering,
                                            onPlayTrack = { queue, index -> container.playbackConnection.play(queue, index) },
                                            onShowNowPlaying = onShowNowPlaying,
                                            favoriteKeys = favoriteKeys,
                                            savedTracks = savedTracks,
                                            onToggleFavorite = { track ->
                                                scope.launch { container.libraryDataRepository.toggleFavorite(track) }
                                            },
                                            playlists = playlists,
                                            playlistActions = LibraryPlaylistActions(
                                                create = { name -> scope.launch { container.libraryDataRepository.createPlaylist(name) } },
                                                rename = { id, name -> scope.launch { container.libraryDataRepository.renamePlaylist(id, name) } },
                                                delete = { id -> scope.launch { container.libraryDataRepository.deletePlaylist(id) } },
                                                add = { id, track -> scope.launch { container.libraryDataRepository.addToPlaylist(id, track) } },
                                                remove = { id, track -> scope.launch { container.libraryDataRepository.removeFromPlaylist(id, track) } },
                                                createAndAdd = { name, track ->
                                                    scope.launch {
                                                        val id = container.libraryDataRepository.createPlaylist(name)
                                                        container.libraryDataRepository.addToPlaylist(id, track)
                                                    }
                                                },
                                            ),
                                            trackedPlaylists = trackedPlaylists,
                                            discoveryRepository = container.neteaseDiscoveryRepository,
                                            bilibiliProvider = container.bilibiliProvider,
                                            trackedPlaylistStore = container.trackedPlaylistStore,
                                            trackOrganizationStore = container.trackOrganizationStore,
                                            cacheState = cacheState,
                                            favoriteAddedAtMs = favoriteAddedAtMs,
                                            playbackQueue = playback.queue,
                                            currentQueueIndex = playback.currentIndex,
                                            queueTitle = playback.queueTitle,
                                            queueDisplayPageSize = queueDisplayPageSize,
                                            onSelectQueueIndex = { idx ->
                                                if (idx == playback.currentIndex) onShowNowPlaying()
                                                else container.playbackConnection.seekToIndex(idx)
                                            },
                                            onMoveQueueItem = container.playbackConnection::moveQueueItem,
                                            onRemoveQueueItem = container.playbackConnection::removeFromQueue,
                                            onUndoRemoveQueueItem = container.playbackConnection::insertQueueItem,
                                            onPlayTrackWithTitle = container.playbackConnection::play,
                                            onCreateLocalPlaylistWithTracks = container.libraryDataRepository::createPlaylistWithTracks,
                                            initialPlaylistId = pendingLibraryPlaylistId,
                                            onConsumeInitialPlaylist = { pendingLibraryPlaylistId = null },
                                        )
                                        RootDestination.Settings -> SettingsScreen(
                                            padding = padding,
                                            state = settingsState,
                                            onAction = onSettingsAction,
                                        )
                                    }
                                }
                            }
                        }
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Root,
                            onBack = { settingsPage = SettingsPage.Root.parent(fourTabs) },
                        ) {
                            SettingsScreen(
                                padding = padding,
                                state = settingsState,
                                onAction = onSettingsAction,
                            )
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Developer,
                            onBack = { settingsPage = SettingsPage.Developer.parent(fourTabs) },
                        ) {
                            DeveloperSettingsScreen(
                                padding = padding,
                                diagnostics = container.diagnosticEventStore,
                                cacheContent = cacheContent,
                                onBack = { settingsPage = SettingsPage.Developer.parent(fourTabs) },
                            )
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Sources,
                            onBack = { settingsPage = SettingsPage.Sources.parent(fourTabs) },
                        ) {
                            ProviderAccountsScreen(
                                padding = padding,
                                neteaseProvider = container.neteaseProvider,
                                bilibiliProvider = container.bilibiliProvider,
                                credentialStore = container.credentialStore,
                                trackedPlaylistStore = container.trackedPlaylistStore,
                                preferences = preferences,
                                onCredentialsChanged = {
                                    container.neteaseDiscoveryRepository.clearCaches()
                                    container.playbackConnection.invalidateProviderStreams()
                                },
                                onOpenCloudSync = { settingsPage = SettingsPage.CloudSync },
                                onBack = { settingsPage = SettingsPage.Sources.parent(fourTabs) },
                            )
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Glass,
                            onBack = { settingsPage = SettingsPage.Glass.parent(fourTabs) },
                        ) {
                            GlassSettingsScreen(
                                padding = padding,
                                preferences = preferences,
                                onBack = { settingsPage = SettingsPage.Glass.parent(fourTabs) },
                                onGlassUpdated = { spec -> glassSpec = spec },
                            )
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Audio,
                            onBack = { settingsPage = SettingsPage.Audio.parent(fourTabs) },
                        ) {
                            AudioPlaybackSettingsScreen(
                                padding = padding,
                                state = settingsState,
                                onAction = onSettingsAction,
                                nightState = nightState,
                                nightActions = nightActions,
                                cacheContent = cacheContent,
                                onBack = { settingsPage = SettingsPage.Audio.parent(fourTabs) },
                            )
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Appearance,
                            onBack = { settingsPage = SettingsPage.Appearance.parent(fourTabs) },
                        ) {
                            AppearanceSettingsScreen(
                                padding = padding,
                                state = settingsState,
                                artworkSwatches = artworkSwatches,
                                onAction = onSettingsAction,
                                onBack = { settingsPage = SettingsPage.Appearance.parent(fourTabs) },
                            )
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.CloudSync,
                            onBack = { settingsPage = SettingsPage.CloudSync.parent(fourTabs) },
                        ) {
                            CloudSyncSettingsScreen(
                                onOpenWebDavMusic = { showWebDavMusic = true },
                                padding = padding,
                                state = settingsState,
                                onAction = onSettingsAction,
                                onTestWebDav = onTestWebDav,
                                onTestNavidrome = onTestNavidrome,
                                onBackupWebDav = onBackupWebDav,
                                onRestoreWebDav = onRestoreWebDav,
                                onBack = { settingsPage = SettingsPage.CloudSync.parent(fourTabs) },
                            )
                        }

                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Backup,
                            onBack = { settingsPage = SettingsPage.Backup.parent(fourTabs) },
                        ) {
                            BackupStorageSettingsScreen(
                                padding = padding,
                                state = settingsState,
                                onAction = onSettingsAction,
                                cacheContent = cacheContent,
                                onAddTrackedPlaylist = container.trackedPlaylistStore::addTracked,
                                onExportBackup = container.settingsBackupManager::exportBackupJson,
                                onImportBackup = container.settingsBackupManager::importBackupJson,
                                onPreviewBackup = container.settingsBackupManager::previewBackupJson,
                                onBackupRestored = ::syncStateFromPreferences,
                                onBack = { settingsPage = SettingsPage.Backup.parent(fourTabs) },
                            )
                        }
                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.Updates,
                            onBack = { settingsPage = SettingsPage.Updates.parent(fourTabs) },
                        ) {
                            val installError = localized("Could not install. Check package, version and signing certificate.", "无法安装更新，请检查包名、版本和签名。")
                            SourcesSettingsScreen(
                                padding = padding,
                                repository = container.sourcesRepository,
                                onBack = { settingsPage = SettingsPage.Updates.parent(fourTabs) },
                                onInstallApk = { file ->
                                    scope.launch {
                                        try {
                                            context.startActivity(apkInstallIntent(context, file))
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            Toast.makeText(context, installError, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                            )
                        }
                        PredictiveBackContainer(
                            visible = settingsPage == SettingsPage.TrackOrganization,
                            onBack = { settingsPage = SettingsPage.TrackOrganization.parent(fourTabs) },
                        ) {
                            TrackOrganizationSettingsScreen(
                                padding = padding,
                                store = container.trackOrganizationStore,
                                availableTracks = remember(localTracksSnapshot, savedTracks, playback.queue) {
                                    (localTracksSnapshot + savedTracks + playback.queue).distinctBy(Track::key)
                                },
                                onBack = { settingsPage = SettingsPage.TrackOrganization.parent(fourTabs) },
                            )
                        }
                        }
                    }

                    PredictiveBackContainer(
                        visible = showWebDavMusic,
                        modifier = if (showNowPlaying || webDavPlaylistTrack != null) Modifier.clearAndSetSemantics { } else Modifier,
                        backEnabled = showWebDavMusic && !showNowPlaying && webDavPlaylistTrack == null,
                        onBack = { showWebDavMusic = false },
                    ) {
                        CompositionLocalProvider(
                            LocalBackBlocked provides (showNowPlaying || webDavPlaylistTrack != null),
                        ) {
                            androidx.compose.runtime.key(webDavServerUrl, webDavUsername, webDavPassword, webDavMusicPath) {
                                com.aemusic.feature.webdav.WebDavMusicScreen(
                                    padding = androidx.compose.foundation.layout.PaddingValues(),
                                    provider = container.webDavProvider,
                                    metadataRepository = container.webDavMetadataRepository,
                                    backEnabled = showWebDavMusic && !showNowPlaying && webDavPlaylistTrack == null,
                                    currentTrack = playback.currentTrack,
                                    isPlaying = playback.isPlaying,
                                    isBuffering = playback.isBuffering,
                                    onBack = { showWebDavMusic = false },
                                    onTrack = { tracks, index ->
                                        val selectedTrack = tracks[index]
                                        if (playback.currentTrack?.key() == selectedTrack.key()) {
                                            onShowNowPlaying()
                                        } else {
                                            container.playbackConnection.play(tracks, index)
                                            onShowNowPlaying()
                                        }
                                    },
                                    onConfigure = { showWebDavMusic = false; settingsPage = SettingsPage.CloudSync },
                                    onAddToPlaylist = { webDavPlaylistTrack = it },
                                )
                            }
                        }
                    }
                    webDavPlaylistTrack?.let { selected ->
                        com.aemusic.feature.playlist.PlaylistPicker(
                            playlists = playlists,
                            onDismiss = { webDavPlaylistTrack = null },
                            onAdd = { id -> scope.launch { container.libraryDataRepository.addToPlaylist(id, selected) } },
                            onCreateAndAdd = { name -> scope.launch {
                                val id = container.libraryDataRepository.createPlaylist(name)
                                container.libraryDataRepository.addToPlaylist(id, selected)
                            } },
                        )
                    }
                    PlayerOverlay(
                        scene = playerScene,
                        visible = showNowPlaying,
                        returnTo = returnTo,
                        onDismiss = { showNowPlaying = false },
                        content = {
                            val playerVisibilityScope = this
                            ArtworkPlayerAppearance(activeArtworkColors, colorStrength, artworkColors, artworkBackdropStyle, artworkEdges) {
                                NowPlayingScreen(
                                    sourceRevision = sourcesState.revision,
                                    cdArtworkEnabled = cdArtworkEnabled,
                                    longPressCoverPreviewEnabled = longPressCoverPreviewEnabled,
                                    queueDisplayPageSize = queueDisplayPageSize,
                                    cdRotation = playback.cdRotation,
                                    state = playback,
                                    playbackPosition = container.playbackConnection.positionMs,
                                    nightState = nightState,
                                    cacheContent = {
                                        CurrentTrackCacheControls(
                                            playback.currentTrack,
                                            cacheState,
                                            container.playbackConnection::cacheCurrentTrack,
                                            container.playbackCacheManager::cancelCaching,
                                            canCache = playback.connected && playback.canCacheCurrentTrack &&
                                                !playback.isBuffering && playback.error == null,
                                        )
                                    },
                                    isCachedOffline = playback.currentTrack?.playbackRef in cacheState.completeReferences,
                                    artworkModifier = { track ->
                                        if (playerFromDock && sharedArtwork != null && sharedArtwork.track == track.key()) with(sharedTransitionScope) {
                                            Modifier.sharedElement(
                                                sharedContentState = rememberSharedContentState(sharedArtwork),
                                                animatedVisibilityScope = playerVisibilityScope,
                                                boundsTransform = { _, _ ->
                                                    sharedArtworkBoundsSpec(
                                                        closingPlayer = !showNowPlaying || playerScene.transition.targetState != PlayerSurface.Player,
                                                        exitFraction = playerScene.state.fraction,
                                                    )
                                                },
                                                clipInOverlayDuringTransition = OverlayClip(
                                                    if (cdArtworkEnabled) CircleShape else MaterialTheme.shapes.large,
                                                ),
                                            )
                                        } else Modifier
                                    },
                                    isFavorite = playback.favoriteTargetTrack?.let { it.key() in favoriteKeys } == true,
                                    onToggleFavorite = {
                                        playback.favoriteTargetTrack?.let { track ->
                                            persistenceScope.launch { container.libraryDataRepository.toggleFavorite(track) }
                                        }
                                    },
                                    actions = NowPlayingActions(
                                        back = { showNowPlaying = false },
                                        playPause = container.playbackConnection::playPause,
                                        previous = container.playbackConnection::previous,
                                        next = container.playbackConnection::next,
                                        selectTrack = container.playbackConnection::seekToIndex,
                                        seek = container.playbackConnection::seekTo,
                                        shuffle = container.playbackConnection::setShuffle,
                                        cycleRepeat = container.playbackConnection::cycleRepeat,
                                        retry = container.playbackConnection::retry,
                                        removeFromQueue = container.playbackConnection::removeFromQueue,
                                        moveQueueItem = container.playbackConnection::moveQueueItem,
                                        changeQuality = container.playbackConnection::setPreferredQuality,
                                        replaceCurrentTrack = container.playbackConnection::replaceCurrentTrack,
                                        replaceCurrentSource = container.playbackConnection::replaceCurrentSource,
                                        playQueue = { tracks -> container.playbackConnection.play(tracks, 0) },
                                        setTrackTrim = { track, startMs, endMs, durationMs ->
                                            container.trackOrganizationStore.setTrackTrim(track, startMs, endMs, durationMs)
                                            container.playbackConnection.applyTrimToCurrentTrack(track)
                                        },
                                        clearTrackTrim = container.trackOrganizationStore::clearTrackTrim,
                                        night = nightActions,
                                        openNightSettings = {
                                            showNowPlaying = false
                                            settingsPage = SettingsPage.Audio
                                        },
                                    ),
                                    playlistPicker = PlaylistPickerModel(
                                        playlists = playlists,
                                        onAdd = { id ->
                                            playback.favoriteTargetTrack?.let { track ->
                                                persistenceScope.launch { container.libraryDataRepository.addToPlaylist(id, track) }
                                            }
                                        },
                                        onCreateAndAdd = { name ->
                                            playback.favoriteTargetTrack?.let { track ->
                                                persistenceScope.launch {
                                                    val id = container.libraryDataRepository.createPlaylist(name)
                                                    container.libraryDataRepository.addToPlaylist(id, track)
                                                }
                                            }
                                        },
                                    ),
                                    lyricsRepository = container.lyricsRepository,
                                    sourceSelectionEngine = container.sourceSelectionEngine,
                                    bilibiliProvider = container.bilibiliProvider,
                                    coverArtRepository = container.coverArtRepository,
                                    showSourceReplacementBadge = showSourceReplacementBadge,
                                )
                            }
                        },
                    )
                    val preloadOkMsg = localized("Song preloaded & cached", "已开始/完成歌曲预加载缓存")
                    val preloadFailMsg = localized("Unable to preload song", "预加载缓存失败")
                    val clearedMsg = localized("Track cache cleared", "已清除该曲缓存")
                    val trimPositionMs by container.playbackConnection.positionMs.collectAsStateWithLifecycle()
                    TrackContextHost(
                        track = contextMenuTrack,
                        onDismiss = { contextMenuTrack = null },
                        onPlayNext = { selected -> container.playbackConnection.playNext(selected) },
                        trackOrganizationStore = container.trackOrganizationStore,
                        coverArtRepository = container.coverArtRepository,
                        availableTracks = (localTracksSnapshot + savedTracks + playback.queue).distinctBy(Track::key),
                        completeCachedRefs = cacheState.completeReferences,
                        playlists = playlists,
                        onAddToPlaylist = { id, selected ->
                            persistenceScope.launch { container.libraryDataRepository.addToPlaylist(id, selected) }
                        },
                        onCreateAndAddPlaylist = { name, selected ->
                            persistenceScope.launch {
                                val id = container.libraryDataRepository.createPlaylist(name)
                                container.libraryDataRepository.addToPlaylist(id, selected)
                            }
                        },
                        onPreloadTrack = { selected ->
                            container.playbackConnection.preloadAndCacheTrack(selected) { ok ->
                                Toast.makeText(context, if (ok) preloadOkMsg else preloadFailMsg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onClearTrackCache = { selected ->
                            container.playbackConnection.clearTrackCache(selected) {
                                Toast.makeText(context, clearedMsg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        currentPlayingTrackKey = playback.currentTrack?.key(),
                        currentPositionMs = trimPositionMs,
                        currentDurationMs = playback.durationMs,
                        onSeekCurrent = container.playbackConnection::seekTo,
                        onTrimApplied = container.playbackConnection::applyTrimToCurrentTrack,
                    )
                }
            }
        }
    }
}

private fun sharedArtworkBoundsSpec(closingPlayer: Boolean, exitFraction: Float) = tween<androidx.compose.ui.geometry.Rect>(
    durationMillis = if (closingPlayer) {
        AeMotion.remainingExitDurationMs(exitFraction, AeMotion.FadeMillis)
    } else {
        AeMotion.ContainerTransformMillis
    },
    easing = FastOutSlowInEasing,
)

private fun parseStreamQuality(raw: String): StreamQuality = when (raw) {
    "Standard" -> StreamQuality.Standard
    "High" -> StreamQuality.High
    "Lossless" -> StreamQuality.Lossless
    else -> StreamQuality.Auto
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
