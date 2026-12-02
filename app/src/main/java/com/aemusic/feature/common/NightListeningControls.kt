package com.aemusic.feature.common

import com.aemusic.design.component.horizontalScrollBoundary
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.settings.SettingsGroup
import com.aemusic.feature.settings.ToggleRow
import com.aemusic.feature.settings.localized
import com.aemusic.playback.MAX_NIGHT_ATTENUATION_DB
import com.aemusic.playback.MAX_SLEEP_TIMER_SECONDS
import com.aemusic.playback.MIN_NIGHT_ATTENUATION_DB
import com.aemusic.playback.NightListeningState
import com.aemusic.playback.SleepTimerAction
import com.aemusic.playback.SleepTimerState
import kotlin.math.round
import kotlin.math.roundToInt

data class NightListeningActions(
    val setNightModeEnabled: (Boolean) -> Unit = {},
    val setNightAttenuationDb: (Float) -> Unit = {},
    val startSleepTimer: (Int, SleepTimerAction, Boolean) -> Unit = { _, _, _ -> },
    val cancelSleepTimer: () -> Unit = {},
    val setLoudnessNormalizationEnabled: (Boolean) -> Unit = {},
)

/** The player and settings display one controller's state through the same controls. */
@Composable
fun NightListeningControls(
    state: NightListeningState,
    actions: NightListeningActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AeSpacing.lg)) {
        NightVolumeControls(state, actions)
        SleepTimerControls(state.timer, actions)
    }
}

internal fun snapSleepSliderMinutes(raw: Float): Int =
    ((raw.coerceIn(5f, 120f) / 5f).roundToInt() * 5).coerceIn(5, 120)

