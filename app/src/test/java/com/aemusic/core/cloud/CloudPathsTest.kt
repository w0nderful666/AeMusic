package com.aemusic.core.cloud

import com.aemusic.core.data.TrackedPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CloudPathsTest {
    @Test fun davRootSurvivesNestedAndNonAsciiPaths() {
        val url = webDavTargetUrl("https://example.com/remote.php/dav/files/alice", "/我的歌单/备份.json")
        assertEquals(listOf("remote.php", "dav", "files", "alice", "我的歌单", "备份.json"), url.pathSegments)
        assertEquals(null, url.query)
    }

    @Test fun defaultPathCreatesNamedFileUnderDavRoot() {
        assertEquals("https://example.com/dav/AeMusic/playlists.json", webDavTargetUrl("https://example.com/dav/", "").toString())
        assertEquals("https://example.com/dav/music/playlists.json", webDavTargetUrl("https://example.com/dav", "music").toString())
    }

    @Test fun refusesTraversalAndCredentialBearingServerUrls() {
        assertThrows(IllegalArgumentException::class.java) { webDavTargetUrl("https://example.com/dav", "../other.json") }
        assertThrows(IllegalArgumentException::class.java) { cloudServerUrl("https://alice:secret@example.com") }
        assertThrows(IllegalArgumentException::class.java) { cloudServerUrl("ftp://example.com") }
        assertThrows(IllegalArgumentException::class.java) { cloudServerUrl("https://example.com?token=secret") }
    }

    @Test fun rejectsUnsupportedCloudPlaylistPayloadBeforeMerge() {
        assertThrows(IllegalArgumentException::class.java) {
            validatedTrackedPlaylists(listOf(TrackedPlaylist("id", "unknown", "Title")))
        }
    }

    @Test fun localHttpDavPreservesPortAndRootPath() {
        assertEquals("http://192.168.1.10:8080/dav/AeMusic/playlists.json",
            webDavTargetUrl("http://192.168.1.10:8080/dav/", "").toString())
    }

    @Test fun networkDiagnosticsCannotExposeSignedRequestUrls() {
        val failure = safeCloudFailure(java.io.IOException("Failed https://example.com/ping?u=alice&t=secret&s=salt"))
        assertEquals("Cloud request failed. Check network, server and credentials.", failure.message)
        assertEquals(null, failure.cause)
        assertEquals("Cloud request failed (HTTP 401)", safeCloudFailure(IllegalStateException("HTTP 401 Unauthorized")).message)
    }
}
