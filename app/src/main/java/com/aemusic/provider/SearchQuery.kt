package com.aemusic.provider

import com.aemusic.core.model.Track
import java.text.Normalizer
import java.util.Locale

/** Normalizes keyboard formatting without deleting meaningful title or version words. */
fun normalizeSearchQuery(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .replace('\u2018', '\'').replace('\u2019', '\'')
    .replace('\u201c', '"').replace('\u201d', '"')
    .replace(Regex("[\\u200B\\uFEFF\\u2060]"), "")
    .replace(Regex("[\\p{Z}\\s\\p{Cc}]+"), " ")
    .trim()

internal fun searchText(value: String): String = normalizeSearchQuery(value).lowercase(Locale.ROOT)
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

fun suggestedSearchQueries(value: String): List<String> {
    val original = normalizeSearchQuery(value)
    if (original.isBlank()) return emptyList()
    val parts = original.split(Regex("\\s+[-–—|]\\s+")).map(String::trim).filter(String::isNotBlank)
    val wordsOnly = original.replace(Regex("[\\[\\]【】()（）,，:：\\-–—|]+"), " ")
        .let(::normalizeSearchQuery)
    return buildList {
        if (wordsOnly != original) add(wordsOnly)
        if (parts.size == 2) {
            add(parts[1] + " " + parts[0])
            add(parts[1])
            add(parts[0])
        } else {
            val withoutVersion = original.replace(Regex("[\\[(【（].*?[\\])】）]"), " ").let(::normalizeSearchQuery)
            if (withoutVersion.isNotBlank() && withoutVersion != original) add(withoutVersion)
        }
    }.distinct().filter { it.isNotBlank() && it != original }.take(3)
}

internal fun searchRelevance(track: Track, query: String): Int {
    val term = searchText(query)
    if (term.isBlank()) return 0
    val rawTitle = searchText(track.title)
    val identity = recognizeTrackIdentity(track.title, track.artists.firstOrNull()?.name.orEmpty())
    val cleanedTitle = searchText(identity.title)
    val artists = track.artists.map { searchText(it.name) } + listOfNotNull(identity.artist.takeIf(String::isNotBlank)?.let(::searchText))
    val album = searchText(track.album?.title.orEmpty())
    val combined = (listOf(rawTitle, cleanedTitle) + artists + album).filter(String::isNotBlank).distinct().joinToString(" ")
    val tokens = term.split(' ').filter(String::isNotBlank)
    val base = when {
        rawTitle == term || (cleanedTitle.isNotBlank() && cleanedTitle == term) -> 100
        rawTitle.startsWith(term) || (cleanedTitle.isNotBlank() && cleanedTitle.startsWith(term)) -> 85
        rawTitle.contains(term) || (cleanedTitle.isNotBlank() && cleanedTitle.contains(term)) -> 75
        artists.any { it == term } -> 65
        artists.any { it.contains(term) } -> 55
        tokens.all(combined::contains) -> 50
        album.contains(term) -> 40
        else -> 0
    }
    if (base == 0) return 0
    val lowerTitle = track.title.lowercase()
    val lowerTerm = query.lowercase()
    val hasUnintendedNoise = SEARCH_NOISE_MARKERS.any { marker -> lowerTitle.contains(marker) && !lowerTerm.contains(marker) }
    var adjusted = if (hasUnintendedNoise) base - 25 else base
    val durationMs = track.duration.milliseconds
    if (durationMs in 1L..34_999L) {
        adjusted -= 20
    } else if (durationMs > 1_200_000L && LONG_MIX_MARKERS.none { lowerTerm.contains(it) }) {
        adjusted -= 15
    } else if (durationMs in 60_000L..540_000L) {
        adjusted += 5
    }
    if (!hasUnintendedNoise && track.sourceId.value == "bilibili" &&
        BILIBILI_STUDIO_MARKERS.any { lowerTitle.contains(it) }
    ) {
        adjusted += 6
    }
    return adjusted.coerceAtLeast(1)
}

private val SEARCH_NOISE_MARKERS = listOf(
    "dj", "翻唱", "伴奏", "教学", "合集", "串烧", "karaoke", "instrumental", "sped up", "slowed", "伴唱",
    "铃声", "吉他谱", "钢琴谱", "reaction", "片段", "试听", "鬼畜", "解说", "剪辑", "bgm",
)

private val LONG_MIX_MARKERS = listOf("合集", "串烧", "mix", "live", "1小时", "loop")
private val BILIBILI_STUDIO_MARKERS = listOf("hi-res", "无损", "flac", "官方音频", "官方mv", "纯享", "高音质")