/** Streamlined quick-access sheet for the player; full presets and fine tuning remain in Settings. */
@Composable
fun CompactNightListeningControls(
    state: NightListeningState,
    actions: NightListeningActions,
    onOpenFullSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalAeHaptics.current
    val attenuationSpan = (MAX_NIGHT_ATTENUATION_DB - MIN_NIGHT_ATTENUATION_DB).takeIf { it > 0f } ?: 1f
    val volumeDescription = localized("Night volume attenuation", "夜间音量衰减")
    val timerDescription = localized("Sleep timer duration", "睡眠定时时长")
    val defaultMinutes = ((state.timer.durationSeconds.takeIf { it > 0 } ?: 30 * 60) / 60).coerceIn(5, 120)
    var selectedMinutes by rememberSaveable(state.timer.durationSeconds) { mutableIntStateOf(snapSleepSliderMinutes(defaultMinutes.toFloat())) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AeSpacing.md)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                localized("Night listening", "夜间收听"),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                haptics.perform(AeHapticEvent.LightClick)
                onOpenFullSettings()
            }) {
                Icon(AeIcons.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(localized("More settings", "更多设置"))
            }
        }

        AeSurface(role = AeSurfaceRole.Raised, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(localized("Night volume", "夜间低音量"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.enabled) {
                                localized("%.1f dB · %s", "%.1f dB · 原音量 %s")
                                    .format(state.attenuationDb, formatNightGain(state.gain))
                            } else {
                                localized("Off · drag slider or tap preset", "已关闭 · 拖动滑条或点预设快速开启")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.enabled,
                        onCheckedChange = { enabled ->
                            haptics.perform(AeHapticEvent.LightClick)
                            actions.setNightModeEnabled(enabled)
                        },
                    )
                }
                Slider(
                    value = state.attenuationDb.coerceIn(MIN_NIGHT_ATTENUATION_DB, MAX_NIGHT_ATTENUATION_DB),
                    onValueChange = { next ->
                        if (!state.enabled) actions.setNightModeEnabled(true)
                        haptics.onSliderMove(((next - MIN_NIGHT_ATTENUATION_DB) / attenuationSpan).coerceIn(0f, 1f))
                        actions.setNightAttenuationDb(round(next * 10f) / 10f)
                    },
                    onValueChangeFinished = { haptics.resetSliderTracking() },
                    valueRange = MIN_NIGHT_ATTENUATION_DB..MAX_NIGHT_ATTENUATION_DB,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = volumeDescription },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScrollBoundary()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                ) {
                    listOf(-18f, -30f, -42f, -60f).forEach { db ->
                        FilterChip(
                            selected = state.enabled && state.attenuationDb == db,
                            shape = CircleShape,
                            onClick = {
                                haptics.perform(AeHapticEvent.LightClick)
                                if (!state.enabled) actions.setNightModeEnabled(true)
                                actions.setNightAttenuationDb(db)
                            },
                            label = { Text("${db.toInt()} dB") },
                        )
                    }
                }
            }
        }

        AeSurface(role = AeSurfaceRole.Raised, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(localized("Loudness equalization", "响度均衡"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        localized(
                            "Smoothly balance quiet and loud songs",
                            "实时平衡歌曲音量大小，防止切歌忽大忽小",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.loudnessNormalizationEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.loudnessNormalizationEnabled,
                    onCheckedChange = { enabled ->
                        haptics.perform(AeHapticEvent.LightClick)
                        actions.setLoudnessNormalizationEnabled(enabled)
                    },
                )
            }
        }

        AeSurface(role = AeSurfaceRole.Raised, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                if (state.timer.active) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AeSpacing.sm, vertical = AeSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (state.timer.waitingForTrackEnd) {
                                        localized("Finishing this track", "等待本曲结束")
                                    } else {
                                        formatSleepDuration(state.timer.remainingSeconds)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    sleepActionLabel(state.timer.action, state.timer.finishCurrentTrack),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            TextButton(
                                onClick = {
                                    haptics.perform(AeHapticEvent.LightClick)
                                    actions.cancelSleepTimer()
                                },
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            ) {
                                Text(localized("Cancel", "取消"))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        localized("Sleep timer", "睡眠定时"),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        localized("%d min", "%d 分钟").format(selectedMinutes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Slider(
                    value = selectedMinutes.toFloat(),
                    onValueChange = { next ->
                        val snapped = snapSleepSliderMinutes(next)
                        if (snapped != selectedMinutes) {
                            haptics.onSliderMove(((snapped - 5) / 115f).coerceIn(0f, 1f))
                            selectedMinutes = snapped
                        }
                    },
                    onValueChangeFinished = {
                        haptics.resetSliderTracking()
                        actions.startSleepTimer(
                            selectedMinutes * 60,
                            state.timer.action,
                            state.timer.finishCurrentTrack,
                        )
                    },
                    valueRange = 5f..120f,
                    steps = 22,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = timerDescription },
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScrollBoundary()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                ) {
                    listOf(15, 30, 45, 60).forEach { minutes ->
                        FilterChip(
                            selected = state.timer.active && !state.timer.waitingForTrackEnd && state.timer.durationSeconds == minutes * 60,
                            shape = CircleShape,
                            onClick = {
                                haptics.perform(AeHapticEvent.LightClick)
                                selectedMinutes = minutes
                                actions.startSleepTimer(
                                    minutes * 60,
                                    state.timer.action,
                                    state.timer.finishCurrentTrack,
                                )
                            },
                            label = { Text(localized("%dm", "%d分").format(minutes)) },
                        )
                    }
                    FilterChip(
                        selected = state.timer.active && state.timer.waitingForTrackEnd,
                        shape = CircleShape,
                        onClick = {
                            haptics.perform(AeHapticEvent.LightClick)
                            actions.startSleepTimer(0, state.timer.action, true)
                        },
                        label = { Text(localized("Finish track", "播完本曲")) },
                    )
                }

                Text(
                    localized(
                        "%s · Custom duration & step tuning are in More settings.",
                        "%s · 自定义时分秒、微调步长和到期动作可在“更多设置”调整。",
                    ).format(sleepActionLabel(state.timer.action, state.timer.finishCurrentTrack)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NightVolumeControls(state: NightListeningState, actions: NightListeningActions) {
    val haptics = LocalAeHaptics.current
    var stepDb by rememberSaveable { mutableFloatStateOf(1f) }
    var optionsExpanded by rememberSaveable { mutableStateOf(false) }
    val volumeDescription = localized("Night volume attenuation", "夜间音量衰减")
    val attenuationSpan = (MAX_NIGHT_ATTENUATION_DB - MIN_NIGHT_ATTENUATION_DB).takeIf { it > 0f } ?: 1f
    SettingsGroup(localized("Quiet listening", "夜间低音量")) {
        ToggleRow(
            title = localized("Night volume", "启用夜间低音量"),
            description = localized("Lower this app below the system's minimum volume.", "在系统最低音量之下，继续降低本应用音量。"),
            checked = state.enabled,
            onChecked = actions.setNightModeEnabled,
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xxs)) {
                Text(localized("Attenuation target", "衰减目标"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("%.1f dB".format(state.attenuationDb), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                Text(
                    if (state.enabled) localized("%s of original", "原音量的 %s").format(formatNightGain(state.gain)) else localized("Not attenuated", "当前不衰减"),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = state.attenuationDb.coerceIn(MIN_NIGHT_ATTENUATION_DB, MAX_NIGHT_ATTENUATION_DB),
                onValueChange = { next ->
                    haptics.onSliderMove(((next - MIN_NIGHT_ATTENUATION_DB) / attenuationSpan).coerceIn(0f, 1f))
                    actions.setNightAttenuationDb(round(next * 10f) / 10f)
                },
                onValueChangeFinished = { haptics.resetSliderTracking() },
                valueRange = MIN_NIGHT_ATTENUATION_DB..MAX_NIGHT_ATTENUATION_DB,
                enabled = state.enabled,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = volumeDescription },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(localized("Quieter · −80 dB", "更轻 · −80 dB"), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(localized("Original · 0 dB", "原音量 · 0 dB"), Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        haptics.perform(AeHapticEvent.LightClick)
                        actions.setNightAttenuationDb((state.attenuationDb - stepDb).coerceAtLeast(MIN_NIGHT_ATTENUATION_DB))
                    },
                    enabled = state.enabled && state.attenuationDb > MIN_NIGHT_ATTENUATION_DB,
                    modifier = Modifier.weight(1f),
                ) { Text("−%.1f dB".format(stepDb)) }
                OutlinedButton(
                    onClick = {
                        haptics.perform(AeHapticEvent.LightClick)
                        actions.setNightAttenuationDb((state.attenuationDb + stepDb).coerceAtMost(MAX_NIGHT_ATTENUATION_DB))
                    },
                    enabled = state.enabled && state.attenuationDb < MAX_NIGHT_ATTENUATION_DB,
                    modifier = Modifier.weight(1f),
                ) { Text("+%.1f dB".format(stepDb)) }
            }
            OptionsDisclosure(
                expanded = optionsExpanded,
                onClick = { optionsExpanded = !optionsExpanded },
                collapsedLabel = localized("Presets & adjustment step", "预设与微调步长"),
                expandedLabel = localized("Hide volume options", "收起音量选项"),
            )
            AnimatedVisibility(
                visible = optionsExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                    Text(localized("Quick levels", "快速选择"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().horizontalScrollBoundary().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        listOf(-18f, -30f, -42f, -60f).forEach { db ->
                            FilterChip(
                                selected = state.attenuationDb == db,
                                enabled = state.enabled,
                                onClick = {
                                    haptics.perform(AeHapticEvent.LightClick)
                                    actions.setNightAttenuationDb(db)
                                },
                                label = { Text("${db.toInt()} dB") },
                            )
                        }
                    }
                    Text(localized("Adjustment step", "微调步长"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().horizontalScrollBoundary().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        listOf(0.1f, 0.5f, 1f, 3f).forEach { step ->
                            FilterChip(
                                selected = stepDb == step,
                                onClick = {
                                    haptics.perform(AeHapticEvent.LightClick)
                                    stepDb = step
                                },
                                label = { Text("%.1f dB".format(step)) },
                            )
                        }
                    }
                }
            }
            Text(
                localized("System volume is unchanged. Turning this off restores the original app volume.", "系统音量不变；关闭夜间模式会恢复应用原音量。"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SleepTimerControls(timer: SleepTimerState, actions: NightListeningActions) {
    val initialSeconds = (timer.durationSeconds.takeIf { it > 0 } ?: 30 * 60).coerceIn(1, MAX_SLEEP_TIMER_SECONDS)
    // Refresh drafts after a timer is configured from the other entry point, not on countdown ticks.
    var hours by rememberSaveable(timer.durationSeconds, timer.action, timer.finishCurrentTrack) { mutableStateOf((initialSeconds / 3600).toString()) }
    var minutes by rememberSaveable(timer.durationSeconds, timer.action, timer.finishCurrentTrack) { mutableStateOf((initialSeconds / 60 % 60).toString()) }
    var seconds by rememberSaveable(timer.durationSeconds, timer.action, timer.finishCurrentTrack) { mutableStateOf((initialSeconds % 60).toString()) }
    var action by rememberSaveable(timer.durationSeconds, timer.action, timer.finishCurrentTrack) { mutableStateOf(timer.action) }
    var finishCurrentTrack by rememberSaveable(timer.durationSeconds, timer.action, timer.finishCurrentTrack) { mutableStateOf(timer.finishCurrentTrack) }
    var customExpanded by rememberSaveable { mutableStateOf(false) }
    val duration = sleepDurationFromInput(hours, minutes, seconds)
    fun setDuration(value: Int) {
        hours = (value / 3600).toString()
        minutes = (value / 60 % 60).toString()
        seconds = (value % 60).toString()
    }
    SettingsGroup(localized("Sleep timer", "睡眠定时")) {
        Column(
            Modifier.fillMaxWidth().padding(AeSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
        ) {
            if (timer.active) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(Modifier.fillMaxWidth().padding(AeSpacing.sm), verticalArrangement = Arrangement.spacedBy(AeSpacing.xxs)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(localized("Sleep timer is on", "睡眠定时已开启"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                            TextButton(
                                onClick = actions.cancelSleepTimer,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
                            ) { Text(localized("Cancel", "取消")) }
                        }
                        Text(
                            if (timer.waitingForTrackEnd) localized("Finishing this track", "等待本曲结束") else formatSleepDuration(timer.remainingSeconds),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(sleepActionLabel(timer.action, timer.finishCurrentTrack), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xxs)) {
                Text(localized("Selected duration", "选定时长"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    duration?.let(::formatSleepDuration) ?: localized("Check custom time", "请修正自定义时长"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    color = if (duration == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(Modifier.fillMaxWidth().horizontalScrollBoundary().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                listOf(15, 30, 45, 60, 90, 120).forEach { preset ->
                    FilterChip(
                        selected = duration == preset * 60,
                        onClick = { setDuration(preset * 60) },
                        label = { Text(localized("%d min", "%d分钟").format(preset)) },
                    )
                }
            }
            OptionsDisclosure(
                expanded = customExpanded,
                onClick = { customExpanded = !customExpanded },
                collapsedLabel = localized("Custom time & fine adjustment", "自定义时长与微调"),
                expandedLabel = localized("Hide custom time", "收起自定义时长"),
            )
            AnimatedVisibility(
                visible = customExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    Text(localized("1 second to 24 hours", "1秒到24小时"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                        DurationField(hours, { hours = it }, localized("h", "时"), localized("Hours", "小时"), Modifier.weight(1f))
                        DurationField(minutes, { minutes = it }, localized("m", "分"), localized("Minutes", "分钟"), Modifier.weight(1f))
                        DurationField(seconds, { seconds = it }, localized("s", "秒"), localized("Seconds", "秒钟"), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth().horizontalScrollBoundary().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        listOf(-60 to "−1m", -10 to "−10s", -1 to "−1s", 1 to "+1s", 10 to "+10s", 60 to "+1m").forEach { (delta, label) ->
                            OutlinedButton(onClick = { setDuration(adjustSleepDuration(duration ?: 1, delta)) }) { Text(label) }
                        }
                    }
                }
            }
            if (duration == null) {
                Text(localized("Enter a duration from 1 second to 24 hours. Minutes and seconds must be below 60.", "请输入1秒到24小时的时长，分和秒均须小于60。"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Text(localized("When time is up", "到时执行"), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth().horizontalScrollBoundary().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                FilterChip(selected = action == SleepTimerAction.Pause, onClick = { action = SleepTimerAction.Pause }, label = { Text(localized("Pause", "暂停")) })
                FilterChip(selected = action == SleepTimerAction.StopAndClose, onClick = { action = SleepTimerAction.StopAndClose }, label = { Text(localized("Stop & close", "停止并关闭")) })
            }
        }
        ToggleRow(
            title = localized("Finish the track after time is up", "到时播完当前曲目"),
            description = localized("Wait for the song playing at the deadline, then perform the selected action.", "到点后等待当时的歌曲播完，再执行所选操作。"),
            checked = finishCurrentTrack,
            onChecked = { finishCurrentTrack = it },
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm), verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
            Button(
                onClick = { duration?.let { actions.startSleepTimer(it, action, finishCurrentTrack) } },
                enabled = duration != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (timer.active) localized("Update timer", "更新计时") else localized("Start timer", "开始计时")) }
            OutlinedButton(onClick = { actions.startSleepTimer(0, action, true) }, modifier = Modifier.fillMaxWidth()) {
                Text(localized("Only finish the current track", "只等当前曲目结束"))
            }
            Text(
                localized("Starting or updating restarts the countdown from now. Stop & close ends playback and closes the player.", "开始或更新会从此刻重新计时。“停止并关闭”会结束播放并退出播放器。"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OptionsDisclosure(expanded: Boolean, onClick: () -> Unit, collapsedLabel: String, expandedLabel: String) {
    val expandedDescription = if (expanded) localized("Expanded", "已展开") else localized("Collapsed", "已收起")
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { stateDescription = expandedDescription }) {
        Text(if (expanded) expandedLabel else collapsedLabel, Modifier.weight(1f), textAlign = TextAlign.Start)
        Icon(AeIcons.Down, contentDescription = null, modifier = Modifier.padding(start = AeSpacing.xs).size(18.dp).rotate(if (expanded) 180f else 0f))
    }
}

@Composable
private fun DurationField(value: String, onValueChange: (String) -> Unit, label: String, description: String, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.filter { char -> char in '0'..'9' }.take(2)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier.semantics { contentDescription = description },
    )
}

@Composable
private fun sleepActionLabel(action: SleepTimerAction, finishTrack: Boolean): String = when {
    action == SleepTimerAction.StopAndClose && finishTrack -> localized("Finish track, then stop & close", "播完本曲后停止并关闭")
    action == SleepTimerAction.StopAndClose -> localized("Stop & close at the deadline", "到时停止并关闭")
    finishTrack -> localized("Finish track, then pause", "播完本曲后暂停")
    else -> localized("Pause at the deadline", "到时暂停")
}

internal fun sleepDurationFromInput(hours: String, minutes: String, seconds: String): Int? {
    val h = hours.ifBlank { "0" }.toIntOrNull() ?: return null
    val m = minutes.ifBlank { "0" }.toIntOrNull() ?: return null
    val s = seconds.ifBlank { "0" }.toIntOrNull() ?: return null
    if (h !in 0..24 || m !in 0..59 || s !in 0..59) return null
    return (h * 3600 + m * 60 + s).takeIf { it in 1..MAX_SLEEP_TIMER_SECONDS }
}

internal fun adjustSleepDuration(seconds: Int, adjustment: Int): Int =
    (seconds.toLong() + adjustment).coerceIn(1, MAX_SLEEP_TIMER_SECONDS.toLong()).toInt()

fun formatSleepDuration(seconds: Int): String {
    val value = seconds.coerceAtLeast(0)
    return if (value >= 3600) "%d:%02d:%02d".format(value / 3600, value / 60 % 60, value % 60)
    else "%d:%02d".format(value / 60, value % 60)
}

private fun formatNightGain(gain: Float): String = when {
    gain < 0.01f -> "%.3f%%".format(gain * 100)
    gain < 0.1f -> "%.2f%%".format(gain * 100)
    else -> "%.1f%%".format(gain * 100)
}
