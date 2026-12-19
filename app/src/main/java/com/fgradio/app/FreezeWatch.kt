package com.fgradio.app

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Finds freezes: a background thread checks every half second that the screen's thread still answers.
 * If it hasn't for 1.5 s, the log gets what that thread is busy with (and what the player's thread is doing),
 * so a "frozen" report shows the exact cause.
 */
object FreezeWatch {
    @Volatile private var lastPong = SystemClock.elapsedRealtime()
    @Volatile private var started = false
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        if (started) return
        started = true
        Thread({
            var reported = false
            while (true) {
                main.post { lastPong = SystemClock.elapsedRealtime() }
                try { Thread.sleep(500) } catch (e: InterruptedException) { return@Thread }
                val late = SystemClock.elapsedRealtime() - lastPong
                if (late > 1_500 && !reported) {
                    reported = true
                    AppLog.w("freeze", "screen thread stuck for ${late} ms:\n" + stack(Looper.getMainLooper().thread))
                } else if (late < 600 && reported) {
                    reported = false
                    AppLog.w("freeze", "screen thread free again")
                }
            }
        }, "fg-freeze-watch").apply { isDaemon = true }.start()
    }

    /** What the player's own threads are doing right now (used when the player stops answering). */
    fun playerThreads(): String = Thread.getAllStackTraces().filterKeys { it.name.startsWith("ExoPlayer") || it.name.contains("Loader") }
        .entries.joinToString("\n") { (t, st) -> "[${t.name} ${t.state}]\n" + st.take(14).joinToString("\n") { "    at $it" } }

    fun stack(t: Thread): String = t.stackTrace.take(25).joinToString("\n") { "    at $it" }
}
