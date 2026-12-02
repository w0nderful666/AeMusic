package com.aemusic.provider

import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.updates.CustomSourceConfig
import com.aemusic.core.updates.SourceBundle
import com.aemusic.core.updates.SourceEndpoint
import com.aemusic.core.updates.SourcesSavedState
import com.aemusic.core.updates.SourcesState
import com.aemusic.core.updates.applyRules
import com.aemusic.core.updates.rollbackRules
import com.aemusic.core.updates.digest
import com.aemusic.core.updates.resolveUpdateUrl
import com.aemusic.core.updates.validateBundle
import com.aemusic.core.updates.validateSource
import com.aemusic.provider.custom.CustomSourceProvider
import com.aemusic.provider.custom.expandSourceTemplate
import com.aemusic.provider.custom.sourceField
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class CustomSourcesTest {
    private fun source(base: String = "http://example.test/") = CustomSourceConfig(
        id = "fixture", name = "Fixture", baseUrl = base,
        search = SourceEndpoint("search", parameters = mapOf("query" to "{query}", "page" to "{page}")),
        resolve = SourceEndpoint("resolve", "POST_JSON", mapOf("id" to "{id}", "quality" to "{quality}")),
    )

    @Test fun fieldsAndTemplatesHandleUnicodeWithoutExecutingExpressions() {
        val root = Json.parseToJsonElement("""{"data":{"rows":[{"title":"晚风"}]}}""")
        assertEquals("晚风", sourceField(root, "data.rows[0].title")?.toString()?.trim('"'))
        assertNull(sourceField(root, "data.rows.map(x)"))
        assertEquals("晚风 & rain", expandSourceTemplate("{query}", mapOf("query" to "晚风 & rain")))
        assertEquals("%E6%99%9A%E9%A3%8E%20%26%20rain", expandSourceTemplate("{query}", mapOf("query" to "晚风 & rain"), true))
        assertThrows(IllegalArgumentException::class.java) { expandSourceTemplate("{unknown}", emptyMap()) }
    }

    @Test fun serverCredentialsCannotBeImportedAsHeadersOrMovedToAnotherOrigin() {
        assertThrows(IllegalArgumentException::class.java) { validateSource(source().copy(baseUrl = "https://user:secret@example.test/")) }
        assertThrows(IllegalArgumentException::class.java) { validateSource(source().copy(search = SourceEndpoint("https://elsewhere.test/search"))) }
        assertThrows(IllegalArgumentException::class.java) { validateSource(source().copy(search = SourceEndpoint("search", headers = mapOf("Cookie" to "session=fixture")))) }
        assertThrows(IllegalArgumentException::class.java) { validateBundle(SourceBundle(sources = listOf(source(), source()))) }
        assertThrows(IllegalArgumentException::class.java) { validateBundle(SourceBundle(schemaVersion = 2, sources = listOf(source()))) }
    }

    @Test fun manualOverridesSurviveRuleApplyAndRollbackAcrossDifferentServers() {
        val manual = source().copy(name = "User edited")
        val a = SourceBundle(revision = 100, sources = listOf(source().copy(name = "Server A")))
        val b = SourceBundle(revision = 1, sources = listOf(source().copy(name = "Server B")))
        val old = SourcesSavedState(
            subscriptionUrl = "https://b.test/manifest.json", manual = listOf(manual),
            subscribed = a, installedSubscriptionUrl = "https://a.test/manifest.json",
        )
        val updated = old.applyRules(b)
        assertEquals(1L, updated.subscribed.revision)
        assertEquals("https://b.test/manifest.json", updated.installedSubscriptionUrl)
        assertEquals("User edited", SourcesState(manual = updated.manual, subscribed = updated.subscribed).configs.single().name)
        val restored = updated.rollbackRules()
        assertEquals(100L, restored.subscribed.revision)
        assertEquals("https://a.test/manifest.json", restored.installedSubscriptionUrl)
        assertEquals(listOf(manual), restored.manual)
    }

    @Test fun sameServerDowngradeIsRejectedAndRelativeUpdateAddressIsResolved() {
        val saved = SourcesSavedState(
            subscriptionUrl = "https://example.test/channel/manifest.json",
            installedSubscriptionUrl = "https://example.test/channel/manifest.json",
            subscribed = SourceBundle(revision = 100),
        )
        assertThrows(IllegalArgumentException::class.java) { saved.applyRules(SourceBundle(revision = 2)) }
        assertEquals("https://example.test/channel/rules.json", resolveUpdateUrl(saved.subscriptionUrl, "rules.json"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", digest("abc".toByteArray()))
    }

    @Test fun searchAndResolveUseIndependentServiceTokenAndActualQuality() = runBlocking {
        val cookie = AtomicReference<String?>("unset")
        val auth = AtomicReference<String?>()
        val query = AtomicReference<String?>()
        val body = AtomicReference<String?>()
        withServer { server, base ->
            server.createContext("/search") { exchange ->
                cookie.set(exchange.requestHeaders.getFirst("Cookie"))
                auth.set(exchange.requestHeaders.getFirst("Authorization"))
                query.set(exchange.requestURI.rawQuery)
                respond(exchange, """{"data":{"items":[{"id":"one","title":"晚风","artist":["歌手A","歌手B"],"durationMs":123000}],"hasMore":false}}""")
            }
            server.createContext("/resolve") { exchange ->
                body.set(exchange.requestBody.bufferedReader().use { it.readText() })
                respond(exchange, """{"data":{"url":"${base}media.wav","bitrate":320000,"codec":"mp4a.40.2","quality":"High AAC"}}""")
            }
            val provider = CustomSourceProvider(source(base), token = { "fixture-service-token" })
            val result = provider.search("晚风 & rain", 20) as ProviderResult.Success
            assertEquals(1, result.value.size)
            assertEquals(listOf("歌手A", "歌手B"), result.value.single().artists.map { it.name })
            assertEquals("custom:fixture", result.value.single().sourceId.value)
            assertNull(cookie.get())
            assertEquals("Bearer fixture-service-token", auth.get())
            assertTrue(query.get().orEmpty().contains("%E6%99%9A%E9%A3%8E"))
            val resolved = provider.resolve(result.value.single().playbackRef as PlaybackReference.Provider, StreamQuality.High) as ProviderResult.Success
            assertEquals(320_000L, resolved.value.bitrate)
            assertEquals("High AAC", resolved.value.qualityLabel)
            assertEquals("High", Json.parseToJsonElement(requireNotNull(body.get())).jsonObject["quality"]?.toString()?.trim('"'))
        }
    }

    @Test fun laterPageHttpFailureKeepsPreviouslyLoadedResults() = runBlocking {
        withServer { server, base ->
            server.createContext("/search") { exchange ->
                if (exchange.requestURI.query.contains("page=2")) respond(exchange, "unavailable", 503)
                else {
                    val rows = (1..20).joinToString(",") { """{"id":"$it","title":"Song $it"}""" }
                    respond(exchange, """{"data":{"items":[$rows],"hasMore":true}}""")
                }
            }
            val result = CustomSourceProvider(source(base)).search("song", 40) as ProviderResult.Success
            assertEquals(20, result.value.size)
            assertTrue(result.isPartial)
        }
    }

    @Test fun malformedMappingAndRateLimitingRemainDistinctFromEmptyResults() = runBlocking {
        withServer { server, base ->
            server.createContext("/search") { exchange -> respond(exchange, """{"unexpected":[]}""") }
            server.createContext("/limited") { exchange -> respond(exchange, "limited", 412) }
            val malformed = CustomSourceProvider(source(base)).search("song", 20) as ProviderResult.Failure
            assertTrue(malformed.reason is ProviderFailure.Parse)
            val limited = CustomSourceProvider(source(base).copy(search = SourceEndpoint("limited"))).search("song", 20) as ProviderResult.Failure
            assertTrue(limited.reason is ProviderFailure.RateLimited)
        }
    }

    @Test fun lyricsWithoutMetadataCannotBeAutomaticallyBound() = runBlocking {
        withServer { server, base ->
            server.createContext("/search") { exchange ->
                respond(exchange, """{"data":{"items":[{"id":"one","title":"晚风","artist":"歌手A","durationMs":123000}],"hasMore":false}}""")
            }
            server.createContext("/lyrics") { exchange -> respond(exchange, """{"data":{"lyrics":"[00:00.00]歌词"}}""") }
            server.createContext("/matched") { exchange ->
                respond(exchange, """{"data":{"title":"晚风","artist":"歌手A","durationMs":123000,"lyrics":"[00:00.00]歌词"}}""")
            }
            val provider = CustomSourceProvider(source(base).copy(lyrics = SourceEndpoint("lyrics")))
            val track = (provider.search("晚风", 20) as ProviderResult.Success).value.single()
            val unverified = provider.lyrics(track, "晚风").single()
            assertEquals(0, unverified.matchScore)
            assertEquals("Fixture", unverified.title)
            assertEquals("", unverified.artist)
            val matched = CustomSourceProvider(source(base).copy(lyrics = SourceEndpoint("matched"))).lyrics(track, "晚风").single()
            assertTrue(matched.matchScore >= 85)
            assertEquals("晚风", matched.title)
            assertEquals("歌手A", matched.artist)
        }
    }

    @Test fun repeatedPagesStopAfterTheFirstDuplicatePage() = runBlocking {
        val calls = java.util.concurrent.atomic.AtomicInteger()
        withServer { server, base ->
            server.createContext("/search") { exchange ->
                calls.incrementAndGet()
                val rows = (1..20).joinToString(",") { """{"id":"$it","title":"Song $it"}""" }
                respond(exchange, """{"data":{"items":[$rows],"hasMore":true}}""")
            }
            val result = CustomSourceProvider(source(base)).search("song", 100) as ProviderResult.Success
            assertEquals(20, result.value.size)
            assertEquals(2, calls.get())
        }
    }

    private suspend fun withServer(block: suspend (HttpServer, String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        try { block(server, "http://127.0.0.1:${server.address.port}/") }
        finally { server.stop(0) }
    }

    private fun respond(exchange: HttpExchange, text: String, status: Int = 200) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}

