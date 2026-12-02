package com.aemusic.provider.webdav

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.PlaybackReference
import com.aemusic.provider.ResolvedStream
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class WebDavMetadataRepositoryTest {
    private val clients = mutableListOf<OkHttpClient>()
    private val servers = mutableListOf<HttpServer>()
    private lateinit var cache: File

    @Before fun prepare() {
        val base = File("build/tmp/webdav-metadata-tests").apply { mkdirs() }
        cache = Files.createTempDirectory(base.toPath(), "case-").toFile()
    }

    @After fun cleanup() {
        servers.forEach { it.stop(0) }
        clients.forEach { it.dispatcher.executorService.shutdownNow(); it.connectionPool.evictAll() }
        check(cache.canonicalFile.toPath().startsWith(File("build/tmp/webdav-metadata-tests").canonicalFile.toPath()))
        cache.deleteRecursively()
    }

    @Test fun ignoredRangeResponseStillHasAHardReadLimit() = runBlocking {
        var range: String? = null
        var authorization: String? = null
        val server = server { exchange ->
            range = exchange.requestHeaders.getFirst("Range")
            authorization = exchange.requestHeaders.getFirst("Authorization")
            val bytes = ByteArray(256 * 1_024) { 7 }
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            runCatching { exchange.responseBody.use { it.write(bytes) } }
        }
        val bytes = readAudioPrefix(client(), ResolvedStream(url(server), mapOf("Authorization" to "Basic test-secret")), 8_192)
        assertEquals(8_192, bytes.size)
        assertEquals("bytes=0-8191", range)
        assertEquals("Basic test-secret", authorization)
    }

    @Test fun completeSmallTagsStopBeforeDownloadingTheAudioBody() = runBlocking {
        val header = taggedAudio("Actual title")
        val server = server { exchange ->
            exchange.responseHeaders.add("Content-Range", "bytes 0-${MAX_PREFIX_BYTES - 1}/20000000")
            exchange.sendResponseHeaders(206, MAX_PREFIX_BYTES.toLong())
            runCatching { exchange.responseBody.use { stream ->
                stream.write(header)
                val rest = ByteArray(64 * 1_024 - header.size)
                stream.write(rest)
                stream.flush()
                repeat(63) { stream.write(ByteArray(64 * 1_024)) }
            } }
        }
        val bytes = readAudioPrefix(client(), ResolvedStream(url(server)), stopWhenTagsComplete = true)
        assertEquals(64 * 1_024, bytes.size)
    }

    @Test fun cachedTagsArtworkAndLyricsSurviveRepositoryRecreationWithoutCredentials() = runBlocking {
        val requests = AtomicInteger()
        val server = server { exchange ->
            requests.incrementAndGet()
            val body = taggedAudio("Actual title", withPicture = true)
            exchange.responseHeaders.add("Content-Range", "bytes 0-${body.size - 1}/${body.size}")
            exchange.sendResponseHeaders(206, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val config = WebDavConfig(url(server), "listener", "test-secret")
        val track = webDavTrack(config, webDavRoot(config).resolve("Song.mp3")!!, "Song.mp3")
        val stream = ResolvedStream(url(server), mapOf("Authorization" to "Basic test-secret"))
        val repository = WebDavMetadataRepository(cache, { stream }, client())
        val result = repository.enrich(track, "etag:first")
        assertEquals("Actual title", result.title)
        assertEquals("Actual artist", result.artists.single().name)
        assertEquals("Actual album", result.album?.title)
        assertEquals(track.id, result.id)
        assertEquals(track.playbackRef, result.playbackRef)
        assertTrue(File(java.net.URI((result.artwork as ArtworkRef.Reference).key)).isFile)
        assertEquals("[00:01.00]test line", repository.embeddedLyrics(track))
        val reopened = WebDavMetadataRepository(cache, { error("Cache hit must not resolve a stream") }, client())
        assertEquals("Actual title", reopened.enrich(track, "etag:first").title)
        assertEquals(1, requests.get())
        val json = cache.listFiles()!!.single { it.extension == "json" }.readText()
        assertFalse(json.contains("test-secret"))
        assertFalse(json.contains("127.0.0.1"))
        assertFalse(json.contains("Authorization"))
    }

    @Test fun changedFingerprintRefreshesMetadataButTransientFailureDoesNotHammerServer() = runBlocking {
        val requests = AtomicInteger()
        val server = server { exchange ->
            val request = requests.incrementAndGet()
            if (request >= 3) {
                exchange.sendResponseHeaders(503, -1)
                exchange.close()
            } else {
                val body = taggedAudio("Title $request")
                exchange.responseHeaders.add("Content-Range", "bytes 0-${body.size - 1}/${body.size}")
                exchange.sendResponseHeaders(206, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        val config = WebDavConfig(url(server), "", "")
        val track = webDavTrack(config, webDavRoot(config).resolve("Song.mp3")!!, "Song.mp3")
        val repository = WebDavMetadataRepository(cache, { ResolvedStream(url(server)) }, client())
        assertEquals("Title 1", repository.enrich(track, "first").title)
        assertEquals("Title 2", repository.enrich(track, "second").title)
        assertEquals("Song", repository.enrich(track, "third").title)
        assertEquals("Song", repository.enrich(track, "third").title)
        assertEquals(3, requests.get())
    }

    @Test fun crossOriginRedirectDropsAuthorizationButKeepsBoundedRange() = runBlocking {
        var seenAuthorization: String? = "not requested"
        var seenRange: String? = null
        val target = server { exchange ->
            seenAuthorization = exchange.requestHeaders.getFirst("Authorization")
            seenRange = exchange.requestHeaders.getFirst("Range")
            exchange.sendResponseHeaders(200, 3)
            exchange.responseBody.use { it.write(byteArrayOf(1, 2, 3)) }
        }
        val origin = server { exchange ->
            exchange.responseHeaders.add("Location", url(target))
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        assertEquals(3, readAudioPrefix(client(), ResolvedStream(url(origin), mapOf("Authorization" to "Basic private")), 16).size)
        assertEquals(null, seenAuthorization)
        assertEquals("bytes=0-15", seenRange)
    }

    @Test fun cancelledRequestDoesNotWriteANegativeCacheEntry() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val server = server { exchange ->
            exchange.responseHeaders.add("Content-Range", "bytes 0-1023/1024")
            exchange.sendResponseHeaders(206, 1_024)
            runCatching { exchange.responseBody.use {
                it.write(1)
                it.flush()
                started.countDown()
                release.await(2, TimeUnit.SECONDS)
            } }
        }
        val config = WebDavConfig(url(server), "", "")
        val track = webDavTrack(config, webDavRoot(config).resolve("Song.mp3")!!, "Song.mp3")
        val repository = WebDavMetadataRepository(cache, { ResolvedStream(url(server)) }, client())
        val job = launch { repository.enrich(track) }
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { assertTrue(started.await(5, TimeUnit.SECONDS)) }
            job.cancelAndJoin()
            assertTrue(cache.listFiles().orEmpty().isEmpty())
        } finally { release.countDown() }
    }

    private fun server(handler: com.sun.net.httpserver.HttpHandler): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also {
            it.createContext("/", handler)
            it.start()
            servers += it
        }

    private fun client(): OkHttpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(10, TimeUnit.SECONDS).build().also { clients += it }

    private fun url(server: HttpServer) = "http://127.0.0.1:${server.address.port}/music/"

    private fun taggedAudio(title: String, withPicture: Boolean = false): ByteArray {
        fun synchsafe(value: Int) = byteArrayOf((value shr 21 and 127).toByte(), (value shr 14 and 127).toByte(),
            (value shr 7 and 127).toByte(), (value and 127).toByte())
        fun frame(id: String, data: ByteArray) = id.toByteArray(Charsets.US_ASCII) + synchsafe(data.size) + byteArrayOf(0, 0) + data
        fun text(value: String) = byteArrayOf(3) + value.toByteArray(Charsets.UTF_8)
        val picture = if (withPicture) frame("APIC", byteArrayOf(3) + "image/jpeg".toByteArray() + byteArrayOf(0, 3, 0, -1, -40, -1, -32)) else byteArrayOf()
        val payload = frame("TIT2", text(title)) + frame("TPE1", text("Actual artist")) + frame("TALB", text("Actual album")) +
            frame("USLT", byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "[00:01.00]test line".toByteArray()) + picture
        return "ID3".toByteArray(Charsets.US_ASCII) + byteArrayOf(4, 0, 0) + synchsafe(payload.size) + payload
    }
}
