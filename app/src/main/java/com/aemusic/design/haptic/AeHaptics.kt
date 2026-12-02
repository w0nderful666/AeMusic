package com.aemusic.design.haptic

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.roundToInt

/**
 * Motor waveform profiles allowing the user to tune haptic character for Z-axis, X-axis, or classic motors.
 */
enum class AeHapticProfile {
    Z_AXIS_CRISP,
    LINEAR_PRIMITIVE,
    SOFT_RESONANCE,
    SYSTEM_CLASSIC,
}

/**
 * Immutable global configuration for AeMusic tactile feedback.
 */
data class AeHapticSpec(
    val enabled: Boolean = true,
    val strength: Float = 0.80f,
    val profile: AeHapticProfile = AeHapticProfile.Z_AXIS_CRISP,
    val sliderHapticsEnabled: Boolean = true,
    val sliderStepGranularity: Float = 0.02f,
) {
    fun normalized(): AeHapticSpec = copy(
        strength = strength.coerceIn(MinStrength, MaxStrength),
        sliderStepGranularity = sliderStepGranularity.coerceIn(MinGranularity, MaxGranularity),
    )

    companion object {
        const val MinStrength = 0.10f
        const val MaxStrength = 1.00f
        const val MinGranularity = 0.01f
        const val MaxGranularity = 0.10f
        val Default = AeHapticSpec()
    }
}

/**
 * Semantic haptic events mapped consistently across transport controls, sliders, navigation, and actions.
 */
enum class AeHapticEvent {
    Tick,
    SliderStep,
    Boundary,
    LightClick,
    ConfirmClick,
    ToggleSwitch,
    FavoriteHeartbeat,
    HeavyImpact,
}

internal fun quantizeSliderBucket(fraction: Float, granularity: Float): Int {
    val safeFraction = fraction.coerceIn(0f, 1f)
    val safeStep = granularity.coerceIn(AeHapticSpec.MinGranularity, AeHapticSpec.MaxGranularity)
    return (safeFraction / safeStep).roundToInt()
}

internal fun shouldTriggerSliderTick(
    previousBucket: Int,
    newBucket: Int,
    elapsedMs: Long,
    minIntervalMs: Long = 18L,
): Boolean = previousBucket != newBucket && elapsedMs >= minIntervalMs

internal fun scaledAmplitude(baseAmplitude: Int, strength: Float, attenuation: Float = 1f): Int =
    (baseAmplitude * strength.coerceIn(AeHapticSpec.MinStrength, AeHapticSpec.MaxStrength) * attenuation)
        .roundToInt()
        .coerceIn(1, 255)

/**
 * Unified haptic dispatcher bridging Android Vibrator waveforms, API 30+ composition primitives,
 * and View haptic fallbacks without crashing on emulator or non-vibrator hardware.
 */
