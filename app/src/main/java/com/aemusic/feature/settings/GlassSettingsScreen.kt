package com.aemusic.feature.settings

import com.aemusic.design.component.horizontalScrollBoundary
import androidx.compose.foundation.background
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
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.effect.AeGlassSpec
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.design.theme.AeVisualStyle
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.LocalAeGlassSpec
import com.aemusic.design.theme.LocalAeVisualStyle
import kotlin.math.abs
import kotlin.math.roundToInt

private data class GlassPreset(
    val englishName: String,
    val chineseName: String,
    val spec: AeGlassSpec,
)

private val GlassPresets = listOf(
    GlassPreset(
        englishName = "Fluid Sheen (Default)",
        chineseName = "水膜流光 (推荐)",
        spec = AeGlassSpec.Default,
    ),
    GlassPreset(
        englishName = "Ice Crystal",
        chineseName = "冰晶高透",
        spec = AeGlassSpec(
            enabled = true,
            surfaceOpacity = 0.58f,
            tintStrength = 0.05f,
            waterFilmStrength = 0.30f,
            refractionStrength = 0.85f,
            borderWidthDp = 1.6f,
            shadowElevationDp = 4f,
        ),
    ),
    GlassPreset(
        englishName = "Atelier Frosted",
        chineseName = "磨砂柔光",
        spec = AeGlassSpec(
            enabled = true,
            surfaceOpacity = 0.86f,
            tintStrength = 0.10f,
            waterFilmStrength = 0.20f,
            refractionStrength = 0.35f,
            borderWidthDp = 0.8f,
            shadowElevationDp = 8f,
        ),
    ),
)

private fun AeGlassSpec.matchesPreset(target: AeGlassSpec): Boolean =
    enabled == target.enabled &&
        abs(surfaceOpacity - target.surfaceOpacity) < 0.015f &&
        abs(waterFilmStrength - target.waterFilmStrength) < 0.015f &&
        abs(refractionStrength - target.refractionStrength) < 0.015f &&
        abs(tintStrength - target.tintStrength) < 0.015f &&
        abs(borderWidthDp - target.borderWidthDp) < 0.08f &&
        abs(shadowElevationDp - target.shadowElevationDp) < 0.5f

