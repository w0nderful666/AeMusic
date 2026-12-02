package com.aemusic.playback

const val DEFAULT_QUEUE_PAGE_SIZE = 50
const val QUEUE_PAGE_SIZE_UNLIMITED = 0
val QUEUE_PAGE_SIZE_OPTIONS = listOf(25, 50, 100, QUEUE_PAGE_SIZE_UNLIMITED)

fun normalizeQueuePageSize(raw: Int): Int =
    if (raw <= 0) QUEUE_PAGE_SIZE_UNLIMITED else raw.coerceIn(10, 500)

data class QueueWindowRange(
    val startIndex: Int,
    val endExclusive: Int,
    val totalCount: Int,
) {
    val visibleCount: Int get() = (endExclusive - startIndex).coerceAtLeast(0)
    val hasPrevious: Boolean get() = startIndex > 0
    val hasMore: Boolean get() = endExclusive < totalCount
    val remainingBefore: Int get() = startIndex.coerceAtLeast(0)
    val remainingAfter: Int get() = (totalCount - endExclusive).coerceAtLeast(0)
    val isWindowed: Boolean get() = hasPrevious || hasMore

    operator fun contains(index: Int): Boolean = index in startIndex until endExclusive
}

fun computeInitialQueueWindow(
    totalCount: Int,
    currentIndex: Int,
    pageSize: Int,
): QueueWindowRange {
    if (totalCount <= 0) return QueueWindowRange(0, 0, 0)
    val normalized = normalizeQueuePageSize(pageSize)
    if (normalized == QUEUE_PAGE_SIZE_UNLIMITED || totalCount <= normalized) {
        return QueueWindowRange(0, totalCount, totalCount)
    }
    if (currentIndex !in 0 until totalCount || currentIndex < normalized) {
        return QueueWindowRange(0, normalized, totalCount)
    }
    val lookBehind = (normalized / 5).coerceIn(5, 15)
    val start = (currentIndex - lookBehind).coerceIn(0, totalCount - normalized)
    val end = (start + normalized).coerceAtMost(totalCount)
    return QueueWindowRange(start, end, totalCount)
}

fun expandQueueWindowForward(
    window: QueueWindowRange,
    pageSize: Int,
): QueueWindowRange {
    val step = normalizeQueuePageSize(pageSize).takeIf { it > 0 } ?: window.totalCount
    return window.copy(
        endExclusive = (window.endExclusive + step).coerceAtMost(window.totalCount),
    )
}

fun expandQueueWindowBackward(
    window: QueueWindowRange,
    pageSize: Int,
): QueueWindowRange {
    val step = normalizeQueuePageSize(pageSize).takeIf { it > 0 } ?: window.totalCount
    return window.copy(
        startIndex = (window.startIndex - step).coerceAtLeast(0),
    )
}

fun expandQueueWindowAll(totalCount: Int): QueueWindowRange {
    val safe = totalCount.coerceAtLeast(0)
    return QueueWindowRange(0, safe, safe)
}

fun clampQueueWindow(
    window: QueueWindowRange,
    totalCount: Int,
    currentIndex: Int,
    pageSize: Int,
): QueueWindowRange {
    if (totalCount <= 0) return QueueWindowRange(0, 0, 0)
    val normalized = normalizeQueuePageSize(pageSize)
    if (normalized == QUEUE_PAGE_SIZE_UNLIMITED || totalCount <= normalized) {
        return QueueWindowRange(0, totalCount, totalCount)
    }
    if (window.visibleCount <= 0) {
        return computeInitialQueueWindow(totalCount, currentIndex, normalized)
    }
    var start = window.startIndex.coerceIn(0, (totalCount - 1).coerceAtLeast(0))
    var end = window.endExclusive.coerceIn(start + 1, totalCount)
    if (end - start < normalized) {
        end = (start + normalized).coerceAtMost(totalCount)
        if (end - start < normalized) {
            start = (end - normalized).coerceAtLeast(0)
        }
    }
    return QueueWindowRange(start, end, totalCount)
}

fun ensureIndexInQueueWindow(
    window: QueueWindowRange,
    targetIndex: Int,
    pageSize: Int,
): QueueWindowRange {
    if (window.totalCount <= 0 || targetIndex !in 0 until window.totalCount || targetIndex in window) {
        return window
    }
    val normalized = normalizeQueuePageSize(pageSize)
    if (normalized == QUEUE_PAGE_SIZE_UNLIMITED) {
        return QueueWindowRange(0, window.totalCount, window.totalCount)
    }
    val pad = (normalized / 5).coerceIn(3, 10)
    if (targetIndex < window.startIndex && window.startIndex - targetIndex <= normalized) {
        return window.copy(startIndex = (targetIndex - pad).coerceAtLeast(0))
    }
    if (targetIndex >= window.endExclusive && targetIndex - window.endExclusive < normalized) {
        return window.copy(endExclusive = (targetIndex + pad + 1).coerceAtMost(window.totalCount))
    }
    return computeInitialQueueWindow(window.totalCount, targetIndex, normalized)
}

fun queueNextStepCount(
    remaining: Int,
    pageSize: Int,
): Int {
    val step = normalizeQueuePageSize(pageSize)
    return if (step <= 0) remaining.coerceAtLeast(0) else remaining.coerceAtLeast(0).coerceAtMost(step)
}

fun queueItemLazyListIndex(
    realQueueIndex: Int,
    window: QueueWindowRange,
    headerItemCount: Int,
): Int? {
    if (realQueueIndex !in window) return null
    return headerItemCount + (if (window.hasPrevious) 1 else 0) + (realQueueIndex - window.startIndex)
}
