package com.fgradio.app

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.audiofx.Visualizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.hypot
import kotlin.math.pow

/** Most stations handed to the player at once, and the ids of the whole list last started (kept while the app lives). */
private const val QUEUE_MAX = 150
private var queueIds: List<String> = emptyList()

/** Progress of the background check of new stations (kept outside the screen so a screen rebuild doesn't lose it). */
object VerifyState {
    @Volatile var running = false
    @Volatile var ok = 0
    @Volatile var bad = 0
    /** Set when a check ends: region, genre id, stations still waiting. Shown once by the screen. */
    @Volatile var finished: Triple<String, String?, Int>? = null
}

class MainActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    internal lateinit var th: Theme
    private lateinit var prefs: android.content.SharedPreferences

    // data
    private var tab = 0 // 0 radio, 1 favoritas, 2 mp3, 3 urls
    private var radio = mutableListOf<Station>()
    private var favs = mutableListOf<Station>()
    private var files = mutableListOf<Station>()
    private var urls = mutableListOf<Station>()
    private var cc = "US"
    private var genre: Genre? = null
    private var es = false // UI language: English by default, Spanish optional
    private var loading = false
    private var skin = 0 // id of the active Skin (see Skins.kt)
    private var cassette: Deck? = null
    private var lastRun = 0L
    private lateinit var treeRow: LinearLayout
    private lateinit var treeInfo: TextView
    private lateinit var treeList: ListView
    private val treeAdapter = TreeAdapter()
    private val expanded = HashSet<String>()
    private var dirty = false

    // views
    private lateinit var time: TextView
    private lateinit var song: TextView
    private val vizViews = ArrayList<VisualizerView>()
    private var car: android.app.Dialog? = null
    private var carSong: TextView? = null
    private var carStation: TextView? = null
    private var carPlay: TextView? = null
    private var carClock: TextView? = null
    private lateinit var clock: TextView
    private lateinit var eqPane: LinearLayout
    private val clockFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var presetIdx = -1
    private lateinit var marq: TextView
    private lateinit var stateTv: TextView
    private lateinit var viz: VisualizerView
    private lateinit var seek: SeekBar
    private lateinit var playBtn: TextView
    private lateinit var pauseBtn: TextView
    private var keyLit = 0; private var keyDim = 0
    private lateinit var tabViews: List<TextView>
    private lateinit var searchRow: LinearLayout
    private lateinit var chipsScroll: HorizontalScrollView
    private lateinit var chipsRow: LinearLayout
    private lateinit var genreScroll: HorizontalScrollView
    private lateinit var filterBar: TextView
    private lateinit var genreRow: LinearLayout
    private lateinit var urlForm: LinearLayout
    private lateinit var addRow: LinearLayout
    private lateinit var plHeader: LinearLayout
    private lateinit var plInfo: TextView
    private lateinit var plResume: TextView
    private lateinit var shuffleBtn: TextView
    private lateinit var repeatBtn: TextView
    private var baseStatus = ""
    private lateinit var msg: TextView
    private lateinit var verifyBox: LinearLayout
    private lateinit var verifyText: TextView
    private lateinit var verifyBar: android.widget.ProgressBar
    private lateinit var listView: ListView
    private lateinit var search: EditText
    private lateinit var refreshBtn: TextView
    private lateinit var uname: EditText
    private lateinit var uurl: EditText
    private val adapter = StationAdapter()

    private var visualizer: Visualizer? = null
    private var vizSession = 0

    private val REQ_PICK = 4711
    private val REQ_PHOTO = 4712

    internal fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    internal fun bg(color: Int, radius: Int = 10, stroke: Int = 0, strokeW: Int = 1) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != 0) setStroke(dp(strokeW), stroke)
    }

    internal fun tr(en: String, sp: String) = if (es) sp else en

    private fun shown(): List<Station> = when (tab) { 0 -> radio; 1 -> favs; 2 -> files; else -> urls }

    // ------------------------------------------------------------------ lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("fg", Context.MODE_PRIVATE)
        skin = prefs.getInt("skin", 0)
        AppLog.init(this, "MainActivity"); FreezeWatch.start()
        AppLog.i("ui", "onCreate skin=$skin recreated=${savedInstanceState != null} playing=${PlaybackService.audioSessionId != 0}")
        // The last run died: go back to the default skin so the app always opens, and tell the user.
        val crash = prefs.getString("crash", null)
        if (crash != null) {
            prefs.edit().remove("crash").apply()
            AppLog.w("ui", "previous run crashed ($crash) with skin=$skin -> falling back to default")
            if (skin != 0) { skin = 0; prefs.edit().putInt("skin", 0).apply() }
            crashNote = crash
        }
        th = Skins.byId(skin).theme ?: chosenColors()
        cc = prefs.getString("cc", "US") ?: "US"
        genre = genreById(prefs.getString("genre", "") ?: "")
        es = prefs.getString("lang", "en") == "es"
        favs = load("favs"); files = load("files"); urls = load("urls")
        StationDb.load(this)
        lastRun = prefs.getLong("lastRun", 0L)

        buildUi()
        askPermissions()
        connect()
        showFromDb()
        autoFetch()
        ui.post(ticker)
        crashNote?.let { n -> ui.postDelayed({ showCrashNote(n) }, 400) }
    }

    private var crashNote: String? = null
    private fun showCrashNote(n: String) {
        if (isFinishing || isDestroyed) return
        android.app.AlertDialog.Builder(this).setTitle(tr("The app closed unexpectedly", "La app se cerró inesperadamente"))
            .setMessage(tr("I switched back to the default skin. Error: $n\n\nThe full log is saved; open or share it from 🎨 → Logs.",
                "Volví al skin predeterminado. Error: $n\n\nEl log completo está guardado; ábrelo o compártelo desde 🎨 → Logs."))
            .setPositiveButton(tr("View log", "Ver log")) { _, _ -> logDialog() }
            .setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    private fun logDialog() {
        val txt = AppLog.read().ifEmpty { "(empty)" }
        val tvLog = TextView(this).apply { text = txt; textSize = 10f; typeface = Typeface.MONOSPACE; setPadding(dp(10), dp(8), dp(10), dp(8)); setTextIsSelectable(true) }
        val sv = android.widget.ScrollView(this).apply { addView(tvLog); post { fullScroll(View.FOCUS_DOWN) } }
        android.app.AlertDialog.Builder(this).setTitle("FGRadio log").setView(sv)
            .setPositiveButton(tr("Share", "Compartir")) { _, _ ->
                try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "FGRadio log"); putExtra(Intent.EXTRA_TEXT, txt) }, "FGRadio log")) } catch (e: Exception) { }
            }
            .setNeutralButton(tr("Clear", "Borrar")) { _, _ -> AppLog.clear(); Toast.makeText(this, tr("Log cleared", "Log borrado"), Toast.LENGTH_SHORT).show() }
            .setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    override fun onDestroy() {
        AppLog.i("ui", "onDestroy changingConfig=$isChangingConfigurations finishing=$isFinishing")
        ui.removeCallbacksAndMessages(null)
        releaseViz()
        try { controller?.removeListener(playerListener) } catch (e: Exception) { AppLog.e("ui", "removeListener", e) }
        try { controller?.release() } catch (e: Exception) { AppLog.e("ui", "controller.release", e) }
        controller = null
        connecting?.let { try { MediaController.releaseFuture(it) } catch (e: Exception) { } }
        connecting = null
        super.onDestroy()
    }

    // The on-screen ticker (clock, volume, progress) only matters while the screen shows the app.
    // Running it every 500 ms in the background made getStreamVolume block for seconds on this ROM;
    // stopping it there removes those freezes. Playback keeps going in the service regardless.
    override fun onStart() {
        super.onStart()
        ui.removeCallbacks(ticker); ui.post(ticker)
    }

    override fun onStop() {
        super.onStop()
        ui.removeCallbacks(ticker)
    }

    // Back = send to background; the service keeps playing.
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    private fun askPermissions() {
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO) // only for the spectrum visualizer
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    // ------------------------------------------------------------------ player connection
    private var connecting: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    private fun connect() {
        if (controller != null || connecting != null) return // one controller per activity (it used to leak one per tab change)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        // marks this controller as the app's own screen, so the service can tell our buttons from the car's / Bluetooth's
        val f = MediaController.Builder(this, token).setConnectionHints(android.os.Bundle().apply { putBoolean("fg_ui", true) }).buildAsync()
        connecting = f
        AppLog.i("player", "connecting controller")
        f.addListener({
            try {
                val c = f.get()
                connecting = null
                if (isDestroyed || isFinishing) { AppLog.w("player", "controller arrived after destroy -> released"); c.release(); return@addListener }
                controller = c
                AppLog.i("player", "controller connected playing=${c.isPlaying} items=${c.mediaItemCount}")
                c.repeatMode = Player.REPEAT_MODE_ALL
                c.addListener(playerListener)
                refreshPlayerUi()
            } catch (e: Exception) {
                connecting = null
                AppLog.e("player", "connect failed", e)
                setStatus(tr("ERROR: could not connect to the player", "ERROR: no pude conectar con el reproductor"))
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refreshPlayerUi()
        override fun onPlaybackStateChanged(playbackState: Int) = refreshPlayerUi()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            icyTitle = ""   // the song title belongs to the previous station; clear it until the new one sends one
            refreshPlayerUi()
            // ⏮ / ⏭ (or the next track): bring the list to the station that's playing now.
            ui.postDelayed({ locate(switchTab = false) }, 150)
        }
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refreshPlayerUi()
        // Shoutcast/Icecast "now playing": the stream's ICY StreamTitle (also HLS timed-metadata titles).
        override fun onMetadata(metadata: Metadata) {
            var found: String? = null
            for (i in 0 until metadata.length()) {
                val e = metadata.get(i)
                val t = when (e) {
                    is androidx.media3.extractor.metadata.icy.IcyInfo -> e.title
                    is androidx.media3.extractor.metadata.id3.TextInformationFrame -> e.values.firstOrNull()
                    else -> null
                }
                if (!t.isNullOrBlank()) found = t.trim()
            }
            AppLog.i("playlist", "stream metadata: ${if (found != null) "'$found'" else "(no title in ${metadata.length()} entries)"}")
            if (found != null && found != icyTitle) { icyTitle = found; refreshPlayerUi() }
        }
        override fun onPlayerError(error: PlaybackException) {
            AppLog.e("player", "error ${error.errorCodeName}: ${error.message}", error)
            setStatus(tr("RECONNECTING…", "RECONECTANDO…"))
        }
    }

    private fun setStatus(s: String) { baseStatus = s; stateTv.text = s }

    private fun refreshPlayerUi() {
        if (isDestroyed) return
        try { refreshPlayerUiInner() } catch (t: Throwable) { AppLog.e("ui", "refreshPlayerUi failed", t) }
    }

    private fun refreshPlayerUiInner() {
        val c = controller ?: return
        val active = c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED
        playBtn.setTextColor(if (active) keyLit else keyDim); playBtn.invalidate()
        pauseBtn.setTextColor(if (!active && c.currentMediaItem != null && c.playbackState != Player.STATE_IDLE) keyLit else keyDim); pauseBtn.invalidate()
        for (v in vizViews) v.playing = c.isPlaying
        cassette?.let { it.playing = c.isPlaying }
        val item = c.currentMediaItem
        val station = item?.mediaMetadata?.title?.toString() ?: ""
        val now = c.mediaMetadata.title?.toString() ?: ""
        val uri = item?.localConfiguration?.uri
        val local = uri != null && uri.scheme != "http" && uri.scheme != "https"
        // songs from the phone: "Artist – Title" + "Album (year) · genre · MP3 · 128 kbps · 44 kHz · stereo" + cover art (read from the file)
        val info = if (local) songInfoFor(uri.toString()) else null
        val st = if (!local && item != null) stationFor(item.mediaId) else null
        // radio "now playing" detail line: bitrate · votes · state (shown when no live song title is coming through)
        val radioDetail = if (st != null) listOf(
            if (st.bitrate > 0) "${st.bitrate}k" else "",
            if (st.votes > 0) "👍 ${st.votes}" else "",
            st.state
        ).filter { it.isNotEmpty() }.joinToString("  ·  ") else ""
        val icy = if (icyTitle.isNotEmpty() && icyTitle != station) icyTitle
                  else if (now.isNotEmpty() && now != station) now else ""
        // Big line = the song the station is playing now (from the stream's ICY/stream metadata), when it sends one.
        val songText = if (info != null) info.line() else if (icy.isNotEmpty()) "♪  $icy" else ""
        val stationText = if (station.isEmpty()) tr("FGRADIO — search a station or open your MP3s", "FGRADIO — busca una estación o abre tus MP3")
            else if (info != null && info.artist.isNotEmpty()) "${info.artist} – ${info.title.ifEmpty { station }}" else station
        // picture in the display: the song's cover, or the station's logo (small), or its flag when there's no logo
        val art = info?.art ?: if (st != null) logoFor(st) else null
        val badge = if (art == null && item != null && !local) (st?.cc?.takeIf { it.length == 2 }?.let { flag(it) } ?: "📻") else null
        for (v in vizViews) { v.artFaint = info?.art != null; if (v.art !== art) v.art = art; if (v.badge != badge) v.badge = badge }
        if (marq.text.toString() != stationText) marq.text = stationText
        // the song details line is long: smaller text for it (the skin's own size for radio "now playing")
        if (songSizePx == 0f) songSizePx = song.textSize
        song.setTextSize(TypedValue.COMPLEX_UNIT_PX, if (info != null) minOf(songSizePx, dp(12).toFloat()) else songSizePx)
        song.text = songText
        song.visibility = if (songText.isEmpty()) View.GONE else View.VISIBLE
        carSong?.text = if (songText.isNotEmpty()) songText else if (station.isNotEmpty()) station else "FGRADIO"
        carStation?.text = if (songText.isNotEmpty()) station else ""
        carPlay?.text = if (active) "⏸" else "▶"
        setStatus(
            when (c.playbackState) {
                Player.STATE_BUFFERING -> if (c.playWhenReady) tr("LOADING…", "CARGANDO…") else tr("PAUSED", "PAUSA")
                Player.STATE_READY -> if (c.playWhenReady) tr("● PLAYING", "● REPRODUCIENDO") else tr("PAUSED", "PAUSA")
                else -> if (item == null) tr("STOPPED", "DETENIDO") else if (c.playWhenReady) tr("RECONNECTING…", "RECONECTANDO…") else tr("STOPPED", "DETENIDO")
            } + (if (item != null && c.mediaItemCount > 1) "  ·  " + (if (item.localConfiguration?.uri?.scheme?.startsWith("http") == false) "♪ " else "") + position(c) else "")
              + (if (radioDetail.isNotEmpty()) "  ·  $radioDetail" else "")
        )
        adapter.notifyDataSetChanged()
    }

    private var songSizePx = 0f
    private var icyTitle = ""   // latest "now playing" song from the stream's own metadata (empty if the station sends none)
    private var stId = ""; private var stNow: Station? = null
    private fun stationFor(id: String): Station? {
        if (id == stId) return stNow
        stId = id
        stNow = radio.firstOrNull { it.id == id } ?: favs.firstOrNull { it.id == id } ?: urls.firstOrNull { it.id == id } ?: StationDb.all().firstOrNull { it.s.id == id }?.s
        return stNow
    }
    private var logoUrl = ""; private var logoNow: android.graphics.Bitmap? = null
    /** The station logo for the display (loaded once in the background; null meanwhile or when there isn't one). */
    private fun logoFor(s: Station): android.graphics.Bitmap? {
        if (s.logo == logoUrl) return logoNow
        logoUrl = s.logo; logoNow = null
        if (s.logo.startsWith("http")) {
            val want = s.logo
            Logos.fetch(this, want) { b -> if (logoUrl == want && !isDestroyed) { logoNow = b; refreshPlayerUi() } }
        }
        return null
    }
    private var infoUrl = ""
    private var infoNow: SongInfo? = null
    /** Song details for the display: read once per song in the background, then the display refreshes. */
    private fun songInfoFor(url: String): SongInfo? {
        if (url == infoUrl) return infoNow
        infoUrl = url; infoNow = null
        Thread {
            val i = Tracks.songInfo(this, url)
            runOnUiThread { if (infoUrl == url && !isDestroyed) { infoNow = i; if (i != null) AppLog.i("playlist", "now: ${i.artist} – ${i.title} · ${i.line()} · cover=${i.art != null}"); refreshPlayerUi() } }
        }.start()
        return null
    }

    /** "4/416": the position in the whole list that was started, even though the player only holds part of it. */
    private fun position(c: MediaController): String {
        val i = queueIds.indexOf(c.currentMediaItem?.mediaId ?: "")
        return if (i >= 0) "${i + 1}/${queueIds.size}" else "${c.currentMediaItemIndex + 1}/${c.mediaItemCount}"
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d".format(s / 60, s % 60)
    }

    private val ticker = object : Runnable {
        override fun run() {
            try { tick() } catch (t: Throwable) { AppLog.e("ui", "ticker failed", t) }
            ui.postDelayed(this, 500)
        }
        private fun tick() {
            showVerify()
            val c = controller
            if (c != null) {
                val uri = c.currentMediaItem?.localConfiguration?.uri
                val streaming = uri != null && (uri.scheme == "http" || uri.scheme == "https")
                val dur = c.duration
                if (uri == null) time.text = "00:00"
                else if (streaming && (dur == C.TIME_UNSET || c.isCurrentMediaItemLive)) time.text = "LIVE"
                else if (!seeking) time.text = fmt(c.currentPosition)
                val seekable = !streaming && dur != C.TIME_UNSET && dur > 0
                if (seekable && uri != null) {
                    // songs: time left next to "♪ 3/24"
                    stateTv.text = baseStatus + "  ·  -" + Tracks.dur((dur - c.currentPosition).coerceAtLeast(0) + 999)
                    if (++tickN % 10 == 0 && c.isPlaying) rememberSong()
                    if (tab == 2) updatePlHeader()
                }
                seek.visibility = if (seekable) View.VISIBLE else View.GONE
                if (seekable && !seeking) seek.progress = (c.currentPosition * 1000 / dur).toInt()
                cassette?.progress = if (seekable) (c.currentPosition.toFloat() / dur).coerceIn(0f, 1f) else 0.5f
            }
            clock.text = clockFmt.format(Date())
            syncVolume()
            carClock?.text = clock.text
            ensureViz()
        }
    }
    private var seeking = false
    private var tickN = 0

    // ------------------------------------------------------------------ visualizer (real FFT)
    private fun ensureViz() {
        val sid = PlaybackService.audioSessionId
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (sid == 0 || (visualizer != null && vizSession == sid)) return
        releaseViz()
        try {
            val v = Visualizer(sid)
            v.captureSize = Visualizer.getCaptureSizeRange()[1]
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vis: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}
                override fun onFftDataCapture(vis: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                    if (fft == null) return
                    val bins = fft.size / 2
                    val out = FloatArray(64)
                    for (i in 0 until 64) {
                        val a = ((i / 64f).pow(1.6f) * 110).toInt() + 1
                        val b = ((((i + 1) / 64f).pow(1.6f)) * 110).toInt() + 2
                        var m = 0f
                        var k = a
                        while (k < b && k < bins) {
                            val re = fft[2 * k].toFloat(); val im = fft[2 * k + 1].toFloat()
                            m = maxOf(m, hypot(re, im))
                            k++
                        }
                        out[i] = (m / 110f).coerceIn(0f, 1f).pow(0.8f)
                    }
                    val at = android.os.SystemClock.uptimeMillis()
                    for (vv in vizViews) { vv.real = out; vv.realAt = at }
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)
            v.enabled = true
            visualizer = v
            vizSession = sid
        } catch (e: Exception) {
            AppLog.w("viz", "visualizer unavailable: $e")
            visualizer = null // falls back to the simulated animation
        }
    }

    private fun releaseViz() {
        try { visualizer?.enabled = false; visualizer?.release() } catch (e: Exception) {}
        visualizer = null; vizSession = 0
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        ensureViz()
    }

    // ------------------------------------------------------------------ playback actions
    private fun playList(list: List<Station>, index: Int) {
        try { playListInner(list, index) } catch (t: Throwable) { AppLog.e("player", "playList failed", t); Toast.makeText(this, tr("Could not start that station (see log)", "No pude iniciar esa estación (ver log)"), Toast.LENGTH_SHORT).show() }
    }

    private fun playListInner(list: List<Station>, index: Int) {
        AppLog.i("player", "play ${list.getOrNull(index)?.title} (${list.getOrNull(index)?.url}) idx=$index/${list.size}")
        val c = controller ?: run { Toast.makeText(this, tr("Connecting to the player…", "Conectando con el reproductor…"), Toast.LENGTH_SHORT).show(); return }
        val s0 = list.getOrNull(index)
        // Some directory URLs carry a short-lived token (e.g. SBS in Korea: ...m3u8?token=...). Ask the directory for a fresh one before playing.
        if (s0 != null && !s0.local && s0.id.isNotEmpty() && s0.url.contains("token=", true)) {
            Thread {
                val fresh = freshUrl(s0)
                runOnUiThread { if (!isDestroyed) startItems(c, list, index, if (fresh != null) mapOf(s0.id to fresh) else emptyMap()) }
            }.start()
            return
        }
        // the playlist carries on from the same spot of the last song that was playing
        val resume = if (s0 != null && s0.local && s0.id == prefs.getString("plLast", "")) prefs.getLong("plPos", 0L).takeIf { it > 3000 } ?: C.TIME_UNSET else C.TIME_UNSET
        startItems(c, list, index, emptyMap(), resume)
    }

    /** If a song is playing, remember which and where (so the playlist can carry on from there later). */
    private fun rememberSong() {
        val c = controller ?: return
        val item = c.currentMediaItem ?: return
        val uri = item.localConfiguration?.uri ?: return
        if (uri.scheme == "http" || uri.scheme == "https") return
        prefs.edit().putString("plLast", item.mediaId).putLong("plPos", c.currentPosition).apply()
    }

    private fun freshUrl(s: Station): String? {
        val b = httpGet("/json/url/" + s.id) ?: return null
        return try { JSONObject(b).optString("url").takeIf { it.startsWith("http") }.also { AppLog.i("player", "fresh url for ${s.title}: ${it?.take(60)}") } } catch (e: Exception) { AppLog.w("player", "fresh url failed: $e"); null }
    }

    private fun startItems(c: MediaController, full: List<Station>, fullIndex: Int, override: Map<String, String>, startPos: Long = C.TIME_UNSET) {
        // The player gets at most QUEUE_MAX stations around the chosen one (in list order, wrapping around). A whole region
        // (400+ in Ontario) was sent to the car, the notification and the session on every change and made the app crash.
        val list: List<Station>; val index: Int
        if (full.size > QUEUE_MAX) {
            val start = fullIndex - QUEUE_MAX / 3
            list = (0 until QUEUE_MAX).map { full[Math.floorMod(start + it, full.size)] }
            index = QUEUE_MAX / 3
        } else { list = full; index = fullIndex }
        queueIds = full.map { it.id }
        val items = list.map { s ->
            MediaItem.Builder()
                .setMediaId(s.id)
                .setUri(override[s.id] ?: s.url)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(s.title)
                        .setArtist(if (s.local) s.artist.ifEmpty { "MP3" } else if (s.country.isNotEmpty()) s.country else "Stream")
                        .build()
                )
                .build()
        }
        playingTab = tab
        rememberSong() // leaving a song (for the radio or another song): keep where it was
        val songs = full.getOrNull(fullIndex)?.local == true
        // shuffle / repeat belong to the playlist; radio always goes straight through its list
        c.shuffleModeEnabled = songs && prefs.getBoolean("plShuffle", false)
        c.repeatMode = if (songs) prefs.getInt("plRepeat", Player.REPEAT_MODE_OFF) else Player.REPEAT_MODE_OFF
        c.setMediaItems(items, index, startPos)
        c.prepare()
        c.play()
    }

    /**
     * ⏮ / ⏭ from the app: the station next to the one playing IN THE LIST AS IT IS NOW. The player's own queue is a copy
     * made when playback started; the list changes after that (new stations found, refreshed), so its "next" drifted away
     * from the list on screen. Songs (MP3) keep the player's own order (shuffle / repeat).
     */
    private fun stepStation(dir: Int) {
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId
        val list = when (playingTab) { 0 -> radio; 1 -> favs; 2 -> files; else -> urls }
        val i = if (id == null) -1 else list.indexOfFirst { it.id == id }
        if (i < 0 || list[i].local || list.size < 2) {
            if (dir > 0) skipNext(c) else if (c.mediaItemCount > 0) c.seekToPreviousMediaItem()
            return
        }
        val j = Math.floorMod(i + dir, list.size)
        AppLog.i("player", "${if (dir > 0) "next" else "previous"} in the list on screen: ${list[j].title} (${j + 1}/${list.size}, was ${i + 1})")
        playList(list, j)
    }

    /** Next station: wraps around at the end and always leaves the player prepared and playing. */
    private fun skipNext(c: MediaController) {
        if (c.mediaItemCount == 0) return
        if (c.hasNextMediaItem()) c.seekToNextMediaItem() else c.seekToDefaultPosition(0)
        if (c.playbackState == Player.STATE_IDLE || c.playbackState == Player.STATE_ENDED) c.prepare()
        c.play()
    }

    /** ▶ key: start (or resume) — never pauses; pausing is the ⏸ key. */
    private fun playOnly() {
        val c = controller ?: return
        val active = c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED
        if (!active) togglePlay()
    }

    private fun togglePlay() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            val l = shown()
            if (l.isNotEmpty()) playList(l, 0) else Toast.makeText(this, tr("Pick a station or open an MP3", "Elige una estación o abre un MP3"), Toast.LENGTH_SHORT).show()
            return
        }
        val active = c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED
        if (active) {
            c.pause()
        } else {
            val uri = c.currentMediaItem?.localConfiguration?.uri
            if (uri != null && (uri.scheme == "http" || uri.scheme == "https")) c.seekToDefaultPosition() // jump to live edge
            c.prepare()
            c.play()
        }
    }

    // ------------------------------------------------------------------ radio directory
    private val HOSTS = listOf("de1", "de2", "fi1", "nl1", "at1")

    private fun httpGet(path: String): String? {
        for (h in HOSTS) {
            try {
                val con = URL("https://$h.api.radio-browser.info$path").openConnection() as HttpURLConnection
                con.connectTimeout = 8000; con.readTimeout = 10000
                con.setRequestProperty("User-Agent", "FGRadio/1.0")
                if (con.responseCode == 200) return con.inputStream.bufferedReader().use { it.readText() }
            } catch (e: Exception) { }
        }
        return null
    }

    private var reqId = 0
    private val fetched = HashSet<String>()
    /** Fetches the first stations of the chosen region/genre once per run of the app when few are saved (small regions, like Mendoza with 14, are no longer re-queried on every skin switch). */
    private fun autoFetch() {
        val k = "$cc|${genre?.id}"
        val n = StationDb.countFor(cc, genre)
        refreshTop()
        val few = if (stateOf(cc).isNotEmpty() && genre == null) 200 else 40 // provinces are read whole once per run
        if (n < few && fetched.add(k) || n == 0) loadStations(manual = false) // opening the app / changing region: radio-browser only, as before
    }

    private fun parseStations(body: String): List<Station> {
        val out = ArrayList<Station>()
        try {
            val arr = JSONArray(body)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val url = o.optString("url_resolved").ifEmpty { o.optString("url") }
                if (url.isEmpty()) continue
                out.add(Station(
                    o.optString("stationuuid"), o.optString("name").trim().ifEmpty { tr("Unnamed", "Sin nombre") }, url,
                    o.optString("country"), o.optString("countrycode"), o.optInt("bitrate"),
                    o.optString("tags").split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(8).joinToString(", "),
                    false, o.optString("state").trim(), popularity(o), o.optString("favicon").trim(),
                    votes = o.optInt("votes").coerceAtLeast(0)
                ))
            }
        } catch (e: Exception) { }
        return out
    }

    /** Shows what is already known (saved) for the chosen country / search text: newest finds first. */
    private fun showFromDb() {
        val t = android.os.SystemClock.elapsedRealtime()
        try { showFromDbInner() } catch (t: Throwable) { AppLog.e("ui", "showFromDb failed (cc='$cc' genre=${genre?.id} q='${search.text}')", t) }
        val ms = android.os.SystemClock.elapsedRealtime() - t
        if (ms > 100) AppLog.w("ui", "list refresh took $ms ms (${StationDb.size()} saved, ${radio.size} shown)") // the screen and the player wait meanwhile
    }

    private val liveSearch = Runnable { if (!isFinishing) showFromDb() }
    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
    }

    private fun showFromDbInner() {
        // search = instant filter over the stations already saved on the phone (no internet); ↻ is what finds new ones
        val words = StationText.words(search.text.toString())
        val list = StationDb.all().filter { f ->
            Sources.visible(prefs, f.s) && matchesRegion(f.s, cc) && matchesGenre(f.s, genre) && StationText.matches(f.s, words)
        }
        // Most popular music stations first, then news / talk / sports / religious, each group by popularity. Nothing is left out.
        // stations that gave no audio twice in a row (see PlaybackService) go to the end until they play again
        // sort keys are worked out once per station (not on every comparison)
        class K(val f: StationDb.Found, val dead: Boolean, val tier: Int, val title: String)
        val keyed = list.map { K(it, prefs.getInt("dead_${it.s.id}", 0) >= 2, spokenTier(it.s), it.s.title.lowercase()) }
        // Most popular on top always (directory clicks + votes), dead-twice streams sink to the bottom; title breaks ties.
        val sorted = keyed.sortedWith(compareBy<K>({ it.dead }, { -it.f.s.pop }, { it.title })).map { it.f }
        radio = sorted.map { it.s }.toMutableList()
        newIds = if (lastRun > 0) list.filter { it.at >= lastRun }.mapTo(HashSet()) { it.s.id } else emptySet()
        updateFilterBar()
        if (!loading) {
            msg.visibility = if (radio.isEmpty() && tab == 0) View.VISIBLE else View.GONE
            if (radio.isEmpty()) msg.text = if (words.isNotEmpty())
                tr("No saved station matches “${search.text.toString().trim()}” here — tap ↻ to look for it in the online directory.", "Ninguna estación guardada coincide con “${search.text.toString().trim()}” aquí — toca ↻ para buscarla en el directorio online.")
            else tr("Nothing saved yet for this selection — tap ↻ to discover stations.", "Aún no hay nada guardado aquí — toca ↻ para descubrir estaciones.")
        }
        adapter.notifyDataSetChanged(); treeAdapter.rebuild()
    }

    /** ✕ button: empty the search box and remove any genre filter, then show the full list for the region again. */
    private fun clearSearch() {
        val hadGenre = genre != null
        search.setText("")
        if (hadGenre) { genre = null; prefs.edit().putString("genre", "").apply(); buildGenres() }
        showFromDb()
        if (hadGenre) autoFetch()
        hideKeyboard()
    }

    private var lastRandomId = ""
    /** 🎲 button: play a random radio station, different from the previous random pick. */
    private fun playRandom() {
        if (tab != 0) selectTab(0)
        if (radio.isEmpty()) showFromDb()
        val pool = radio
        if (pool.isEmpty()) {
            msg.visibility = View.VISIBLE
            msg.text = tr("No stations here yet — tap ↻ to discover some first.", "Aún no hay estaciones aquí — toca ↻ para descubrir algunas.")
            return
        }
        // avoid repeating the last one, unless there is only a single station to choose from
        val choices = if (pool.size > 1) pool.filter { it.id != lastRandomId } else pool
        val pick = choices[(Math.random() * choices.size).toInt().coerceIn(0, choices.size - 1)]
        lastRandomId = pick.id
        val idx = pool.indexOfFirst { it.id == pick.id }.coerceAtLeast(0)
        AppLog.i("random", "random station: ${pick.title} (${idx + 1}/${pool.size})")
        playList(pool, idx)
    }

    private fun updateFilterBar() {
        if (!::filterBar.isInitialized) return
        val g = genre
        if (g == null || tab != 0) { filterBar.visibility = View.GONE; return }
        val shown = StationDb.countFor(cc, g); val all = StationDb.countFor(cc, null)
        filterBar.text = tr("🎛 Only ${g.en}: $shown of $all stations here · ✕ show all genres", "🎛 Solo ${g.es}: $shown de $all estaciones aquí · ✕ ver todos los géneros")
        filterBar.visibility = View.VISIBLE
    }

    /** Keeps the selected chip in view, so a filter is never active off-screen. */
    private fun scrollToChip(sv: HorizontalScrollView, row: LinearLayout, index: Int) {
        // countries and genres share one scrolling line: positions are relative to that line
        sv.post { row.getChildAt(index)?.let { sv.smoothScrollTo((row.left + it.left - dp(24)).coerceAtLeast(0), 0) } }
    }

    /** "Well known right now": clicks in the last 24 h (+ a bonus for a rising trend), all-time votes only break ties. */
    private fun popularity(o: JSONObject): Int {
        val now = o.optInt("clickcount") + 2 * o.optInt("clicktrend").coerceAtLeast(0)
        return now * 1000 + o.optInt("votes").coerceIn(0, 999)
    }

    private val topRefreshed = HashSet<String>()
    /** Once per run for the chosen region/genre: re-read today's top stations so the ordering reflects what people listen to now. */
    private fun refreshTop() {
        val k = "$cc|${genre?.id}"
        if (!topRefreshed.add(k)) return
        val code = cc; val g = genre
        Thread {
            val b = httpGet(Discovery.topPath(code, g)) ?: return@Thread
            val l = parseStations(b)
            if (l.isEmpty()) return@Thread
            StationDb.add(l, System.currentTimeMillis()); StationDb.save(this)
            AppLog.i("discover", "top refreshed region='$code' genre=${g?.id} n=${l.size}")
            runOnUiThread { if (!isDestroyed && code == cc && g?.id == genre?.id) showFromDb() }
        }.start()
    }

    /** Ids found in the last run (filled by showFromDb), so each list row is a quick lookup, not a scan of every saved station. */
    private var newIds: Set<String> = emptySet()
    private fun isNewStation(id: String): Boolean = lastRun > 0 && id in newIds

    /**
     * Checks waiting stations in the background and adds only the ones that really play audio, until
     * [StationDb.PER_RUN] are added or none are left for this selection. Dead ones are dropped for 30 days.
     * Playback comes first: low priority, 3 checks at a time, and it pauses while a station is starting or buffering.
     * Progress lives in [VerifyState]; the screen's ticker shows it (so it keeps going if the screen is rebuilt).
     */
    private fun startVerify(code: String, g: Genre?, want: (Station) -> Boolean, rank: (Station) -> Int, startAt: Long) {
        if (VerifyState.running) return
        VerifyState.running = true; VerifyState.ok = 0; VerifyState.bad = 0; VerifyState.finished = null
        val ctx = applicationContext
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val t0 = System.currentTimeMillis()
            val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
            try {
                while (VerifyState.ok < StationDb.PER_RUN) {
                    var waited = 0 // music first: wait while a station is loading
                    while (PlaybackService.loadingAudio && waited < 20_000) { Thread.sleep(300); waited += 300 }
                    val batch = StationDb.takeCandidates(minOf(3, StationDb.PER_RUN - VerifyState.ok), rank, want)
                    if (batch.isEmpty()) break
                    val checks = batch.map { st -> pool.submit<StreamCheck.Result> { StreamCheck.check(st.url) } }
                    for ((i, f) in checks.withIndex()) {
                        val r = try { f.get() } catch (e: Exception) { StreamCheck.Result(false, "error", 0) }
                        val st = batch[i]
                        when {
                            !r.ok -> { StationDb.reject(st); VerifyState.bad++; AppLog.i("check", "dead: ${st.title} (${r.why}, ${r.ms} ms) ${st.url}") }
                            VerifyState.ok < StationDb.PER_RUN -> if (StationDb.add(listOf(st), startAt) > 0) VerifyState.ok++
                            else -> StationDb.offer(listOf(st)) // fine, but the 50 are full: back to the waiting list
                        }
                    }
                }
            } catch (t: Throwable) { AppLog.e("check", "verify failed", t) }
            pool.shutdownNow()
            StationDb.save(ctx)
            val left = StationDb.pendingCount(want)
            AppLog.i("check", "region='$code' added=${VerifyState.ok} dead=${VerifyState.bad} waiting=$left in ${System.currentTimeMillis() - t0} ms")
            VerifyState.finished = Triple(code, g?.id, left)
            VerifyState.running = false
        }.start()
    }

    /** Called by the ticker: shows the check's progress, and its result once when it ends. */
    private fun showVerify() {
        if (!::verifyBox.isInitialized) return
        if (VerifyState.running) {
            if (verifyBox.visibility != View.VISIBLE) verifyBox.visibility = View.VISIBLE
            val o = VerifyState.ok; val b = VerifyState.bad
            verifyBar.progress = o
            verifyText.text = tr("🔎 Checking new stations… ✓ $o added · ✗ $b dead", "🔎 Verificando estaciones nuevas… ✓ $o agregadas · ✗ $b sin audio")
            if (o - verifyShown >= 10) { verifyShown = o; showFromDb() } // the list grows as they are found
            return
        }
        if (verifyBox.visibility == View.VISIBLE) verifyBox.visibility = View.GONE
        val f = VerifyState.finished ?: return
        VerifyState.finished = null; verifyShown = 0
        showFromDb()
        val inHere = StationDb.countFor(f.first, GENRES.firstOrNull { it.id == f.second })
        val o = VerifyState.ok; val b = VerifyState.bad; val left = f.third
        msg.visibility = View.VISIBLE
        msg.text = tr("+$o new (checked) · ✗ $b dead skipped · $inHere saved here.", "+$o nuevas (verificadas) · ✗ $b sin audio descartadas · $inHere guardadas aquí.") +
            if (left > 0) tr(" $left more waiting — tap ↻ for more.", " $left más en espera — toca ↻ para más.") else tr(" Tap ↻ again for more.", " Toca ↻ otra vez para más.")
    }
    private var verifyShown = 0

    /** Each run asks the directory for different slices (next page, random, genres) and ADDS only stations not seen before. */
    /** [manual] = the user tapped ↻ / search / + DISCOVER. Only then are the extra sources read (and their stations checked). */
    private fun loadStations(manual: Boolean = true) {
        val my = ++reqId
        loading = true; dirty = false; styleRefresh()
        msg.visibility = View.VISIBLE; msg.text = tr("Discovering new stations…", "Descubriendo estaciones nuevas…")
        val q = search.text.toString().trim()
        val code = cc
        val gSel = genre
        Thread {
          try {
            val startAt = System.currentTimeMillis()
            val reqs = Discovery.plan(prefs, code, q, gSel)
            val results = arrayOfNulls<List<Station>>(reqs.size)
            // radio-browser requests and the extra sources all run at the same time; the run waits at most 12 s in total
            // (it used to wait up to 30 s for one slow request, then fetch the extra sources one after the other)
            val ths = reqs.mapIndexed { i, r -> Thread { val b = httpGet(r.path); if (b != null) results[i] = parseStations(b) }.also { it.start() } }
            val country = ccOf(code)
            val extras = if (manual && country.length == 2 && q.isEmpty()) Sources.all.filter {
                Sources.enabled(prefs, it) && System.currentTimeMillis() - prefs.getLong("${it.id}_$country", 0) >= Sources.DAY_MS } else emptyList()
            val extraRes = arrayOfNulls<Sources.Result>(extras.size)
            val extraThs = extras.mapIndexed { i, src -> Thread { extraRes[i] = Sources.fetch(src, country) }.also { it.start() } }
            val deadline = System.currentTimeMillis() + 12_000
            (ths + extraThs).forEach { try { it.join((deadline - System.currentTimeMillis()).coerceAtLeast(1)) } catch (e: Exception) { } }
            var reached = false; var added = 0; var waiting = 0
            val merged = ArrayList<Station>()
            var late = 0
            for ((i, r) in reqs.withIndex()) { val l = results[i]; if (l != null) { reached = true; r.onDone(l.size); merged.addAll(l) } else if (ths[i].isAlive) late++ }
            var queued = 0
            // radio-browser (main source): added right away, no limit, no check — as it always was. Added first, so its version of a station wins.
            if (merged.isNotEmpty()) added += StationDb.add(merged, startAt)
            for ((i, src) in extras.withIndex()) {
                val r = extraRes[i]
                if (r == null) { AppLog.w("source", "${src.id} cc=$country ${if (extraThs[i].isAlive) "too slow (next ↻ tries again)" else "unreachable"}"); continue }
                val n = StationDb.offer(r.stations); queued += n; reached = true
                prefs.edit().putLong("${src.id}_$country", System.currentTimeMillis()).apply()
                AppLog.i("source", "${src.id} cc=$country got=${r.stations.size} new=$n (waiting to be added) ${r.bytes / 1024} KB in ${r.ms} ms from ${r.host}")
            }
            merged.clear()
            // add at most 50 per ↻, for the region / genre / search on screen; the rest waits for the next ↻
            val ql = q.lowercase()
            val want = { st: Station -> Sources.visible(prefs, st) && matchesRegion(st, code) && matchesGenre(st, gSel) &&
                (ql.isEmpty() || st.title.lowercase().contains(ql) || st.tags.lowercase().contains(ql)) }
            val srcOrder = Sources.all.sortedBy { if (it === VerifiedSource) 0 else 1 } // verified streams before IPRD
            val rank2 = { st: Station -> srcOrder.indexOfFirst { it.owns(st) }.let { if (it < 0) 0 else it + 1 } }
            waiting = StationDb.pendingCount(want)
            if (!manual) waiting = 0 // automatic fetch: no extra-source checking
            AppLog.i("discover", "radio-browser added=$added · extra sources queued=$queued waiting=$waiting (checked and added in the background, ${StationDb.PER_RUN} at most)")
            AppLog.i("discover", "run took ${System.currentTimeMillis() - startAt} ms (${reqs.size} directory requests, $late too slow, ${extras.size} extra sources)")
            if (reached) { StationDb.save(this); prefs.edit().putLong("lastRun", startAt).apply() }
            runOnUiThread {
                if (my != reqId) return@runOnUiThread
                loading = false
                if (reached) lastRun = startAt
                showFromDb()
                if (waiting > 0) { startVerify(code, gSel, want, rank2, startAt); return@runOnUiThread }
                val inCountry = StationDb.countFor(code, gSel)
                AppLog.i("discover", "region='$code' genre=${gSel?.id} q='$q' reached=$reached added=$added here=$inCountry total=${StationDb.size()}")
                if (!reached) {
                    if (radio.isEmpty()) { radio = BACKUP.toMutableList(); adapter.notifyDataSetChanged() }
                    msg.visibility = View.VISIBLE
                    msg.text = tr("⚠ Could not reach the radio directory. Check your internet and tap ↻. Showing what is saved.", "⚠ No pude conectar con el directorio de radios. Revisa tu internet y toca ↻. Mostrando lo guardado.")
                } else {
                    msg.visibility = View.VISIBLE
                    msg.text = tr("+$added new · $inCountry saved here · ${StationDb.size()} in total.", "+$added nuevas · $inCountry guardadas aquí · ${StationDb.size()} en total.") +
                        if (waiting > 0) tr(" $waiting more waiting — tap ↻ to add the next ${minOf(waiting, StationDb.PER_RUN)}.", " $waiting más en espera — toca ↻ para agregar ${minOf(waiting, StationDb.PER_RUN)} más.")
                        else tr(" Tap ↻ again for more.", " Toca ↻ otra vez para más.")
                }
            }
          } catch (t: Throwable) {
            AppLog.e("discover", "loadStations failed (region='$code' genre=${gSel?.id} q='$q')", t)
            runOnUiThread { if (my == reqId) { loading = false; msg.visibility = View.VISIBLE; msg.text = tr("⚠ Search failed (saved in the log). Tap ↻ to retry.", "⚠ La búsqueda falló (queda en el log). Toca ↻ para reintentar.") } }
          }
        }.start()
    }

    // ------------------------------------------------------------------ persistence
    private fun load(key: String): MutableList<Station> {
        val out = ArrayList<Station>()
        try {
            val arr = JSONArray(prefs.getString(key, "[]"))
            for (i in 0 until arr.length()) out.add(Station.from(arr.getJSONObject(i)))
        } catch (e: Exception) { }
        return out
    }

    private fun save(key: String, l: List<Station>) {
        val arr = JSONArray(); l.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun isFav(s: Station) = favs.any { it.id == s.id }

    // ------------------------------------------------------------------ file picker (MP3)
    private fun pickFiles() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(i, REQ_PICK) } catch (e: Exception) { Toast.makeText(this, tr("No file picker available", "No hay selector de archivos"), Toast.LENGTH_SHORT).show() }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PHOTO && resultCode == RESULT_OK) { data?.data?.let { setSkinPhoto(it) }; return }
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null) return
        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } else {
            data.data?.let { uris.add(it) }
        }
        for (u in uris) {
            try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { }
            var name = u.lastPathSegment ?: "audio"
            try {
                contentResolver.query(u, null, null, null, null)?.use { cur ->
                    val ix = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (ix >= 0 && cur.moveToFirst()) name = cur.getString(ix)
                }
            } catch (e: Exception) { }
            if (files.none { it.url == u.toString() }) files.add(Station("f" + u.toString().hashCode(), name.substringBeforeLast('.'), u.toString(), local = true, pop = nextSeq()))
        }
        save("files", files)
        selectTab(2)
        readTags()
    }

    // ------------------------------------------------------------------ UI
    private fun tv(text: String, sp: Float = 14f, color: Int = th.txt, bold: Boolean = false) = TextView(this).apply {
        this.text = text; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(text: String, sp: Float = 18f, onClick: () -> Unit) = tv(text, sp, th.txt, true).apply {
        gravity = Gravity.CENTER; background = bg(th.btn, 10, th.edge)
        setPadding(dp(6), dp(8), dp(6), dp(8)); isClickable = true
        setOnClickListener { onClick() }
    }

    private fun edit(hint: String) = EditText(this).apply {
        this.hint = hint; setHintTextColor(th.mut); setTextColor(th.txt); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = bg(th.lcd, 8, th.edge); setPadding(dp(10), dp(8), dp(10), dp(8)); isSingleLine = true
    }

    internal fun lp(w: Int, h: Int, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) }

    private fun styleRefresh() {
        refreshBtn.background = bg(if (dirty) Color.parseColor("#FFCC33") else th.btn, 8, th.edge)
        refreshBtn.setTextColor(if (dirty) Color.BLACK else th.txt)
    }

    // The four blocks of the screen; arranged in one column (portrait) or two halves (landscape).
    private lateinit var root: LinearLayout
    private lateinit var headerBar: LinearLayout
    private lateinit var playerCard: LinearLayout
    private lateinit var tabsBar: LinearLayout
    private lateinit var listPane: LinearLayout
    private var landscape: Boolean? = null

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(th.bg)
            setPadding(dp(8), dp(6), dp(8), dp(6)); fitsSystemWindows = true
        }

        // header
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(tv("FGRADIO", 14f, th.led, true).apply { letterSpacing = 0.2f }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 4))
        val ver = try { "v" + packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        header.addView(tv(ver, 9f, th.mut).apply { alpha = 0.7f }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 6))
        clock = tv("", 14f, th.txt, true).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); text = clockFmt.format(Date()) }
        header.addView(clock, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 0, 4))
        // small, unobtrusive language switch (shows the language you can switch TO)
        header.addView(tv(if (es) "EN" else "ES", 11f, th.mut, true).apply {
            setPadding(dp(8), dp(6), dp(8), dp(6)); isClickable = true
            setOnClickListener { prefs.edit().putString("lang", if (es) "en" else "es").apply(); recreate() }
        })
        header.addView(button("🚗 AUTO", 10f) { openCar() }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 0, 6))
        header.addView(button("🎨", 12f) { skinDialog() }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        headerBar = header

        // player card
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = bg(th.panel, 14, th.edge); setPadding(dp(8), dp(8), dp(8), dp(8)) }
        time = LiveTimeView(this).apply { text = "00:00"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f); setTextColor(th.led)
 typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); minWidth = dp(104); setShadowLayer(14f, 0f, 0f, th.led2) }
        marq = tv(tr("FGRADIO — search a station or open your MP3s", "FGRADIO — busca una estación o abre tus MP3"), 13f, th.led, true).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE; marqueeRepeatLimit = -1; isSelected = true
            setOnClickListener { locate(switchTab = true) } // tap the station name: show it in the list
        }
        stateTv = tv(tr("STOPPED", "DETENIDO"), 11f, th.led2).apply { typeface = Typeface.MONOSPACE }
        song = tv("", 20f, th.txt, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE; setPadding(0, dp(6), 0, 0) }
        viz = VisualizerView(this).apply {
            color = th.led; mode = prefs.getInt("vis", 0).coerceIn(0, VisualizerView.NAMES.size - 1)
            setOnClickListener { cycleVis() }
        }
        vizViews.add(viz)
        val pv = PlayerViews(time, marq, stateTv, song, viz)
        val chosen = Skins.byId(skin)
        cassette = try {
            chosen.build(this, pv, card)
        } catch (t: Throwable) {
            // A skin must never take the app down: log it, reset to the default skin and build that instead.
            AppLog.e("skin", "building skin '${chosen.title(false)}' failed -> default", t)
            card.removeAllViews(); pv.detach()
            prefs.edit().putInt("skin", 0).apply(); skin = 0
            th = chosenColors()
            Toast.makeText(this, tr("Skin failed, using default (see log)", "El skin falló, uso el predeterminado (ver log)"), Toast.LENGTH_LONG).show()
            DefaultSkin.build(this, pv, card)
        }

        seek = SeekBar(this).apply {
            max = 1000; visibility = View.GONE
            progressTintList = ColorStateList.valueOf(th.led); thumbTintList = ColorStateList.valueOf(th.led)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                // Dragging only shows where it will jump to; the song jumps once, when the finger is lifted.
                // (It used to jump on every pixel of the drag: dozens of jumps a second made the song stutter and hang.)
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && seeking) controller?.let { c -> if (c.duration > 0) time.text = fmt(c.duration * p / 1000) }
                }
                override fun onStartTrackingTouch(s: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(s: SeekBar?) {
                    seeking = false
                    controller?.let { c -> if (c.duration > 0 && s != null) c.seekTo(c.duration * s.progress / 1000) }
                }
            })
        }
        card.addView(seek)

        val ctrl = LinearLayout(this)
        // five keys of the same size, like a classic desktop player: ⏮ ▶ ⏸ ⏹ ⏭ (the one in use is lit)
        fun cb(icon: Int, label: String, f: () -> Unit) = IconKey(this, icon).apply {
            text = label; contentDescription = label; gravity = Gravity.CENTER; setTextColor(th.txt)
            background = bg(th.btn, 10, th.edge); isClickable = true; setOnClickListener { f() }
        }.also { ctrl.addView(it, lp(0, dp(40), 1f, 3, 6, 3)) }
        cb(IconKey.PREV, "⏮") { stepStation(-1) }
        playBtn = cb(IconKey.PLAY, "▶") { playOnly() }
        playBtn.setTextColor(th.led)
        pauseBtn = cb(IconKey.PAUSE, "⏸") { controller?.pause() }
        cb(IconKey.STOP, "⏹") { controller?.stop() }
        cb(IconKey.NEXT, "⏭") { stepStation(1) }
        try { Skins.byId(skin).styleControls(this, ctrl, playBtn) } catch (t: Throwable) { AppLog.e("skin", "styleControls failed", t) }
        keyLit = playBtn.currentTextColor; keyDim = pauseBtn.currentTextColor
        card.addView(ctrl)

        // Volume (the phone's media volume) + "where is the station that's playing?"
        val vol = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        vol.addView(button("🔉", 14f) { stepVolume(-1) }, lp(dp(44), dp(32), 0f, 3, 4))
        volSeek = SeekBar(this).apply {
            max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            progress = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            progressTintList = ColorStateList.valueOf(th.led); thumbTintList = ColorStateList.valueOf(th.led)
            progressBackgroundTintList = ColorStateList.valueOf(th.mut)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, p, 0)
                    volLabel.text = "${p * 100 / max.coerceAtLeast(1)}%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { volDragging = true }
                override fun onStopTrackingTouch(sb: SeekBar?) { volDragging = false }
            })
        }
        vol.addView(volSeek, lp(0, dp(32), 1f, 2, 4, 2))
        volLabel = tv("", 11f, th.mut, true).apply { typeface = Typeface.MONOSPACE; gravity = Gravity.CENTER; minWidth = dp(38) }
        vol.addView(volLabel, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 6))
        vol.addView(button("🔊", 14f) { stepVolume(+1) }, lp(dp(44), dp(32), 0f, 3, 4))
        vol.addView(button("📍", 14f) { locate(switchTab = true) }, lp(dp(44), dp(32), 0f, 6, 4, 3))
        card.addView(vol)
        syncVolume()
        playerCard = card

        // tabs
        val tabs = LinearLayout(this)
        val names = listOf("RADIO", "FAV", "MP3", "URLS", "EQ", "🌳")
        tabViews = names.mapIndexed { i, n ->
            tv(n, 11f, th.mut, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(10)); setOnClickListener { selectTab(i) } }
                .also { tabs.addView(it, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 2, 0, 2)) }
        }
        tabsBar = tabs

        // pane
        val pane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = bg(th.panel, 12, th.edge); setPadding(dp(6), dp(6), dp(6), dp(6)) }

        searchRow = LinearLayout(this)
        search = edit(tr("Search station, genre or city…", "Buscar estación, género o ciudad…")).apply {
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEARCH) { showFromDb(); hideKeyboard(); true } else false }
            // results update while typing (short pause so every key press doesn't redraw the list)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { ui.removeCallbacks(liveSearch); ui.postDelayed(liveSearch, 180) }
            })
        }
        searchRow.addView(search, lp(0, dp(44), 1f))
        // small SEARCH button, right next to the (wide) search box
        searchRow.addView(button(tr("SEARCH", "BUSCAR"), 10f) { showFromDb(); hideKeyboard() }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44), 0f, 5))
        // ✕ empties the search box and drops the genre filter, so the whole list for this region shows again
        searchRow.addView(button("✕", 15f) { clearSearch() }, lp(dp(40), dp(44), 0f, 5))
        // 🎲 plays a random station (different each time)
        searchRow.addView(button("🎲", 16f) { playRandom() }, lp(dp(44), dp(44), 0f, 5))
        refreshBtn = button("↻", 20f) { loadStations() }
        searchRow.addView(refreshBtn, lp(dp(44), dp(44), 0f, 5))
        pane.addView(searchRow)

        // one scrolling line: countries · | · genres (saves a row for the station list)
        chipsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val chipLine = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        chipsRow = LinearLayout(this)
        genreRow = LinearLayout(this)
        chipLine.addView(chipsRow)
        chipLine.addView(View(this).apply { setBackgroundColor(th.mut) }, lp(dp(2), dp(26), 0f, 4, 0, 10))
        chipLine.addView(genreRow)
        chipsScroll.addView(chipLine)
        genreScroll = chipsScroll
        pane.addView(chipsScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 6, 0, 4))
        // shows when a genre filter is hiding stations (its chip may be scrolled out of sight); one tap clears it
        filterBar = tv("", 12f, th.led).apply {
            background = bg(th.lcd, 10, th.led); setPadding(dp(12), dp(7), dp(12), dp(7)); visibility = View.GONE; isClickable = true
            setOnClickListener {
                genre = null; prefs.edit().putString("genre", "").apply(); buildGenres(); showFromDb(); autoFetch()
            }
        }
        pane.addView(filterBar, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 0, 0, 4))
        buildChips(); buildGenres()

        urlForm = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        uname = edit(tr("Station name (optional)", "Nombre de la estación (opcional)"))
        uurl = edit("https://servidor.com:8000/stream").apply { inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT }
        urlForm.addView(uname, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0f, 0, 0, 0, 6))
        urlForm.addView(uurl, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0f, 0, 0, 0, 6))
        val urow = LinearLayout(this)
        urow.addView(button(tr("+ SAVE", "+ GUARDAR"), 12f) { addUrl(false) }, lp(0, dp(42), 1f, 0, 0, 3))
        urow.addView(button(tr("▶ TEST", "▶ PROBAR"), 12f) { addUrl(true) }, lp(0, dp(42), 1f, 3))
        urlForm.addView(urow)
        pane.addView(urlForm)

        // playlist header: "▤ PLAYLIST · 24 songs · 1:32:40" + carry on where it was
        plHeader = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(6), dp(2), dp(6), dp(6)) }
        plInfo = tv("", 13f, th.led, true).apply { typeface = Typeface.MONOSPACE; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        plHeader.addView(plInfo)
        plResume = tv("", 12f, th.txt).apply {
            background = bg(th.lcd, 10, th.edge); setPadding(dp(10), dp(6), dp(10), dp(6)); visibility = View.GONE; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { val i = files.indexOfFirst { it.id == prefs.getString("plLast", "") }; if (i >= 0) playList(files, i) }
        }
        plHeader.addView(plResume, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 6))
        pane.addView(plHeader)
        // playlist bottom bar
        addRow = LinearLayout(this)
        addRow.addView(button(tr("＋ ADD", "＋ AGREGAR"), 12f) { pickFiles() }, lp(0, dp(42), 1.4f, 0, 4, 3))
        addRow.addView(button(tr("－ DEL", "－ QUITAR"), 12f) { delDialog() }, lp(0, dp(42), 1.4f, 3, 4, 3))
        shuffleBtn = button("🔀", 16f) { toggleShuffle() }
        addRow.addView(shuffleBtn, lp(0, dp(42), 1f, 3, 4, 3))
        repeatBtn = button("🔁", 16f) { cycleRepeat() }
        addRow.addView(repeatBtn, lp(0, dp(42), 1f, 3, 4, 3))
        addRow.addView(button("⋮", 18f) { plMenu() }, lp(0, dp(42), 0.8f, 3, 4))

        msg = tv("", 13f, th.mut).apply { gravity = Gravity.CENTER; setPadding(dp(10), dp(14), dp(10), dp(14)); visibility = View.GONE }
        pane.addView(msg)
        // small progress while new stations are being checked (in the background)
        verifyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(12), dp(4), dp(12), dp(8)) }
        verifyText = tv("", 12f, th.mut)
        verifyBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = StationDb.PER_RUN; progressTintList = android.content.res.ColorStateList.valueOf(th.led)
        }
        verifyBox.addView(verifyText)
        verifyBox.addView(verifyBar, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(6), 0f, 0, 4, 0, 0))
        pane.addView(verifyBox)
        if (VerifyState.running) verifyBox.visibility = View.VISIBLE

        eqPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        pane.addView(eqPane, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        treeRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
        treeInfo = tv("", 12f, th.mut)
        treeRow.addView(treeInfo, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        treeRow.addView(button(tr("+ DISCOVER", "+ DESCUBRIR"), 12f) { loadStations() }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), 0f, 6))
        pane.addView(treeRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 0, 0, 4))
        treeList = ListView(this).apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT); adapter = treeAdapter; visibility = View.GONE
        }
        pane.addView(treeList, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        listView = ListView(this).apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT); adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> playList(shown(), pos) }
        }
        pane.addView(listView, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        pane.addView(addRow)
        listView.setOnItemLongClickListener { _, _, pos, _ -> if (tab == 2) { songMenu(pos); true } else false }
        listPane = pane

        arrange(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        // Seasonal skins: snow, leaves, petals… drifting over the whole screen (both orientations).
        val frame = android.widget.FrameLayout(this)
        frame.addView(root)
        // The special skins (cassette, reel, robot…) get the decorations of the current season.
        val deco = th.deco.ifEmpty { if (skin != 0) THEMES[seasonTheme()].deco else "" }
        if (deco.isNotEmpty() && prefs.getBoolean("deco", true)) frame.addView(DecoView(this, deco))
        setContentView(frame)
        selectTab(0)
        styleRefresh()
    }

    /**
     * Turning the phone: Android itself turns the screen (following the phone's auto-rotate setting),
     * and the activity just re-arranges its blocks; nothing here forces an orientation, so the screen
     * can't keep flipping by itself. Portrait: one column. Landscape: the player on the left half,
     * the tabs and the station list on the right half.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        arrange(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    private fun arrange(land: Boolean) {
        if (landscape == land) return
        landscape = land
        for (v in listOf(headerBar, playerCard, tabsBar, listPane)) (v.parent as? ViewGroup)?.removeView(v)
        root.removeAllViews()
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        // The spectrum is lower in landscape so the whole player fits in the half screen.
        // Landscape: the player card fills the whole left half, and the spectrum grows to use the extra height.
        // (Only the default skin's display stretches; the other skins keep their own drawn shape.)
        val lcd = viz.parent as? LinearLayout
        val stretch = skin == 0 && lcd != null && lcd.parent === playerCard &&
            viz.layoutParams is LinearLayout.LayoutParams && lcd.layoutParams is LinearLayout.LayoutParams
        if (stretch) {
            viz.layoutParams = (viz.layoutParams as LinearLayout.LayoutParams).apply {
                height = if (land) 0 else dp(96); weight = if (land) 1f else 0f
            }
            viz.minimumHeight = dp(if (land) 56 else 0)
            lcd!!.layoutParams = (lcd.layoutParams as LinearLayout.LayoutParams).apply {
                height = if (land) 0 else ViewGroup.LayoutParams.WRAP_CONTENT; weight = if (land) 1f else 0f
            }
            song.maxLines = if (land) 1 else 2
        }
        if (!land) {
            root.orientation = LinearLayout.VERTICAL
            root.addView(headerBar)
            root.addView(playerCard, lp(match, wrap, 0f, 0, 6))
            root.addView(tabsBar, lp(match, wrap, 0f, 0, 8))
            root.addView(listPane, lp(match, 0, 1f))
        } else {
            root.orientation = LinearLayout.HORIZONTAL
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(headerBar)
            left.addView(playerCard, if (stretch) lp(match, 0, 1f, 0, 6) else lp(match, wrap, 0f, 0, 6))
            // Scrolls only if a very small screen can't fit it all.
            val leftScroll = android.widget.ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(left) }
            root.addView(leftScroll, lp(0, match, 1f, 0, 0, 4))
            val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            right.addView(tabsBar, lp(match, wrap))
            right.addView(listPane, lp(match, 0, 1f, 0, 4))
            root.addView(right, lp(0, match, 1f, 4))
        }
    }

    // ------------------------------------------------------------------ volume
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }
    private lateinit var volSeek: SeekBar
    private lateinit var volLabel: TextView
    private var volDragging = false

    private fun stepVolume(dir: Int) {
        audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
            if (dir > 0) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER, 0)
        syncVolume()
    }

    /** Keeps the bar in step with the phone's volume buttons too. */
    private fun syncVolume() {
        if (!::volSeek.isInitialized || volDragging) return
        val v = try { audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) } catch (t: Throwable) { return }
        if (volSeek.progress != v) volSeek.progress = v
        volLabel.text = "${v * 100 / volSeek.max.coerceAtLeast(1)}%"
    }

    // ------------------------------------------------------------------ "where is what's playing?"
    private var playingTab = 0

    /** Scrolls the list to the station that's playing (and, with switchTab, opens the tab it was started from). */
    private fun locate(switchTab: Boolean) {
        val id = controller?.currentMediaItem?.mediaId ?: run {
            if (switchTab) Toast.makeText(this, tr("Nothing is playing", "No se está reproduciendo nada"), Toast.LENGTH_SHORT).show()
            return
        }
        if (switchTab && tab != playingTab && (tab >= 4 || shown().none { it.id == id })) selectTab(playingTab)
        // The pin always finds what's playing, wherever you are: if it's a radio station that this list
        // isn't showing (you moved to another country, genre or search), jump to its own country and drop
        // the filters so it appears.
        if (switchTab && playingTab == 0 && tab == 0 && shown().none { it.id == id }) {
            val st = StationDb.all().firstOrNull { it.s.id == id }?.s
            if (st != null) {
                val key = QUICK.map { it.first }.firstOrNull { it.isNotEmpty() && matchesRegion(st, it) } ?: ""
                if (cc != key) { cc = key; prefs.edit().putString("cc", cc).apply() }
                if (genre != null) { genre = null; prefs.edit().putString("genre", "").apply() }
                if (search.text.isNotEmpty()) search.setText("")
                buildChips(); buildGenres(); showFromDb()
            }
        }
        if (tab == 5) {
            val i = treeAdapter.reveal(id)
            if (i >= 0) treeList.smoothScrollToPositionFromTop(i, dp(40), 250)
            return
        }
        if (tab >= 4) return
        val i = shown().indexOfFirst { it.id == id }
        if (i >= 0) { val at = i; ui.post { listView.smoothScrollToPositionFromTop(at, dp(40), 250) } }
        else if (switchTab) Toast.makeText(this, tr("This station isn't in this list", "Esta estación no está en esta lista"), Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ skins & themes
    /** The color theme picked in "Colors & seasonal themes" (-1 = by season). */
    private fun chosenColors(): Theme {
        val ti = prefs.getInt("theme", 0)
        return THEMES[(if (ti < 0) seasonTheme() else ti).coerceIn(0, THEMES.size - 1)]
    }

    private fun pickTheme() {
        val current = prefs.getInt("theme", 0)
        val season = THEMES[seasonTheme()]
        val decoOn = prefs.getBoolean("deco", true)
        val labels = ArrayList<String>()
        labels.add((if (current < 0) "✓ " else "") + tr("🗓 Auto: by season (now ${season.en})", "🗓 Auto: según la temporada (ahora ${season.name})"))
        THEMES.forEachIndexed { i, t ->
            val nm = if (es) t.name else t.en
            labels.add((if (current == i) "✓ " else "") + (if (t.deco.isNotEmpty()) "${t.deco.take(2)} " else "🎨 ") + nm)
        }
        labels.add(if (decoOn) tr("Turn off falling decorations", "Quitar las decoraciones que caen") else tr("Turn on falling decorations", "Poner las decoraciones que caen"))
        android.app.AlertDialog.Builder(this)
            .setTitle(tr("Skins & seasonal themes", "Skins y temas de temporada"))
            .setItems(labels.toTypedArray()) { _, w ->
                when {
                    w == 0 -> prefs.edit().putInt("theme", -1).apply()
                    w <= THEMES.size -> prefs.edit().putInt("theme", w - 1).apply()
                    else -> prefs.edit().putBoolean("deco", !decoOn).apply()
                }
                AppLog.i("skin", "colors -> ${prefs.getInt("theme", 0)} deco=${prefs.getBoolean("deco", true)}")
                switchSkin(0) // colors and seasonal themes go with the default skin
            }.show()
    }

    /** Driving mode: full-screen, huge song title, big buttons, screen stays on. */
    private fun openCar() {
        val d = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); setPadding(dp(16), dp(14), dp(16), dp(16)) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        carClock = tv(clockFmt.format(Date()), 30f, th.led, true).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
        top.addView(carClock, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(button(tr("✕ CLOSE", "✕ CERRAR"), 14f) { d.dismiss() }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(top)
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        carSong = tv("", 34f, th.led, true).apply { gravity = Gravity.CENTER; maxLines = 4; ellipsize = TextUtils.TruncateAt.END }
        carStation = tv("", 18f, th.mut).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        mid.addView(carSong); mid.addView(carStation)
        box.addView(mid, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val cv = VisualizerView(this).apply { color = th.led; mode = viz.mode; playing = viz.playing; setOnClickListener { cycleVis() } }
        vizViews.add(cv)
        box.addView(cv, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(110), 0f, 0, 0, 0, 10))
        val row = LinearLayout(this)
        row.addView(button("⏮", 34f) { stepStation(-1) }, lp(0, dp(84), 1f, 0, 0, 4))
        carPlay = button(if (controller?.isPlaying == true) "⏸" else "▶", 38f) { togglePlay() }.apply { setTextColor(th.led) }
        row.addView(carPlay, lp(0, dp(84), 1.4f, 4, 0, 4))
        row.addView(button("⏭", 34f) { stepStation(1) }, lp(0, dp(84), 1f, 4))
        box.addView(row)
        d.setContentView(box)
        d.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        d.setOnDismissListener { vizViews.remove(cv); car = null; carSong = null; carStation = null; carPlay = null; carClock = null }
        d.show(); car = d
        refreshPlayerUi()
    }

    private fun skinDialog() {
        val items = ArrayList<String>()
        for (s in Skins.all) items.add((if (skin == s.id) "● " else "○ ") + s.title(es))
        val colorsIdx = items.size
        items.add("🎨 " + tr("Colors & seasonal themes…", "Colores y temas de temporada…"))
        val logIdx = items.size
        items.add("🪵 " + tr("Logs", "Logs"))
        val logosIdx = items.size
        val lm = Logos.mode(this)
        items.add("🖼 " + tr("Station logos: ", "Logos de estaciones: ") + listOf(tr("Always", "Siempre"), tr("Wi-Fi only", "Solo Wi-Fi"), tr("Off", "Apagado"))[lm])
        val statsIdx = items.size
        items.add("📊 " + tr("Logo stats", "Estadísticas de logos"))
        val srcIdx = items.size
        items.add("ℹ️ " + tr("Station sources", "Fuentes de estaciones"))
        val photoIdx = items.size
        items.add("🖼 " + tr("Background photo for Silver / Storm / Neon skins…", "Foto de fondo para Plateado / Tormenta / Neón…"))
        android.app.AlertDialog.Builder(this).setTitle(tr("Skins", "Temas"))
            .setItems(items.toTypedArray()) { _, w ->
                when {
                    w < Skins.all.size -> {
                        val s = Skins.all[w]
                        if (s.id != skin) {
                            AppLog.i("skin", "switch ${Skins.byId(skin).title(false)} -> ${s.title(false)} (playing=${controller?.isPlaying})")
                            switchSkin(s.id)
                        }
                    }
                    w == colorsIdx -> pickTheme()
                    w == logIdx -> logDialog()
                    w == logosIdx -> logoModeDialog()
                    w == statsIdx -> logoStatsDialog()
                    w == srcIdx -> sourcesDialog()
                    w == photoIdx -> photoDialog()
                }
            }.setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    /** Main source (always on) + one switch per extra directory, with credits and how many saved stations each brought. */
    private fun sourcesDialog() {
        val all = StationDb.all()
        val names = arrayOf("🔒 Radio Browser — radio-browser.info\n" + tr("Main source, always on", "Fuente principal, siempre activa") + " · " +
            all.count { f -> Sources.all.none { it.owns(f.s) } } + tr(" saved", " guardadas")) +
            Sources.all.map { s -> s.title + "\n" + s.credit + " · " + all.count { s.owns(it.s) } + tr(" saved", " guardadas") }
        val checked = BooleanArray(names.size) { i -> i == 0 || Sources.enabled(prefs, Sources.all[i - 1]) }
        val dlg = android.app.AlertDialog.Builder(this).setTitle(tr("Station sources", "Fuentes de estaciones"))
            .setMultiChoiceItems(names, checked) { d, i, on ->
                if (i == 0) { (d as android.app.AlertDialog).listView.setItemChecked(0, true); return@setMultiChoiceItems } // main source can't be turned off
                val src = Sources.all[i - 1]
                prefs.edit().putBoolean("src_${src.id}", on).apply()
                if (on) prefs.edit().remove("${src.id}_${ccOf(cc)}").apply() // fetch it again on the next ↻
                AppLog.i("source", "${src.id} -> ${if (on) "on" else "off"}")
                showFromDb()
            }
            .setNegativeButton(tr("Close", "Cerrar"), null).create()
        dlg.show()
    }

    private fun logoModeDialog() {
        val names = arrayOf(tr("Always", "Siempre"), tr("Only on Wi-Fi (cached logos still show)", "Solo con Wi-Fi (los guardados se ven igual)"), tr("Off", "Apagado"))
        android.app.AlertDialog.Builder(this).setTitle(tr("Station logos", "Logos de estaciones"))
            .setSingleChoiceItems(names, Logos.mode(this)) { d, w ->
                prefs.edit().putInt("logos", w).apply(); AppLog.i("logos", "mode -> $w"); d.dismiss(); adapter.notifyDataSetChanged()
            }.setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    private fun logoStatsDialog() {
        val (n, size) = Logos.diskUsage(this)
        val withLogo = StationDb.all().count { it.s.logo.isNotEmpty() }
        val txt = tr("Since the app was opened:", "Desde que se abrió la app:") + "\n" + Logos.stats().replace(" · ", "\n") +
            "\n\n" + tr("Saved on the phone: $n logos, ${size / 1024} KB", "Guardados en el teléfono: $n logos, ${size / 1024} KB") +
            "\n" + tr("Stations with a logo link: $withLogo of ${StationDb.size()}", "Estaciones con logo: $withLogo de ${StationDb.size()}")
        AppLog.i("logos", "stats: " + Logos.stats() + " · disk=$n/${size / 1024}KB")
        android.app.AlertDialog.Builder(this).setTitle(tr("Logo stats", "Estadísticas de logos")).setMessage(txt)
            .setNeutralButton(tr("Clear saved logos", "Borrar logos guardados")) { _, _ -> Logos.clear(this); adapter.notifyDataSetChanged() }
            .setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    /** Saves the skin and rebuilds the screen. The recreate is posted after the visualizer is released so the old and new activity never fight over the audio session. */
    /** Your own picture behind the retro skins, tinted in the skin's colour (green for Neon grid). */
    private fun photoDialog() {
        val has = SkinPhoto.file(this).exists()
        val opts = if (has) arrayOf(tr("Choose another photo", "Elegir otra foto"), tr("Remove photo", "Quitar foto")) else arrayOf(tr("Choose a photo", "Elegir una foto"))
        android.app.AlertDialog.Builder(this).setTitle(tr("Skin background photo", "Foto de fondo del tema"))
            .setItems(opts) { _, w ->
                if (w == 0) {
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }
                    try { startActivityForResult(i, REQ_PHOTO) } catch (e: Exception) { Toast.makeText(this, tr("No file picker available", "No hay selector de archivos"), Toast.LENGTH_SHORT).show() }
                } else { SkinPhoto.clear(this); AppLog.i("skin", "background photo removed"); switchSkin(skin) }
            }.setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    private fun setSkinPhoto(u: Uri) {
        Thread {
            val ok = SkinPhoto.save(this, u)
            AppLog.i("skin", "background photo saved=$ok")
            ui.post {
                if (!ok) { Toast.makeText(this, tr("Could not read that picture", "No pude leer esa imagen"), Toast.LENGTH_SHORT).show(); return@post }
                if (skin !in 4..6) switchSkin(6) else switchSkin(skin) // show it right away (Neon grid if another skin was on)
            }
        }.start()
    }

    private fun switchSkin(id: Int) {
        prefs.edit().putInt("skin", id).commit()
        releaseViz()
        ui.removeCallbacks(ticker)
        ui.post { if (!isFinishing && !isDestroyed) recreate() }
    }

    private fun cycleVis() {
        val nm = (viz.mode + 1) % VisualizerView.NAMES.size
        for (v in vizViews) v.mode = nm
        prefs.edit().putInt("vis", nm).apply()
        Toast.makeText(this, "VIS: " + (if (es) VisualizerView.NAMES else VisualizerView.NAMES_EN)[viz.mode], Toast.LENGTH_SHORT).show()
    }

    private val QUICK get() = listOf(
        "US" to tr("🇺🇸 USA", "🇺🇸 EE.UU."), "AR" to "🇦🇷 Argentina", "UA" to tr("🇺🇦 Ukraine", "🇺🇦 Ucrania"),
        "MX" to tr("🇲🇽 Mexico", "🇲🇽 México"), "ES" to tr("🇪🇸 Spain", "🇪🇸 España"), "CA" to tr("🇨🇦 Canada", "🇨🇦 Canadá"),
        "AU" to "🇦🇺 Australia", "AR:Mendoza" to "🍇 Mendoza (AR)", "CA:Ontario" to "🍁 Ontario (CA)", "KR" to tr("🇰🇷 South Korea", "🇰🇷 Corea del Sur"), "" to tr("🌍 All", "🌍 Todo")
    )

    /** Second row of chips: pick a genre to list every station of it (worldwide, or inside the chosen country / region). */
    private fun buildGenres() {
        genreRow.removeAllViews()
        val all = listOf<Genre?>(null) + GENRES
        if (genre != null) scrollToChip(genreScroll, genreRow, all.indexOfFirst { it?.id == genre?.id }.coerceAtLeast(0))
        for (g in all) {
            val on = g?.id == genre?.id
            val label = if (g == null) tr("🎵 All genres", "🎵 Todos los géneros") else (if (es) g.es else g.en)
            genreRow.addView(tv(label, 12f, if (on) Color.WHITE else th.txt).apply {
                background = bg(if (on) th.led2 else th.lcd, 16, if (on) th.led else th.edge)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                setOnClickListener {
                    genre = g; prefs.edit().putString("genre", g?.id ?: "").apply(); buildGenres()
                    showFromDb()
                    AppLog.i("genre", "selected ${g?.id} region='$cc' known=${StationDb.countFor(cc, g)}")
                    autoFetch() // fetch that genre right away
                }
            }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 0, 6))
        }
    }

    private fun buildChips() {
        chipsRow.removeAllViews()
        if (genre == null) scrollToChip(chipsScroll, chipsRow, QUICK.indexOfFirst { it.first == cc }.coerceAtLeast(0))
        for ((code, name) in QUICK) {
            val on = code == cc
            val count = StationDb.countFor(code, null) // stations saved for this country (all genres)
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = bg(if (on) th.led2 else th.lcd, 16, if (on) th.led else th.edge)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                isClickable = true
                setOnClickListener {
                    cc = code; prefs.edit().putString("cc", cc).apply(); buildChips()
                    showFromDb()
                    autoFetch() // new region: fetch its first stations right away
                }
                addView(tv(name, 12f, if (on) Color.WHITE else th.txt))
                // station total under the name, in small type
                addView(tv(if (count > 0) count.toString() else "–", 9f, if (on) Color.WHITE else th.mut).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                })
            }
            chipsRow.addView(chip, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 0, 6))
        }
    }

    // ------------------------------------------------------------------ playlist (MP3 tab)
    private fun nextSeq(): Int { val n = prefs.getInt("plSeq", 0) + 1; prefs.edit().putInt("plSeq", n).apply(); return n }

    /** One playlist row: "  3. Title – Artist        3:34", the playing song highlighted with ▶. */
    private fun songRow(pos: Int, s: Station): View {
        val current = controller?.currentMediaItem?.mediaId == s.id
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8))
            background = bg(if (current) Color.argb(48, Color.red(th.led), Color.green(th.led), Color.blue(th.led)) else Color.TRANSPARENT, 6, if (current) th.led2 else Color.TRANSPARENT)
        }
        row.addView(tv(if (current) "▶" else "${pos + 1}.", 13f, if (current) th.led else th.mut, true).apply { typeface = Typeface.MONOSPACE; minWidth = dp(34) })
        val name = if (s.artist.isNotEmpty()) "${s.title} – ${s.artist}" else s.title
        row.addView(tv(name, 14f, if (current) th.led else th.txt, current).apply {
            isSingleLine = true
            if (current) { ellipsize = TextUtils.TruncateAt.MARQUEE; marqueeRepeatLimit = -1; isSelected = true } else ellipsize = TextUtils.TruncateAt.END
        }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 0, 0, 8))
        row.addView(tv(Tracks.dur(s.durMs), 13f, if (current) th.led else th.mut).apply { typeface = Typeface.MONOSPACE })
        return row
    }

    private fun updatePlHeader() {
        if (!::plInfo.isInitialized) return
        val total = files.sumOf { it.durMs.coerceAtLeast(0) }
        val n = files.size
        plInfo.text = "▤ " + tr("PLAYLIST", "LISTA") + " · $n " + tr(if (n == 1) "song" else "songs", if (n == 1) "canción" else "canciones") + (if (total > 0) " · " + Tracks.dur(total) else "")
        val last = files.firstOrNull { it.id == prefs.getString("plLast", "") }
        val playingSong = controller?.currentMediaItem?.localConfiguration?.uri?.scheme?.startsWith("http") == false && controller?.isPlaying == true
        if (last != null && !playingSong && prefs.getLong("plPos", 0) > 3000) {
            plResume.text = "▶ " + tr("Continue: ", "Continuar: ") + last.title + " · " + Tracks.dur(prefs.getLong("plPos", 0))
            plResume.visibility = View.VISIBLE
        } else plResume.visibility = View.GONE
    }

    private var tagsRunning = false
    /** Reads title / artist / length of the songs that don't have them yet (in the background). */
    private fun readTags() {
        if (tagsRunning || files.none { it.durMs == 0L }) return
        tagsRunning = true
        val todo = files.filter { it.durMs == 0L }
        Thread {
            val done = todo.map { Tracks.withTags(this, it) }.associateBy { it.id }
            runOnUiThread {
                tagsRunning = false
                if (isDestroyed) return@runOnUiThread
                files = files.map { done[it.id] ?: it }.toMutableList(); save("files", files)
                AppLog.i("playlist", "read tags of ${done.size} songs")
                if (tab == 2) { adapter.notifyDataSetChanged(); updatePlHeader() }
            }
        }.start()
    }

    private fun songsActive() = controller?.currentMediaItem?.localConfiguration?.uri?.scheme?.startsWith("http") == false

    private fun toggleShuffle() {
        val on = !prefs.getBoolean("plShuffle", false)
        prefs.edit().putBoolean("plShuffle", on).apply()
        if (songsActive()) controller?.shuffleModeEnabled = on
        styleModes()
        Toast.makeText(this, if (on) tr("Shuffle on", "Aleatorio activado") else tr("Shuffle off", "Aleatorio desactivado"), Toast.LENGTH_SHORT).show()
    }

    private fun cycleRepeat() {
        val m = when (prefs.getInt("plRepeat", Player.REPEAT_MODE_OFF)) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
        prefs.edit().putInt("plRepeat", m).apply()
        if (songsActive()) controller?.repeatMode = m
        styleModes()
        Toast.makeText(this, when (m) { Player.REPEAT_MODE_ALL -> tr("Repeat the whole list", "Repetir toda la lista"); Player.REPEAT_MODE_ONE -> tr("Repeat this song", "Repetir esta canción"); else -> tr("Repeat off", "Sin repetir") }, Toast.LENGTH_SHORT).show()
    }

    /** Shuffle / repeat buttons lit when on. */
    private fun styleModes() {
        val sh = prefs.getBoolean("plShuffle", false)
        val rp = prefs.getInt("plRepeat", Player.REPEAT_MODE_OFF)
        shuffleBtn.setTextColor(if (sh) th.led else th.mut); shuffleBtn.alpha = if (sh) 1f else 0.55f
        repeatBtn.text = if (rp == Player.REPEAT_MODE_ONE) "🔂" else "🔁"
        repeatBtn.setTextColor(if (rp != Player.REPEAT_MODE_OFF) th.led else th.mut); repeatBtn.alpha = if (rp != Player.REPEAT_MODE_OFF) 1f else 0.55f
    }

    private fun plChanged() { save("files", files); adapter.notifyDataSetChanged(); updatePlHeader(); if (files.isEmpty()) selectTab(2) }

    private fun songMenu(pos: Int) {
        val s = files.getOrNull(pos) ?: return
        val items = arrayOf(tr("▶ Play", "▶ Reproducir"), tr("⏭ Play next", "⏭ Reproducir a continuación"), tr("⬆ Move up", "⬆ Subir"), tr("⬇ Move down", "⬇ Bajar"),
            tr("ℹ Song info", "ℹ Información"), tr("✕ Remove from the list", "✕ Quitar de la lista"))
        android.app.AlertDialog.Builder(this).setTitle(s.title).setItems(items) { _, w ->
            when (w) {
                0 -> playList(files, pos)
                1 -> { // put it right after the song that's playing
                    val cur = files.indexOfFirst { it.id == controller?.currentMediaItem?.mediaId }
                    files.removeAt(pos)
                    val at = if (cur < 0) 0 else (if (cur >= pos) cur else cur + 1).coerceAtMost(files.size)
                    files.add(at, s); plChanged()
                    // the player's queue follows the new order (the song playing carries on where it is)
                    if (songsActive()) controller?.let { c -> startItems(c, files, files.indexOfFirst { it.id == c.currentMediaItem?.mediaId }.coerceAtLeast(0), emptyMap(), c.currentPosition) }
                    Toast.makeText(this, tr("Plays next", "Suena a continuación"), Toast.LENGTH_SHORT).show()
                }
                2 -> if (pos > 0) { files.removeAt(pos); files.add(pos - 1, s); plChanged() }
                3 -> if (pos < files.size - 1) { files.removeAt(pos); files.add(pos + 1, s); plChanged() }
                4 -> Thread { val t = Tracks.info(this, s); runOnUiThread { android.app.AlertDialog.Builder(this).setTitle(s.title).setMessage(t).setPositiveButton("OK", null).show() } }.start()
                5 -> { files.removeAt(pos); plChanged() }
            }
        }.setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    private fun delDialog() {
        if (files.isEmpty()) return
        android.app.AlertDialog.Builder(this).setTitle(tr("Remove songs", "Quitar canciones"))
            .setItems(arrayOf(tr("Remove one song… (or long-press it)", "Quitar una canción… (o mantenla presionada)"), tr("Remove songs whose file is gone", "Quitar canciones cuyo archivo ya no está"), tr("Clear the whole list", "Vaciar toda la lista"))) { _, w ->
                when (w) {
                    0 -> android.app.AlertDialog.Builder(this).setTitle(tr("Remove which song?", "¿Qué canción quito?"))
                        .setItems(files.mapIndexed { i, f -> "${i + 1}. ${f.title}" }.toTypedArray()) { _, i -> files.removeAt(i); plChanged() }.show()
                    1 -> Thread {
                        val gone = files.filter { !Tracks.exists(this, it) }.map { it.id }.toSet()
                        runOnUiThread { files.removeAll { it.id in gone }; plChanged(); Toast.makeText(this, tr("Removed ${gone.size}", "Quitadas ${gone.size}"), Toast.LENGTH_SHORT).show() }
                    }.start()
                    2 -> android.app.AlertDialog.Builder(this).setMessage(tr("Clear the whole list? (the files stay on your phone)", "¿Vaciar toda la lista? (los archivos quedan en tu teléfono)"))
                        .setPositiveButton(tr("Clear", "Vaciar")) { _, _ -> files.clear(); plChanged() }.setNegativeButton(tr("Cancel", "Cancelar"), null).show()
                }
            }.setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    private fun plNames(): List<String> = prefs.getString("plNames", "")!!.split('\n').filter { it.isNotEmpty() }

    private fun plMenu() {
        val items = arrayOf(tr("Sort by title", "Ordenar por título"), tr("Sort by artist", "Ordenar por artista"), tr("Sort by order added", "Ordenar por orden agregado"),
            tr("💾 Save this list as…", "💾 Guardar esta lista como…"), tr("📂 Open a saved list…", "📂 Abrir una lista guardada…"), tr("🗑 Delete a saved list…", "🗑 Borrar una lista guardada…"))
        android.app.AlertDialog.Builder(this).setTitle(tr("Playlist", "Lista")).setItems(items) { _, w ->
            when (w) {
                0 -> { files.sortBy { it.title.lowercase() }; plChanged() }
                1 -> { files.sortWith(compareBy({ it.artist.isEmpty() }, { it.artist.lowercase() }, { it.title.lowercase() })); plChanged() }
                2 -> { files.sortBy { it.pop }; plChanged() }
                3 -> {
                    val e = edit(tr("Name", "Nombre"))
                    android.app.AlertDialog.Builder(this).setTitle(tr("Save list as", "Guardar lista como")).setView(e)
                        .setPositiveButton(tr("Save", "Guardar")) { _, _ ->
                            val n = e.text.toString().trim().replace('\n', ' ')
                            if (n.isNotEmpty()) {
                                save("pl_$n", files)
                                prefs.edit().putString("plNames", (plNames().filter { it != n } + n).joinToString("\n")).apply()
                                Toast.makeText(this, tr("Saved “$n”", "Guardada “$n”"), Toast.LENGTH_SHORT).show()
                            }
                        }.setNegativeButton(tr("Cancel", "Cancelar"), null).show()
                }
                4, 5 -> {
                    val names = plNames()
                    if (names.isEmpty()) { Toast.makeText(this, tr("No saved lists yet", "Aún no hay listas guardadas"), Toast.LENGTH_SHORT).show(); return@setItems }
                    android.app.AlertDialog.Builder(this).setTitle(if (w == 4) tr("Open list", "Abrir lista") else tr("Delete list", "Borrar lista"))
                        .setItems(names.map { "$it (${load("pl_$it").size})" }.toTypedArray()) { _, i ->
                            val n = names[i]
                            if (w == 4) { files = load("pl_$n"); plChanged(); readTags() }
                            else { prefs.edit().remove("pl_$n").putString("plNames", names.filter { it != n }.joinToString("\n")).apply() }
                        }.show()
                }
            }
        }.setNegativeButton(tr("Close", "Cerrar"), null).show()
    }

    private fun selectTab(i: Int) {
        tab = i
        tabViews.forEachIndexed { k, t ->
            val on = k == i
            t.setTextColor(if (on) th.led else th.mut)
            t.background = bg(if (on) th.panel else th.lcd, 10, th.edge)
        }
        searchRow.visibility = if (i == 0) View.VISIBLE else View.GONE
        chipsScroll.visibility = if (i == 0) View.VISIBLE else View.GONE
        genreScroll.visibility = if (i == 0) View.VISIBLE else View.GONE
        updateFilterBar()
        urlForm.visibility = if (i == 3) View.VISIBLE else View.GONE
        addRow.visibility = if (i == 2) View.VISIBLE else View.GONE
        plHeader.visibility = if (i == 2) View.VISIBLE else View.GONE
        if (i == 2) { updatePlHeader(); styleModes(); readTags() }
        listView.visibility = if (i >= 4) View.GONE else View.VISIBLE
        treeRow.visibility = if (i == 5) View.VISIBLE else View.GONE
        treeList.visibility = if (i == 5) View.VISIBLE else View.GONE
        if (i == 5) treeAdapter.rebuild()
        eqPane.visibility = if (i == 4) View.VISIBLE else View.GONE
        msg.visibility = View.GONE
        if (i == 4) buildEq()
        if (i == 1 && favs.isEmpty()) { msg.visibility = View.VISIBLE; msg.text = tr("No favorites yet.\nTap ☆ on a station to save it.", "Aún no tienes favoritas.\nToca ☆ en una estación para guardarla.") }
        if (i == 2 && files.isEmpty()) { msg.visibility = View.VISIBLE; msg.text = tr("Tap ＋ ADD to add music from your phone.", "Toca ＋ AGREGAR para agregar música de tu teléfono.") }
        if (i == 3 && urls.isEmpty()) { msg.visibility = View.VISIBLE; msg.text = tr("Paste any stream URL (MP3, AAC, HLS) and save it.", "Pega la URL de cualquier stream (MP3, AAC, HLS) y guárdala.") }
        if (i == 0 && radio.isEmpty() && !loading) { msg.visibility = View.VISIBLE; msg.text = tr("Tap ↻ to discover stations.", "Toca ↻ para descubrir estaciones.") }
        adapter.notifyDataSetChanged()
    }

    private fun saveEq(e: android.media.audiofx.Equalizer) {
        val sb = StringBuilder()
        for (b in 0 until e.numberOfBands.toInt()) { if (b > 0) sb.append(','); sb.append(e.getBandLevel(b.toShort()).toInt()) }
        prefs.edit().putString("eqLv", sb.toString()).apply()
    }

    private fun buildEq() {
        eqPane.removeAllViews()
        val e = PlaybackService.equalizer
        if (e == null) {
            eqPane.addView(tv(tr("The equalizer turns on with audio.\nPlay a station or an MP3 and come back to this tab.", "El ecualizador se activa con el audio.\nPon una estación o un MP3 y vuelve a esta pestaña."), 14f, th.mut).apply { gravity = Gravity.CENTER; setPadding(dp(12), dp(24), dp(12), dp(12)) })
            eqPane.addView(button(tr("↻ RETRY", "↻ REINTENTAR"), 12f) { buildEq() }, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))
            return
        }
        val range = e.bandLevelRange
        val min = range[0].toInt(); val max = range[1].toInt()
        val on = prefs.getBoolean("eqOn", true)
        val head = LinearLayout(this)
        head.addView(button(if (on) "EQ: ON" else "EQ: OFF", 12f) {
            val n = !prefs.getBoolean("eqOn", true); prefs.edit().putBoolean("eqOn", n).apply(); e.enabled = n; buildEq()
        }, lp(0, dp(42), 1f, 0, 0, 3))
        val np = e.numberOfPresets.toInt()
        val pname = if (presetIdx in 0 until np) e.getPresetName(presetIdx.toShort()) else tr("Custom", "Personal")
        head.addView(button("PRESET: $pname", 12f) {
            if (np > 0) { presetIdx = (presetIdx + 1) % np; e.usePreset(presetIdx.toShort()); saveEq(e); buildEq() }
        }, lp(0, dp(42), 2f, 3, 0, 3))
        head.addView(button("RESET", 12f) {
            for (b in 0 until e.numberOfBands.toInt()) e.setBandLevel(b.toShort(), 0)
            presetIdx = -1; saveEq(e); buildEq()
        }, lp(0, dp(42), 1f, 3))
        eqPane.addView(head, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f, 0, 0, 0, 8))
        // HD Enhance (POC): optional layer on top of your current sound; OFF creates nothing (no perf impact).
        val hdOn = prefs.getBoolean("hdOn", false)
        eqPane.addView(button(if (hdOn) "✨ HD ENHANCE: ON" else "✨ HD ENHANCE: OFF", 13f) {
            val n = !prefs.getBoolean("hdOn", false); prefs.edit().putBoolean("hdOn", n).apply()
            val id = PlaybackService.audioSessionId
            Thread { PlaybackService.applyHd(id, n) }.start()   // build/tear down effects off the UI thread
            buildEq()
        }, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0f, 0, 0, 0, 4))
        eqPane.addView(tv(tr("Keeps your current sound and adds loudness, fuller bass, wider stereo and extra clarity. Turn off for the original.", "Mantiene tu sonido actual y agrega volumen, más graves, estéreo más amplio y más claridad. Apágalo para el original."), 11f, th.mut).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
        for (b in 0 until e.numberOfBands.toInt()) {
            val hz = e.getCenterFreq(b.toShort()) / 1000
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val label = tv(if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz", 12f, th.mut).apply { typeface = Typeface.MONOSPACE }
            val db = tv("%+.1f dB".format(e.getBandLevel(b.toShort()) / 100f), 12f, th.led).apply { typeface = Typeface.MONOSPACE; gravity = Gravity.END }
            val sb = SeekBar(this).apply {
                this.max = max - min; progress = e.getBandLevel(b.toShort()).toInt() - min
                progressTintList = ColorStateList.valueOf(th.led); thumbTintList = ColorStateList.valueOf(th.led)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        e.setBandLevel(b.toShort(), (p + min).toShort())
                        db.text = "%+.1f dB".format((p + min) / 100f)
                        presetIdx = -1
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) { saveEq(e) }
                })
            }
            row.addView(label, lp(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(sb, lp(0, dp(48), 1f))
            row.addView(db, lp(dp(70), ViewGroup.LayoutParams.WRAP_CONTENT))
            eqPane.addView(row)
        }
    }

    private fun addUrl(playNow: Boolean) {
        val u = uurl.text.toString().trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) { Toast.makeText(this, tr("The URL must start with http:// or https://", "La URL debe empezar con http:// o https://"), Toast.LENGTH_SHORT).show(); return }
        if (u.endsWith(".pls", true)) { Toast.makeText(this, tr("Use the direct stream URL (not .pls)", "Usa la URL directa del stream (no .pls)"), Toast.LENGTH_LONG).show(); return }
        val name = uname.text.toString().trim().ifEmpty { Uri.parse(u).host ?: "Stream" }
        val st = Station("u" + u.hashCode(), name, u, tr("My URL", "Mi URL"))
        if (urls.none { it.url == u } && !playNow) { urls.add(st); save("urls", urls); selectTab(3) }
        if (playNow) playList(listOf(st), 0)
    }

    // ------------------------------------------------------------------ list adapter
    inner class StationAdapter : BaseAdapter() {
        override fun getCount() = shown().size
        override fun getItem(position: Int) = shown()[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val s = shown()[position]
            if (tab == 2) return songRow(position, s)
            val row = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(9), dp(4), dp(9)) }
            val current = controller?.currentMediaItem?.mediaId == s.id
            row.background = bg(if (current) Color.argb(40, Color.red(th.led), Color.green(th.led), Color.blue(th.led)) else Color.TRANSPARENT, 8)
            // icon cell: the flag, replaced by the station logo when one loads (only for rows on screen)
            val cell = FrameLayout(this@MainActivity)
            val flagTv = tv(if (s.local) "🎵" else flag(s.cc), 22f).apply { gravity = Gravity.CENTER }
            cell.addView(flagTv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (!s.local && s.logo.isNotEmpty()) {
                val iv = ImageView(this@MainActivity).apply { scaleType = ImageView.ScaleType.FIT_CENTER; clipToOutline = true; background = bg(Color.WHITE, 6) }
                iv.visibility = View.GONE
                cell.addView(iv, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
                Logos.bind(this@MainActivity, s.logo, iv) { iv.visibility = View.VISIBLE; flagTv.visibility = View.INVISIBLE }
            }
            row.addView(cell, lp(dp(42), dp(38)))
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(s.title, 15f, if (current) th.led else th.txt).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
            val sub = (if (tab == 0 && isNewStation(s.id)) "🆕 " else "") + (if (s.country.isNotEmpty()) s.country else "") + (if (s.bitrate > 0) " · ${s.bitrate}k" else "") + (if (s.votes > 0) " · 👍${s.votes}" else "") + (if (s.tags.isNotEmpty()) " · ${s.tags}" else "")
            col.addView(tv(sub, 11f, th.mut).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
            row.addView(col, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val delTab = tab == 2 || tab == 3
            val act = tv(if (delTab) "✕" else if (isFav(s)) "★" else "☆", 22f, if (!delTab && isFav(s)) Color.parseColor("#FFCC33") else th.mut).apply {
                setPadding(dp(12), dp(4), dp(12), dp(4)); isFocusable = false
                setOnClickListener {
                    when (tab) {
                        2 -> { files.remove(s); save("files", files) }
                        3 -> { this@MainActivity.urls.remove(s); save("urls", this@MainActivity.urls) }
                        else -> { if (isFav(s)) favs.removeAll { it.id == s.id } else favs.add(s); save("favs", favs) }
                    }
                    selectTab(tab)
                }
            }
            row.addView(act)
            return row
        }
    }

    /** Country → genre → station tree of everything found so far (saved between runs). */
    inner class TreeAdapter : BaseAdapter() {
        inner class Row(val type: Int, val key: String, val label: String, val count: Int, val fresh: Int, val s: Station? = null, val list: List<Station> = emptyList(), val idx: Int = 0)
        private var rows = listOf<Row>()

        /** Opens the country and genre of a station in the tree; returns its row (or -1). */
        fun reveal(id: String): Int {
            val f = StationDb.all().firstOrNull { it.s.id == id } ?: return -1
            val ck = "c:" + (if (f.s.country.isNotEmpty()) f.s.country else "?")
            expanded.add(ck); expanded.add("$ck/g:${StationDb.genre(f.s)}")
            rebuild()
            return rows.indexOfFirst { it.key == "s:$id" }
        }

        fun rebuild() {
            val all = StationDb.all()
            val out = ArrayList<Row>()
            val byCountry = all.groupBy { if (it.s.country.isNotEmpty()) it.s.country else "?" }.entries.sortedByDescending { it.value.size }
            for ((country, fs) in byCountry) {
                val ck = "c:$country"
                val fresh = fs.count { lastRun > 0 && it.at >= lastRun }
                out.add(Row(0, ck, (fs.first().s.cc.takeIf { it.length == 2 }?.let { flag(it) } ?: "📻") + " " + country, fs.size, fresh))
                if (ck !in expanded) continue
                val byGenre = fs.groupBy { StationDb.genre(it.s) }.entries.sortedByDescending { it.value.size }
                for ((g, gs) in byGenre) {
                    val gk = "$ck/g:$g"
                    val gf = gs.count { lastRun > 0 && it.at >= lastRun }
                    out.add(Row(1, gk, g, gs.size, gf))
                    if (gk !in expanded) continue
                    // (each row used to re-scan every saved station: millions of steps once IPRD added thousands)
                    val byAt = gs.sortedByDescending { it.at }
                    val sorted = byAt.map { it.s }
                    byAt.forEachIndexed { i, f -> out.add(Row(2, "s:${f.s.id}", f.s.title, 0, if (lastRun > 0 && f.at >= lastRun) 1 else 0, f.s, sorted, i)) }
                }
            }
            rows = out
            treeInfo.text = tr("${all.size} stations · ${byCountry.size} countries", "${all.size} estaciones · ${byCountry.size} países") +
                (if (lastRun > 0) " · " + tr("${all.count { it.at >= lastRun }} new in last run", "${all.count { it.at >= lastRun }} nuevas en la última") else "")
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val r = rows[position]
            val row = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8 + r.type * 18), dp(9), dp(8), dp(9)) }
            if (r.type == 2) row.background = bg(Color.TRANSPARENT, 8)
            val arrow = if (r.type == 2) "♪" else if (r.key in expanded) "▾" else "▸"
            row.addView(tv(arrow, 16f, th.led, true), lp(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT))
            val label = tv(r.label, if (r.type == 0) 15f else 14f, if (r.type == 2) th.txt else th.led, r.type != 2).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
            row.addView(label, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (r.type < 2) row.addView(tv((if (r.fresh > 0) "🆕${r.fresh}  " else "") + r.count, 12f, th.mut))
            else {
                if (r.fresh > 0) row.addView(tv("🆕", 12f, th.mut))
                row.addView(tv(if (isFav(r.s!!)) "★" else "☆", 20f, if (isFav(r.s)) Color.parseColor("#FFCC33") else th.mut).apply {
                    setPadding(dp(12), dp(2), dp(8), dp(2)); isFocusable = false
                    setOnClickListener { val s = r.s; if (isFav(s)) favs.removeAll { it.id == s.id } else favs.add(s); save("favs", favs); notifyDataSetChanged() }
                })
            }
            row.setOnClickListener {
                if (r.type == 2) playList(r.list, r.idx)
                else { if (r.key in expanded) expanded.remove(r.key) else expanded.add(r.key); rebuild() }
            }
            return row
        }
    }
}
