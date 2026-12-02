package com.aemusic.feature.common

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.core.net.toUri
import coil3.Image
import coil3.compose.asPainter
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import com.aemusic.core.data.LocalCoverOverrides
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.effectiveArtwork
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val artworkRequests = ArtworkRequestGate()
private val verifiedFiles = FileCoverHints(64)

@Composable
internal fun rememberTrackArtworkPainter(
    context: Context,
    track: Track,
    targetPx: Int = 360,
): Painter? {
    val overrides = LocalCoverOverrides.current
    val orgState = LocalTrackOrganization.current
    return rememberLocalArtworkPainter(context, track.effectiveArtwork(overrides, orgState), targetPx)
}

@Composable
internal fun rememberLocalArtworkPainter(
    context: Context,
    artwork: ArtworkRef,
    targetPx: Int = 360,
): Painter? {
    val reference = (artwork as? ArtworkRef.Reference)?.key?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val app = context.applicationContext
    val pixels = artworkDecodeSize(targetPx)
    return key(app, reference, pixels) {
        val loader = app.imageLoader
        val uri = remember(reference) { reference.toUri() }
        // WebDAV tag refreshes can replace a local file at the same path. Check its revision off the UI thread.
        val fileBacked = uri.scheme.equals("file", ignoreCase = true)
        val previewKey = remember(reference) {
            if (fileBacked) verifiedFiles[reference]?.let { MemoryCache.Key(it) }
            else MemoryCache.Key(artworkMemoryKey(reference))
        }
        val visible = remember(loader, previewKey) {
            mutableStateOf<Image?>(previewKey?.let { loader.memoryCache?.get(it)?.image })
        }
        LaunchedEffect(loader, reference, pixels) {
            val requestKey = if (fileBacked) {
                val revision = withContext(Dispatchers.IO) {
                    try {
                        uri.path?.let(::File)?.takeIf { it.isFile }?.let { it.lastModified() to it.length() }
                    } catch (_: SecurityException) {
                        null
                    }
                }
                val verified = verifiedFiles.record(reference, revision)
                if (verified == null) {
                    visible.value = null
                    return@LaunchedEffect
                }
                MemoryCache.Key(verified)
            } else requireNotNull(previewKey)
            if (requestKey != previewKey) visible.value = loader.memoryCache?.get(requestKey)?.image
            val request = ImageRequest.Builder(app)
                .data(uri)
                .size(pixels)
                .precision(Precision.INEXACT)
                .memoryCacheKey(requestKey)
                .build()
            artworkRequests.withCover(requestKey.key) {
                // A thumbnail can finish while the player is waiting its turn. Keep it even if the upgrade fails.
                loader.memoryCache?.get(requestKey)?.image?.let { visible.value = it }
                try {
                    (loader.execute(request) as? SuccessResult)?.image?.let { visible.value = it }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Keep any existing thumbnail when decoding fails on older or scoped-storage devices.
                }
            }
        }
        val image = visible.value
        remember(image, app) { image?.asPainter(app) }
    }
}

/** Only revision keys are retained here. Coil owns and evicts the actual images. */
internal class FileCoverHints(capacity: Int) {
    private val keys = object : LinkedHashMap<String, String>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > capacity
    }

    @Synchronized operator fun get(reference: String): String? = keys[reference]

    @Synchronized fun record(reference: String, revision: Pair<Long, Long>?): String? {
        if (revision == null) {
            keys.remove(reference)
            return null
        }
        return artworkMemoryKey(reference, revision).also { keys[reference] = it }
    }
}

/** Serialize decodes only for the same cover. Finished or cancelled requests leave no entries behind. */
internal class ArtworkRequestGate {
    private class Entry(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val active = mutableMapOf<String, Entry>()

    suspend fun withCover(key: String, load: suspend () -> Unit) {
        val entry = synchronized(active) { active.getOrPut(key) { Entry() }.also { it.users++ } }
        try {
            entry.mutex.withLock { load() }
        } finally {
            synchronized(active) {
                entry.users--
                if (entry.users == 0) active.remove(key)
            }
        }
    }
}

internal fun artworkDecodeSize(targetPx: Int): Int = when {
    targetPx <= 360 -> 360
    targetPx <= 512 -> 512
    else -> targetPx.coerceAtMost(1536)
}

internal fun artworkMemoryKey(reference: String, revision: Pair<Long, Long>? = null): String =
    if (revision == null) "ae/cover/$reference" else "ae/file/${revision.first}/${revision.second}/$reference"
