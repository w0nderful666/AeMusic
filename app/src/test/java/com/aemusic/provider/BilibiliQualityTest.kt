package com.aemusic.provider

import com.aemusic.provider.bilibili.parseAudioCandidates
import com.aemusic.provider.bilibili.signWbiParameters
import com.aemusic.provider.bilibili.wbiMixinKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class BilibiliQualityTest {
    private val candidates = parseAudioCandidates(Json.parseToJsonElement("""
        {
          "audio": [
            {"id":30216,"baseUrl":"https://example.test/low","bandwidth":64000,"mimeType":"audio/mp4","codecs":"mp4a.40.2"},
            {"id":30280,"baseUrl":"https://example.test/high","bandwidth":192000,"mimeType":"audio/mp4","codecs":"mp4a.40.2"}
          ],
          "dolby":{"audio":[{"id":30255,"base_url":"https://example.test/dolby","bandwidth":448000,"mime_type":"audio/mp4","codecs":"ec-3"}]},
          "flac":{"audio":{"id":30251,"baseUrl":"https://example.test/flac","bandwidth":960000,"mimeType":"audio/mp4","codecs":"fLaC"}}
        }
    """.trimIndent()).jsonObject)

    @Test fun highAndStandardSelectTheirAacRepresentations() {
        assertEquals(30280, orderStreamCandidates(candidates, StreamQuality.High).first().audioId)
        assertEquals(30216, orderStreamCandidates(candidates, StreamQuality.Standard).first().audioId)
        assertTrue(candidates.first { it.audioId == 30280 }.label!!.contains("192 kbps"))
    }

    @Test fun losslessRequiresFlacAndDoesNotMislabelDolby() {
        assertEquals(30251, orderStreamCandidates(candidates, StreamQuality.Lossless).first().audioId)
        assertFalse(candidates.first { it.audioId == 30255 }.lossless)
        assertEquals(AudioStreamKind.Dolby, candidates.first { it.audioId == 30255 }.kind)
        assertTrue(candidates.first { it.audioId == 30251 }.lossless)
    }

    @Test fun absentLosslessFallsBackToHighAacDespiteLargerDolbyBitrate() {
        val available = candidates.filterNot { it.lossless }
        assertEquals(30280, orderStreamCandidates(available, StreamQuality.Lossless).first().audioId)
    }

    @Test fun wbiSignatureUsesCanonicalSortedQuery() {
        val key = wbiMixinKey(
            "https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
            "https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png",
        )
        assertEquals("ea1db124af3c7062474693fa704f4ff8", key)
        assertEquals(
            "bar=514&baz=1919810&foo=114&wts=1702204169&w_rid=6149fdadf571698ca7e6a567265cd0ee",
            signWbiParameters(mapOf("foo" to "114", "bar" to "514", "baz" to "1919810"), key, 1702204169),
        )
    }

    @Test fun wbiEncodesUnicodeAndSpacesAndFiltersReservedCharacters() {
        val key = "ea1db124af3c7062474693fa704f4ff8"
        val signed = signWbiParameters(mapOf("bar" to "五一四", "foo" to "one one four!'()*", "w_rid" to "old"), key, 1)
        assertTrue(signed.startsWith("bar=%E4%BA%94%E4%B8%80%E5%9B%9B&foo=one%20one%20four&wts=1&w_rid="))
        assertFalse(signed.contains("old"))
    }
}
