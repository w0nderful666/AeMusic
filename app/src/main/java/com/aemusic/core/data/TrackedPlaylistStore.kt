package com.aemusic.core.data

import android.content.Context
import androidx.core.content.edit
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.netease.NeteaseDiscoveryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class TrackedPlaylist(
    val id: String,
    val source: String, // "netease" or "bilibili"
    val title: String,
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val creator: String? = null,
    val pinnedAtEpochMs: Long = System.currentTimeMillis(),
)

class TrackedPlaylistStore(
    context: Context,
    private val discoveryRepository: NeteaseDiscoveryRepository,
    private val bilibiliProvider: BilibiliProvider,
) {
    private val preferences = context.getSharedPreferences("aemusic_tracked_playlists", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val _playlists = MutableStateFlow<List<TrackedPlaylist>>(loadFromDisk())
    val playlists: StateFlow<List<TrackedPlaylist>> = _playlists.asStateFlow()

    private fun loadFromDisk(): List<TrackedPlaylist> {
        val raw = preferences.getString(KEY_TRACKED_LIST, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<TrackedPlaylist>>(raw) }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun updatePlaylists(change: (List<TrackedPlaylist>) -> List<TrackedPlaylist>) {
        val list = change(_playlists.value)
        _playlists.value = list
        preferences.edit { putString(KEY_TRACKED_LIST, json.encodeToString(list)) }
    }

    suspend fun addTracked(input: String): Result<TrackedPlaylist> = withContext(Dispatchers.IO) {
        val trimmed = input.trim()
        val bvMatch = Regex("""(BV[a-zA-Z0-9]+)""").find(trimmed)
        if (bvMatch != null) {
            val bvid = bvMatch.groupValues[1]
            when (val result = bilibiliProvider.collection(bvid)) {
                is ProviderResult.Success -> {
                    val collection = result.value
                    val item = TrackedPlaylist(
                        id = bvid,
                        source = "bilibili",
                        title = collection.title.ifBlank { bvid },
                        coverUrl = collection.artworkUrl,
                        trackCount = collection.parts.size,
                        creator = collection.author.ifBlank { "哔哩哔哩" },
                    )
                    updatePlaylists { mergeTrackedPlaylists(it, listOf(item)) }
                    Result.success(item)
                }
                is ProviderResult.Failure -> Result.failure(Exception("无法解析 B 站视频或合集: $bvid"))
            }
        } else {
            val playlistId = discoveryRepository.parsePlaylistId(trimmed)
                ?: return@withContext Result.failure(Exception("未识别到有效的网易云或 B 站歌单链接/ID"))
            when (val detailResult = discoveryRepository.fetchPlaylistDetail(playlistId)) {
                is ProviderResult.Success -> {
                    val detail = detailResult.value
                    val item = TrackedPlaylist(
                        id = detail.id,
                        source = "netease",
                        title = detail.name,
                        coverUrl = detail.coverUrl,
                        trackCount = detail.trackCount,
                        creator = detail.creator,
                    )
                    updatePlaylists { mergeTrackedPlaylists(it, listOf(item)) }
                    Result.success(item)
                }
                is ProviderResult.Failure -> {
                    Result.failure(Exception("获取网易云歌单失败"))
                }
            }
        }
    }

    fun addExplicit(item: TrackedPlaylist) {
        updatePlaylists { mergeTrackedPlaylists(it, listOf(item)) }
    }

    fun updateMetadata(source: String, id: String, coverUrl: String? = null, title: String? = null, trackCount: Int? = null) {
        updatePlaylists { updateTrackedMetadata(it, source, id, coverUrl, title, trackCount) }
    }

    fun mergePlaylists(list: List<TrackedPlaylist>) {
        updatePlaylists { mergeTrackedPlaylists(it, list) }
    }

    fun removeTracked(source: String, id: String) {
        updatePlaylists { removeTrackedPlaylist(it, source, id) }
    }

    fun moveTracked(source: String, id: String, offset: Int) {
        updatePlaylists { reorderTracked(it, source, id, offset) }
    }

    private companion object {
        const val KEY_TRACKED_LIST = "tracked_playlists_json"
    }
}

internal fun mergeTrackedPlaylists(current: List<TrackedPlaylist>, incoming: List<TrackedPlaylist>): List<TrackedPlaylist> {
    val remote = incoming.associateBy { it.source to it.id }
    val known = current.mapTo(hashSetOf()) { it.source to it.id }
    return current.map { item -> remote[item.source to item.id] ?: item } +
        incoming.distinctBy { it.source to it.id }.filterNot { it.source to it.id in known }
}

internal fun reorderTracked(
    playlists: List<TrackedPlaylist>,
    source: String,
    id: String,
    offset: Int,
): List<TrackedPlaylist> {
    if (offset == 0 || playlists.isEmpty()) return playlists
    val current = playlists.toMutableList()
    val from = current.indexOfFirst { it.source == source && it.id == id }
    if (from < 0) return playlists
    val to = (from + offset).coerceIn(current.indices)
    if (from == to) return playlists
    val item = current.removeAt(from)
    current.add(to, item)
    return current
}

internal fun removeTrackedPlaylist(playlists: List<TrackedPlaylist>, source: String, id: String): List<TrackedPlaylist> =
    playlists.filterNot { it.source == source && it.id == id }

internal fun updateTrackedMetadata(
    playlists: List<TrackedPlaylist>,
    source: String,
    id: String,
    coverUrl: String? = null,
    title: String? = null,
    trackCount: Int? = null,
): List<TrackedPlaylist> = playlists.map { item ->
    if (item.source == source && item.id == id) item.copy(
        coverUrl = coverUrl?.takeIf(String::isNotBlank) ?: item.coverUrl,
        title = title?.takeIf(String::isNotBlank) ?: item.title,
        trackCount = trackCount?.takeIf { it >= 0 } ?: item.trackCount,
    ) else item
}
