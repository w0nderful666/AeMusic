package com.aemusic.core.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class NeteaseMetadataTest {
    @Test fun readsMetadataOnlyAndKeepsArtistNamesIntact() {
        val result = decodeNeteaseMetadata(comment("""{"musicId":123456,"musicName":"晴天","artist":[["AC/DC",1],["第二位艺人",2]],"album":"原专辑","duration":123000,"albumPic":"https://p1.music.126.net/cover.jpg","lyrics":"not an embedded lyric tag"}"""))!!
        assertEquals("123456", result.songId)
        assertEquals("晴天", result.title)
        assertEquals(listOf("AC/DC", "第二位艺人"), result.artists)
        assertEquals("原专辑", result.album)
        assertEquals(123_000L, result.durationMs)
        assertEquals("https://p1.music.126.net/cover.jpg", result.artworkUrl)
    }

    @Test fun supportsStringIdsArtistObjectsAndAlbumObjects() {
        val result = decodeNeteaseMetadata(comment("""{"musicId":"99999999999","musicName":"Song","artist":[{"name":"Artist"},"Another"],"album":{"name":"Album"},"duration":"1234"}"""))!!
        assertEquals("99999999999", result.songId)
        assertEquals(listOf("Artist", "Another"), result.artists)
        assertEquals("Album", result.album)
        assertEquals(1_234L, result.durationMs)
    }

    @Test fun malformedOrOversizedCommentsHaveNoMetadata() {
        for (input in listOf(null, "", "not a 163key comment", "163 key(Don't modify):not-base64!", "163 key(Don't modify):" + "A".repeat(40_000))) {
            assertNull(decodeNeteaseMetadata(input))
        }
        assertNull(decodeNeteaseMetadata(comment("[]")))
        assertNull(decodeNeteaseMetadata(comment("{}")))
        assertNull(decodeNeteaseMetadata(comment("[".repeat(20) + "0" + "]".repeat(20))))
    }

    @Test fun ignoresWrongFieldTypesAndImplausibleDurations() {
        val result = decodeNeteaseMetadata(comment("""{"musicId":-1,"musicName":true,"artist":[123,null,{"name":false}],"album":123,"duration":9223372036854775807,"albumPic":"https://p1.music.126.net/cover.jpg"}"""))!!
        assertNull(result.songId)
        assertNull(result.title)
        assertEquals(emptyList<String>(), result.artists)
        assertNull(result.album)
        assertNull(result.durationMs)
    }

    @Test fun remoteArtworkCannotCarryCredentialsOrUseAnArbitraryHost() {
        for (url in listOf("https://user:pass@p1.music.126.net/cover.jpg", "https://p1.music.126.net.evil.example/cover.jpg", "https://example.com/private.jpg", "file:///private.jpg", "https://p1.music.126.net:8443/cover.jpg")) {
            val result = decodeNeteaseMetadata(comment("""{"musicId":123,"albumPic":"$url"}"""))!!
            assertNull(result.artworkUrl)
        }
        val result = decodeNeteaseMetadata(comment("""{"musicId":123,"albumPic":"http://p3.music.126.net/cover.jpg?param=640y640"}"""))!!
        assertEquals("http://p3.music.126.net/cover.jpg?param=640y640", result.artworkUrl)
    }

    private fun comment(payload: String): String {
        val key = byteArrayOf(0x23, 0x31, 0x34, 0x6c, 0x6a, 0x6b, 0x5f, 0x21, 0x5c, 0x5d, 0x26, 0x30, 0x55, 0x3c, 0x27, 0x28)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return "163 key(Don't modify):" + Base64.getEncoder().encodeToString(cipher.doFinal(("music:" + payload).toByteArray(Charsets.UTF_8)))
    }
}
