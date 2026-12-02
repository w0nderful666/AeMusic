package com.aemusic.app

import android.content.Context
import com.aemusic.feature.library.LocalMusicRepository
import com.aemusic.feature.library.MediaStoreLocalMusicRepository
import com.aemusic.playback.PlaybackConnection
import com.aemusic.core.database.AeMusicDatabase
import com.aemusic.core.database.LibraryDataRepository
import com.aemusic.design.theme.ArtworkPaletteStore
import com.aemusic.core.network.AeNetworkClient
import com.aemusic.provider.PlaybackResolver
import com.aemusic.provider.ProviderRegistry
import com.aemusic.provider.SourceSelectionEngine
import com.aemusic.provider.account.ProviderCredentialStore
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.netease.NeteaseProvider
import com.aemusic.provider.kuwo.KuwoProvider
import com.aemusic.provider.lyrics.LyricsRepository
import com.aemusic.core.diagnostics.DiagnosticEventStore
import com.aemusic.playback.PlaybackCachePreferences
import com.aemusic.playback.PlaybackCacheManager
import com.aemusic.playback.NightPlaybackController
import com.aemusic.core.cloud.CloudSyncRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database = AeMusicDatabase.create(context.applicationContext)
    val libraryDataRepository = LibraryDataRepository(database.libraryDataDao())
    val localMusicRepository: LocalMusicRepository = MediaStoreLocalMusicRepository(context.applicationContext)
    val artworkPaletteStore = ArtworkPaletteStore(context.applicationContext)
    val credentialStore = ProviderCredentialStore(appContext)
    val sourcesRepository = com.aemusic.core.updates.SourcesRepository(appContext, credentialStore)
    val lyricsAppearancePreferences = com.aemusic.feature.player.LyricsAppearancePreferences(appContext)
    private val networkClient = AeNetworkClient()
    val diagnosticEventStore = DiagnosticEventStore(appContext)
    val playbackCachePreferences = PlaybackCachePreferences(appContext)
    val playbackCacheManager = PlaybackCacheManager(appContext, playbackCachePreferences)
    val loudnessNormalizer = com.aemusic.playback.LoudnessNormalizerAudioProcessor()
    val nightPlaybackController = NightPlaybackController(appContext, loudnessNormalizer)
    val cloudSyncRepository = CloudSyncRepository()
    val bilibiliProvider = BilibiliProvider(
        networkClient,
        accountCookie = { credentialStore.cookie(BilibiliProvider.SOURCE) },
        anonymousCookie = { credentialStore.cookie(BilibiliProvider.ANONYMOUS_SOURCE) },
        saveAnonymousCookie = { credentialStore.save(BilibiliProvider.ANONYMOUS_SOURCE, it) },
        diagnostics = diagnosticEventStore,
    )
    val neteaseProvider = NeteaseProvider(
        networkClient,
        accountCookie = { credentialStore.cookie(NeteaseProvider.SOURCE) },
        anonymousCookie = { credentialStore.cookie(NeteaseProvider.ANONYMOUS_SOURCE) },
        saveAnonymousCookie = { credentialStore.save(NeteaseProvider.ANONYMOUS_SOURCE, it) },
        diagnostics = diagnosticEventStore,
    )
    val kuwoProvider = KuwoProvider(networkClient)
    val qqMusicProvider = com.aemusic.provider.qq.QqMusicProvider(networkClient)
    val miguProvider = com.aemusic.provider.migu.MiguProvider(networkClient)
    private val uiPreferences = com.aemusic.feature.settings.AppUiPreferences(appContext)
    val navidromeProvider = com.aemusic.provider.navidrome.NavidromeProvider(networkClient) {
        val url = uiPreferences.navidromeServerUrl
        val username = uiPreferences.navidromeUsername
        val password = credentialStore.secret(ProviderCredentialStore.NAVIDROME_PASSWORD) ?: uiPreferences.navidromeToken
        if (url.isBlank() || username.isBlank() || password.isNullOrBlank()) null
        else com.aemusic.provider.navidrome.NavidromeConfig(url, username, password)
    }
    val webDavProvider = com.aemusic.provider.webdav.WebDavProvider(config = {
        val url = uiPreferences.webDavServerUrl
        if (url.isBlank()) null else com.aemusic.provider.webdav.WebDavConfig(
            url,
            uiPreferences.webDavUsername,
            credentialStore.secret(ProviderCredentialStore.WEBDAV_PASSWORD) ?: uiPreferences.webDavPassword,
            uiPreferences.webDavMusicPath,
        )
    })
    val providerRegistry = ProviderRegistry(listOf(bilibiliProvider, neteaseProvider, qqMusicProvider, miguProvider, kuwoProvider, navidromeProvider, webDavProvider)) {
        sourcesRepository.providers
    }
    val sourceSelectionEngine = SourceSelectionEngine(providerRegistry)
    val webDavMetadataRepository = com.aemusic.provider.webdav.WebDavMetadataRepository(appContext, webDavProvider) { track ->
        playbackCacheManager.readCachedPrefix(track.playbackRef)
    }
    val lyricsRepository = LyricsRepository(appContext, networkClient, neteaseProvider, bilibiliProvider, kuwoProvider, libraryDataRepository,
        fileLyrics = { track ->
            if (track.sourceId.value == "webdav") webDavMetadataRepository.embeddedLyrics(track)
            else com.aemusic.core.metadata.localEmbeddedLyrics(appContext, track)
        },
        fileNeteaseId = { track ->
            if (track.sourceId.value != "webdav") null else {
                webDavMetadataRepository.enrich(track)
                com.aemusic.core.metadata.decodeNeteaseMetadata(webDavMetadataRepository.cachedTags(track)?.neteaseComment)?.songId
            }
        },
        searchTrack = { track -> webDavMetadataRepository.cached(track) },
        extraLyrics = sourcesRepository::lyrics,
        qq = qqMusicProvider,
        migu = miguProvider,
    )
    val neteaseDiscoveryRepository = com.aemusic.provider.netease.NeteaseDiscoveryRepository(networkClient, neteaseProvider)
    val coverArtRepository = com.aemusic.core.data.CoverArtRepository(
        appContext,
        networkClient,
        neteaseProvider,
        kuwoProvider,
        bilibiliProvider,
        qq = qqMusicProvider,
        migu = miguProvider,
    )
    val trackOrganizationStore = com.aemusic.core.data.TrackOrganizationStore(appContext)
    val trackedPlaylistStore = com.aemusic.core.data.TrackedPlaylistStore(appContext, neteaseDiscoveryRepository, bilibiliProvider)
    val searchPreferences = com.aemusic.feature.search.SearchPreferences(appContext)
    val settingsBackupManager = com.aemusic.core.backup.SettingsBackupManager(
        preferences = com.aemusic.feature.settings.AppUiPreferences(appContext),
        trackedPlaylistStore = trackedPlaylistStore,
        libraryDataRepository = libraryDataRepository,
        lyricsAppearancePreferences = lyricsAppearancePreferences,
        exportSources = sourcesRepository::exportConfigurationJson,
        importSources = sourcesRepository::importManualJson,
        exportSubscription = { sourcesRepository.state.value.subscriptionUrl },
        importSubscription = sourcesRepository::setSubscriptionUrl,
        trackOrganizationStore = trackOrganizationStore,
        coverArtRepository = coverArtRepository,
        nightPlaybackController = nightPlaybackController,
        lyricsRepository = lyricsRepository,
        playbackCachePreferences = playbackCachePreferences,
        searchPreferences = searchPreferences,
    )
    val playbackConnection = PlaybackConnection(
        appContext,
        libraryDataRepository,
        PlaybackResolver(providerRegistry, playbackCacheManager::offlineStream),
        diagnosticEventStore,
        sourceSelectionEngine,
        playbackCacheManager,
        metadataLookup = { track -> webDavMetadataRepository.enrich(track) },
        trackOrganizationStore = trackOrganizationStore,
        loudnessNormalizer = loudnessNormalizer,
        loudnessTagLookup = { track ->
            val tags = when {
                track.playbackRef is com.aemusic.core.model.PlaybackReference.Local ->
                    com.aemusic.core.metadata.localEmbeddedTags(appContext, track)
                track.sourceId.value == "webdav" -> {
                    webDavMetadataRepository.cachedTags(track) ?: run {
                        webDavMetadataRepository.enrich(track)
                        webDavMetadataRepository.cachedTags(track)
                    }
                }
                else -> playbackCacheManager.readCachedPrefix(track.playbackRef)
                    ?.let { com.aemusic.core.metadata.parseAudioTags(it) }
            }
            tags?.replayGain?.resolvedTrackGain()?.let { (gainDb, peak) ->
                com.aemusic.playback.TrackLoudnessHint(gainDb, peak)
            }
        },
    )
    val backgroundTrackPreloader = com.aemusic.playback.BackgroundTrackPreloader(lyricsRepository, sourceSelectionEngine)
}
