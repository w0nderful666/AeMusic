package com.aemusic.feature.settings

import com.aemusic.design.component.horizontalScrollBoundary
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.haptic.AeHapticController
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.AeHapticProfile
import com.aemusic.design.haptic.AeHapticSpec
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeColorMode
import com.aemusic.design.theme.AeSpacing
import com.aemusic.design.theme.AeVisualStyle
import com.aemusic.design.theme.ArtworkBackdropStyle
import com.aemusic.design.theme.ArtworkColorStrategy
import com.aemusic.design.theme.ArtworkPlayerAppearance
import com.aemusic.design.theme.ArtworkSwatches
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.LocalAeGlassSpec
import com.aemusic.design.theme.LocalAeVisualStyle
import com.aemusic.design.theme.artworkBackdrop
import kotlin.math.abs
import kotlin.math.roundToInt

private data class ColorStrengthPreset(
    val strength: Float,
    val englishLabel: String,
    val chineseLabel: String,
)

private val ColorStrengthPresets = listOf(
    ColorStrengthPreset(0.35f, "Soft 35%", "柔和 35%"),
    ColorStrengthPreset(0.75f, "Standard 75%", "标准 75%"),
    ColorStrengthPreset(1.00f, "Rich 100%", "浓郁 100%"),
    ColorStrengthPreset(1.35f, "Immersive 135%", "沉浸 135%"),
    ColorStrengthPreset(1.50f, "Max 150%", "最高 150%"),
)

private data class SliderGranularityOption(
    val step: Float,
    val englishLabel: String,
    val chineseLabel: String,
)

private val SliderGranularityOptions = listOf(
    SliderGranularityOption(0.01f, "Fine 1%", "精细 1%"),
    SliderGranularityOption(0.02f, "Standard 2%", "标准 2%"),
    SliderGranularityOption(0.05f, "Coarse 5%", "段落 5%"),
)

