package com.aemusic.feature.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.TrackTrimSpec
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.data.normalizeTrackTrim
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeModalBottomSheet
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.settings.localized
import java.util.Locale

private const val TRIM_MIN_SPAN_MS = 3_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackTrimSheet(
    track: Track,
    initialTrim: TrackTrimSpec?,
    durationMs: Long,
    isCurrentTrack: Boolean,
    currentPositionMs: Long,
    onSeekCurrent: ((Long) -> Unit)? = null,
    onSave: (startMs: Long, endMs: Long?) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    AeModalBottomSheet(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AeSpacing.lg, vertical = AeSpacing.sm)
                .navigationBarsPadding(),
        ) {
            TrackTrimPane(
                track = track,
                initialTrim = initialTrim,
                durationMs = durationMs,
                isCurrentTrack = isCurrentTrack,
                currentPositionMs = currentPositionMs,
                onSeekCurrent = onSeekCurrent,
                onSave = onSave,
                onClear = onClear,
                onCancel = onDismiss,
            )
        }
    }
}

@Composable
internal fun TrackTrimPane(
    track: Track,
    initialTrim: TrackTrimSpec?,
    durationMs: Long,
    isCurrentTrack: Boolean,
    currentPositionMs: Long,
    onSeekCurrent: ((Long) -> Unit)? = null,
    onSave: (startMs: Long, endMs: Long?) -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
) {
    val orgState = LocalTrackOrganization.current
    val effectiveDuration = durationMs.takeIf { it > 0L } ?: track.duration.milliseconds.takeIf { it > 0L } ?: 0L
    var startMs by remember(track.id, track.sourceId, initialTrim) {
        mutableLongStateOf(initialTrim?.startMs?.coerceAtLeast(0L) ?: 0L)
    }
    var endMs by remember(track.id, track.sourceId, initialTrim) {
        mutableStateOf(initialTrim?.endMs?.takeIf { it > TRIM_MIN_SPAN_MS })
    }

    val maxStart = if (effectiveDuration > TRIM_MIN_SPAN_MS) {
        minOf(
            effectiveDuration - TRIM_MIN_SPAN_MS,
            (endMs ?: effectiveDuration) - TRIM_MIN_SPAN_MS,
        ).coerceAtLeast(0L)
    } else {
        endMs?.let { (it - TRIM_MIN_SPAN_MS).coerceAtLeast(0L) } ?: 600_000L
    }
    startMs = startMs.coerceIn(0L, maxStart)

    val effectiveEndLabel = endMs?.let { formatTrimTime(it) }
        ?: if (effectiveDuration > 0L) formatTrimTime(effectiveDuration) else localized("End", "完整结尾")
    val previewSpan = (endMs ?: effectiveDuration) - startMs
    val normalizedPreview = normalizeTrackTrim(startMs, endMs, effectiveDuration.takeIf { it > 0L })

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = AeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
    ) {
        Text(
            text = localized("Skip intro & outro", "跳过片头片尾"),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = track.effectiveTitle(orgState),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (effectiveDuration > 0L && previewSpan > 0L) {
                    localized(
                        "Effective range: ${formatTrimTime(startMs)} – $effectiveEndLabel · Plays ${formatTrimTime(previewSpan)}",
                        "生效区间：${formatTrimTime(startMs)} – $effectiveEndLabel · 实际播放 ${formatTrimTime(previewSpan)}",
                    )
                } else {
                    localized(
                        "Effective start: ${formatTrimTime(startMs)} · End: $effectiveEndLabel",
                        "生效区间：${formatTrimTime(startMs)} – $effectiveEndLabel",
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AeSpacing.md, vertical = 10.dp),
            )
        }

        // Intro skip controls
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = localized("Intro start", "片头跳过至"),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = formatTrimTime(startMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (effectiveDuration > TRIM_MIN_SPAN_MS && maxStart > 0L) {
                Slider(
                    value = startMs.toFloat(),
                    onValueChange = { startMs = it.toLong().coerceIn(0L, maxStart) },
                    valueRange = 0f..maxStart.toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                listOf(-5_000L to "-5s", -1_000L to "-1s", 1_000L to "+1s", 5_000L to "+5s").forEach { (delta, label) ->
                    OutlinedButton(
                        onClick = { startMs = (startMs + delta).coerceIn(0L, maxStart) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) { Text(label) }
                }
                if (isCurrentTrack) {
                    FilledTonalButton(
                        onClick = { startMs = currentPositionMs.coerceIn(0L, maxStart) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(localized("Use ${formatTrimTime(currentPositionMs)}", "设为当前 ${formatTrimTime(currentPositionMs)}"))
                    }
                    if (onSeekCurrent != null) {
                        OutlinedButton(
                            onClick = { onSeekCurrent(startMs) },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(localized("Preview", "试听开头"))
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

        // Outro trim controls
        val minEnd = startMs + TRIM_MIN_SPAN_MS
        val endCeiling = effectiveDuration.takeIf { it > minEnd } ?: maxOf(minEnd + 60_000L, (endMs ?: 0L) + 60_000L)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = localized("Outro end", "片尾提前结束于"),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (endMs == null) localized("Full end", "完整结尾") else formatTrimTime(endMs!!),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (endMs == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (effectiveDuration > minEnd) {
                Slider(
                    value = (endMs ?: effectiveDuration).toFloat(),
                    onValueChange = { value ->
                        val v = value.toLong()
                        endMs = if (v >= effectiveDuration - 500L) null else v.coerceIn(minEnd, effectiveDuration)
                    },
                    valueRange = minEnd.toFloat()..effectiveDuration.toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                listOf(-5_000L to "-5s", -1_000L to "-1s", 1_000L to "+1s", 5_000L to "+5s").forEach { (delta, label) ->
                    OutlinedButton(
                        onClick = {
                            val base = endMs ?: effectiveDuration.takeIf { it > minEnd } ?: (minEnd + 30_000L)
                            val candidate = base + delta
                            endMs = if (effectiveDuration > 0L && candidate >= effectiveDuration - 500L) {
                                null
                            } else {
                                candidate.coerceIn(minEnd, endCeiling)
                            }
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) { Text(label) }
                }
                if (endMs != null) {
                    OutlinedButton(
                        onClick = { endMs = null },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(localized("Full end", "不截尾"))
                    }
                }
                if (isCurrentTrack) {
                    val canSetEnd = currentPositionMs >= minEnd &&
                        (effectiveDuration <= 0L || currentPositionMs < effectiveDuration - 500L)
                    FilledTonalButton(
                        enabled = canSetEnd,
                        onClick = { endMs = currentPositionMs },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(localized("Use ${formatTrimTime(currentPositionMs)}", "设为当前 ${formatTrimTime(currentPositionMs)}"))
                    }
                    val previewAnchor = endMs?.let { (it - 5_000L).coerceAtLeast(startMs) }
                    if (previewAnchor != null && onSeekCurrent != null) {
                        OutlinedButton(
                            onClick = { onSeekCurrent(previewAnchor) },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(localized("Preview outro", "试听结尾前5s"))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(AeSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (initialTrim?.isActive == true || normalizedPreview != null) {
                TextButton(onClick = {
                    onClear()
                    onCancel()
                }) {
                    Text(localized("Reset full track", "恢复完整播放"), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onCancel, shape = CircleShape) {
                Text(localized("Cancel", "取消"))
            }
            Button(
                onClick = {
                    onSave(startMs, endMs)
                    onCancel()
                },
                shape = CircleShape,
            ) {
                Text(localized("Save", "保存"))
            }
        }
    }
}

internal fun formatTrimSummary(trim: TrackTrimSpec, durationMs: Long = 0L): String {
    val start = formatTrimTime(trim.startMs)
    val end = trim.endMs?.let(::formatTrimTime)
        ?: if (durationMs > 0L) formatTrimTime(durationMs) else "∞"
    return "$start – $end"
}

private fun formatTrimTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    return String.format(Locale.ROOT, "%d:%02d", totalSeconds / 60L, totalSeconds % 60L)
}
