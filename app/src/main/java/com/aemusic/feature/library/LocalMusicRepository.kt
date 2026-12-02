package com.aemusic.feature.library

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.core.model.PlaybackReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface LocalMusicRepository {
    suspend fun tracks(): List<Track>
    suspend fun trackAddedTimes(): Map<com.aemusic.core.database.TrackKey, Long> = emptyMap()
}

class MediaStoreLocalMusicRepository(private val context: Context) : LocalMusicRepository {
    override suspend fun trackAddedTimes(): Map<com.aemusic.core.database.TrackKey, Long> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val result = HashMap<com.aemusic.core.database.TrackKey, Long>()
        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID).takeIf { it >= 0 } ?: return@use
            val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED).takeIf { it >= 0 } ?: return@use
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val addedSec = cursor.getLong(dateCol)
                if (addedSec > 0L) {
                    result[com.aemusic.core.database.TrackKey(MusicSourceId.Local.value, id.toString())] = addedSec * 1_000L
                }
            }
        }
        result
    }
    override suspend fun tracks(): List<Track> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
        )
        val result = mutableListOf<Track>()
        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndex(MediaStore.Audio.Media._ID).takeIf { it >= 0 } ?: return@use
            val titleColumn = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val albumColumn = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val albumIdColumn = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
            val durationColumn = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val albumId = if (albumIdColumn >= 0) cursor.getLong(albumIdColumn) else -1L
                val title = (if (titleColumn >= 0) cursor.getString(titleColumn) else null).orEmpty().ifBlank { "Unknown title" }
                val artist = (if (artistColumn >= 0) cursor.getString(artistColumn) else null).orEmpty()
                    .takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }
                val album = (if (albumColumn >= 0) cursor.getString(albumColumn) else null).orEmpty()
                    .takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }
                val durationMs = if (durationColumn >= 0) cursor.getLong(durationColumn).coerceAtLeast(0L) else 0L
                result += Track(
                    id = TrackId(id.toString()),
                    sourceId = MusicSourceId.Local,
                    title = title,
                    artists = artist?.let { listOf(Artist(it)) }.orEmpty(),
                    album = album?.let(::Album),
                    duration = TrackDuration.ofMilliseconds(durationMs),
                    artwork = if (albumId > 0) ArtworkRef.Reference("content://media/external/audio/albumart/$albumId") else ArtworkRef.Missing,
                    playbackRef = PlaybackReference.Local(ContentUris.withAppendedId(collection, id).toString()),
                )
            }
        }
        result
    }
}
