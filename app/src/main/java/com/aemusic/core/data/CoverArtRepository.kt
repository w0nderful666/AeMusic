package com.aemusic.core.data

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import com.aemusic.core.network.AeNetworkClient
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.arr
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.kuwo.KuwoProvider
import com.aemusic.provider.migu.MiguProvider
import com.aemusic.provider.netease.NeteaseProvider
import com.aemusic.provider.qq.QqMusicProvider
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.obj
import com.aemusic.provider.recognizeTrackIdentity
import com.aemusic.provider.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.util.Locale

data class CoverCandidate(
    val id: String,
    val url: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val sourceName: String,
    val resolutionLabel: String? = null,
    val matchScore: Int = 0,
)

val LocalCoverOverrides = staticCompositionLocalOf<Map<TrackKey, String>> { emptyMap() }

fun Track.effectiveArtwork(overrides: Map<TrackKey, String>): ArtworkRef =
    overrides[key()]?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference) ?: artwork

class CoverArtRepository(
    context: Context,
    private val http: AeNetworkClient,
    private val netease: NeteaseProvider,
    private val kuwo: KuwoProvider,
    private val bilibili: BilibiliProvider,
    private val qq: QqMusicProvider? = null,
    private val migu: MiguProvider? = null,
) {
    private val preferences = context.applicationContext.getSharedPreferences("cover_art_overrides", Context.MODE_PRIVATE)
    private val _overrides = MutableStateFlow(loadOverrides())
    val overrides: StateFlow<Map<TrackKey, String>> = _overrides.asStateFlow()

    fun overrideUrl(track: Track): String? = _overrides.value[track.key()]

    fun setOverride(track: Track, url: String) {
        val clean = normalizeCoverUrl(url) ?: return
        val key = encodeTrackPrefKey(track.key())
        preferences.edit { putString(key, clean) }
        _overrides.value = _overrides.value + (track.key() to clean)
    }

    fun clearOverride(track: Track) {
        val key = encodeTrackPrefKey(track.key())
        preferences.edit { remove(key) }
        _overrides.value = _overrides.value - track.key()
    }

    fun exportOverrides(): Map<String, String> =
        _overrides.value.mapKeys { (key, _) -> encodeTrackOrgKey(key) }

    fun importOverrides(entries: Map<String, String>) {
        val cleanMap = buildMap<TrackKey, String> {
            entries.forEach { (rawKey, rawUrl) ->
                val key = decodeTrackOrgKey(rawKey) ?: return@forEach
                val cleanUrl = normalizeCoverUrl(rawUrl) ?: return@forEach
                put(key, cleanUrl)
            }
        }
        preferences.edit {
            clear()
            cleanMap.forEach { (key, url) ->
                putString(encodeTrackPrefKey(key), url)
            }
        }
        _overrides.value = cleanMap
    }

    suspend fun searchCovers(track: Track, query: String): List<CoverCandidate> = withContext(Dispatchers.IO) {
        val term = normalizeSearchQuery(query).ifBlank { defaultCoverQuery(track) }
        if (term.isBlank()) return@withContext emptyList()
        coroutineScope {
            val tasks = listOf(
                async { searchItunesCovers(track, term) },
                async { searchNeteaseCovers(track, term) },
                async { searchQqCovers(track, term) },
                async { searchMiguCovers(track, term) },
                async { searchKuwoCovers(track, term) },
                async { searchBilibiliCovers(track, term) },
            )
            tasks.awaitAll()
                .flatten()
                .distinctBy { it.url }
                .sortedWith(compareByDescending<CoverCandidate> { it.matchScore }.thenBy { it.sourceName })
                .take(MAX_RESULTS)
        }
    }

    private suspend fun searchItunesCovers(track: Track, term: String): List<CoverCandidate> = guardedList {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            val encoded = URLEncoder.encode(term, Charsets.UTF_8.name())
            val url = "https://itunes.apple.com/search?term=$encoded&entity=song&limit=10"
            val root = http.getJson(url, mapOf("User-Agent" to DESKTOP_UA)).obj()
            val results = root?.arr("results").orEmpty()
            results.mapNotNull { element ->
                val obj = element.obj() ?: return@mapNotNull null
                val rawArt = obj.text("artworkUrl100").ifBlank { obj.text("artworkUrl60") }
                val highRes = upgradeItunesCoverUrl(rawArt) ?: return@mapNotNull null
                val title = obj.text("trackName").ifBlank { return@mapNotNull null }
                val artist = obj.text("artistName")
                val album = obj.text("collectionName").takeIf(String::isNotBlank)
                val trackId = obj.text("trackId").ifBlank { highRes.hashCode().toString() }
                CoverCandidate(
                    id = "itunes:$trackId",
                    url = highRes,
                    title = title,
                    artist = artist,
                    album = album,
                    sourceName = "Apple / iTunes",
                    resolutionLabel = "600×600",
                    matchScore = coverMatchScore(track, title, artist, album, sourceBonus = 8),
                )
            }
        }.orEmpty()
    }

    private suspend fun searchNeteaseCovers(track: Track, term: String): List<CoverCandidate> = guardedList {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            val response = netease.search(term, 10)
            val tracks = (response as? ProviderResult.Success)?.value.orEmpty()
            tracks.mapNotNull { item ->
                val raw = (item.artwork as? ArtworkRef.Reference)?.key ?: return@mapNotNull null
                val upgraded = upgradeNeteaseCoverUrl(raw) ?: return@mapNotNull null
                val artist = item.artists.joinToString { it.name }
                CoverCandidate(
                    id = "netease:${item.id.value}",
                    url = upgraded,
                    title = item.title,
                    artist = artist,
                    album = item.album?.title,
                    sourceName = "网易云音乐",
                    resolutionLabel = "600×600",
                    matchScore = coverMatchScore(track, item.title, artist, item.album?.title, sourceBonus = 6),
                )
            }
        }.orEmpty()
    }

    private suspend fun searchQqCovers(track: Track, term: String): List<CoverCandidate> = guardedList {
        val provider = qq ?: return@guardedList emptyList()
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            val tracks = (provider.search(term, 10) as? ProviderResult.Success)?.value.orEmpty()
            tracks.mapNotNull { item ->
                val raw = (item.artwork as? ArtworkRef.Reference)?.key ?: return@mapNotNull null
                val normalized = normalizeCoverUrl(raw) ?: return@mapNotNull null
                val artist = item.artists.joinToString { it.name }
                CoverCandidate(
                    id = "qq:${item.id.value}",
                    url = normalized,
                    title = item.title,
                    artist = artist,
                    album = item.album?.title,
                    sourceName = "QQ 音乐",
                    resolutionLabel = "500×500",
                    matchScore = coverMatchScore(track, item.title, artist, item.album?.title, sourceBonus = 6),
                )
            }
        }.orEmpty()
    }

    private suspend fun searchMiguCovers(track: Track, term: String): List<CoverCandidate> = guardedList {
        val provider = migu ?: return@guardedList emptyList()
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            val tracks = (provider.search(term, 10) as? ProviderResult.Success)?.value.orEmpty()
            tracks.mapNotNull { item ->
                val raw = (item.artwork as? ArtworkRef.Reference)?.key ?: return@mapNotNull null
                val normalized = normalizeCoverUrl(raw) ?: return@mapNotNull null
                val artist = item.artists.joinToString { it.name }
                CoverCandidate(
                    id = "migu:${item.id.value}",
                    url = normalized,
                    title = item.title,
                    artist = artist,
                    album = item.album?.title,
                    sourceName = "咪咕音乐",
                    resolutionLabel = "高清封面",
                    matchScore = coverMatchScore(track, item.title, artist, item.album?.title, sourceBonus = 4),
                )
            }
        }.orEmpty()
    }

    private suspend fun searchKuwoCovers(track: Track, term: String): List<CoverCandidate> = guardedList {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            val response = kuwo.search(term, 10)
            val tracks = (response as? ProviderResult.Success)?.value.orEmpty()
            tracks.mapNotNull { item ->
                val raw = (item.artwork as? ArtworkRef.Reference)?.key ?: return@mapNotNull null
                val upgraded = upgradeKuwoCoverUrl(raw) ?: return@mapNotNull null
                val artist = item.artists.joinToString { it.name }
                CoverCandidate(
                    id = "kuwo:${item.id.value}",
                    url = upgraded,
                    title = item.title,
                    artist = artist,
                    album = item.album?.title,
                    sourceName = "酷我音乐",
                    resolutionLabel = "500×500",
                    matchScore = coverMatchScore(track, item.title, artist, item.album?.title, sourceBonus = 4),
                )
            }
        }.orEmpty()
    }

    private suspend fun searchBilibiliCovers(track: Track, term: String): List<CoverCandidate> = guardedList {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            val response = bilibili.search(term, 8)
            val tracks = (response as? ProviderResult.Success)?.value.orEmpty()
            tracks.mapNotNull { item ->
                val raw = (item.artwork as? ArtworkRef.Reference)?.key ?: return@mapNotNull null
                val normalized = normalizeCoverUrl(raw) ?: return@mapNotNull null
                val artist = item.artists.joinToString { it.name }
                CoverCandidate(
                    id = "bilibili:${item.id.value}",
                    url = normalized,
                    title = item.title,
                    artist = artist,
                    album = item.album?.title,
                    sourceName = "哔哩哔哩",
                    resolutionLabel = "高清封面",
                    matchScore = coverMatchScore(track, item.title, artist, item.album?.title, sourceBonus = 0),
                )
            }
        }.orEmpty()
    }

    private fun loadOverrides(): Map<TrackKey, String> {
        val result = linkedMapOf<TrackKey, String>()
        for ((prefKey, rawValue) in preferences.all) {
            val url = (rawValue as? String)?.let(::normalizeCoverUrl) ?: continue
            val trackKey = decodeTrackPrefKey(prefKey) ?: continue
            result[trackKey] = url
        }
        return result
    }

    companion object {
        private const val SOURCE_TIMEOUT_MS = 6_000L
        private const val MAX_RESULTS = 24
        private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

        fun defaultCoverQuery(track: Track): String {
            val cleaned = recognizeTrackIdentity(track.title, track.artists.firstOrNull()?.name.orEmpty())
            val title = normalizeSearchQuery(cleaned.title.ifBlank { track.title }).take(120)
            val artist = normalizeSearchQuery(cleaned.artist.ifBlank { track.artists.firstOrNull()?.name.orEmpty() }).take(60)
            return if (artist.isBlank() || title.contains(artist, ignoreCase = true)) title
            else "$title $artist"
        }
    }
}

