package com.aemusic.core.network

import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException

/** Bounds decoded response bytes even when Content-Length is missing or inaccurate. */
internal fun ResponseBody.readBytesWithinLimit(maxBytes: Int): ByteArray = use {
    require(maxBytes >= 0)
    if (contentLength() > maxBytes) throw IOException("Response too large")
    val buffer = Buffer()
    val responseSource = source()
    val readLimit = maxBytes.toLong() + 1
    while (buffer.size < readLimit) {
        if (responseSource.read(buffer, minOf(8192L, readLimit - buffer.size)) == -1L) {
            return@use buffer.readByteArray()
        }
    }
    throw IOException("Response too large")
}

internal fun ResponseBody.readTextWithinLimit(maxChars: Int): String {
    require(maxChars in 0..((Int.MAX_VALUE - 4) / 4))
    val type = contentType()
    // Preserve the character quota for multibyte UTF text, including a possible BOM.
    val bytes = readBytesWithinLimit(maxChars * 4 + 4)
    return bytes.toResponseBody(type).string().also {
        if (it.length > maxChars) throw IOException("Response too large")
    }
}
