package com.fgradio.app

import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Extra station directories that complement the main one (radio-browser, always on).
 * Each one is read per country, at most once a day, AFTER radio-browser, so a stream radio-browser already has is skipped.
 * Each can be switched off (🎨 → Station sources): it is no longer downloaded and its stations are hidden.
 * To add a directory: write one more ExtraSource and put it in [all].
 */
abstract class ExtraSource(val id: String, val title: String, val credit: String) {
    /** Station ids from this source start with "$id-". */
    fun owns(s: Station) = s.id.startsWith("$id-")
    /** Links to try in order for a country ([cc] = upper-case ISO code). */
    abstract fun urls(cc: String): List<String>
    abstract fun parse(body: String, cc: String): List<Station>

    protected fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    protected fun countryName(cc: String) = Locale("", cc).getDisplayCountry(Locale.ENGLISH)
}

/** IPRD, International Public Radio Directory: ~24,700 stations, one M3U per country, logos, no province. */
object IprdSource : ExtraSource("iprd", "IPRD — International Public Radio Directory",
    "github.com/iprd-org/iprd · MIT License, © IPRD Contributors") {
    override fun urls(cc: String) = listOf(
        "https://iprd-org.github.io/iprd/site_data/by_country/${cc.lowercase(Locale.US)}.m3u",
        "https://raw.githubusercontent.com/iprd-org/iprd/main/docs/site_data/by_country/${cc.lowercase(Locale.US)}.m3u")

    /** #EXTINF:-1 tvg-logo="…" group-title="Pop;Hits",Name  +  next line = stream URL */
    override fun parse(body: String, cc: String): List<Station> {
        val out = ArrayList<Station>()
        val country = countryName(cc)
        var info: String? = null
        for (raw in body.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF")) { info = line; continue }
            if (line.isEmpty() || line.startsWith("#")) continue
            val inf = info ?: continue
            info = null
            if (!line.startsWith("http")) continue
            val name = inf.substringAfterLast("\",", inf.substringAfter(",")).trim()
            if (name.isEmpty()) continue
            val logo = Regex("tvg-logo=\"([^\"]*)\"").find(inf)?.groupValues?.get(1)?.takeIf { it.startsWith("http") } ?: ""
            val tags = (Regex("group-title=\"([^\"]*)\"").find(inf)?.groupValues?.get(1) ?: "")
                .split(";").map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.take(8).joinToString(", ")
            out.add(Station("$id-" + hash(line), name, line, country, cc, 0, tags, false, "", 0, logo))
        }
        return out
    }
}

/** Verified Radio Streams: ~7,700 streams checked to really play audio, one JSON per country, with province and votes. */
object VerifiedSource : ExtraSource("vrs", "Verified Radio Streams",
    "github.com/eyalev/verified-radio-streams · CC0 (public domain)") {
    override fun urls(cc: String) = listOf("https://raw.githubusercontent.com/eyalev/verified-radio-streams/main/stations/$cc.json")

    override fun parse(body: String, cc: String): List<Station> {
        val out = ArrayList<Station>()
        val arr = JSONObject(body).optJSONArray("stations") ?: return out
        val country = countryName(cc)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val stream = o.optString("stream")
            val name = o.optString("name").trim()
            if (!stream.startsWith("http") || name.isEmpty()) continue
            val g = o.optJSONArray("genre")
            val tags = (0 until (g?.length() ?: 0)).map { g!!.optString(it).lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.take(8).joinToString(", ")
            out.add(Station("$id-" + hash(stream), name, stream, country, cc, o.optInt("bitrate"), tags, false,
                o.optString("state").let { if (it == "null") "" else it.trim() }, o.optInt("votes").coerceIn(0, 999),
                votes = o.optInt("votes").coerceAtLeast(0)))
        }
        return out
    }
}

object Sources {
    val all: List<ExtraSource> = listOf(IprdSource, VerifiedSource)
    const val DAY_MS = 24L * 60 * 60 * 1000

    fun enabled(p: SharedPreferences, s: ExtraSource) = p.getBoolean("src_${s.id}", true)
    /** False for a station that came only from a source that is switched off. */
    fun visible(p: SharedPreferences, st: Station) = all.none { it.owns(st) && !enabled(p, it) }

    class Result(val stations: List<Station>, val ms: Long, val bytes: Int, val host: String)

    /** Downloads one country's list (the first copy that answers), or null if none could be reached. A missing country = empty list. */
    fun fetch(src: ExtraSource, cc: String): Result? {
        for (u in src.urls(cc.uppercase(Locale.US))) {
            val t = System.currentTimeMillis()
            try {
                val con = URL(u).openConnection() as HttpURLConnection
                con.connectTimeout = 8000; con.readTimeout = 15000
                con.setRequestProperty("User-Agent", "FGRadio/1.0")
                if (con.responseCode == 404) return Result(emptyList(), System.currentTimeMillis() - t, 0, URL(u).host)
                if (con.responseCode != 200) continue
                val body = con.inputStream.bufferedReader().use { it.readText() }
                return Result(src.parse(body, cc.uppercase(Locale.US)), System.currentTimeMillis() - t, body.length, URL(u).host)
            } catch (e: Exception) { }
        }
        return null
    }
}
