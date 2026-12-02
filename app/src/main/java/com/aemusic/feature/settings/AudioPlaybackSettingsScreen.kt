package com.aemusic.feature.settings

import com.aemusic.design.component.horizontalScrollBoundary
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.aemusic.design.component.AeFilterChip
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.NightListeningActions
import com.aemusic.feature.common.NightListeningControls
import com.aemusic.playback.NightListeningState
import com.aemusic.playback.QUEUE_PAGE_SIZE_OPTIONS
import com.aemusic.playback.QUEUE_PAGE_SIZE_UNLIMITED
import com.aemusic.playback.normalizeQueuePageSize

@Composable
fun AudioPlaybackSettingsScreen(
    padding: PaddingValues,
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    onBack: () -> Unit,
    nightState: NightListeningState = NightListeningState(),
    nightActions: NightListeningActions = NightListeningActions(),
    cacheContent: @Composable () -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Playback & Night Mode", "播放与夜间"),
            onBack = onBack,
        )
        LazyColumn(
            contentPadding = PaddingValues(
                start = AeSpacing.md,
                top = AeSpacing.sm,
                end = AeSpacing.md,
                bottom = padding.calculateBottomPadding() + AeSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.lg),
        ) {
            item(key = "night-listening") { NightListeningControls(nightState, nightActions) }
            item(key = "loudness-equalization") {
                SettingsGroup(localized("Audio Processing", "音频处理")) {
                    ToggleRow(
                        title = localized("Loudness equalization", "响度均衡"),
                        description = localized(
                            "Prioritizes embedded ReplayGain / Opus R128 tags with peak anti-clipping, falling back to real-time PCM16 balancing for untagged streams.",
                            "优先读取歌曲内嵌的 ReplayGain / Opus R128 响度标签并防止削波失真；无标签的在线歌曲自动回退实时 PCM16 动态均衡。",
                        ),
                        checked = nightState.loudnessNormalizationEnabled,
                        onChecked = nightActions.setLoudnessNormalizationEnabled,
                    )
                }
            }
            item(key = "song-cache") { cacheContent() }

            item(key = "stream-quality") {
                SettingsGroup(localized("Audio Stream Quality", "流媒体音质")) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                    ) {
                        SettingText(
                            localized("Default stream quality", "默认流媒体音质"),
                            localized(
                                "Preferred audio stream quality for online playback (gracefully falls back when restricted)",
                                "优先请求的在线流媒体音质级别（遇版权或权限限制时自动平滑降级）",
                            ),
                        )
                        Spacer(Modifier.height(AeSpacing.sm))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScrollBoundary()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                        ) {
                            listOf(
                                "Auto" to localized("Auto (Best)", "自动最佳"),
                                "Standard" to localized("Standard 128k", "标准 128k"),
                                "High" to localized("High 320k", "极高 320k"),
                                "Lossless" to localized("Lossless FLAC", "无损 FLAC"),
                            ).forEach { (key, label) ->
                                AeFilterChip(
                                    selected = state.defaultStreamQuality == key,
                                    label = label,
                                    onClick = { onAction(SettingsAction.SetDefaultStreamQuality(key)) },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "playback-prefetch") {
                SettingsGroup(localized("Playback, Queue & Probing", "播放体验、队列与预解析")) {
                    ToggleRow(
                        title = localized("Pre-resolve next track", "下一首智能预解析"),
                        description = localized(
                            "Resolve the next track's stream address in advance when playback is ready.",
                            "在当前歌曲可播放后，提前解析下一首的音频地址。",
                        ),
                        checked = state.nextTrackPrefetch,
                        onChecked = { onAction(SettingsAction.SetNextTrackPrefetch(it)) },
                    )
                    GroupDivider()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                    ) {
                        SettingText(
                            localized("Bilibili parse candidate depth", "B站音频流候选探测深度"),
                            localized(
                                "Search deeper if earlier Bilibili audio candidates fail. Larger limits can take longer.",
                                "B 站音轨探测会在首个可用候选停止，前面的候选失败时才会用到更高上限。",
                            ),
                        )
                        Spacer(Modifier.height(AeSpacing.sm))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScrollBoundary()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                        ) {
                            listOf(5, 10, 15, 25).forEach { count ->
                                AeFilterChip(
                                    selected = state.bilibiliBatchCount == count,
                                    label = localized("$count tracks", "$count 条候选"),
                                    onClick = { onAction(SettingsAction.SetBilibiliBatchCount(count)) },
                                )
                            }
                        }
                    }
                    GroupDivider()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                    ) {
                        SettingText(
                            localized("Queue page size", "播放队列单页显示数量"),
                            localized(
                                "Limit how many tracks load at once in Library and Player queues to keep long playlists smooth. Full-queue playback is unaffected.",
                                "控制曲库与播放器队列每次显示的曲目上限，避免超长队列卡顿；完整队列照常顺序或随机播放，并支持随时点击继续加载。",
                            ),
                        )
                        Spacer(Modifier.height(AeSpacing.sm))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScrollBoundary()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                        ) {
                            val selectedPageSize = normalizeQueuePageSize(state.queueDisplayPageSize)
                            QUEUE_PAGE_SIZE_OPTIONS.forEach { option ->
                                val label = when (option) {
                                    25 -> localized("25 tracks", "25 首")
                                    50 -> localized("50 (Default)", "50 首（默认）")
                                    100 -> localized("100 tracks", "100 首")
                                    QUEUE_PAGE_SIZE_UNLIMITED -> localized("Unlimited", "不限制")
                                    else -> localized("$option tracks", "$option 首")
                                }
                                AeFilterChip(
                                    selected = selectedPageSize == option,
                                    label = label,
                                    onClick = { onAction(SettingsAction.SetQueueDisplayPageSize(option)) },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "lyrics-sources") {
                SettingsGroup(localized("Lyrics & Source Badges", "歌词与音源提示")) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                    ) {
                        SettingText(
                            localized("Default lyrics search source", "默认歌词搜索来源"),
                            localized(
                                "Choose where new lyric searches run. Saved matches and built-in lyrics remain available.",
                                "指定新歌词搜索使用的来源。已保存和内嵌歌词仍可使用。",
                            ),
                        )
                        Spacer(Modifier.height(AeSpacing.sm))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScrollBoundary()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                        ) {
                            listOf(
                                "Auto" to localized("Auto", "自动最佳"),
                                "Netease" to localized("NetEase", "网易云音乐"),
                                "Qq" to localized("QQ Music", "QQ 音乐"),
                                "Migu" to localized("Migu Music", "咪咕音乐"),
                                "BilibiliCc" to localized("Bilibili CC", "B站 CC字幕"),
                                "Kugou" to localized("Kugou", "酷狗音乐"),
                                "Kuwo" to localized("Kuwo", "酷我音乐"),
                                "Lrclib" to "LRCLIB",
                                "Embedded" to localized("Embedded", "文件内嵌"),
                                "Custom" to localized("Custom services", "自建歌词服务"),
                            ).forEach { (key, label) ->
                                AeFilterChip(
                                    selected = state.preferredLyricsSource == key,
                                    label = label,
                                    onClick = { onAction(SettingsAction.SetPreferredLyricsSource(key)) },
                                )
                            }
                        }
                    }
                    GroupDivider()
                    ToggleRow(
                        title = localized("Show source replacement badge", "显示音源替补角标"),
                        description = localized(
                            "Indicate in the player when a fallback provider resolved the stream",
                            "当歌曲触发全网轻量换源时，在播放器标题下方展示替补平台标记",
                        ),
                        checked = state.showSourceReplacementBadge,
                        onChecked = { onAction(SettingsAction.SetShowSourceReplacementBadge(it)) },
                    )
                }
            }
        }
    }
}
