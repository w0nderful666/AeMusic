package com.aemusic.feature.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.data.CoverArtRepository
import com.aemusic.core.data.CoverCandidate
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeTrackRow
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.rememberLocalArtworkPainter
import com.aemusic.feature.settings.localized
import com.aemusic.provider.NonOriginalReason
import com.aemusic.provider.SourceCandidate
import com.aemusic.provider.SourceSelectionEngine
import com.aemusic.provider.StreamQuality
import kotlinx.coroutines.CancellationException

@Composable
private fun nonOriginalReasonLabel(reason: NonOriginalReason): String = when (reason) {
    NonOriginalReason.Cover -> localized("Cover", "翻唱")
    NonOriginalReason.Live -> localized("Live", "现场 Live")
    NonOriginalReason.Remix -> localized("Remix", "混音 Remix")
    NonOriginalReason.Instrumental -> localized("Instrumental", "伴奏/纯音乐")
    NonOriginalReason.SpeedMod -> localized("Sped/Slowed", "变速版")
    NonOriginalReason.ArtistMismatch -> localized("Artist mismatch", "艺人不一致")
    NonOriginalReason.DurationMismatch -> localized("Duration differs", "时长偏差较大")
}

@Composable
private fun formatNonOriginalReasons(reasons: Set<NonOriginalReason>): String {
    val labels = reasons.map { nonOriginalReasonLabel(it) }
    return labels.joinToString(" / ")
}

