package com.fgradio.app

import android.content.Context
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Owns the ExoPlayer + MediaSession. Runs as a foreground media service (notification with
 * play/pause), so audio keeps playing with the screen off. It also reconnects live streams
 * by itself whenever the server drops the connection (the bug that stopped the HTML version).
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    companion object {
        @Volatile var audioSessionId: Int = 0
        @Volatile var equalizer: Equalizer? = null
    }

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())
    private var errorRetries = 0
    private var bufferingSince = 0L

    private val watchdog = object : Runnable {
        override fun run() {
            // Stuck "buffering" for 20 s on a live stream -> reconnect.
            if (player.playWhenReady && bufferingSince > 0 &&
                SystemClock.elapsedRealtime() - bufferingSince > 20_000
            ) {
                bufferingSince = SystemClock.elapsedRealtime()
                player.prepare()
            }
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("FGRadio/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)

        val policy = object : DefaultLoadErrorHandlingPolicy() {
            // Keep retrying network errors forever instead of giving up after 3 tries.
            override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE
        }

        // Same audio as before; a pass-through processor lets the captions read what is playing.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(TapProcessor()))
                    .build()
        }

        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http).setLoadErrorHandlingPolicy(policy))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        audioSessionId = player.audioSessionId
        setupEq(audioSessionId)

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(id: Int) {
                audioSessionId = id
                setupEq(id)
            }

            override fun onPlaybackStateChanged(state: Int) {
                bufferingSince = if (state == Player.STATE_BUFFERING) SystemClock.elapsedRealtime() else 0L
                if (state == Player.STATE_READY) errorRetries = 0
                // A live stream that "ends" means the server closed it: reconnect.
                if (state == Player.STATE_ENDED && player.duration == C.TIME_UNSET && player.mediaItemCount > 0) {
                    player.seekToDefaultPosition()
                    player.prepare()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player.playWhenReady && errorRetries < 12) {
                    errorRetries++
                    val delay = minOf(2_000L * errorRetries, 10_000L)
                    handler.postDelayed({
                        if (player.playWhenReady) {
                            player.seekToDefaultPosition()
                            player.prepare()
                        }
                    }, delay)
                }
            }
        })

        session = MediaSession.Builder(this, player).build()
        handler.postDelayed(watchdog, 5_000)
    }

    /** Equalizer attached to the player audio session (works with the screen off). Settings come from prefs. */
    private fun setupEq(id: Int) {
        try { equalizer?.release() } catch (e: Exception) { }
        equalizer = null
        if (id == 0) return
        try {
            val e = Equalizer(0, id)
            val prefs = getSharedPreferences("fg", Context.MODE_PRIVATE)
            val lv = prefs.getString("eqLv", "") ?: ""
            val parts = lv.split(",").filter { it.isNotEmpty() }
            val r = e.bandLevelRange
            if (parts.size == e.numberOfBands.toInt()) {
                for (b in parts.indices) {
                    val v = (parts[b].toIntOrNull() ?: 0).coerceIn(r[0].toInt(), r[1].toInt())
                    e.setBandLevel(b.toShort(), v.toShort())
                }
            }
            e.enabled = prefs.getBoolean("eqOn", true)
            equalizer = e
        } catch (e: Exception) {
            equalizer = null
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // Swiping the app away keeps the radio playing; if it is paused, shut the service down.
    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!player.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { equalizer?.release() } catch (e: Exception) { }
        equalizer = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
