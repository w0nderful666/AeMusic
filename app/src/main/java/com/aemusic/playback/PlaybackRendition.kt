package com.aemusic.playback

import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.provider.ResolvedStream
import com.aemusic.provider.SourceSelectionEngine
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

private const val KEY_PREFIX = "ae2:"
private val encoder = Base64.getUrlEncoder().withoutPadding()

internal fun encodeCacheReference(reference: PlaybackReference.Provider): String =
    listOf(reference.sourceId.value, reference.mediaId, reference.partId.orEmpty())
        .joinToString(".") { encoder.encodeToString(it.toByteArray(Charsets.UTF_8)) }

internal fun decodeCacheReference(value: String): PlaybackReference.Provider? {
    val parts = value.split('.', limit = 3)
    if (parts.size != 3) return null
    return try {
        val (source, media, part) = parts.map { Base64.getUrlDecoder().decode(it).toString(Charsets.UTF_8) }
        PlaybackReference.Provider(MusicSourceId(source), media, part.takeIf(String::isNotEmpty))
    } catch (_: IllegalArgumentException) { null }
}

internal fun physicalCacheReference(key: String): PlaybackReference.Provider? =
    if (key.startsWith(KEY_PREFIX)) decodeCacheReference(key.substringAfter(KEY_PREFIX).substringBefore(':')) else null

internal fun renditionCacheKey(track: Track, stream: ResolvedStream): String {
    stream.cacheKey?.let { return it }
    stream.physicalCacheKey?.let { return it }
    val reference = track.playbackRef as? PlaybackReference.Provider ?: return stream.uri
    val fields = listOf(stream.codec, stream.mimeType, stream.qualityLabel).map { it.orEmpty().trim().lowercase(Locale.ROOT) }
    val identity = buildString {
        fields.forEach { append(it.length).append(':').append(it) }
        append(':').append(stream.bitrate ?: 0L)
        // Unknown-rate endpoints can return distinct files with identical labels. Never join their byte ranges.
        if ((stream.bitrate ?: 0L) <= 0) append(':').append(stream.uri)
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
    return KEY_PREFIX + encodeCacheReference(reference) + ":" + encoder.encodeToString(digest)
}

internal fun ResolvedStream.forCacheSource(actualTrack: Track): ResolvedStream =
    if (cacheKey != null || physicalCacheKey != null) this else copy(physicalCacheKey = renditionCacheKey(actualTrack, this))

internal val cachedRenditionOrder: Comparator<ResolvedStream> =
    compareBy<ResolvedStream> { SourceSelectionEngine.audioQualityBonus(it) }
        .thenBy { it.bitrate ?: 0L }
        .thenBy { it.cacheKey?.endsWith(":offline") == true }
        .thenBy { it.cacheKey }
