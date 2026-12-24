package com.fgradio.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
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

        // --- HD Enhance (optional). Nothing is created unless HD is ON, so OFF = zero overhead. ---
        @Volatile var loudness: LoudnessEnhancer? = null
        @Volatile var bass: BassBoost? = null
        @Volatile var virt: Virtualizer? = null
        @Volatile var dynamics: DynamicsProcessing? = null

        fun releaseHd() {
            try { loudness?.release() } catch (e: Exception) {}
            try { bass?.release() } catch (e: Exception) {}
            try { virt?.release() } catch (e: Exception) {}
            try { dynamics?.release() } catch (e: Exception) {}
            loudness = null; bass = null; virt = null; dynamics = null
        }

        /** Build (on) or tear down (off) the HD effect chain on the given audio session. Safe to call anytime.
         *  Synchronized so a UI toggle and a service callback can't race; call it off the main thread. */
        @Synchronized
        fun applyHd(id: Int, on: Boolean) {
            releaseHd()
            if (!on || id == 0) return
            // These run in the device audio DSP, so they add negligible CPU/battery when enabled.
            try { LoudnessEnhancer(id).apply { setTargetGain(500); enabled = true }.also { loudness = it } } catch (e: Exception) {}
            try { BassBoost(0, id).apply { if (strengthSupported) setStrength(450); enabled = true }.also { bass = it } } catch (e: Exception) {}
            try { Virtualizer(0, id).apply { if (strengthSupported) setStrength(500); enabled = true }.also { virt = it } } catch (e: Exception) {}
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    val ch = 2
                    val cfg = DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, ch,
                        false, 0,   // no pre-EQ
                        false, 0,   // no multiband compressor (keep it light)
                        true, 2,    // post-EQ: 2 bands (low pass-through + high-shelf for "air")
                        true        // limiter (clean loudness, no clipping)
                    ).build()
                    val dp = DynamicsProcessing(0, id, cfg)
                    for (c in 0 until ch) {
                        val lo = dp.getPostEqBandByChannelIndex(c, 0); lo.setEnabled(true); lo.setCutoffFrequency(6000f); lo.setGain(0f)
                        dp.setPostEqBandByChannelIndex(c, 0, lo)
                        val hi = dp.getPostEqBandByChannelIndex(c, 1); hi.setEnabled(true); hi.setCutoffFrequency(6000f); hi.setGain(4.5f)
                        dp.setPostEqBandByChannelIndex(c, 1, hi)
                        val lim = dp.getLimiterByChannelIndex(c); lim.setEnabled(true); lim.setThreshold(-1f); lim.setRatio(8f); lim.setPostGain(0f)
                        dp.setLimiterByChannelIndex(c, lim)
                    }
                    dp.enabled = true
                    dynamics = dp
                } catch (e: Exception) { dynamics = null }
            }
        }
        /** True while a station is starting or re-buffering: logo downloads wait so the stream gets the bandwidth. */
        @Volatile var loadingAudio = false
        /** A newly chosen station that gives no audio within this time (while online) is skipped. */
        const val DEAD_MS = 6_000L
    }

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())
    private var errorRetries = 0
    private var bufferingSince = 0L
    /** True while the user wants sound (last explicit play/pause was "play"); survives station changes and errors. */
    private var wantPlay = false
    // Cheap snapshot of the player, kept up to date from its callbacks, so the 2 s watchdog never has to call
    // player.currentMediaItem / getPlaybackState — those walk the (huge) media timeline and were freezing the UI thread.
    private var curItem: MediaItem? = null
    private var curState: Int = Player.STATE_IDLE
    private var curPwr = false
    private var lastIgnoredPause = 0L
    /** When the current station was chosen and whether it has played yet (a dead stream never reaches READY). */
    private var itemStartedAt = 0L
    private var itemPlayed = false
    /** Reconnects that didn't bring sound back; at 2 the player is rebuilt. */
    private var stallStrikes = 0
    private var lastRebuild = 0L
    private val retryRun = Runnable {
        if (wantPlay && player.mediaItemCount > 0) {
            AppLog.i("service", "retry prepare")
            player.seekToDefaultPosition()
            player.prepare()
            player.playWhenReady = true
        }
    }

    private fun online(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    } catch (e: Exception) { true }

    /** Checks a newly chosen station 6 s after it was chosen: no audio yet (and the internet works) = dead -> next station. */
    private val deadCheck = object : Runnable {
        override fun run() {
            if (!wantPlay || itemPlayed || player.mediaItemCount <= 1 || player.playbackState == Player.STATE_READY) return
            if (!online()) {
                // no signal: not the station's fault. Look again every 2 s; once online it gets a fresh 6 s.
                itemStartedAt = SystemClock.elapsedRealtime(); handler.postDelayed(this, 2_000); return
            }
            val waited = SystemClock.elapsedRealtime() - itemStartedAt
            if (waited < DEAD_MS) { handler.postDelayed(this, DEAD_MS - waited); return }
            AppLog.w("service", "no audio from '${player.currentMediaItem?.mediaMetadata?.title}' after ${waited / 1000} s (${player.currentMediaItem?.localConfiguration?.uri}) -> next")
            player.currentMediaItem?.mediaId?.let { id ->
                val p = getSharedPreferences("fg", Context.MODE_PRIVATE)
                p.edit().putInt("dead_$id", p.getInt("dead_$id", 0) + 1).apply()
            }
            player.seekToNextMediaItem(); player.prepare(); player.playWhenReady = true
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            try {
                // Nothing to watch while the user isn't asking for sound (stopped/paused): skip all work.
                // This alone stops the background freezes, since the tick did heavy player reads every 2 s.
                if (!wantPlay) return
                // Use the cached snapshot (updated from player callbacks) — never the timeline-walking getters.
                val now = SystemClock.elapsedRealtime()
                val item = curItem
                val scheme = item?.localConfiguration?.uri?.scheme
                val isHttp = scheme?.startsWith("http") == true
                val local = scheme != null && !isHttp
                val title = item?.mediaMetadata?.title

                if (curPwr && bufferingSince > 0) {
                    val stuck = now - bufferingSince
                    if (local && stuck > 4_000) {
                        // a song on the phone opens in well under a second: 4 s "loading" means the player itself is hung
                        rebuildPlayer("song '$title' loading for ${stuck / 1000} s")
                    } else if (!local && stuck > 20_000) {
                        // stuck "buffering" for 20 s on a live stream -> reconnect; if that didn't help either, the player is hung
                        stallStrikes++
                        if (stallStrikes >= 2) rebuildPlayer("station '$title' loading for ${stuck / 1000} s after a reconnect")
                        else { AppLog.w("service", "loading for ${stuck / 1000} s -> reconnect"); bufferingSince = now; player.prepare() }
                    }
                }
                // Safety net: the user wants playback but the player is parked in IDLE/ENDED with nothing scheduled -> restart it.
                // (only for radio: a playlist that reached its end has simply finished)
                if (isHttp && item != null &&
                    (curState == Player.STATE_IDLE || curState == Player.STATE_ENDED) &&
                    !handler.hasCallbacks(retryRun)
                ) {
                    AppLog.w("service", "watchdog: stopped while play wanted -> restarting")
                    player.seekToDefaultPosition()
                    player.prepare()
                    player.playWhenReady = true
                }
            } catch (e: Exception) {
                AppLog.w("service", "watchdog tick skipped: ${e.message}")
            } finally {
                handler.postDelayed(this, 2_000)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this, "PlaybackService")
        FreezeWatch.start()

        player = newPlayer()
        player.addListener(listener)
        audioSessionId = player.audioSessionId
        setupEq(audioSessionId)
        refreshHd(audioSessionId)

        session = MediaSession.Builder(this, player).setSessionActivity(openAppIntent()).setCallback(object : MediaSession.Callback {
            override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
                // Only the app's own screen carries the "fg_ui" hint. Bluetooth / car buttons can arrive under our own
                // package name (the system passes them through our media session), so the package name can't be trusted.
                val outside = !controller.connectionHints.getBoolean("fg_ui", false)
                if (playerCommand == Player.COMMAND_PLAY_PAUSE || playerCommand == Player.COMMAND_STOP || playerCommand == Player.COMMAND_SEEK_TO_NEXT || playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    AppLog.i("service", "command $playerCommand from ${if (outside) "outside (${controller.packageName})" else "app screen"} state=${player.playbackState} playWhenReady=${player.playWhenReady}")
                // Car stereos / Bluetooth send play-pause on their own while a station is loading (no sound for a few seconds,
                // e.g. after "next" or when the signal drops); that turned into a pause that never resumed. Ignore it while
                // loading; a second press within 5 s still pauses, so a real pause from the car keeps working.
                if (outside && (playerCommand == Player.COMMAND_PLAY_PAUSE || playerCommand == Player.COMMAND_STOP) && wantPlay && player.playWhenReady &&
                    player.playbackState != Player.STATE_READY
                ) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastIgnoredPause > 5_000) {
                        lastIgnoredPause = now
                        AppLog.w("service", "ignored play/pause from ${controller.packageName} while loading (state=${player.playbackState})")
                        return androidx.media3.session.SessionResult.RESULT_INFO_SKIPPED
                    }
                }
                // STOP is the one command that really means stop: drop the "play wanted" intent and cancel any
                // pending reconnect, so the watchdog / retry / dead-stream logic doesn't start it up again.
                // Everything else (errors, dead streams, buffering) still keeps trying, which the user likes.
                if (playerCommand == Player.COMMAND_STOP) {
                    wantPlay = false
                    handler.removeCallbacks(retryRun)
                    handler.removeCallbacks(deadCheck)
                }
                return super.onPlayerCommandRequest(session, controller, playerCommand)
            }
        }).build()
        handler.postDelayed(watchdog, 5_000)
    }

    private fun newPlayer(): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("FGRadio/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)

        val policy = object : DefaultLoadErrorHandlingPolicy() {
            // Keep retrying network errors forever instead of giving up after 3 tries.
            override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE
            // a file on the phone that can't be read won't get better by retrying: report it (the player then skips it)
            override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val scheme = info.loadEventInfo.uri.scheme
                if (scheme == "content" || scheme == "file") return C.TIME_UNSET
                return super.getRetryDelayMsFor(info)
            }
        }

        val load = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            // Live radio arrives at real-time speed, so the amount waited for before playing is the cushion that stays
            // for the rest of the session. Start fast (1.5 s); after a dropout wait for 6 s, so a weak signal (car) doesn't
            // cut the sound every few seconds.
            .setBufferDurationsMs(15_000, 50_000, 1_500, 6_000)
            .build()
        return ExoPlayer.Builder(this)
            .setLoadControl(load)
            // DefaultDataSource: http(s) streams through [http], and also the phone's own files (content://, file://) for the playlist.
            // (Only the http source was here, so a song from the phone could never be opened and sat "loading" forever.)
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, http)).setLoadErrorHandlingPolicy(policy))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setReleaseTimeoutMs(800)
            .build()

    }

    private val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(id: Int) {
                audioSessionId = id
                setupEq(id)
                refreshHd(id)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Only a deliberate user action changes the intent; focus loss / noisy etc. do not.
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) wantPlay = playWhenReady
                // car / headphones disconnected: that is a real stop, don't let the watchdog start it again on the phone speaker later
                else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) wantPlay = false
                else if (playWhenReady) wantPlay = true
                curPwr = playWhenReady
                AppLog.i("service", "playWhenReady=$playWhenReady reason=$reason wantPlay=$wantPlay")
            }

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                curItem = item   // cache for the watchdog (avoids the costly getCurrentMediaItem)
                // Changing station (next/prev/auto): reset retries and make sure the new one actually starts.
                errorRetries = 0
                handler.removeCallbacks(retryRun)
                itemStartedAt = SystemClock.elapsedRealtime(); itemPlayed = false
                handler.removeCallbacks(deadCheck); handler.postDelayed(deadCheck, DEAD_MS)
                if (item != null && wantPlay) {
                    if (!player.playWhenReady) player.playWhenReady = true
                    if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                        AppLog.i("service", "transition reason=$reason while idle -> prepare")
                        player.prepare()
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                curState = state   // cache for the watchdog (avoids getPlaybackState on the timeline)
                AppLog.i("service", "state=$state")
                bufferingSince = if (state == Player.STATE_BUFFERING) SystemClock.elapsedRealtime() else 0L
                loadingAudio = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    errorRetries = 0; stallStrikes = 0
                    if (!itemPlayed) {
                        itemPlayed = true
                        if (itemStartedAt > 0) AppLog.i("service", "started in ${SystemClock.elapsedRealtime() - itemStartedAt} ms")
                        player.currentMediaItem?.mediaId?.let { getSharedPreferences("fg", Context.MODE_PRIVATE).edit().remove("dead_$it").apply() }
                    }
                }
                // A live stream that "ends" means the server closed it: reconnect.
                if (state == Player.STATE_ENDED && player.duration == C.TIME_UNSET && player.mediaItemCount > 0) {
                    player.seekToDefaultPosition()
                    player.prepare()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                AppLog.e("service", "player error ${error.errorCodeName} retry=$errorRetries: ${error.message}")
                // a song file that can't be played: go on to the next song (no endless retries)
                if (player.currentMediaItem?.localConfiguration?.uri?.scheme?.startsWith("http") == false) {
                    AppLog.w("service", "can't play '${player.currentMediaItem?.mediaMetadata?.title}' -> next song")
                    if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.playWhenReady = true }
                    return
                }
                if (wantPlay) {
                    errorRetries++
                    val delay = minOf(2_000L * errorRetries, 10_000L)   // keeps retrying (every 10 s at most) instead of giving up
                    handler.removeCallbacks(retryRun)
                    handler.postDelayed(retryRun, delay)
                }
            }
        }

    /**
     * The player stopped responding: it stays "loading" and new stations or songs never start (only killing the app helped).
     * Throw it away and continue the same queue on a fresh one; the screen, the car and the notification follow,
     * because the media session just switches to the new player.
     */
    private fun rebuildPlayer(why: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRebuild < 10_000) return
        lastRebuild = now
        val old = player
        val items = (0 until old.mediaItemCount).map { old.getMediaItemAt(it) }
        if (items.isEmpty()) return
        val index = old.currentMediaItemIndex.coerceIn(0, items.size - 1)
        val local = items[index].localConfiguration?.uri?.scheme?.startsWith("http") == false
        val pos = if (local) old.currentPosition else C.TIME_UNSET
        val shuffle = old.shuffleModeEnabled; val repeat = old.repeatMode; val volume = old.volume
        AppLog.w("service", "player hung ($why) -> new player, continuing item ${index + 1}/${items.size}")
        AppLog.w("service", "player threads at that moment:\n" + FreezeWatch.playerThreads())
        old.removeListener(listener)
        val t0 = SystemClock.elapsedRealtime()
        try { old.release() } catch (e: Exception) { AppLog.w("service", "old player release: ${e.message}") }
        AppLog.i("service", "old player released in ${SystemClock.elapsedRealtime() - t0} ms")
        val p = newPlayer()
        player = p
        p.addListener(listener)
        p.shuffleModeEnabled = shuffle; p.repeatMode = repeat; p.volume = volume
        p.setMediaItems(items, index, pos)
        curItem = items[index]; curState = Player.STATE_IDLE; curPwr = true
        bufferingSince = 0L; stallStrikes = 0; itemStartedAt = now; itemPlayed = false
        session?.player = p
        audioSessionId = p.audioSessionId
        setupEq(audioSessionId)
        refreshHd(audioSessionId)
        wantPlay = true
        p.prepare()
        p.playWhenReady = true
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

    /** Apply the saved HD setting to this audio session (creates the chain only if HD is on).
     *  Runs off the main thread so building the effects never janks playback setup. */
    private fun refreshHd(id: Int) {
        val on = getSharedPreferences("fg", Context.MODE_PRIVATE).getBoolean("hdOn", false)
        Thread { applyHd(id, on) }.start()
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
        releaseHd()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // Tapping the player in the notification area (or on the lock screen) brings the app back to the front.
    private fun openAppIntent(): PendingIntent {
        val open = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
