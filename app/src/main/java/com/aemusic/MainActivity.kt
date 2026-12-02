package com.aemusic

import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.aemusic.app.AeMusicApp
import com.aemusic.app.AeMusicApplication
import com.aemusic.design.component.LocalTransitionTouchSources
import com.aemusic.design.component.TransitionTouchSources
import com.aemusic.design.component.TransitionTouchStream

class MainActivity : ComponentActivity() {
    private val touchSources = TransitionTouchSources()
    private val touchStream = TransitionTouchStream()

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        touchStream.dispatch(event, touchSources.isMoving()) { super.dispatchTouchEvent(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }
        val container = (application as AeMusicApplication).container
        container.playbackConnection.ensureConnected()
        lifecycleScope.launch {
            container.nightPlaybackController.closeRequests.collect {
                runCatching { finishAndRemoveTask() }.onFailure { finish() }
            }
        }
        setContent {
            CompositionLocalProvider(LocalTransitionTouchSources provides touchSources) { AeMusicApp(container) }
        }
    }
}
