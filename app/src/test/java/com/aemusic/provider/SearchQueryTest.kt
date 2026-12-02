package com.aemusic.provider

import com.aemusic.core.model.*
import com.aemusic.provider.bilibili.bilibiliSearchData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SearchQueryTest {
    @Test fun keyboardFormattingIsNormalizedWithoutDroppingMeaningfulWords() {
        assertEquals("Don't Stop(Live) 歌手", normalizeSearchQuery("  Ｄｏｎ’ｔ　Ｓｔｏｐ（Live）\u200b\n歌手  "))
        assertEquals("晴天 周杰伦", normalizeSearchQuery("晴天\t\u00a0周杰伦"))
    }

    @Test fun suggestionsAreBoundedAndKeepTheirChoiceExplicit() {
        val suggestions = suggestedSearchQueries("周杰伦 - 晴天")
        assertEquals(listOf("周杰伦 晴天", "晴天 周杰伦", "晴天"), suggestions)
        assertTrue(suggestedSearchQueries("晴天").isEmpty())
        assertEquals("歌曲", suggestedSearchQueries("歌曲 (Live)").last())
    }

    @Test fun titleAndArtistWordsCanMatchAcrossMetadataFields() {
        val song = track("七里香", "周杰伦")
        assertTrue(searchRelevance(song, "七里香 周杰伦") > 0)
        assertTrue(searchRelevance(song, "周杰伦 七里香") > 0)
        assertEquals(0, searchRelevance(song, "七里香 陈奕迅"))
        assertTrue(searchRelevance(song, "七里香") > searchRelevance(song, "周杰伦"))
    }

    @Test fun generatedSourceQueryPreservesVersionsAndPunctuation() {
        assertEquals("Don't Stop (Live) Artist", SourceSelectionEngine.defaultQuery(track("Don't Stop (Live)", "Artist")))
        assertEquals("Artist - Song (Remix)", SourceSelectionEngine.defaultQuery(track("Artist - Song (Remix)", "Artist")))
    }

    @Test fun biliVoucherIsRateLimitedEvenWhenEnvelopeReportsSuccess() {
        val response = bilibiliSearchData(Json.parseToJsonElement("""{"code":0,"data":{"v_voucher":"public-fixture"}}""").jsonObject)
        assertTrue((response as ProviderResult.Failure).reason is ProviderFailure.RateLimited)
        val empty = bilibiliSearchData(Json.parseToJsonElement("""{"code":0,"data":{"numResults":0,"result":[]}}""").jsonObject)
        assertTrue(empty is ProviderResult.Success)
    }

    @Test fun transportFailuresRemainActionableInsteadOfBecomingZeroResults() {
        assertTrue(searchRequestFailure(IOException("HTTP 429")) is ProviderFailure.RateLimited)
        assertTrue(searchRequestFailure(IOException("HTTP 403")) is ProviderFailure.Authentication)
        assertTrue(searchRequestFailure(IOException("HTTP 503")) is ProviderFailure.Unavailable)
        assertTrue(searchRequestFailure(IOException("connection closed")) is ProviderFailure.Network)
    }

    private fun track(title: String, artist: String) = Track(
        TrackId("fixture"), MusicSourceId("fixture"), title, listOf(Artist(artist)), null,
        TrackDuration.Zero, ArtworkRef.Missing, PlaybackReference.Provider(MusicSourceId("fixture"), "fixture"),
    )
}
