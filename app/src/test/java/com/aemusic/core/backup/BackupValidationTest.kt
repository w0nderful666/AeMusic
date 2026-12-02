package com.aemusic.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import com.aemusic.core.database.TrackSnapshotEntity

class BackupValidationTest {
    @Test fun privateCoverTokensAreNotIncludedInPortableBackup() {
        val snapshot = TrackSnapshotEntity("navidrome", "scope:song", "Song", "Artist", null, 1000,
            "https://example.com/rest/getCoverArt?u=user&t=secret&s=salt", "provider", "song", "scope", 0)
        assertEquals(null, snapshot.forBackup().artworkKey)
        val public = snapshot.copy(sourceId = "netease", artworkKey = "https://example.com/cover.jpg")
        assertEquals(public.artworkKey, public.forBackup().artworkKey)
    }
    @Test fun unrelatedJsonCannotResetLivePreferences() {
        for (payload in listOf("{}", "{\"hello\":true}", "{\"formatVersion\":1}", "{\"formatVersion\":2,\"preferences\":{}}")) {
            assertThrows(IllegalArgumentException::class.java) { decodeSettingsBackup(payload) }
        }
    }

    @Test fun oldValidBackupWithUnknownFieldsRemainsReadable() {
        val decoded = decodeSettingsBackup("{\"formatVersion\":1,\"preferences\":{\"language\":\"Chinese\"},\"futureField\":1}")
        assertEquals("Chinese", decoded.preferences.language)
        assertEquals(false, decoded.preferences.cdArtworkEnabled)
    }
}
