package com.aemusic.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LoudnessNormalizerTest {
    @Test
    fun `disabled processor passes pcm16 audio through bit-exact`() {
        val processor = LoudnessNormalizerAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        assertFalse(processor.isEnabled())

        val input = ShortArray(200) { idx -> if (idx % 2 == 0) 1200 else -1200 }
        val output = processor.processPcm16ForTest(input)
        assertEquals(input.toList(), output.toList())
    }

    @Test
    fun `enabled processor boosts quiet tracks and attenuates overly loud tracks without clipping`() {
        val processor = LoudnessNormalizerAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.setEnabled(true)

        val quietChunk = ShortArray(2_048) { idx -> if (idx % 2 == 0) 900 else -900 }
        var quietOutPeak = 0
        repeat(45) {
            val out = processor.processPcm16ForTest(quietChunk)
            quietOutPeak = out.maxOf { abs(it.toInt()) }
        }
        assertTrue("Expected quiet signal boosted (> 1600), got $quietOutPeak", quietOutPeak > 1_600)

        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val loudChunk = ShortArray(2_048) { idx -> if (idx % 2 == 0) 31_000 else -31_000 }
        var loudOutput = ShortArray(0)
        repeat(25) {
            loudOutput = processor.processPcm16ForTest(loudChunk)
        }
        val loudOutPeak = loudOutput.maxOf { abs(it.toInt()) }
        assertTrue("Expected loud signal attenuated (< 25000), got $loudOutPeak", loudOutPeak < 25_000)
        assertTrue("Output must never overflow Short range", loudOutput.all { abs(it.toInt()) <= Short.MAX_VALUE.toInt() })
    }

    @Test
    fun `night listening state defaults loudness normalization to off and headers cover all cdn hosts`() {
        assertFalse(NightListeningState().loudnessNormalizationEnabled)

        val biliHeaders = StreamRequestHeaders.getForUrl("https://upos-hz-mirrorakam.akamaized.net/upgcxcode/123.m4s")
        assertTrue(biliHeaders["Referer"]?.contains("bilibili.com") == true)

        val qqHeaders = StreamRequestHeaders.getForUrl("https://ws.stream.qqmusic.qq.com/test.m4a")
        assertTrue(qqHeaders["Referer"]?.contains("y.qq.com") == true)

        val miguHeaders = StreamRequestHeaders.getForUrl("https://freetyst.nf.migu.cn/test.mp3")
        assertTrue(miguHeaders["Referer"]?.contains("migu.cn") == true)

        val kuwoHeaders = StreamRequestHeaders.getForUrl("https://other.kuwo.cn/test.mp3")
        assertTrue(kuwoHeaders["Referer"]?.contains("kuwo.cn") == true)
    }

    @Test
    fun `static ReplayGain applies exact attenuation peak anti-clipping stereo symmetry and bypass`() {
        val processor = LoudnessNormalizerAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.setTrackLoudnessHint(TrackLoudnessHint(gainDb = -6.0f, peak = 0.90f))
        processor.setEnabled(true)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val stereoInput = ShortArray(200) { 10_000.toShort() }
        val attenuated = processor.processPcm16ForTest(stereoInput)
        for (i in 0 until attenuated.size step 2) {
            assertEquals("L/R channels must stay identical on every frame", attenuated[i], attenuated[i + 1])
        }
        val expectedHalf = attenuated[20].toInt()
        assertTrue("Expected ~5012 attenuation for -6 dB, got $expectedHalf", expectedHalf in 4850..5150)

        // Peak anti-clipping: +10 dB requested (~3.16x), but peak=0.95 clamps linear gain to 0.98 / 0.95 = 1.0316x.
        val clampedGain = computeStaticLinearGain(gainDb = 10.0f, peak = 0.95f)!!
        assertEquals(0.98f / 0.95f, clampedGain, 0.002f)

        // Stereo gain ramp consistency when no static hint is set and signal ramps dynamically.
        processor.setTrackLoudnessHint(null)
        assertNull(processor.activeStaticGainForTest())
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val quietStereo = ShortArray(512) { 1_000.toShort() }
        val ramped = processor.processPcm16ForTest(quietStereo)
        for (i in 0 until ramped.size step 2) {
            assertEquals("Dynamic ramp L/R must stay identical", ramped[i], ramped[i + 1])
        }

        // Disabled processor passes audio through bit-exact after flush even if a static hint is stored.
        processor.setTrackLoudnessHint(TrackLoudnessHint(gainDb = -8.0f, peak = 0.5f))
        processor.setEnabled(false)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val exact = processor.processPcm16ForTest(stereoInput)
        assertEquals(stereoInput.toList(), exact.toList())
    }
}
