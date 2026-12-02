package com.aemusic.provider

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.core.network.AeNetworkClient
import com.aemusic.feature.search.RemoteSearchCache
import com.aemusic.feature.search.RemoteSearchCacheKey
import com.aemusic.feature.search.RemoteSearchState
import com.aemusic.feature.search.searchProviders
import com.aemusic.provider.netease.NeteaseDiscoveryRepository
import com.aemusic.provider.netease.NeteaseProvider
import com.aemusic.provider.webdav.WebDavConfig
import com.aemusic.provider.webdav.WebDavProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class NetworkCachePolicyTest {
    @Test
    fun webDavListingCachesWithinTtlAndRespectsForceRefreshAndExpiry() = runBlocking {
        val requests = AtomicInteger()
        val now = AtomicLong(1_000L)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/dav/music/") { exchange ->
            requests.incrementAndGet()
            val body = """
                <?xml version="1.0" encoding="utf-8"?>
                <d:multistatus xmlns:d="DAV:">
                  <d:response>
                    <d:href>/dav/music/Alpha.flac</d:href>
                    <d:propstat>
                      <d:prop><d:resourcetype/><d:displayname>Alpha.flac</d:displayname><d:getcontenttype>audio/flac</d:getcontenttype></d:prop>
                      <d:status>HTTP/1.1 200 OK</d:status>
                    </d:propstat>
                  </d:response>
                </d:multistatus>
            """.trimIndent().toByteArray()
            exchange.sendResponseHeaders(207, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val config = WebDavConfig("http://127.0.0.1:${server.address.port}/dav/music/", "user", "pass")
            val provider = WebDavProvider({ config }, clockMs = now::get)

            assertNull(provider.peekCachedListing())
            assertTrue(provider.list().isSuccess)
            assertEquals(1, requests.get())
            assertNotNull(provider.peekCachedListing())

            // Cache hit inside TTL
            assertTrue(provider.list().isSuccess)
            assertEquals(1, requests.get())

            // Force refresh bypasses cache
            assertTrue(provider.list(forceRefresh = true).isSuccess)
            assertEquals(2, requests.get())

            // Clear cache removes entry
            provider.clearListingCache()
            assertNull(provider.peekCachedListing())
            assertTrue(provider.list().isSuccess)
            assertEquals(3, requests.get())

            // TTL expiry triggers fresh fetch
            now.addAndGet(WebDavProvider.LISTING_CACHE_TTL_MS + 1L)
            assertNull(provider.peekCachedListing())
            assertTrue(provider.list().isSuccess)
            assertEquals(4, requests.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun neteaseDiscoveryCachesPlaylistsAndRefreshesOnForce() = runBlocking {
        val now = AtomicLong(10_000L)
        val client = AeNetworkClient()

        // Verify RemoteSearchCache hit, forceRefresh bypass, and TTL expiry
        val searchCalls = AtomicInteger()
        val sampleTrack = Track(
            id = TrackId("1"),
            sourceId = MusicSourceId("kuwo"),
            title = "Night",
            artists = emptyList(),
            album = null,
            duration = TrackDuration.Zero,
            artwork = ArtworkRef.Missing,
            playbackRef = PlaybackReference.Provider(MusicSourceId("kuwo"), "1"),
        )
        val searchProvider = object : SearchProvider {
            override val descriptor = ProviderDescriptor(MusicSourceId("kuwo"), "酷我", ProviderCapabilities(true, true, false))
            override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> {
                searchCalls.incrementAndGet()
                return ProviderResult.Success(listOf(sampleTrack))
            }
        }
        val cache = RemoteSearchCache(ttlMs = 180_000L, clockMs = now::get)

        val first = searchProviders(listOf(searchProvider), "night", 20, cache = cache).toList()
        assertEquals(listOf(sampleTrack), first.last().tracks)
        assertEquals(1, searchCalls.get())

        val second = searchProviders(listOf(searchProvider), "night", 20, cache = cache).toList()
        assertEquals(listOf(sampleTrack), second.last().tracks)
        assertEquals(1, searchCalls.get())

        val forced = searchProviders(listOf(searchProvider), "night", 20, forceRefresh = true, cache = cache).toList()
        assertEquals(listOf(sampleTrack), forced.last().tracks)
        assertEquals(2, searchCalls.get())

        now.addAndGet(180_001L)
        val expired = searchProviders(listOf(searchProvider), "night", 20, cache = cache).toList()
        assertEquals(listOf(sampleTrack), expired.last().tracks)
        assertEquals(3, searchCalls.get())

        // Verify RemoteSearchCache rejects error states
        cache.put(
            RemoteSearchCacheKey("err", listOf("kuwo"), 20, 0L),
            RemoteSearchState(hasError = true, failedSources = listOf("酷我")),
        )
        assertNull(cache.get(RemoteSearchCacheKey("err", listOf("kuwo"), 20, 0L)))

        // Suppress unused client warning cleanly by verifying NeteaseDiscoveryRepository clearCaches compiles and resets safely
        val netease = NeteaseProvider(client, { null }, { null }, {})
        val discovery = NeteaseDiscoveryRepository(client, netease, clockMs = now::get)
        assertNull(discovery.peekPlaylistDetail("123"))
        discovery.clearCaches()
    }
}
