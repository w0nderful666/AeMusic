package com.aemusic.core.metadata

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale

data class EmbeddedReplayGain(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null,
    val r128TrackGainDb: Float? = null,
    val r128AlbumGainDb: Float? = null,
    val opusHeaderOutputGainDb: Float? = null,
) {
    /** Returns (gainDb relative to -18 LUFS ReplayGain target, optional linear peak). */
    fun resolvedTrackGain(): Pair<Float, Float?>? = when {
        trackGainDb != null -> trackGainDb to trackPeak
        r128TrackGainDb != null -> (r128TrackGainDb + R128_TO_REPLAYGAIN_OFFSET_DB) to trackPeak
        albumGainDb != null -> albumGainDb to albumPeak
        r128AlbumGainDb != null -> (r128AlbumGainDb + R128_TO_REPLAYGAIN_OFFSET_DB) to albumPeak
        else -> null
    }

    companion object {
        // ReplayGain 2.0 targets -18 LUFS; Opus R128 tags target -23 LUFS (RFC 7845 §5.2.1).
        // OpusHead output_gain is already applied by Media3's Opus decoder, so we never re-apply it.
        const val R128_TO_REPLAYGAIN_OFFSET_DB = 5.0f
    }
}

data class EmbeddedAudioTags(
    val title: String? = null,
    val artists: List<String> = emptyList(),
    val album: String? = null,
    val durationMs: Long? = null,
    val lyrics: String? = null,
    val artwork: ByteArray? = null,
    val artworkMimeType: String? = null,
    val isPartial: Boolean = false,
    val neteaseComment: String? = null,
    val replayGain: EmbeddedReplayGain? = null,
)

fun parseAudioTags(bytes: ByteArray): EmbeddedAudioTags {
    val tags = Tags()
    val input = if (bytes.size > MAX_TAG_BYTES) bytes.copyOf(MAX_TAG_BYTES) else bytes
    try {
        when {
            input.matches(0, "ID3") -> {
                val end = parseId3(input, 0, tags)
                if (input.matches(end, "fLaC")) parseFlac(input, end, tags)
            }
            input.matches(0, "fLaC") -> parseFlac(input, 0, tags)
            input.matches(0, "OggS") -> parseOgg(input, tags)
            input.matches(0, "RIFF") && input.matches(8, "WAVE") -> parseWave(input, tags)
            input.matches(4, "ftyp") || input.matches(4, "moov") -> parseMp4(input, 0, input.size, tags, 0)
        }
    } catch (_: TruncatedTag) {
        tags.partial = true
    } catch (_: IllegalArgumentException) {
        tags.partial = true
    } catch (_: IndexOutOfBoundsException) {
        tags.partial = true
    }
    return tags.result()
}

private const val MAX_TAG_BYTES = 4 * 1024 * 1024
private const val MAX_ARTWORK_BYTES = 3 * 1024 * 1024
private const val MAX_TEXT_BYTES = 256 * 1024
private const val MAX_FIELDS = 4096

private class TruncatedTag : RuntimeException()

private class Tags {
    var title: String? = null
    var album: String? = null
    val artists = linkedSetOf<String>()
    var albumArtist: String? = null
    var duration: Long? = null
    var lyrics: String? = null
    var artwork: ByteArray? = null
    var artworkMime: String? = null
    var artworkPriority = -1
    var partial = false
    var neteaseComment: String? = null
    var trackGainDb: Float? = null
    var trackPeak: Float? = null
    var albumGainDb: Float? = null
    var albumPeak: Float? = null
    var r128TrackGainDb: Float? = null
    var r128AlbumGainDb: Float? = null
    var opusHeaderOutputGainDb: Float? = null

