package com.aemusic.provider.webdav

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.core.network.readTextWithinLimit
import com.aemusic.provider.ProviderCapabilities
import com.aemusic.provider.ProviderDescriptor
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.ResolvedStream
import com.aemusic.provider.StreamProvider
import com.aemusic.provider.StreamQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class WebDavConfig(val serverUrl: String, val username: String, val password: String, val musicPath: String = "") {
    override fun toString() = "WebDavConfig(redacted)"
}

data class WebDavEntry(
    val url: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long? = null,
    val contentType: String? = null,
    val track: Track? = null,
    val etag: String? = null,
    val modified: String? = null,
)

data class WebDavListing(
    val directoryUrl: String,
    val parentUrl: String?,
    val entries: List<WebDavEntry>,
    val isTruncated: Boolean = false,
)

class WebDavProvider(
    private val config: () -> WebDavConfig?,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val clockMs: () -> Long = System::currentTimeMillis,
) : StreamProvider {
    private data class CachedListing(val listing: WebDavListing, val savedAtEpochMs: Long)
    private val listingCache = ConcurrentHashMap<String, CachedListing>()

    override val descriptor = ProviderDescriptor(SOURCE, "WebDAV", ProviderCapabilities(false, true, false))

    fun peekCachedListing(folder: String? = null): WebDavListing? = try {
        val settings = config() ?: return null
        val root = webDavRoot(settings)
        val directory = if (folder == null) webDavMusicDirectory(settings) else webDavDirectory(root, folder)
        val key = "${webDavScope(settings)}:${directory}"
        listingCache[key]?.takeIf { clockMs() - it.savedAtEpochMs < LISTING_CACHE_TTL_MS }?.listing
    } catch (_: Exception) {
        null
    }

    fun clearListingCache() {
        listingCache.clear()
    }

    suspend fun list(folder: String? = null, forceRefresh: Boolean = false): Result<WebDavListing> = try {
        val settings = config() ?: throw IOException("Configure WebDAV in Cloud settings first")
        val root = webDavRoot(settings)
        val directory = if (folder == null) webDavMusicDirectory(settings) else webDavDirectory(root, folder)
        val cacheKey = "${webDavScope(settings)}:$directory"
        if (!forceRefresh) {
            listingCache[cacheKey]
                ?.takeIf { clockMs() - it.savedAtEpochMs < LISTING_CACHE_TTL_MS }
                ?.let { return Result.success(it.listing) }
        }
        val request = Request.Builder().url(directory)
            .apply { webDavHeaders(settings).forEach { (name, value) -> header(name, value) } }
            .header("Depth", "1")
            .method("PROPFIND", PROPFIND.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .build()
        val payload = requestText(request)
        val parsed = withContext(Dispatchers.Default) { parseWebDavListing(payload, settings, directory) }
        listingCache[cacheKey] = CachedListing(parsed, clockMs())
        Result.success(parsed)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(webDavFailure(error))
    }

    override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> = try {
        val settings = config() ?: throw IllegalArgumentException("Missing WebDAV configuration")
        if (reference.sourceId != SOURCE || reference.partId != webDavScope(settings)) {
            ProviderResult.Failure(ProviderFailure.Authentication("WebDAV configuration changed; open this song again"))
        } else {
            val root = webDavRoot(settings)
            val url = root.resolve(reference.mediaId)
            if (url == null || !webDavWithinRoot(root, url) || url.encodedPath.endsWith('/')) {
                ProviderResult.Failure(ProviderFailure.Unavailable("Invalid WebDAV song reference"))
            } else {
                ProviderResult.Success(ResolvedStream(
                    uri = url.toString(),
                    headers = webDavHeaders(settings) + ("Accept-Encoding" to "identity"),
                    mimeType = webDavAudioMime(url.pathSegments.last()),
                    qualityLabel = "Original file",
                ))
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalArgumentException) {
        ProviderResult.Failure(ProviderFailure.Authentication("Check WebDAV server configuration"))
    } catch (_: Exception) {
        ProviderResult.Failure(ProviderFailure.Network("WebDAV playback could not be prepared"))
    }

    private suspend fun requestText(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        if (response.code != 207) throw IOException("WebDAV HTTP ${response.code}")
                        val payload = response.body.readTextWithinLimit(MAX_XML_CHARS)
                        if (continuation.isActive) continuation.resume(payload)
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            }
        })
    }

    companion object {
        val SOURCE = MusicSourceId("webdav")
        internal const val MAX_XML_CHARS = 2_000_000
        internal const val LISTING_CACHE_TTL_MS = 5 * 60_000L
        private const val PROPFIND = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:displayname/><d:getcontenttype/><d:getcontentlength/><d:getetag/><d:getlastmodified/></d:prop></d:propfind>"""
    }
}

internal fun webDavHeaders(settings: WebDavConfig): Map<String, String> =
    if (settings.username.isBlank() && settings.password.isEmpty()) emptyMap()
    else mapOf("Authorization" to Credentials.basic(settings.username.trim(), settings.password))

internal fun webDavRoot(settings: WebDavConfig): HttpUrl {
    val url = settings.serverUrl.trim().toHttpUrlOrNull()
    require(url != null && url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
        "Use an HTTP or HTTPS WebDAV root without embedded credentials or query"
    }
    require(url.pathSegments.none { it == "." || it == ".." || '/' in it || '\\' in it }) { "Invalid WebDAV root path" }
    return if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
}

internal fun webDavScope(settings: WebDavConfig): String =
    webDavHash(webDavRoot(settings).toString() + "\n" + settings.username.trim()).take(24)

internal fun webDavWithinRoot(root: HttpUrl, candidate: HttpUrl): Boolean =
    candidate.scheme == root.scheme && candidate.host == root.host && candidate.port == root.port &&
        candidate.username.isEmpty() && candidate.password.isEmpty() && candidate.query == null && candidate.fragment == null &&
        candidate.encodedPath.startsWith(root.encodedPath) &&
        candidate.pathSegments.none { it == "." || it == ".." || '/' in it || '\\' in it }

internal fun webDavDirectory(root: HttpUrl, folder: String?): HttpUrl {
    val requested = if (folder == null) root else root.resolve(folder)
    require(requested != null && webDavWithinRoot(root, requested)) { "Folder is outside configured WebDAV root" }
    return if (requested.encodedPath.endsWith('/')) requested else requested.newBuilder().addPathSegment("").build()
}

fun webDavMusicDirectory(settings: WebDavConfig): HttpUrl {
    val root = webDavRoot(settings)
    val path = settings.musicPath.trim().trim('/')
    require(!path.contains("://") && '?' !in path && '#' !in path && '\\' !in path) { "Use a directory relative to the WebDAV root" }
    if (path.isEmpty()) return root
    require(path.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "Invalid WebDAV music directory" }
    return webDavDirectory(root, path)
}

internal fun webDavTrack(settings: WebDavConfig, url: HttpUrl, name: String): Track {
    val root = webDavRoot(settings)
    require(webDavWithinRoot(root, url))
    val relative = url.encodedPath.removePrefix(root.encodedPath)
    val title = name.substringBeforeLast('.', name).ifBlank { name }
    return Track(
        id = TrackId(webDavTrackId(webDavScope(settings), relative)),
        sourceId = WebDavProvider.SOURCE,
        title = title,
        artists = emptyList(),
        album = null,
        duration = TrackDuration.Zero,
        artwork = ArtworkRef.Missing,
        playbackRef = PlaybackReference.Provider(WebDavProvider.SOURCE, relative, webDavScope(settings)),
    )
}

internal fun webDavAudioMime(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
    "mp3", "mp2", "mpeg", "mpga" -> "audio/mpeg"
    "flac" -> "audio/flac"
    "m4a", "m4b", "alac" -> "audio/mp4"
    "aac" -> "audio/aac"
    "ogg", "oga", "opus" -> "audio/ogg"
    "wav", "wave" -> "audio/wav"
    "aif", "aiff", "aifc" -> "audio/aiff"
    "wma" -> "audio/x-ms-wma"
    else -> null
}

internal fun webDavTrackId(scope: String, relative: String): String = "$scope:${webDavHash(relative).take(32)}"

private fun webDavHash(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

private fun webDavFailure(error: Exception): IOException {
    val code = Regex("^WebDAV HTTP (\\d{3})$").matchEntire(error.message.orEmpty())?.groupValues?.get(1)
    val message = when {
        code == "401" || code == "403" -> "WebDAV access denied (HTTP $code). Check account and permissions."
        code != null -> "WebDAV request failed (HTTP $code)"
        error is IllegalArgumentException -> "Check the WebDAV server URL and selected folder"
        error.message == "Configure WebDAV in Cloud settings first" -> error.message
        else -> "Could not read WebDAV music. Check server, network and credentials."
    }
    return IOException(message)
}
