package com.fgradio.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.TimeUnit

/** On-device translation to English (ML Kit; each language model downloads once, ~30 MB). */
object Trans {
    private val clients = HashMap<String, Translator>()
    @Volatile var downloading = ""

    /** [src] is a BCP-47 tag ("es", "es-MX"...). Calls back on the main thread with English text, or null if it failed. */
    fun toEnglish(text: String, src: String, cb: (String?) -> Unit) {
        val code = TranslateLanguage.fromLanguageTag(src.substringBefore('-')) ?: return cb(null)
        if (code == TranslateLanguage.ENGLISH) return cb(text)
        try {
            val t = synchronized(clients) {
                clients.getOrPut(code) {
                    Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(code).setTargetLanguage(TranslateLanguage.ENGLISH).build())
                }
            }
            downloading = code
            t.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener {
                    if (downloading == code) downloading = ""
                    t.translate(text).addOnSuccessListener { cb(it) }.addOnFailureListener { cb(null) }
                }
                .addOnFailureListener { cb(null) }
        } catch (e: Throwable) { cb(null) }
    }

    fun detect(text: String, cb: (String) -> Unit) {
        try {
            LanguageIdentification.getClient().identifyLanguage(text)
                .addOnSuccessListener { cb(it) }.addOnFailureListener { cb("und") }
        } catch (e: Throwable) { cb("und") }
    }
}

/**
 * Captions in English over the visualizer:
 *  - songs: lyrics (synced when lrclib has them), translated to English if they are in another language;
 *  - talking / no lyrics found: the radio audio is recognized (speech-to-text) and translated to English.
 */
class Captions(private val act: Activity, private val prefs: android.content.SharedPreferences, private val tr: (String, String) -> String) {

    private val ui = Handler(Looper.getMainLooper())
    var enabled = prefs.getBoolean("cc_on", true)
    private var speechLang = prefs.getString("cc_lang", "auto") ?: "auto"

    lateinit var text: TextView
    lateinit var controls: LinearLayout
    private lateinit var ccBtn: TextView
    private lateinit var langBtn: TextView
    private lateinit var backBtn: TextView
    private lateinit var fwdBtn: TextView
    /** extra display (driving mode) */
    var mirror: ((CharSequence) -> Unit)? = null

    private var mode = 0 // 0 idle, 1 lyrics, 2 speech
    private var lastKey = ""
    private var gen = 0
    private var lyrics: Lyrics.Result? = null
    private var english: Array<String?> = arrayOfNulls(0)
    private var songStart = 0L
    private var offsetMs = 0L
    private var localPos: (() -> Long)? = null
    private var stationCc = ""
    private var speech: SpeechRunner? = null