internal fun coverMatchScore(
    track: Track,
    candidateTitle: String,
    candidateArtist: String,
    candidateAlbum: String?,
    sourceBonus: Int = 0,
): Int {
    val trackIdentity = recognizeTrackIdentity(track.title, track.artists.firstOrNull()?.name.orEmpty())
    val candIdentity = recognizeTrackIdentity(candidateTitle, candidateArtist)
    val expectedTitle = normalizeCoverToken(trackIdentity.title.ifBlank { track.title })
    val actualTitle = normalizeCoverToken(candIdentity.title.ifBlank { candidateTitle })
    if (expectedTitle.isBlank() || actualTitle.isBlank()) return 0

    var score = when {
        expectedTitle == actualTitle -> 55
        expectedTitle.contains(actualTitle) || actualTitle.contains(expectedTitle) -> 40
        else -> {
            val left = expectedTitle.split(' ').filter(String::isNotBlank).toSet()
            val right = actualTitle.split(' ').filter(String::isNotBlank).toSet()
            if (left.isEmpty() || right.isEmpty()) 0
            else ((left.intersect(right).size.toFloat() / left.union(right).size) * 42f).toInt()
        }
    }

    val expectedArtist = normalizeCoverToken(trackIdentity.artist.ifBlank { track.artists.firstOrNull()?.name.orEmpty() })
    val actualArtist = normalizeCoverToken(candIdentity.artist.ifBlank { candidateArtist })
    if (expectedArtist.isNotBlank() && actualArtist.isNotBlank()) {
        if (expectedArtist == actualArtist || expectedArtist.contains(actualArtist) || actualArtist.contains(expectedArtist)) {
            score += 28
        }
    }

    val expectedAlbum = normalizeCoverToken(track.album?.title.orEmpty())
    val actualAlbum = normalizeCoverToken(candidateAlbum.orEmpty())
    if (expectedAlbum.isNotBlank() && actualAlbum.isNotBlank() && expectedAlbum == actualAlbum) {
        score += 10
    }

    return (score + sourceBonus).coerceIn(0, 100)
}

