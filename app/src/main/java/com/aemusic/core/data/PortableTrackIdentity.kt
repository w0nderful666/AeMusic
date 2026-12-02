package com.aemusic.core.data

import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import kotlinx.serialization.Serializable
import java.net.URLDecoder
import java.util.Locale

@Serializable
data class PortableTrackId(
    val source: String,
    val libraryScope: String? = null,
    val mediaId: String,
    val partId: String? = null,
    val isDeviceLocal: Boolean = false,
) {
    fun portableKey(): String = buildString {
        append(source)
        append(':')
        if (!libraryScope.isNullOrBlank()) {
            append(libraryScope)
            append(':')
        }
        append(mediaId)
        if (!partId.isNullOrBlank()) {
            append("#p=")
            append(partId)
        }
    }
}

fun toPortableTrackId(track: Track): PortableTrackId = when (val ref = track.playbackRef) {
    is PlaybackReference.Local -> PortableTrackId(
        source = "local",
        mediaId = "device-local:${track.id.value}",
        isDeviceLocal = true,
    )
    is PlaybackReference.Provider -> toPortableTrackId(track.key(), ref)
}

fun toPortableTrackId(key: TrackKey, ref: PlaybackReference.Provider? = null): PortableTrackId {
    val source = (ref?.sourceId?.value ?: key.sourceId).trim().lowercase(Locale.ROOT)
    val rawMediaId = ref?.mediaId ?: key.trackId
    val rawPartId = ref?.partId
    return when (source) {
        "webdav" -> {
            // Normalize WebDAV relative path encoding while preserving account scope cleanly.
            val normalizedPath = normalizePortablePath(rawMediaId)
            val scope = rawPartId?.takeIf { it.isNotBlank() }
            PortableTrackId(source = "webdav", libraryScope = scope, mediaId = normalizedPath)
        }
        "navidrome" -> {
            val scope = rawPartId?.takeIf { it.isNotBlank() }
            PortableTrackId(source = "navidrome", libraryScope = scope, mediaId = rawMediaId.trim())
        }
        "bilibili" -> {
            PortableTrackId(
                source = "bilibili",
                mediaId = rawMediaId.trim(),
                partId = rawPartId?.takeIf { it.isNotBlank() },
            )
        }
        else -> PortableTrackId(source = source, mediaId = rawMediaId.trim(), partId = rawPartId?.takeIf { it.isNotBlank() })
    }
}

internal fun normalizePortablePath(raw: String): String {
    val decoded = runCatching {
        URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(raw)
    val collapsed = decoded.trim()
        .replace('\\', '/')
        .replace(Regex("/+"), "/")
    return if (collapsed.startsWith('/')) collapsed else "/$collapsed"
}

data class OrganizationImportPreview(
    val incomingAliasesCount: Int,
    val newAliasesCount: Int,
    val incomingMergeGroupsCount: Int,
    val newMergeGroupsCount: Int,
    val incomingTrimsCount: Int,
    val deviceLocalReferencesCount: Int,
    val potentialConflicts: List<String>,
) {
    val hasChanges: Boolean
        get() = incomingAliasesCount > 0 || incomingMergeGroupsCount > 0 || incomingTrimsCount > 0
}

fun previewOrganizationImport(
    current: TrackOrganizationState,
    incoming: TrackOrganizationBackup,
): OrganizationImportPreview {
    val newAliases = incoming.aliases.count { (k, v) ->
        current.aliases[k]?.displayTitle != v.displayTitle
    }
    val currentGroupSignatures = current.mergeGroups.map { it.memberKeys.toSet() }.toSet()
    val newGroups = incoming.mergeGroups.count { group ->
        group.memberKeys.size >= 2 && group.memberKeys.toSet() !in currentGroupSignatures
    }
    var localRefs = 0
    val conflicts = mutableListOf<String>()

    incoming.mergeGroups.forEach { group ->
        val localCount = group.memberKeys.count { it.startsWith("local:") }
        localRefs += localCount
        group.memberKeys.forEach { memberKey ->
            val existing = current.groupByMemberKey[memberKey]
            if (existing != null && existing.id != group.id && existing.memberKeys.toSet() != group.memberKeys.toSet()) {
                conflicts += memberKey
            }
        }
    }
    localRefs += incoming.aliases.keys.count { it.startsWith("local:") }
    localRefs += incoming.trackTrims.keys.count { it.startsWith("local:") }

    return OrganizationImportPreview(
        incomingAliasesCount = incoming.aliases.size,
        newAliasesCount = newAliases,
        incomingMergeGroupsCount = incoming.mergeGroups.count { it.memberKeys.size >= 2 },
        newMergeGroupsCount = newGroups,
        incomingTrimsCount = incoming.trackTrims.size,
        deviceLocalReferencesCount = localRefs,
        potentialConflicts = conflicts.distinct(),
    )
}