    // last args, to re-run when toggled
    private var aArtist = ""; private var aTitle = ""; private var aLocal = false

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), act.resources.displayMetrics).toInt()

    fun buildOverlay(th: Theme, vizView: android.view.View, height: Int): FrameLayout {
        val f = FrameLayout(act)
        f.addView(vizView, FrameLayout.LayoutParams(-1, -1))
        text = TextView(act).apply {
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; maxLines = 3; setPadding(dp(8), 0, dp(8), dp(4))
            setShadowLayer(8f, 0f, 0f, Color.BLACK) // readable on any visual without a background box
        }
        f.addView(text, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        controls = LinearLayout(act).apply { gravity = Gravity.END }
        fun chip(t: String, onClick: () -> Unit) = TextView(act).apply {
            this.text = t; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f); typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(7), dp(3), dp(7), dp(3)); isClickable = true
            background = GradientDrawable().apply { setColor(Color.argb(120, 0, 0, 0)); cornerRadius = dp(8).toFloat(); setStroke(dp(1), th.edge) }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) }
        }
        backBtn = chip("−2s") { offsetMs -= 2000 }
        fwdBtn = chip("+2s") { offsetMs += 2000 }
        langBtn = chip("") { cycleLang() }
        ccBtn = chip("CC") { toggle(!enabled) }
        controls.addView(backBtn); controls.addView(fwdBtn); controls.addView(langBtn); controls.addView(ccBtn)
        f.addView(controls, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(2), dp(4), 0) })
        refreshChips()
        ui.post(ticker)
        return f
    }

    private val LANGS = listOf("auto", "en-US", "es-MX", "fr-FR", "de-DE", "it-IT", "pt-BR", "ru-RU", "ja-JP", "ko-KR", "ar-SA", "tr-TR")

    private fun cycleLang() {
        speechLang = LANGS[(LANGS.indexOf(speechLang) + 1) % LANGS.size]
        prefs.edit().putString("cc_lang", speechLang).apply()
        refreshChips()
        if (mode == 2) { stopSpeech(); startSpeech() }
    }

    private fun effectiveLang(): String {
        if (speechLang != "auto") return speechLang
        return when (stationCc.uppercase()) {
            "ES" -> "es-ES"
            "MX", "AR", "CO", "CL", "PE", "VE", "EC", "UY", "BO", "PY", "CR", "PA", "DO", "GT", "HN", "SV", "NI", "CU", "PR" -> "es-MX"
            "FR", "BE", "LU", "MC" -> "fr-FR"
            "DE", "AT", "CH" -> "de-DE"
            "IT" -> "it-IT"
            "PT" -> "pt-PT"
            "BR" -> "pt-BR"
            "RU" -> "ru-RU"
            "JP" -> "ja-JP"
            "KR" -> "ko-KR"
            "TR" -> "tr-TR"
            "SA", "AE", "EG", "MA", "DZ", "TN", "IQ", "JO", "LB" -> "ar-SA"
            else -> "en-US"
        }
    }

    private fun refreshChips() {
        ccBtn.alpha = if (enabled) 1f else 0.55f
        ccBtn.text = if (enabled) "CC ●" else "CC"
        langBtn.visibility = if (enabled) android.view.View.VISIBLE else android.view.View.GONE
        langBtn.text = if (speechLang == "auto") "AUTO→EN" else speechLang.substringBefore('-').uppercase() + "→EN"
        val adj = enabled && mode == 1 && lyrics?.synced == true && localPos == null
        backBtn.visibility = if (adj) android.view.View.VISIBLE else android.view.View.GONE
        fwdBtn.visibility = backBtn.visibility
    }

    fun toggle(on: Boolean) {
        enabled = on; prefs.edit().putBoolean("cc_on", on).apply()
        if (!on) { gen++; stopSpeech(); mode = 0; lyrics = null; show("") }
        else { lastKey = ""; onTrack(aArtist, aTitle, aLocal, stationCc, localPos) }
        refreshChips()
    }

    /** Called whenever the player state/metadata changes; does real work only when the song/station changed. */
    fun onTrack(artist: String, title: String, local: Boolean, cc: String, pos: (() -> Long)?) {
        aArtist = artist; aTitle = title; aLocal = local; stationCc = cc; localPos = pos
        val key = "$artist|$title|$local|$cc"
        if (key == lastKey) return
        lastKey = key
        gen++; val my = gen
        stopSpeech(); mode = 0; lyrics = null; english = arrayOfNulls(0); offsetMs = 0; show("")
        songStart = SystemClock.elapsedRealtime()
        refreshChips()
        if (!enabled) return
        if (title.isBlank()) { if (!local) startSpeech(); return }
        Thread {
            val r = Lyrics.fetch(artist, title)
            ui.post {
                if (my != gen) return@post
                if (r != null) startLyrics(r, my) else if (!local) startSpeech() else show("")
            }
        }.start()
    }

    // ------------------------------------------------------------ lyrics
    private fun startLyrics(r: Lyrics.Result, my: Int) {
        lyrics = r; mode = 1; english = arrayOfNulls(r.lines.size); refreshChips()
        val sample = r.lines.take(30).joinToString(" ") { it.text }
        Trans.detect(sample) { lang ->
            if (my != gen || lang == "en" || lang == "und") return@detect
            fun step(i: Int) {
                if (my != gen || i >= r.lines.size) return
                val t = r.lines[i].text
                if (t.isBlank()) { english[i] = ""; step(i + 1); return }
                Trans.toEnglish(t, lang) { out -> if (my == gen) { english[i] = out; step(i + 1) } }
            }
            step(0)
        }
    }

    private fun lineAt(i: Int): String {
        val r = lyrics ?: return ""
        if (i < 0 || i >= r.lines.size) return ""
        return english.getOrNull(i) ?: r.lines[i].text
    }

    private val ticker = object : Runnable {
        override fun run() {
            try { tick() } catch (e: Exception) { }
            ui.postDelayed(this, 250)
        }
    }

    private fun tick() {
        if (!enabled) return
        if (mode == 1) {
            val r = lyrics ?: return
            val elapsed = (localPos?.invoke() ?: (SystemClock.elapsedRealtime() - songStart + offsetMs))
            var idx = -1
            if (r.synced) { for (i in r.lines.indices) { if (r.lines[i].ms <= elapsed) idx = i else break } }
            else if (r.durationMs > 0) idx = ((elapsed.toDouble() / r.durationMs) * r.lines.size).toInt().coerceIn(0, r.lines.size - 1)
            val sb = SpannableStringBuilder()
            val cur = lineAt(idx).ifBlank { if (idx >= 0) "♪" else "" }
            sb.append(cur)
            val nxt = lineAt(idx + 1)
            if (nxt.isNotBlank()) { val st = sb.length + 1; sb.append("\n").append(nxt); sb.setSpan(ForegroundColorSpan(Color.argb(150, 255, 255, 255)), st, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
            show(sb)
        }
    }

    private var shown: CharSequence = ""
    private fun show(s: CharSequence) {
        if (s.toString() == shown.toString()) return
        shown = s; text.text = s; mirror?.invoke(s)
    }

    // ------------------------------------------------------------ speech
    private val finals = ArrayList<String>()
    private var partial = ""
    private var xlatBusy = false
    private var xlatPending: String? = null
    private var xlatSrc = ""
    private var xlatOut = ""

    private fun startSpeech() {
        mode = 2; refreshChips()
        finals.clear(); partial = ""; xlatOut = ""; xlatPending = null
        if (!SpeechRecognizer.isRecognitionAvailable(act)) { show(tr("No speech recognizer installed on this phone (install / enable the Google app).", "Este teléfono no tiene reconocimiento de voz (instala o activa la app de Google).")); return }
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { show(tr("Allow the microphone permission to caption speech.", "Permite el micrófono para subtitular voz.")); return }
        val lang = effectiveLang()
        show(if (Build.VERSION.SDK_INT >= 33) tr("Listening… ($lang)", "Escuchando… ($lang)") else tr("Listening through the microphone… ($lang)", "Escuchando por el micrófono… ($lang)"))
        speech = SpeechRunner(lang).also { it.start() }
    }

    private fun stopSpeech() { speech?.stop(); speech = null; AudioTap.enabled = false; AudioTap.clear() }

    fun onDestroy() { ui.removeCallbacksAndMessages(null); stopSpeech() }

    private fun showSpeech() {
        val src = (finals.takeLast(2) + (if (partial.isNotBlank()) listOf(partial) else emptyList())).joinToString(" ").trim()
        if (src.isEmpty()) return
        val lang = speech?.lang ?: "en-US"
        if (lang.startsWith("en")) { show(src.takeLast(160)); return }
        xlatSrc = lang
        xlatPending = src
        pumpTranslate()
    }

    private fun pumpTranslate() {
        if (xlatBusy) return
        val s = xlatPending ?: return
        xlatPending = null; xlatBusy = true
        val my = gen
        Trans.toEnglish(s, xlatSrc) { out ->
            xlatBusy = false
            if (my == gen && mode == 2) {
                if (out != null) { xlatOut = out; show(out.takeLast(160)) }
                else show(if (Trans.downloading.isNotEmpty()) tr("Downloading translation model…", "Descargando modelo de traducción…") else tr("(translation unavailable) ", "(traducción no disponible) ") + s.takeLast(100))
            }
            if (xlatPending != null) pumpTranslate()
        }
    }

    /** Feeds the playing audio to Android's speech recognizer (API 33 "audio source") and keeps it running. */
    private inner class SpeechRunner(val lang: String) {
        private var rec: SpeechRecognizer? = null
        private var running = false
        private var writerAlive = false
        private var failures = 0

        fun start() { running = true; begin() }

        fun stop() {
            running = false; writerAlive = false
            try { rec?.cancel(); rec?.destroy() } catch (e: Exception) { }
            rec = null
        }

        private fun begin() {
            if (!running) return
            AudioTap.clear(); AudioTap.enabled = true
            try {
                val pipe = ParcelFileDescriptor.createPipe()
                val readFd = pipe[0]; val writeFd = pipe[1]
                val r = if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(act)) SpeechRecognizer.createOnDeviceSpeechRecognizer(act)
                else SpeechRecognizer.createSpeechRecognizer(act)
                rec = r
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    if (Build.VERSION.SDK_INT >= 33) {
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, true)
                    }
                }
                writerAlive = Build.VERSION.SDK_INT >= 33 // older Android: the recognizer listens to the microphone instead
                if (!writerAlive) { try { readFd.close(); writeFd.close() } catch (e: Exception) { } }
                if (writerAlive) Thread {
                    val os = ParcelFileDescriptor.AutoCloseOutputStream(writeFd)
                    try {
                        while (writerAlive && running) {
                            val b = AudioTap.queue.poll(300, TimeUnit.MILLISECONDS) ?: continue
                            os.write(b)
                        }
                    } catch (e: Exception) { } finally { try { os.close() } catch (e: Exception) { } }
                }.start()
                r.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { failures = 0 }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onPartialResults(partialResults: Bundle?) {
                        val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                        partial = t; showSpeech()
                    }
                    override fun onSegmentResults(segmentResults: Bundle) { final(segmentResults) }
                    override fun onEndOfSegmentedSession() { again(150) }
                    override fun onResults(results: Bundle?) { if (results != null) final(results); again(150) }
                    override fun onError(error: Int) {
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> again(100)
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                                show(tr("Downloading the speech model for $lang… (needs internet)", "Descargando el modelo de voz para $lang… (requiere internet)"))
                                try { if (Build.VERSION.SDK_INT >= 33) rec?.triggerModelDownload(intent) } catch (e: Exception) { }
                                again(15000)
                            }
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { show(tr("Microphone permission is needed for captions.", "Se necesita el permiso de micrófono para los subtítulos.")); }
                            else -> {
                                failures++
                                if (failures >= 4) show(tr("Speech recognition unavailable on this phone (error $error).", "Reconocimiento de voz no disponible en este teléfono (error $error)."))
                                again(minOf(1500L * failures, 8000L))
                            }
                        }
                    }
                })
                r.startListening(intent)
            } catch (e: Throwable) {
                failures++
                show(tr("Speech recognition could not start on this phone.", "No se pudo iniciar el reconocimiento de voz en este teléfono."))
                again(8000)
            }
        }

        private fun final(b: Bundle) {
            val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
            if (t.isBlank()) return
            finals.add(t); if (finals.size > 6) finals.removeAt(0)
            partial = ""; showSpeech()
        }

        private fun again(delay: Long) {
            if (!running) return
            writerAlive = false
            try { rec?.destroy() } catch (e: Exception) { }
            rec = null
            ui.postDelayed({ if (running) begin() }, delay)
        }
    }
}
