package com.aemusic.core.cloud

import com.aemusic.core.data.TrackedPlaylist
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

internal fun cloudServerUrl(value: String): HttpUrl {
    val url = value.trim().toHttpUrl()
    require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
        "Use an HTTP or HTTPS server URL without credentials, query or fragment"
    }
    return url
}

internal fun webDavTargetUrl(server: String, path: String): HttpUrl {
    val base = cloudServerUrl(server)
    val segments = path.trim().trim('/').ifBlank { "AeMusic/playlists.json" }.split('/')
    require(segments.none { it.isBlank() || it == "." || it == ".." || '\\' in it || ':' in it }) { "Invalid WebDAV path" }
    return base.newBuilder().apply {
        if (base.pathSegments.lastOrNull() != "") addPathSegment("")
        segments.forEach(::addPathSegment)
        if (!segments.last().endsWith(".json", true)) addPathSegment("playlists.json")
    }.build()
}

internal fun validatedTrackedPlaylists(items: List<TrackedPlaylist>): List<TrackedPlaylist> {
    require(items.size <= 10_000) { "Too many tracked playlists" }
    require(items.all { it.source in setOf("netease", "bilibili") && it.id.isNotBlank() && it.title.length <= 2_000 }) {
        "Invalid tracked playlist backup"
    }
    return items.distinctBy { it.source to it.id }
}

internal fun safeCloudFailure(error: Exception): IOException {
    val message = error.message.orEmpty()
    val status = Regex("^(?:WebDAV directory: )?HTTP (\\d{3})(?: |$)").find(message)?.groupValues?.get(1)
    val safe = when {
        status != null -> "Cloud request failed (HTTP $status)"
        Regex("^Subsonic request failed(?: \\(code \\d+\\))?$").matches(message) -> message
        error is IllegalArgumentException -> "Check the HTTP or HTTPS server URL and remote path"
        else -> "Cloud request failed. Check network, server and credentials."
    }
    return IOException(safe)
}
