package com.aemusic.provider.lyrics

import android.content.Context
import androidx.core.content.edit
import com.aemusic.core.database.LibraryDataRepository
import com.aemusic.core.database.LyricBindingEntity
import com.aemusic.core.model.Track
import com.aemusic.core.network.AeNetworkClient
import com.aemusic.provider.netease.NeteaseProvider
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.kuwo.KuwoProvider
import com.aemusic.provider.migu.MiguProvider
import com.aemusic.provider.qq.QqMusicProvider
import com.aemusic.provider.SearchProvider
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.obj
import com.aemusic.provider.arr
import com.aemusic.provider.long
import com.aemusic.provider.text
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.recognizeTrackIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

enum class LyricsSource { Auto, Netease, Qq, Migu, BilibiliCc, Lrclib, Kugou, Kuwo, Embedded, Custom }
data class LyricsCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val text: String,
    val source: LyricsSource,
    val album: String? = null,
    val durationMs: Long? = null,
    val matchScore: Int = 0,
)
data class TimedLyricLine(val timeMs: Long, val text: String)
data class LyricsSearchResult(val candidates: List<LyricsCandidate>, val failedSources: List<LyricsSource>)

class LyricsRepository(
    context: Context,
    private val http: AeNetworkClient,
    private val netease: NeteaseProvider,
    private val bilibili: BilibiliProvider,
    private val kuwo: KuwoProvider,
    private val library: LibraryDataRepository,
    private val fileLyrics: suspend (Track) -> String? = { null },
    private val fileNeteaseId: suspend (Track) -> String? = { null },
    private val searchTrack: suspend (Track) -> Track = { it },
    private val extraLyrics: suspend (Track, String) -> LyricsSearchResult = { _, _ -> LyricsSearchResult(emptyList(), emptyList()) },
    private val qq: QqMusicProvider? = null,
    private val migu: MiguProvider? = null,
) {
    private val preferences = context.getSharedPreferences("lyrics_preferences", Context.MODE_PRIVATE)
    private val detailRequests = Semaphore(4)
    private val searchCache = ConcurrentHashMap<String, CachedLyricsSearch>()
    var preferredSource: LyricsSource
        get() = runCatching { LyricsSource.valueOf(preferences.getString("source", LyricsSource.Auto.name).orEmpty()) }.getOrDefault(LyricsSource.Auto)
        set(value) = preferences.edit { putString("source", value.name) }

    fun offsetMs(track: Track): Long = preferences.getLong(offsetKey(track), 0L).coerceIn(-60_000L, 60_000L)

    fun setOffsetMs(track: Track, value: Long) {
        preferences.edit { putLong(offsetKey(track), value.coerceIn(-60_000L, 60_000L)) }
    }

    private fun offsetKey(track: Track): String = "offset:" + Base64.getUrlEncoder().withoutPadding()
        .encodeToString("${track.sourceId.value.length}:${track.sourceId.value}${track.id.value}".toByteArray(Charsets.UTF_8))

    fun exportOffsets(): Map<String, Long> = preferences.all.entries
        .asSequence()
        .filter { (key, value) -> key.startsWith("offset:") && value is Number }
        .mapNotNull { (key, value) ->
            val offset = (value as Number).toLong().coerceIn(-60_000L, 60_000L)
            if (offset == 0L) null else key to offset
        }
        .take(4_000)
        .toMap()

    fun importOffsets(offsets: Map<String, Long>) {
        if (offsets.isEmpty()) return
        preferences.edit {
            offsets.entries.asSequence()
                .filter { (key, _) -> key.startsWith("offset:") && key.length <= 512 }
                .take(4_000)
                .forEach { (key, value) ->
                    val clamped = value.coerceIn(-60_000L, 60_000L)
                    if (clamped == 0L) remove(key) else putLong(key, clamped)
                }
        }
    }

    suspend fun saved(track: Track): LyricsCandidate? {
        library.lyricBinding(track)?.let { row ->
            return LyricsCandidate(row.candidateId, row.matchedTitle, row.matchedArtist, row.lyrics, runCatching { LyricsSource.valueOf(row.provider) }.getOrDefault(LyricsSource.Auto))
        }
        embeddedCandidate(track)?.let { return it }
        if (preferredSource !in setOf(LyricsSource.Auto, LyricsSource.Netease)) return null
        val exactId = fileNeteaseId(track) ?: return null
        val text = withTimeoutOrNull(4_000) { lyricsNetworkAttempt { netease.lyrics(exactId) } }
            ?.take(MAX_LYRICS_CHARS)?.takeIf(String::isNotBlank) ?: return null
        val candidate = LyricsCandidate(exactId, track.title, track.artists.joinToString { it.name }, text, LyricsSource.Netease,
            album = track.album?.title, durationMs = track.duration.milliseconds, matchScore = 100)
        try {
            select(track, candidate)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Preserve successfully retrieved lyrics when the local cache cannot be written.
        }
        return candidate
    }

    private suspend fun embeddedCandidate(track: Track): LyricsCandidate? =
        fileLyrics(track)?.take(MAX_LYRICS_CHARS)?.takeIf(String::isNotBlank)?.let {
            LyricsCandidate(track.id.value, track.title, track.artists.joinToString { artist -> artist.name }, it,
                LyricsSource.Embedded, album = track.album?.title, durationMs = track.duration.milliseconds, matchScore = 100)
        }

    suspend fun select(track: Track, candidate: LyricsCandidate) {
        library.saveLyricBinding(
            track,
            LyricBindingEntity(track.sourceId.value, track.id.value, candidate.source.name, candidate.id, candidate.title, candidate.artist, candidate.text.take(MAX_LYRICS_CHARS), System.currentTimeMillis()),
        )
    }

    fun peekCachedSearch(track: Track, query: String = "", source: LyricsSource = preferredSource): LyricsSearchResult? {
        val key = searchCacheKey(track, query, source)
        val cached = searchCache[key] ?: return null
        if (System.currentTimeMillis() - cached.cachedAtEpochMs >= SEARCH_CACHE_TTL_MS) {
            searchCache.remove(key, cached)
            return null
        }
        return cached.result
    }

    fun clearSearchCache() {
        searchCache.clear()
    }

    suspend fun preloadForTrack(track: Track, source: LyricsSource = preferredSource) {
        if (saved(track) != null || peekCachedSearch(track, "", source) != null) return
        searchDetailed(track, "", source)
    }

    private fun searchCacheKey(track: Track, query: String, source: LyricsSource): String =
        "${track.sourceId.value}:${track.id.value}|${normalizeSearchQuery(query)}|${source.name}"

    suspend fun search(track: Track, query: String, source: LyricsSource): List<LyricsCandidate> = searchDetailed(track, query, source).candidates

    suspend fun searchDetailed(track: Track, query: String, source: LyricsSource): LyricsSearchResult = coroutineScope {
        peekCachedSearch(track, query, source)?.let { return@coroutineScope it }
        val latest = searchTrack(track).takeIf { it.id == track.id && it.sourceId == track.sourceId && it.playbackRef == track.playbackRef } ?: track
        val manualTerm = normalizeSearchQuery(query)
        val rawArtist = latest.artists.firstOrNull()?.name.orEmpty()
        val (term, artist) = if (manualTerm.isNotBlank()) {
            val autoArtist = if (manualTerm.equals(latest.title, true)) rawArtist else ""
            manualTerm to autoArtist
        } else {
            val identity = recognizeTrackIdentity(latest.title, rawArtist)
            val cleanedTitle = normalizeSearchQuery(identity.title).ifBlank { normalizeSearchQuery(latest.title) }
            val cleanedArtist = normalizeSearchQuery(identity.artist.ifBlank { rawArtist })
            cleanedTitle to cleanedArtist
        }
        val sources = lyricsSearchSources(source, latest.sourceId == BilibiliProvider.SOURCE)
        val responses = sources.map { selected ->
            async {
                var partial = false
                val matches = try {
                    withTimeoutOrNull(12_000L) {
                        when (selected) {
                            LyricsSource.Lrclib -> searchLrclib(latest, term, artist)
                            LyricsSource.Netease -> searchNetease(latest, term, artist)
                            LyricsSource.Qq -> searchQq(latest, term, artist)
                            LyricsSource.Migu -> searchMigu(latest, term, artist)
                            LyricsSource.BilibiliCc -> searchBilibiliCc(latest)
                            LyricsSource.Kugou -> searchKugou(latest, term, artist)
                            LyricsSource.Kuwo -> searchKuwo(latest, term, artist)
                            LyricsSource.Auto -> emptyList()
                            LyricsSource.Embedded -> listOfNotNull(embeddedCandidate(latest))
                            LyricsSource.Custom -> extraLyrics(latest, term).let { result ->
                                partial = result.failedSources.isNotEmpty()
                                result.candidates
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                Triple(selected, matches, partial)
            }
        }.awaitAll()
        val result = LyricsSearchResult(
            candidates = responses.flatMap { it.second.orEmpty() }
                .sortedByDescending(LyricsCandidate::matchScore)
                .distinctBy { it.text.trim() }.take(MAX_RESULTS),
            failedSources = responses.filter { it.second == null || it.third }.map { it.first },
        )
        if (result.candidates.isNotEmpty()) {
            val now = System.currentTimeMillis()
            if (searchCache.size >= MAX_SEARCH_CACHE_ENTRIES) {
                searchCache.entries.removeIf { now - it.value.cachedAtEpochMs >= SEARCH_CACHE_TTL_MS }
                if (searchCache.size >= MAX_SEARCH_CACHE_ENTRIES) {
                    searchCache.entries.minByOrNull { it.value.cachedAtEpochMs }?.key?.let(searchCache::remove)
                }
            }
            searchCache[searchCacheKey(track, query, source)] = CachedLyricsSearch(result, now)
        }
        result
    }

    private suspend fun searchLrclib(track: Track, title: String, artist: String): List<LyricsCandidate> {
        val exact = if (artist.isNotBlank() && track.duration.milliseconds > 0) lyricsNetworkAttempt {
            val exactUrl = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", artist)
                .apply {
                    track.album?.title?.let { addQueryParameter("album_name", it) }
                    addQueryParameter("duration", (track.duration.milliseconds / 1_000).toString())
                }.build().toString()
            parseLrclib(http.getJson(exactUrl, LRCLIB_HEADERS) as? JsonObject, track)
        } else null
        val url = lrclibSearchUrl(title, artist)
        val response = lyricsNetworkAttempt { http.getJson(url, LRCLIB_HEADERS) }
        val rows = (response as? kotlinx.serialization.json.JsonArray).orEmpty()
        val broadRows = if (rows.isEmpty() && artist.isNotBlank()) {
            lyricsNetworkAttempt {
                http.getJson("https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("q", title).build().toString(), LRCLIB_HEADERS) as? kotlinx.serialization.json.JsonArray
            }.orEmpty()
        } else emptyList()
        if (response == null && exact == null && broadRows.isEmpty()) error("Lyrics search unavailable")
        return withContext(Dispatchers.Default) {
            (listOfNotNull(exact) + (rows + broadRows).asSequence().take(40).mapNotNull { parseLrclib(it as? JsonObject, track) })
                .distinctBy(LyricsCandidate::id)
                .sortedByDescending(LyricsCandidate::matchScore)
                .take(PER_SOURCE_RESULTS)
        }
    }

    private suspend fun searchTracksWithFallback(
        provider: SearchProvider,
        title: String,
        artist: String,
        limit: Int,
        exact: List<Track>,
    ): List<Track> {
        val primaryQuery = listOf(title, artist).filter(String::isNotBlank).joinToString(" ")
        var searched = when (val response = provider.search(primaryQuery, limit)) {
            is ProviderResult.Success -> response.value
            is ProviderResult.Failure -> if (exact.isEmpty() && artist.isBlank()) error("Lyrics search unavailable") else emptyList()
        }
        if (searched.isEmpty() && artist.isNotBlank() && title.isNotBlank()) {
            searched = when (val retry = provider.search(title, limit)) {
                is ProviderResult.Success -> retry.value
                is ProviderResult.Failure -> if (exact.isEmpty()) error("Lyrics search unavailable") else emptyList()
            }
        }
        return (exact + searched).distinctBy { it.id }.take(PER_SOURCE_RESULTS)
    }

    private suspend fun searchProviderLyrics(
        track: Track,
        provider: SearchProvider,
        source: LyricsSource,
        title: String,
        artist: String,
        searchLimit: Int,
        fetchLyricText: suspend (Track) -> String?,
    ): List<LyricsCandidate> {
        val exact = if (track.sourceId == provider.descriptor.id && title.equals(track.title, true)) listOf(track) else emptyList()
        val matches = searchTracksWithFallback(provider, title, artist, searchLimit, exact)
        return fetchCandidates(matches) { match ->
            fetchLyricText(match)?.takeIf(String::isNotBlank)?.let { text ->
                LyricsCandidate(
                    match.id.value,
                    match.title,
                    match.artists.joinToString { item -> item.name },
                    text.take(MAX_LYRICS_CHARS),
                    source,
                    album = match.album?.title,
                    durationMs = match.duration.milliseconds,
                    matchScore = lyricsMatchScore(track, match.title, match.artists.map { item -> item.name }, match.album?.title, match.duration.milliseconds),
                )
            }
        }
    }

    private suspend fun searchNetease(track: Track, title: String, artist: String = ""): List<LyricsCandidate> =
        searchProviderLyrics(track, netease, LyricsSource.Netease, title, artist, 16) { match ->
            netease.lyrics(match.id.value)
        }

    private suspend fun searchQq(track: Track, title: String, artist: String): List<LyricsCandidate> {
        val provider = qq ?: return emptyList()
        return searchProviderLyrics(track, provider, LyricsSource.Qq, title, artist, 12) { match ->
            provider.lyrics(match.id.value)
        }
    }

    private suspend fun searchMigu(track: Track, title: String, artist: String): List<LyricsCandidate> {
        val provider = migu ?: return emptyList()
        return searchProviderLyrics(track, provider, LyricsSource.Migu, title, artist, 12) { match ->
            provider.lyrics(match.id.value)
        }
    }

    private suspend fun searchBilibiliCc(track: Track): List<LyricsCandidate> {
        val reference = track.playbackRef as? com.aemusic.core.model.PlaybackReference.Provider ?: return emptyList()
        if (reference.sourceId != BilibiliProvider.SOURCE) return emptyList()
        val cid = reference.partId ?: (bilibili.collection(reference.mediaId) as? com.aemusic.provider.ProviderResult.Success)?.value?.parts?.firstOrNull()?.cid ?: return emptyList()
        val root = http.getJson(
            "https://api.bilibili.com/x/player/v2?bvid=${encode(reference.mediaId)}&cid=${encode(cid)}",
            mapOf("User-Agent" to DESKTOP_UA, "Referer" to "https://www.bilibili.com/video/${reference.mediaId}"),
        ).obj()
        val subtitles = root?.obj("data")?.obj("subtitle")?.arr("subtitles").orEmpty()
        return fetchCandidates(subtitles.take(4)) { element ->
            val subtitle = element.obj() ?: return@fetchCandidates null
            val url = subtitle.text("subtitle_url").let { if (it.startsWith("//")) "https:$it" else it }
            if (url.isBlank()) return@fetchCandidates null
            val body = http.getJson(url, mapOf("User-Agent" to DESKTOP_UA)).obj()?.arr("body").orEmpty()
            val lines = body.mapNotNull { item ->
                val row = item.obj() ?: return@mapNotNull null
                val seconds = (row["from"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val text = row.text("content").takeIf(String::isNotBlank) ?: return@mapNotNull null
                "${lrcTimestamp((seconds * 1_000).toLong())}$text"
            }
            if (lines.isEmpty()) return@fetchCandidates null
            LyricsCandidate("bilibili:${reference.mediaId}:$cid:${subtitle.text("id_str")}:${subtitle.text("lan")}", track.title, track.artists.joinToString { it.name }, lines.joinToString("\n"), LyricsSource.BilibiliCc, subtitle.text("lan_doc").ifBlank { track.album?.title }, track.duration.milliseconds, 100)
        }
    }

    private suspend fun searchKugou(track: Track, title: String, artist: String): List<LyricsCandidate> {
        val keyword = listOf(title, artist).filter(String::isNotBlank).joinToString(" ")
        var rows = http.getJson(
            "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=${encode(keyword)}",
            mapOf("User-Agent" to DESKTOP_UA),
        ).obj()?.arr("candidates").orEmpty()
        if (rows.isEmpty() && artist.isNotBlank() && title.isNotBlank()) {
            rows = http.getJson(
                "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=${encode(title)}",
                mapOf("User-Agent" to DESKTOP_UA),
            ).obj()?.arr("candidates").orEmpty()
        }
        return fetchCandidates(rows.take(PER_SOURCE_RESULTS)) { element ->
            val item = element.obj() ?: return@fetchCandidates null
            val id = item.text("id").takeIf(String::isNotBlank) ?: return@fetchCandidates null
            val accessKey = item.text("accesskey").takeIf(String::isNotBlank) ?: return@fetchCandidates null
            val download = http.getJson(
                "https://lyrics.kugou.com/download?ver=1&client=pc&id=${encode(id)}&accesskey=${encode(accessKey)}&fmt=lrc&charset=utf8",
                mapOf("User-Agent" to DESKTOP_UA),
            ).obj()
            val text = runCatching { Base64.getDecoder().decode(download?.text("content")).toString(Charsets.UTF_8) }.getOrNull()?.takeIf(String::isNotBlank) ?: return@fetchCandidates null
            val candidateTitle = item.text("song").ifBlank { title }
            val candidateArtist = item.text("singer")
            val duration = item.long("duration").takeIf { it > 0 }
            val durationMs = duration?.let { if (it < 10_000) it * 1_000 else it }
            LyricsCandidate("kugou:$id", candidateTitle, candidateArtist, text.take(MAX_LYRICS_CHARS), LyricsSource.Kugou, durationMs = durationMs, matchScore = lyricsMatchScore(track, candidateTitle, listOf(candidateArtist), null, durationMs))
        }
    }

    private suspend fun searchKuwo(track: Track, title: String, artist: String): List<LyricsCandidate> {
        val exact = if (track.sourceId == KuwoProvider.SOURCE && title.equals(track.title, true)) listOf(track) else emptyList()
        val keyword = listOf(title, artist).filter(String::isNotBlank).joinToString(" ")
        var searched = when (val result = kuwo.search(keyword, PER_SOURCE_RESULTS)) {
            is com.aemusic.provider.ProviderResult.Success -> result.value
            is com.aemusic.provider.ProviderResult.Failure -> if (exact.isEmpty() && artist.isBlank()) error("Lyrics search unavailable") else emptyList()
        }
        if (searched.isEmpty() && artist.isNotBlank() && title.isNotBlank()) {
            searched = when (val retry = kuwo.search(title, PER_SOURCE_RESULTS)) {
                is com.aemusic.provider.ProviderResult.Success -> retry.value
                is com.aemusic.provider.ProviderResult.Failure -> if (exact.isEmpty()) error("Lyrics search unavailable") else emptyList()
            }
        }
        return fetchCandidates((exact + searched).distinctBy { it.id }.take(PER_SOURCE_RESULTS)) { match ->
            val root = http.getJson("https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${encode(match.id.value)}", mapOf("User-Agent" to DESKTOP_UA)).obj()
            val rows = root?.obj("data")?.arr("lrclist").orEmpty()
            val text = rows.mapNotNull { element ->
                val row = element.obj() ?: return@mapNotNull null
                val seconds = (row["time"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                row.text("lineLyric").takeIf(String::isNotBlank)?.let { "${lrcTimestamp((seconds * 1_000).toLong())}$it" }
            }.joinToString("\n").takeIf(String::isNotBlank) ?: return@fetchCandidates null
            LyricsCandidate(match.id.value, match.title, match.artists.joinToString { it.name }, text.take(MAX_LYRICS_CHARS), LyricsSource.Kuwo, match.album?.title, match.duration.milliseconds, lyricsMatchScore(track, match.title, match.artists.map { it.name }, match.album?.title, match.duration.milliseconds))
        }
    }

    private suspend fun <T> fetchCandidates(items: List<T>, fetch: suspend (T) -> LyricsCandidate?): List<LyricsCandidate> = coroutineScope {
        items.map { item ->
            async { detailRequests.withPermit { withTimeoutOrNull(4_000L) { lyricsNetworkAttempt { fetch(item) } } } }
        }.awaitAll().filterNotNull()
    }

    private fun parseLrclib(item: JsonObject?, track: Track): LyricsCandidate? {
        item ?: return null
        val lyrics = (item["syncedLyrics"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
            ?: (item["plainLyrics"] as? JsonPrimitive)?.contentOrNull
        if (lyrics.isNullOrBlank()) return null
        val title = item.text("trackName")
        val artist = item.text("artistName")
        val album = item.text("albumName").takeIf(String::isNotBlank)
        val durationMs = (item["duration"] as? JsonPrimitive)?.doubleOrNull?.times(1_000)?.toLong()
        return LyricsCandidate(
            id = item["id"].toString(), title = title, artist = artist,
            text = lyrics.take(MAX_LYRICS_CHARS), source = LyricsSource.Lrclib,
            album = album, durationMs = durationMs,
            matchScore = lyricsMatchScore(track, title, listOf(artist), album, durationMs),
        )
    }

    private data class CachedLyricsSearch(
        val result: LyricsSearchResult,
        val cachedAtEpochMs: Long,
    )

    private companion object {
        const val MAX_RESULTS = 32
        const val PER_SOURCE_RESULTS = 8
        const val MAX_LYRICS_CHARS = 200_000
        const val SEARCH_CACHE_TTL_MS = 10 * 60_000L
        const val MAX_SEARCH_CACHE_ENTRIES = 64
        val LRCLIB_HEADERS = mapOf("User-Agent" to "AeMusic/0.1 (lyrics search; local application)")
        const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
    }
}

private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
private fun lrcTimestamp(milliseconds: Long): String = "[%02d:%02d.%03d]".format(milliseconds / 60_000, milliseconds / 1_000 % 60, milliseconds % 1_000)

private val timeTag = Regex("\\[(\\d{1,3}):([0-5]\\d)(?:[.:](\\d{1,3}))?]")
private val enhancedTimeTag = Regex("<\\d{1,3}:[0-5]\\d(?:[.:]\\d{1,3})?>")
private val offsetTag = Regex("\\[offset:([+-]?\\d+)]", RegexOption.IGNORE_CASE)

fun parseTimedLyrics(value: String): List<TimedLyricLine> {
    val metadataOffset = offsetTag.findAll(value).lastOrNull()?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-600_000L, 600_000L) ?: 0L
    return value.lineSequence().flatMap { rawLine ->
        val matches = timeTag.findAll(rawLine).toList()
        val text = rawLine.replace(timeTag, "").replace(enhancedTimeTag, "").trim()
        matches.asSequence().map { match ->
            val minutes = match.groupValues[1].toLong()
            val seconds = match.groupValues[2].toLong()
            val millis = match.groupValues[3].padEnd(3, '0').toLongOrNull() ?: 0L
            TimedLyricLine(((minutes * 60 + seconds) * 1_000 + millis - metadataOffset).coerceAtLeast(0L), text)
        }
    }.groupBy(TimedLyricLine::timeMs).map { (time, lines) ->
        TimedLyricLine(time, lines.map(TimedLyricLine::text).distinct().filter(String::isNotBlank).joinToString("\n"))
    }.sortedBy(TimedLyricLine::timeMs)
}

internal fun lyricsSearchSources(source: LyricsSource, isBilibili: Boolean): List<LyricsSource> =
    if (source != LyricsSource.Auto) listOf(source) else buildList {
        if (isBilibili) add(LyricsSource.BilibiliCc)
        addAll(
            listOf(
                LyricsSource.Netease,
                LyricsSource.Qq,
                LyricsSource.Migu,
                LyricsSource.Lrclib,
                LyricsSource.Kugou,
                LyricsSource.Kuwo,
                LyricsSource.Custom,
            ),
        )
    }

internal fun lrclibSearchUrl(query: String, artist: String): String =
    "https://lrclib.net/api/search".toHttpUrl().newBuilder().apply {
        if (artist.isBlank()) addQueryParameter("q", query)
        else {
            addQueryParameter("track_name", query)
            addQueryParameter("artist_name", artist)
        }
    }.build().toString()

fun activeLyricIndex(lines: List<TimedLyricLine>, positionMs: Long, offsetMs: Long = 0L): Int {
    val time = positionMs - offsetMs.coerceIn(-60_000L, 60_000L)
    var low = 0
    var high = lines.lastIndex
    while (low <= high) {
        val middle = low + (high - low) / 2
        if (lines[middle].timeMs <= time) low = middle + 1 else high = middle - 1
    }
    return high
}

fun lyricSeekPosition(timeMs: Long, offsetMs: Long, durationMs: Long): Long =
    (timeMs + offsetMs.coerceIn(-60_000L, 60_000L)).coerceIn(0L, durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)

internal fun lyricsMatchScore(
    track: Track,
    candidateTitle: String,
    candidateArtists: List<String>,
    candidateAlbum: String?,
    candidateDurationMs: Long?,
): Int {
    val expectedTitle = normalizedLyricsText(track.title)
    val actualTitle = normalizedLyricsText(candidateTitle)
    if (expectedTitle.isBlank() || actualTitle.isBlank()) return 0
    var score = when {
        expectedTitle == actualTitle -> 45
        expectedTitle.contains(actualTitle) || actualTitle.contains(expectedTitle) -> 32
        else -> (tokenSimilarity(expectedTitle, actualTitle) * 40).toInt()
    }
    val expectedVersions = versionTokens(track.title)
    val actualVersions = versionTokens(candidateTitle)
    if (expectedVersions != actualVersions && (expectedVersions.isNotEmpty() || actualVersions.isNotEmpty())) score -= 30
    val expectedArtists = track.artists.map { normalizedLyricsText(it.name) }.filter(String::isNotBlank)
    val actualArtists = candidateArtists.map(::normalizedLyricsText).filter(String::isNotBlank)
    if (expectedArtists.any { expected -> actualArtists.any { actual -> expected == actual || expected.contains(actual) || actual.contains(expected) } }) score += 25
    val expectedAlbum = track.album?.title?.let(::normalizedLyricsText).orEmpty()
    val actualAlbum = candidateAlbum?.let(::normalizedLyricsText).orEmpty()
    if (expectedAlbum.isNotBlank() && actualAlbum.isNotBlank() && expectedAlbum == actualAlbum) score += 10
    val expectedDuration = track.duration.milliseconds
    if (expectedDuration > 0 && candidateDurationMs != null && candidateDurationMs > 0) {
        score += when (kotlin.math.abs(expectedDuration - candidateDurationMs)) {
            in 0..2_000 -> 25
            in 2_001..5_000 -> 12
            in 5_001..10_000 -> 4
            else -> -20
        }
    }
    return score.coerceIn(0, 100)
}

private fun normalizedLyricsText(value: String): String = value.lowercase()
    .replace(Regex("\\b(official|audio|video|lyrics?|mv|hd|4k)\\b"), " ")
    .replace(Regex("(官方|完整版|动态歌词|音乐视频)"), " ")
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
    .trim().replace(Regex("\\s+"), " ")

private fun tokenSimilarity(first: String, second: String): Float {
    val left = first.split(' ').filter(String::isNotBlank).toSet()
    val right = second.split(' ').filter(String::isNotBlank).toSet()
    if (left.isEmpty() || right.isEmpty()) return 0f
    return left.intersect(right).size.toFloat() / left.union(right).size
}

private fun versionTokens(value: String): Set<String> {
    val normalized = value.lowercase()
    return mapOf(
        "live" to listOf("live", "现场"),
        "remix" to listOf("remix", "混音"),
        "instrumental" to listOf("instrumental", "伴奏", "纯音乐"),
        "cover" to listOf("cover", "翻唱"),
        "acoustic" to listOf("acoustic", "不插电"),
        "speed" to listOf("sped up", "slowed", "加速版", "慢速版"),
    ).filterValues { markers -> markers.any(normalized::contains) }.keys
}

private suspend fun <T> lyricsNetworkAttempt(block: suspend () -> T): T? = try { block() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
