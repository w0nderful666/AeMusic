package com.aemusic.feature.common

import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.netease.OnlinePlaylistDetail

fun BilibiliProvider.peekTrackedPlaylist(tracked: TrackedPlaylist): OnlinePlaylistDetail? {
    if (!tracked.id.startsWith("BV", ignoreCase = true)) {
        return peekFavoriteFolderDetail(
            tracked.id,
            tracked.title,
            tracked.coverUrl,
            tracked.creator,
            tracked.trackCount,
        )
    }
    val coll = peekCollection(tracked.id) ?: return null
    return OnlinePlaylistDetail(
        id = tracked.id,
        name = coll.title,
        coverUrl = coll.artworkUrl.orEmpty(),
        creator = coll.author,
        description = "B站视频合集",
        playCount = 0L,
        trackCount = coll.parts.size,
        tracks = tracks(coll),
    )
}

suspend fun BilibiliProvider.loadTrackedPlaylist(
    tracked: TrackedPlaylist,
    forceRefresh: Boolean = false,
): ProviderResult<OnlinePlaylistDetail> {
    if (!tracked.id.startsWith("BV", ignoreCase = true)) {
        return favoriteFolderDetail(
            tracked.id,
            tracked.title,
            tracked.coverUrl,
            tracked.creator,
            tracked.trackCount,
            forceRefresh,
        )
    }
    return when (val collection = collection(tracked.id, forceRefresh = forceRefresh)) {
        is ProviderResult.Success -> ProviderResult.Success(
            OnlinePlaylistDetail(
                id = tracked.id,
                name = collection.value.title,
                coverUrl = collection.value.artworkUrl.orEmpty(),
                creator = collection.value.author,
                description = "B站视频合集",
                playCount = 0L,
                trackCount = collection.value.parts.size,
                tracks = tracks(collection.value),
            ),
        )
        is ProviderResult.Failure -> collection
    }
}