    fun field(key: String, raw: String) {
        val text = raw.clean().take(MAX_TEXT_BYTES)
        if (text.isEmpty()) return
        val normalized = key.uppercase(Locale.ROOT).replace("_", "").replace(" ", "")
        if (normalized in setOf("COMMENT", "DESCRIPTION") && (text.startsWith("163 key", true) || text.startsWith("163key", true))) {
            if (neteaseComment == null) neteaseComment = text
            return
        }
        when (normalized) {
            "TITLE", "TIT2", "TT2" -> if (title == null) title = text
            "ARTIST", "ARTISTS", "TPE1", "TP1" -> text.split('\u0000').map(String::trim).filter(String::isNotBlank).forEach(artists::add)
            "ALBUM", "TALB", "TAL" -> if (album == null) album = text
            "ALBUMARTIST", "TPE2", "TP2" -> if (albumArtist == null) albumArtist = text
            "TLEN", "TLE" -> text.toLongOrNull()?.takeIf { it > 0 }?.let { duration = it }
            "LYRICS", "UNSYNCEDLYRICS", "UNSYNCHRONIZEDLYRICS", "SYNCEDLYRICS", "歌词" -> lyric(text)
            "REPLAYGAINTRACKGAIN" -> if (trackGainDb == null) trackGainDb = parseReplayGainDb(text)
            "REPLAYGAINTRACKPEAK" -> if (trackPeak == null) trackPeak = parseReplayGainPeak(text)
            "REPLAYGAINALBUMGAIN" -> if (albumGainDb == null) albumGainDb = parseReplayGainDb(text)
            "REPLAYGAINALBUMPEAK" -> if (albumPeak == null) albumPeak = parseReplayGainPeak(text)
            "R128TRACKGAIN" -> if (r128TrackGainDb == null) r128TrackGainDb = parseOpusR128Q78Db(text)
            "R128ALBUMGAIN" -> if (r128AlbumGainDb == null) r128AlbumGainDb = parseOpusR128Q78Db(text)
        }
    }

    fun lyric(raw: String) {
        val text = raw.clean().take(MAX_TEXT_BYTES)
        if (text.isEmpty() || text.startsWith("163 key", true) || text.startsWith("163key", true)) return
        val timed = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d+)?]").containsMatchIn(text)
        val oldTimed = lyrics?.let { Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d+)?]").containsMatchIn(it) } == true
        if (lyrics == null || timed && !oldTimed) lyrics = text
    }

    fun picture(bytes: ByteArray, mime: String, kind: Int) {
        if (bytes.isEmpty() || bytes.size > MAX_ARTWORK_BYTES) return
        // Some taggers leave APIC's MIME field empty even though the payload is a real image.
        val imageMime = mime.takeIf { it.startsWith("image/") } ?: when {
            bytes.size >= 3 && bytes.unsigned(0) == 0xff && bytes.unsigned(1) == 0xd8 && bytes.unsigned(2) == 0xff -> "image/jpeg"
            bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)) -> "image/png"
            bytes.matches(0, "GIF87a") || bytes.matches(0, "GIF89a") -> "image/gif"
            bytes.matches(0, "RIFF") && bytes.matches(8, "WEBP") -> "image/webp"
            else -> return
        }
        val priority = if (kind == 3) 2 else 1
        if (priority > artworkPriority) {
            artwork = bytes
            artworkMime = imageMime
            artworkPriority = priority
        }
    }

    fun result(): EmbeddedAudioTags {
        val rg = if (
            trackGainDb != null || trackPeak != null || albumGainDb != null || albumPeak != null ||
            r128TrackGainDb != null || r128AlbumGainDb != null || opusHeaderOutputGainDb != null
        ) {
            EmbeddedReplayGain(
                trackGainDb = trackGainDb,
                trackPeak = trackPeak,
                albumGainDb = albumGainDb,
                albumPeak = albumPeak,
                r128TrackGainDb = r128TrackGainDb,
                r128AlbumGainDb = r128AlbumGainDb,
                opusHeaderOutputGainDb = opusHeaderOutputGainDb,
            )
        } else null
        return EmbeddedAudioTags(
            title = title,
            artists = artists.toList().ifEmpty { listOfNotNull(albumArtist) },
            album = album,
            durationMs = duration,
            lyrics = lyrics,
            artwork = artwork,
            artworkMimeType = artworkMime,
            isPartial = partial,
            neteaseComment = neteaseComment,
            replayGain = rg,
        )
    }
}

