package com.aemusic.provider.bilibili

import com.aemusic.core.diagnostics.DiagnosticEventStore
import com.aemusic.core.model.*
import com.aemusic.core.network.AeNetworkClient
import com.aemusic.provider.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

data class BilibiliPart(val page: Int, val cid: String, val title: String, val artist: String, val durationMs: Long)
data class BilibiliCollection(val bvid: String, val title: String, val author: String, val artworkUrl: String?, val parts: List<BilibiliPart>)

class BilibiliProvider(
    private val http: AeNetworkClient,
    private val accountCookie: () -> String?,
    private val anonymousCookie: () -> String?,
    private val saveAnonymousCookie: (String) -> Unit,
    private val diagnostics: DiagnosticEventStore? = null,
) : SearchProvider, StreamProvider, LoginProvider {
    private val favoriteFoldersCache = ConcurrentHashMap<Int, CachedValue<List<com.aemusic.provider.netease.OnlinePlaylist>>>()
    private val favoriteTracksCache = ConcurrentHashMap<String, CachedValue<List<Track>>>()
    private val collectionCache = ConcurrentHashMap<String, CachedValue<BilibiliCollection>>()
    private val wbiKeyMutex = Mutex()
    private val spiMutex = Mutex()
    private var cachedWbiKey: CachedValue<String>? = null
    @Volatile
    private var lastSpiRefreshEpochMs: Long = 0L
    @Volatile
    var candidateLimit: Int = DEFAULT_CANDIDATE_LIMIT
        set(value) { field = value.coerceIn(1, MAX_CANDIDATE_LIMIT) }

    override val descriptor = ProviderDescriptor(SOURCE, "哔哩哔哩", ProviderCapabilities(true, true, true))
    override val loginUrl = "https://passport.bilibili.com/login"
    override val cookieUrl = "https://www.bilibili.com/"

    override suspend fun validate(cookie: String): ProviderResult<String> = guarded {
        val data = http.getJson("https://api.bilibili.com/x/web-interface/nav", headers(cookie)).obj()?.obj("data")
        if (data?.bool("isLogin") != true) ProviderResult.Failure(ProviderFailure.Authentication("Expired account"))
        else ProviderResult.Success(data.text("uname").ifBlank { "B站用户" })
    }

    override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> = guarded {
        val term = normalizeSearchQuery(query)
        if (term.isBlank()) return@guarded ProviderResult.Success(emptyList())
        var activeCookie = ensureAnonymousCookie()
        val refererHeaders = mapOf(
            "Origin" to "https://search.bilibili.com",
            "Referer" to "https://search.bilibili.com/video?keyword=${encode(term)}",
        )
        searchTrackPages(limit) { page, pageSize ->
            val parameters = mapOf(
                "search_type" to "video", "keyword" to term, "page" to (page + 1).toString(),
                "page_size" to pageSize.toString(), "platform" to "pc", "web_location" to "1430654",
            )
            var requestHeaders = headers(activeCookie) + refererHeaders
            val (response, musicZoneTracks) = coroutineScope {
                val musicZoneJob = if (page == 0) {
                    async {
                        try {
                            withTimeoutOrNull(3_500L) {
                                val musicRes = bilibiliSearchData(searchResponse(parameters + ("tids" to "3"), requestHeaders))
                                (musicRes as? ProviderResult.Success)?.value?.arr("result").orEmpty().mapNotNull(::parseTrack)
                            }.orEmpty()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                } else null
                var primary = bilibiliSearchData(searchResponse(parameters, requestHeaders))
                if (primary is ProviderResult.Failure && primary.reason is ProviderFailure.RateLimited && page == 0) {
                    activeCookie = ensureAnonymousCookie(forceRefresh = true)
                    requestHeaders = headers(activeCookie) + refererHeaders
                    primary = bilibiliSearchData(searchResponse(parameters, requestHeaders))
                }
                primary to (musicZoneJob?.await().orEmpty())
            }
            when (response) {
                is ProviderResult.Failure -> response
                is ProviderResult.Success -> {
                    val data = response.value
                    val rows = data.arr("result")
                    if (rows == null) {
                        if (data.containsKey("numResults") && data.int("numResults") == 0) {
                            ProviderResult.Success(SearchTrackPage(musicZoneTracks, false))
                        } else ProviderResult.Failure(ProviderFailure.Parse("Bilibili search omitted result list"))
                    } else {
                        val tracks = (musicZoneTracks + rows.mapNotNull(::parseTrack)).distinctBy { it.id }
                        val total = data.int("numResults")
                        diagnostics?.record(
                            "provider",
                            "bilibili-search",
                            SOURCE.value,
                            outcome = "success",
                            detail = "page=${page + 1}; results=${tracks.size}; musicZone=${musicZoneTracks.size}",
                        )
                        ProviderResult.Success(SearchTrackPage(tracks, rows.size >= pageSize && (total == 0 || (page + 1) * pageSize < total)))
                    }
                }
            }
        }
    }

    private suspend fun searchResponse(parameters: Map<String, String>, requestHeaders: Map<String, String>): JsonObject? {
        try {
            var key = wbiKey(requestHeaders)
            var root = http.getJson(
                "https://api.bilibili.com/x/web-interface/wbi/search/type?" + signWbiParameters(parameters, key, System.currentTimeMillis() / 1000),
                requestHeaders,
            ).obj()
            if (root?.int("code") in setOf(-400, -403)) {
                key = wbiKey(requestHeaders, invalidKey = key)
                root = http.getJson(
                    "https://api.bilibili.com/x/web-interface/wbi/search/type?" + signWbiParameters(parameters, key, System.currentTimeMillis() / 1000),
                    requestHeaders,
                ).obj()
            }
            if (root?.int("code") != -404) return root
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (searchRequestFailure(error) is ProviderFailure.RateLimited) throw error
            diagnostics?.record("provider", "bilibili-search-fallback", SOURCE.value, outcome = "legacy", detail = "wbi-request-or-key-unavailable")
        }
        val query = parameters.entries.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
        return http.getJson("https://api.bilibili.com/x/web-interface/search/type?$query", requestHeaders).obj()
    }

    fun peekCollection(bvid: String): BilibiliCollection? =
        collectionCache[bvid]?.takeIf { it.isFresh() }?.value

    suspend fun collection(bvid: String, forceRefresh: Boolean = false): ProviderResult<BilibiliCollection> = guarded {
        if (!forceRefresh) {
            collectionCache[bvid]?.takeIf { it.isFresh() }?.let { return@guarded ProviderResult.Success(it.value) }
        }
        val data = http.getJson("https://api.bilibili.com/x/web-interface/view?bvid=${encode(bvid)}", videoHeadersSuspending(bvid)).obj()?.obj("data")
            ?: return@guarded ProviderResult.Failure(ProviderFailure.Unavailable("Video not found"))
        val author = data.obj("owner")?.text("name").orEmpty()
        val parts = data.arr("pages").orEmpty().mapNotNull { element ->
            val item = element.obj() ?: return@mapNotNull null
            val cid = item.long("cid").takeIf { it > 0 }?.toString() ?: return@mapNotNull null
            val rawTitle = item.text("part").ifBlank { "P${item.int("page")}" }
            val identity = recognizeTrackIdentity(rawTitle, author)
            BilibiliPart(item.int("page"), cid, rawTitle, author.ifBlank { identity.artist }, item.long("duration") * 1_000)
        }
        val coll = BilibiliCollection(bvid, data.text("title"), author, secureUrl(data.text("pic")), parts)
        collectionCache[bvid] = CachedValue(coll)
        ProviderResult.Success(coll)
    }

    suspend fun userFavorites(forceRefresh: Boolean = false): ProviderResult<List<com.aemusic.provider.netease.OnlinePlaylist>> = guarded {
        val cookie = accountCookie()?.takeIf(String::isNotBlank)
            ?: return@guarded ProviderResult.Failure(ProviderFailure.Authentication("B站未登录"))
        val accountKey = cookie.hashCode()
        favoriteFoldersCache[accountKey]
            ?.takeIf { !forceRefresh && it.isFresh() }
            ?.let { return@guarded ProviderResult.Success(it.value) }
        val nav = http.getJson("https://api.bilibili.com/x/web-interface/nav", headers(cookie)).obj()?.obj("data")
        val mid = nav?.long("mid") ?: 0L
        if (mid <= 0) return@guarded ProviderResult.Failure(ProviderFailure.Authentication("未获取到B站用户ID"))
        val root = http.getJson(
            "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=$mid&platform=web",
            headers(cookie),
        ).obj()
        val code = root?.int("code") ?: -1
        if (code != 0) {
            diagnostics?.record("provider", "bilibili-favorites", SOURCE.value, outcome = "failure", detail = "code=$code; ${root?.text("message")}")
            return@guarded when (code) {
                -101, -111 -> ProviderResult.Failure(ProviderFailure.Authentication(root?.text("message")))
                -412, -352 -> ProviderResult.Failure(ProviderFailure.RateLimited(root?.text("message")))
                else -> ProviderResult.Failure(ProviderFailure.Unavailable(root?.text("message")))
            }
        }
        val list = root?.obj("data")?.arr("list").orEmpty().mapNotNull { el ->
            val obj = el.obj() ?: return@mapNotNull null
            val id = obj.long("id").takeIf { it > 0 }?.toString() ?: return@mapNotNull null
            val title = obj.text("title").ifBlank { "B站收藏夹" }
            val count = obj.int("media_count")
            com.aemusic.provider.netease.OnlinePlaylist(
                id = id,
                name = title,
                coverUrl = secureUrl(obj.text("cover")).orEmpty(),
                playCount = 0L,
                trackCount = count,
                creator = nav?.text("uname")?.ifBlank { "我" } ?: "我",
                description = "B站个人收藏夹",
            )
        }
        diagnostics?.record("provider", "bilibili-favorites", SOURCE.value, outcome = "success", detail = "folders=${list.size}")
        favoriteFoldersCache[accountKey] = CachedValue(list)
        ProviderResult.Success(list)
    }

    suspend fun favoriteFolderTracks(
        mediaId: String,
        page: Int = 1,
        pageSize: Int = 20,
        forceRefresh: Boolean = false,
    ): ProviderResult<List<Track>> = guarded {
        val cookie = effectiveCookie()
        val cacheKey = "${cookie.hashCode()}:$mediaId:$page:$pageSize"
        favoriteTracksCache[cacheKey]
            ?.takeIf { !forceRefresh && it.isFresh() }
            ?.let { return@guarded ProviderResult.Success(it.value) }
        val root = http.getJson(
            "https://api.bilibili.com/x/v3/fav/resource/list?media_id=$mediaId&pn=${page.coerceAtLeast(1)}&ps=${favoritePageSize(pageSize)}&order=mtime&platform=web",
            headers(cookie),
        ).obj()
        val code = root?.int("code") ?: -1
        if (code != 0) {
            diagnostics?.record("provider", "bilibili-favorite-tracks", SOURCE.value, mediaId, "failure", "code=$code; ${root?.text("message")}")
            return@guarded when (code) {
                -101, -111, -403 -> ProviderResult.Failure(ProviderFailure.Authentication(root?.text("message")))
                -412, -352 -> ProviderResult.Failure(ProviderFailure.RateLimited(root?.text("message")))
                else -> ProviderResult.Failure(ProviderFailure.Unavailable(root?.text("message")))
            }
        }
        val medias = root?.obj("data")?.arr("medias").orEmpty()
        val tracks = medias.mapNotNull { el ->
            val item = el.obj() ?: return@mapNotNull null
            val bvid = item.text("bvid").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val rawTitle = decodeHtml(item.text("title")).ifBlank { return@mapNotNull null }
            val author = item.obj("upper")?.text("name").orEmpty()
            val cid = item.obj("ugc")?.long("first_cid")?.takeIf { it > 0 }?.toString()
            Track(
                TrackId(bvid), SOURCE, rawTitle,
                listOfNotNull(author.takeIf(String::isNotBlank)?.let(::Artist)),
                Album("B站收藏夹"),
                TrackDuration.ofMilliseconds(item.long("duration") * 1_000),
                secureUrl(item.text("cover"))?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing,
                PlaybackReference.Provider(SOURCE, bvid, cid),
            )
        }
        diagnostics?.record("provider", "bilibili-favorite-tracks", SOURCE.value, mediaId, "success", "page=$page; tracks=${tracks.size}")
        favoriteTracksCache[cacheKey] = CachedValue(tracks)
        ProviderResult.Success(tracks)
    }

    fun peekFavoriteFolderDetail(
        mediaId: String,
        title: String,
        coverUrl: String?,
        creator: String?,
        expectedTrackCount: Int,
        page: Int = 1,
        pageSize: Int = 20,
    ): com.aemusic.provider.netease.OnlinePlaylistDetail? {
        val cookie = effectiveCookie()
        val cacheKey = "${cookie.hashCode()}:$mediaId:$page:$pageSize"
        val tracks = favoriteTracksCache[cacheKey]?.takeIf { it.isFresh() }?.value ?: return null
        val resolvedCover = coverUrl?.takeIf(String::isNotBlank)
            ?: (tracks.firstOrNull()?.artwork as? ArtworkRef.Reference)?.key
            ?: ""
        return com.aemusic.provider.netease.OnlinePlaylistDetail(
            id = mediaId,
            name = title,
            coverUrl = resolvedCover,
            creator = creator.orEmpty(),
            description = "B站个人收藏夹",
            playCount = 0L,
            trackCount = expectedTrackCount.takeIf { it > 0 } ?: tracks.size,
            tracks = tracks,
        )
    }

    suspend fun favoriteFolderDetail(
        mediaId: String,
        title: String,
        coverUrl: String?,
        creator: String?,
        expectedTrackCount: Int,
        forceRefresh: Boolean = false,
    ): ProviderResult<com.aemusic.provider.netease.OnlinePlaylistDetail> =
        when (val result = favoriteFolderTracks(mediaId, forceRefresh = forceRefresh)) {
            is ProviderResult.Success -> {
                val tracks = result.value
                val resolvedCover = coverUrl?.takeIf(String::isNotBlank)
                    ?: (tracks.firstOrNull()?.artwork as? ArtworkRef.Reference)?.key
                    ?: ""
                ProviderResult.Success(
                    com.aemusic.provider.netease.OnlinePlaylistDetail(
                        id = mediaId,
                        name = title,
                        coverUrl = resolvedCover,
                        creator = creator.orEmpty(),
                        description = "B站个人收藏夹",
                        playCount = 0L,
                        trackCount = expectedTrackCount.takeIf { it > 0 } ?: tracks.size,
                        tracks = tracks,
                    ),
                )
            }
            is ProviderResult.Failure -> result
        }

    fun tracks(collection: BilibiliCollection): List<Track> = collection.parts.map { part ->
        Track(
            TrackId("${collection.bvid}:${part.cid}"), SOURCE, part.title,
            listOfNotNull(part.artist.takeIf(String::isNotBlank)?.let(::Artist)), collection.title.takeIf(String::isNotBlank)?.let(::Album),
            TrackDuration.ofMilliseconds(part.durationMs), collection.artworkUrl?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing,
            PlaybackReference.Provider(SOURCE, collection.bvid, part.cid),
        )
    }

    override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> = guarded {
        val bvid = reference.mediaId
        var requestHeaders = videoHeadersSuspending(bvid)
        val cid = reference.partId ?: when (val result = collection(bvid)) {
            is ProviderResult.Success -> result.value.parts.firstOrNull()?.cid
            is ProviderResult.Failure -> null
        } ?: return@guarded ProviderResult.Failure(ProviderFailure.Unavailable("Video part not found"))
        var root = playUrl(bvid, cid, requestHeaders, quality)
        var code = root?.int("code") ?: -1
        if (code in setOf(-412, -352) || root?.obj("data")?.text("v_voucher")?.isNotBlank() == true) {
            requestHeaders = videoHeadersSuspending(bvid, forceRefreshSpi = true)
            root = playUrl(bvid, cid, requestHeaders, quality)
            code = root?.int("code") ?: -1
        }
        if (code != 0) return@guarded ProviderResult.Failure(
            when (code) {
                -412, -352 -> ProviderFailure.RateLimited(root?.text("message"))
                -101, -111 -> ProviderFailure.Authentication(root?.text("message"))
                else -> ProviderFailure.Unavailable(root?.text("message"))
            },
        )
        val candidates = orderStreamCandidates(parseAudioCandidates(root?.obj("data")?.obj("dash")), quality)
            .take(candidateLimit)
        val cdnHeaders = mediaHeaders(bvid)
        val isLoggedIn = accountCookie()?.isNotBlank() == true
        for (candidate in candidates) {
            val urls = sortCdnCandidates(candidate.urls)
            for ((index, url) in urls.withIndex()) {
                val probe = try { http.probeMedia(url, cdnHeaders) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
                if (probe?.successful == true) {
                    val ordered = listOf(probe.finalUrl) + urls.filterIndexed { candidateIndex, value -> candidateIndex != index && value != probe.finalUrl }
                    val qualityLabel = when {
                        quality != StreamQuality.Lossless || candidate.lossless -> candidate.label
                        candidates.any { it.lossless } -> "${candidate.label} · 无损音轨暂不可用"
                        else -> "${candidate.label} · 服务端未返回无损音轨"
                    }
                    diagnostics?.record("provider", "bilibili-resolve", SOURCE.value, bvid, "success", "$qualityLabel; audioId=${candidate.audioId}; loggedIn=$isLoggedIn; br=${candidate.bitrate}; candidates=${ordered.size}")
                    return@guarded ProviderResult.Success(
                        ResolvedStream(
                            ordered.first(), cdnHeaders, ordered.drop(1),
                            parseUrlDeadlineEpochMs(ordered.first()) ?: (System.currentTimeMillis() + 2 * 60 * 60_000),
                            candidate.bitrate, candidate.mimeType, candidate.codec, qualityLabel ?: "B站 DASH",
                        ),
                    )
                }
            }
        }
        val durlUrls = sortCdnCandidates(parseDurlUrls(root?.obj("data")))
        for ((index, url) in durlUrls.withIndex()) {
            val probe = try { http.probeMedia(url, cdnHeaders) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
            if (probe?.successful == true) {
                val ordered = listOf(probe.finalUrl) + durlUrls.filterIndexed { candidateIndex, value -> candidateIndex != index && value != probe.finalUrl }
                diagnostics?.record("provider", "bilibili-resolve-durl", SOURCE.value, bvid, "success", "mp4-fallback; loggedIn=$isLoggedIn; candidates=${ordered.size}")
                return@guarded ProviderResult.Success(
                    ResolvedStream(
                        ordered.first(), cdnHeaders, ordered.drop(1),
                        parseUrlDeadlineEpochMs(ordered.first()) ?: (System.currentTimeMillis() + 30 * 60_000),
                        mimeType = probe.contentType ?: "video/mp4", qualityLabel = "B站 MP4 音轨",
                    ),
                )
            }
        }
        ProviderResult.Failure(ProviderFailure.Unavailable(if (candidates.isEmpty()) "No playable audio stream" else "DASH candidates failed media probe"))
    }

    private suspend fun playUrl(bvid: String, cid: String, requestHeaders: Map<String, String>, quality: StreamQuality): JsonObject? {
        val parameters = buildPlayUrlParameters(bvid, cid, anonymous = accountCookie().isNullOrBlank(), quality = quality)
        try {
            var key = wbiKey(requestHeaders)
            var response = http.getJson(
                "https://api.bilibili.com/x/player/wbi/playurl?" + signWbiParameters(parameters, key, System.currentTimeMillis() / 1_000),
                requestHeaders,
            ).obj()
            if (response?.int("code") in setOf(-400, -403) || response?.obj("data")?.text("v_voucher")?.isNotBlank() == true) {
                key = wbiKey(requestHeaders, invalidKey = key)
                response = http.getJson(
                    "https://api.bilibili.com/x/player/wbi/playurl?" + signWbiParameters(parameters, key, System.currentTimeMillis() / 1_000),
                    requestHeaders,
                ).obj()
            }
            val code = response?.int("code")
            val data = response?.obj("data")
            if (code == 0 && (data?.obj("dash") != null || data?.arr("durl")?.isNotEmpty() == true)) return response
            if (code in setOf(-101, -111, -412, -352)) return response
            diagnostics?.record("provider", "bilibili-playurl-fallback", SOURCE.value, bvid, "legacy", "wbi-code=$code")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            diagnostics?.record("provider", "bilibili-playurl-fallback", SOURCE.value, bvid, "legacy", "wbi-request-or-key-unavailable")
        }
        // The legacy endpoint remains a compatibility route when WBI keys or its response are unavailable.
        val query = parameters.entries.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
        return http.getJson("https://api.bilibili.com/x/player/playurl?$query", requestHeaders).obj()
    }

    private suspend fun wbiKey(requestHeaders: Map<String, String>, invalidKey: String? = null): String = wbiKeyMutex.withLock {
        cachedWbiKey?.takeIf {
            it.value != invalidKey && System.currentTimeMillis() - it.savedAtEpochMs < WBI_KEY_CACHE_TTL_MS
        }?.let { return@withLock it.value }
        val images = http.getJson("https://api.bilibili.com/x/web-interface/nav", requestHeaders).obj()?.obj("data")?.obj("wbi_img")
            ?: throw IllegalStateException("WBI keys unavailable")
        val key = wbiMixinKey(images.text("img_url"), images.text("sub_url"))
        cachedWbiKey = CachedValue(key)
        key
    }

    private fun parseTrack(element: JsonElement): Track? {
        val item = element.obj() ?: return null
        val bvid = item.text("bvid").takeIf(String::isNotBlank) ?: return null
        val rawTitle = decodeHtml(item.text("title").replace(Regex("<[^>]+>"), "")).ifBlank { return null }
        val identity = recognizeTrackIdentity(rawTitle, item.text("author"))
        return Track(
            TrackId(bvid), SOURCE, rawTitle, listOfNotNull((item.text("author").ifBlank { identity.artist }).takeIf(String::isNotBlank)?.let(::Artist)),
            Album("B站音轨"), TrackDuration.ofMilliseconds(parseDuration(item.text("duration"))),
            secureUrl(item.text("pic"))?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing, PlaybackReference.Provider(SOURCE, bvid),
        )
    }

    internal suspend fun ensureAnonymousCookie(forceRefresh: Boolean = false): String {
        val account = accountCookie()?.takeIf(String::isNotBlank)
        if (account != null && !forceRefresh && account.contains("buvid3=") && account.contains("CURRENT_FNVAL=")) {
            return account
        }
        val existingAnon = anonymousCookie()?.takeIf(String::isNotBlank)
        val spiFresh = lastSpiRefreshEpochMs == 0L || System.currentTimeMillis() - lastSpiRefreshEpochMs < SPI_REFRESH_TTL_MS
        if (!forceRefresh && existingAnon != null && existingAnon.contains("buvid4=") && spiFresh) {
            return effectiveCookie()
        }
        spiMutex.withLock {
            val latestAnon = anonymousCookie()?.takeIf(String::isNotBlank)
            val now = System.currentTimeMillis()
            val lockFresh = lastSpiRefreshEpochMs > 0L && now - lastSpiRefreshEpochMs < SPI_REFRESH_TTL_MS
            if (!forceRefresh && latestAnon != null && latestAnon.contains("buvid4=") && lockFresh) {
                return@withLock
            }
            try {
                val data = http.getJson("https://api.bilibili.com/x/frontend/finger/spi", headers(null)).obj()?.obj("data")
                val b3 = data?.text("b_3").orEmpty()
                val b4 = data?.text("b_4").orEmpty()
                if (b3.isNotBlank()) {
                    val cookie = buildList {
                        add("buvid3=$b3")
                        if (b4.isNotBlank()) add("buvid4=$b4")
                        add("b_nut=${now / 1_000}")
                        add("CURRENT_FNVAL=4048")
                    }.joinToString("; ")
                    saveAnonymousCookie(cookie)
                    lastSpiRefreshEpochMs = now
                    diagnostics?.record("provider", "bilibili-spi", SOURCE.value, outcome = "success", detail = "buvid4=${b4.isNotBlank()}")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                diagnostics?.record("provider", "bilibili-spi", SOURCE.value, outcome = "fallback", detail = "local-buvid")
            }
        }
        return effectiveCookie()
    }

    internal fun effectiveCookie(): String {
        val account = accountCookie()?.takeIf(String::isNotBlank)
        if (account != null) {
            val hasBuvid3 = account.contains("buvid3=")
            val hasBuvid4 = account.contains("buvid4=")
            val hasFnval = account.contains("CURRENT_FNVAL=")
            if (hasBuvid3 && hasBuvid4 && hasFnval) return account
            val anon = anonymousCookie()?.takeIf(String::isNotBlank) ?: newAnonymousCookie().also(saveAnonymousCookie)
            val anonParts = anon.split(";").map(String::trim)
            val extras = buildList {
                if (!hasBuvid3) {
                    anonParts.firstOrNull { it.startsWith("buvid3=") }?.let(::add)
                }
                if (!hasBuvid4) {
                    anonParts.firstOrNull { it.startsWith("buvid4=") }?.let(::add)
                }
                if (!hasFnval) {
                    add("CURRENT_FNVAL=4048")
                }
            }
            return if (extras.isEmpty()) account else "$account; ${extras.joinToString("; ")}"
        }
        return anonymousCookie()?.takeIf(String::isNotBlank) ?: newAnonymousCookie().also(saveAnonymousCookie)
    }

    private fun newAnonymousCookie(): String {
        val random = SecureRandom()
        val value = ByteArray(21).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 0xff) } + "infoc"
        return "buvid3=$value; b_nut=${System.currentTimeMillis() / 1_000}; CURRENT_FNVAL=4048"
    }

    private data class CachedValue<T>(
        val value: T,
        val savedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        fun isFresh(): Boolean = System.currentTimeMillis() - savedAtEpochMs < FAVORITES_CACHE_TTL_MS
    }

    private fun headers(cookie: String?) = buildMap {
        put("User-Agent", USER_AGENT); put("Referer", "https://www.bilibili.com/")
        cookie?.takeIf(String::isNotBlank)?.let { put("Cookie", it) }
    }
    private fun videoHeaders(bvid: String) = headers(effectiveCookie()) + mapOf("Referer" to "https://www.bilibili.com/video/$bvid", "Accept-Encoding" to "identity")
    private suspend fun videoHeadersSuspending(bvid: String, forceRefreshSpi: Boolean = false) =
        headers(ensureAnonymousCookie(forceRefreshSpi)) + mapOf("Referer" to "https://www.bilibili.com/video/$bvid", "Accept-Encoding" to "identity")
    private fun mediaHeaders(bvid: String) = mapOf(
        "User-Agent" to USER_AGENT,
        "Referer" to "https://www.bilibili.com/video/$bvid",
        "Origin" to "https://www.bilibili.com",
        "Accept-Encoding" to "identity",
    )

    companion object {
        private const val DEFAULT_CANDIDATE_LIMIT = 15
        private const val MAX_CANDIDATE_LIMIT = 25
        private const val FAVORITES_CACHE_TTL_MS = 15 * 60_000L
        private const val WBI_KEY_CACHE_TTL_MS = 6 * 60 * 60_000L
        private const val SPI_REFRESH_TTL_MS = 24 * 60 * 60_000L
        val SOURCE = MusicSourceId("bilibili")
        val ANONYMOUS_SOURCE = MusicSourceId("bilibili-anonymous")
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
        private fun secureUrl(value: String): String? = value.takeIf(String::isNotBlank)?.let { when { it.startsWith("//") -> "https:$it"; it.startsWith("http://") -> it.replaceFirst("http://", "https://"); else -> it } }
        private fun decodeHtml(value: String) = value.replace("&amp;", "&").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
        private fun parseDuration(value: String): Long { val p = value.split(':').mapNotNull(String::toLongOrNull); return when (p.size) { 2 -> (p[0] * 60 + p[1]) * 1_000; 3 -> (p[0] * 3600 + p[1] * 60 + p[2]) * 1_000; else -> 0 } }
        internal fun buildPlayUrlParameters(
            bvid: String,
            cid: String,
            anonymous: Boolean,
            quality: StreamQuality = StreamQuality.High,
        ): Map<String, String> = buildMap {
            put("bvid", bvid)
            put("cid", cid)
            put("qn", if (quality == StreamQuality.Standard) "64" else "127")
            put("fnval", "4048")
            put("fnver", "0")
            put("fourk", "1")
            put("otype", "json")
            if (anonymous) put("try_look", "1")
        }
        internal fun parseDurlUrls(data: JsonObject?): List<String> = data?.arr("durl").orEmpty().flatMap { element ->
            val item = element.obj() ?: return@flatMap emptyList()
            buildList {
                item.text("url").takeIf(String::isNotBlank)?.let(::add)
                (item.arr("backup_url") ?: item.arr("backupUrl")).orEmpty()
                    .mapNotNullTo(this) { it.jsonPrimitive.contentOrNull }
            }
        }.mapNotNull(::secureUrl)
        internal fun sortCdnCandidates(urls: List<String>): List<String> = urls.filter(String::isNotBlank).distinct().sortedBy { url ->
            val degraded = url.contains("mcdn") || url.contains("pcdn") || url.contains("szbdyd") || url.contains(":8082")
            when {
                url.contains("bilivideo.com") && url.contains("mirror") && !degraded -> 0
                (url.contains("bilivideo.com") || url.contains("akamaized.net")) && !degraded -> 1
                degraded -> 3
                else -> 2
            }
        }
    }
}

internal fun parseAudioCandidates(dash: JsonObject?): List<StreamCandidate> {
    fun parse(item: JsonObject, containerKind: AudioStreamKind): StreamCandidate? {
        val urls = buildList {
            item.text("baseUrl").takeIf(String::isNotBlank)?.let(::add); item.text("base_url").takeIf(String::isNotBlank)?.let(::add)
            (item.arr("backupUrl") ?: item.arr("backup_url")).orEmpty().mapNotNullTo(this) { it.jsonPrimitive.contentOrNull }
        }.distinct()
        if (urls.isEmpty()) return null
        val id = item.int("id").takeIf { it > 0 }
        val codec = item.text("codecs").takeIf(String::isNotBlank)
        val kind = when {
            containerKind == AudioStreamKind.Lossless || id == 30251 || codec?.contains("flac", true) == true -> AudioStreamKind.Lossless
            containerKind == AudioStreamKind.Dolby || id in setOf(30250, 30255) -> AudioStreamKind.Dolby
            codec?.startsWith("mp4a", true) == true || id in setOf(30216, 30232, 30280) -> AudioStreamKind.Aac
            else -> AudioStreamKind.Other
        }
        val name = when (kind) {
            AudioStreamKind.Lossless -> "B站 Hi-Res / FLAC"
            AudioStreamKind.Dolby -> "B站 Dolby"
            AudioStreamKind.Aac -> "B站 AAC"
            AudioStreamKind.Other -> "B站 DASH"
        }
        val bitrate = item.long("bandwidth").takeIf { it > 0 }
        val label = listOfNotNull(name, id?.let { "ID $it" }, bitrate?.let { "${it / 1000} kbps" }).joinToString(" · ")
        return StreamCandidate(
            urls, bitrate,
            item.text("mimeType").ifBlank { item.text("mime_type") }.takeIf(String::isNotBlank),
            codec, kind, label, id,
        )
    }
    return buildList {
        dash?.arr("audio").orEmpty().mapNotNullTo(this) { it.obj()?.let { item -> parse(item, AudioStreamKind.Other) } }
        dash?.obj("dolby")?.arr("audio").orEmpty().mapNotNullTo(this) { it.obj()?.let { item -> parse(item, AudioStreamKind.Dolby) } }
        dash?.obj("flac")?.obj("audio")?.let { parse(it, AudioStreamKind.Lossless) }?.let(::add)
    }
}

internal fun favoritePageSize(requested: Int): Int = requested.coerceIn(1, 20)

internal fun bilibiliSearchData(root: JsonObject?): ProviderResult<JsonObject> {
    val code = root?.int("code") ?: -1
    if (code != 0) return ProviderResult.Failure(when (code) {
        -412, -352, -509 -> ProviderFailure.RateLimited("Bilibili search is temporarily limited")
        -101, -111, -403 -> ProviderFailure.Authentication("Bilibili search requires a valid session")
        else -> ProviderFailure.Unavailable("Bilibili search returned code $code")
    })
    val data = root?.obj("data")
        ?: return ProviderResult.Failure(ProviderFailure.Parse("Bilibili search omitted data"))
    if (data.text("v_voucher").isNotBlank()) {
        return ProviderResult.Failure(ProviderFailure.RateLimited("Bilibili search requires account verification"))
    }
    return ProviderResult.Success(data)
}

private suspend fun <T> guarded(block: suspend () -> ProviderResult<T>): ProviderResult<T> = try { block() } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) { ProviderResult.Failure(ProviderFailure.Network(error.message)) }
