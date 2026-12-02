package com.aemusic.playback

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import java.io.File
import java.lang.reflect.Proxy
import java.util.TreeSet
import org.junit.Assert.*
import org.junit.Test

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class MutableCacheEvictorTest {
    @Test fun capacityChangesEvictImmediately() {
        val fixture = Fixture(120)
        fixture.add("a", 40, 1); fixture.add("b", 40, 2); fixture.add("c", 40, 3)
        fixture.evictor.setLimit(fixture.cache, 40)
        assertEquals(listOf("a", "b"), fixture.removed)
    }
    @Test fun recentlyTouchedSpansSurviveOlderSpans() {
        val fixture = Fixture(80)
        val a = fixture.add("a", 40, 1)
        fixture.add("b", 40, 2)
        fixture.evictor.onSpanTouched(fixture.cache, a, CacheSpan("a", 0, 40, 3, File("a")))
        fixture.add("c", 40, 4)
        assertEquals(listOf("b"), fixture.removed)
    }
    @Test fun touchingAnExistingSpanDoesNotInvalidateInventory() {
        val fixture = Fixture(80)
        val first = fixture.add("a", 40, 1)
        fixture.evictor.onSpanTouched(fixture.cache, first, CacheSpan("a", 0, 40, 2, File("a")))
        assertEquals(1, fixture.inventoryChanges)
    }
    @Test fun incomingFileReservesRoomBeforeWriting() {
        val fixture = Fixture(100)
        fixture.add("a", 40, 1); fixture.add("b", 40, 2)
        fixture.evictor.onStartFile(fixture.cache, "c", 0, 40)
        assertEquals(listOf("a"), fixture.removed)
    }
    @Test fun unknownLengthIsLimitedAsSpansArrive() {
        val fixture = Fixture(50)
        fixture.add("a", 40, 1)
        fixture.evictor.onStartFile(fixture.cache, "b", 0, -1)
        assertTrue(fixture.removed.isEmpty())
        fixture.add("b", 40, 2)
        assertEquals(listOf("a"), fixture.removed)
    }
    @Test fun pinnedRenditionsSurviveEvictionUntilReleased() {
        val fixture = Fixture(100)
        fixture.add("old", 60, 1)
        fixture.add("unpinned", 30, 2)
        fixture.evictor.retain(fixture.cache, "old")
        assertEquals(100L, fixture.evictor.availableFor(fixture.cache, "old"))
        assertEquals(40L, fixture.evictor.availableFor(fixture.cache, "incoming"))
        fixture.evictor.onStartFile(fixture.cache, "incoming", 0, 50)
        assertEquals(listOf("unpinned"), fixture.removed)
        fixture.evictor.release(fixture.cache, "old")
        fixture.evictor.onStartFile(fixture.cache, "incoming", 0, 50)
        assertEquals(listOf("unpinned", "old"), fixture.removed)
    }
    private class Fixture(limit: Long) {
        val removed = mutableListOf<String>()
        private val storedByKey = mutableMapOf<String, TreeSet<CacheSpan>>()
        var inventoryChanges = 0
            private set
        val evictor = MutableCacheEvictor(limit) { inventoryChanges++ }
        val cache: Cache = Proxy.newProxyInstance(Cache::class.java.classLoader, arrayOf(Cache::class.java)) { proxy, method, args ->
            when (method.name) {
                "removeSpan" -> {
                    val span = args!![0] as CacheSpan
                    removed += span.key
                    storedByKey[span.key]?.remove(span)
                    evictor.onSpanRemoved(proxy as Cache, span)
                    null
                }
                "getCachedSpans" -> {
                    val key = args!![0] as String
                    storedByKey[key] ?: TreeSet<CacheSpan>()
                }
                "toString" -> "fixture cache"
                else -> error("Unexpected cache operation: ${method.name}")
            }
        } as Cache
        fun add(key: String, length: Long, touched: Long): CacheSpan = CacheSpan(key, 0, length, touched, File(key)).also {
            storedByKey.getOrPut(key) { TreeSet() }.add(it)
            evictor.onSpanAdded(cache, it)
        }
    }
}
