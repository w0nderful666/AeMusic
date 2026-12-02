package com.aemusic.feature.library

import com.aemusic.feature.common.ArtworkRequestGate
import com.aemusic.feature.common.FileCoverHints
import com.aemusic.feature.common.artworkDecodeSize
import com.aemusic.feature.common.artworkMemoryKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalArtworkPainterTest {
    @Test fun listAndPlayerUseBoundedSizes() {
        assertEquals(360, artworkDecodeSize(0))
        assertEquals(360, artworkDecodeSize(360))
        assertEquals(512, artworkDecodeSize(400))
        assertEquals(512, artworkDecodeSize(480))
        assertEquals(960, artworkDecodeSize(960))
        assertEquals(1536, artworkDecodeSize(Int.MAX_VALUE))
    }

    @Test fun differentReferencesNeverBorrowOneAnothersThumbnail() {
        assertNotEquals(artworkMemoryKey("content://media/album/1"), artworkMemoryKey("content://media/album/2"))
        assertNotEquals(artworkMemoryKey("https://art/cover?id=1"), artworkMemoryKey("https://art/cover?id=2"))
    }

    @Test fun replacingFileAtSameLocationGetsNewIdentity() {
        val reference = "file:/covers/abc.cover"
        assertNotEquals(artworkMemoryKey(reference, 10L to 20L), artworkMemoryKey(reference, 11L to 20L))
        assertNotEquals(artworkMemoryKey(reference, 10L to 20L), artworkMemoryKey(reference, 10L to 21L))
    }

    @Test fun playerCanReuseDockFileRevisionUntilItChangesOrDisappears() {
        val hints = FileCoverHints(2)
        val uri = "file:/covers/a.cover"
        val original = hints.record(uri, 10L to 20L)
        assertEquals(artworkMemoryKey(uri, 10L to 20L), original)
        assertEquals(original, hints[uri])
        assertNull(hints["file:/covers/b.cover"])
        assertNotEquals(original, hints.record(uri, 11L to 20L))
        assertNull(hints.record(uri, null))
        assertNull(hints[uri])
    }

    @Test fun fileHintLimitEvictsLeastRecentlyUsedCover() {
        val hints = FileCoverHints(2)
        val first = hints.record("A", 1L to 10L)
        hints.record("B", 2L to 10L)
        assertEquals(first, hints["A"])
        hints.record("C", 3L to 10L)
        assertNull(hints["B"])
        assertEquals(first, hints["A"])
    }

    @Test fun dockAndPlayerShareTheCoverWhileOtherArtworkLoadsIndependently() = runBlocking {
        val gate = ArtworkRequestGate()
        val releaseThumbnail = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val thumbnail = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.withCover("A") {
                events += "thumbnail"
                releaseThumbnail.await()
            }
        }
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.withCover("A") { events += "obsolete" }
        }
        cancelled.cancelAndJoin()
        val player = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.withCover("A") { events += "player" }
        }
        gate.withCover("B") { events += "other" }
        assertEquals(listOf("thumbnail", "other"), events)
        releaseThumbnail.complete(Unit)
        thumbnail.join()
        player.join()
        assertEquals(listOf("thumbnail", "other", "player"), events)
    }
}
