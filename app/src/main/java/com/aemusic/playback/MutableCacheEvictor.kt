package com.aemusic.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/** All callbacks and capacity changes run under the owning Cache monitor. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class MutableCacheEvictor(
    private var limitBytes: Long,
    private val onChanged: () -> Unit = {},
) : CacheEvictor {
    private val spans = TreeSet<CacheSpan>(compareBy<CacheSpan> { it.lastTouchTimestamp }.thenBy { it.key }.thenBy { it.position })
    private var sizeBytes = 0L
    private class Pin(var holders: Int, var bytes: Long)
    private val pins = mutableMapOf<String, Pin>()

    fun retain(cache: Cache, key: String) = synchronized(cache) {
        pins.getOrPut(key) { Pin(0, cache.getCachedSpans(key).sumOf { it.length }) }.holders++
    }
    fun release(cache: Cache, key: String) = synchronized(cache) {
        pins[key]?.let { if (--it.holders == 0) pins.remove(key) }
        evict(cache, 0)
    }
    fun availableFor(cache: Cache, key: String): Long = synchronized(cache) {
        (limitBytes - pins.entries.sumOf { if (it.key == key) 0L else it.value.bytes }).coerceAtLeast(0)
    }

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = onChanged()
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        if (spans.add(span)) {
            sizeBytes += span.length
            pins[span.key]?.let { it.bytes += span.length }
        }
        evict(cache, 0)
        onChanged()
    }
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (spans.remove(span)) {
            sizeBytes -= span.length
            pins[span.key]?.let { it.bytes -= span.length }
        }
        onChanged()
    }
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        // Touching a span only changes its LRU position, so the inventory still applies.
        if (spans.remove(oldSpan)) sizeBytes -= oldSpan.length
        if (spans.add(newSpan)) sizeBytes += newSpan.length
    }
    fun setLimit(cache: Cache, bytes: Long) = synchronized(cache) {
        limitBytes = bytes.coerceAtLeast(0)
        evict(cache, 0)
    }
    private fun evict(cache: Cache, incomingBytes: Long) {
        while (spans.isNotEmpty() && sizeBytes > limitBytes - incomingBytes) {
            val victim = if (pins.isEmpty()) spans.first() else spans.firstOrNull { it.key !in pins } ?: break
            cache.removeSpan(victim)
        }
    }
}
