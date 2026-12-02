package com.aemusic.provider

import org.junit.Assert.*
import org.junit.Test

class ResolvedStreamPolicyTest {
    @Test fun knownExpiryRequiresMoreThanThirtySecondsRemaining() {
        val now = 1_000_000L
        assertFalse(ResolvedStream("fixture", expiresAtEpochMs = now - 1).isUsableForPlayback(now))
        assertFalse(ResolvedStream("fixture", expiresAtEpochMs = now + 30_000).isUsableForPlayback(now))
        assertTrue(ResolvedStream("fixture", expiresAtEpochMs = now + 30_001).isUsableForPlayback(now))
    }

    @Test fun unknownExpiryRemainsUsable() {
        assertTrue(ResolvedStream("fixture").isUsableForPlayback(1_000_000))
    }

    @Test fun expiryCheckDoesNotOverflowAtTimestampLimit() {
        val stream = ResolvedStream("fixture", expiresAtEpochMs = Long.MAX_VALUE)
        assertFalse(stream.isUsableForPlayback(Long.MAX_VALUE - 29_999))
        assertFalse(stream.isUsableForPlayback(Long.MAX_VALUE - 30_000))
        assertTrue(stream.isUsableForPlayback(Long.MAX_VALUE - 30_001))
        assertTrue(ResolvedStream("fixture").isUsableForPlayback(Long.MAX_VALUE))
    }
}
