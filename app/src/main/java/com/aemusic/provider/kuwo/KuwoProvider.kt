package com.aemusic.provider.kuwo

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
import com.aemusic.provider.StreamProvider
import com.aemusic.provider.StreamQuality
import com.aemusic.provider.SearchTrackPage
import com.aemusic.provider.searchTrackPages
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.arr
import com.aemusic.provider.long
import com.aemusic.provider.obj
import com.aemusic.provider.text
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import java.net.URLEncoder

class KuwoProvider(private val http: AeNetworkClient) : SearchProvider, StreamProvider {
    override val descriptor = ProviderDescriptor(SOURCE, "酷我音乐", ProviderCapabilities(true, true, false))

    override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> = guarded {
        val term = normalizeSearchQuery(query)
        if (term.isBlank()) return@guarded ProviderResult.Success(emptyList())
        val encoded = URLEncoder.encode(term, Charsets.UTF_8.name())
        searchTrackPages(limit) { page, pageSize ->
            val raw = http.getText(
                "https://search.kuwo.cn/r.s?all=$encoded&ft=music&itemset=web_2013&client=kt&pn=$page&rn=$pageSize&rformat=json&encoding=utf8",
                DESKTOP_HEADERS,
            )
            val root = parseKuwoSearchJson(http.json, raw).obj()
            val rows = root?.arr("abslist")
                ?: return@searchTrackPages ProviderResult.Failure(ProviderFailure.Parse("Kuwo search omitted result list"))
            val tracks = rows.mapNotNull(::parseKuwoSearchTrack)
            val total = root.long("TOTAL")
            ProviderResult.Success(SearchTrackPage(tracks, rows.size >= pageSize && (total == 0L || (page + 1) * pageSize < total)))
        }
    }

    override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> = guarded {
        val rid = reference.mediaId.removePrefix("MUSIC_").trim()
        val headers = DESKTOP_HEADERS + ("Referer" to "https://kuwo.cn/") + ("Accept-Encoding" to "identity")
        val encodedRid = URLEncoder.encode(rid, Charsets.UTF_8.name())
        val urlsToTry = when (quality) {
            StreamQuality.Auto, StreamQuality.High, StreamQuality.Lossless -> listOf(
                "MP3 320k" to "https://antiserver.kuwo.cn/anti.s?type=convert_url3&rid=$encodedRid&br=320kmp3",
                "MP3" to "http://antiserver.kuwo.cn/anti.s?type=convert_url3&rid=$encodedRid&format=mp3",
            )
            else -> listOf(
                "MP3" to "http://antiserver.kuwo.cn/anti.s?type=convert_url3&rid=$encodedRid&format=mp3",
            )
        }
        for ((qualityLabel, endpoint) in urlsToTry) {
            val raw = try {
                http.getText(endpoint, DESKTOP_HEADERS + ("Referer" to "https://kuwo.cn/"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            val streamUrl = runCatching { http.json.parseToJsonElement(raw).obj()?.text("url") }.getOrNull()
                ?.takeIf(String::isNotBlank) ?: raw.trim().takeIf { it.startsWith("http") }
                ?: continue
            val probe = try {
                http.probeMedia(streamUrl, headers)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (probe?.successful == true && isLikelyMedia(probe.contentType, probe.finalUrl)) {
                return@guarded ProviderResult.Success(
                    ResolvedStream(
                        uri = probe.finalUrl,
                        headers = headers,
                        expiresAtEpochMs = System.currentTimeMillis() + 60 * 60_000,
                        mimeType = probe.contentType ?: "audio/mpeg",
                        codec = "mp3",
                        qualityLabel = qualityLabel,
                    ),
                )
            }
        }
        ProviderResult.Failure(ProviderFailure.Unavailable("Kuwo media probe failed"))
    }

    companion object {
        val SOURCE = MusicSourceId("kuwo")
        val DESKTOP_HEADERS = mapOf("User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
    }
}

internal fun parseKuwoSearchTrack(element: JsonElement): Track? {
    val item = element.obj() ?: return null
    val rid = item.text("MUSICRID").removePrefix("MUSIC_").trim().takeIf(String::isNotBlank) ?: return null
    val title = item.text("SONGNAME").replace("&nbsp;", " ").ifBlank { return null }
    val artist = item.text("ARTIST").replace("&nbsp;", " ")
    val album = item.text("ALBUM").replace("&nbsp;", " ").takeIf(String::isNotBlank)
    val albumPicture = item.text("web_albumpic_short")
    val artistPicture = item.text("web_artistpic_short")
    val artwork = when {
        albumPicture.isNotBlank() -> "https://img1.kuwo.cn/star/albumcover/300/${albumPicture.removePrefix("120/").removePrefix("70/")}"
        artistPicture.isNotBlank() -> "https://img1.kuwo.cn/star/starheads/300/${artistPicture.removePrefix("120/").removePrefix("70/")}"
        else -> null
    }
    return Track(
        TrackId(rid), KuwoProvider.SOURCE, title,
        listOfNotNull(artist.takeIf(String::isNotBlank)?.let(::Artist)),
        album?.let(::Album), TrackDuration.ofMilliseconds(item.long("DURATION") * 1_000),
        artwork?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing, PlaybackReference.Provider(KuwoProvider.SOURCE, rid),
    )
}

private fun isLikelyMedia(type: String?, url: String): Boolean {
    val normalized = type.orEmpty().lowercase()
    if (normalized.startsWith("audio/") || normalized.contains("octet-stream")) return true
    if (normalized.contains("html") || normalized.contains("json") || normalized.startsWith("text/")) return false
    return url.substringBefore('?').lowercase().endsWith(".mp3")
}

private suspend fun <T> guarded(block: suspend () -> ProviderResult<T>): ProviderResult<T> = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    ProviderResult.Failure(ProviderFailure.Network(error.message))
}
