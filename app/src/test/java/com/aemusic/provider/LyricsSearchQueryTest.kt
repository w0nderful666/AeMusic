package com.aemusic.provider

import com.aemusic.provider.lyrics.lrclibSearchUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class LyricsSearchQueryTest {
    @Test fun manualArtistAndTitleUseFreeTextInsteadOfExactTrackName() {
        val url = lrclibSearchUrl("陈奕迅 富士山下 (Live)", "").toHttpUrl()
        assertEquals("陈奕迅 富士山下 (Live)", url.queryParameter("q"))
        assertNull(url.queryParameter("track_name"))
    }
    @Test fun knownMetadataUsesSeparateExactFieldsAndEscapesPunctuation() {
        val url = lrclibSearchUrl("Love & Life", "A + B").toHttpUrl()
        assertEquals("Love & Life", url.queryParameter("track_name"))
        assertEquals("A + B", url.queryParameter("artist_name"))
        assertNull(url.queryParameter("q"))
    }
}
