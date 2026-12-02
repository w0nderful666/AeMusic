package com.aemusic.feature.player

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aemusic.core.model.Track
import com.aemusic.design.component.horizontalScrollBoundary
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeCanvasPalette
import com.aemusic.design.theme.AeMotion
import com.aemusic.design.theme.AeSpacing
import com.aemusic.design.theme.ArtworkBackdropStyle
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.contrastRatio
import com.aemusic.feature.settings.SliderRow
import com.aemusic.feature.settings.ToggleRow
import com.aemusic.feature.settings.localized
import com.aemusic.provider.lyrics.LyricsCandidate
import com.aemusic.provider.lyrics.LyricsRepository
import com.aemusic.provider.lyrics.LyricsSource
import com.aemusic.provider.lyrics.activeLyricIndex
import com.aemusic.provider.lyrics.lyricSeekPosition
import com.aemusic.provider.lyrics.parseTimedLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

internal class LyricsSession(track: Track, repository: LyricsRepository) {
    var query by mutableStateOf(track.title)
    var source by mutableStateOf(repository.preferredSource)
    var results by mutableStateOf(emptyList<LyricsCandidate>())
    var selected by mutableStateOf<LyricsCandidate?>(null)
    var failedSources by mutableStateOf(emptyList<LyricsSource>())
    var failed by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var optionsOpen by mutableStateOf(false)
    var timingOpen by mutableStateOf(false)
    var offset by mutableLongStateOf(repository.offsetMs(track))
    var request by mutableIntStateOf(0)
    var initialized = false
    var loadedRequest = -1
    var loadedRevision = -1L
}

@Composable
internal fun rememberLyricsSession(track: Track, repository: LyricsRepository, enabled: Boolean, revision: Long = 0L): LyricsSession {
    val session = remember(track.sourceId, track.id, repository) { LyricsSession(track, repository) }
    LaunchedEffect(session, enabled, session.request, revision) {
        if (!enabled) return@LaunchedEffect
        val explicitSearch = session.request != session.loadedRequest && session.request > 0
        val needsNewSource = session.loadedRevision != revision && session.selected == null
        if (session.initialized && !explicitSearch && !needsNewSource) return@LaunchedEffect
        session.loading = true
        session.failed = false
        session.failedSources = emptyList()
        try {
            if (!session.initialized) session.selected = repository.saved(track)
            if (explicitSearch || session.selected == null) {
                val preloaded = if (!explicitSearch) repository.peekCachedSearch(track, "", session.source) else null
                val response = preloaded ?: repository.searchDetailed(track, if (explicitSearch) session.query else "", session.source)
                session.results = response.candidates
                session.failedSources = response.failedSources
                if (!explicitSearch) {
                    response.candidates.firstOrNull { it.matchScore >= 85 }?.let {
                        session.selected = it
                        repository.select(track, it)
                    }
                }
            }
            session.initialized = true
            session.loadedRequest = session.request
            session.loadedRevision = revision
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            session.failed = true
        } finally {
            session.loading = false
        }
    }
    return session
}

@Composable
internal fun LyricsSearchPane(track: Track, positionMs: () -> Long, onSeek: (Long) -> Unit, repository: LyricsRepository) {
    key(track.sourceId, track.id) {
        val session = rememberLyricsSession(track, repository, true)
        val preferences = rememberLyricsAppearance()
        val colors = MaterialTheme.colorScheme
        LyricsPanel(track, positionMs, onSeek, repository, session, preferences.first, preferences.second,
            Modifier.fillMaxWidth().heightIn(min = 280.dp, max = 680.dp),
            palette = AeCanvasPalette(listOf(colors.surfaceContainerLow), colors.onSurface, colors.onSurfaceVariant),
        )
    }
}

