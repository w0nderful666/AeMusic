package com.aemusic.provider.custom

import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.core.network.readTextWithinLimit
import com.aemusic.core.updates.CustomSourceConfig
import com.aemusic.core.updates.SourceEndpoint
import com.aemusic.core.updates.sourcesJson
import com.aemusic.core.updates.validateSource
import com.aemusic.provider.ProviderCapabilities
import com.aemusic.provider.ProviderDescriptor
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.ResolvedStream
import com.aemusic.provider.SearchProvider
import com.aemusic.provider.StreamProvider
import com.aemusic.provider.normalizeExpiryEpochMs
import com.aemusic.provider.normalizeSearchQuery
import com.aemusic.provider.searchTrackPages
import com.aemusic.provider.SearchTrackPage
import com.aemusic.provider.StreamQuality
import com.aemusic.provider.lyrics.LyricsCandidate
import com.aemusic.provider.lyrics.LyricsSource
import com.aemusic.provider.lyrics.lyricsMatchScore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.booleanOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** HTTP capabilities have their own stable namespace and never inherit native platform cookies. */
class CustomSourceProvider(
    val config: CustomSourceConfig,
    private val token: () -> String? = { null },
    private val client: OkHttpClient = sourceHttpClient,
) : SearchProvider, StreamProvider {
    init { validateSource(config) }
    override val descriptor = ProviderDescriptor(
        MusicSourceId("custom:" + config.id), config.name,
        ProviderCapabilities(config.search != null, config.resolve != null, false),
    )

    override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> {
        val endpoint = config.search ?: return ProviderResult.Success(emptyList())
        val term = normalizeSearchQuery(query)
        if (term.isBlank()) return ProviderResult.Success(emptyList())
        return searchTrackPages(limit) { page, _ ->
            try {
                val response = request(endpoint, variables(query = term, page = page + 1))
                val rows = sourceField(response, config.fields.items) as? JsonArray
                    ?: throw IllegalArgumentException("Search result list missing")
                val parsed = rows.mapNotNull { row -> parseTrack(row) }
                require(rows.isEmpty() || parsed.isNotEmpty()) { "Search item metadata missing" }
                val hasMore = (sourceField(response, config.fields.hasMore) as? JsonPrimitive)?.booleanOrNull
                    ?: (rows.size >= 20)
                ProviderResult.Success(SearchTrackPage(parsed, hasMore))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ProviderResult.Failure(sourceFailure(error))
            }
        }
    }

    override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> {
        val endpoint = config.resolve ?: return ProviderResult.Failure(ProviderFailure.Unavailable("No playback endpoint"))
        return try {
            val requested = if (quality.name in config.qualities) quality.name else config.qualities.firstOrNull() ?: "Auto"
            val response = request(endpoint, variables(id = reference.mediaId, partId = reference.partId.orEmpty(), quality = requested))
            val body = sourceField(response, config.fields.stream) ?: throw IllegalArgumentException("Stream response missing")
            val url = validMediaUrl(sourceString(body, config.fields.streamUrl)) ?: throw IllegalArgumentException("Stream URL missing")
            val fallback = (sourceField(body, config.fields.fallbackUrls) as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::validMediaUrl) }.distinct()
            val mediaHeaders = (sourceField(body, "headers") as? JsonObject).orEmpty().mapNotNull { (key, value) ->
                val content = (value as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (key.lowercase() in setOf("host", "content-length", "connection") || '\r' in content || '\n' in content) null else key to content
            }.toMap()
            ProviderResult.Success(ResolvedStream(
                uri = url,
                headers = mediaHeaders,
                fallbackUris = fallback,
                expiresAtEpochMs = normalizeExpiryEpochMs(sourceLong(body, config.fields.expiresAt)),
                bitrate = sourceLong(body, config.fields.bitrate),
                mimeType = sourceString(body, config.fields.mimeType).takeIf(String::isNotBlank),
                codec = sourceString(body, config.fields.codec).takeIf(String::isNotBlank),
                qualityLabel = sourceString(body, config.fields.quality).ifBlank { config.name },
            ))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ProviderResult.Failure(sourceFailure(error))
        }
    }

    suspend fun lyrics(track: Track, query: String): List<LyricsCandidate> {
        val endpoint = config.lyrics ?: return emptyList()
        val response = request(endpoint, variables(
            query = query, id = track.id.value, title = track.title,
            artist = track.artists.joinToString { it.name },
        ))
        val text = sourceString(response, config.fields.lyrics).take(100_000).takeIf(String::isNotBlank) ?: return emptyList()
        val title = sourceString(response, config.fields.lyricsTitle)
        val artistField = sourceField(response, config.fields.lyricsArtist)
        val artists = if (artistField is JsonArray) artistField.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            else listOfNotNull((artistField as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank))
        val album = sourceString(response, config.fields.lyricsAlbum).takeIf(String::isNotBlank)
        val duration = sourceLong(response, config.fields.lyricsDurationMs)
        return listOf(LyricsCandidate(
            id = "custom:${config.id}:${track.sourceId.value}:${track.id.value}",
            title = title.ifBlank { config.name }, artist = artists.joinToString(),
            text = text, source = LyricsSource.Custom, album = album,
            durationMs = duration, matchScore = lyricsMatchScore(track, title, artists, album, duration),
        ))
    }

    private fun parseTrack(row: JsonElement): Track? {
        val id = sourceString(row, config.fields.id).takeIf(String::isNotBlank) ?: return null
        val title = sourceString(row, config.fields.title).takeIf(String::isNotBlank) ?: return null
        val artist = sourceField(row, config.fields.artist)
        val artists = if (artist is JsonArray) artist.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.map(::Artist)
        else listOfNotNull((artist as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)?.let(::Artist))
        return Track(
            TrackId(id), descriptor.id, title, artists,
            sourceString(row, config.fields.album).takeIf(String::isNotBlank)?.let(::Album),
            TrackDuration.ofMilliseconds(sourceLong(row, config.fields.durationMs) ?: 0),
            validMediaUrl(sourceString(row, config.fields.artwork))?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing,
            PlaybackReference.Provider(descriptor.id, id, sourceString(row, config.fields.partId).takeIf(String::isNotBlank)),
        )
    }

    private suspend fun request(endpoint: SourceEndpoint, variables: Map<String, String>): JsonElement {
        val expanded = expandSourceTemplate(endpoint.url, variables, encoded = true)
        val url = config.baseUrl.toHttpUrl().resolve(expanded) ?: throw IOException("Invalid endpoint")
        val fields = endpoint.parameters.mapValues { expandSourceTemplate(it.value, variables) }
        val builder = Request.Builder()
        when (endpoint.method) {
            "POST_FORM" -> builder.url(url).post(FormBody.Builder().apply { fields.forEach { (key, value) -> add(key, value) } }.build())
            "POST_JSON" -> {
                val body = JsonObject(fields.mapValues { JsonPrimitive(it.value) }).toString()
                builder.url(url).post(body.toRequestBody("application/json".toMediaType()))
            }
            else -> builder.url(url.newBuilder().apply { fields.forEach { (key, value) -> addQueryParameter(key, value) } }.build())
        }
        endpoint.headers.forEach { (key, value) -> builder.header(key, value) }
        token()?.takeIf(String::isNotBlank)?.let { builder.header(config.tokenHeader, config.tokenPrefix + it) }
        return sourceHttpJson(client, builder.build())
    }

    private fun variables(query: String = "", page: Int = 1, id: String = "", partId: String = "", quality: String = "Auto", title: String = "", artist: String = "") =
        mapOf("query" to query, "page" to page.toString(), "pageSize" to "20", "limit" to "20", "id" to id, "partId" to partId, "quality" to quality, "title" to title, "artist" to artist)
}

