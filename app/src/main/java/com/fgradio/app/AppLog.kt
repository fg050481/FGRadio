package com.fgradio.app

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tiny file logger. Everything goes to logcat AND to filesDir/fgradio.log (rotated at ~200 KB).
 * Also installs an uncaught-exception handler that writes the stack trace and flags the crash,
 * so the next launch can tell the user what happened and fall back to a safe skin.
 */
object AppLog {
    private const val MAX = 200_000L
    private var file: File? = null
    private var installed = false
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    @Synchronized fun init(c: Context, who: String) {
        if (file == null) file = File(c.applicationContext.filesDir, "fgradio.log")
        if (installed) { i("app", "$who attached (pid ${android.os.Process.myPid()})"); return }
        installed = true
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        val ctx = c.applicationContext
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                write("F", "CRASH", "uncaught in thread '${t.name}': ${Log.getStackTraceString(e)}")
                ctx.getSharedPreferences("fg", Context.MODE_PRIVATE).edit()
                    .putString("crash", (e.javaClass.simpleName + ": " + (e.message ?: "")).take(300))
                    .putLong("crashAt", System.currentTimeMillis()).commit()
            } catch (_: Throwable) { }
            prev?.uncaughtException(t, e)
        }
        val ver = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "?" }
        i("app", "=== $who started · FGRadio $ver · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
    }

    fun i(tag: String, msg: String) { Log.i("FG/$tag", msg); write("I", tag, msg) }
    fun w(tag: String, msg: String) { Log.w("FG/$tag", msg); write("W", tag, msg) }
    fun e(tag: String, msg: String, t: Throwable? = null) {
        val full = if (t == null) msg else msg + "\n" + Log.getStackTraceString(t)
        Log.e("FG/$tag", full); write("E", tag, full)
    }

    @Synchronized private fun write(level: String, tag: String, msg: String) {
        val f = file ?: return
        try {
            if (f.length() > MAX) { // keep the newest half
                val txt = f.readText(); f.writeText(txt.substring(txt.length / 2).substringAfter('\n'))
            }
            f.appendText("${fmt.format(Date())} $level/$tag  $msg\n")
        } catch (_: Throwable) { }
    }

    @Synchronized fun read(maxChars: Int = 60_000): String {
        val f = file ?: return ""
        return try { val t = f.readText(); if (t.length > maxChars) "…\n" + t.takeLast(maxChars) else t } catch (_: Throwable) { "" }
    }

    @Synchronized fun clear() { try { file?.writeText("") } catch (_: Throwable) { } }
}
