package com.aemusic.provider.webdav

import com.aemusic.core.model.PlaybackReference
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.StreamQuality
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class WebDavProviderTest {
    private val config = WebDavConfig("http://music.example:8080/dav/music", "listener", "secret-password")

    @Test fun multistatusPreservesUnicodeAndFiltersNonAudioSelfAndForeignEntries() {
        val root = webDavRoot(config)
        val xml = listing(
            response("/dav/music/", "collection", "Library"),
            response("/dav/music/专辑%20A/", "collection", "专辑 A"),
            response("/dav/music/春天%20%26%20雨.flac", "", "春天 &amp; 雨.flac", "audio/flac", "1024"),
            response("/dav/music/notes.txt", "", "Notes"),
            response("https://other.example/track.mp3", "", "Foreign", "audio/mpeg"),
            response("/dav/private/track.mp3", "", "Outside", "audio/mpeg"),
            response("/dav/music/deeper/song.mp3", "", "Not immediate", "audio/mpeg"),
        )
        val result = parseWebDavListing(xml, config, root)
        assertNull(result.parentUrl)
        assertEquals(listOf("专辑 A", "春天 & 雨.flac"), result.entries.map { it.name })
        val file = result.entries[1]
        assertEquals(1024L, file.sizeBytes)
        assertEquals("春天 & 雨", file.track?.title)
        assertTrue(file.url.contains("%26"))
        assertTrue(file.url.contains("%E6"))
        assertFalse(file.track.toString().contains(config.password))
        assertFalse(file.track?.id?.value.orEmpty().contains("music.example"))
    }

    @Test fun namespacedGoodPropstatWinsAndFailedPropertiesCannotInventFolders() {
        val xml = """<multistatus xmlns="DAV:"><response><href>/dav/music/song.mp3</href>
            <propstat><prop><resourcetype><collection/></resourcetype><displayname>Wrong</displayname></prop><status>HTTP/1.1 404 Not Found</status></propstat>
            <propstat><prop><resourcetype/><displayname>Song.mp3</displayname><getcontenttype>audio/mpeg</getcontenttype></prop><status>HTTP/1.1 200 OK</status></propstat>
            </response></multistatus>"""
        val file = parseWebDavListing(xml, config, webDavRoot(config)).entries.single()
        assertFalse(file.isDirectory)
        assertEquals("Song.mp3", file.name)
        assertEquals("Song", file.track?.title)
    }

    @Test fun relativeHrefsAndParentCannotEscapeConfiguredRoot() {
        val root = webDavRoot(config)
        val folder = webDavDirectory(root, "Album/")
        val result = parseWebDavListing(listing(response("song.ogg", "", "Song.ogg", "audio/ogg")), config, folder)
        assertEquals(root.toString(), result.parentUrl)
        assertEquals("http://music.example:8080/dav/music/Album/song.ogg", result.entries.single().url)
        for (path in listOf("../private/", "http://other.example/music/", "/dav/music-other/", "/dav/music/a%2f../private/", "/dav/music/?token=secret")) {
            assertThrows(IllegalArgumentException::class.java) { webDavDirectory(root, path) }
        }
    }

    @Test fun untrustedXmlCannotExpandExternalEntities() {
        val xml = """<!DOCTYPE data [<!ENTITY leak SYSTEM "file:///not-readable">]><d:multistatus xmlns:d="DAV:">&leak;</d:multistatus>"""
        assertThrows(IllegalArgumentException::class.java) { parseWebDavListing(xml, config, webDavRoot(config)) }
        assertThrows(IllegalArgumentException::class.java) { parseWebDavListing("<html>Login</html>", config, webDavRoot(config)) }
    }

    @Test fun manyFilesHaveAnExplicitBoundRatherThanAnUnboundedScreen() {
        val xml = listing(*(0..MAX_WEBDAV_ENTRIES).map { response("song$it.mp3", "", "Song $it", "audio/mpeg") }.toTypedArray())
        val result = parseWebDavListing(xml, config, webDavRoot(config))
        assertEquals(MAX_WEBDAV_ENTRIES, result.entries.size)
        assertTrue(result.isTruncated)
    }

    @Test fun playbackAddsAuthenticationAtResolveAndRejectsAccountChanges() = runBlocking {
        var current = config
        val provider = WebDavProvider({ current })
        val track = parseWebDavListing(listing(response("A%20B.mp3", "", "A B.mp3", "audio/mpeg")), config, webDavRoot(config)).entries.single().track!!
        val reference = track.playbackRef as PlaybackReference.Provider
        assertEquals("A%20B.mp3", reference.mediaId)
        assertFalse(track.toString().contains(config.password))
        val stream = (provider.resolve(reference, StreamQuality.Auto) as ProviderResult.Success).value
        assertEquals("http://music.example:8080/dav/music/A%20B.mp3", stream.uri)
        assertEquals(Credentials.basic(config.username, config.password), stream.headers["Authorization"])
        assertNull(stream.cacheKey)
        current = config.copy(username = "different")
        assertNotEquals(webDavScope(config), webDavScope(current))
        assertTrue((provider.resolve(reference, StreamQuality.Auto) as ProviderResult.Failure).reason is ProviderFailure.Authentication)
    }

    @Test fun authenticatedPropfindListsWithoutDownloadingMusic() = runBlocking {
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/dav/music/") { exchange ->
            requests.incrementAndGet()
            val correct = exchange.requestMethod == "PROPFIND" && exchange.requestHeaders.getFirst("Depth") == "1" &&
                exchange.requestHeaders.getFirst("Authorization") == Credentials.basic("listener", "secret-password")
            val body = listing(response("Song.mp3", "", "Song.mp3", "audio/mpeg")).toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/xml; charset=utf-8")
            exchange.sendResponseHeaders(if (correct) 207 else 401, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val local = config.copy(serverUrl = "http://127.0.0.1:${server.address.port}/dav/music/")
            val result = WebDavProvider({ local }).list().getOrThrow()
            assertEquals("Song", result.entries.single().track?.title)
            assertEquals(1, requests.get())
        } finally {
            server.stop(0)
        }
    }

    @Test fun deniedListingReturnsControlledMessageWithoutRequestCredentials() = runBlocking {
        val result = WebDavProvider({ config.copy(serverUrl = "http://listener:secret@music.example") }).list()
        assertTrue(result.isFailure)
        assertFalse(result.exceptionOrNull()?.message.orEmpty().contains("secret"))
        assertNull(result.exceptionOrNull()?.cause)
    }

    @Test fun anonymousMusicDoesNotSendEmptyBasicCredentials() = runBlocking {
        val anonymous = config.copy(username = "", password = "")
        val track = webDavTrack(anonymous, webDavRoot(anonymous).resolve("Song.mp3")!!, "Song.mp3")
        val stream = (WebDavProvider({ anonymous }).resolve(track.playbackRef as PlaybackReference.Provider) as ProviderResult.Success).value
        assertNull(stream.headers["Authorization"])
    }

    @Test fun resolvedStreamCanReadAuthenticatedHttpByteRange() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val bytes = byteArrayOf(73, 68, 51, 4)
        server.createContext("/music/Song.mp3") { exchange ->
            val correct = exchange.requestMethod == "GET" && exchange.requestHeaders.getFirst("Range") == "bytes=1-2" &&
                exchange.requestHeaders.getFirst("Authorization") == Credentials.basic("listener", "secret-password")
            exchange.responseHeaders.add("Content-Type", "audio/mpeg")
            exchange.responseHeaders.add("Content-Range", "bytes 1-2/4")
            exchange.sendResponseHeaders(if (correct) 206 else 401, 2)
            exchange.responseBody.use { it.write(bytes.copyOfRange(1, 3)) }
        }
        server.start()
        try {
            val local = config.copy(serverUrl = "http://127.0.0.1:${server.address.port}/music/")
            val track = webDavTrack(local, webDavRoot(local).resolve("Song.mp3")!!, "Song.mp3")
            val stream = (WebDavProvider({ local }).resolve(track.playbackRef as PlaybackReference.Provider) as ProviderResult.Success).value
            val request = okhttp3.Request.Builder().url(stream.uri).header("Range", "bytes=1-2")
                .apply { stream.headers.forEach { (name, value) -> header(name, value) } }.build()
            okhttp3.OkHttpClient().newCall(request).execute().use { response ->
                assertEquals(206, response.code)
                org.junit.Assert.assertArrayEquals(bytes.copyOfRange(1, 3), response.body.bytes())
            }
        } finally { server.stop(0) }
    }

    private fun listing(vararg responses: String) = """<d:multistatus xmlns:d="DAV:">${responses.joinToString("")}</d:multistatus>"""

    private fun response(href: String, resourceType: String, name: String, mime: String = "", size: String = "0") =
        """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>${if (resourceType == "collection") "<d:collection/>" else ""}</d:resourcetype><d:displayname>$name</d:displayname><d:getcontenttype>$mime</d:getcontenttype><d:getcontentlength>$size</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""
}
