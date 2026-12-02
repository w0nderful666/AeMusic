package com.aemusic.provider

internal enum class AudioStreamKind { Aac, Lossless, Dolby, Other }

internal data class StreamCandidate(
    val urls: List<String>,
    val bitrate: Long?,
    val mimeType: String?,
    val codec: String?,
    val kind: AudioStreamKind = AudioStreamKind.Other,
    val label: String? = null,
    val audioId: Int? = null,
) {
    val lossless: Boolean get() = kind == AudioStreamKind.Lossless
}

internal fun orderStreamCandidates(
    candidates: List<StreamCandidate>,
    quality: StreamQuality,
): List<StreamCandidate> {
    // MP4 is a container shared by AAC, FLAC and Dolby. It cannot establish decoder compatibility.
    val compatible = compareBy<StreamCandidate> { candidate ->
        when (candidate.kind) {
            AudioStreamKind.Aac -> 0
            AudioStreamKind.Other -> 1
            AudioStreamKind.Dolby -> 2
            AudioStreamKind.Lossless -> 3
        }
    }
    return when (quality) {
        StreamQuality.Standard -> candidates.sortedWith(
            compatible.thenBy { it.bitrate ?: Long.MAX_VALUE },
        )
        StreamQuality.Auto, StreamQuality.High -> candidates.sortedWith(
            compatible.thenByDescending { it.bitrate ?: 0L },
        )
        StreamQuality.Lossless -> candidates.sortedWith(
            compareByDescending<StreamCandidate> { it.lossless }
                .then(compatible)
                .thenByDescending { it.bitrate ?: 0L },
        )
    }
}
