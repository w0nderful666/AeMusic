package com.aemusic.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.aemusic.BuildConfig
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.design.haptic.AeHapticSpec
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeColorMode
import com.aemusic.design.theme.AeSpacing
import com.aemusic.design.theme.ArtworkBackdropStyle
import com.aemusic.design.theme.ArtworkColorStrategy
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.playback.DEFAULT_QUEUE_PAGE_SIZE
import kotlin.math.roundToInt

data class SettingsUiState(
    val fourTabs: Boolean,
    val language: AppLanguage,
    val immersiveTitles: Boolean,
    val artworkColors: Boolean,
    val artworkBackground: Boolean,
    val colorStrength: Float,
    val glassEnabled: Boolean,
    val glassClarity: Float,
    val colorMode: AeColorMode = AeColorMode.SYSTEM,
    val defaultStreamQuality: String = "Auto",
    val nextTrackPrefetch: Boolean = true,
    val bilibiliBatchCount: Int = 15,
    val queueDisplayPageSize: Int = DEFAULT_QUEUE_PAGE_SIZE,
    val preferredLyricsSource: String = "Auto",
    val showSourceReplacementBadge: Boolean = true,
    val webDavServerUrl: String = "",
    val webDavUsername: String = "",
    val webDavPassword: String = "",
    val webDavPath: String = "/AeMusic/playlists.json",
    val webDavMusicPath: String = "",
    val navidromeServerUrl: String = "",
    val navidromeUsername: String = "",
    val navidromeToken: String = "",
    val cacheSizeBytes: Long = 0L,
    val trackedPlaylists: List<TrackedPlaylist> = emptyList(),
    val hapticSpec: AeHapticSpec = AeHapticSpec.Default,
    val cdArtworkEnabled: Boolean = false,
    val longPressCoverPreviewEnabled: Boolean = false,
    val trackMergeCount: Int = 0,
    val trackAliasCount: Int = 0,
    val artworkBackdropStyle: ArtworkBackdropStyle = ArtworkBackdropStyle.GRADIENT,
    val appArtworkBackdropStyle: ArtworkBackdropStyle = ArtworkBackdropStyle.GRADIENT,
    val artworkColorStrategy: ArtworkColorStrategy = ArtworkColorStrategy.BALANCED,
)

sealed interface SettingsAction {
    data class SetCdArtworkEnabled(val enabled: Boolean) : SettingsAction
    data class SetLongPressCoverPreview(val enabled: Boolean) : SettingsAction
    data class SetFourTabs(val enabled: Boolean) : SettingsAction
    data class SetLanguage(val language: AppLanguage) : SettingsAction
    data class SetColorMode(val mode: AeColorMode) : SettingsAction
    data class SetImmersiveTitles(val enabled: Boolean) : SettingsAction
    data class SetArtworkColors(val enabled: Boolean) : SettingsAction
    data class SetArtworkBackground(val enabled: Boolean) : SettingsAction
    data class SetArtworkBackdropStyle(val style: ArtworkBackdropStyle) : SettingsAction
    data class SetAppArtworkBackdropStyle(val style: ArtworkBackdropStyle) : SettingsAction
    data class SetArtworkColorStrategy(val strategy: ArtworkColorStrategy) : SettingsAction
    data class SetColorStrength(val strength: Float) : SettingsAction
    data class SetGlassEnabled(val enabled: Boolean) : SettingsAction
    data class SetGlassClarity(val clarity: Float) : SettingsAction
    data class SetHapticSpec(val spec: AeHapticSpec) : SettingsAction
    data class SetDefaultStreamQuality(val quality: String) : SettingsAction
    data class SetNextTrackPrefetch(val enabled: Boolean) : SettingsAction
    data class SetBilibiliBatchCount(val count: Int) : SettingsAction
    data class SetQueueDisplayPageSize(val pageSize: Int) : SettingsAction
    data class SetPreferredLyricsSource(val source: String) : SettingsAction
    data class SetShowSourceReplacementBadge(val enabled: Boolean) : SettingsAction
    data class SaveWebDavConfig(val serverUrl: String, val username: String, val password: String, val path: String, val musicPath: String = "") : SettingsAction
    data class SaveNavidromeConfig(val serverUrl: String, val username: String, val token: String) : SettingsAction
    data object ClearPlaybackCache : SettingsAction
    data class RemoveTrackedPlaylist(val source: String, val id: String) : SettingsAction
    data class MoveTrackedPlaylist(val source: String, val id: String, val offset: Int) : SettingsAction
    data object OpenGlassSettings : SettingsAction
    data object OpenSources : SettingsAction
    data object OpenDeveloperOptions : SettingsAction
    data object OpenAudioSettings : SettingsAction
    data object OpenAppearanceSettings : SettingsAction
    data object OpenCloudSyncSettings : SettingsAction
    data object OpenBackupStorageSettings : SettingsAction
    data object OpenUpdatesSettings : SettingsAction
    data object OpenTrackOrganizationSettings : SettingsAction
}