private fun parseId3(bytes: ByteArray, start: Int, tags: Tags): Int {
    bytes.requireRange(start, 10)
    val version = bytes.unsigned(start + 3)
    val flags = bytes.unsigned(start + 5)
    val declared = bytes.synchsafe(start + 6)
    val end = (start.toLong() + 10 + declared).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    if (end > bytes.size) tags.partial = true
    if (version !in 2..4 || version == 2 && flags and 0x40 != 0) return end
    var body = bytes.copyOfRange(start + 10, minOf(end, bytes.size))
    if (version < 4 && flags and 0x80 != 0) body = deunsynchronize(body)
    var offset = 0
    if (flags and 0x40 != 0 && version >= 3) {
        body.requireRange(0, 4)
        offset = if (version == 4) body.synchsafe(0) else body.be(0, 4).boundedInt() + 4
        if (offset < 4 || offset > body.size) throw TruncatedTag()
    }
    val header = if (version == 2) 6 else 10
    repeat(MAX_FIELDS) {
        if (offset + header > body.size) return end
        val id = body.ascii(offset, if (version == 2) 3 else 4)
        if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) return end
        val length = when (version) {
            2 -> body.be(offset + 3, 3).boundedInt()
            3 -> body.be(offset + 4, 4).boundedInt()
            else -> body.synchsafe(offset + 4)
        }
        val formatFlags = if (version >= 3) body.unsigned(offset + 9) else 0
        offset += header
        if (length <= 0) return end
        body.requireRange(offset, length)
        var frame = body.copyOfRange(offset, offset + length)
        offset += length
        if (version == 3 && formatFlags and 0xC0 != 0 || version == 4 && formatFlags and 0x0C != 0) return@repeat
        if (version == 4 && (flags and 0x80 != 0 || formatFlags and 0x02 != 0)) frame = deunsynchronize(frame)
        val prefix = if (version == 3 && formatFlags and 0x20 != 0 || version == 4 && formatFlags and 0x40 != 0) 1 else 0
        val dataLengthPrefix = if (version == 4 && formatFlags and 0x01 != 0) 4 else 0
        if (prefix + dataLengthPrefix > frame.size) return@repeat
        frame = frame.copyOfRange(prefix + dataLengthPrefix, frame.size)
        try {
            parseId3Frame(id, frame, tags)
        } catch (_: TruncatedTag) {
            tags.partial = true
        }
    }
    tags.partial = true
    return end
}

