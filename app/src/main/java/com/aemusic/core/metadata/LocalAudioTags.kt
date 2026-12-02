package com.aemusic.core.metadata

import android.content.Context
import androidx.core.net.toUri
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

suspend fun localEmbeddedTags(context: Context, track: Track): EmbeddedAudioTags? = withContext(Dispatchers.IO) {
    val reference = track.playbackRef as? PlaybackReference.Local ?: return@withContext null
    try {
        context.contentResolver.openInputStream(reference.contentUri.toUri())?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (output.size() < 4 * 1024 * 1024) {
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                val tags = parseAudioTags(output.toByteArray())
                if (!tags.isPartial) return@withContext tags
            }
            parseAudioTags(output.toByteArray())
        }
    } catch (_: SecurityException) { null } catch (_: java.io.IOException) { null }
}

suspend fun localEmbeddedLyrics(context: Context, track: Track): String? =
    localEmbeddedTags(context, track)?.lyrics
