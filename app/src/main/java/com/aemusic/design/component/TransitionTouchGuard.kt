package com.aemusic.design.component

import android.view.MotionEvent
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/** Read animation state at input dispatch, including between two composition frames. */
internal class TransitionTouchSources {
    private val sources = mutableSetOf<() -> Boolean>()
    fun add(source: () -> Boolean) { sources.add(source) }
    fun remove(source: () -> Boolean) { sources.remove(source) }
    fun isMoving(): Boolean = sources.any { it() }
}

internal val LocalTransitionTouchSources = staticCompositionLocalOf<TransitionTouchSources?> { null }

@Composable
internal fun GuardTouchesWhile(moving: () -> Boolean) {
    val sources = LocalTransitionTouchSources.current ?: return
    val latest = rememberUpdatedState(moving)
    DisposableEffect(sources) {
        val source = { latest.value() }
        sources.add(source)
        onDispose { sources.remove(source) }
    }
}

internal enum class TouchDispatch { Deliver, Drop, CancelTarget }

/** Android hit-tests on DOWN. One window owns a whole stream, including secondary pointers. */
internal class TransitionTouchStream {
    private var delivering = false

    fun next(down: Boolean, end: Boolean, moving: Boolean): TouchDispatch {
        if (down) {
            delivering = !moving
            return if (delivering) TouchDispatch.Deliver else TouchDispatch.Drop
        }
        if (!delivering) return TouchDispatch.Drop
        if (moving) {
            delivering = false
            return TouchDispatch.CancelTarget
        }
        if (end) delivering = false
        return TouchDispatch.Deliver
    }

    fun dispatch(event: MotionEvent, moving: Boolean, deliver: (MotionEvent) -> Boolean): Boolean {
        val action = event.actionMasked
        val result = next(action == MotionEvent.ACTION_DOWN, action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL, moving)
        return when (result) {
            TouchDispatch.Deliver -> deliver(event)
            TouchDispatch.Drop -> true
            TouchDispatch.CancelTarget -> {
                val cancel = MotionEvent.obtain(event)
                try {
                    cancel.action = MotionEvent.ACTION_CANCEL
                    deliver(cancel)
                } finally {
                    cancel.recycle()
                }
                true
            }
        }
    }
}

/** Material sheets have a separate Window; their scrim and content share this touch stream. */
@Composable
internal fun GuardSheetWindowTouches(moving: () -> Boolean) {
    val view = LocalView.current
    val latest = rememberUpdatedState(moving)
    DisposableEffect(view) {
        val owner = view as? DialogWindowProvider ?: generateSequence(view.parent) { it.parent }
            .filterIsInstance<DialogWindowProvider>().firstOrNull()
        val window = owner?.window
        val previous = window?.callback
        val guard = previous?.let { callback ->
            val stream = TransitionTouchStream()
            object : Window.Callback by callback {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean =
                    stream.dispatch(event, latest.value(), callback::dispatchTouchEvent)
            }
        }
        if (window != null && guard != null) window.callback = guard
        onDispose {
            if (window != null && guard != null && window.callback === guard) window.callback = previous
        }
    }
}
