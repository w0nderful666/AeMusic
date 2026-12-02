package com.aemusic.provider.qq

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
import com.aemusic.provider.netease.mergeBilingualLrc
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.obj
import com.aemusic.provider.searchTrackPages
import com.aemusic.provider.text
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URLEncoder

class QqMusicProvider(
    private val http: AeNetworkClient,
) : SearchProvider, StreamProvider {
    override val descriptor = ProviderDescriptor(
        SOURCE,
        "QQ 音乐",
        ProviderCapabilities(search = true, streaming = true, login = false),
    )

    override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> = guarded {
        val term = normalizeSearchQuery(query)
        if (term.isBlank()) return@guarded ProviderResult.Success(emptyList())
        val encodedTerm = encode(term)
        searchTrackPages(limit) { page, pageSize ->
            val url =
                "https://c.y.qq.com/soso/fcgi-bin/client_search_cp" +
                    "?p=${page + 1}&n=$pageSize&w=$encodedTerm&format=json&cr=1&g_tk=5381"
            val root = http.getJson(url, BASE_HEADERS).obj()
                ?: return@searchTrackPages ProviderResult.Failure(ProviderFailure.Parse("QQ Music search returned invalid JSON"))
            if (root.int("code") != 0) {
                return@searchTrackPages ProviderResult.Failure(
                    ProviderFailure.Unavailable("QQ Music search returned code ${root.int("code")}"),
                )
            }
            val song = root.obj("data")?.obj("song")
            val rows = song?.arr("list").orEmpty()
            val total = song?.int("totalnum") ?: 0
            val tracks = rows.mapNotNull { it.obj()?.let(::parseQqSearchTrack) }
            ProviderResult.Success(
                SearchTrackPage(
                    tracks = tracks,
                    hasMore = rows.size >= pageSize && (total == 0 || (page + 1) * pageSize < total),
                ),
            )
        }
    }

    override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> = guarded {
        val mid = reference.mediaId.trim()
        if (!QQ_MID_REGEX.matches(mid)) {
            return@guarded ProviderResult.Failure(ProviderFailure.Unavailable("Invalid QQ song MID"))
        }
        val payload = buildJsonObject {
            put(
                "req_0",
                buildJsonObject {
                    put("module", "vkey.GetVkeyServer")
                    put("method", "CgiGetVkey")
                    put(
                        "param",
                        buildJsonObject {
                            put("guid", "10000")
                            put("songmid", buildJsonArray { add(JsonPrimitive(mid)) })
                            put("songtype", buildJsonArray { add(JsonPrimitive(0)) })
                            put("uin", "0")
                            put("loginflag", 1)
                            put("platform", "20")
                        },
                    )
                },
            )
        }.toString()
        val data = http.postJson(
            "https://u.y.qq.com/cgi-bin/musicu.fcg",
            payload,
            BASE_HEADERS + ("Content-Type" to "application/json"),
        ).obj()?.obj("req_0")?.obj("data")
        val info = data?.arr("midurlinfo")?.firstOrNull()?.obj()
        val purl = info?.text("purl")?.trim().orEmpty()
        if (purl.isBlank()) {
            return@guarded ProviderResult.Failure(ProviderFailure.Unavailable("QQ Music track requires authorization"))
        }
        val sipBases = data?.arr("sip").orEmpty()
            .mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
            .filter { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            .ifEmpty { listOf("https://ws.stream.qqmusic.qq.com/") }
        val cleanPurl = purl.trimStart('/')
        val candidateUrls = sipBases.map { base ->
            "${base.trimEnd('/')}/$cleanPurl"
        }.distinct().sortedBy { if (it.startsWith("https://", ignoreCase = true)) 0 else 1 }
        val mediaHeaders = BASE_HEADERS + ("Accept-Encoding" to "identity")
        for ((index, candidateUrl) in candidateUrls.withIndex()) {
            val probe = try {
                http.probeMedia(candidateUrl, mediaHeaders)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (probe?.successful == true && isLikelyAudioProbe(probe.contentType, probe.finalUrl)) {
                val path = probe.finalUrl.substringBefore('?').lowercase()
                val mime = when {
                    !probe.contentType.isNullOrBlank() && probe.contentType.startsWith("audio/") ->
                        probe.contentType.substringBefore(';')
                    path.endsWith(".flac") -> "audio/flac"
                    path.endsWith(".mp3") -> "audio/mpeg"
                    else -> "audio/mp4"
                }
                val codec = when {
                    path.endsWith(".flac") || mime == "audio/flac" -> "flac"
                    path.endsWith(".mp3") || mime == "audio/mpeg" -> "mp3"
                    else -> "aac"
                }
                val qualityLabel = when (codec) {
                    "flac" -> "FLAC"
                    "mp3" -> "MP3"
                    else -> "M4A"
                }
                val fallbacks = candidateUrls.filterIndexed { candidateIndex, value ->
                    candidateIndex != index && value != probe.finalUrl
                }
                return@guarded ProviderResult.Success(
                    ResolvedStream(
                        uri = probe.finalUrl,
                        headers = mediaHeaders,
                        fallbackUris = fallbacks,
                        expiresAtEpochMs = System.currentTimeMillis() + 20 * 60_000L,
                        mimeType = mime,
                        codec = codec,
                        qualityLabel = qualityLabel,
                    ),
                )
            }
        }
        ProviderResult.Failure(ProviderFailure.Unavailable("QQ Music media probe failed"))
    }

    suspend fun lyrics(songMid: String): String? {
        val mid = songMid.trim()
        if (!QQ_MID_REGEX.matches(mid)) return null
        val root = try {
            http.getJson(
                "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?format=json&nobase64=1&songmid=${encode(mid)}",
                BASE_HEADERS,
            ).obj()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        if (root.int("code") != 0) return null
        val original = decodeQqLyricEntities(root.text("lyric"))
        val translated = decodeQqLyricEntities(root.text("trans"))
        return mergeBilingualLrc(original, translated)
    }

    companion object {
        val SOURCE = MusicSourceId("qq")
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val BASE_HEADERS = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to "https://y.qq.com/",
            "Origin" to "https://y.qq.com",
            "Accept" to "application/json",
        )

        private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
    }
}

private val QQ_MID_REGEX = Regex("^[a-zA-Z0-9]{4,32}$")

internal fun decodeQqLyricEntities(raw: String): String = raw
    .replace("&apos;", "'", ignoreCase = true)
    .replace("&#39;", "'", ignoreCase = true)
    .replace("&quot;", "\"", ignoreCase = true)
    .replace("&amp;", "&", ignoreCase = true)
    .replace("&lt;", "<", ignoreCase = true)
    .replace("&gt;", ">", ignoreCase = true)

internal fun parseQqSearchTrack(item: JsonObject): Track? {
    val mid = item.text("songmid").ifBlank { item.text("mid") }.trim()
    if (!QQ_MID_REGEX.matches(mid)) return null
    val title = decodeQqLyricEntities(item.text("songname").ifBlank { item.text("name") }).trim()
        .ifBlank { return null }
    val artists = item.arr("singer").orEmpty().mapNotNull {
        it.obj()?.text("name")?.let(::decodeQqLyricEntities)?.trim()
            ?.takeIf(String::isNotBlank)?.let(::Artist)
    }
    val albumObj = item.obj("album")
    val albumTitle = decodeQqLyricEntities(item.text("albumname").ifBlank { albumObj?.text("name").orEmpty() }).trim()
    val albumMid = item.text("albummid").ifBlank { albumObj?.text("mid").orEmpty() }.trim()
        .takeIf { QQ_MID_REGEX.matches(it) }
    val durationSec = item.long("interval").takeIf { it > 0L } ?: 0L
    val artwork = albumMid?.let {
        ArtworkRef.Reference("https://y.gtimg.cn/music/photo_new/T002R500x500M000$it.jpg")
    } ?: ArtworkRef.Missing
    return Track(
        id = TrackId(mid),
        sourceId = QqMusicProvider.SOURCE,
        title = title,
        artists = artists,
        album = albumTitle.takeIf(String::isNotBlank)?.let(::Album),
        duration = TrackDuration.ofMilliseconds(durationSec * 1_000L),
        artwork = artwork,
        playbackRef = PlaybackReference.Provider(QqMusicProvider.SOURCE, mid),
    )
}

private suspend fun <T> guarded(block: suspend () -> ProviderResult<T>): ProviderResult<T> = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    ProviderResult.Failure(ProviderFailure.Network(error.message))
}