@Composable
fun SettingsScreen(
    padding: PaddingValues,
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val canvasPalette = LocalAeCanvasPalette.current
    val qualitySummary = when (state.defaultStreamQuality) {
        "Auto" -> localized("Auto quality", "自动音质")
        "Lossless" -> localized("Lossless", "无损优先")
        "High" -> localized("High 320k", "高音质")
        "Standard" -> localized("Standard 128k", "标准音质")
        else -> state.defaultStreamQuality
    }
    val materialSummary = if (state.glassEnabled) localized("Glass", "液态玻璃") else "Material"
    val colorPercent = (state.colorStrength * 100f).roundToInt()
    val appearanceSummary = buildString {
        append(colorModeLabel(state.colorMode))
        append(" · ")
        append(materialSummary)
        if (state.artworkBackground || state.artworkColors) {
            append(" · ")
            append(localized("Palette $colorPercent%", "取色 $colorPercent%"))
        }
    }
    val cloudConfigured = listOfNotNull(
        "WebDAV".takeIf { state.webDavServerUrl.isNotBlank() },
        "Navidrome".takeIf { state.navidromeServerUrl.isNotBlank() },
    )
    val cloudSummary = if (cloudConfigured.isNotEmpty()) {
        localized(
            "${cloudConfigured.joinToString(" & ")} configured",
            "${cloudConfigured.joinToString(" / ")} 已配置",
        )
    } else {
        localized("WebDAV music & backup · Navidrome library", "WebDAV 音乐与备份 · Navidrome 私有曲库")
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = AeSpacing.md,
            top = AeSpacing.sm,
            end = AeSpacing.md,
            bottom = padding.calculateBottomPadding() + AeSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(AeSpacing.lg),
    ) {
        item(key = "settings-header") {
            Text(
                text = localized("Settings", "设置"),
                style = if (state.immersiveTitles) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
            )
        }

        item(key = "settings-listening") {
            SettingsGroup(localized("Listening & Interface", "播放与外观")) {
                SettingsCategoryCard(
                    icon = AeIcons.Music,
                    title = localized("Playback & Night Mode", "播放与夜间"),
                    subtitle = localized(
                        "$qualitySummary · Night volume, sleep timer & lyrics",
                        "$qualitySummary · 夜间低音量、睡眠定时与歌词来源",
                    ),
                    onClick = { onAction(SettingsAction.OpenAudioSettings) },
                )
                GroupDivider()
                SettingsCategoryCard(
                    icon = AeIcons.Palette,
                    title = localized("Appearance & Haptics", "外观与触感"),
                    subtitle = appearanceSummary,
                    onClick = { onAction(SettingsAction.OpenAppearanceSettings) },
                )
                GroupDivider()
                SettingsCategoryCard(
                    icon = AeIcons.Account,
                    title = localized("Music Platforms & Accounts", "音乐平台与账号"),
                    subtitle = localized(
                        "NetEase & Bilibili sign-in and playlist import",
                        "网易云音乐与哔哩哔哩账号登录及歌单导入",
                    ),
                    onClick = { onAction(SettingsAction.OpenSources) },
                )
            }
        }

        item(key = "settings-data") {
            SettingsGroup(localized("Data & Services", "存储与服务")) {
                SettingsCategoryCard(
                    icon = AeIcons.Cloud,
                    title = localized("Updates & Sources", "更新与来源"),
                    subtitle = localized("Self-hosted updates, search, playback and lyrics", "自建更新、搜索、播放解析与歌词接口"),
                    onClick = { onAction(SettingsAction.OpenUpdatesSettings) },
                )
                GroupDivider()
                SettingsCategoryCard(
                    icon = AeIcons.Storage,
                    title = localized("Storage & Backup", "存储与备份"),
                    subtitle = localized(
                        "Cache ${formatBytes(state.cacheSizeBytes)} · Export & restore settings",
                        "缓存 ${formatBytes(state.cacheSizeBytes)} · 导出与恢复配置",
                    ),
                    onClick = { onAction(SettingsAction.OpenBackupStorageSettings) },
                )
                GroupDivider()
                SettingsCategoryCard(
                    icon = AeIcons.Queue,
                    title = localized("Track Merge & Aliases", "歌曲合并与自定义名称"),
                    subtitle = localized(
                        "${state.trackMergeCount} merged groups · ${state.trackAliasCount} custom titles",
                        "${state.trackMergeCount} 组合并 · ${state.trackAliasCount} 首自定义名称 · 歌单排序与封面",
                    ),
                    onClick = { onAction(SettingsAction.OpenTrackOrganizationSettings) },
                )
                GroupDivider()
                SettingsCategoryCard(
                    icon = AeIcons.Cloud,
                    title = localized("Cloud Sync & Self-Hosted", "云同步与私有曲库"),
                    subtitle = cloudSummary,
                    tag = if (cloudConfigured.isNotEmpty()) localized("Configured", "已配置") else null,
                    onClick = { onAction(SettingsAction.OpenCloudSyncSettings) },
                )
                GroupDivider()
                SettingsCategoryCard(
                    icon = AeIcons.Settings,
                    title = localized("Developer & Diagnostics", "开发与诊断"),
                    subtitle = localized(
                        "Cache limit and sanitized diagnostic logs",
                        "缓存容量上限与脱敏运行诊断日志",
                    ),
                    onClick = { onAction(SettingsAction.OpenDeveloperOptions) },
                )
            }
        }

        item(key = "settings-footer") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AeSpacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "AeMusic ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = canvasPalette.contentVariant,
                )
            }
        }
    }
}
