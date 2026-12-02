package com.aemusic.provider.navidrome

import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.PlaybackReference
import com.aemusic.provider.ProviderFailure
import com.aemusic.provider.ProviderResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromeProviderTest {
    private val settings = NavidromeConfig("https://music.example/library", "joe", "sesame")

    @Test
    fun authenticatedUrlMatchesSubsonicTokenExampleAndRetainsServerSubdirectory() {
        val url = navidromeUrl(settings, "search3", mapOf("query" to "风 & rain/雪"), "c19b2d")
        assertEquals("/library/rest/search3.view", url.encodedPath)
        assertEquals("26719a1196d2a940705a59634eb18eab", url.queryParameter("t"))
        assertEquals("c19b2d", url.queryParameter("s"))
        assertEquals("joe", url.queryParameter("u"))
        assertEquals("1.16.1", url.queryParameter("v"))
        assertEquals("json", url.queryParameter("f"))
        assertEquals("风 & rain/雪", url.queryParameter("query"))
        assertNull(url.queryParameter("p"))
        assertFalse(url.toString().contains("sesame"))
        assertFalse(settings.toString().contains("sesame"))
    }

    @Test
    fun eachAuthenticatedRequestUsesDifferentSalt() {
        assertNotEquals(navidromeUrl(settings, "getSong"), navidromeUrl(settings, "getSong"))
    }

    @Test
    fun credentialsAndQueryCannotBeEmbeddedInConfiguredServerUrl() {
        listOf("ftp://music.example", "https://joe:secret@music.example", "https://music.example?token=secret", "https://music.example/#secret").forEach { address ->
            assertTrue(runCatching { navidromeUrl(settings.copy(serverUrl = address), "stream") }.isFailure)
        }
    }

    @Test
    fun localHttpServerSupportsAuthenticatedSearchAndStreamUrls() {
        val local = settings.copy(serverUrl = "http://192.168.1.10:4533/music")
        for (method in listOf("search3", "stream", "getCoverArt")) {
            val url = navidromeUrl(local, method, mapOf("id" to "song"))
            assertEquals("http", url.scheme)
            assertEquals(4533, url.port)
            assertEquals("/music/rest/$method.view", url.encodedPath)
            assertEquals("joe", url.queryParameter("u"))
        }
    }

    @Test
    fun parserDistinguishesAuthenticationFailureAndMissingEnvelopeFromSuccess() {
        val success = Json.parseToJsonElement("""{"subsonic-response":{"status":"ok","version":"1.16.1"}}""")
        assertTrue(parseNavidromeResponse(success) is ProviderResult.Success)
        val failed = Json.parseToJsonElement("""{"subsonic-response":{"status":"failed","error":{"code":40,"message":"secret server payload"}}}""")
        val result = parseNavidromeResponse(failed) as ProviderResult.Failure
        assertTrue(result.reason is ProviderFailure.Authentication)
        assertFalse(result.reason.detail.orEmpty().contains("secret"))
        assertTrue((parseNavidromeResponse(Json.parseToJsonElement("{}")) as ProviderResult.Failure).reason is ProviderFailure.Parse)
    }

    @Test
    fun trackMapsDurationCoverAndScopedRawPlaybackId() {
        val song = Json.parseToJsonElement("""{"id":"song/1","title":"A Song","artist":"An Artist","album":"An Album","duration":187,"coverArt":"cover/2"}""").jsonObject
        val track = requireNotNull(navidromeTrack(song, settings))
        assertEquals(187_000L, track.duration.milliseconds)
        assertEquals("An Album", track.album?.title)
        assertEquals("An Artist", track.artists.single().name)
        val reference = track.playbackRef as PlaybackReference.Provider
        assertEquals("song/1", reference.mediaId)
        assertEquals(navidromeAccountScope(settings), reference.partId)
        val cover = (track.artwork as ArtworkRef.Reference).key.toHttpUrl()
        assertEquals("/library/rest/getCoverArt.view", cover.encodedPath)
        assertEquals("cover/2", cover.queryParameter("id"))
        assertEquals("600", cover.queryParameter("size"))
    }

    @Test
    fun differentAccountsAndServersHaveDifferentTrackIdentity() {
        val song = Json.parseToJsonElement("""{"id":"same-id","title":"A Song"}""").jsonObject
        assertNotEquals(navidromeTrack(song, settings)?.id, navidromeTrack(song, settings.copy(username = "another"))?.id)
        assertNotEquals(navidromeAccountScope(settings), navidromeAccountScope(settings.copy(serverUrl = "https://elsewhere.example/library")))
        assertEquals(navidromeAccountScope(settings), navidromeAccountScope(settings.copy(serverUrl = "https://music.example/library/")))
    }

    @Test
    fun incompleteOrNonAudioRowsDoNotBecomePlayableTracks() {
        listOf("{}", """{"id":"1","title":"Video","isVideo":true}""", """{"id":"1","title":"Directory","isDir":true}""").forEach {
            assertNull(navidromeTrack(Json.parseToJsonElement(it).jsonObject, settings))
        }
    }
}
