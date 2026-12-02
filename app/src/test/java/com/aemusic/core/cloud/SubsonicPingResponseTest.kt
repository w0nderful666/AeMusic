package com.aemusic.core.cloud

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SubsonicPingResponseTest {
    @Test fun acceptsSuccessfulSubsonicEnvelope() {
        assertEquals("Subsonic ping ok", parseSubsonicPingResponse("""{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""))
    }

    @Test fun rejectsAuthenticationFailureEvenWhenHttpSucceeded() {
        val error = assertThrows(IOException::class.java) {
            parseSubsonicPingResponse("""{"subsonic-response":{"status":"failed","error":{"code":40,"message":"sensitive account detail"}}}""")
        }
        assertEquals("Subsonic request failed (code 40)", error.message)
        assertFalse(error.message.orEmpty().contains("sensitive"))
    }

    @Test fun rejectsFailureWithoutAnErrorCode() {
        val error = assertThrows(IOException::class.java) {
            parseSubsonicPingResponse("""{"subsonic-response":{"status":"failed"}}""")
        }
        assertEquals("Subsonic request failed", error.message)
    }

    @Test fun rejectsHtmlAndMalformedOrUnrelatedJson() {
        listOf("<html>login</html>", "{", "[]", "{}", """{"status":"ok"}""", """{"subsonic-response":{}}""").forEach { payload ->
            val error = assertThrows(IOException::class.java) { parseSubsonicPingResponse(payload) }
            assertEquals("Invalid Subsonic response", error.message)
        }
    }

    @Test fun ignoresNonNumericErrorCodeInsteadOfEchoingIt() {
        val error = assertThrows(IOException::class.java) {
            parseSubsonicPingResponse("""{"subsonic-response":{"status":"failed","error":{"code":"sensitive detail"}}}""")
        }
        assertEquals("Subsonic request failed", error.message)
    }
}
