package com.aemusic.core.network

import kotlinx.coroutines.CancellationException
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class BoundedResponseBodyTest {
    @Test fun rejectsKnownOversizedBodyBeforeReading() {
        val source = GeneratedSource(1_000_000)
        assertThrows(IOException::class.java) { body(source, 1_000_000).readBytesWithinLimit(16) }
        assertEquals(0, source.readCalls)
        assertTrue(source.closed)
    }

    @Test fun stopsUnknownLengthBodyWithoutDrainingIt() {
        val source = GeneratedSource(1_000_000)
        assertThrows(IOException::class.java) { body(source).readBytesWithinLimit(16) }
        // A BufferedSource may prefetch a segment; the million-byte body is never materialized.
        assertTrue(source.totalRead <= 8192)
        assertEquals(1, source.readCalls)
        assertTrue(source.closed)
    }

    @Test fun inaccurateSmallContentLengthCannotBypassLimit() {
        val source = GeneratedSource(1_000_000)
        assertThrows(IOException::class.java) { body(source, 1).readBytesWithinLimit(16) }
        assertEquals(1, source.readCalls)
        assertTrue(source.closed)
    }

    @Test fun acceptsExactlyTheByteLimitAndEmptyBody() {
        assertArrayEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3).toResponseBody().readBytesWithinLimit(3))
        assertArrayEquals(byteArrayOf(), byteArrayOf().toResponseBody().readBytesWithinLimit(0))
    }

    @Test fun preservesDeclaredCharset() {
        val bytes = "café".toByteArray(Charsets.ISO_8859_1)
        assertEquals("café", bytes.toResponseBody("text/plain; charset=iso-8859-1".toMediaType()).readTextWithinLimit(4))
    }

    @Test fun byteOrderMarkTakesPrecedenceOverDeclaredCharset() {
        val bytes = byteArrayOf(0xff.toByte(), 0xfe.toByte()) + "音乐".toByteArray(Charsets.UTF_16LE)
        assertEquals("音乐", bytes.toResponseBody("text/plain; charset=utf-8".toMediaType()).readTextWithinLimit(2))
    }

    @Test fun missingCharsetUsesUtf8AndAllowsMultibyteCharactersAtLimit() {
        assertEquals("音乐", "音乐".toByteArray(Charsets.UTF_8).toResponseBody().readTextWithinLimit(2))
    }

    @Test fun characterLimitStillAppliesToSmallByteBodies() {
        assertThrows(IOException::class.java) { "12345".toResponseBody().readTextWithinLimit(4) }
    }

    @Test fun cancellationIsNotConvertedToAnIoError() {
        var closed = false
        val source = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long = throw CancellationException("cancelled fixture")
            override fun timeout(): Timeout = Timeout.NONE
            override fun close() { closed = true }
        }
        assertThrows(CancellationException::class.java) { body(source).readBytesWithinLimit(16) }
        assertTrue(closed)
    }

    private fun body(source: Source, length: Long = -1, type: MediaType? = null): ResponseBody {
        val buffered = source.buffer()
        return object : ResponseBody() {
            override fun contentType(): MediaType? = type
            override fun contentLength(): Long = length
            override fun source(): BufferedSource = buffered
        }
    }

    private class GeneratedSource(private var remaining: Long) : Source {
        var readCalls = 0
        var totalRead = 0L
        var closed = false

        override fun read(sink: Buffer, byteCount: Long): Long {
            readCalls++
            if (remaining == 0L) return -1
            val count = minOf(remaining, byteCount)
            sink.write(ByteArray(count.toInt()))
            remaining -= count
            totalRead += count
            return count
        }

        override fun timeout(): Timeout = Timeout.NONE
        override fun close() { closed = true }
    }
}
