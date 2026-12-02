package com.aemusic.provider.webdav

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class WebDavMusicDirectoryTest {
    private val settings = WebDavConfig("http://music.example:8080/dav/", "listener", "secret", "/Albums/我的 音乐/")

    @Test fun configuredFolderIsAppendedToDavUrlWithUnicodeAndPortPreserved() {
        val url = webDavMusicDirectory(settings)
        assertEquals("http", url.scheme)
        assertEquals(8080, url.port)
        assertEquals(listOf("dav", "Albums", "我的 音乐", ""), url.pathSegments)
        assertEquals("https", webDavMusicDirectory(settings.copy(serverUrl = "https://music.example/dav/")).scheme)
        assertEquals(webDavRoot(settings), webDavMusicDirectory(settings.copy(musicPath = "/")))
    }

    @Test fun configuredFolderCannotCarryAnotherHostQueryOrTraversal() {
        for (path in listOf("../private", "http://other.example/Music", "Music?token=secret", "Music#x", "Music\\private", "A//B")) {
            assertThrows(IllegalArgumentException::class.java) { webDavMusicDirectory(settings.copy(musicPath = path)) }
        }
    }

    @Test fun changingStartFolderDoesNotInvalidateStoredSongIdentity() {
        val movedStart = settings.copy(musicPath = "/Other/")
        val url = webDavRoot(settings).resolve("Albums/song.mp3")!!
        assertEquals(webDavScope(settings), webDavScope(movedStart))
        assertEquals(webDavTrack(settings, url, "song.mp3"), webDavTrack(movedStart, url, "song.mp3"))
    }

    @Test fun initialRequestOpensConfiguredDirectoryInsteadOfDavRoot() = runBlocking {
        val path = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/dav/") { exchange ->
            path.set(exchange.requestURI.rawPath)
            val body = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>song.mp3</d:href><d:propstat><d:prop><d:resourcetype/><d:displayname>Song.mp3</d:displayname></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""".toByteArray()
            exchange.sendResponseHeaders(207, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val local = settings.copy(serverUrl = "http://127.0.0.1:${server.address.port}/dav/", musicPath = "/Music/")
            val listing = WebDavProvider({ local }).list().getOrThrow()
            assertEquals("/dav/Music/", path.get())
            assertEquals("Song", listing.entries.single().track?.title)
            assertEquals(null, listing.parentUrl)
        } finally { server.stop(0) }
    }
}
