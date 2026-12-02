package com.aemusic.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class WebDavMusicPathTest {
    @Test fun legacyDirectoryInputBecomesTheMusicStartButJsonBackupDoesNot() {
        assertEquals("/Albums/我的音乐/", initialWebDavMusicPath(null, " /Albums/我的音乐/ "))
        assertEquals("", initialWebDavMusicPath(null, "/AeMusic/playlists.json"))
        assertEquals("", initialWebDavMusicPath(null, "/backup/PLAYLISTS.JSON"))
    }

    @Test fun explicitlyClearingMusicDirectoryDoesNotReapplyLegacyInput() {
        assertEquals("", initialWebDavMusicPath("", "/Albums/"))
        assertEquals("/New/", initialWebDavMusicPath(" /New/ ", "/Old/"))
    }
}
