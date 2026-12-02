package com.aemusic.provider.webdav

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import com.aemusic.core.metadata.EmbeddedAudioTags
import com.aemusic.core.metadata.EmbeddedReplayGain
import com.aemusic.core.metadata.parseAudioTags
import com.aemusic.core.metadata.decodeNeteaseMetadata
import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.ResolvedStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

class WebDavMetadataRepository internal constructor(
    private val directory: File,
    private val resolve: suspend (Track) -> ResolvedStream?,
    private val client: OkHttpClient = metadataClient(),
    private val now: () -> Long = System::currentTimeMillis,
    private val encodeCover: (ByteArray) -> ByteArray? = { it },
    private val offlinePrefix: suspend (Track) -> ByteArray? = { null },
) {
    constructor(context: Context, provider: WebDavProvider, offlinePrefix: suspend (Track) -> ByteArray? = { null }) : this(
        File(context.applicationContext.filesDir, "webdav-tags"),
        { track ->
            val reference = track.playbackRef as? PlaybackReference.Provider
            if (reference == null) null else (provider.resolve(reference) as? ProviderResult.Success)?.value
        },
        encodeCover = ::encodeMetadataCover,
        offlinePrefix = offlinePrefix,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val slots = Semaphore(2)
    private val locks = Array(64) { Mutex() }
    private val diskLock = Any()

    suspend fun enrich(track: Track, fingerprint: String? = null, forceRefresh: Boolean = false): Track =
        withContext(Dispatchers.IO) {
            if (track.sourceId != WebDavProvider.SOURCE) return@withContext track
            val key = cacheKey(track)
            locks[Math.floorMod(key.hashCode(), locks.size)].withLock {
                val cached = read(key, fingerprint)
                val record = if (!forceRefresh && cached != null && fresh(cached, fingerprint)) cached else {
                    slots.withPermit { load(track, key, fingerprint) }
                }
                apply(track, key, record)
            }
        }

    suspend fun cached(track: Track, fingerprint: String? = null): Track = withContext(Dispatchers.IO) {
        if (track.sourceId != WebDavProvider.SOURCE) track else {
            val key = cacheKey(track)
            apply(track, key, read(key, fingerprint))
        }
    }

    suspend fun embeddedLyrics(track: Track): String? {
        enrich(track)
        return withContext(Dispatchers.IO) { read(cacheKey(track), null)?.lyrics?.takeIf(String::isNotBlank) }
    }

    suspend fun cachedTags(track: Track): EmbeddedAudioTags? = withContext(Dispatchers.IO) {
        read(cacheKey(track), null)?.takeUnless { it.failed }?.let {
            val rg = it.replayGainTrackDb?.let { db ->
                EmbeddedReplayGain(trackGainDb = db, trackPeak = it.replayGainTrackPeak)
            }
            EmbeddedAudioTags(
                title = it.title, artists = it.artists, album = it.album,
                durationMs = it.durationMs, lyrics = it.lyrics, isPartial = it.isPartial,
                neteaseComment = it.neteaseComment, replayGain = rg,
            )
        }
    }

    private suspend fun load(track: Track, key: String, fingerprint: String?): CachedTags? {
        val previous = read(key, fingerprint)
        return try {
            val localBytes = if (fingerprint == null) offlinePrefix(track) else null
            val bytes = localBytes ?: run {
                val stream = resolve(track) ?: throw IOException("Metadata stream unavailable")
                readAudioPrefix(client, stream, stopWhenTagsComplete = true)
            }
            val tags = parseAudioTags(bytes)
            val resolvedGain = tags.replayGain?.resolvedTrackGain()
            val artwork = tags.artwork?.takeIf { it.size <= MAX_PREFIX_BYTES }?.let(encodeCover)
                ?.takeIf { it.isNotEmpty() && it.size <= MAX_PREFIX_BYTES }
            val record = CachedTags(
                fingerprint = fingerprint?.take(512), checkedAtMs = now(),
                title = tags.title?.trim()?.take(1_024)?.takeIf(String::isNotBlank),
                artists = tags.artists.map(String::trim).filter(String::isNotBlank).distinct().take(20).map { it.take(256) },
                album = tags.album?.trim()?.take(1_024)?.takeIf(String::isNotBlank),
                durationMs = tags.durationMs?.takeIf { it > 0 },
                lyrics = tags.lyrics?.take(200_000)?.takeIf(String::isNotBlank),
                neteaseComment = tags.neteaseComment?.take(32_768),
                replayGainTrackDb = resolvedGain?.first,
                replayGainTrackPeak = resolvedGain?.second,
                hasArtwork = artwork != null, isPartial = tags.isPartial,
            )
            write(key, record, artwork)
            record
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            val record = previous?.copy(checkedAtMs = now(), failed = true)
                ?: CachedTags(fingerprint = fingerprint?.take(512), checkedAtMs = now(), failed = true)
            runCatching { write(key, record, null, keepArtwork = previous?.hasArtwork == true) }
            record
        }
    }

    private fun fresh(record: CachedTags, fingerprint: String?): Boolean {
        val age = (now() - record.checkedAtMs).coerceAtLeast(0)
        return if (record.failed) age < FAILURE_TTL_MS else fingerprint != null || age < POSITIVE_TTL_MS
    }

    private fun read(key: String, fingerprint: String?): CachedTags? = synchronized(diskLock) {
        val file = File(directory, "$key.json")
        if (!file.isFile || file.length() > MAX_RECORD_BYTES) return@synchronized null
        runCatching { json.decodeFromString<CachedTags>(file.readText()) }.getOrNull()
            ?.takeIf { it.version == CACHE_VERSION && (fingerprint == null || it.fingerprint == fingerprint.take(512)) }
    }

    private fun apply(track: Track, key: String, record: CachedTags?): Track {
        if (record == null) return track
        val cover = File(directory, "$key.cover")
        val netease = decodeNeteaseMetadata(record.neteaseComment)
        return track.copy(
            title = record.title ?: netease?.title ?: track.title,
            artists = record.artists.ifEmpty { netease?.artists.orEmpty() }.takeIf(List<String>::isNotEmpty)?.map(::Artist) ?: track.artists,
            album = (record.album ?: netease?.album)?.let(::Album) ?: track.album,
            duration = (record.durationMs ?: netease?.durationMs)?.let(TrackDuration::ofMilliseconds) ?: track.duration,
            artwork = if (record.hasArtwork && cover.isFile) ArtworkRef.Reference(cover.toURI().toString())
                else netease?.artworkUrl?.let(ArtworkRef::Reference) ?: track.artwork,
        )
    }

    private fun write(key: String, record: CachedTags, artwork: ByteArray?, keepArtwork: Boolean = false) = synchronized(diskLock) {
        check(directory.isDirectory || directory.mkdirs())
        val cover = File(directory, "$key.cover")
        if (artwork != null) atomicWrite(cover, artwork) else if (!keepArtwork) cover.delete()
        val bytes = json.encodeToString(record).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_RECORD_BYTES)
        atomicWrite(File(directory, "$key.json"), bytes)
        trim()
    }

    private fun trim() {
        val records = directory.listFiles { file -> file.extension == "json" }.orEmpty().sortedBy(File::lastModified)
        val recordKeys = records.mapTo(hashSetOf()) { it.nameWithoutExtension }
        directory.listFiles { file -> file.extension == "cover" && file.nameWithoutExtension !in recordKeys }
            .orEmpty().forEach(File::delete)
        var metadataBytes = records.sumOf(File::length)
        var artworkBytes = directory.listFiles { file -> file.extension == "cover" }.orEmpty().sumOf(File::length)
        for (record in records) {
            if (metadataBytes <= MAX_CACHE_METADATA_BYTES && artworkBytes <= MAX_CACHE_ARTWORK_BYTES) break
            val cover = File(directory, "${record.nameWithoutExtension}.cover")
            metadataBytes -= record.length()
            artworkBytes -= cover.length()
            record.delete()
            cover.delete()
        }
    }

    private fun cacheKey(track: Track): String = MessageDigest.getInstance("SHA-256")
        .digest("${track.sourceId.value.length}:${track.sourceId.value}${track.id.value}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val temporary = File(target.parentFile, target.name + ".part")
        try {
            temporary.writeBytes(bytes)
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
    }

    @Serializable
    private data class CachedTags(
        val version: Int = CACHE_VERSION,
        val fingerprint: String? = null,
        val checkedAtMs: Long,
        val failed: Boolean = false,
        val title: String? = null,
        val artists: List<String> = emptyList(),
        val album: String? = null,
        val durationMs: Long? = null,
        val lyrics: String? = null,
        val neteaseComment: String? = null,
        val replayGainTrackDb: Float? = null,
        val replayGainTrackPeak: Float? = null,
        val hasArtwork: Boolean = false,
        val isPartial: Boolean = false,
    )

    companion object {
        private const val CACHE_VERSION = 1
        private const val FAILURE_TTL_MS = 5 * 60_000L
        private const val POSITIVE_TTL_MS = 24 * 60 * 60_000L
        private const val MAX_RECORD_BYTES = 2 * 1_024 * 1_024
        private const val MAX_CACHE_METADATA_BYTES = 10 * 1_024 * 1_024L
        private const val MAX_CACHE_ARTWORK_BYTES = 50 * 1_024 * 1_024L
    }
}

internal const val MAX_PREFIX_BYTES = 4 * 1_024 * 1_024

internal suspend fun readAudioPrefix(
    client: OkHttpClient,
    stream: ResolvedStream,
    maxBytes: Int = MAX_PREFIX_BYTES,
    stopWhenTagsComplete: Boolean = false,
): ByteArray {
    require(maxBytes in 1..MAX_PREFIX_BYTES)
    var request = Request.Builder().url(stream.uri).apply {
        stream.headers.forEach { (name, value) -> header(name, value) }
    }.header("Range", "bytes=0-${maxBytes - 1}").header("Accept-Encoding", "identity").build()
    repeat(4) {
        val result = prefixResponse(client, request, maxBytes, stopWhenTagsComplete)
        if (result.bytes != null) return result.bytes
        val destination = result.redirect ?: throw IOException("Metadata redirect unavailable")
        require(request.url.isHttps.not() || destination.isHttps) { "Metadata redirect cannot downgrade HTTPS" }
        request = request.newBuilder().url(destination).apply {
            if (!sameOrigin(request.url, destination)) {
                removeHeader("Authorization")
                removeHeader("Cookie")
                removeHeader("Proxy-Authorization")
            }
        }.build()
    }
    throw IOException("Too many metadata redirects")
}

private data class PrefixResponse(val bytes: ByteArray? = null, val redirect: HttpUrl? = null)

private suspend fun prefixResponse(client: OkHttpClient, request: Request, maxBytes: Int, stopWhenTagsComplete: Boolean): PrefixResponse =
    suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            @Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("Audio metadata request failed"))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        val value = if (response.code in setOf(301, 302, 303, 307, 308)) {
                            PrefixResponse(redirect = response.header("Location")?.let(response.request.url::resolve))
                        } else {
                            if (response.code != 200 && response.code != 206) throw IOException("Audio metadata HTTP ${response.code}")
                            if (response.code == 206 && !response.header("Content-Range").orEmpty().startsWith("bytes 0-")) {
                                throw IOException("Invalid audio metadata range")
                            }
                            val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1_024))
                            val input = response.body.byteStream()
                            try {
                                val buffer = ByteArray(16 * 1_024)
                                var boundary = minOf(maxBytes, 64 * 1_024)
                                while (output.size() < maxBytes) {
                                    val count = input.read(buffer, 0, minOf(buffer.size, boundary - output.size()))
                                    if (count < 0) break
                                    if (count > 0) output.write(buffer, 0, count)
                                    if (output.size() == boundary) {
                                        if (stopWhenTagsComplete && !parseAudioTags(output.toByteArray()).isPartial) break
                                        boundary = minOf(maxBytes, boundary * 2)
                                    }
                                }
                            } finally {
                                call.cancel()
                                runCatching { input.close() }
                            }
                            PrefixResponse(bytes = output.toByteArray())
                        }
                        if (continuation.isActive) continuation.resume(value)
                    } catch (_: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(IOException("Audio metadata could not be read"))
                    }
                }
            }
        })
    }

private fun sameOrigin(first: HttpUrl, second: HttpUrl): Boolean =
    first.scheme == second.scheme && first.host == second.host && first.port == second.port

private fun metadataClient(): OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS)
    .followRedirects(false).followSslRedirects(false).build()

private fun encodeMetadataCover(bytes: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > 1_280 && sample < (1 shl 28)) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }) ?: return null
    var scaled: Bitmap? = null
    return try {
        val edge = max(decoded.width, decoded.height)
        val image = if (edge > 640) {
            decoded.scale((decoded.width * 640f / edge).roundToInt().coerceAtLeast(1),
                (decoded.height * 640f / edge).roundToInt().coerceAtLeast(1)).also { scaled = it }
        } else decoded
        val output = ByteArrayOutputStream()
        if (image.compress(Bitmap.CompressFormat.JPEG, 88, output)) output.toByteArray().takeIf { it.size <= 512 * 1_024 } else null
    } finally {
        scaled?.takeUnless { it === decoded }?.recycle()
        decoded.recycle()
    }
}
