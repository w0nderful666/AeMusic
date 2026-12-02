package com.aemusic.provider.navidrome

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
import com.aemusic.provider.bool
import com.aemusic.provider.int
import com.aemusic.provider.long
import com.aemusic.provider.obj
import com.aemusic.provider.searchTrackPages
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.text
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest
import java.security.SecureRandom

data class NavidromeConfig(val serverUrl: String, val username: String, val password: String) {
    override fun toString() = "NavidromeConfig(redacted)"
}

class NavidromeProvider(
    private val http: AeNetworkClient,
    private val config: () -> NavidromeConfig?,
) : SearchProvider, StreamProvider {
    override val descriptor = ProviderDescriptor(SOURCE, "Navidrome", ProviderCapabilities(true, true, false))

    override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> = guarded {
        val term = normalizeSearchQuery(query)
        if (term.isBlank()) return@guarded ProviderResult.Success(emptyList())
        val settings = config() ?: return@guarded ProviderResult.Failure(ProviderFailure.Authentication("Configure Navidrome in Cloud settings"))
        searchTrackPages(limit) { page, pageSize ->
            when (val result = response(settings, "search3", mapOf(
                "query" to term, "songCount" to pageSize.toString(), "songOffset" to (page * pageSize).toString(),
                "artistCount" to "0", "albumCount" to "0",
            ))) {
                is ProviderResult.Failure -> result
                is ProviderResult.Success -> {
                    val search = result.value.obj("searchResult3")
                        ?: return@searchTrackPages ProviderResult.Failure(ProviderFailure.Parse("Navidrome search response omitted searchResult3"))
                    val rows = search.arr("song").orEmpty()
                    val tracks = rows.mapNotNull { it.obj()?.let { song -> navidromeTrack(song, settings) } }
                    ProviderResult.Success(SearchTrackPage(tracks, rows.size >= pageSize))
                }
            }
        }
    }

    override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> = guarded {
        val settings = config() ?: return@guarded ProviderResult.Failure(ProviderFailure.Authentication("Configure Navidrome in Cloud settings"))
        if (reference.sourceId != SOURCE || reference.partId != navidromeAccountScope(settings)) {
            return@guarded ProviderResult.Failure(ProviderFailure.Authentication("Navidrome account changed; search this song again"))
        }
        when (val metadata = response(settings, "getSong", mapOf("id" to reference.mediaId))) {
            is ProviderResult.Failure -> metadata
            is ProviderResult.Success -> {
                val song = metadata.value.obj("song")
                    ?: return@guarded ProviderResult.Failure(ProviderFailure.Parse("Navidrome response omitted song"))
                val raw = quality == StreamQuality.Lossless
                val arguments = buildMap {
                    put("id", reference.mediaId)
                    if (raw) put("format", "raw")
                }
                ProviderResult.Success(ResolvedStream(
                    uri = navidromeUrl(settings, "stream", arguments).toString(),
                    headers = mapOf("Accept-Encoding" to "identity"),
                    mimeType = if (raw) song.text("contentType").takeIf(String::isNotBlank) else null,
                    codec = if (raw) song.text("suffix").takeIf(String::isNotBlank) else null,
                    bitrate = if (raw) song.long("bitRate").takeIf { it > 0 }?.times(1_000) else null,
                    qualityLabel = if (raw) "Original" else "Server default",
                ))
            }
        }
    }

    private suspend fun response(settings: NavidromeConfig, method: String, arguments: Map<String, String>): ProviderResult<JsonObject> =
        parseNavidromeResponse(http.getJson(navidromeUrl(settings, method, arguments).toString()))

    companion object {
        val SOURCE = MusicSourceId("navidrome")
    }
}

internal fun navidromeUrl(
    config: NavidromeConfig,
    method: String,
    arguments: Map<String, String> = emptyMap(),
    salt: String = ByteArray(12).also { SecureRandom().nextBytes(it) }.hex(),
): HttpUrl {
    require(method in setOf("search3", "getSong", "stream", "getCoverArt"))
    val base = navidromeBase(config)
    val token = MessageDigest.getInstance("MD5").digest((config.password + salt).toByteArray(Charsets.UTF_8)).hex()
    return base.newBuilder().addPathSegment("rest").addPathSegment("$method.view")
        .addQueryParameter("u", config.username).addQueryParameter("t", token).addQueryParameter("s", salt)
        .addQueryParameter("v", "1.16.1").addQueryParameter("c", "AeMusic").addQueryParameter("f", "json")
        .apply { arguments.forEach { (key, value) -> addQueryParameter(key, value) } }.build()
}

private fun navidromeBase(config: NavidromeConfig): HttpUrl {
    val base = config.serverUrl.trim().toHttpUrlOrNull()
    require(base != null && base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null) {
        "Navidrome requires an HTTP or HTTPS server root URL without embedded credentials, query or fragment"
    }
    require(config.username.isNotBlank() && config.password.isNotEmpty()) { "Navidrome credentials are incomplete" }
    return base
}

internal fun navidromeAccountScope(config: NavidromeConfig): String {
    val base = navidromeBase(config).toString().trimEnd('/')
    return MessageDigest.getInstance("SHA-256").digest((base + "\n" + config.username).toByteArray(Charsets.UTF_8)).hex().take(24)
}

internal fun parseNavidromeResponse(element: JsonElement): ProviderResult<JsonObject> {
    val envelope = element.obj()?.obj("subsonic-response")
        ?: return ProviderResult.Failure(ProviderFailure.Parse("Navidrome response omitted Subsonic envelope"))
    if (envelope.text("status") == "ok") return ProviderResult.Success(envelope)
    val code = envelope.obj("error")?.int("code")
    val detail = "Navidrome API error ${code ?: "unknown"}"
    return ProviderResult.Failure(when (code) {
        40, 41, 42, 43, 44, 50 -> ProviderFailure.Authentication(detail)
        70 -> ProviderFailure.Unavailable(detail)
        else -> ProviderFailure.Parse(detail)
    })
}

internal fun navidromeTrack(song: JsonObject, config: NavidromeConfig): Track? {
    if (song.bool("isDir") || song.bool("isVideo")) return null
    val id = song.text("id").takeIf(String::isNotBlank) ?: return null
    val title = song.text("title").takeIf(String::isNotBlank) ?: return null
    val scope = navidromeAccountScope(config)
    val cover = song.text("coverArt").takeIf(String::isNotBlank)?.let {
        ArtworkRef.Reference(navidromeUrl(config, "getCoverArt", mapOf("id" to it, "size" to "600")).toString())
    } ?: ArtworkRef.Missing
    return Track(
        TrackId("$scope:$id"), NavidromeProvider.SOURCE, title,
        listOfNotNull(song.text("artist").takeIf(String::isNotBlank)?.let(::Artist)),
        song.text("album").takeIf(String::isNotBlank)?.let(::Album),
        TrackDuration.ofMilliseconds(song.long("duration").coerceIn(0, Long.MAX_VALUE / 1_000) * 1_000),
        cover, PlaybackReference.Provider(NavidromeProvider.SOURCE, id, scope),
    )
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 0xff) }

private suspend fun <T> guarded(block: suspend () -> ProviderResult<T>): ProviderResult<T> = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: IllegalArgumentException) {
    ProviderResult.Failure(ProviderFailure.Authentication("Check Navidrome server URL and credentials"))
} catch (_: Exception) {
    ProviderResult.Failure(ProviderFailure.Network("Navidrome request failed"))
}
