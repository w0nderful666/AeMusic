package com.aemusic.feature.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudFormTest {
    private val saved = CloudForm("https://music.example", "listener", "old-key", "/a.json")

    @Test fun editsRequireSavingBeforeSyncCanUseTheDisplayedDestination() {
        val edits = listOf(
            saved.copy(url = "https://other.example"),
            saved.copy(user = "another"),
            saved.copy(secret = "new-key"),
            saved.copy(path = "/b.json"),
            saved.copy(musicPath = "/Music/"),
        )
        for (draft in edits) {
            assertFalse(draft.canTransferUsing(saved))
            assertTrue(draft.canTransferUsing(draft))
        }
    }

    @Test fun removingConfigurationDisablesSyncEvenAfterSave() {
        val cleared = saved.copy(url = "")
        assertFalse(cleared.canTransferUsing(cleared))
    }
}
