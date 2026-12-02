package com.aemusic.provider

import com.aemusic.core.model.Artist
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class NonOriginalReason {
    Cover,
    Live,
    Remix,
    Instrumental,
    SpeedMod,
    ArtistMismatch,
    DurationMismatch,
}

data class SourceCandidate(
    val track: Track,
    val stream: ResolvedStream,
    val matchScore: Int,
    val nonOriginalReasons: Set<NonOriginalReason> = emptySet(),
) {
    val isSuspectedNonOriginal: Boolean get() = nonOriginalReasons.isNotEmpty()
}

class SourceSelectionEngine internal constructor(
    private val registry: ProviderRegistry,
    private val currentTimeMs: () -> Long,
) {
    constructor(registry: ProviderRegistry) : this(registry, System::currentTimeMillis)

    private val candidateCache = LinkedHashMap<SourceQueryKey, CachedCandidates>(16, 0.75f, true)
    private var cacheGeneration = 0L
    private val resolutionSlots = Semaphore(8)

    fun clearCache() {
        synchronized(candidateCache) {
            candidateCache.clear()
            cacheGeneration++
        }
    }

    fun peekCachedCandidates(
        original: Track,
        query: String = defaultQuery(original),
        quality: StreamQuality = StreamQuality.High,
    ): List<SourceCandidate>? {
        val cacheKey = SourceQueryKey(
            original.sourceId, original.id, original.title, original.artists.toList(), original.duration, query, quality,
        )
        return synchronized(candidateCache) {
            candidateCache[cacheKey]?.let { cached ->
                if (currentTimeMs() < cached.expiresAtMs) cached.candidates
                else {
                    candidateCache.remove(cacheKey)
                    null
                }
            }
        }
    }

    fun candidatesFlow(
        original: Track,
        query: String = defaultQuery(original),
        quality: StreamQuality = StreamQuality.High,
    ): Flow<List<SourceCandidate>> = channelFlow {
        currentCoroutineContext().ensureActive()
        peekCachedCandidates(original, query, quality)?.let { cached ->
            send(cached)
            return@channelFlow
        }
        val cacheKey = SourceQueryKey(
            original.sourceId, original.id, original.title, original.artists.toList(), original.duration, query, quality,
        )
        val generation = synchronized(candidateCache) { cacheGeneration }
        val providers = replacementProviders()
        if (providers.isEmpty()) {
            send(emptyList())
            return@channelFlow
        }

        suspend fun runWave(term: String): Pair<Boolean, List<SourceCandidate>> {
            val publishLock = Mutex()
            var accumulated = emptyList<SourceCandidate>()
            var anyResolved = false
            coroutineScope {
                for (provider in providers) launch {
                    searchAndResolveProvider(provider, original, term, quality) { candidate ->
                        // Publish each result as it resolves, and preserve snapshot order across producers.
                        publishLock.withLock {
                            anyResolved = true
                            if (candidate.stream.isUsableForPlayback(currentTimeMs())) {
                                accumulated = (accumulated + candidate).sortedWith(CANDIDATE_ORDER)
                                    .distinctBy { it.track.sourceId to it.track.id }.take(MAX_RESULTS)
                                send(accumulated)
                            }
                        }
                    }
                }
            }
            return anyResolved to accumulated
        }

        val (firstHadAnyResolved, firstUsable) = runWave(query)
        val finalUsable = if (!firstHadAnyResolved && firstUsable.isEmpty()) {
            val fallback = fallbackQueries(original, query).firstOrNull()
            if (fallback != null) runWave(fallback).second else firstUsable
        } else {
            firstUsable
        }

        val latestNow = currentTimeMs()
        val cachedUsable = finalUsable.filter { it.stream.isUsableForPlayback(latestNow) }
        if (cachedUsable.isNotEmpty()) {
            val ttlExpiresAtMs = if (latestNow > Long.MAX_VALUE - CANDIDATE_CACHE_TTL_MS) {
                Long.MAX_VALUE
            } else {
                latestNow + CANDIDATE_CACHE_TTL_MS
            }
            val expiresAtMs = cachedUsable.mapNotNull { it.stream.expiresAtEpochMs }
                .minOrNull()?.minus(STREAM_EXPIRY_SAFETY_MARGIN_MS)
                ?.coerceAtMost(ttlExpiresAtMs)
                ?: ttlExpiresAtMs
            synchronized(candidateCache) {
                if (generation == cacheGeneration) {
                    candidateCache[cacheKey] = CachedCandidates(cachedUsable, expiresAtMs)
                    while (candidateCache.size > CANDIDATE_CACHE_MAX_ENTRIES) {
                        candidateCache.remove(candidateCache.keys.first())
                    }
                }
            }
        }
        send(cachedUsable)
    }

    suspend fun findBestReplacement(
        original: Track,
        quality: StreamQuality = StreamQuality.High,
        graceWindowMs: Long = DEFAULT_RACE_GRACE_MS,
    ): SourceCandidate? {
        currentCoroutineContext().ensureActive()
        peekCachedCandidates(original, quality = quality)
            ?.firstOrNull { it.matchScore >= HIGH_CONFIDENCE_SCORE }
            ?.let { return it }

        return coroutineScope {
            val done = CompletableDeferred<Unit>()
            val lock = Any()
            var best: SourceCandidate? = null
            var graceJob: kotlinx.coroutines.Job? = null
            val collectorJob = launch {
                try {
                    candidatesFlow(original, quality = quality).collect { list ->
                        val preferredOriginal = list.firstOrNull {
                            it.matchScore >= HIGH_CONFIDENCE_SCORE && !it.isSuspectedNonOriginal
                        }
                        val fallbackSuspected = list.firstOrNull {
                            it.matchScore >= HIGH_CONFIDENCE_SCORE
                        }
                        val chosen = preferredOriginal ?: fallbackSuspected ?: return@collect
                        val startGrace = synchronized(lock) {
                            val previous = best
                            val betterChoice = when {
                                previous == null -> true
                                previous.isSuspectedNonOriginal && !chosen.isSuspectedNonOriginal -> true
                                !previous.isSuspectedNonOriginal && chosen.isSuspectedNonOriginal -> false
                                else -> compositeCandidateRank(chosen) > compositeCandidateRank(previous)
                            }
                            if (betterChoice) {
                                best = chosen
                            }
                            preferredOriginal != null && graceJob == null
                        }
                        if (startGrace && !done.isCompleted) {
                            graceJob = launch {
                                delay(graceWindowMs)
                                done.complete(Unit)
                            }
                        }
                    }
                } finally {
                    done.complete(Unit)
                }
            }
            done.await()
            graceJob?.cancel()
            collectorJob.cancel()
            synchronized(lock) { best }
        }
    }

    suspend fun candidates(
        original: Track,
        query: String = defaultQuery(original),
        quality: StreamQuality = StreamQuality.High,
    ): List<SourceCandidate> = candidatesFlow(original, query, quality).last()

    private fun replacementProviders(): List<SearchProvider> {
        val all = registry.searchable
        val publicOnly = all.filter { it.descriptor.id.value !in PRIVATE_LIBRARY_SOURCES }
        return if (publicOnly.isNotEmpty()) publicOnly else all
    }

    private suspend fun searchAndResolveProvider(
        provider: SearchProvider,
        original: Track,
        query: String,
        quality: StreamQuality,
        onResolved: suspend (SourceCandidate) -> Unit,
    ) {
        val tracks = providerAttempt {
            withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                val result = provider.search(query, SEARCH_LIMIT)
                (result as? ProviderResult.Success)?.value.orEmpty()
                    .filterNot { it.sourceId == original.sourceId && it.id == original.id }
            }
        }.orEmpty()
        val streamProvider = registry.stream(provider.descriptor.id) ?: return
        val matches = tracks.asSequence().map { it to sourceMatchScore(original, it) }
            .filter { (_, score) -> score >= MIN_MANUAL_SCORE }
            .sortedByDescending { it.second }
            .take(MAX_RESOLVE_PER_PROVIDER)
            .toList()
        coroutineScope {
            for ((track, score) in matches) launch {
                val candidate = resolutionSlots.withPermit {
                    providerAttempt {
                        withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                            val reference = track.playbackRef as? com.aemusic.core.model.PlaybackReference.Provider
                                ?: return@withTimeoutOrNull null
                            when (val resolved = streamProvider.resolve(reference, quality)) {
                                is ProviderResult.Success -> SourceCandidate(
                                    track = track,
                                    stream = resolved.value,
                                    matchScore = score,
                                    nonOriginalReasons = assessNonOriginalReasons(original, track),
                                )
                                is ProviderResult.Failure -> null
                            }
                        }
                    }
                }
                if (candidate != null) onResolved(candidate)
            }
        }
    }

    private data class SourceQueryKey(
        val sourceId: MusicSourceId,
        val trackId: TrackId,
        val title: String,
        val artists: List<Artist>,
        val duration: TrackDuration,
        val query: String,
        val quality: StreamQuality,
    )

    private data class CachedCandidates(val candidates: List<SourceCandidate>, val expiresAtMs: Long)

    companion object {
        const val HIGH_CONFIDENCE_SCORE = 60
        internal const val CANDIDATE_CACHE_MAX_ENTRIES = 32
        internal const val CANDIDATE_CACHE_TTL_MS = 5 * 60_000L
        private const val MIN_MANUAL_SCORE = 40
        private const val SEARCH_LIMIT = 20
        private const val MAX_RESOLVE_PER_PROVIDER = 3
        private const val SEARCH_TIMEOUT_MS = 4_500L
        private const val RESOLVE_TIMEOUT_MS = 4_000L
        private const val DEFAULT_RACE_GRACE_MS = 600L
        private const val MAX_RESULTS = 15
        private val PRIVATE_LIBRARY_SOURCES = setOf("navidrome", "webdav")
        private val CANDIDATE_ORDER = compareByDescending<SourceCandidate> {
            it.matchScore >= HIGH_CONFIDENCE_SCORE && !it.isSuspectedNonOriginal
        }
            .thenByDescending { compositeCandidateRank(it) }
            .thenBy { it.isSuspectedNonOriginal }
            .thenByDescending { it.matchScore }
            .thenByDescending { it.stream.bitrate ?: 0L }
            .thenBy { it.track.sourceId.value }.thenBy { it.track.id.value }
        fun defaultQuery(track: Track): String {
            val title = normalizeSearchQuery(track.title).take(160)
            val artist = normalizeSearchQuery(track.artists.firstOrNull()?.name.orEmpty()).take(80)
            return if (artist.isBlank() || title.contains(artist, ignoreCase = true)) title
            else listOf(title, artist).filter(String::isNotBlank).joinToString(" ")
        }

        internal fun audioQualityBonus(stream: ResolvedStream): Int {
            val bitrate = stream.bitrate ?: 0L
            val label = stream.qualityLabel.orEmpty()
            val codec = stream.codec.orEmpty()
            return when {
                codec.contains("flac", ignoreCase = true) ||
                    bitrate >= 700_000L ||
                    label.contains("FLAC", ignoreCase = true) ||
                    label.contains("SQ", ignoreCase = true) ||
                    label.contains("Hi-Res", ignoreCase = true) -> 18
                bitrate >= 256_000L ||
                    label.contains("320k", ignoreCase = true) ||
                    label.contains("HQ", ignoreCase = true) -> 12
                bitrate >= 170_000L || label.contains("30280") -> 9
                bitrate >= 115_000L -> 4
                (bitrate in 1L..75_000L) || label.contains("30216") -> -12
                else -> 0
            }
        }

        internal fun compositeCandidateRank(candidate: SourceCandidate): Int =
            if (candidate.matchScore >= HIGH_CONFIDENCE_SCORE) {
                candidate.matchScore + audioQualityBonus(candidate.stream)
            } else {
                candidate.matchScore
            }

        internal fun fallbackQueries(track: Track, primaryQuery: String): List<String> {
            val rawArtist = track.artists.firstOrNull()?.name.orEmpty()
            val identity = recognizeTrackIdentity(track.title, rawArtist)
            val cleanedTitle = normalizeSearchQuery(identity.title).take(160)
            val cleanedArtist = normalizeSearchQuery(identity.artist.ifBlank { rawArtist }).take(80)
            val normalizedPrimary = normalizeSearchQuery(primaryQuery)
            val withArtist = if (cleanedArtist.isBlank() || cleanedTitle.contains(cleanedArtist, ignoreCase = true)) {
                cleanedTitle
            } else {
                listOf(cleanedTitle, cleanedArtist).filter(String::isNotBlank).joinToString(" ")
            }
            return listOf(withArtist, cleanedTitle)
                .filter(String::isNotBlank)
                .distinct()
                .filterNot { it.equals(normalizedPrimary, ignoreCase = true) || it.equals(primaryQuery.trim(), ignoreCase = true) }
        }
    }
}

