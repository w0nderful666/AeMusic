package com.aemusic.core.data

import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import kotlinx.serialization.Serializable
import java.text.Collator
import java.util.Locale

@Serializable
enum class PlaylistSortMode {
    Default,
    TitleAsc,
    ArtistAsc,
    TimeDesc,
    TimeAsc,
}

@Serializable
data class PlaylistVisitStat(
    val count: Int = 0,
    val lastVisitedAtMs: Long = 0L,
)

fun sortPlaylistTracks(
    tracks: List<Track>,
    mode: PlaylistSortMode,
    orgState: TrackOrganizationState,
    addedAtMsByKey: Map<TrackKey, Long> = emptyMap(),
): List<Track> {
    if (tracks.size <= 1 || mode == PlaylistSortMode.Default) return tracks
    val collator = Collator.getInstance(Locale.CHINA).apply {
        strength = Collator.PRIMARY
    }
    return when (mode) {
        PlaylistSortMode.Default -> tracks
        PlaylistSortMode.TitleAsc -> tracks.sortedWith { left, right ->
            collator.compare(left.effectiveTitle(orgState), right.effectiveTitle(orgState))
        }
        PlaylistSortMode.ArtistAsc -> tracks.sortedWith { left, right ->
            val leftArtist = left.artists.firstOrNull()?.name.orEmpty()
            val rightArtist = right.artists.firstOrNull()?.name.orEmpty()
            val artistCmp = collator.compare(leftArtist, rightArtist)
            if (artistCmp != 0) artistCmp
            else collator.compare(left.effectiveTitle(orgState), right.effectiveTitle(orgState))
        }
        PlaylistSortMode.TimeDesc -> tracks.withIndex().sortedWith(
            compareByDescending<IndexedValue<Track>> { addedAtMsByKey[it.value.key()] ?: Long.MIN_VALUE }
                .thenBy { it.index },
        ).map { it.value }
        PlaylistSortMode.TimeAsc -> tracks.withIndex().sortedWith(
            compareBy<IndexedValue<Track>> { addedAtMsByKey[it.value.key()] ?: Long.MAX_VALUE }
                .thenByDescending { it.index },
        ).map { it.value }
    }
}

fun <T> sortByFrequentVisits(
    items: List<T>,
    idSelector: (T) -> String,
    visits: Map<String, PlaylistVisitStat>,
): List<T> {
    if (items.size <= 1 || visits.isEmpty()) return items
    return items.withIndex().sortedWith { left, right ->
        val leftStat = visits[idSelector(left.value)]?.takeIf { it.count > 0 }
        val rightStat = visits[idSelector(right.value)]?.takeIf { it.count > 0 }
        when {
            leftStat != null && rightStat != null -> {
                val countCmp = rightStat.count.compareTo(leftStat.count)
                if (countCmp != 0) countCmp
                else {
                    val timeCmp = rightStat.lastVisitedAtMs.compareTo(leftStat.lastVisitedAtMs)
                    if (timeCmp != 0) timeCmp else left.index.compareTo(right.index)
                }
            }
            leftStat != null -> -1
            rightStat != null -> 1
            else -> left.index.compareTo(right.index)
        }
    }.map { it.value }
}

fun firstValidTrackArtwork(
    tracks: List<Track>,
    coverOverrides: Map<TrackKey, String>,
    orgState: TrackOrganizationState,
): ArtworkRef {
    for (track in tracks) {
        val artwork = track.effectiveArtwork(coverOverrides, orgState)
        if (artwork is ArtworkRef.Reference && artwork.key.isNotBlank()) return artwork
    }
    return ArtworkRef.Missing
}
