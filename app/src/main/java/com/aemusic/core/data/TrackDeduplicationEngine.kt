package com.aemusic.core.data

import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import kotlin.math.abs

enum class DuplicateConfidence { High, Medium }

data class DuplicateSuggestion(
    val signature: String,
    val primary: Track,
    val members: List<Track>,
    val confidence: DuplicateConfidence,
    val reasons: List<String>,
    val hasLocalSource: Boolean,
)

private data class PreparedTrack(
    val track: Track,
    val key: TrackKey,
    val encodedKey: String,
    val titleKeys: Set<String>,
    val coreTitle: String,
    val versionTags: Set<String>,
    val artists: Set<String>,
    val durationMs: Long,
)

private data class CompatiblePair(
    val leftIndex: Int,
    val rightIndex: Int,
    val confidence: DuplicateConfidence,
    val score: Int,
    val minDurationDeltaMs: Long?,
)

fun findDuplicateTrackSuggestions(
    tracks: List<Track>,
    orgState: TrackOrganizationState,
    maxGroups: Int = 50,
): List<DuplicateSuggestion> {
    if (tracks.size < 2 || maxGroups <= 0) return emptyList()

    val uniqueTracks = tracks.distinctBy(Track::key)
    val prepared = uniqueTracks.mapNotNull { prepareTrack(it) }
    if (prepared.size < 2) return emptyList()

    val buckets = linkedMapOf<String, MutableList<Int>>()
    prepared.forEachIndexed { idx, entry ->
        entry.titleKeys.forEach { titleKey ->
            buckets.getOrPut(titleKey) { mutableListOf() }.add(idx)
        }
    }

    val seenPairs = HashSet<Long>()
    val pairMap = HashMap<Long, CompatiblePair>()
    val compatiblePairs = mutableListOf<CompatiblePair>()

    for (indices in buckets.values) {
        if (indices.size < 2) continue
        for (i in 0 until indices.lastIndex) {
            val leftIdx = indices[i]
            val left = prepared[leftIdx]
            for (j in (i + 1) until indices.size) {
                val rightIdx = indices[j]
                val a = minOf(leftIdx, rightIdx)
                val b = maxOf(leftIdx, rightIdx)
                val pairCode = (a.toLong() shl 32) or (b.toLong() and 0xFFFF_FFFFL)
                if (!seenPairs.add(pairCode)) continue

                val right = prepared[rightIdx]
                // Skip pairs already linked in the same merge group.
                val leftGroup = orgState.groupByMemberKey[left.encodedKey]
                val rightGroup = orgState.groupByMemberKey[right.encodedKey]
                if (leftGroup != null && leftGroup.id == rightGroup?.id) continue

                val evaluated = evaluatePair(a, prepared[a], b, prepared[b]) ?: continue
                pairMap[pairCode] = evaluated
                compatiblePairs.add(evaluated)
            }
        }
    }

    if (compatiblePairs.isEmpty()) return emptyList()

    // Order strongest matches first so connected clusters preserve strict version & artist consistency.
    compatiblePairs.sortWith(
        compareBy<CompatiblePair> { if (it.confidence == DuplicateConfidence.High) 0 else 1 }
            .thenByDescending { it.score },
    )

    val clusterMembers = mutableListOf<MutableList<Int>>()
    val assignedCluster = IntArray(prepared.size) { -1 }

    for (pair in compatiblePairs) {
        val cLeft = assignedCluster[pair.leftIndex]
        val cRight = assignedCluster[pair.rightIndex]
        when {
            cLeft == -1 && cRight == -1 -> {
                val cid = clusterMembers.size
                clusterMembers.add(mutableListOf(pair.leftIndex, pair.rightIndex))
                assignedCluster[pair.leftIndex] = cid
                assignedCluster[pair.rightIndex] = cid
            }
            cLeft != -1 && cRight == -1 -> {
                val cluster = clusterMembers[cLeft]
                if (cluster.all { member -> hasPair(pairMap, member, pair.rightIndex) }) {
                    cluster.add(pair.rightIndex)
                    assignedCluster[pair.rightIndex] = cLeft
                }
            }
            cLeft == -1 && cRight != -1 -> {
                val cluster = clusterMembers[cRight]
                if (cluster.all { member -> hasPair(pairMap, member, pair.leftIndex) }) {
                    cluster.add(pair.leftIndex)
                    assignedCluster[pair.leftIndex] = cRight
                }
            }
            cLeft != cRight -> {
                val leftList = clusterMembers[cLeft]
                val rightList = clusterMembers[cRight]
                if (leftList.isNotEmpty() && rightList.isNotEmpty() &&
                    leftList.all { l -> rightList.all { r -> hasPair(pairMap, l, r) } }
                ) {
                    leftList.addAll(rightList)
                    rightList.forEach { assignedCluster[it] = cLeft }
                    rightList.clear()
                }
            }
        }
    }

    val suggestions = mutableListOf<DuplicateSuggestion>()
    for (cluster in clusterMembers) {
        if (cluster.size < 2) continue
        val sortedMembers = cluster.map { prepared[it] }
            .sortedWith(MEMBER_PRIORITY_ORDER)
        val memberTracks = sortedMembers.map { it.track }
        val signature = sortedMembers.map { it.encodedKey }.sorted().joinToString("|")
        if (signature in orgState.dismissedSuggestions) continue

        // Skip if all members already belong to the exact same existing merge group.
        val groupIds = sortedMembers.mapNotNull { orgState.groupByMemberKey[it.encodedKey]?.id }.toSet()
        if (groupIds.size == 1 && sortedMembers.all { orgState.groupByMemberKey[it.encodedKey]?.id in groupIds }) {
            continue
        }

        val clusterPairs = buildList {
            for (i in 0 until cluster.lastIndex) {
                for (j in (i + 1) until cluster.size) {
                    lookupPair(pairMap, cluster[i], cluster[j])?.let(::add)
                }
            }
        }
        if (clusterPairs.isEmpty()) continue

        val confidence = if (clusterPairs.all { it.confidence == DuplicateConfidence.High }) {
            DuplicateConfidence.High
        } else {
            DuplicateConfidence.Medium
        }
        val hasLocal = memberTracks.any { it.playbackRef is PlaybackReference.Local || it.sourceId.value == "local" }
        val reasons = buildReasons(sortedMembers, confidence, clusterPairs, hasLocal)
        suggestions += DuplicateSuggestion(
            signature = signature,
            primary = memberTracks.first(),
            members = memberTracks,
            confidence = confidence,
            reasons = reasons,
            hasLocalSource = hasLocal,
        )
    }

    return suggestions
        .sortedWith(
            compareBy<DuplicateSuggestion> { if (it.confidence == DuplicateConfidence.High) 0 else 1 }
                .thenByDescending { it.hasLocalSource }
                .thenByDescending { it.members.size }
                .thenBy { it.primary.title.lowercase() },
        )
        .take(maxGroups)
}

