package com.fgradio.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Finds lyrics (time-synced when available) for the song that is playing, using the free lrclib.net database. */
object Lyrics {
    class Line(val ms: Long, val text: String)
    class Result(val lines: List<Line>, val synced: Boolean, val durationMs: Long)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "FGRadio/1.0 (Android)")
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (e: Exception) { null }

    fun parseLrc(s: String): List<Line> {
        val out = ArrayList<Line>()
        val stamp = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\]")
        for (raw in s.lines()) {
            val stamps = stamp.findAll(raw).toList()
            if (stamps.isEmpty()) continue
            val text = raw.substring(stamps.last().range.last + 1).trim()
            for (m in stamps) out.add(Line(((m.groupValues[1].toLong() * 60 + m.groupValues[2].toDouble()) * 1000).toLong(), text))
        }
        return out.sortedBy { it.ms }
    }

    private fun fromObj(o: JSONObject): Result? {
        if (o.optBoolean("instrumental")) return null
        val dur = (o.optDouble("duration", 0.0) * 1000).toLong()
        val synced = o.optString("syncedLyrics")
        if (synced.isNotBlank() && synced != "null") {
            val l = parseLrc(synced); if (l.size >= 3) return Result(l, true, dur)
        }
        val plain = o.optString("plainLyrics")
        if (plain.isNotBlank() && plain != "null") {
            val l = plain.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (l.size >= 3) return Result(l.mapIndexed { i, t -> Line(i.toLong(), t) }, false, dur)
        }
        return null
    }

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()

    fun fetch(artist: String, title: String): Result? {
        val t = title.replace(Regex("\\s*[\\(\\[][^)\\]]*[\\)\\]]"), "").trim().ifEmpty { title }
        if (artist.isNotBlank()) {
            get("https://lrclib.net/api/get?artist_name=${enc(artist)}&track_name=${enc(t)}")?.let { b ->
                try { fromObj(JSONObject(b))?.let { return it } } catch (e: Exception) { }
            }
        }
        val q = if (artist.isNotBlank()) "$artist $t" else t
        val body = get("https://lrclib.net/api/search?q=${enc(q)}") ?: return null
        try {
            val arr = JSONArray(body)
            val want = words(t)
            for (i in 0 until minOf(arr.length(), 8)) {
                val o = arr.getJSONObject(i)
                val got = words(o.optString("trackName"))
                if (want.isNotEmpty() && got.isNotEmpty() && want.intersect(got).size * 2 < want.size) continue
                if (artist.isNotBlank() && words(o.optString("artistName")).intersect(words(artist)).isEmpty()) continue
                fromObj(o)?.let { return it }
            }
        } catch (e: Exception) { }
        return null
    }
}