internal fun normalizeCoverUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    return when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        else -> null
    }
}

internal fun upgradeItunesCoverUrl(raw: String): String? {
    val clean = normalizeCoverUrl(raw) ?: return null
    return clean.replace(Regex("/\\d+x\\d+bb(?=\\.[a-zA-Z0-9]+(?:\\?|$))"), "/600x600bb")
}

internal fun upgradeNeteaseCoverUrl(raw: String): String? {
    val clean = normalizeCoverUrl(raw) ?: return null
    return if ('?' in clean) clean else "$clean?param=600y600"
}

internal fun upgradeKuwoCoverUrl(raw: String): String? {
    val clean = normalizeCoverUrl(raw) ?: return null
    return clean
        .replace("/albumcover/300/", "/albumcover/500/")
        .replace("/starheads/300/", "/starheads/500/")
}

private fun normalizeCoverToken(value: String): String =
    normalizeSearchQuery(value).lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

private fun encodeTrackPrefKey(key: TrackKey): String =
    "${key.sourceId.length}:${key.sourceId}${key.trackId}"

private fun decodeTrackPrefKey(raw: String): TrackKey? {
    val colon = raw.indexOf(':')
    if (colon <= 0) return null
    val len = raw.substring(0, colon).toIntOrNull() ?: return null
    val rest = raw.substring(colon + 1)
    if (len <= 0 || len >= rest.length) return null
    return TrackKey(rest.substring(0, len), rest.substring(len))
}

private suspend fun <T> guardedList(block: suspend () -> List<T>): List<T> = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    emptyList()
}
