package com.fgradio.app

import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Second station source: IPRD, the International Public Radio Directory (github.com/iprd-org/iprd, MIT licence,
 * © IPRD Contributors). One small playlist file per country (Argentina ~50 KB, Canada ~220 KB), read at most once a
 * day per country, merged into the saved stations (duplicates of radio-browser stream links are skipped there).
 * IPRD has no province field, so a province (Mendoza, Ontario) only gets the stations whose name names one of its towns.
 */
object Iprd {
    private val BASES = listOf(
        "https://iprd-org.github.io/iprd/site_data/by_country/",
        "https://raw.githubusercontent.com/iprd-org/iprd/main/docs/site_data/by_country/"
    )
    const val DAY_MS = 24L * 60 * 60 * 1000

    class Result(val stations: List<Station>, val ms: Long, val bytes: Int, val host: String)

    /** Downloads and parses the country's list, or null if no copy could be reached. */
    fun fetch(cc: String): Result? {
        val code = cc.lowercase(Locale.US)
        if (code.length != 2) return null
        for (base in BASES) {
            val t = System.currentTimeMillis()
            try {
                val con = URL(base + code + ".m3u").openConnection() as HttpURLConnection
                con.connectTimeout = 8000; con.readTimeout = 15000
                con.setRequestProperty("User-Agent", "FGRadio/1.0")
                if (con.responseCode == 404) return Result(emptyList(), System.currentTimeMillis() - t, 0, URL(base).host) // country not in IPRD
                if (con.responseCode != 200) continue
                val body = con.inputStream.bufferedReader().use { it.readText() }
                return Result(parse(body, cc.uppercase(Locale.US)), System.currentTimeMillis() - t, body.length, URL(base).host)
            } catch (e: Exception) { }
        }
        return null
    }

    /** #EXTINF:-1 tvg-logo="…" group-title="Pop;Hits",Name  +  next line = stream URL */
    fun parse(m3u: String, cc: String): List<Station> {
        val out = ArrayList<Station>()
        val country = Locale("", cc).getDisplayCountry(Locale.ENGLISH)
        var info: String? = null
        for (raw in m3u.lineSequence()) {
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
            out.add(Station("iprd-" + hash(line), name, line, country, cc, 0, tags, false, "", 0, logo))
        }
        return out
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
}
