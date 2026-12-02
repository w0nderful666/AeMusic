package com.aemusic.feature.shell

import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import com.aemusic.design.component.shouldHandleBack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackNavigationOwnershipTest {
    @Test
    fun shouldHandleBackOnlyWhenVisibleEnabledAndUnblocked() {
        assertTrue(shouldHandleBack(visible = true, backEnabled = true, backBlocked = false))
        assertFalse(shouldHandleBack(visible = false, backEnabled = true, backBlocked = false))
        assertFalse(shouldHandleBack(visible = true, backEnabled = false, backBlocked = false))
        assertFalse(shouldHandleBack(visible = true, backEnabled = true, backBlocked = true))
    }

    @Test
    fun openingPlayerFromPlaylistReturnsToPlaylistBeforeRoot() {
        val dispatcher = OnBackPressedDispatcher()
        var playlistOpen = true
        var playerOpen = false
        var playerDismissals = 0
        var playlistDismissals = 0

        val playlistCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                playlistDismissals++
                playlistOpen = false
                isEnabled = false
            }
        }
        val playerCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                playerDismissals++
                playerOpen = false
                isEnabled = false
            }
        }

        // Underlying playlist registers after initial root player, then player opens and blocks underlying layers.
        dispatcher.addCallback(playlistCallback)
        playerOpen = true
        playlistCallback.isEnabled = shouldHandleBack(visible = playlistOpen, backEnabled = true, backBlocked = playerOpen)
        dispatcher.addCallback(playerCallback)
        playerCallback.isEnabled = shouldHandleBack(visible = playerOpen, backEnabled = true, backBlocked = false)

        // First back must dismiss Player, leaving Playlist intact.
        dispatcher.onBackPressed()
        assertFalse(playerOpen)
        assertTrue(playlistOpen)
        assertEquals(1, playerDismissals)
        assertEquals(0, playlistDismissals)

        // Unblock underlying playlist now that Player closed; second back dismisses Playlist.
        playlistCallback.isEnabled = shouldHandleBack(visible = playlistOpen, backEnabled = true, backBlocked = playerOpen)
        dispatcher.onBackPressed()
        assertFalse(playlistOpen)
        assertEquals(1, playerDismissals)
        assertEquals(1, playlistDismissals)
    }

    @Test
    fun offscreenTabPlaylistAndSettingsAreBlockedWhilePlayerOrSettingsIsActive() {
        assertFalse(shouldHandleBack(visible = true, backEnabled = true, backBlocked = true))
        assertTrue(shouldHandleBack(visible = true, backEnabled = true, backBlocked = false))
    }
}
