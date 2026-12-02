package com.aemusic.provider

import com.aemusic.provider.kuwo.parseKuwoSearchJson
import com.aemusic.provider.kuwo.parseKuwoSearchTrack
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class KuwoSearchJsonTest {
    @Test fun validJsonKeepsApostrophesAndTypography() {
        val result = parseKuwoSearchJson(Json, """{"SONGNAME":"Don't Stop ’Til You Get Enough"}""").obj()!!
        assertEquals("Don't Stop ’Til You Get Enough", result.text("SONGNAME"))
    }

    @Test fun singleQuotedApiResponsePreservesQuotesEscapesAndUnicode() {
        val result = parseKuwoSearchJson(Json, """{'SONGNAME':'Don't Stop', 'ARTIST':'Guns N\' Roses', 'ALBUM':'Live "At Home"', 'PATH':'a\\b', 'LINE':'a\nb', 'CN':'\u4e2d'}""").obj()!!
        assertEquals("Don't Stop", result.text("SONGNAME"))
        assertEquals("Guns N' Roses", result.text("ARTIST"))
        assertEquals("Live \"At Home\"", result.text("ALBUM"))
        assertEquals("a\\b", result.text("PATH"))
        assertEquals("a\nb", result.text("LINE"))
        assertEquals("中", result.text("CN"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedResponseIsRejected() {
        parseKuwoSearchJson(Json, "{'SONGNAME':'unterminated}")
    }

    @Test fun authoritativeSearchMetadataIsNotSplitAsVideoTitleNoise() {
        val track = parseKuwoSearchTrack(Json.parseToJsonElement("""{
            "MUSICRID":"MUSIC_42", "SONGNAME":"Don't Stop Believin'", "ARTIST":"Journey",
            "DURATION":"251", "ALBUM":"Escape"
        }"""))!!
        assertEquals("Don't Stop Believin'", track.title)
        assertEquals("Journey", track.artists.single().name)
        assertEquals(251000L, track.duration.milliseconds)
    }
}
