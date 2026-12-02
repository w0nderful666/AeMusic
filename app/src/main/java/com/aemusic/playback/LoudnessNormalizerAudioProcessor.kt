package com.aemusic.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

data class TrackLoudnessHint(
    val gainDb: Float,
    val peak: Float? = null,
)

internal fun computeStaticLinearGain(
    gainDb: Float,
    peak: Float? = null,
    minLinearGain: Float = 0.15f,
    maxLinearGain: Float = 3.16f,
): Float? {
    if (!gainDb.isFinite() || gainDb < -30f || gainDb > 30f) return null
    val raw = 10.0.pow(gainDb / 20.0).toFloat()
    if (!raw.isFinite()) return null
    val peakLimited = if (peak != null && peak.isFinite() && peak > 0f && raw * peak > 0.98f) {
        0.98f / peak
    } else {
        raw
    }
    return peakLimited.coerceIn(minLinearGain, maxLinearGain)
}

/**
 * Real-time loudness normalizer operating directly on Media3's decoded PCM16 buffer.
 * Uses embedded ReplayGain / Opus R128 static track gain (with peak anti-clipping) when available,
 * and falls back smoothly to dynamic RMS loudness equalization for untagged streams.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class LoudnessNormalizerAudioProcessor : BaseAudioProcessor() {
    @Volatile
    private var enabled = false

    @Volatile
    private var staticTrackGain: Float? = null

    @Volatile
    private var staticTrackGainDb: Float? = null

    @Volatile
    private var smoothedRms = TARGET_RMS

    @Volatile
    private var currentGain = 1f

    @Volatile
    private var channelCount = 2

    fun isEnabled(): Boolean = enabled

    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value
        if (value) {
            smoothedRms = TARGET_RMS
        }
    }

    fun setTrackLoudnessHint(hint: TrackLoudnessHint?) {
        val computed = hint?.let { computeStaticLinearGain(it.gainDb, it.peak, MIN_STATIC_GAIN, MAX_STATIC_GAIN) }
        staticTrackGain = computed
        staticTrackGainDb = if (hint != null && computed != null) hint.gainDb else null
    }

    fun activeStaticGainDb(): Float? = staticTrackGainDb

    internal fun activeStaticGainForTest(): Float? = staticTrackGain

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channels = channelCount.coerceAtLeast(1)
        val frameBytes = channels * 2
        val usableBytes = (inputBuffer.remaining() / frameBytes) * frameBytes
        if (usableBytes <= 0) return

        val startPos = inputBuffer.position()
        val staticGain = staticTrackGain
        if (!enabled && abs(currentGain - 1f) < PASSTHROUGH_GAIN_EPSILON) {
            val out = replaceOutputBuffer(usableBytes)
            val slice = inputBuffer.slice().apply { limit(usableBytes) }
            out.put(slice)
            out.flip()
            inputBuffer.position(startPos + usableBytes)
            return
        }

        val targetGain = when {
            !enabled -> 1f
            staticGain != null -> staticGain
            else -> {
                val sampleCount = usableBytes / 2
                var sumSquares = 0.0
                for (i in 0 until sampleCount) {
                    val offset = startPos + i * 2
                    val low = inputBuffer.get(offset).toInt() and 0xFF
                    val high = inputBuffer.get(offset + 1).toInt()
                    val sample = ((high shl 8) or low).toShort()
                    val normalized = sample / 32768.0
                    sumSquares += normalized * normalized
                }
                val rms = sqrt(sumSquares / sampleCount).toFloat()
                if (rms > SILENCE_GATE_RMS) {
                    val envAlpha = if (rms > smoothedRms) RMS_ATTACK_ALPHA else RMS_RELEASE_ALPHA
                    smoothedRms += (rms - smoothedRms) * envAlpha
                }
                (TARGET_RMS / smoothedRms.coerceAtLeast(SILENCE_GATE_RMS)).coerceIn(MIN_GAIN, MAX_GAIN)
            }
        }

        val frameCount = usableBytes / frameBytes
        val out = replaceOutputBuffer(usableBytes).order(ByteOrder.LITTLE_ENDIAN)
        var gain = currentGain
        for (frame in 0 until frameCount) {
            // Step gain once per audio frame so left/right stereo channels receive identical amplification.
            val coeff = if (targetGain < gain) GAIN_ATTACK_COEFF else GAIN_RELEASE_COEFF
            gain += (targetGain - gain) * coeff
            val frameOffset = startPos + frame * frameBytes
            for (ch in 0 until channels) {
                val offset = frameOffset + ch * 2
                val low = inputBuffer.get(offset).toInt() and 0xFF
                val high = inputBuffer.get(offset + 1).toInt()
                val sample = ((high shl 8) or low).toShort()
                val scaled = (sample / 32768.0) * gain
                val absScaled = abs(scaled)
                val limited = if (absScaled > LIMITER_KNEE) {
                    val sign = if (scaled >= 0.0) 1.0 else -1.0
                    sign * (LIMITER_KNEE + LIMITER_HEADROOM * tanh((absScaled - LIMITER_KNEE) / LIMITER_SCALE))
                } else {
                    scaled
                }
                val pcm = (limited * 32767.0).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.put((pcm and 0xFF).toByte())
                out.put(((pcm ushr 8) and 0xFF).toByte())
            }
        }
        currentGain = gain
        inputBuffer.position(startPos + usableBytes)
        out.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        smoothedRms = TARGET_RMS
        currentGain = if (enabled) staticTrackGain ?: 1f else 1f
    }

    override fun onReset() {
        smoothedRms = TARGET_RMS
        currentGain = if (enabled) staticTrackGain ?: 1f else 1f
    }

    internal fun processPcm16ForTest(samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach(input::putShort)
        input.flip()
        queueInput(input)
        val output = getOutput().order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray(output.remaining() / 2) { output.getShort() }
    }

    private companion object {
        const val TARGET_RMS = 0.16f
        const val SILENCE_GATE_RMS = 0.004f
        const val MIN_GAIN = 0.32f
        const val MAX_GAIN = 2.8f
        const val MIN_STATIC_GAIN = 0.15f
        const val MAX_STATIC_GAIN = 3.16f
        const val RMS_ATTACK_ALPHA = 0.16f
        const val RMS_RELEASE_ALPHA = 0.03f
        const val GAIN_ATTACK_COEFF = 0.0025f
        const val GAIN_RELEASE_COEFF = 0.00025f
        const val PASSTHROUGH_GAIN_EPSILON = 0.002f
        const val LIMITER_KNEE = 0.90
        const val LIMITER_HEADROOM = 0.095
        const val LIMITER_SCALE = 0.10
    }
}