private fun parseId3Frame(id: String, frame: ByteArray, tags: Tags) {
    if (frame.isEmpty()) return
    val encoding = frame.id3Encoding()
    when (id) {
        "TXXX", "TXX" -> {
            val (description, textStart) = frame.terminated(1, encoding)
            tags.field(description, frame.text(textStart, frame.size, encoding))
        }
        "USLT", "ULT", "COMM", "COM" -> {
            if (frame.size < 4) return
            val (description, textStart) = frame.terminated(4, encoding)
            val text = frame.text(textStart, frame.size, encoding)
            if (id == "COMM" || id == "COM") tags.field("COMMENT", text)
            if (id == "USLT" || id == "ULT" || description.equals("lyrics", true) || text.contains(Regex("\\[\\d{1,3}:\\d{2}"))) tags.lyric(text)
        }
        "SYLT", "SLT" -> {
            if (frame.size < 6) return
            val timestampFormat = frame.unsigned(4)
            if (frame.unsigned(5) !in 0..2) return
            var offset = frame.terminated(6, encoding).second
            val result = StringBuilder()
            repeat(MAX_FIELDS) {
                if (offset >= frame.size || result.length >= MAX_TEXT_BYTES) return@repeat
                val (text, next) = frame.terminated(offset, encoding)
                frame.requireRange(next, 4)
                val time = frame.be(next, 4)
                if (timestampFormat == 2) result.append(String.format(Locale.ROOT, "[%02d:%02d.%03d]", time / 60_000, time / 1_000 % 60, time % 1_000))
                result.append(text).append('\n')
                offset = next + 4
            }
            tags.lyric(result.toString())
        }
        "APIC", "PIC" -> {
            var offset: Int
            val mime: String
            if (id == "PIC") {
                if (frame.size < 5) return
                mime = when (frame.ascii(1, 3).uppercase(Locale.ROOT)) { "PNG" -> "image/png"; "GIF" -> "image/gif"; else -> "image/jpeg" }
                offset = 4
            } else {
                val mimeEnd = frame.indexOfZero(1)
                mime = frame.ascii(1, mimeEnd - 1).lowercase(Locale.ROOT)
                offset = mimeEnd + 1
            }
            frame.requireRange(offset, 1)
            val kind = frame.unsigned(offset)
            offset = frame.terminated(offset + 1, encoding).second
            if (frame.size - offset <= MAX_ARTWORK_BYTES) tags.picture(frame.copyOfRange(offset, frame.size), mime, kind)
        }
        else -> if (id.startsWith('T')) tags.field(id, frame.text(1, frame.size, encoding))
    }
}

private fun parseFlac(bytes: ByteArray, start: Int, tags: Tags) {
    var offset = start + 4
    repeat(MAX_FIELDS) {
        bytes.requireRange(offset, 4)
        val descriptor = bytes.unsigned(offset)
        val length = bytes.be(offset + 1, 3).boundedInt()
        offset += 4
        bytes.requireRange(offset, length)
        when (descriptor and 0x7f) {
            0 -> if (length >= 18) {
                val packed = bytes.be(offset + 10, 8)
                val rate = packed ushr 44 and 0xfffff
                if (rate > 0) tags.duration = (packed and 0xfffffffffL) * 1_000 / rate
            }
            4 -> try { parseVorbisComments(bytes, offset, offset + length, tags) } catch (_: IllegalArgumentException) { tags.partial = true }
            6 -> try { parseFlacPicture(bytes, offset, offset + length, tags) } catch (_: IllegalArgumentException) { tags.partial = true }
        }
        offset += length
        if (descriptor and 0x80 != 0) return
    }
    tags.partial = true
}

private fun parseVorbisComments(bytes: ByteArray, start: Int, end: Int, tags: Tags) {
    val reader = TagReader(bytes, start, end)
    reader.skip(reader.integer(true))
    val count = reader.integer(true)
    if (count > MAX_FIELDS) tags.partial = true
    repeat(minOf(count, MAX_FIELDS)) {
        val length = reader.integer(true)
        val comment = reader.string(length, Charsets.UTF_8)
        val split = comment.indexOf('=')
        if (split > 0) {
            val key = comment.substring(0, split).uppercase(Locale.ROOT)
            val value = comment.substring(split + 1)
            if (key == "METADATA_BLOCK_PICTURE" && value.length <= MAX_TAG_BYTES) {
                runCatching { Base64.getDecoder().decode(value) }.getOrNull()?.let { parseFlacPicture(it, 0, it.size, tags) }
            } else tags.field(key, value)
        }
    }
}

private fun parseFlacPicture(bytes: ByteArray, start: Int, end: Int, tags: Tags) {
    val reader = TagReader(bytes, start, end)
    val kind = reader.integer()
    val mime = reader.string(reader.integer(), Charsets.US_ASCII).lowercase(Locale.ROOT)
    reader.skip(reader.integer())
    reader.skip(16)
    val length = reader.integer()
    if (length <= MAX_ARTWORK_BYTES) tags.picture(reader.bytes(length), mime, kind)
}