private fun hasPair(pairMap: Map<Long, CompatiblePair>, first: Int, second: Int): Boolean =
    lookupPair(pairMap, first, second) != null

private fun lookupPair(pairMap: Map<Long, CompatiblePair>, first: Int, second: Int): CompatiblePair? {
    val a = minOf(first, second)
    val b = maxOf(first, second)
    val code = (a.toLong() shl 32) or (b.toLong() and 0xFFFF_FFFFL)
    return pairMap[code]
}

private fun prepareTrack(track: Track): PreparedTrack? {
    val rawTitle = track.title.trim()
    if (rawTitle.isBlank()) return null
    val coreTitle = normalizeCoreTitle(rawTitle)
    val aliasKeys = buildSet {
        if (coreTitle.length >= 2) add(coreTitle)
        extractBracketAliases(rawTitle).forEach { alias ->
            val normalized = normalizeCoreTitle(alias)
            if (normalized.length >= 2) add(normalized)
        }
    }
    if (aliasKeys.isEmpty()) return null
    val key = track.key()
    return PreparedTrack(
        track = track,
        key = key,
        encodedKey = encodeTrackOrgKey(key),
        titleKeys = aliasKeys,
        coreTitle = coreTitle.ifBlank { aliasKeys.first() },
        versionTags = extractVersionMarkers("${track.title} ${track.album?.title.orEmpty()}"),
        artists = normalizeArtistTokens(track),
        durationMs = track.duration.milliseconds,
    )
}

