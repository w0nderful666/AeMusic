package com.aemusic.provider.webdav

import com.aemusic.provider.ResolvedStream
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

class WebDavMetadataOrphanTest {
    @Test fun interruptedCoverWriteCannotAccumulateUntrackedArtwork() = runBlocking {
        val base = File("build/tmp/webdav-metadata-orphan-tests").apply { mkdirs() }
        val cache = Files.createTempDirectory(base.toPath(), "case-").toFile()
        val orphan = File(cache, "interrupted.cover").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val client = OkHttpClient.Builder().followRedirects(false).build()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val header = "ID3".toByteArray(Charsets.US_ASCII) + byteArrayOf(4, 0, 0, 0, 0, 0, 0)
        server.createContext("/music/") { exchange ->
            exchange.responseHeaders.add("Content-Range", "bytes 0-9/10")
            exchange.sendResponseHeaders(206, header.size.toLong())
            exchange.responseBody.use { it.write(header) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/music/"
            val config = WebDavConfig(url, "", "")
            val track = webDavTrack(config, webDavRoot(config).resolve("Song.mp3")!!, "Song.mp3")
            WebDavMetadataRepository(cache, { ResolvedStream(url) }, client).enrich(track)
            assertFalse(orphan.exists())
            assertEquals(1, cache.listFiles().orEmpty().count { it.extension == "json" })
        } finally {
            server.stop(0)
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
            check(cache.canonicalFile.toPath().startsWith(base.canonicalFile.toPath()))
            cache.deleteRecursively()
        }
    }
}
