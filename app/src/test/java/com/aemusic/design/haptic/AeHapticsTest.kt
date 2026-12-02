package com.aemusic.design.haptic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AeHapticsTest {
    @Test
    fun normalizedSpec_clampsOutOfRangeValues() {
        val spec = AeHapticSpec(
            enabled = true,
            strength = 2.5f,
            sliderStepGranularity = 0.001f,
        ).normalized()
        assertEquals(AeHapticSpec.MaxStrength, spec.strength, 0.0001f)
        assertEquals(AeHapticSpec.MinGranularity, spec.sliderStepGranularity, 0.0001f)

        val low = AeHapticSpec(
            strength = 0f,
            sliderStepGranularity = 0.5f,
        ).normalized()
        assertEquals(AeHapticSpec.MinStrength, low.strength, 0.0001f)
        assertEquals(AeHapticSpec.MaxGranularity, low.sliderStepGranularity, 0.0001f)
    }

    @Test
    fun quantizeSliderBucket_followsGranularity() {
        assertEquals(0, quantizeSliderBucket(0.0f, 0.02f))
        assertEquals(1, quantizeSliderBucket(0.02f, 0.02f))
        assertEquals(25, quantizeSliderBucket(0.50f, 0.02f))
        assertEquals(50, quantizeSliderBucket(1.0f, 0.02f))
        assertEquals(100, quantizeSliderBucket(1.0f, 0.01f))
    }

    @Test
    fun shouldTriggerSliderTick_enforcesBucketChangeAndCooldown() {
        assertFalse(shouldTriggerSliderTick(previousBucket = 10, newBucket = 10, elapsedMs = 50L))
        assertFalse(shouldTriggerSliderTick(previousBucket = 10, newBucket = 11, elapsedMs = 5L))
        assertTrue(shouldTriggerSliderTick(previousBucket = 10, newBucket = 11, elapsedMs = 18L))
    }

    @Test
    fun scaledAmplitude_respectsMinMaxBounds() {
        assertEquals(1, scaledAmplitude(baseAmplitude = 10, strength = 0.1f, attenuation = 0.1f))
        assertEquals(255, scaledAmplitude(baseAmplitude = 255, strength = 1.0f))
    }

    @Test
    fun controllerWithoutAndroidContext_doesNotCrash() {
        val controller = AeHapticController(context = null, view = null, spec = AeHapticSpec.Default)
        assertFalse(controller.supportsVariableIntensity)
        controller.perform(AeHapticEvent.ConfirmClick)
        controller.onSliderMove(0.25f, nowMs = 100L)
        controller.onSliderMove(0.27f, nowMs = 150L)
        controller.onSliderMove(1.0f, nowMs = 200L)
        controller.resetSliderTracking()
    }
}
