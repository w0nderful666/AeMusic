package com.aemusic.playback

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.aemusic.app.AeMusicApplication
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class AePlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val container get() = (application as AeMusicApplication).container

    override fun onCreate() {
        super.onCreate()
        val cachedDataSource = container.playbackCacheManager.dataSourceFactory()
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(container.loudnessNormalizer))
                .build()
        }
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(cachedDataSource))
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            setHandleAudioBecomingNoisy(true)
        }
        mediaSession = MediaSession.Builder(this, player).build()
        container.nightPlaybackController.attachPlayer(
            player,
            onSleepAction = { container.playbackConnection.prepareForSleepAction() },
            onClosePlayback = {
                container.playbackCacheManager.cancelCaching()
                container.playbackConnection.disconnectForSleep()
                releaseSession()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            },
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    private fun releaseSession() {
        val session = mediaSession ?: return
        mediaSession = null
        (session.player as? ExoPlayer)?.let(container.nightPlaybackController::detachPlayer)
        session.player.release()
        session.release()
    }

    override fun onDestroy() {
        releaseSession()
        super.onDestroy()
    }

}