private fun evaluatePair(
    leftIdx: Int,
    left: PreparedTrack,
    rightIdx: Int,
    right: PreparedTrack,
): CompatiblePair? {
    // Never auto-suggest merging across different versions (Studio vs Live / Remix / Instrumental / Cover).
    if (left.versionTags != right.versionTags) return null

    // Core titles must genuinely overlap cleanly.
    if (left.titleKeys.intersect(right.titleKeys).isEmpty()) return null

    val artistOverlap = hasArtistOverlap(left.artists, right.artists)
    val bothHaveArtists = left.artists.isNotEmpty() && right.artists.isNotEmpty()
    if (bothHaveArtists && !artistOverlap) return null

    val bothHaveDuration = left.durationMs > 0L && right.durationMs > 0L
    val durationDelta = if (bothHaveDuration) abs(left.durationMs - right.durationMs) else null
    if (durationDelta != null && durationDelta > MAX_TOLERABLE_DURATION_DIFF_MS) return null

    // Neither has a known artist and duration cannot verify identity.
    if (!artistOverlap && durationDelta == null) return null

    val isHighConfidence = artistOverlap && (durationDelta == null || durationDelta <= HIGH_CONFIDENCE_DURATION_DIFF_MS)
    val isMediumConfidence = !artistOverlap && durationDelta != null && durationDelta <= MEDIUM_CONFIDENCE_DURATION_DIFF_MS

    val confidence = when {
        isHighConfidence -> DuplicateConfidence.High
        isMediumConfidence -> DuplicateConfidence.Medium
        else -> return null
    }

    var score = if (left.coreTitle == right.coreTitle) 50 else 42
    if (artistOverlap) score += 35
    if (durationDelta != null) {
        score += when {
            durationDelta <= 1_500L -> 20
            durationDelta <= 3_500L -> 12
            else -> 5
        }
    }
    return CompatiblePair(leftIdx, rightIdx, confidence, score, durationDelta)
}

private fun buildReasons(
    members: List<PreparedTrack>,
    confidence: DuplicateConfidence,
    pairs: List<CompatiblePair>,
    hasLocal: Boolean,
): List<String> = buildList {
    if (hasLocal) add("包含本地高音质源")
    if (confidence == DuplicateConfidence.High) {
        add("歌名与艺人一致")
    } else {
        add("缺少部分艺人信息，请核对后再合并")
    }
    val maxDelta = pairs.mapNotNull { it.minDurationDeltaMs }.maxOrNull()
    if (maxDelta != null) {
        val seconds = maxDelta / 1000.0
        add(if (maxDelta <= 1_000L) "时长高度一致" else "时长差 %.1fs".format(seconds))
    }
    val sources = members.map { sourceTag(it.track.sourceId.value) }.distinct()
    if (sources.size >= 2) {
        add(sources.joinToString(" ↔ "))
    }
}

private fun sourceTag(sourceId: String): String = when (sourceId) {
    "local" -> "本地"
    "netease" -> "网易云"
    "qq" -> "QQ音乐"
    "migu" -> "咪咕"
    "bilibili" -> "B站"
    "kuwo" -> "酷我"
    "webdav" -> "WebDAV"
    "navidrome" -> "Navidrome"
    else -> sourceId
}