internal val sourceHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS)
    .followRedirects(false).build()

internal class SourceHttpException(val status: Int) : IOException("HTTP $status")

internal suspend fun sourceHttpJson(client: OkHttpClient, request: Request): JsonElement = suspendCancellableCoroutine { continuation ->
    val call = client.newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) {
            try {
                val value = response.use {
                    if (!it.isSuccessful) throw SourceHttpException(it.code)
                    sourcesJson.parseToJsonElement(it.body.readTextWithinLimit(512_000))
                }
                if (continuation.isActive) continuation.resume(value)
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    })
}

internal fun sourceFailure(error: Exception): ProviderFailure = when (error) {
    is SourceHttpException -> when (error.status) {
        401, 403 -> ProviderFailure.Authentication("Source authentication failed")
        412, 429 -> ProviderFailure.RateLimited("Source rate limited")
        in 500..599 -> ProviderFailure.Unavailable("Source service unavailable")
        else -> ProviderFailure.Network("Source HTTP request failed")
    }
    is IllegalArgumentException -> ProviderFailure.Parse("Source response does not match its configuration")
    else -> ProviderFailure.Network("Source request failed")
}

internal fun sourceField(root: JsonElement, path: String): JsonElement? {
    if (path.isEmpty() || path == "$") return root
    if (path.length > 256 || !path.matches(Regex("[A-Za-z0-9_.\\[\\]$-]+"))) return null
    val parts = path.removePrefix("$.").replace(Regex("\\[(\\d+)]"), ".$1").split('.').filter(String::isNotEmpty)
    if (parts.size > 16) return null
    return parts.fold(root as JsonElement?) { value, part ->
        when (value) {
            is JsonObject -> value[part]
            is JsonArray -> part.toIntOrNull()?.let(value::getOrNull)
            else -> null
        }
    }
}

internal fun sourceString(root: JsonElement, path: String): String = (sourceField(root, path) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun sourceLong(root: JsonElement, path: String): Long? = (sourceField(root, path) as? JsonPrimitive)?.longOrNull

internal fun expandSourceTemplate(template: String, variables: Map<String, String>, encoded: Boolean = false): String =
    Regex("\\{([A-Za-z]+)}").replace(template) { match ->
        val value = variables[match.groupValues[1]] ?: throw IllegalArgumentException("Unknown template variable")
        if (encoded) URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20") else value
    }

private fun validMediaUrl(value: String): String? = runCatching {
    value.takeIf(String::isNotBlank)?.toHttpUrl()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString()
}.getOrNull()