@Composable
internal fun rememberLyricsAppearance(): Pair<LyricsAppearance, (LyricsAppearance) -> Unit> {
    val context = LocalContext.current
    val preferences = remember(context) { LyricsAppearancePreferences(context) }
    var appearance by remember { mutableStateOf(preferences.value) }
    return appearance to { value: LyricsAppearance -> appearance = value.normalized(); preferences.value = appearance }
}

@Composable
internal fun LyricsPanel(
    track: Track,
    positionMs: () -> Long,
    onSeek: (Long) -> Unit,
    repository: LyricsRepository,
    session: LyricsSession,
    appearance: LyricsAppearance,
    onAppearance: (LyricsAppearance) -> Unit,
    modifier: Modifier = Modifier,
    controlsVisible: Boolean = true,
    onInteraction: () -> Unit = {},
    onBackToCover: (() -> Unit)? = null,
    onLandscape: (() -> Unit)? = null,
    onOptionsChanged: (Boolean) -> Unit = {},
    palette: AeCanvasPalette = LocalAeCanvasPalette.current,
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var following by remember(track.sourceId, track.id) { mutableStateOf(true) }
    val lines = remember(session.selected?.text) { parseTimedLyrics(session.selected?.text.orEmpty()) }
    val plain = remember(session.selected?.text, lines) {
        if (lines.isEmpty()) session.selected?.text.orEmpty().lineSequence().filter(String::isNotBlank).take(2_000).toList()
        else emptyList()
    }
    val active by remember(lines, session, positionMs) {
        derivedStateOf { activeLyricIndex(lines, positionMs(), session.offset) }
    }
    val viewportHeight by remember { derivedStateOf { list.layoutInfo.viewportSize.height } }
    val anchor = viewportHeight / 3
    val bottomPadding = with(LocalDensity.current) { (viewportHeight - anchor).coerceAtLeast(0).toDp() }
    val context = LocalContext.current
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var exploring by remember { mutableStateOf(accessibility?.isTouchExplorationEnabled == true) }
    DisposableEffect(accessibility) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { exploring = it }
        accessibility?.addTouchExplorationStateChangeListener(listener)
        onDispose { accessibility?.removeTouchExplorationStateChangeListener(listener) }
    }
    LaunchedEffect(dragging) { if (dragging) { following = false; onInteraction() } }
    LaunchedEffect(active, following, dragging, exploring, anchor, session.optionsOpen) {
        if (following && !dragging && !exploring && active >= 0 && viewportHeight > 0 && !session.optionsOpen) {
            list.animateScrollToItem(active)
        }
    }
    LaunchedEffect(session.selected) { following = true }
    LaunchedEffect(session.optionsOpen) { onOptionsChanged(session.optionsOpen) }

    val colors = MaterialTheme.colorScheme
    val backdropStops = when (palette.style) {
        ArtworkBackdropStyle.SOLID -> palette.backgroundStops.take(1)
        else -> palette.backgroundStops
    }.filter { it.alpha > 0f }.ifEmpty { listOf(colors.background) }
    val background = backdropStops.first()
    val automatic = palette.content.takeUnless { it == Color.Unspecified } ?: colors.onBackground
    val custom = lyricsCustomColor(appearance.colorMode)
    val foreground = remember(custom, automatic, backdropStops) {
        custom?.let { readableLyricsColor(it, automatic, backdropStops) } ?: automatic
    }
    val secondary = remember(foreground, backdropStops) {
        readableLyricsColor(lerp(foreground, background, 0.40f), foreground, backdropStops)
    }
    val textButtonColors = ButtonDefaults.textButtonColors(contentColor = automatic)
    val density = LocalDensity.current
    val lyricStyle = MaterialTheme.typography.bodyLarge.copy(
        shadow = if (appearance.shadow) Shadow(
            color = foreground.copy(alpha = if (background.luminance() < 0.35f) 0.50f else 0.34f),
            offset = Offset(0f, with(density) { 2.5.dp.toPx() }),
            blurRadius = with(density) { 3.dp.toPx() },
        ) else null,
    )
    CompositionLocalProvider(LocalContentColor provides automatic) {
        Column(modifier.padding(horizontal = AeSpacing.md, vertical = AeSpacing.xs)) {
            if (controlsVisible || session.optionsOpen) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    if (onBackToCover != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onInteraction(); onBackToCover() }) {
                                Icon(AeIcons.Back, localized("Back to cover", "返回封面"))
                            }
                            Text(track.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Text(localized("Lyrics", "歌词"), style = MaterialTheme.typography.titleMedium)
                    }
                    if (onLandscape != null) TextButton(colors = textButtonColors, onClick = { onInteraction(); onLandscape() }) {
                        Text(localized("Landscape", "横屏"))
                    }
                    TextButton(colors = textButtonColors, onClick = { onInteraction(); session.optionsOpen = !session.optionsOpen }) {
                        Text(if (session.optionsOpen) localized("Done", "完成") else localized("Source & style", "歌词源与样式"))
                    }
                }
            }
            if (session.optionsOpen) {
                LyricsOptions(
                    track, repository, session, appearance, onAppearance, lyricStyle, foreground, background,
                    custom != null && custom != foreground, Modifier.weight(1f).fillMaxWidth(), onInteraction,
                )
            } else {
                if ((!following || exploring) && lines.isNotEmpty() && controlsVisible) {
                    TextButton(colors = textButtonColors, onClick = {
                        onInteraction()
                        following = true
                        if (active >= 0) scope.launch { list.scrollToItem(active) }
                    }) { Text(localized("Follow current line", "回到当前歌词")) }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f), state = list,
                    contentPadding = PaddingValues(top = with(LocalDensity.current) { anchor.toDp() }, bottom = bottomPadding.coerceAtLeast(48.dp)),
                    verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
                ) {
                    if (session.loading && session.selected == null) item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            CircularProgressIndicator(Modifier.size(24.dp), color = automatic)
                            Text(localized("Finding lyrics…", "正在查找歌词…"), Modifier.padding(12.dp))
                        }
                    }
                    if (!session.loading && session.selected == null) item {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(localized("Choose lyrics for this song", "为这首歌选择歌词"), textAlign = TextAlign.Center)
                            TextButton(colors = textButtonColors, onClick = { onInteraction(); session.optionsOpen = true }) {
                                Text(localized("Search or change source", "搜索或切换歌词源"))
                            }
                        }
                    }
                    if (lines.isNotEmpty()) {
                        itemsIndexed(lines, key = { index, line -> "${line.timeMs}:$index" }) { index, line ->
                            val current = index == active
                            val ink by animateColorAsState(
                                if (current) foreground else secondary, tween(AeMotion.FastMillis), label = "lyric-line",
                            )
                            LyricLine(
                                line.text.ifBlank { "…" },
                                Modifier.fillMaxWidth().semantics { selected = current }.clickable {
                                    onInteraction()
                                    following = true
                                    onSeek(lyricSeekPosition(line.timeMs, session.offset, track.duration.milliseconds))
                                }.heightIn(min = 48.dp).padding(vertical = AeSpacing.xs),
                                appearance, ink, lyricStyle,
                            )
                        }
                    } else items(plain) {
                        LyricLine(it, Modifier.fillMaxWidth(), appearance, foreground, lyricStyle)
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricLine(
    text: String,
    modifier: Modifier,
    appearance: LyricsAppearance,
    color: Color,
    style: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = appearance.fontSizeSp.sp,
        lineHeight = (appearance.fontSizeSp * 1.5f).sp,
        fontWeight = FontWeight(appearance.weight),
        textAlign = if (appearance.centered) TextAlign.Center else TextAlign.Start,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = style,
    )
}