private fun parseOgg(bytes: ByteArray, tags: Tags) {
    var offset = 0
    val packet = ByteArrayOutputStream()
    var packets = 0
    while (offset < bytes.size && packets < 8) {
        bytes.requireRange(offset, 27)
        if (!bytes.matches(offset, "OggS")) return
        val segments = bytes.unsigned(offset + 26)
        bytes.requireRange(offset + 27, segments)
        var body = offset + 27 + segments
        for (segment in 0 until segments) {
            val length = bytes.unsigned(offset + 27 + segment)
            bytes.requireRange(body, length)
            if (packet.size() + length > MAX_TAG_BYTES) throw TruncatedTag()
            packet.write(bytes, body, length)
            body += length
            if (length < 255) {
                val completed = packet.toByteArray()
                packets++
                when {
                    completed.size >= 19 && completed.matches(0, "OpusHead") -> {
                        val rawOutputGain = ((completed.unsigned(17) shl 8) or completed.unsigned(16)).toShort()
                        tags.opusHeaderOutputGainDb = rawOutputGain / 256f
                    }
                    completed.matches(0, "OpusTags") -> { parseVorbisComments(completed, 8, completed.size, tags); return }
                    completed.size > 7 && completed.unsigned(0) == 3 && completed.matches(1, "vorbis") -> { parseVorbisComments(completed, 7, completed.size, tags); return }
                }
                packet.reset()
            }
        }
        offset = body
    }
    if (packet.size() > 0) tags.partial = true
}

private fun parseWave(bytes: ByteArray, tags: Tags) {
    var offset = 12
    var byteRate = 0L
    repeat(MAX_FIELDS) {
        if (offset == bytes.size) return
        bytes.requireRange(offset, 8)
        val kind = bytes.ascii(offset, 4)
        val length = bytes.le(offset + 4, 4)
        val body = offset + 8
        if (kind == "data" && byteRate > 0) tags.duration = length * 1_000 / byteRate
        bytes.requireRange(body, length.boundedInt())
        when (kind) {
            "fmt " -> if (length >= 12) byteRate = bytes.le(body + 8, 4)
            "id3 ", "ID3 " -> if (bytes.matches(body, "ID3")) parseId3(bytes, body, tags)
            "LIST" -> if (length >= 4 && bytes.matches(body, "INFO")) {
                var entry = body + 4
                while (entry + 8 <= body + length) {
                    val key = bytes.ascii(entry, 4)
                    val size = bytes.le(entry + 4, 4).boundedInt()
                    bytes.requireRange(entry + 8, size)
                    val value = bytes.text(entry + 8, entry + 8 + size, 3)
                    tags.field(when (key) { "INAM" -> "TITLE"; "IART" -> "ARTIST"; "IPRD" -> "ALBUM"; else -> key }, value)
                    entry += 8 + size + size % 2
                }
            }
        }
        val next = body.toLong() + length + length % 2
        if (next > Int.MAX_VALUE) throw TruncatedTag()
        offset = next.toInt()
    }
    tags.partial = true
}

