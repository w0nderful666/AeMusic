package com.aemusic.playback

import com.aemusic.core.database.TrackKey
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.provider.webdav.webDavTrackId

/** Recover only an exact playback identity when the catalogue has not yet loaded. */
internal fun cachedMemberReference(
    key: TrackKey,
    known: PlaybackReference?,
    complete: Set<PlaybackReference>,
): PlaybackReference.Provider? {
    if (known != null) return (known as? PlaybackReference.Provider)?.takeIf { it in complete }
    if (key.sourceId == "local" || key.trackId.isBlank()) return null
    val source = MusicSourceId(key.sourceId)
    if (key.sourceId == "webdav") {
        val scope = key.trackId.substringBefore(':')
        return complete.asSequence().filterIsInstance<PlaybackReference.Provider>().firstOrNull {
            it.sourceId == source && it.partId == scope && webDavTrackId(scope, it.mediaId) == key.trackId
        }
    }
    val ref = when {
        key.sourceId == "navidrome" -> {
            val scope = key.trackId.substringBefore(':', "")
            val id = key.trackId.substringAfter(':', "")
            if (scope.isEmpty() || id.isEmpty()) return null
            PlaybackReference.Provider(source, id, scope)
        }
        key.sourceId == "bilibili" && ':' in key.trackId -> {
            val id = key.trackId.substringBefore(':')
            val cid = key.trackId.substringAfter(':')
            if (id.isEmpty() || cid.isEmpty()) return null
            PlaybackReference.Provider(source, id, cid)
        }
        else -> PlaybackReference.Provider(source, key.trackId)
    }
    return ref.takeIf { it in complete }
}
