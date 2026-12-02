package com.aemusic.design.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import com.aemusic.design.theme.AeMotion
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.artworkBackdrop
import kotlin.math.roundToInt

/** The outgoing content stays composed for drawing but releases focus and accessibility actions. */
internal fun Modifier.routeOwnership(active: Boolean): Modifier =
    if (active) this else focusProperties { canFocus = false }.clearAndSetSemantics { }

@Composable
fun PredictiveBackContainer(
    visible: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val motion = rememberPredictiveBackMotion(visible, onBack, backEnabled)
    val exitDirection = if (motion.committed && motion.progress.value > 0f) {
        motion.gestureDirection
    } else {
        motion.navigationDirection
    }
    val origin = TransformOrigin(if (motion.navigationDirection > 0f) 0f else 1f, 0.5f)
    val exitDuration = if (motion.committed) AeMotion.PredictiveExitMillis else AeMotion.FadeMillis
    val exitTransformSpec = tween<androidx.compose.ui.unit.IntOffset>(exitDuration, easing = FastOutSlowInEasing)
    val exitScaleSpec = tween<Float>(exitDuration, easing = FastOutSlowInEasing)
    AnimatedVisibility(
        visibleState = motion.visibility,
        modifier = modifier,
        enter = slideInHorizontally(
            initialOffsetX = { (it * 0.1f * motion.navigationDirection).roundToInt() },
            animationSpec = AeMotion.pageEnterSpec(),
        ) + scaleIn(initialScale = 0.985f, transformOrigin = origin, animationSpec = AeMotion.pageEnterSpec()) +
            fadeIn(animationSpec = tween(AeMotion.FadeMillis, easing = FastOutSlowInEasing)),
        exit = slideOutHorizontally(
            targetOffsetX = { (it * 0.1f * exitDirection).roundToInt() },
            animationSpec = exitTransformSpec,
        ) + scaleOut(targetScale = 0.985f, transformOrigin = origin, animationSpec = exitScaleSpec) +
            fadeOut(animationSpec = tween(exitDuration, easing = FastOutSlowInEasing)),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .routeOwnership(visible)
                .graphicsLayer {
                    val progress = motion.progress.value.coerceIn(0f, 1f)
                    translationX = size.width * 0.08f * progress * motion.gestureDirection
                    scaleX = 1f - 0.04f * progress
                    scaleY = scaleX
                    alpha = 1f - 0.15f * progress
                    transformOrigin = TransformOrigin(if (motion.gestureDirection > 0f) 0f else 1f, 0.5f)
                }
                .artworkBackdrop(LocalAeCanvasPalette.current),
            color = Color.Transparent,
        ) {
            CompositionLocalProvider(LocalBackBlocked provides (LocalBackBlocked.current || !visible)) { content() }
        }
    }
}
