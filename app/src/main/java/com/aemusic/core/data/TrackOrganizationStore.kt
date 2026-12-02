package com.aemusic.core.data

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.PlayHistoryEntity
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class TrackAliasEntry(
    val displayTitle: String? = null,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class TrackMergeGroup(
    val id: String,
    val canonicalTitle: String? = null,
    val preferredMemberKey: String? = null,
    val memberKeys: List<String> = emptyList(),
    val memberLabels: Map<String, String> = emptyMap(),
    val updatedAtMs: Long = 0L,
)

@Serializable
data class TrackTrimSpec(
    val startMs: Long = 0L,
    val endMs: Long? = null,
    val updatedAtMs: Long = 0L,
) {
    val isActive: Boolean get() = startMs > 0L || endMs != null
}

@Serializable
data class TrackOrganizationBackup(
    val schemaVersion: Int = 1,
    val aliases: Map<String, TrackAliasEntry> = emptyMap(),
    val mergeGroups: List<TrackMergeGroup> = emptyList(),
    val playlistCovers: Map<String, String> = emptyMap(),
    val playlistOrder: List<String> = emptyList(),
    val dismissedSuggestions: Set<String> = emptySet(),
    val trackTrims: Map<String, TrackTrimSpec> = emptyMap(),
    val playlistAliases: Map<String, String> = emptyMap(),
    val playlistSortModes: Map<String, String> = emptyMap(),
    val playlistVisits: Map<String, PlaylistVisitStat> = emptyMap(),
)

data class TrackOrganizationState(
    val aliases: Map<String, TrackAliasEntry> = emptyMap(),
    val mergeGroups: List<TrackMergeGroup> = emptyList(),
    val playlistCovers: Map<String, String> = emptyMap(),
    val playlistOrder: List<String> = emptyList(),
    val dismissedSuggestions: Set<String> = emptySet(),
    val trackTrims: Map<String, TrackTrimSpec> = emptyMap(),
    val playlistAliases: Map<String, String> = emptyMap(),
    val playlistSortModes: Map<String, String> = emptyMap(),
    val playlistVisits: Map<String, PlaylistVisitStat> = emptyMap(),
) {
    fun playlistDisplayTitle(playlistId: String, fallback: String): String =
        playlistAliases[playlistId]?.takeIf(String::isNotBlank) ?: fallback

    fun sortModeFor(playlistId: String): PlaylistSortMode {
        val raw = playlistSortModes[playlistId] ?: return PlaylistSortMode.Default
        return PlaylistSortMode.entries.firstOrNull { it.name == raw } ?: PlaylistSortMode.Default
    }

    fun trimFor(key: TrackKey): TrackTrimSpec? = trackTrims[encodeTrackOrgKey(key)]?.takeIf { it.isActive }

    fun trimFor(track: Track): TrackTrimSpec? = trimFor(track.key())
    val groupByMemberKey: Map<String, TrackMergeGroup> = buildMap {
        mergeGroups.forEach { group ->
            group.memberKeys.forEach { key -> put(key, group) }
        }
    }

    fun groupFor(key: TrackKey): TrackMergeGroup? = groupByMemberKey[encodeTrackOrgKey(key)]

    fun groupFor(track: Track): TrackMergeGroup? = groupFor(track.key())

    fun siblingKeys(key: TrackKey): List<TrackKey> {
        val raw = encodeTrackOrgKey(key)
        val group = groupByMemberKey[raw] ?: return emptyList()
        return group.memberKeys.filter { it != raw }.mapNotNull(::decodeTrackOrgKey)
    }

    fun preferredLocalSiblingKey(key: TrackKey): TrackKey? {
        if (key.sourceId == "local") return null
        val raw = encodeTrackOrgKey(key)
        val group = groupByMemberKey[raw] ?: return null
        val preferred = group.preferredMemberKey?.let(::decodeTrackOrgKey)
        if (preferred != null && preferred.sourceId == "local") return preferred
        return group.memberKeys
            .asSequence()
            .filter { it != raw }
            .mapNotNull(::decodeTrackOrgKey)
            .firstOrNull { it.sourceId == "local" }
    }

    fun sortPlaylists(playlists: List<LocalPlaylist>): List<LocalPlaylist> {
        if (playlistOrder.isEmpty()) return playlists
        val rank = playlistOrder.withIndex().associate { it.value to it.index }
        return playlists.sortedWith(
            compareBy<LocalPlaylist> { rank[it.id] ?: Int.MAX_VALUE }
        )
    }
}

val LocalTrackOrganization = staticCompositionLocalOf { TrackOrganizationState() }

private const val MIN_TRIMMED_SPAN_MS = 3_000L

fun normalizeTrackTrim(
    startMs: Long,
    endMs: Long?,
    durationMs: Long? = null,
    nowMs: Long = System.currentTimeMillis(),
): TrackTrimSpec? {
    val cleanDuration = durationMs?.takeIf { it > 0L }
    var cleanStart = startMs.coerceAtLeast(0L)
    if (cleanDuration != null && cleanDuration > MIN_TRIMMED_SPAN_MS) {
        cleanStart = cleanStart.coerceAtMost(cleanDuration - MIN_TRIMMED_SPAN_MS)
    } else if (cleanDuration != null) {
        cleanStart = 0L
    }
    val rawEnd = endMs?.takeIf { it > 0L }
    val cleanEnd = if (rawEnd == null || (cleanDuration != null && rawEnd >= cleanDuration - 500L)) {
        null
    } else {
        val minEnd = cleanStart + MIN_TRIMMED_SPAN_MS
        if (cleanDuration != null) {
            if (minEnd >= cleanDuration - 500L) null else rawEnd.coerceIn(minEnd, cleanDuration)
        } else {
            rawEnd.coerceAtLeast(minEnd)
        }
    }
    if (cleanStart == 0L && cleanEnd == null) return null
    return TrackTrimSpec(startMs = cleanStart, endMs = cleanEnd, updatedAtMs = nowMs)
}

fun encodeTrackOrgKey(key: TrackKey): String = "${key.sourceId}:${key.trackId}"

fun decodeTrackOrgKey(raw: String): TrackKey? {
    val colon = raw.indexOf(':')
    if (colon <= 0 || colon >= raw.lastIndex) return null
    val sourceId = raw.substring(0, colon)
    val trackId = raw.substring(colon + 1)
    if (sourceId.isBlank() || trackId.isBlank()) return null
    return TrackKey(sourceId, trackId)
}

fun Track.effectiveTitle(state: TrackOrganizationState): String {
    val encoded = encodeTrackOrgKey(key())
    val custom = state.aliases[encoded]?.displayTitle?.takeIf(String::isNotBlank)
    if (custom != null) return custom
    val groupTitle = state.groupByMemberKey[encoded]?.canonicalTitle?.takeIf(String::isNotBlank)
    return groupTitle ?: title
}

fun Track.effectiveArtwork(
    overrides: Map<TrackKey, String>,
    orgState: TrackOrganizationState,
): ArtworkRef {
    overrides[key()]?.takeIf(String::isNotBlank)?.let { return ArtworkRef.Reference(it) }
    for (sibling in orgState.siblingKeys(key())) {
        overrides[sibling]?.takeIf(String::isNotBlank)?.let { return ArtworkRef.Reference(it) }
    }
    return artwork
}

data class MergedPlayHistoryResult(
    val mostPlayedTracks: List<Track>,
    val playCounts: Map<TrackKey, Long>,
)

fun aggregateMergedPlayHistory(
    history: List<PlayHistoryEntity>,
    tracksByKey: Map<TrackKey, Track>,
    state: TrackOrganizationState,
): MergedPlayHistoryResult {
    if (history.isEmpty()) return MergedPlayHistoryResult(emptyList(), emptyMap())

    val rawCounts = mutableMapOf<TrackKey, Long>()
    val bucketByGroup = mutableMapOf<String, MutableList<PlayHistoryEntity>>()
    val singletonEntries = mutableListOf<PlayHistoryEntity>()

    history.forEach { entity ->
        val key = TrackKey(entity.sourceId, entity.trackId)
        rawCounts[key] = entity.playCount
        val group = state.groupFor(key)
        if (group != null) {
            bucketByGroup.getOrPut(group.id) { mutableListOf() }.add(entity)
        } else {
            singletonEntries += entity
        }
    }

    val mergedCounts = rawCounts.toMutableMap()
    val rankedCandidates = mutableListOf<Pair<Track, Long>>()

    singletonEntries.forEach { entity ->
        val key = TrackKey(entity.sourceId, entity.trackId)
        val track = tracksByKey[key] ?: return@forEach
        rankedCandidates += track to entity.playCount
    }

    bucketByGroup.values.forEach { entries ->
        val firstKey = TrackKey(entries.first().sourceId, entries.first().trackId)
        val group = state.groupFor(firstKey) ?: return@forEach
        val totalCount = entries.sumOf { it.playCount }
        val preferred = group.preferredMemberKey?.let(::decodeTrackOrgKey)?.let(tracksByKey::get)
        val local = group.memberKeys.asSequence().mapNotNull(::decodeTrackOrgKey)
            .filter { it.sourceId == "local" }
            .mapNotNull(tracksByKey::get)
            .firstOrNull()
        val highestMember = entries.sortedByDescending { it.playCount }
            .mapNotNull { tracksByKey[TrackKey(it.sourceId, it.trackId)] }
            .firstOrNull()
        val representative = preferred ?: local ?: highestMember
        if (representative != null) {
            mergedCounts[representative.key()] = totalCount
            rankedCandidates += representative to totalCount
        }
        group.memberKeys.mapNotNull(::decodeTrackOrgKey).forEach { memberKey ->
            mergedCounts[memberKey] = totalCount
        }
    }

    val sortedTracks = rankedCandidates
        .sortedByDescending { it.second }
        .map { it.first }
        .distinctBy { it.key() }

    return MergedPlayHistoryResult(
        mostPlayedTracks = sortedTracks,
        playCounts = mergedCounts,
    )
}

internal fun applyMergeTracks(
    current: TrackOrganizationState,
    primary: Track,
    secondary: Track,
    nowMs: Long = System.currentTimeMillis(),
): Pair<TrackOrganizationState, TrackMergeGroup?> {
    val primaryKey = encodeTrackOrgKey(primary.key())
    val secondaryKey = encodeTrackOrgKey(secondary.key())
    if (primaryKey == secondaryKey) return current to null

    val existingPrimary = current.groupByMemberKey[primaryKey]
    val existingSecondary = current.groupByMemberKey[secondaryKey]
    val combinedMembers = buildList {
        existingPrimary?.memberKeys?.forEach(::add)
        existingSecondary?.memberKeys?.forEach(::add)
        add(primaryKey)
        add(secondaryKey)
    }.distinct()

    val combinedLabels = buildMap {
        existingPrimary?.memberLabels?.let(::putAll)
        existingSecondary?.memberLabels?.let(::putAll)
        put(primaryKey, formatMemberLabel(primary))
        put(secondaryKey, formatMemberLabel(secondary))
    }

    val localPreferred = combinedMembers.firstOrNull { decodeTrackOrgKey(it)?.sourceId == "local" }
    val preferred = localPreferred
        ?: existingPrimary?.preferredMemberKey?.takeIf { it in combinedMembers }
        ?: existingSecondary?.preferredMemberKey?.takeIf { it in combinedMembers }
        ?: primaryKey

    val canonicalTitle = existingPrimary?.canonicalTitle?.takeIf(String::isNotBlank)
        ?: existingSecondary?.canonicalTitle?.takeIf(String::isNotBlank)

    val group = TrackMergeGroup(
        id = existingPrimary?.id ?: existingSecondary?.id ?: UUID.randomUUID().toString(),
        canonicalTitle = canonicalTitle,
        preferredMemberKey = preferred,
        memberKeys = combinedMembers,
        memberLabels = combinedLabels,
        updatedAtMs = nowMs,
    )

    val removedIds = setOfNotNull(existingPrimary?.id, existingSecondary?.id)
    val nextGroups = current.mergeGroups.filterNot { it.id in removedIds } + group
    return current.copy(mergeGroups = nextGroups) to group
}

internal fun applyUnlinkMember(
    current: TrackOrganizationState,
    groupId: String,
    memberKey: String,
    nowMs: Long = System.currentTimeMillis(),
): TrackOrganizationState {
    val target = current.mergeGroups.firstOrNull { it.id == groupId } ?: return current
    val remaining = target.memberKeys.filter { it != memberKey }
    val nextGroups = if (remaining.size < 2) {
        current.mergeGroups.filterNot { it.id == groupId }
    } else {
        val nextPreferred = target.preferredMemberKey?.takeIf { it in remaining }
            ?: remaining.firstOrNull { decodeTrackOrgKey(it)?.sourceId == "local" }
            ?: remaining.first()
        val updated = target.copy(
            memberKeys = remaining,
            memberLabels = target.memberLabels - memberKey,
            preferredMemberKey = nextPreferred,
            updatedAtMs = nowMs,
        )
        current.mergeGroups.map { if (it.id == groupId) updated else it }
    }
    return current.copy(mergeGroups = nextGroups)
}

internal fun applyMovePlaylistOrder(
    currentOrder: List<String>,
    currentIds: List<String>,
    playlistId: String,
    offset: Int,
): List<String> {
    if (playlistId !in currentIds) return currentOrder
    val merged = (currentOrder.filter { it in currentIds } + currentIds.filterNot { it in currentOrder }).toMutableList()
    val index = merged.indexOf(playlistId)
    if (index < 0) return merged
    val target = (index + offset).coerceIn(0, merged.lastIndex)
    if (target == index) return merged
    val item = merged.removeAt(index)
    merged.add(target, item)
    return merged
}

private fun formatMemberLabel(track: Track): String {
    val artist = track.artists.joinToString(", ") { it.name }.takeIf(String::isNotBlank)
    return listOfNotNull(track.title, artist, track.sourceId.value).joinToString(" · ")
}

class TrackOrganizationStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<TrackOrganizationState> = _state.asStateFlow()

    fun setDisplayTitle(track: Track, title: String) {
        val clean = title.trim()
        if (clean.isBlank()) {
            clearDisplayTitle(track)
            return
        }
        val key = encodeTrackOrgKey(track.key())
        updateState { current ->
            val nextAliases = current.aliases + (key to TrackAliasEntry(clean, System.currentTimeMillis()))
            val group = current.groupByMemberKey[key]
            val nextGroups = if (group != null) {
                current.mergeGroups.map {
                    if (it.id == group.id) it.copy(canonicalTitle = clean, updatedAtMs = System.currentTimeMillis()) else it
                }
            } else current.mergeGroups
            current.copy(aliases = nextAliases, mergeGroups = nextGroups)
        }
    }

    fun clearDisplayTitle(track: Track) {
        val key = encodeTrackOrgKey(track.key())
        updateState { current ->
            current.copy(aliases = current.aliases - key)
        }
    }

    fun clearDisplayTitleByKey(encodedKey: String) {
        updateState { current ->
            current.copy(aliases = current.aliases - encodedKey)
        }
    }

    fun setDisplayTitleByKey(encodedKey: String, title: String) {
        val clean = title.trim()
        if (clean.isBlank()) {
            clearDisplayTitleByKey(encodedKey)
            return
        }
        updateState { current ->
            current.copy(aliases = current.aliases + (encodedKey to TrackAliasEntry(clean, System.currentTimeMillis())))
        }
    }

    fun mergeTracks(primary: Track, secondary: Track): TrackMergeGroup? {
        var created: TrackMergeGroup? = null
        updateState { current ->
            val (next, group) = applyMergeTracks(current, primary, secondary)
            created = group
            next
        }
        return created
    }

    fun mergeTrackGroup(tracks: List<Track>): TrackMergeGroup? {
        if (tracks.size < 2) return null
        var created: TrackMergeGroup? = null
        updateState { current ->
            var working = current
            val anchor = tracks.first()
            tracks.drop(1).forEach { member ->
                val (next, group) = applyMergeTracks(working, anchor, member)
                working = next
                if (group != null) created = group
            }
            working
        }
        return created
    }

    fun dismissSuggestion(signature: String) {
        val clean = signature.trim()
        if (clean.isBlank()) return
        updateState { current ->
            current.copy(dismissedSuggestions = current.dismissedSuggestions + clean)
        }
    }

    fun clearDismissedSuggestions() {
        updateState { current ->
            current.copy(dismissedSuggestions = emptySet())
        }
    }

    fun setTrackTrim(track: Track, startMs: Long, endMs: Long?, durationMs: Long? = track.duration.milliseconds.takeIf { it > 0L }) {
        val key = encodeTrackOrgKey(track.key())
        val normalized = normalizeTrackTrim(startMs, endMs, durationMs)
        updateState { current ->
            val nextTrims = if (normalized == null) current.trackTrims - key else current.trackTrims + (key to normalized)
            current.copy(trackTrims = nextTrims)
        }
    }

    fun clearTrackTrim(track: Track) {
        clearTrackTrimByKey(encodeTrackOrgKey(track.key()))
    }

    fun clearTrackTrimByKey(encodedKey: String) {
        updateState { current ->
            current.copy(trackTrims = current.trackTrims - encodedKey)
        }
    }

    fun setPreferredMember(groupId: String, memberKey: String) {
        updateState { current ->
            val nextGroups = current.mergeGroups.map { group ->
                if (group.id == groupId && memberKey in group.memberKeys) {
                    group.copy(preferredMemberKey = memberKey, updatedAtMs = System.currentTimeMillis())
                } else group
            }
            current.copy(mergeGroups = nextGroups)
        }
    }

    fun setGroupCanonicalTitle(groupId: String, title: String?) {
        val clean = title?.trim()?.takeIf(String::isNotBlank)
        updateState { current ->
            val nextGroups = current.mergeGroups.map { group ->
                if (group.id == groupId) {
                    group.copy(canonicalTitle = clean, updatedAtMs = System.currentTimeMillis())
                } else group
            }
            current.copy(mergeGroups = nextGroups)
        }
    }

    fun unlinkMember(groupId: String, memberKey: String) {
        updateState { current -> applyUnlinkMember(current, groupId, memberKey) }
    }

    fun dissolveGroup(groupId: String) {
        updateState { current ->
            current.copy(mergeGroups = current.mergeGroups.filterNot { it.id == groupId })
        }
    }

    fun setPlaylistCover(playlistId: String, url: String) {
        val clean = normalizePlaylistCoverRef(url) ?: return
        updateState { current ->
            current.copy(playlistCovers = current.playlistCovers + (playlistId to clean))
        }
    }

    fun clearPlaylistCover(playlistId: String) {
        updateState { current ->
            current.copy(playlistCovers = current.playlistCovers - playlistId)
        }
    }

    fun setPlaylistAlias(playlistId: String, title: String?) {
        val clean = title?.trim()?.take(160)?.takeIf(String::isNotBlank)
        updateState { current ->
            val next = if (clean == null) current.playlistAliases - playlistId else current.playlistAliases + (playlistId to clean)
            current.copy(playlistAliases = next)
        }
    }

    fun setPlaylistSortMode(playlistId: String, mode: PlaylistSortMode) {
        updateState { current ->
            val next = if (mode == PlaylistSortMode.Default) {
                current.playlistSortModes - playlistId
            } else {
                current.playlistSortModes + (playlistId to mode.name)
            }
            current.copy(playlistSortModes = next)
        }
    }

    fun recordPlaylistVisit(playlistId: String, nowMs: Long = System.currentTimeMillis()) {
        val cleanId = playlistId.trim()
        if (cleanId.isBlank()) return
        updateState { current ->
            val prev = current.playlistVisits[cleanId]
            val updated = PlaylistVisitStat(
                count = (prev?.count ?: 0) + 1,
                lastVisitedAtMs = nowMs,
            )
            val merged = (current.playlistVisits + (cleanId to updated))
                .entries
                .sortedByDescending { it.value.lastVisitedAtMs }
                .take(500)
                .associate { it.key to it.value }
            current.copy(playlistVisits = merged)
        }
    }

    fun movePlaylist(playlistId: String, currentOrderedIds: List<String>, offset: Int) {
        updateState { current ->
            current.copy(playlistOrder = applyMovePlaylistOrder(current.playlistOrder, currentOrderedIds, playlistId, offset))
        }
    }

    fun pinPlaylist(playlistId: String, currentOrderedIds: List<String>) {
        updateState { current ->
            if (playlistId !in currentOrderedIds) return@updateState current
            val next = (listOf(playlistId) + current.playlistOrder.filter { it != playlistId && it in currentOrderedIds } +
                currentOrderedIds.filterNot { it == playlistId || it in current.playlistOrder })
            current.copy(playlistOrder = next)
        }
    }

    fun clearPlaylistCustomizations() {
        updateState { current ->
            current.copy(playlistCovers = emptyMap(), playlistOrder = emptyList(), playlistAliases = emptyMap())
        }
    }

    fun exportBackup(): TrackOrganizationBackup {
        val snapshot = _state.value
        return TrackOrganizationBackup(
            schemaVersion = 1,
            aliases = snapshot.aliases,
            mergeGroups = snapshot.mergeGroups,
            playlistCovers = snapshot.playlistCovers,
            playlistOrder = snapshot.playlistOrder,
            dismissedSuggestions = snapshot.dismissedSuggestions,
            trackTrims = snapshot.trackTrims,
            playlistAliases = snapshot.playlistAliases,
            playlistSortModes = snapshot.playlistSortModes,
            playlistVisits = snapshot.playlistVisits,
        )
    }

    fun importBackup(backup: TrackOrganizationBackup) {
        val normalizedTrims = backup.trackTrims.mapNotNull { (k, spec) ->
            normalizeTrackTrim(spec.startMs, spec.endMs, nowMs = spec.updatedAtMs)?.let { k to it }
        }.toMap()
        val normalized = TrackOrganizationState(
            aliases = backup.aliases,
            mergeGroups = backup.mergeGroups.filter { it.memberKeys.size >= 2 },
            playlistCovers = backup.playlistCovers.mapNotNull { (k, v) ->
                normalizePlaylistCoverRef(v)?.let { k to it }
            }.toMap(),
            playlistOrder = backup.playlistOrder.distinct(),
            dismissedSuggestions = backup.dismissedSuggestions,
            trackTrims = normalizedTrims,
            playlistAliases = backup.playlistAliases,
            playlistSortModes = backup.playlistSortModes,
            playlistVisits = backup.playlistVisits,
        )
        _state.value = normalized
        persist(normalized)
    }

    private fun updateState(transform: (TrackOrganizationState) -> TrackOrganizationState) {
        synchronized(this) {
            val next = transform(_state.value)
            _state.value = next
            persist(next)
        }
    }

    private fun persist(state: TrackOrganizationState) {
        val backup = TrackOrganizationBackup(
            schemaVersion = 1,
            aliases = state.aliases,
            mergeGroups = state.mergeGroups,
            playlistCovers = state.playlistCovers,
            playlistOrder = state.playlistOrder,
            dismissedSuggestions = state.dismissedSuggestions,
            trackTrims = state.trackTrims,
            playlistAliases = state.playlistAliases,
            playlistSortModes = state.playlistSortModes,
            playlistVisits = state.playlistVisits,
        )
        preferences.edit { putString(KEY_PAYLOAD, json.encodeToString(backup)) }
    }

    private fun loadState(): TrackOrganizationState {
        val raw = preferences.getString(KEY_PAYLOAD, null) ?: return TrackOrganizationState()
        return runCatching {
            val parsed = json.decodeFromString<TrackOrganizationBackup>(raw)
            val normalizedTrims = parsed.trackTrims.mapNotNull { (k, spec) ->
                normalizeTrackTrim(spec.startMs, spec.endMs, nowMs = spec.updatedAtMs)?.let { k to it }
            }.toMap()
            TrackOrganizationState(
                aliases = parsed.aliases,
                mergeGroups = parsed.mergeGroups.filter { it.memberKeys.size >= 2 },
                playlistCovers = parsed.playlistCovers.mapNotNull { (k, v) ->
                    normalizePlaylistCoverRef(v)?.let { k to it }
                }.toMap(),
                playlistOrder = parsed.playlistOrder.distinct(),
                dismissedSuggestions = parsed.dismissedSuggestions,
                trackTrims = normalizedTrims,
                playlistAliases = parsed.playlistAliases,
                playlistSortModes = parsed.playlistSortModes,
                playlistVisits = parsed.playlistVisits,
            )
        }.getOrDefault(TrackOrganizationState())
    }

    companion object {
        private const val PREFS_NAME = "track_organization_store"
        private const val KEY_PAYLOAD = "payload_json"
    }
}

internal fun normalizePlaylistCoverRef(raw: String): String? {
    normalizeCoverUrl(raw)?.let { return it }
    val trimmed = raw.trim()
    return trimmed.takeIf { it.startsWith("content://", ignoreCase = true) && it.length <= 2048 }
}
