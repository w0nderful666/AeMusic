package com.aemusic.provider.migu

import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.core.network.AeNetworkClient
import com.aemusic.provider.ProviderCapabilities
import com.aemusic.provider.ProviderDescriptor
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.ResolvedStream
import com.aemusic.provider.SearchProvider
import com.aemusic.provider.SearchTrackPage
import com.aemusic.provider.StreamProvider
import com.aemusic.provider.StreamQuality
import com.aemusic.provider.arr
import com.aemusic.provider.int
import com.aemusic.provider.long
import com.aemusic.provider.netease.isLikelyAudioProbe
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.obj
import com.aemusic.provider.searchTrackPages
import com.aemusic.provider.text
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.net.URLEncoder

data class MiguFormat(
    val url: String,
    val formatType: String,
)

private data class MiguTrackExtras(
    val formats: List<MiguFormat>,
    val lyricUrl: String?,
)

class MiguProvider(
    private val http: AeNetworkClient,
) : SearchProvider, StreamProvider {
    override val descriptor = ProviderDescriptor(
        SOURCE,
        "咪咕音乐",
        ProviderCapabilities(search = true, streaming = true, login = false),
    )

    private val extrasCache = LinkedHashMap<String, MiguTrackExtras>(64, 0.75f, true)

    override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> = guarded {
        val term = normalizeSearchQuery(query)
        if (term.isBlank()) return@guarded ProviderResult.Success(emptyList())
        val encodedTerm = encode(term)
        val searchSwitch = encode("{\"song\":1}")
        searchTrackPages(limit) { page, pageSize ->
            val url =
                "https://pd.musicapp.migu.cn/MIGUM3.0/v1.0/content/search_all.do" +
                    "?text=$encodedTerm&pageNo=${page + 1}&pageSize=$pageSize&searchSwitch=$searchSwitch"
            val root = http.getJson(url, SEARCH_HEADERS).obj()
                ?: return@searchTrackPages ProviderResult.Failure(ProviderFailure.Parse("Migu search returned invalid JSON"))
            val code = root.text("code")
            if (code != "000000") {
                return@searchTrackPages ProviderResult.Failure(
                    ProviderFailure.Unavailable(root.text("info").ifBlank { "Migu search unavailable ($code)" }),
                )
            }
            val box = root.obj("songResultData")
            val rows = box?.arr("result").orEmpty()
            val total = box?.text("totalCount")?.toIntOrNull() ?: box?.int("totalCount") ?: 0
            val tracks = rows.mapNotNull { element ->
                val item = element.obj() ?: return@mapNotNull null
                val parsed = parseMiguSearchTrackWithExtras(item) ?: return@mapNotNull null
                cacheExtras(parsed.first.id.value, parsed.second)
                parsed.first
            }
            ProviderResult.Success(
                SearchTrackPage(
                    tracks = tracks,
                    hasMore = rows.size >= pageSize && (total == 0 || (page + 1) * pageSize < total),
                ),
            )
        }
    }

    override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> = guarded {
        val songId = reference.mediaId.trim()
        if (songId.isBlank()) {
            return@guarded ProviderResult.Failure(ProviderFailure.Unavailable("Invalid Migu song ID"))
        }
        val mediaHeaders = BASE_HEADERS + ("Accept-Encoding" to "identity")
        val cachedFormats = cachedExtras(songId)?.formats.orEmpty()
        for (format in orderMiguFormats(cachedFormats, quality)) {
            val probe = try {
                http.probeMedia(format.url, mediaHeaders)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (probe?.successful == true && isLikelyAudioProbe(probe.contentType, probe.finalUrl)) {
                return@guarded ProviderResult.Success(
                    buildResolvedStream(
                        finalUrl = probe.finalUrl,
                        contentType = probe.contentType,
                        formatType = format.formatType,
                        headers = mediaHeaders,
                        fallbackUrls = cachedFormats.map(MiguFormat::url).filter { it != probe.finalUrl },
                    ),
                )
            }
        }

        val toneFlags = when (quality) {
            StreamQuality.Lossless -> listOf("SQ", "HQ", "PQ")
            StreamQuality.Standard -> listOf("PQ", "HQ")
            StreamQuality.Auto, StreamQuality.High -> listOf("HQ", "PQ")
        }
        for (toneFlag in toneFlags) {
            val endpoint =
                "https://app.c.nf.migu.cn/MIGUM2.0/strategy/listen-url/v2.4" +
                    "?netType=01&resourceType=2&songId=${encode(songId)}&toneFlag=$toneFlag&dataType=2"
            val data = try {
                http.getJson(endpoint, LISTEN_HEADERS).obj()?.obj("data")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } ?: continue
            val candidateUrl = normalizeMiguHttpsUrl(data.text("url")) ?: continue
            val probe = try {
                http.probeMedia(candidateUrl, mediaHeaders)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (probe?.successful == true && isLikelyAudioProbe(probe.contentType, probe.finalUrl)) {
                val resolvedFormat = data.text("formatType").ifBlank { toneFlag }
                return@guarded ProviderResult.Success(
                    buildResolvedStream(
                        finalUrl = probe.finalUrl,
                        contentType = probe.contentType,
                        formatType = resolvedFormat,
                        headers = mediaHeaders,
                    ),
                )
            }
        }
        ProviderResult.Failure(ProviderFailure.Unavailable("Migu did not return a playable audio stream"))
    }

    suspend fun lyrics(mediaId: String, directLyricUrl: String? = null): String? {
        val url = normalizeMiguHttpsUrl(directLyricUrl ?: cachedExtras(mediaId)?.lyricUrl.orEmpty()) ?: return null
        return try {
            http.getText(url, BASE_HEADERS).takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun cacheExtras(mediaId: String, extras: MiguTrackExtras) {
        if (extras.formats.isEmpty() && extras.lyricUrl == null) return
        synchronized(extrasCache) {
            extrasCache[mediaId] = extras
            while (extrasCache.size > MAX_EXTRAS_CACHE) {
                val eldest = extrasCache.keys.firstOrNull() ?: break
                extrasCache.remove(eldest)
            }
        }
    }

    private fun cachedExtras(mediaId: String): MiguTrackExtras? =
        synchronized(extrasCache) { extrasCache[mediaId] }

    private fun buildResolvedStream(
        finalUrl: String,
        contentType: String?,
        formatType: String,
        headers: Map<String, String>,
        fallbackUrls: List<String> = emptyList(),
    ): ResolvedStream {
        val isFlac = formatType.contains("SQ", ignoreCase = true) ||
            formatType.contains("FLAC", ignoreCase = true) ||
            finalUrl.substringBefore('?').endsWith(".flac", ignoreCase = true)
        val isHq = formatType.contains("HQ", ignoreCase = true) || formatType.contains("320", ignoreCase = true)
        val mime = when {
            !contentType.isNullOrBlank() && contentType.startsWith("audio/") -> contentType.substringBefore(';')
            isFlac -> "audio/flac"
            else -> "audio/mpeg"
        }
        val bitrate = when {
            isFlac -> 900_000L
            isHq -> 320_000L
            else -> 128_000L
        }
        val qualityLabel = formatType.ifBlank { if (isFlac) "FLAC" else if (isHq) "HQ 320k" else "MP3" }
        return ResolvedStream(
            uri = finalUrl,
            headers = headers,
            fallbackUris = fallbackUrls.distinct(),
            expiresAtEpochMs = System.currentTimeMillis() + 20 * 60_000L,
            bitrate = bitrate,
            mimeType = mime,
            codec = if (isFlac) "flac" else "mp3",
            qualityLabel = qualityLabel,
        )
    }

    companion object {
        val SOURCE = MusicSourceId("migu")
        private const val MAX_EXTRAS_CACHE = 256
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val BASE_HEADERS = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to "https://music.migu.cn/",
            "Origin" to "https://music.migu.cn",
        )
        private val SEARCH_HEADERS = BASE_HEADERS + ("channel" to "0140210") + ("Accept" to "application/json")
        private val LISTEN_HEADERS = BASE_HEADERS + ("channel" to "0146921") + ("version" to "6.8.8") + ("Accept" to "application/json")

        private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
    }
}

internal fun parseMiguSearchTrack(item: JsonObject): Track? =
    parseMiguSearchTrackWithExtras(item)?.first

private fun parseMiguSearchTrackWithExtras(item: JsonObject): Pair<Track, MiguTrackExtras>? {
    val id = item.text("id").takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: return null
    val title = item.text("name").trim().takeIf(String::isNotBlank) ?: return null
    val artists = item.arr("singers").orEmpty().mapNotNull {
        it.obj()?.text("name")?.trim()?.takeIf(String::isNotBlank)?.let(::Artist)
    }
    val album = item.arr("albums").orEmpty().firstNotNullOfOrNull {
        it.obj()?.text("name")?.trim()?.takeIf(String::isNotBlank)?.let(::Album)
    }
    val seconds = item.long("duration").takeIf { it > 0L }
        ?: (item["duration"] as? JsonPrimitive)?.doubleOrNull?.toLong()?.takeIf { it > 0L }
        ?: 0L
    val artworkUrl = item.arr("imgItems").orEmpty().firstNotNullOfOrNull {
        normalizeMiguHttpsUrl(it.obj()?.text("img").orEmpty())
    }
    val lyricUrl = normalizeMiguHttpsUrl(item.text("lyricUrl"))
    val formats = item.arr("newRateFormats").orEmpty().mapNotNull { element ->
        val row = element.obj() ?: return@mapNotNull null
        val streamUrl = normalizeMiguHttpsUrl(row.text("url").ifBlank { row.text("androidUrl") }) ?: return@mapNotNull null
        val formatType = row.text("formatType").ifBlank { row.text("fileType") }.ifBlank { "MP3" }
        MiguFormat(streamUrl, formatType)
    }
    val track = Track(
        id = TrackId(id),
        sourceId = MiguProvider.SOURCE,
        title = title,
        artists = artists,
        album = album,
        duration = TrackDuration.ofMilliseconds(seconds * 1_000L),
        artwork = artworkUrl?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing,
        playbackRef = PlaybackReference.Provider(MiguProvider.SOURCE, id),
    )
    return track to MiguTrackExtras(formats = formats, lyricUrl = lyricUrl)
}

internal fun orderMiguFormats(formats: List<MiguFormat>, quality: StreamQuality): List<MiguFormat> {
    if (formats.size <= 1) return formats
    fun tier(formatType: String): Int = when {
        formatType.contains("SQ", ignoreCase = true) || formatType.contains("FLAC", ignoreCase = true) -> 3
        formatType.contains("HQ", ignoreCase = true) || formatType.contains("320", ignoreCase = true) -> 2
        else -> 1
    }
    return when (quality) {
        StreamQuality.Standard -> formats.sortedBy { tier(it.formatType) }
        StreamQuality.Lossless -> formats.sortedByDescending { tier(it.formatType) }
        StreamQuality.Auto, StreamQuality.High -> formats.sortedByDescending {
            when (tier(it.formatType)) {
                2 -> 3
                1 -> 2
                else -> 1
            }
        }
    }
}

internal fun normalizeMiguHttpsUrl(raw: String): String? {
    val clean = raw.trim()
    if (clean.isBlank()) return null
    val https = when {
        clean.startsWith("//") -> "https:$clean"
        clean.startsWith("http://", ignoreCase = true) -> "https://" + clean.substring(7)
        clean.startsWith("https://", ignoreCase = true) -> clean
        else -> return null
    }
    return https
}

private suspend fun <T> guarded(block: suspend () -> ProviderResult<T>): ProviderResult<T> = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    ProviderResult.Failure(ProviderFailure.Network(error.message))
}