private fun normalizeCoreTitle(raw: String): String {
    val strippedNoise = raw.lowercase()
        .replace(Regex("[【\\[(（][^】\\])）]{0,40}(official|audio|video|mv|hd|4k|flac|hi-res|hq|sq|无损|官方|完整版|动态歌词|歌词版|版权|高音质|纯享)[】\\])）]"), " ")
        .replace(Regex("[【\\[(（].*?[】\\])）]"), " ")
        .replace(Regex("\\b(official|audio|video|lyrics?|mv|hd|4k|flac)\\b"), " ")
        .replace(Regex("(官方|完整版|动态歌词|音乐视频)"), " ")
    return strippedNoise.replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")
}

private fun extractBracketAliases(raw: String): List<String> {
    val list = mutableListOf<String>()
    Regex("[【\\[(（](.*?)[】\\])）]").findAll(raw).forEach { match ->
        val inner = match.groupValues[1].trim()
        if (inner.isNotBlank() && extractVersionMarkers(inner).isEmpty()) {
            list += inner
        }
    }
    val slashes = raw.split('/', '｜', '|').map(String::trim).filter(String::isNotBlank)
    if (slashes.size > 1) list += slashes
    return list
}

private fun normalizeArtistTokens(track: Track): Set<String> {
    val result = linkedSetOf<String>()
    track.artists.forEach { artist ->
        val raw = artist.name.trim()
        if (raw.isBlank() || isPlaceholderArtist(raw)) return@forEach
        raw.split('/', ',', '&', '、', '×', ';').forEach { part ->
            val norm = part.lowercase()
                .replace(Regex("[【\\[(（].*?[】\\])）]"), " ")
                .replace(Regex("[^\\p{L}\\p{N}]+"), "")
                .trim()
            if (norm.isNotEmpty() && !isPlaceholderArtist(norm)) {
                result += norm
            }
        }
    }
    return result
}

private fun isPlaceholderArtist(value: String): Boolean {
    val lower = value.lowercase().trim()
    return lower in PLACEHOLDER_ARTISTS || lower.contains("unknownartist") || lower.contains("未知")
}

private fun hasArtistOverlap(left: Set<String>, right: Set<String>): Boolean {
    if (left.isEmpty() || right.isEmpty()) return false
    return left.any { l ->
        right.any { r ->
            l == r || (minOf(l.length, r.length) >= 2 && (l.contains(r) || r.contains(l)))
        }
    }
}

private fun extractVersionMarkers(text: String): Set<String> {
    val lower = text.lowercase()
    return VERSION_MARKERS.filterValues { keywords ->
        keywords.any { kw -> lower.contains(kw) }
    }.keys
}

private const val HIGH_CONFIDENCE_DURATION_DIFF_MS = 5_000L
private const val MEDIUM_CONFIDENCE_DURATION_DIFF_MS = 2_500L
private const val MAX_TOLERABLE_DURATION_DIFF_MS = 8_000L

private val PLACEHOLDER_ARTISTS = setOf(
    "unknown", "unknown artist", "未知", "未知艺人", "未知歌手", "群星", "various artists", "va", "none",
)

private val VERSION_MARKERS: Map<String, List<String>> = mapOf(
    "live" to listOf("live", "现场", "演唱会"),
    "remix" to listOf("remix", "混音", "dj版", "dj "),
    "instrumental" to listOf("instrumental", "伴奏", "纯音乐", "off vocal", "karaoke", "消音"),
    "cover" to listOf("cover", "翻唱"),
    "speed" to listOf("sped up", "slowed", "nightcore", "加速版", "慢速版"),
    "acoustic" to listOf("acoustic", "不插电", "demo", "钢琴版", "吉他版"),
)

private val MEMBER_PRIORITY_ORDER = compareBy<PreparedTrack> {
    when {
        it.track.playbackRef is PlaybackReference.Local || it.track.sourceId.value == "local" -> 0
        it.track.sourceId.value in setOf("webdav", "navidrome") -> 1
        else -> 2
    }
}
    .thenByDescending { (if (it.artists.isNotEmpty()) 1 else 0) + (if (it.durationMs > 0L) 1 else 0) }
    .thenBy { it.encodedKey }