internal fun sourceMatchScore(expected: Track, candidate: Track): Int {
    val expectedAliases = extractAliases(expected.title).map(::normalizeSourceText).filter(String::isNotBlank)
    val candidateAliases = extractAliases(candidate.title).map(::normalizeSourceText).filter(String::isNotBlank)
    if (expectedAliases.isEmpty() || candidateAliases.isEmpty()) return 0

    var titleScore = 0
    for (exp in expectedAliases) {
        for (cand in candidateAliases) {
            when {
                exp == cand -> titleScore = maxOf(titleScore, 55)
                exp.contains(cand) || cand.contains(exp) -> titleScore = maxOf(titleScore, 45)
                else -> titleScore = maxOf(titleScore, tokenScore(exp, cand) * 45 / 100)
            }
        }
    }
    var score = titleScore

    val expectedVersions = sourceVersionTokens(expected.title)
    val candidateVersions = sourceVersionTokens(candidate.title)
    if (expectedVersions != candidateVersions && (expectedVersions.isNotEmpty() || candidateVersions.isNotEmpty())) score -= 35

    val expectedArtistAliases = normalizedKnownArtists(expected)
    val candidateArtistAliases = normalizedKnownArtists(candidate)
    val artistMatches = expectedArtistAliases.any { left ->
        candidateArtistAliases.any { right -> artistMatches(left, right) }
    }
    val artistMentionedInTitle = expectedArtistAliases.any { left ->
        candidateAliases.any { titleNorm -> titleNorm.contains(left) }
    }
    if (artistMatches) {
        score += 30
    } else if (expectedArtistAliases.isNotEmpty() && !artistMentionedInTitle && candidate.sourceId.value != "bilibili") {
        score -= 18
    }

    val expectedDuration = expected.duration.milliseconds
    val candidateDuration = candidate.duration.milliseconds
    if (expectedDuration > 0 && candidateDuration > 0) score += when (kotlin.math.abs(expectedDuration - candidateDuration)) {
        in 0..2_000 -> 20
        in 2_001..5_000 -> 12
        in 5_001..10_000 -> 3
        else -> -20
    }
    return score.coerceIn(0, 100)
}

