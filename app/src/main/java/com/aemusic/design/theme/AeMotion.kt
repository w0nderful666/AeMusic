package com.aemusic.design.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlin.math.roundToInt

/**
 * Motion timing tokens only.  We intentionally do not invent a custom animation framework.
 */
object AeMotion {
    const val MinDismissMillis = 70
    const val PredictiveExitMillis = 130
    const val FastMillis = 150
    const val FadeMillis = 160
    const val StandardMillis = 220
    const val EmphasizedMillis = 400
    const val ContainerTransformMillis = 240
    const val ColorTransitionMillis = 450

    fun <T> pageEnterSpec(): FiniteAnimationSpec<T> =
        tween(StandardMillis, easing = FastOutSlowInEasing)

    fun <T> pageExitSpec(predictiveCommitted: Boolean = false): FiniteAnimationSpec<T> =
        tween(if (predictiveCommitted) PredictiveExitMillis else FadeMillis, easing = FastOutSlowInEasing)

    internal fun remainingExitDurationMs(fraction: Float, baseMillis: Int = FadeMillis): Int =
        ((1f - fraction.coerceIn(0f, 1f)) * baseMillis).roundToInt().coerceIn(MinDismissMillis, baseMillis)

    fun <T> navigationSpring(): SpringSpec<T> = spatialSpring()

    fun <T> feedbackSpring(): SpringSpec<T> = expressiveSpring()

    fun <T> spatialSpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> expressiveSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMedium,
    )
}
