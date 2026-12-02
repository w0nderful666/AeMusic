package com.aemusic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueWindowPolicyTest {

    @Test
    fun normalizeQueuePageSize_handlesBoundsAndUnlimited() {
        assertEquals(QUEUE_PAGE_SIZE_UNLIMITED, normalizeQueuePageSize(0))
        assertEquals(QUEUE_PAGE_SIZE_UNLIMITED, normalizeQueuePageSize(-25))
        assertEquals(10, normalizeQueuePageSize(3))
        assertEquals(25, normalizeQueuePageSize(25))
        assertEquals(50, normalizeQueuePageSize(50))
        assertEquals(100, normalizeQueuePageSize(100))
        assertEquals(500, normalizeQueuePageSize(9999))
    }

    @Test
    fun computeInitialQueueWindow_handlesEmptySmallAndUnlimited() {
        assertEquals(QueueWindowRange(0, 0, 0), computeInitialQueueWindow(0, -1, 50))
        assertEquals(QueueWindowRange(0, 32, 32), computeInitialQueueWindow(32, 10, 50))
        assertEquals(QueueWindowRange(0, 300, 300), computeInitialQueueWindow(300, 180, QUEUE_PAGE_SIZE_UNLIMITED))
    }

    @Test
    fun computeInitialQueueWindow_anchorsEarlyAndDeepCurrentIndex() {
        val early = computeInitialQueueWindow(totalCount = 300, currentIndex = 12, pageSize = 50)
        assertEquals(QueueWindowRange(0, 50, 300), early)
        assertFalse(early.hasPrevious)
        assertTrue(early.hasMore)

        val invalidIdx = computeInitialQueueWindow(totalCount = 300, currentIndex = -1, pageSize = 50)
        assertEquals(QueueWindowRange(0, 50, 300), invalidIdx)

        val deep = computeInitialQueueWindow(totalCount = 300, currentIndex = 180, pageSize = 50)
        assertEquals(QueueWindowRange(170, 220, 300), deep)
        assertTrue(deep.hasPrevious)
        assertTrue(deep.hasMore)
        assertTrue(180 in deep)

        val nearEnd = computeInitialQueueWindow(totalCount = 300, currentIndex = 295, pageSize = 50)
        assertEquals(QueueWindowRange(250, 300, 300), nearEnd)
        assertTrue(nearEnd.hasPrevious)
        assertFalse(nearEnd.hasMore)
    }

    @Test
    fun expandQueueWindow_forwardBackwardAndAllClampCorrectly() {
        val initial = QueueWindowRange(60, 110, 140)
        val forward = expandQueueWindowForward(initial, 50)
        assertEquals(QueueWindowRange(60, 140, 140), forward)
        assertFalse(forward.hasMore)

        val backward = expandQueueWindowBackward(initial, 50)
        assertEquals(QueueWindowRange(10, 110, 140), backward)
        assertEquals(10, backward.remainingBefore)

        val toTop = expandQueueWindowBackward(backward, 50)
        assertEquals(QueueWindowRange(0, 110, 140), toTop)
        assertFalse(toTop.hasPrevious)

        assertEquals(QueueWindowRange(0, 140, 140), expandQueueWindowAll(140))
    }

    @Test
    fun clampQueueWindow_adaptsAfterRemovalsAndPageSizeChanges() {
        val afterRemoval = clampQueueWindow(
            window = QueueWindowRange(50, 100, 100),
            totalCount = 90,
            currentIndex = 55,
            pageSize = 50,
        )
        assertEquals(QueueWindowRange(40, 90, 90), afterRemoval)

        val fitsAfterShrink = clampQueueWindow(
            window = QueueWindowRange(20, 70, 80),
            totalCount = 45,
            currentIndex = 10,
            pageSize = 50,
        )
        assertEquals(QueueWindowRange(0, 45, 45), fitsAfterShrink)

        val fromEmpty = clampQueueWindow(
            window = QueueWindowRange(0, 0, 0),
            totalCount = 120,
            currentIndex = 90,
            pageSize = 50,
        )
        assertEquals(QueueWindowRange(70, 120, 120), fromEmpty)

        val becameUnlimited = clampQueueWindow(
            window = QueueWindowRange(50, 100, 200),
            totalCount = 200,
            currentIndex = 60,
            pageSize = QUEUE_PAGE_SIZE_UNLIMITED,
        )
        assertEquals(QueueWindowRange(0, 200, 200), becameUnlimited)
    }

    @Test
    fun ensureIndexInQueueWindow_handlesInWindowNearAndFarJumps() {
        val window = QueueWindowRange(50, 100, 300)

        assertEquals(window, ensureIndexInQueueWindow(window, 75, 50))

        val nearBefore = ensureIndexInQueueWindow(window, 35, 50)
        assertEquals(QueueWindowRange(25, 100, 300), nearBefore)
        assertTrue(35 in nearBefore)

        val nearAfter = ensureIndexInQueueWindow(window, 115, 50)
        assertEquals(QueueWindowRange(50, 126, 300), nearAfter)
        assertTrue(115 in nearAfter)

        val farJump = ensureIndexInQueueWindow(window, 240, 50)
        assertEquals(QueueWindowRange(230, 280, 300), farJump)
        assertTrue(240 in farJump)
    }

    @Test
    fun queueItemLazyListIndex_accountsForHeadersAndLoadPreviousRow() {
        val noPrev = QueueWindowRange(0, 50, 120)
        assertEquals(4, queueItemLazyListIndex(0, noPrev, headerItemCount = 4))
        assertEquals(14, queueItemLazyListIndex(10, noPrev, headerItemCount = 4))
        assertNull(queueItemLazyListIndex(50, noPrev, headerItemCount = 4))

        val withPrev = QueueWindowRange(50, 100, 120)
        assertNull(queueItemLazyListIndex(49, withPrev, headerItemCount = 4))
        assertEquals(5, queueItemLazyListIndex(50, withPrev, headerItemCount = 4))
        assertEquals(15, queueItemLazyListIndex(60, withPrev, headerItemCount = 4))
        assertEquals(0 + 1 + 10, queueItemLazyListIndex(60, withPrev, headerItemCount = 0))
    }
}