private fun parseMp4(bytes: ByteArray, start: Int, end: Int, tags: Tags, depth: Int) {
    if (depth > 8) return
    var offset = start
    var fields = 0
    while (offset + 8 <= end && fields++ < MAX_FIELDS) {
        var length = bytes.be(offset, 4)
        val kind = bytes.ascii(offset + 4, 4)
        var header = 8
        if (length == 1L) { bytes.requireRange(offset, 16); length = bytes.be(offset + 8, 8); header = 16 }
        if (length == 0L) length = (end - offset).toLong()
        if (length < header || length > end - offset) throw TruncatedTag()
        val body = offset + header
        val atomEnd = offset + length.toInt()
        when (kind) {
            "moov", "udta", "ilst" -> parseMp4(bytes, body, atomEnd, tags, depth + 1)
            "meta" -> if (body + 4 <= atomEnd) parseMp4(bytes, body + 4, atomEnd, tags, depth + 1)
            "©nam", "©ART", "aART", "©alb", "©lyr", "©cmt", "covr" -> {
                var data = body
                while (data + 16 <= atomEnd) {
                    val size = bytes.be(data, 4).boundedInt()
                    if (size < 16 || size > atomEnd - data) break
                    if (bytes.matches(data + 4, "data")) {
                        val type = bytes.be(data + 8, 4).toInt() and 0xffffff
                        val content = bytes.copyOfRange(data + 16, data + size)
                        if (kind == "covr") tags.picture(content, if (type == 14) "image/png" else "image/jpeg", 3)
                        else tags.field(when (kind) { "©nam" -> "TITLE"; "©ART", "aART" -> "ARTIST"; "©alb" -> "ALBUM"; "©cmt" -> "COMMENT"; else -> "LYRICS" }, String(content, Charsets.UTF_8))
                    }
                    data += size
                }
            }
            "----" -> {
                var child = body
                var freeformName: String? = null
                var freeformValue: String? = null
                while (child + 8 <= atomEnd) {
                    val size = bytes.be(child, 4).boundedInt()
                    val childKind = bytes.ascii(child + 4, 4)
                    if (size < 8 || size > atomEnd - child) break
                    val childBody = child + 8
                    when (childKind) {
                        "name" -> if (size > 12) freeformName = String(bytes, childBody + 4, size - 12, Charsets.UTF_8)
                        "data" -> if (size > 16) freeformValue = String(bytes, childBody + 8, size - 16, Charsets.UTF_8)
                    }
                    child += size
                }
                if (!freeformName.isNullOrBlank() && !freeformValue.isNullOrBlank()) {
                    tags.field(freeformName, freeformValue)
                }
            }
            "mvhd" -> if (body + 20 <= atomEnd) {
                val version = bytes.unsigned(body)
                val rateOffset = body + if (version == 1) 20 else 12
                val durationOffset = rateOffset + 4
                val durationBytes = if (version == 1) 8 else 4
                if (durationOffset + durationBytes <= atomEnd) {
                    val rate = bytes.be(rateOffset, 4)
                    val duration = bytes.be(durationOffset, durationBytes)
                    if (rate > 0 && duration in 1..Long.MAX_VALUE / 1_000) tags.duration = duration * 1_000 / rate
                }
            }
        }
        offset = atomEnd
    }
}

private class TagReader(private val data: ByteArray, private var position: Int, private val end: Int) {
    fun integer(little: Boolean = false): Int {
        require(4 <= end - position)
        val value = if (little) data.le(position, 4) else data.be(position, 4)
        position += 4
        return value.boundedInt()
    }
    fun skip(length: Int) { require(length >= 0 && length <= end - position); position += length }
    fun bytes(length: Int): ByteArray { require(length >= 0 && length <= end - position); return data.copyOfRange(position, position + length).also { position += length } }
    fun string(length: Int, charset: Charset): String { require(length >= 0 && length <= end - position); return String(data, position, length, charset).also { position += length } }
}