@Composable
fun AppearanceSettingsScreen(
    padding: PaddingValues,
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    onBack: () -> Unit,
    artworkSwatches: ArtworkSwatches? = null,
) {
    val haptics = LocalAeHaptics.current
    val context = LocalContext.current
    val view = LocalView.current
    val hapticSpec = state.hapticSpec.normalized()
    var showHapticDetails by rememberSaveable { mutableStateOf(false) }
    var previewAppBackdrop by rememberSaveable { mutableStateOf(!state.artworkColors && state.artworkBackground) }

    fun updateHaptics(updated: AeHapticSpec, previewEvent: AeHapticEvent? = null) {
        val normalized = updated.normalized()
        onAction(SettingsAction.SetHapticSpec(normalized))
        if (previewEvent != null && normalized.enabled) {
            AeHapticController(context, view, normalized).perform(previewEvent)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Appearance & Haptics", "外观与触感"),
            onBack = onBack,
        )
        LazyColumn(
            contentPadding = PaddingValues(
                start = AeSpacing.md,
                top = AeSpacing.xs,
                end = AeSpacing.md,
                bottom = padding.calculateBottomPadding() + AeSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.lg),
        ) {
            item(key = "color-mode") {
                SettingsGroup(localized("Theme & Material", "主题与材质")) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScrollBoundary()
                            .horizontalScroll(rememberScrollState())
                            .padding(AeSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                    ) {
                        AeColorMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.colorMode == mode,
                                onClick = {
                                    haptics.perform(AeHapticEvent.LightClick)
                                    onAction(SettingsAction.SetColorMode(mode))
                                },
                                shape = CircleShape,
                                label = { Text(colorModeLabel(mode)) },
                            )
                        }
                    }
                    GroupDivider()
                    ToggleRow(
                        title = localized("Liquid glass surfaces", "启用液态玻璃质感"),
                        description = localized(
                            "Apply translucent prism surfaces to the floating dock and hero card; turn off for pure Material.",
                            "为悬浮底栏与首页主卡启用玻璃折射质感；关闭可切换纯净 Material。",
                        ),
                        checked = state.glassEnabled,
                        onChecked = { onAction(SettingsAction.SetGlassEnabled(it)) },
                    )
                    GroupDivider()
                    NavigationRow(
                        title = localized("Fine-tune glass material", "液态玻璃参数微调"),
                        description = localized(
                            "Opacity ${(state.glassClarity * 100f).roundToInt()}% · Sheen, edge highlight & tint",
                            "不透明度 ${(state.glassClarity * 100f).roundToInt()}% · 水膜流光、边框高光与色调融合",
                        ),
                        onClick = { onAction(SettingsAction.OpenGlassSettings) },
                    )
                }
            }

            item(key = "artwork-palette") {
                val colorActive = state.artworkBackground || state.artworkColors
                val percent = (state.colorStrength * 100f).roundToInt()
                SettingsGroup(localized("Artwork Colors & Typography", "封面取色与标题")) {
                    ToggleRow(
                        title = localized("Artwork tint in app pages", "应用页面封面染色"),
                        description = localized(
                            "Apply the cover palette to Home, Library, and other app pages.",
                            "用当前封面为首页、曲库等应用页面配色。",
                        ),
                        checked = state.artworkBackground,
                        onChecked = {
                            previewAppBackdrop = true
                            onAction(SettingsAction.SetArtworkBackground(it))
                        },
                    )
                    GroupDivider()
                    ToggleRow(
                        title = localized("Artwork colors in player", "播放器封面配色"),
                        description = localized(
                            "Color the full-screen player and its controls, including the lyrics view.",
                            "为全屏播放器及其控件配色，含竖屏歌词和横屏双栏。",
                        ),
                        checked = state.artworkColors,
                        onChecked = {
                            previewAppBackdrop = false
                            onAction(SettingsAction.SetArtworkColors(it))
                        },
                    )
                    GroupDivider()
                    ArtworkChoiceRow(
                        title = localized("Player background", "播放器背景样式"),
                        description = backdropDescription(state.artworkBackdropStyle),
                        options = ArtworkBackdropStyle.entries,
                        selected = state.artworkBackdropStyle,
                        enabled = state.artworkColors,
                        label = { backdropLabel(it) },
                        onSelected = {
                            previewAppBackdrop = false
                            onAction(SettingsAction.SetArtworkBackdropStyle(it))
                        },
                    )
                    GroupDivider()
                    ArtworkChoiceRow(
                        title = localized("App background", "全局背景样式"),
                        description = backdropDescription(state.appArtworkBackdropStyle),
                        options = ArtworkBackdropStyle.entries,
                        selected = state.appArtworkBackdropStyle,
                        enabled = state.artworkBackground,
                        label = { backdropLabel(it) },
                        onSelected = {
                            previewAppBackdrop = true
                            onAction(SettingsAction.SetAppArtworkBackdropStyle(it))
                        },
                    )
                    GroupDivider()
                    ArtworkChoiceRow(
                        title = localized("Cover palette", "封面取色方案"),
                        description = strategyDescription(state.artworkColorStrategy),
                        options = ArtworkColorStrategy.entries,
                        selected = state.artworkColorStrategy,
                        enabled = colorActive,
                        label = { strategyLabel(it) },
                        onSelected = { onAction(SettingsAction.SetArtworkColorStrategy(it)) },
                    )
                    AppearanceLiveSampleCard(
                        state = state,
                        modifier = Modifier.padding(horizontal = AeSpacing.md, vertical = AeSpacing.xs),
                        artworkSwatches = artworkSwatches,
                        previewApp = previewAppBackdrop,
                    )
                    SliderRow(
                        title = localized("Artwork color strength", "封面取色强度"),
                        value = state.colorStrength,
                        enabled = colorActive,
                        valueLabel = "${strengthLabel(state.colorStrength)} · $percent%",
                        valueRange = 0f..1.5f,
                        onValueChange = { onAction(SettingsAction.SetColorStrength(it)) },
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScrollBoundary()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = AeSpacing.md, end = AeSpacing.md, bottom = AeSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                    ) {
                        ColorStrengthPresets.forEach { preset ->
                            FilterChip(
                                selected = abs(state.colorStrength - preset.strength) < 0.02f,
                                enabled = colorActive,
                                onClick = {
                                    haptics.perform(AeHapticEvent.LightClick)
                                    onAction(SettingsAction.SetColorStrength(preset.strength))
                                },
                                shape = CircleShape,
                                label = { Text(localized(preset.englishLabel, preset.chineseLabel)) },
                            )
                        }
                    }
                    GroupDivider()
                    ToggleRow(
                        title = localized("Immersive page titles", "大号衬线页标题"),
                        description = localized(
                            "Use prominent editorial serif titles on top-level screens.",
                            "在首页、搜索、曲库与设置使用大号衬线标题。",
                        ),
                        checked = state.immersiveTitles,
                        onChecked = { onAction(SettingsAction.SetImmersiveTitles(it)) },
                    )
                }
            }

            item(key = "player-artwork") {
                SettingsGroup(localized("Player artwork", "播放页封面")) {
                    ToggleRow(
                        title = localized("Spinning CD", "旋转 CD"),
                        description = localized("Rotate during playback; pause holds the angle. Turn off for the original cover.", "播放时旋转，暂停保持角度；关闭后使用普通封面。"),
                        checked = state.cdArtworkEnabled,
                        onChecked = { onAction(SettingsAction.SetCdArtworkEnabled(it)) },
                    )
                    GroupDivider()
                    ToggleRow(
                        title = localized("Long-press cover for full preview", "长按封面查看完整原图"),
                        description = localized(
                            "Long-press player artwork to view uncropped full image and save to gallery.",
                            "在播放页长按封面可全屏展示完整比例原图，并支持保存原图到相册。",
                        ),
                        checked = state.longPressCoverPreviewEnabled,
                        onChecked = { onAction(SettingsAction.SetLongPressCoverPreview(it)) },
                    )
                }
            }
            item(key = "haptics-motor") {
                val variableIntensity = remember(context, hapticSpec.profile) { haptics.supportsVariableIntensity }
                SettingsGroup(localized("Haptics", "触感反馈")) {
                    ToggleRow(
                        title = localized("Global haptic feedback", "全局触感震动"),
                        description = localized(
                            "Tactile feedback across playback controls, sliders, navigation and lists.",
                            "为播放控制、导航切换、开关与字母索引提供触感反馈。",
                        ),
                        checked = hapticSpec.enabled,
                        onChecked = { enabled ->
                            updateHaptics(
                                hapticSpec.copy(enabled = enabled),
                                previewEvent = if (enabled) AeHapticEvent.ConfirmClick else null,
                            )
                        },
                    )
                    GroupDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.perform(AeHapticEvent.LightClick)
                                showHapticDetails = !showHapticDetails
                            }
                            .padding(horizontal = AeSpacing.md, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        SettingText(
                            title = if (showHapticDetails) {
                                localized("Hide motor & slider tuning", "收起马达与滑杆调校")
                            } else {
                                localized("Motor waveform & slider ticks", "马达模式、强度与滑杆刻度")
                            },
                            description = "${hapticProfileLabel(hapticSpec.profile)} · ${(hapticSpec.strength * 100f).roundToInt()}%",
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (showHapticDetails) AeIcons.Down else AeIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AnimatedVisibility(visible = showHapticDetails) {
                        Column(Modifier.fillMaxWidth()) {
                            GroupDivider()
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = AeSpacing.md, top = AeSpacing.sm, end = AeSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            ) {
                                Text(
                                    localized("Motor waveform profile", "马达驱动模式"),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScrollBoundary()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(bottom = AeSpacing.sm),
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                                ) {
                                    AeHapticProfile.entries.forEach { profile ->
                                        FilterChip(
                                            selected = hapticSpec.profile == profile,
                                            enabled = hapticSpec.enabled,
                                            onClick = {
                                                updateHaptics(
                                                    hapticSpec.copy(profile = profile),
                                                    previewEvent = AeHapticEvent.ConfirmClick,
                                                )
                                            },
                                            shape = CircleShape,
                                            label = { Text(hapticProfileLabel(profile)) },
                                        )
                                    }
                                }
                            }
                            GroupDivider()
                            SliderRow(
                                title = localized("Vibration intensity", "震动强度"),
                                description = when {
                                    hapticSpec.profile == AeHapticProfile.SYSTEM_CLASSIC -> localized(
                                        "Android controls intensity in System Classic mode.",
                                        "经典系统模式的震动强度由 Android 控制。",
                                    )
                                    !variableIntensity -> localized(
                                        "The selected profile uses fixed haptics on this device.",
                                        "此设备在当前模式下使用固定强度。",
                                    )
                                    else -> localized("Compare levels using the test buttons below.", "可在下方试振台比较强度。")
                                },
                                value = hapticSpec.strength,
                                enabled = hapticSpec.enabled && variableIntensity,
                                valueLabel = if (variableIntensity) "${(hapticSpec.strength * 100f).roundToInt()}%"
                                    else localized("Device controlled", "设备控制"),
                                valueRange = AeHapticSpec.MinStrength..AeHapticSpec.MaxStrength,
                                onValueChange = { strength ->
                                    updateHaptics(hapticSpec.copy(strength = strength))
                                },
                            )
                            GroupDivider()
                            ToggleRow(
                                title = localized("Slider gear-tick haptics", "进度条刻度震感"),
                                description = localized(
                                    "Notched tick feedback while scrubbing tracks or tuning sliders.",
                                    "拖动进度条与设置滑块时提供刻度反馈。",
                                ),
                                checked = hapticSpec.sliderHapticsEnabled,
                                enabled = hapticSpec.enabled,
                                onChecked = { sliderEnabled ->
                                    updateHaptics(
                                        hapticSpec.copy(sliderHapticsEnabled = sliderEnabled),
                                        previewEvent = if (sliderEnabled) AeHapticEvent.SliderStep else null,
                                    )
                                },
                            )
                            GroupDivider()
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = AeSpacing.md, top = AeSpacing.sm, end = AeSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            ) {
                                Text(
                                    localized("Slider tick density", "滑杆刻度密度"),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScrollBoundary()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(bottom = AeSpacing.sm),
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                                ) {
                                    SliderGranularityOptions.forEach { option ->
                                        FilterChip(
                                            selected = abs(hapticSpec.sliderStepGranularity - option.step) < 0.004f,
                                            enabled = hapticSpec.enabled && hapticSpec.sliderHapticsEnabled,
                                            onClick = {
                                                updateHaptics(
                                                    hapticSpec.copy(sliderStepGranularity = option.step),
                                                    previewEvent = AeHapticEvent.SliderStep,
                                                )
                                            },
                                            shape = CircleShape,
                                            label = { Text(localized(option.englishLabel, option.chineseLabel)) },
                                        )
                                    }
                                }
                            }
                            GroupDivider()
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(AeSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            ) {
                                Text(
                                    localized("Haptic test bench", "震感试振台"),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScrollBoundary()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                                ) {
                                    val testEvents = listOf(
                                        AeHapticEvent.Tick to localized("Tick", "轻刻度"),
                                        AeHapticEvent.ConfirmClick to localized("Confirm", "确认脉冲"),
                                        AeHapticEvent.Boundary to localized("Boundary", "边界阻尼"),
                                        AeHapticEvent.FavoriteHeartbeat to localized("Heartbeat", "收藏心跳"),
                                    )
                                    testEvents.forEach { (event, label) ->
                                        OutlinedButton(
                                            onClick = { haptics.perform(event) },
                                            enabled = hapticSpec.enabled,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        ) {
                                            Text(label, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "navigation-layout") {
                SettingsGroup(localized("Navigation & Language", "导航与语言")) {
                    ToggleRow(
                        title = localized("Four bottom destinations", "四个底部入口"),
                        description = localized(
                            "Show Settings directly in the bottom dock; otherwise access it from Library.",
                            "在底部栏显示“设置”；关闭后可从曲库右上角进入。",
                        ),
                        checked = state.fourTabs,
                        onChecked = { onAction(SettingsAction.SetFourTabs(it)) },
                    )
                    GroupDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScrollBoundary()
                            .horizontalScroll(rememberScrollState())
                            .padding(AeSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                    ) {
                        AppLanguage.entries.forEach { option ->
                            FilterChip(
                                selected = state.language == option,
                                onClick = {
                                    haptics.perform(AeHapticEvent.LightClick)
                                    onAction(SettingsAction.SetLanguage(option))
                                },
                                shape = CircleShape,
                                label = { Text(languageLabel(option)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> ArtworkChoiceRow(
    title: String,
    description: String,
    options: List<T>,
    selected: T,
    enabled: Boolean,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit,
) {
    val haptics = LocalAeHaptics.current
    Column(Modifier.fillMaxWidth().padding(vertical = AeSpacing.sm)) {
        Column(Modifier.padding(horizontal = AeSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(
            Modifier.horizontalScrollBoundary().horizontalScroll(rememberScrollState()).padding(horizontal = AeSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = {
                        haptics.perform(AeHapticEvent.LightClick)
                        onSelected(option)
                    },
                    enabled = enabled,
                    shape = CircleShape,
                    label = { Text(label(option)) },
                )
            }
        }
    }
}

@Composable
private fun backdropLabel(style: ArtworkBackdropStyle) = when (style) {
    ArtworkBackdropStyle.GRADIENT -> localized("Gradient", "渐变")
    ArtworkBackdropStyle.EDGE -> localized("Cover edges", "封面延展")
    ArtworkBackdropStyle.GLOW -> localized("Glow", "光晕")
    ArtworkBackdropStyle.SOLID -> localized("Solid", "纯色")
}

@Composable
private fun backdropDescription(style: ArtworkBackdropStyle) = when (style) {
    ArtworkBackdropStyle.GRADIENT -> localized("Colors shift from top to bottom.", "颜色自上而下过渡。")
    ArtworkBackdropStyle.EDGE -> localized("Colors from the cover edges extend into the background.", "提取封面四周的颜色，在相应方向晕开。")
    ArtworkBackdropStyle.GLOW -> localized("Soft pools of color spread from the corners.", "在屏幕角落铺开几处柔和光晕。")
    ArtworkBackdropStyle.SOLID -> localized("A single cover tone fills the player.", "用一个封面色调铺满播放器。")
}

@Composable
private fun strategyLabel(strategy: ArtworkColorStrategy) = when (strategy) {
    ArtworkColorStrategy.BALANCED -> localized("Balanced", "均衡多色")
    ArtworkColorStrategy.DOMINANT -> localized("Dominant", "面积主色")
    ArtworkColorStrategy.VIBRANT -> localized("Vibrant", "鲜艳点色")
    ArtworkColorStrategy.MUTED -> localized("Muted", "低饱和")
}

@Composable
private fun strategyDescription(strategy: ArtworkColorStrategy) = when (strategy) {
    ArtworkColorStrategy.BALANCED -> localized("Pair two distinct colors when the cover has them.", "从封面搭配两种明显不同的代表色。")
    ArtworkColorStrategy.DOMINANT -> localized("Follow the largest color area, including black or white.", "跟随封面占比最大的色块，黑白封面也适用。")
    ArtworkColorStrategy.VIBRANT -> localized("Bring forward a saturated color from the cover.", "优先选用封面中面积足够的鲜活色块。")
    ArtworkColorStrategy.MUTED -> localized("Blend the cover tone toward gray.", "保留封面的色相，同时降低饱和度。")
}

private val SampleArtworkSwatches = ArtworkSwatches(
    dominant = Color(0xFF285786),
    chromaticColors = listOf(Color(0xFF285786), Color(0xFFD68455), Color(0xFF825772)),
    vibrant = Color(0xFFD68455),
    muted = Color(0xFF825772),
    edgeColors = listOf(Color(0xFF274C6E), Color(0xFFE9915D), Color(0xFF735776), Color(0xFF24476A)),
)

@Composable
internal fun AppearanceLiveSampleCard(
    state: SettingsUiState,
    modifier: Modifier = Modifier,
    artworkSwatches: ArtworkSwatches? = null,
    previewApp: Boolean = false,
) {
    val swatches = artworkSwatches ?: SampleArtworkSwatches
    val style = if (previewApp) state.appArtworkBackdropStyle else state.artworkBackdropStyle
    val enabled = if (previewApp) state.artworkBackground else state.artworkColors
    ArtworkPlayerAppearance(
        colors = swatches.colors(state.artworkColorStrategy),
        strength = state.colorStrength,
        enabled = enabled,
        style = style,
        edgeColors = swatches.edgeColors,
    ) {
        val scope = if (previewApp) localized("App", "全局") else localized("Player", "播放器")
        val effect = if (enabled) backdropLabel(style) else localized("Theme background", "主题底色")
        ArtworkAppearancePreview(state.glassEnabled, modifier, artworkSwatches != null, "$scope · $effect")
    }
}

@Composable
private fun ArtworkAppearancePreview(glassEnabled: Boolean, modifier: Modifier, activeCover: Boolean, effect: String) {
    val palette = LocalAeCanvasPalette.current
    val glassSpec = LocalAeGlassSpec.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .artworkBackdrop(palette)
            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalAeVisualStyle provides if (glassEnabled) AeVisualStyle.GLASS else AeVisualStyle.MATERIAL,
            LocalAeGlassSpec provides glassSpec.copy(enabled = glassEnabled),
        ) {
            AeSurface(
                role = AeSurfaceRole.Floating,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                ) {
                    AeArtwork(
                        painter = null,
                        contentDescription = null,
                        fallbackKey = "appearance-preview-sleeve",
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.size(44.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (activeCover) localized("Current cover preview", "当前封面配色预览")
                            else localized("Sample palette preview", "示例配色预览"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = effect,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun hapticProfileLabel(profile: AeHapticProfile): String = when (profile) {
    AeHapticProfile.Z_AXIS_CRISP -> localized("Z-Axis Crisp", "Z 轴清脆脉冲")
    AeHapticProfile.LINEAR_PRIMITIVE -> localized("Linear Primitives", "原生线性合成")
    AeHapticProfile.SOFT_RESONANCE -> localized("Soft Resonance", "温润柔振")
    AeHapticProfile.SYSTEM_CLASSIC -> localized("System Classic", "系统标准")
}
