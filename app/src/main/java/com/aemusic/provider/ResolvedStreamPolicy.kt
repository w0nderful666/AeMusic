package com.aemusic.provider

internal const val STREAM_EXPIRY_SAFETY_MARGIN_MS = 30_000L

internal fun ResolvedStream.isUsableForPlayback(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
    expiresAtEpochMs == null || (
        nowEpochMs <= Long.MAX_VALUE - STREAM_EXPIRY_SAFETY_MARGIN_MS &&
            expiresAtEpochMs > nowEpochMs + STREAM_EXPIRY_SAFETY_MARGIN_MS
    )

private val DEADLINE_PARAM_REGEX = Regex("(?:^|[?&])deadline=(\\d{9,11})(?:&|$)")

internal fun parseUrlDeadlineEpochMs(url: String): Long? {
    val seconds = DEADLINE_PARAM_REGEX.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return null
    if (seconds !in 1_500_000_000L..4_102_444_800L) return null
    return seconds * 1_000L
}

internal fun normalizeExpiryEpochMs(raw: Long?, nowEpochMs: Long = System.currentTimeMillis()): Long? {
    if (raw == null || raw <= 0L) return null
    return when {
        raw >= 100_000_000_000L -> raw
        raw in 1_000_000_000L..99_999_999_999L -> raw * 1_000L
        raw in 1L..31_536_000L -> if (nowEpochMs > Long.MAX_VALUE - raw * 1_000L) Long.MAX_VALUE else nowEpochMs + raw * 1_000L
        else -> null
    }
}
