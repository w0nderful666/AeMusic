package com.aemusic.feature.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.aemusic.feature.settings.localized

internal fun Context.playerActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.playerActivity()
    else -> null
}

@Composable
internal fun PlayerWindowMode(landscapeRequested: Boolean, hideBars: Boolean) {
    val context = LocalContext.current
    val activity = context.playerActivity()
    val view = LocalView.current
    val originalOrientation = rememberSaveable { activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    DisposableEffect(activity, landscapeRequested) {
        runCatching {
            if (landscapeRequested) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else activity?.requestedOrientation = originalOrientation
        }
        onDispose {
            if (activity?.isChangingConfigurations != true) {
                runCatching { activity?.requestedOrientation = originalOrientation }
            }
        }
    }
    DisposableEffect(activity, view, hideBars) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val visible = runCatching {
            ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.systemBars()) != false
        }.getOrDefault(true)
        val originalBehavior = runCatching { controller?.systemBarsBehavior }.getOrNull()
        if (hideBars) {
            runCatching {
                controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller?.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            runCatching {
                if (visible) controller?.show(WindowInsetsCompat.Type.systemBars())
                if (originalBehavior != null) controller?.systemBarsBehavior = originalBehavior
            }
        }
    }
}

internal data class PlayerQuickControlsState(
    val volume: Float,
    val maximumVolume: Int,
    val volumeEnabled: Boolean,
    val volumeError: Boolean,
    val brightness: Float,
    val brightnessEnabled: Boolean,
    val onVolume: (Float) -> Unit,
    val onBrightness: (Float) -> Unit,
)

/** Owned by the player, so hiding the sliders never resets the brightness override. */
@Composable
internal fun rememberPlayerQuickControls(): PlayerQuickControlsState {
    val context = LocalContext.current
    val activity = context.playerActivity()
    val audio = remember(context) { runCatching { context.getSystemService(AudioManager::class.java) }.getOrNull() }
    val maximumVolume = runCatching { audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) }.getOrNull() ?: 1
    var volume by remember { mutableFloatStateOf((runCatching { audio?.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: 0).toFloat()) }
    val initialBrightness = rememberSaveable { activity?.window?.attributes?.screenBrightness ?: -1f }
    var brightness by rememberSaveable {
        mutableFloatStateOf(
            if (initialBrightness >= 0f) initialBrightness else runCatching {
                (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0.05f, 1f)
            }.getOrDefault(0.5f),
        )
    }
    var brightnessChanged by rememberSaveable { mutableStateOf(false) }
    var volumeError by remember { mutableStateOf(false) }
    DisposableEffect(activity) {
        if (brightnessChanged) runCatching {
            activity?.window?.let { window ->
                window.attributes = window.attributes.apply { screenBrightness = brightness }
            }
        }
        onDispose {
            runCatching {
                activity?.window?.let { window ->
                    window.attributes = window.attributes.apply { screenBrightness = initialBrightness }
                }
            }
        }
    }
    val currentVolume = runCatching { audio?.getStreamVolume(AudioManager.STREAM_MUSIC)?.toFloat() }.getOrNull() ?: volume
    return PlayerQuickControlsState(
        currentVolume, maximumVolume, audio != null && runCatching { !audio.isVolumeFixed }.getOrDefault(true), volumeError, brightness, activity != null,
        onVolume = { value ->
            volumeError = runCatching {
                audio?.setStreamVolume(AudioManager.STREAM_MUSIC, value.toInt(), 0)
                volume = (audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).toFloat()
            }.isFailure
        },
        onBrightness = { value ->
            brightness = value
            brightnessChanged = true
            runCatching {
                activity?.window?.let { window -> window.attributes = window.attributes.apply { screenBrightness = value } }
            }
        },
    )
}

@Composable
internal fun PlayerQuickControls(state: PlayerQuickControlsState, onInteraction: () -> Unit) {
    val volumeLabel = localized("System media volume", "系统媒体音量")
    val brightnessLabel = localized("Player brightness", "播放器亮度")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f)) {
                Text(localized("Media volume ${(state.volume / state.maximumVolume * 100).toInt()}%", "媒体音量 ${(state.volume / state.maximumVolume * 100).toInt()}%"),
                    style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = state.volume.coerceIn(0f, state.maximumVolume.toFloat()), valueRange = 0f..state.maximumVolume.toFloat(),
                    enabled = state.volumeEnabled, modifier = Modifier.semantics { contentDescription = volumeLabel },
                    onValueChange = { onInteraction(); state.onVolume(it) },
                )
            }
            Column(Modifier.weight(1f)) {
                Text(localized("Screen brightness ${(state.brightness * 100).toInt()}%", "屏幕亮度 ${(state.brightness * 100).toInt()}%"),
                    style = MaterialTheme.typography.labelMedium)
                Slider(state.brightness, valueRange = 0.05f..1f, enabled = state.brightnessEnabled,
                    modifier = Modifier.semantics { contentDescription = brightnessLabel },
                    onValueChange = { onInteraction(); state.onBrightness(it) })
            }
        }
        Text(
            if (state.volumeError) localized("Media volume is controlled by the device.", "当前媒体音量由系统控制。")
            else localized("System media volume; night attenuation also applies. Brightness applies to this player.", "系统媒体音量同时受夜间衰减影响；亮度仅作用于当前播放器。"),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}
