package com.aemusic.feature.webdav

import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import org.junit.Assert.assertEquals
import org.junit.Test

class WebDavBackOwnershipTest {
    @Test
    fun lateBrowserCallbackMustYieldToPlayerAndResumeAtTheSameDirectory() {
        val dispatcher = OnBackPressedDispatcher()
        var folderDepth = 3
        var playerDismissals = 0
        val player = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                playerDismissals++
                isEnabled = false
            }
        }
        val browser = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                folderDepth--
            }
        }
        dispatcher.addCallback(player)
        dispatcher.addCallback(browser)

        player.isEnabled = true
        dispatcher.onBackPressed()
        assertEquals(0, playerDismissals)
        assertEquals(2, folderDepth)

        browser.isEnabled = false
        dispatcher.onBackPressed()
        assertEquals(1, playerDismissals)
        assertEquals(2, folderDepth)

        browser.isEnabled = true
        dispatcher.onBackPressed()
        assertEquals(1, playerDismissals)
        assertEquals(1, folderDepth)
    }
}
