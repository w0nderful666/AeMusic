package com.aemusic.design.component

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.aemusic.design.theme.AeMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal const val PREDICTIVE_BACK_TOUCH_EPSILON = 0.02f

internal val LocalBackBlocked = compositionLocalOf { false }

internal fun shouldHandleBack(
    visible: Boolean,
    backEnabled: Boolean,
    backBlocked: Boolean,
): Boolean = visible && backEnabled && !backBlocked

internal fun isPredictiveBackBlockingTouches(
    currentState: Boolean,
    targetState: Boolean,
    isIdle: Boolean,
    latestVisible: Boolean,
    backCommitted: Boolean,
    backProgress: Float,
): Boolean = currentState != latestVisible ||
    targetState != latestVisible ||
    !isIdle ||
    (latestVisible && (backCommitted || backProgress > PREDICTIVE_BACK_TOUCH_EPSILON))

internal data class PredictiveBackMotion(
    val visibility: MutableTransitionState<Boolean>,
    val progress: State<Float>,
    val navigationDirection: Float,
    val gestureDirection: Float,
    val committed: Boolean,
)

/** Shares the gesture lifecycle while each surface owns its visual transition. */
@Composable
internal fun rememberPredictiveBackMotion(
    visible: Boolean,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
): PredictiveBackMotion {
    val backBlocked = LocalBackBlocked.current
    val effectiveBackEnabled = shouldHandleBack(visible, backEnabled, backBlocked)
    val visibility = remember { MutableTransitionState(visible) }
    val backProgress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val latestVisible by rememberUpdatedState(visible)
    val latestBackEnabled by rememberUpdatedState(effectiveBackEnabled)
    val navigationDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    var gestureDirection by remember { mutableFloatStateOf(navigationDirection) }
    var backCommitted by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    SideEffect {
        if (!visible && visibility.targetState) {
            visibility.targetState = false
        }
    }
    GuardTouchesWhile {
        isPredictiveBackBlockingTouches(
            currentState = visibility.currentState,
            targetState = visibility.targetState,
            isIdle = visibility.isIdle,
            latestVisible = latestVisible,
            backCommitted = backCommitted,
            backProgress = backProgress.value,
        )
    }

    LaunchedEffect(visible, effectiveBackEnabled) {
        settleJob?.cancel()
        if (visible) {
            // Reopen a hidden surface cleanly; reverse an interrupted exit
            // from its current transform instead of jumping to full scale.
            if (visibility.isIdle && !visibility.currentState) {
                backProgress.snapTo(0f)
                gestureDirection = navigationDirection
            }
            backCommitted = false
            visibility.targetState = true
            if (backProgress.value != 0f) {
                settleJob = scope.launch {
                    val rollbackMs = (AeMotion.FastMillis * backProgress.value.coerceIn(0.2f, 1f)).roundToInt()
                    backProgress.animateTo(0f, tween(rollbackMs, easing = FastOutSlowInEasing))
                    backProgress.snapTo(0f)
                }
            }
        } else {
            visibility.targetState = false
        }
    }
    LaunchedEffect(visible, visibility.isIdle, visibility.currentState) {
        if (!visible && visibility.isIdle && !visibility.currentState) {
            // Preserve the committed transform until the surface is absent.
            backProgress.snapTo(0f)
            backCommitted = false
            gestureDirection = navigationDirection
        }
    }

    PredictiveBackHandler(enabled = effectiveBackEnabled) { events ->
        settleJob?.cancel()
        backCommitted = false
        try {
            events.collect { backEvent ->
                if (!latestVisible || !latestBackEnabled) return@collect
                gestureDirection = when (backEvent.swipeEdge) {
                    BackEventCompat.EDGE_RIGHT -> -1f
                    BackEventCompat.EDGE_LEFT -> 1f
                    else -> navigationDirection
                }
                backProgress.snapTo(backEvent.progress.coerceIn(0f, 1f))
            }
            if (latestVisible && latestBackEnabled) {
                backCommitted = true
                onBack()
            }
        } catch (_: CancellationException) {
            if (!backCommitted && latestVisible) {
                settleJob = scope.launch {
                    val rollbackMs = (AeMotion.FastMillis * backProgress.value.coerceIn(0.2f, 1f)).roundToInt()
                    backProgress.animateTo(0f, tween(rollbackMs, easing = FastOutSlowInEasing))
                    backProgress.snapTo(0f)
                }
            }
        }
    }

    return PredictiveBackMotion(
        visibility = visibility,
        progress = backProgress.asState(),
        navigationDirection = navigationDirection,
        gestureDirection = gestureDirection,
        committed = backCommitted,
    )
}