@Composable
internal fun SourceSelectionPane(
    track: Track,
    originalSource: String,
    activeSource: String,
    engine: SourceSelectionEngine,
    quality: StreamQuality = StreamQuality.High,
    onSelect: (SourceCandidate) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(SourceSelectionEngine.defaultQuery(track)) }
    val initialCached = remember(track, quality) {
        engine.peekCachedCandidates(track, SourceSelectionEngine.defaultQuery(track), quality)
    }
    var submitted by rememberSaveable {
        mutableStateOf(if (initialCached.isNullOrEmpty()) SourceSelectionEngine.defaultQuery(track) else null)
    }
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    var candidates by remember(submitted, attempt, quality) {
        mutableStateOf(if (submitted == null) initialCached else engine.peekCachedCandidates(track, submitted.orEmpty(), quality))
    }
    var probing by remember(submitted, attempt, quality) { mutableStateOf(false) }
    var failed by remember(submitted, attempt, quality) { mutableStateOf(false) }
    var pendingConfirmCandidate by remember(track) { mutableStateOf<SourceCandidate?>(null) }
    val focus = LocalFocusManager.current

    LaunchedEffect(submitted, attempt, quality) {
        val term = submitted ?: return@LaunchedEffect
        probing = true
        failed = false
        try {
            engine.candidatesFlow(track, term, quality).collect { list ->
                candidates = list
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            probing = false
        }
    }

    val search: () -> Unit = {
        if (query.isNotBlank()) {
            focus.clearFocus()
            submitted = query.trim()
            attempt++
        }
    }
    val showingPreloaded = submitted == null && !initialCached.isNullOrEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
        verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
    ) {
        item {
            SheetTitle(localized("Playback source", "播放音源"))
            Text(
                localized("Current", "当前") + " · " + sourceLabel(activeSource),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (originalSource != activeSource) {
                Text(localized("Original", "原始来源") + " · " + sourceLabel(originalSource), style = MaterialTheme.typography.bodySmall)
            }
            if (showingPreloaded) {
                Text(
                    localized("Preloaded playable sources ready", "已静默预加载可用音源，可直接选用"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        item {
            SearchField(query, { query = it }, localized("Title and artist", "曲名与艺人"), search)
        }
        item {
            val searching = probing && !failed
            if (searching) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                ) {
                    OutlinedButton(onClick = { probing = false; submitted = null }) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            localized("Cancel check", "取消验证"),
                            Modifier.padding(start = 8.dp),
                        )
                    }
                    if (!candidates.isNullOrEmpty()) {
                        Text(
                            localized("Probing more sources…", "正在并发探测更多音源，已就绪音源可直接切换…"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Button(onClick = search, enabled = query.isNotBlank()) {
                    Text(
                        when {
                            failed -> localized("Retry search", "重试搜索")
                            showingPreloaded -> localized("Search again", "重新查找")
                            else -> localized("Find playable sources", "查找可用音源")
                        },
                        Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        when {
            failed -> item { Text(localized("Source search failed. Try again.", "查询失败，请重试。"), color = MaterialTheme.colorScheme.error) }
            !probing && candidates?.isEmpty() == true -> item {
                Text(localized("No playable match for “${submitted ?: query}”. Try another title or artist.", "未找到与“${submitted ?: query}”匹配的可用音源，可改用其他曲名或艺人。"))
            }
            else -> items(candidates.orEmpty(), key = { "${it.track.sourceId.value}:${it.track.id.value}" }) { candidate ->
                val song = candidate.track
                val reasonText = if (candidate.isSuspectedNonOriginal) {
                    formatNonOriginalReasons(candidate.nonOriginalReasons)
                } else null
                AeTrackRow(
                    title = song.title,
                    metadata = listOfNotNull(
                        song.artistLabel(localized("Unknown artist", "未知艺人")),
                        sourceLabel(song.sourceId.value),
                        candidate.stream.qualityLabel,
                        "${candidate.matchScore}%",
                        reasonText?.let { localized("⚠ Suspected alt: $it", "⚠ 疑似非原版 · $it") },
                    ).joinToString(" · "),
                    artwork = rememberLocalArtworkPainter(LocalContext.current, song.artwork),
                    trailingContent = if (candidate.isSuspectedNonOriginal) {
                        {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ) {
                                Text(
                                    text = localized("Alt?", "疑似非原版"),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    } else null,
                    onClick = {
                        if (candidate.isSuspectedNonOriginal) {
                            pendingConfirmCandidate = candidate
                        } else {
                            onSelect(candidate)
                        }
                    },
                )
            }
        }
    }

    pendingConfirmCandidate?.let { candidate ->
        val song = candidate.track
        val reasonsText = formatNonOriginalReasons(candidate.nonOriginalReasons)
        val candidateDur = song.duration.milliseconds.takeIf { it > 0L }?.let { formatTime(it) } ?: "--:--"
        AlertDialog(
            onDismissRequest = { pendingConfirmCandidate = null },
            title = { Text(localized("Suspected non-original source", "疑似非原版音源 · 确认切换？")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                    Text(
                        text = "${song.title} · ${song.artistLabel(localized("Unknown artist", "未知艺人"))}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = localized(
                            "Source: ${sourceLabel(song.sourceId.value)} · Duration: $candidateDur",
                            "来源：${sourceLabel(song.sourceId.value)} · 时长：$candidateDur",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = localized("Detected difference: $reasonsText", "检测提示：$reasonsText"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = candidate
                    pendingConfirmCandidate = null
                    onSelect(chosen)
                }) {
                    Text(localized("Switch anyway", "仍然切换"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmCandidate = null }) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }
}

@Composable
internal fun CoverPickerPane(
    track: Track,
    repository: CoverArtRepository,
    currentOverrideUrl: String?,
    onSelectCover: (String) -> Unit,
    onResetCover: () -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf(CoverArtRepository.defaultCoverQuery(track)) }
    var submitted by rememberSaveable { mutableStateOf(CoverArtRepository.defaultCoverQuery(track)) }
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(true) }
    var results by remember { mutableStateOf<List<CoverCandidate>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(submitted, attempt) {
        if (submitted.isBlank()) {
            searching = false
            results = emptyList()
            return@LaunchedEffect
        }
        searching = true
        failed = false
        try {
            results = repository.searchCovers(track, submitted)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            searching = false
        }
    }

    val search: () -> Unit = {
        val clean = query.trim()
        if (clean.isNotBlank()) {
            focus.clearFocus()
            submitted = clean
            attempt++
        }
    }

    val rows = remember(results) { results.chunked(2) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 580.dp),
        verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SheetTitle(localized("Choose cover art", "选择歌曲封面"), Modifier.weight(1f))
                if (currentOverrideUrl != null) {
                    TextButton(onClick = onResetCover) {
                        Text(localized("Reset", "恢复默认"))
                    }
                }
            }
            Text(
                localized(
                    "Search Apple/iTunes, NetEase, Kuwo & Bilibili covers. Selecting one updates the player and dynamic colors.",
                    "支持搜索 Apple/iTunes、网易云、酷我与 B 站封面，选中后将立即同步播放器与动态主题色。",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item {
            SearchField(query, { query = it }, localized("Song title or artist", "歌名或艺人"), search)
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                if (searching) {
                    OutlinedButton(
                        onClick = {
                            submitted = ""
                            searching = false
                        },
                        shape = CircleShape,
                    ) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(localized("Cancel search", "取消搜索"), Modifier.padding(start = 8.dp))
                    }
                } else {
                    Button(
                        onClick = search,
                        enabled = query.isNotBlank(),
                        shape = CircleShape,
                    ) {
                        Text(if (failed) localized("Retry", "重试") else localized("Search covers", "搜索封面"))
                    }
                }
            }
        }

        when {
            failed && results.isEmpty() -> item {
                Text(
                    localized("Cover search failed. Check network and retry.", "封面搜索失败，请检查网络后重试。"),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            !searching && results.isEmpty() && submitted.isNotBlank() -> item {
                Text(
                    localized("No matching covers for “$submitted”. Try another keyword.", "未找到与“$submitted”相关的封面，可调整关键词重试。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> items(rows, key = { pair -> pair.joinToString("|") { it.id } }) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                ) {
                    pair.forEach { candidate ->
                        val selected = currentOverrideUrl == candidate.url
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onSelectCover(candidate.url) },
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = if (selected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else null,
                        ) {
                            Column(
                                modifier = Modifier.padding(AeSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(Modifier.fillMaxWidth()) {
                                    AeArtwork(
                                        painter = rememberLocalArtworkPainter(context, ArtworkRef.Reference(candidate.url), targetPx = 480),
                                        contentDescription = candidate.title,
                                        fallbackKey = candidate.title,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                    )
                                    if (selected) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(AeIcons.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = candidate.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(
                                        candidate.sourceName,
                                        candidate.resolutionLabel,
                                        candidate.artist.takeIf(String::isNotBlank),
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, label: String, search: () -> Unit) {
    OutlinedTextField(
        query, onChange, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
    )
}

@Composable
private fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
}