@Composable
private fun LyricsOptions(
    track: Track,
    repository: LyricsRepository,
    session: LyricsSession,
    appearance: LyricsAppearance,
    onAppearance: (LyricsAppearance) -> Unit,
    lyricStyle: TextStyle,
    foreground: Color,
    background: Color,
    colorAdjusted: Boolean,
    modifier: Modifier,
    onInteraction: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var selectJob by remember { mutableStateOf<Job?>(null) }
    LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
        stickyHeader(key = "style-preview") {
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 72.dp),
                shape = MaterialTheme.shapes.medium,
                color = background,
                contentColor = foreground,
            ) {
                LyricLine(
                    localized("The night settles in", "夜色慢慢落下"),
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    appearance, foreground, lyricStyle, maxLines = 1,
                )
            }
        }
        item {
            Text(localized("Appearance", "歌词样式"), style = MaterialTheme.typography.titleMedium)
            SliderRow(
                title = localized("Font size", "字号"),
                value = appearance.fontSizeSp,
                enabled = true,
                valueLabel = "${appearance.fontSizeSp.roundToInt()} sp",
                valueRange = 16f..44f,
                steps = 13,
                onValueChange = { onInteraction(); onAppearance(appearance.copy(fontSizeSp = it)) },
            )
            SliderRow(
                title = localized("Weight", "字重"),
                value = appearance.weight.toFloat(),
                enabled = true,
                valueLabel = appearance.weight.toString(),
                valueRange = 400f..800f,
                steps = 3,
                onValueChange = { onInteraction(); onAppearance(appearance.copy(weight = it.roundToInt())) },
            )
            ToggleRow(
                title = localized("Centered", "文字居中"),
                description = "",
                checked = appearance.centered,
                onChecked = { onInteraction(); onAppearance(appearance.copy(centered = it)) },
            )
            ToggleRow(
                title = localized("Text shadow", "文字阴影"),
                description = "",
                checked = appearance.shadow,
                onChecked = { onInteraction(); onAppearance(appearance.copy(shadow = it)) },
            )
            Row(Modifier.horizontalScrollBoundary().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Auto", "White", "Ivory", "Mint", "Pink", "Dark").forEach { name ->
                    FilterChip(appearance.colorMode == name, onClick = { onInteraction(); onAppearance(appearance.copy(colorMode = name)) },
                        label = { Text(lyricsColorLabel(name)) })
                }
            }
            if (colorAdjusted) {
                Text(
                    localized("The text tone is adjusted for readability on this background.", "当前背景下会调整文字明暗，保持歌词清晰。"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        stickyHeader(key = "timing") {
            Surface(color = background, contentColor = LocalContentColor.current) {
                Text(localized("Timing %+.1f s".format(Locale.ROOT, session.offset / 1000.0), "歌词校时 %+.1f 秒".format(Locale.ROOT, session.offset / 1000.0)),
                    modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
            }
        }
        item {
            Row(Modifier.horizontalScrollBoundary().horizontalScroll(rememberScrollState())) {
                listOf(-1000L, -100L, 100L, 1000L).forEach { step ->
                    TextButton(onClick = {
                        onInteraction()
                        session.offset = (session.offset + step).coerceIn(-60_000L, 60_000L)
                        repository.setOffsetMs(track, session.offset)
                    }) { Text("%+.1fs".format(Locale.ROOT, step / 1000.0)) }
                }
                TextButton(onClick = { onInteraction(); session.offset = 0; repository.setOffsetMs(track, 0) }) { Text(localized("Reset", "重置")) }
            }
            Text(localized("Negative advances lyrics; positive delays them.", "负值让歌词提前，正值让歌词延后。"), style = MaterialTheme.typography.bodySmall)
        }
        item {
            Text(localized("Lyrics source", "歌词来源"), style = MaterialTheme.typography.titleMedium)
            session.selected?.let {
                Text(listOf(it.title, it.artist, lyricsSourceLabel(it.source)).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.horizontalScrollBoundary().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LyricsSource.entries.forEach { option ->
                    FilterChip(session.source == option, onClick = { onInteraction(); session.source = option; repository.preferredSource = option },
                        label = { Text(lyricsSourceLabel(option)) })
                }
            }
            Text(localized("Choose a source, then search to update the results. Your saved lyrics stay selected.", "选择来源后点搜索更新结果，当前已保存的歌词会继续显示。"),
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(session.query, { session.query = it; onInteraction() }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(localized("Song title and artist", "歌名与艺人")) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (session.query.isNotBlank()) { onInteraction(); focus.clearFocus(); session.request++ }
                }))
            Button(enabled = session.query.isNotBlank() && !session.loading, onClick = {
                onInteraction(); focus.clearFocus(); session.request++
            }) { Text(if (session.loading) localized("Searching…", "正在搜索…") else localized("Search lyrics", "搜索歌词")) }
        }
        if (session.failed || session.failedSources.isNotEmpty()) item {
            Text(localized("Some sources are unavailable. Retry or choose another source.", "部分歌词源暂不可用，可重试或切换来源。"),
                color = MaterialTheme.colorScheme.error)
            Text(session.failedSources.joinToString { it.name }, style = MaterialTheme.typography.bodySmall)
        }
        if (!session.loading && session.results.isEmpty()) item {
            Text(localized("Try the song title, or add the artist. Saved lyrics stay available.", "可尝试歌曲名，或加上艺人名；已选歌词会继续保留。"),
                style = MaterialTheme.typography.bodySmall)
        }
        items(session.results, key = { "${it.source}:${it.id}" }) { candidate ->
            Column(Modifier.fillMaxWidth().clickable {
                onInteraction()
                selectJob?.cancel()
                selectJob = scope.launch {
                    session.loading = true
                    try {
                        repository.select(track, candidate)
                        session.selected = candidate
                        session.optionsOpen = false
                        session.failed = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        session.failed = true
                    } finally {
                        session.loading = false
                    }
                }
            }.heightIn(min = 48.dp).padding(vertical = 12.dp)) {
                Text(candidate.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(candidate.artist, candidate.album.orEmpty(), lyricsSourceLabel(candidate.source)).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
                Text(localized("Match ${candidate.matchScore}%", "匹配度 ${candidate.matchScore}%"), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun readableLyricsColor(requested: Color, fallback: Color, backgrounds: List<Color>): Color {
    var ink = requested
    repeat(18) {
        if (backgrounds.all { contrastRatio(ink, it) >= 4.5f }) return ink
        ink = lerp(ink, fallback, 0.16f)
    }
    return fallback
}

private fun lyricsCustomColor(mode: String): Color? = when (mode) {
    "White" -> Color.White
    "Ivory" -> Color(0xFFFFE7BD)
    "Mint" -> Color(0xFFC1EED4)
    "Pink" -> Color(0xFFFFC4DD)
    "Dark" -> Color(0xFF202024)
    else -> null
}

@Composable
private fun lyricsColorLabel(mode: String): String = when (mode) {
    "White" -> localized("White", "纯白")
    "Ivory" -> localized("Ivory", "暖白")
    "Mint" -> localized("Mint", "薄荷")
    "Pink" -> localized("Pink", "浅粉")
    "Dark" -> localized("Dark", "深色")
    else -> localized("Auto contrast", "自动对比")
}

@Composable
private fun lyricsSourceLabel(source: LyricsSource): String = when (source) {
    LyricsSource.Auto -> localized("All sources", "全部来源")
    LyricsSource.Netease -> localized("NetEase", "网易云")
    LyricsSource.Qq -> localized("QQ Music", "QQ 音乐")
    LyricsSource.Migu -> localized("Migu", "咪咕")
    LyricsSource.BilibiliCc -> localized("Bilibili CC", "B站 CC")
    LyricsSource.Lrclib -> "LRCLIB"
    LyricsSource.Kugou -> localized("Kugou", "酷狗")
    LyricsSource.Kuwo -> localized("Kuwo", "酷我")
    LyricsSource.Embedded -> localized("Embedded", "文件内嵌")
    LyricsSource.Custom -> localized("Custom sources", "自定义来源")
}