private fun ByteArray.requireRange(start: Int, length: Int) { if (start < 0 || length < 0 || start > size || length > size - start) throw TruncatedTag() }
private fun ByteArray.unsigned(offset: Int): Int = this[offset].toInt() and 0xff
private fun ByteArray.be(start: Int, count: Int): Long { requireRange(start, count); var value = 0L; repeat(count) { value = value shl 8 or unsigned(start + it).toLong() }; return value }
private fun ByteArray.le(start: Int, count: Int): Long { requireRange(start, count); var value = 0L; repeat(count) { value = value or (unsigned(start + it).toLong() shl (8 * it)) }; return value }
private fun ByteArray.synchsafe(offset: Int): Int { requireRange(offset, 4); require((0..3).all { unsigned(offset + it) < 128 }); return (0..3).fold(0) { value, index -> value shl 7 or unsigned(offset + index) } }
private fun ByteArray.matches(offset: Int, value: String): Boolean = offset >= 0 && value.length <= size - offset && value.indices.all { unsigned(offset + it) == value[it].code }
private fun ByteArray.ascii(start: Int, length: Int): String { requireRange(start, length); return String(this, start, length, Charsets.ISO_8859_1) }
private fun Long.boundedInt(): Int { if (this < 0 || this > Int.MAX_VALUE) throw TruncatedTag(); return toInt() }
private fun String.clean(): String = trim('\u0000', '\uFEFF', '\uFFFE', ' ', '\r', '\n', '\t')
private fun ByteArray.indexOfZero(start: Int): Int { for (index in start until size) if (this[index] == 0.toByte()) return index; throw TruncatedTag() }
private fun ByteArray.text(start: Int, end: Int, encoding: Int): String {
    requireRange(start, end - start)
    val charset = when {
        encoding in setOf(1, 2, 4) && end - start >= 2 && unsigned(start) == 0xff && unsigned(start + 1) == 0xfe -> Charsets.UTF_16LE
        encoding in setOf(1, 2, 4) && end - start >= 2 && unsigned(start) == 0xfe && unsigned(start + 1) == 0xff -> Charsets.UTF_16BE
        else -> when (encoding) { 0 -> Charsets.ISO_8859_1; 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; 4 -> Charsets.UTF_16LE; else -> return "" }
    }
    return String(this, start, minOf(end - start, MAX_TEXT_BYTES), charset).clean()
}
private fun ByteArray.terminated(start: Int, encoding: Int): Pair<String, Int> {
    if (start > size) throw TruncatedTag()
    val width = if (encoding == 1 || encoding == 2 || encoding == 4) 2 else 1
    var offset = start
    while (offset + width <= size) {
        if (this[offset] == 0.toByte() && (width == 1 || this[offset + 1] == 0.toByte())) return text(start, offset, encoding) to offset + width
        offset += width
    }
    throw TruncatedTag()
}
private fun ByteArray.id3Encoding(): Int {
    val encoding = unsigned(0)
    if (encoding != 1) return encoding
    for (offset in 1 until minOf(size - 1, 32)) {
        if (unsigned(offset) == 0xff && unsigned(offset + 1) == 0xfe) return 4
        if (unsigned(offset) == 0xfe && unsigned(offset + 1) == 0xff) return 2
    }
    return 1
}
private fun deunsynchronize(bytes: ByteArray): ByteArray {
    val output = ByteArrayOutputStream(bytes.size)
    var offset = 0
    while (offset < bytes.size) {
        val value = bytes[offset++]
        output.write(value.toInt())
        if (value == 0xff.toByte() && offset < bytes.size && bytes[offset] == 0.toByte()) offset++
    }
    return output.toByteArray()
}

private fun parseReplayGainDb(raw: String): Float? {
    val cleaned = raw.trim()
        .replace(Regex("\\s*db$", RegexOption.IGNORE_CASE), "")
        .replace(',', '.')
        .trim()
    val parsed = cleaned.toFloatOrNull() ?: return null
    if (!parsed.isFinite() || parsed < -30f || parsed > 30f) return null
    return parsed
}

private fun parseReplayGainPeak(raw: String): Float? {
    val cleaned = raw.trim().replace(',', '.')
    val parsed = cleaned.toFloatOrNull() ?: return null
    if (!parsed.isFinite() || parsed < 0.001f || parsed > 4.0f) return null
    return parsed
}

private fun parseOpusR128Q78Db(raw: String): Float? {
    val q78 = raw.trim().toIntOrNull() ?: return null
    if (q78 < -32_768 || q78 > 32_767) return null
    val db = q78 / 256f
    if (!db.isFinite() || db < -30f || db > 30f) return null
    return db
}