class AeHapticController(
    context: Context?,
    private val view: View?,
    val spec: AeHapticSpec,
) {
    private val vibrator: Vibrator? = resolveVibrator(context)
    private var lastSliderBucket: Int = -1
    private var lastSliderTickMs: Long = 0L

    val supportsVariableIntensity: Boolean
        get() {
            if (spec.profile == AeHapticProfile.SYSTEM_CLASSIC) return false
            val motor = vibrator ?: return false
            return runCatching {
                if (!motor.hasVibrator()) return@runCatching false
                if (motor.hasAmplitudeControl()) return@runCatching true
                if (spec.profile != AeHapticProfile.LINEAR_PRIMITIVE || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    return@runCatching false
                }
                motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) ||
                    motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) ||
                    motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE) ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD))
            }.getOrDefault(false)
        }

    fun perform(event: AeHapticEvent) {
        if (!spec.enabled) return
        when (spec.profile) {
            AeHapticProfile.SYSTEM_CLASSIC -> performSystemClassic(event)
            AeHapticProfile.LINEAR_PRIMITIVE -> {
                if (!performLinearPrimitive(event)) {
                    performAmplitudeWaveform(event, attenuation = 1f)
                }
            }
            AeHapticProfile.Z_AXIS_CRISP -> performAmplitudeWaveform(event, attenuation = 1f)
            AeHapticProfile.SOFT_RESONANCE -> performAmplitudeWaveform(event, attenuation = 0.62f, softenDurations = true)
        }
    }

    fun onSliderMove(fraction: Float, nowMs: Long = uptimeMillisSafe()) {
        if (!spec.enabled || !spec.sliderHapticsEnabled) return
        val clamped = fraction.coerceIn(0f, 1f)
        val bucket = quantizeSliderBucket(clamped, spec.sliderStepGranularity)
        if (lastSliderBucket < 0) {
            lastSliderBucket = bucket
            lastSliderTickMs = nowMs
            return
        }
        val elapsed = (nowMs - lastSliderTickMs).coerceAtLeast(0L)
        if (shouldTriggerSliderTick(lastSliderBucket, bucket, elapsed)) {
            lastSliderBucket = bucket
            lastSliderTickMs = nowMs
            val isEdge = clamped <= 0.005f || clamped >= 0.995f
            perform(if (isEdge) AeHapticEvent.Boundary else AeHapticEvent.SliderStep)
        }
    }

    fun resetSliderTracking() {
        lastSliderBucket = -1
        lastSliderTickMs = 0L
    }

    private fun performLinearPrimitive(event: AeHapticEvent): Boolean {
        val vib = vibrator ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !vib.hasVibrator()) return false
        val scale = spec.strength.coerceIn(AeHapticSpec.MinStrength, AeHapticSpec.MaxStrength)
        val composition = VibrationEffect.startComposition()
        val primitiveSupported = when (event) {
            AeHapticEvent.Tick, AeHapticEvent.SliderStep -> {
                if (!vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) return false
                composition.addPrimitive(
                    VibrationEffect.Composition.PRIMITIVE_TICK,
                    scale * if (event == AeHapticEvent.SliderStep) 0.65f else 0.78f,
                )
                true
            }
            AeHapticEvent.LightClick -> {
                if (!vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) return false
                composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale * 0.85f)
                true
            }
            AeHapticEvent.ConfirmClick, AeHapticEvent.ToggleSwitch -> {
                if (!vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) return false
                composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
                true
            }
            AeHapticEvent.Boundary -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)
                ) {
                    composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, scale)
                    true
                } else if (vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                    composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
                    true
                } else {
                    false
                }
            }
            AeHapticEvent.FavoriteHeartbeat -> {
                if (!vib.areAllPrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_TICK,
                        VibrationEffect.Composition.PRIMITIVE_CLICK,
                    )
                ) {
                    return false
                }
                composition
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale * 0.78f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale, 52)
                true
            }
            AeHapticEvent.HeavyImpact -> {
                if (!vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE)) return false
                composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, scale)
                true
            }
        }
        if (!primitiveSupported) return false
        return runCatching {
            vib.vibrate(composition.compose())
            true
        }.getOrDefault(false)
    }

    private fun performAmplitudeWaveform(
        event: AeHapticEvent,
        attenuation: Float,
        softenDurations: Boolean = false,
    ) {
        val vib = vibrator
        if (vib == null || !runCatching { vib.hasVibrator() }.getOrDefault(false)) {
            performSystemClassic(event)
            return
        }
        val canVaryAmplitude = runCatching { vib.hasAmplitudeControl() }.getOrDefault(false)
        if (!canVaryAmplitude) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val predefined = when (event) {
                    AeHapticEvent.Tick, AeHapticEvent.SliderStep, AeHapticEvent.LightClick -> VibrationEffect.EFFECT_TICK
                    AeHapticEvent.ConfirmClick, AeHapticEvent.ToggleSwitch, AeHapticEvent.Boundary -> VibrationEffect.EFFECT_CLICK
                    AeHapticEvent.FavoriteHeartbeat -> VibrationEffect.EFFECT_DOUBLE_CLICK
                    AeHapticEvent.HeavyImpact -> VibrationEffect.EFFECT_HEAVY_CLICK
                }
                runCatching { vib.vibrate(VibrationEffect.createPredefined(predefined)) }
                    .onFailure { performSystemClassic(event) }
            } else {
                performSystemClassic(event)
            }
            return
        }

        val durationScale = if (softenDurations) 1.35f else 1f
        val effect = when (event) {
            AeHapticEvent.SliderStep -> VibrationEffect.createOneShot(
                (7f * durationScale).roundToInt().toLong(),
                scaledAmplitude(175, spec.strength, attenuation),
            )
            AeHapticEvent.Tick -> VibrationEffect.createOneShot(
                (9f * durationScale).roundToInt().toLong(),
                scaledAmplitude(170, spec.strength, attenuation),
            )
            AeHapticEvent.LightClick -> VibrationEffect.createOneShot(
                (11f * durationScale).roundToInt().toLong(),
                scaledAmplitude(190, spec.strength, attenuation),
            )
            AeHapticEvent.ToggleSwitch -> VibrationEffect.createOneShot(
                (13f * durationScale).roundToInt().toLong(),
                scaledAmplitude(210, spec.strength, attenuation),
            )
            AeHapticEvent.ConfirmClick -> VibrationEffect.createOneShot(
                (15f * durationScale).roundToInt().toLong(),
                scaledAmplitude(230, spec.strength, attenuation),
            )
            AeHapticEvent.Boundary -> VibrationEffect.createOneShot(
                (18f * durationScale).roundToInt().toLong(),
                scaledAmplitude(255, spec.strength, attenuation),
            )
            AeHapticEvent.FavoriteHeartbeat -> VibrationEffect.createWaveform(
                longArrayOf(0L, 11L, 48L, 17L),
                intArrayOf(
                    0,
                    scaledAmplitude(185, spec.strength, attenuation),
                    0,
                    scaledAmplitude(245, spec.strength, attenuation),
                ),
                -1,
            )
            AeHapticEvent.HeavyImpact -> VibrationEffect.createOneShot(
                (24f * durationScale).roundToInt().toLong(),
                scaledAmplitude(255, spec.strength, attenuation),
            )
        }
        runCatching { vib.vibrate(effect) }
            .onFailure { performSystemClassic(event) }
    }

    private fun performSystemClassic(event: AeHapticEvent) {
        val targetView = view ?: return
        val constant = when (event) {
            AeHapticEvent.SliderStep, AeHapticEvent.Tick -> HapticFeedbackConstants.CLOCK_TICK
            AeHapticEvent.LightClick, AeHapticEvent.ToggleSwitch -> HapticFeedbackConstants.CONTEXT_CLICK
            AeHapticEvent.ConfirmClick, AeHapticEvent.Boundary, AeHapticEvent.FavoriteHeartbeat -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                else HapticFeedbackConstants.VIRTUAL_KEY
            }
            AeHapticEvent.HeavyImpact -> HapticFeedbackConstants.LONG_PRESS
        }
        runCatching { targetView.performHapticFeedback(constant) }
    }

    private fun resolveVibrator(context: Context?): Vibrator? {
        if (context == null) return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    private fun uptimeMillisSafe(): Long = try {
        SystemClock.uptimeMillis()
    } catch (_: Throwable) {
        System.currentTimeMillis()
    }
}

val LocalAeHaptics = staticCompositionLocalOf {
    AeHapticController(context = null, view = null, spec = AeHapticSpec.Default)
}