internal fun assessNonOriginalReasons(expected: Track, candidate: Track): Set<NonOriginalReason> = buildSet {
    val expectedVersions = sourceVersionTokens(expected.title)
    val candidateVersions = sourceVersionTokens(candidate.title)
    val extraVersions = candidateVersions - expectedVersions
    if ("cover" in extraVersions) add(NonOriginalReason.Cover)
    if ("live" in extraVersions) add(NonOriginalReason.Live)
    if ("remix" in extraVersions) add(NonOriginalReason.Remix)
    if ("instrumental" in extraVersions) add(NonOriginalReason.Instrumental)
    if ("speed" in extraVersions) add(NonOriginalReason.SpeedMod)

    val expectedArtists = normalizedKnownArtists(expected)
    if (expectedArtists.isNotEmpty()) {
        val candidateArtists = normalizedKnownArtists(candidate)
        val candidateTitleNorms = extractAliases(candidate.title).map(::normalizeSourceText).filter(String::isNotBlank)
        val artistMatchesAuthor = expectedArtists.any { exp ->
            candidateArtists.any { cand -> artistMatches(exp, cand) }
        }
        val artistMatchesTitle = expectedArtists.any { exp ->
            candidateTitleNorms.any { titleNorm -> titleNorm.replace(" ", "").contains(exp.replace(" ", "")) }
        }
        if (!artistMatchesAuthor && !artistMatchesTitle) {
            if (candidate.sourceId.value == "bilibili" || candidateArtists.isNotEmpty()) {
                add(NonOriginalReason.ArtistMismatch)
            }
        }
    }

    val expectedDuration = expected.duration.milliseconds
    val candidateDuration = candidate.duration.milliseconds
    if (expectedDuration > 0L && candidateDuration > 0L && kotlin.math.abs(expectedDuration - candidateDuration) > 12_000L) {
        add(NonOriginalReason.DurationMismatch)
    }
}

