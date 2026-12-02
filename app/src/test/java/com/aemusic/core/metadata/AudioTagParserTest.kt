package com.aemusic.core.metadata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AudioTagParserTest {
    @Test fun id3ReadsUnicodeMetadataEmbeddedLyricsAndFrontCoverWithoutSplittingArtistSlash() {
        val back = byteArrayOf(1, 2, 3)
        val front = byteArrayOf(4, 5, 6)
        val bytes = id3(3,
            frame("TIT2", byteArrayOf(1) + utf16("春天的歌")),
            frame("TPE1", text("AC/DC")),
            frame("TALB", text("Original album")),
            frame("USLT", byteArrayOf(1) + "eng".toByteArray() + utf16("") + utf16("[00:01.200]First line\n[00:02.000]Second line")),
            frame("APIC", picture(4, back)),
            frame("APIC", picture(3, front)),
        )
        val result = parseAudioTags(bytes)
        assertEquals("春天的歌", result.title)
        assertEquals(listOf("AC/DC"), result.artists)
        assertEquals("Original album", result.album)
        assertTrue(result.lyrics!!.contains("[00:01.200]"))
        assertArrayEquals(front, result.artwork)
        assertEquals("image/jpeg", result.artworkMimeType)
        assertFalse(result.isPartial)
    }

    @Test fun id3v24UsesSynchsafeLengthsAndFrameUnsynchronisation() {
        val rawPicture = picture(3, byteArrayOf(0xff.toByte(), 0xe0.toByte(), 0, 4))
        val encoded = unsynchronize(rawPicture)
        val bytes = id3(4,
            frame("TIT2", text("Title"), version = 4),
            frame("TXXX", text("LYRICS\u0000[00:03.000]Hello"), version = 4),
            frame("APIC", encoded, version = 4, flags = 2),
        )
        val result = parseAudioTags(bytes)
        assertEquals("Title", result.title)
        assertEquals("[00:03.000]Hello", result.lyrics)
        assertArrayEquals(byteArrayOf(0xff.toByte(), 0xe0.toByte(), 0, 4), result.artwork)
    }

    @Test fun emptyApicMimeUsesImageMagicIncludingUnknownPictureKind() {
        val images = listOf(
            byteArrayOf(-1, -40, -1, -32, 0, 16) to "image/jpeg",
            byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10) to "image/png",
        )
        for ((image, mime) in images) {
            val result = parseAudioTags(id3(3, frame("APIC", byteArrayOf(0, 0, -1, 0) + image)))
            assertArrayEquals(image, result.artwork)
            assertEquals(mime, result.artworkMimeType)
            assertFalse(result.isPartial)
        }
    }

    @Test fun emptyApicMimeDoesNotInventAnImageForUnknownOrExternalPayload() {
        for (payload in listOf(byteArrayOf(1, 2, 3), "https://example.invalid/cover.jpg".toByteArray())) {
            val result = parseAudioTags(id3(3, frame("APIC", byteArrayOf(0, 0, 3, 0) + payload)))
            assertNull(result.artwork)
            assertNull(result.artworkMimeType)
        }
    }

    @Test fun id3v22AndMillisecondSynchronizedLyricsRemainReadable() {
        val line = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            "First\u0000".toByteArray() + be(1_250) + "Second\u0000".toByteArray() + be(60_200)
        val result = parseAudioTags(id3(2,
            frame22("TT2", text("Older title")), frame22("TP1", text("Artist")), frame22("SLT", line)))
        assertEquals("Older title", result.title)
        assertEquals(listOf("Artist"), result.artists)
        assertEquals("[00:01.250]First\n[01:00.200]Second", result.lyrics)
    }

    @Test fun encryptedNeteaseCommentAndCompressedFramesAreNotPresentedAsLyricsOrMetadata() {
        val comment = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "163 key(Don't modify): encrypted payload".toByteArray()
        val result = parseAudioTags(id3(3,
            frame("COMM", comment), frame("TIT2", text("Compressed invalid title"), flags = 0x80),
            frame("TALB", text("Actual album"))))
        assertNull(result.lyrics)
        assertNull(result.title)
        assertEquals("Actual album", result.album)
        assertEquals("163 key(Don't modify): encrypted payload", result.neteaseComment)
    }

    @Test fun flacReadsCommentsDurationAndFrontPicture() {
        val picture = byteArrayOf(9, 8, 7)
        val packed = (48_000L shl 44) or (2L shl 41) or (15L shl 36) or (48_000L * 125)
        val streamInfo = ByteArray(10) + be(packed, 8) + ByteArray(16)
        val comments = comments("TITLE=Flac title", "ARTIST=AC/DC", "ARTIST=Guest", "ALBUM=Flac album", "LYRICS=[00:01.00]A line")
        val bytes = "fLaC".toByteArray() + flacBlock(0, streamInfo) + flacBlock(4, comments) + flacBlock(6, flacPicture(picture), last = true)
        val result = parseAudioTags(bytes)
        assertEquals("Flac title", result.title)
        assertEquals(listOf("AC/DC", "Guest"), result.artists)
        assertEquals("Flac album", result.album)
        assertEquals(125_000L, result.durationMs)
        assertEquals("[00:01.00]A line", result.lyrics)
        assertArrayEquals(picture, result.artwork)
        assertFalse(result.isPartial)
    }

    @Test fun advertisedTagOrMetadataBlockBeyondPrefixMarksPartialAndPreservesKnownFields() {
        val complete = id3(3, frame("TIT2", text("Keep title")), frame("APIC", picture(3, ByteArray(2_000))))
        val prefix = complete.copyOf(100)
        val result = parseAudioTags(prefix)
        assertEquals("Keep title", result.title)
        assertTrue(result.isPartial)
        val flac = "fLaC".toByteArray() + byteArrayOf(0x84.toByte(), 0, 0x10, 0) + ByteArray(20)
        assertTrue(parseAudioTags(flac).isPartial)
    }

    @Test fun malformedPictureDoesNotEraseFollowingTextFrames() {
        val result = parseAudioTags(id3(3,
            frame("APIC", byteArrayOf(3) + "unterminated mime".toByteArray()),
            frame("TIT2", text("Still readable")) ))
        assertEquals("Still readable", result.title)
        assertTrue(result.isPartial)
    }

    @Test fun opusCommentsCanSpanOggPagesAndContainEmbeddedLyrics() {
        val packet = "OpusTags".toByteArray() + comments("TITLE=Opus title", "ARTIST=Singer", "LYRICS=" + "line ".repeat(70))
        val first = oggPage(packet.copyOfRange(0, 255), byteArrayOf(255.toByte()))
        val second = oggPage(packet.copyOfRange(255, packet.size), byteArrayOf((packet.size - 255).toByte()))
        val result = parseAudioTags(first + second)
        assertEquals("Opus title", result.title)
        assertEquals(listOf("Singer"), result.artists)
        assertTrue(result.lyrics!!.startsWith("line line"))
    }

    @Test fun wavInfoAndEmbeddedId3TagsAreReadableWithoutAudioDecoding() {
        val info = "INFO".toByteArray() + riffChunk("INAM", "Wave title\u0000".toByteArray()) +
            riffChunk("IART", "Wave artist\u0000".toByteArray()) + riffChunk("IPRD", "Wave album\u0000".toByteArray())
        val format = le(1, 2) + le(1, 2) + le(8_000) + le(16_000) + le(2, 2) + le(16, 2)
        val chunks = riffChunk("fmt ", format) + riffChunk("LIST", info) +
            riffChunk("id3 ", id3(3, frame("USLT", byteArrayOf(3) + "eng\u0000Words".toByteArray()))) + riffChunk("data", ByteArray(16))
        val result = parseAudioTags("RIFF".toByteArray() + le(chunks.size + 4) + "WAVE".toByteArray() + chunks)
        assertEquals("Wave title", result.title)
        assertEquals(listOf("Wave artist"), result.artists)
        assertEquals("Wave album", result.album)
        assertEquals("Words", result.lyrics)
        assertEquals(1L, result.durationMs)
    }

    @Test fun mp4IlstTagsAreReadWhenMetadataIsPresentInPrefix() {
        val data = atom("data", be(1) + be(0) + "M4A title".toByteArray())
        val artist = atom("data", be(1) + be(0) + "Artist".toByteArray())
        val lyric = atom("data", be(1) + be(0) + "Embedded words".toByteArray())
        val ilst = atom("ilst", atom("©nam", data) + atom("©ART", artist) + atom("©lyr", lyric))
        val bytes = atom("ftyp", "M4A ".toByteArray()) + atom("moov", atom("udta", atom("meta", ByteArray(4) + ilst)))
        val result = parseAudioTags(bytes)
        assertEquals("M4A title", result.title)
        assertEquals(listOf("Artist"), result.artists)
        assertEquals("Embedded words", result.lyrics)
    }

    @Test fun malformedSizeAndUnknownEncryptedFileNeverThrowOrInventTags() {
        assertTrue(parseAudioTags("ID3".toByteArray() + byteArrayOf(3, 0, 0, 127, 127, 127, 127)).isPartial)
        val result = parseAudioTags("Encrypted MFLAC header".toByteArray())
        assertNull(result.title)
        assertNull(result.lyrics)
        assertNull(result.artwork)
    }

    @Test fun replayGainAndOpusR128TagsParseAcrossId3FlacOpusAndMp4WhileRejectingCorruptValues() {
        val id3Bytes = id3(
            4,
            frame("TXXX", text("REPLAYGAIN_TRACK_GAIN\u0000-6.25 dB"), version = 4),
            frame("TXXX", text("REPLAYGAIN_TRACK_PEAK\u00000.912"), version = 4),
            frame("TXXX", text("REPLAYGAIN_ALBUM_GAIN\u0000+1,5 dB"), version = 4),
        )
        val id3Rg = parseAudioTags(id3Bytes).replayGain!!
        assertEquals(-6.25f, id3Rg.trackGainDb!!, 0.001f)
        assertEquals(0.912f, id3Rg.trackPeak!!, 0.001f)
        assertEquals(1.5f, id3Rg.albumGainDb!!, 0.001f)
        val resolvedId3 = id3Rg.resolvedTrackGain()!!
        assertEquals(-6.25f, resolvedId3.first, 0.001f)
        assertEquals(0.912f, resolvedId3.second!!, 0.001f)

        val flacComments = comments("REPLAYGAIN_TRACK_GAIN=-4.50 dB", "REPLAYGAIN_TRACK_PEAK=0.88")
        val flacResult = parseAudioTags("fLaC".toByteArray() + flacBlock(4, flacComments, last = true))
        assertEquals(-4.50f, flacResult.replayGain?.resolvedTrackGain()?.first!!, 0.001f)

        // OpusHead output_gain = +2.0 dB (+512 Q7.8) should be informational only and never double-added to R128_TRACK_GAIN.
        val opusHead = "OpusHead".toByteArray() + byteArrayOf(1, 2, 0, 0, 0, 0, 0, 0) + le(512, 2) + byteArrayOf(0)
        val opusTags = "OpusTags".toByteArray() + comments("R128_TRACK_GAIN=-1280")
        val opusResult = parseAudioTags(
            oggPage(opusHead, byteArrayOf(opusHead.size.toByte())) +
                oggPage(opusTags, byteArrayOf(opusTags.size.toByte())),
        )
        val opusRg = opusResult.replayGain!!
        assertEquals(2.0f, opusRg.opusHeaderOutputGainDb!!, 0.001f)
        assertEquals(-5.0f, opusRg.r128TrackGainDb!!, 0.001f)
        // -5.0 dB (R128 -23 LUFS) aligned to ReplayGain -18 LUFS target => 0.0 dB.
        assertEquals(0.0f, opusRg.resolvedTrackGain()!!.first, 0.001f)

        val mp4Freeform = atom(
            "----",
            atom("mean", ByteArray(4) + "com.apple.iTunes".toByteArray()) +
                atom("name", ByteArray(4) + "REPLAYGAIN_TRACK_GAIN".toByteArray()) +
                atom("data", be(1) + be(0) + "-3.75 dB".toByteArray()),
        )
        val mp4Bytes = atom("ftyp", "M4A ".toByteArray()) +
            atom("moov", atom("udta", atom("meta", ByteArray(4) + atom("ilst", mp4Freeform))))
        assertEquals(-3.75f, parseAudioTags(mp4Bytes).replayGain?.resolvedTrackGain()?.first!!, 0.001f)

        val corrupt = comments(
            "REPLAYGAIN_TRACK_GAIN=NaN dB",
            "REPLAYGAIN_TRACK_GAIN=-99.0 dB",
            "REPLAYGAIN_TRACK_PEAK=0.0",
            "R128_TRACK_GAIN=not_an_int",
        )
        assertNull(parseAudioTags("fLaC".toByteArray() + flacBlock(4, corrupt, last = true)).replayGain)
    }

    private fun text(value: String) = byteArrayOf(3) + value.toByteArray(Charsets.UTF_8)
    private fun utf16(value: String) = byteArrayOf(0xff.toByte(), 0xfe.toByte()) + value.toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0)
    private fun picture(kind: Int, bytes: ByteArray) = byteArrayOf(3) + "image/jpeg\u0000".toByteArray() + byteArrayOf(kind.toByte(), 0) + bytes
    private fun id3(version: Int, vararg frames: ByteArray): ByteArray {
        val body = frames.fold(ByteArray(0)) { result, frame -> result + frame }
        return "ID3".toByteArray() + byteArrayOf(version.toByte(), 0, 0) + synchsafe(body.size) + body
    }
    private fun frame(id: String, payload: ByteArray, version: Int = 3, flags: Int = 0) = id.toByteArray() +
        (if (version == 4) synchsafe(payload.size) else be(payload.size)) + byteArrayOf(0, flags.toByte()) + payload
    private fun frame22(id: String, payload: ByteArray) = id.toByteArray() + be(payload.size, 3) + payload
    private fun be(value: Int, bytes: Int = 4) = be(value.toLong(), bytes)
    private fun be(value: Long, bytes: Int) = ByteArray(bytes) { index -> (value ushr (8 * (bytes - index - 1))).toByte() }
    private fun le(value: Int, bytes: Int = 4) = ByteArray(bytes) { index -> (value ushr (8 * index)).toByte() }
    private fun synchsafe(value: Int) = byteArrayOf((value ushr 21 and 127).toByte(), (value ushr 14 and 127).toByte(), (value ushr 7 and 127).toByte(), (value and 127).toByte())
    private fun comments(vararg values: String): ByteArray = le(0) + le(values.size) +
        values.fold(ByteArray(0)) { result, value -> value.toByteArray().let { result + le(it.size) + it } }
    private fun flacBlock(kind: Int, payload: ByteArray, last: Boolean = false) = byteArrayOf((kind or if (last) 0x80 else 0).toByte()) + be(payload.size, 3) + payload
    private fun flacPicture(bytes: ByteArray) = be(3) + be(10) + "image/jpeg".toByteArray() + be(0) + be(32) + be(32) + be(24) + be(0) + be(bytes.size) + bytes
    private fun oggPage(body: ByteArray, lengths: ByteArray) = "OggS".toByteArray() + ByteArray(22) + byteArrayOf(lengths.size.toByte()) + lengths + body
    private fun riffChunk(kind: String, bytes: ByteArray) = kind.toByteArray() + le(bytes.size) + bytes + if (bytes.size % 2 == 1) byteArrayOf(0) else ByteArray(0)
    private fun atom(kind: String, bytes: ByteArray) = be(bytes.size + 8) + kind.toByteArray(Charsets.ISO_8859_1) + bytes
    private fun unsynchronize(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        for (value in bytes) { output.write(value.toInt()); if (value == 0xff.toByte()) output.write(0) }
        return output.toByteArray()
    }
}