@Composable
fun GlassSettingsScreen(
    padding: PaddingValues,
    preferences: AppUiPreferences,
    onBack: () -> Unit,
    onGlassUpdated: (AeGlassSpec) -> Unit,
) {
    var liveSpec by remember(preferences) { mutableStateOf(preferences.glassSpec) }
    val glassEnabled = liveSpec.enabled
    val opacity = liveSpec.surfaceOpacity
    val tintStrength = liveSpec.tintStrength
    val waterFilm = liveSpec.waterFilmStrength
    val refraction = liveSpec.refractionStrength
    val borderWidth = liveSpec.borderWidthDp
    val edgeDepth = liveSpec.shadowElevationDp

    fun applySpec(spec: AeGlassSpec) {
        // Keep the legacy blur field in round-trips through older versions and backups.
        val normalized = spec.copy(blurRadiusDp = liveSpec.blurRadiusDp).normalized()
        liveSpec = normalized
        preferences.glassSpec = normalized
        onGlassUpdated(normalized)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Glass Material", "液态玻璃材质"),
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
            stickyHeader(key = "glass-preview") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(bottom = AeSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                ) {
                    Text(
                        localized("Live preview", "实时效果预览"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val previewPalette = LocalAeCanvasPalette.current
                    val previewBgStops = if (previewPalette.backgroundStops.size >= 3) {
                        listOf(
                            previewPalette.backgroundStops[0],
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.56f),
                            previewPalette.backgroundStops[1],
                        )
                    } else {
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.tertiaryContainer,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.extraLarge)
                            .background(Brush.horizontalGradient(previewBgStops))
                            .padding(horizontal = AeSpacing.md, vertical = 22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompositionLocalProvider(
                            LocalAeVisualStyle provides if (liveSpec.enabled) AeVisualStyle.GLASS else AeVisualStyle.MATERIAL,
                            LocalAeGlassSpec provides liveSpec,
                        ) {
                            AeSurface(
                                role = AeSurfaceRole.Floating,
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.extraLarge,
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
                                        fallbackKey = "glass-preview-sleeve",
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.size(44.dp),
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (liveSpec.enabled) {
                                                localized("Before the Rain Stops", "雨停以前")
                                            } else {
                                                localized("Pure Material surface", "纯净 Material 表面")
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = localized(
                                                "Opacity ${(liveSpec.surfaceOpacity * 100f).roundToInt()}% · Border ${String.format(java.util.Locale.US, "%.1f", liveSpec.borderWidthDp)} dp",
                                                "不透明度 ${(liveSpec.surfaceOpacity * 100f).roundToInt()}% · 边宽 ${String.format(java.util.Locale.US, "%.1f", liveSpec.borderWidthDp)} dp",
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    FilledTonalIconButton(
                                        onClick = {},
                                        enabled = false,
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(AeIcons.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "glass-toggle") {
                SettingsGroup(localized("Material Mode", "渲染模式")) {
                    ToggleRow(
                        title = localized("Liquid glass surfaces", "启用液态玻璃质感"),
                        description = localized(
                            "Applies translucent prism highlights to floating dock and hero cards. Turn off for pure Material.",
                            "为悬浮底栏与首页主卡提供玻璃折射高光；关闭即可使用纯净 Material。",
                        ),
                        checked = glassEnabled,
                        onChecked = { enabled ->
                            applySpec(liveSpec.copy(enabled = enabled))
                        },
                    )
                }
            }

            item(key = "glass-presets-sliders") {
                SettingsGroup(localized("Presets & Surface Parameters", "预设与可见参数")) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScrollBoundary()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                    ) {
                        GlassPresets.forEach { preset ->
                            FilterChip(
                                selected = liveSpec.matchesPreset(preset.spec),
                                onClick = { applySpec(preset.spec) },
                                shape = CircleShape,
                                label = { Text(localized(preset.englishName, preset.chineseName)) },
                            )
                        }
                    }
                    GroupDivider()
                    SliderRow(
                        title = localized("Surface opacity", "表面不透明度"),
                        description = localized("Slide right for a more solid surface", "向右滑动更实，文字对比更稳"),
                        value = opacity,
                        enabled = glassEnabled,
                        valueLabel = "${(opacity * 100f).roundToInt()}%",
                        valueRange = AeGlassSpec.MinSurfaceOpacity..AeGlassSpec.MaxSurfaceOpacity,
                        onValueChange = { applySpec(liveSpec.copy(surfaceOpacity = it)) },
                    )
                    GroupDivider()
                    SliderRow(
                        title = localized("Water-film sheen", "水膜流光"),
                        value = waterFilm,
                        enabled = glassEnabled,
                        valueLabel = "${(waterFilm * 100f).roundToInt()}%",
                        onValueChange = { applySpec(liveSpec.copy(waterFilmStrength = it)) },
                    )
                    GroupDivider()
                    SliderRow(
                        title = localized("Edge specular highlight", "边框折射高光"),
                        value = refraction,
                        enabled = glassEnabled,
                        valueLabel = "${(refraction * 100f).roundToInt()}%",
                        onValueChange = { applySpec(liveSpec.copy(refractionStrength = it)) },
                    )
                    GroupDivider()
                    SliderRow(
                        title = localized("Border width", "高光边宽"),
                        value = borderWidth,
                        enabled = glassEnabled && refraction > 0f,
                        description = if (glassEnabled && refraction == 0f) {
                            localized("Increase the edge highlight to adjust its width.", "调高边框折射高光后可调整边宽。")
                        } else null,
                        valueLabel = "${String.format(java.util.Locale.US, "%.1f", borderWidth)} dp",
                        valueRange = AeGlassSpec.MinBorderWidth..AeGlassSpec.MaxBorderWidth,
                        onValueChange = { applySpec(liveSpec.copy(borderWidthDp = it)) },
                    )
                    GroupDivider()
                    SliderRow(
                        title = localized("Lower edge shading", "底缘阴影"),
                        description = localized("Deepens the lower edge of the glass surface.", "加深玻璃底缘的阴影。"),
                        value = edgeDepth,
                        enabled = glassEnabled,
                        valueLabel = "${(edgeDepth / AeGlassSpec.MaxShadowElevation * 100f).roundToInt()}%",
                        valueRange = 0f..AeGlassSpec.MaxShadowElevation,
                        onValueChange = { applySpec(liveSpec.copy(shadowElevationDp = it)) },
                    )
                    GroupDivider()
                    SliderRow(
                        title = localized("Color tint strength", "色调融合浓度"),
                        value = tintStrength,
                        enabled = glassEnabled,
                        valueLabel = "${(tintStrength * 100f).roundToInt()}%",
                        valueRange = 0f..AeGlassSpec.MaxTintStrength,
                        onValueChange = { applySpec(liveSpec.copy(tintStrength = it)) },
                    )
                }
            }

            item(key = "glass-reset") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        shape = CircleShape,
                        onClick = { applySpec(AeGlassSpec.Default) },
                    ) {
                        Text(localized("Reset to default preset", "恢复默认预设"))
                    }
                }
            }
        }
    }
}