private fun normalizedKnownArtists(track: Track): List<String> = track.artists
    .flatMap { extractAliases(it.name) }
    .map(::normalizeSourceText)
    .filter { it.isNotBlank() && it !in SOURCE_PLACEHOLDER_ARTISTS }

private fun artistMatches(left: String, right: String): Boolean =
    left == right || left.contains(right) || right.contains(left)

private suspend fun <T> providerAttempt(block: suspend () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal fun extractAliases(text: String): List<String> {
    val list = mutableListOf(text)
    val inside = Regex("[【\\[(（](.*?)[】\\])）]").findAll(text).map { it.groupValues[1].trim() }.filter(String::isNotBlank)
    list.addAll(inside)
    val stripped = text.replace(Regex("[【\\[(（].*?[】\\])）]"), " ").trim()
    if (stripped.isNotBlank()) list.add(stripped)
    val slashParts = text.split('/', '&', ',').map(String::trim).filter(String::isNotBlank)
    if (slashParts.size > 1) list.addAll(slashParts)
    return list.distinct()
}

private fun normalizeSourceText(value: String) = value.lowercase()
    .replace(Regex("(official|audio|video|lyrics?|mv|hd|4k|官方|完整版|动态歌词|音乐视频)"), " ")
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ")

private fun tokenScore(first: String, second: String): Int {
    val left = first.split(' ').filter(String::isNotBlank).toSet()
    val right = second.split(' ').filter(String::isNotBlank).toSet()
    if (left.isEmpty() || right.isEmpty()) return 0
    return (left.intersect(right).size * 100f / left.union(right).size).toInt()
}

private val SOURCE_PLACEHOLDER_ARTISTS = setOf(
    "unknown", "unknown artist", "未知", "未知艺人", "未知歌手", "群星", "various artists", "va",
)

private fun sourceVersionTokens(value: String): Set<String> = mapOf(
    "live" to listOf("live", "现场", "演唱会"),
    "remix" to listOf("remix", "混音", "dj版", "dj "),
    "instrumental" to listOf("instrumental", "伴奏", "纯音乐", "off vocal", "karaoke", "消音"),
    "cover" to listOf("cover", "翻唱", "翻自", "女生版", "男生版", "女声版", "男声版", "吉他弹唱", "清唱", "vocal cover"),
    "speed" to listOf("sped up", "slowed", "nightcore", "加速版", "慢速版"),
).filterValues { markers -> markers.any(value.lowercase()::contains) }.keys
