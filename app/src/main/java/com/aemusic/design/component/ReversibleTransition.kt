package com.aemusic.design.component

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.MotionDurationScale
import com.aemusic.design.theme.AeMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal class ReversibleTransition<S>(
    internal val state: SeekableTransitionState<S>,
    val transition: Transition<S>,
    internal val requested: State<S>,
) {
    internal var rollback: Job? = null
    internal var committing by mutableStateOf(false)
}

internal fun <S> isReversibleTransitionBlockingTouches(
    committing: Boolean,
    currentState: S,
    targetState: S,
    requestedState: S,
    transitionRunning: Boolean,
): Boolean = committing || currentState != requestedState || currentState != targetState || transitionRunning

@Composable
internal fun <S> rememberReversibleTransition(targetState: S, label: String): ReversibleTransition<S> {
    val state = remember { SeekableTransitionState(targetState) }
    val transition = rememberTransition(state, label = label)
    val requested = rememberUpdatedState(targetState)
    val scene = remember(state, transition) { ReversibleTransition(state, transition, requested) }
    GuardTouchesWhile {
        isReversibleTransitionBlockingTouches(
            committing = scene.committing,
            currentState = state.currentState,
            targetState = state.targetState,
            requestedState = requested.value,
            transitionRunning = transition.isRunning,
        )
    }
    LaunchedEffect(targetState) {
        scene.committing = false
        scene.rollback?.cancel()
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) state.snapTo(targetState)
        else state.animateTo(targetState)
    }
    return scene
}

/** Register immediately before this surface's content so inner sheets and lyrics get Back first. */
@Composable
internal fun <S> ReversibleBackHandler(
    scene: ReversibleTransition<S>,
    enabled: Boolean,
    destination: S,
    onCommit: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ownsBack = enabled && !LocalBackBlocked.current
    val latestEnabled by rememberUpdatedState(ownsBack)
    val latestDestination by rememberUpdatedState(destination)
    val commit by rememberUpdatedState(onCommit)
    PredictiveBackHandler(enabled = ownsBack) { events ->
        scene.rollback?.cancel()
        val state = scene.state
        val origin = scene.requested.value
        val destinationAtStart = latestDestination
        val initialFraction = if (state.targetState == destinationAtStart) state.fraction else 0f
        // A back press during entry still commits. Only a stable source can start a spatial preview.
        val preview = scope.coroutineContext[MotionDurationScale]?.scaleFactor != 0f &&
            state.currentState == origin && origin != destinationAtStart
        var sought = false
        var committed = false
        try {
            events.collect { event ->
                if (preview && latestEnabled && latestDestination == destinationAtStart) {
                    sought = true
                    state.seekTo(predictiveProgress(event.progress, initialFraction), destinationAtStart)
                }
            }
            if (latestEnabled && scene.requested.value == origin) {
                committed = true
                scene.committing = true
                commit()
            }
        } catch (_: CancellationException) {
            // Android cancels the gesture flow on release back toward the originating edge.
        } finally {
            if (sought && scene.requested.value == origin && state.targetState == destinationAtStart && !committed) {
                scene.rollback = scope.launch {
                    val progress = Animatable(state.fraction)
                    coroutineScope {
                        val scrub = launch(start = CoroutineStart.UNDISPATCHED) {
                            snapshotFlow { progress.value }.collect { state.seekTo(it, destinationAtStart) }
                        }
                        try {
                            progress.animateTo(
                                0f,
                                tween(
                                    (AeMotion.FastMillis * progress.value).roundToInt().coerceAtLeast(40),
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                        } finally {
                            scrub.cancel()
                        }
                    }
                    state.snapTo(origin)
                }
            }
        }
    }
}

internal fun predictiveProgress(value: Float, initial: Float = 0f): Float {
    val progress = value.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
    return initial + (1f - initial) * progress
}
