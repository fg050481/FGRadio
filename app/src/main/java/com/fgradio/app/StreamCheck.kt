package com.fgradio.app

import java.net.HttpURLConnection
import java.net.URL

/**
 * Quick "does this stream really answer with audio?" test, run before a new station is added.
 * Connects (5 s), follows redirects (also http <-> https), and accepts:
 *  - an audio answer (audio/…, ogg, aac, mpeg, octet-stream, MPEG-TS) that delivers at least 2 KB within the time limit,
 *  - an HLS playlist (#EXTM3U) or a PLS/M3U playlist (File1= / a http line).
 * Anything else (errors, HTML pages, nothing arriving) = dead.
 */
object StreamCheck {
    class Result(val ok: Boolean, val why: String, val ms: Long)

    fun check(url: String): Result {
        val t = System.currentTimeMillis()
        fun done(ok: Boolean, why: String) = Result(ok, why, System.currentTimeMillis() - t)
        var u = url
        try {
            repeat(4) {
                val con = URL(u).openConnection() as HttpURLConnection
                con.connectTimeout = 5000; con.readTimeout = 5000; con.instanceFollowRedirects = false
                con.setRequestProperty("User-Agent", "FGRadio/1.0")
                con.setRequestProperty("Icy-MetaData", "0")
                try {
                    val code = con.responseCode
                    if (code in 300..399) { u = URL(URL(u), con.getHeaderField("Location") ?: return done(false, "redirect without target")).toString(); return@repeat }
                    if (code != 200) return done(false, "HTTP $code")
                    val type = (con.contentType ?: "").lowercase()
                    if (type.startsWith("text/html")) return done(false, "web page, not a stream")
                    val buf = ByteArray(4096); var got = 0
                    con.inputStream.use { inp ->
                        while (got < 2048) { val n = inp.read(buf, got, buf.size - got); if (n < 0) break; got += n }
                    }
                    val head = String(buf, 0, minOf(got, 512), Charsets.ISO_8859_1)
                    if (head.startsWith("#EXTM3U") || head.contains("[playlist]", true) || head.contains("File1=", true)) return done(true, "playlist")
                    if (got >= 2048) return done(true, type.ifEmpty { "audio" })
                    return done(false, "no audio data ($got bytes)")
                } finally { con.disconnect() }
            }
            return done(false, "too many redirects")
        } catch (e: java.net.SocketTimeoutException) {
            return done(false, "timeout")
        } catch (e: Exception) {
            return done(false, e.javaClass.simpleName)
        }
    }
}
