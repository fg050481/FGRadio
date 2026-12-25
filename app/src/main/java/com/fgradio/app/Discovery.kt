package com.fgradio.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Every station ever found is kept here (file in app storage). Each discovery run only ADDS new ones. */
object StationDb {
    class Found(val s: Station, val at: Long)

    private val map = LinkedHashMap<String, Found>()
    private val urls = HashSet<String>()
    private var loaded = false

    /** Found but not added yet: each ↻ adds at most [PER_RUN]; the rest waits here for the next ↻ (saved too). */
    private val pending = LinkedHashMap<String, Station>()
    const val PER_RUN = 50

    private fun file(c: Context) = File(c.filesDir, "found_stations.json")
    private fun pendingFile(c: Context) = File(c.filesDir, "pending_stations.json")
    /** Stream links that failed the check: not offered again for 30 days (link -> when). */
    private val rejected = HashMap<String, Long>()
    private const val REJECT_MS = 30L * 24 * 60 * 60 * 1000
    private fun rejectedFile(c: Context) = File(c.filesDir, "rejected_streams.json")
    private fun normUrl(u: String) = u.lowercase().removePrefix("https://").removePrefix("http://").trimEnd('/')

    @Synchronized fun load(c: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = file(c); if (!f.exists()) return
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val s = Station.from(o)
                if (s.id.isEmpty() || s.url.isEmpty()) continue
                map[s.id] = Found(s, o.optLong("at")); urls.add(normUrl(s.url))
            }
        } catch (e: Exception) { }
        try {
            val f = pendingFile(c)
            if (f.exists()) { val arr = JSONArray(f.readText()); for (i in 0 until arr.length()) Station.from(arr.getJSONObject(i)).let { if (it.id.isNotEmpty()) pending[it.id] = it } }
        } catch (e: Exception) { }
        try {
            val f = rejectedFile(c); val now = System.currentTimeMillis()
            if (f.exists()) { val o = JSONObject(f.readText()); for (k in o.keys()) o.optLong(k).let { if (now - it < REJECT_MS) rejected[k] = it } }
        } catch (e: Exception) { }
    }

    /** Copies the list under the lock, then writes it without holding the lock (the screen reads the list meanwhile). */
    fun save(c: Context) {
        val snapshot = synchronized(this) { map.values.toList() }
        val waiting = synchronized(this) { pending.values.toList() }
        val dead = synchronized(this) { HashMap(rejected) }
        try { val o = JSONObject(); for ((k, v) in dead) o.put(k, v); File(c.filesDir, "rejected_streams.tmp").apply { writeText(o.toString()); renameTo(rejectedFile(c)) } } catch (e: Exception) { }
        try {
            val pa = JSONArray(); for (st in waiting) pa.put(st.toJson())
            File(c.filesDir, "pending_stations.tmp").apply { writeText(pa.toString()); renameTo(pendingFile(c)) }
        } catch (e: Exception) { }
        try {
            val arr = JSONArray()
            for (f in snapshot) arr.put(f.s.toJson().put("at", f.at))
            val tmp = File(c.filesDir, "found_stations.tmp"); tmp.writeText(arr.toString())
            tmp.renameTo(file(c))
        } catch (e: Exception) { }
    }

    /** Adds stations that are not known yet; returns how many were new. */
    @Synchronized fun add(list: List<Station>, now: Long): Int {
        var n = 0
        for (s in list) {
            if (s.id.isEmpty()) continue
            val old = map[s.id]
            if (old != null) { // already known: only learn its province/state if it was missing
                if ((old.s.state.isEmpty() && s.state.isNotEmpty()) || s.tags.length > old.s.tags.length || s.pop != old.s.pop || (s.logo.isNotEmpty() && s.logo != old.s.logo))
                    map[s.id] = Found(old.s.copy(state = if (old.s.state.isEmpty()) s.state else old.s.state, tags = if (s.tags.length > old.s.tags.length) s.tags else old.s.tags, pop = s.pop,
                        votes = if (s.votes > 0) s.votes else old.s.votes, logo = s.logo.ifEmpty { old.s.logo }), old.at)
                continue
            }
            val nu = normUrl(s.url)
            if (!urls.add(nu)) continue
            map[s.id] = Found(s, now); n++
        }
        return n
    }

    /** Known stations are updated right away (province, tags, logo…); new ones go to the waiting list. Returns how many were queued. */
    @Synchronized fun offer(list: List<Station>): Int {
        var n = 0
        val known = ArrayList<Station>()
        for (s in list) {
            if (s.id.isEmpty()) continue
            if (map.containsKey(s.id)) { known.add(s); continue }
            val nu = normUrl(s.url)
            if (nu in urls || pending.containsKey(s.id) || rejected.containsKey(nu)) continue
            pending[s.id] = s; n++
        }
        if (known.isNotEmpty()) add(known, 0)
        return n
    }

    /** Moves up to [max] waiting stations that pass [want] into the saved list: radio-browser first, then the extra
     *  sources in their order, each by popularity. Returns how many were added. */
    @Synchronized fun takePending(max: Int, now: Long, rank: (Station) -> Int, want: (Station) -> Boolean): Int {
        var n = 0
        for (st in pending.values.filter(want).sortedWith(compareBy<Station>({ rank(it) }, { -it.pop }))) {
            if (n >= max) break
            pending.remove(st.id)
            n += add(listOf(st), now) // 0 when its stream link is already saved (a duplicate from another source): take the next one
        }
        return n
    }

    /** Takes up to [n] waiting stations to be checked (best first); ones already saved under another source are dropped. */
    @Synchronized fun takeCandidates(n: Int, rank: (Station) -> Int, want: (Station) -> Boolean): List<Station> {
        val out = ArrayList<Station>()
        for (st in pending.values.filter(want).sortedWith(compareBy<Station>({ rank(it) }, { -it.pop }))) {
            if (out.size >= n) break
            pending.remove(st.id)
            if (normUrl(st.url) !in urls) out.add(st)
        }
        return out
    }

    /** A stream that failed the check: forgotten, and not offered again for 30 days. */
    @Synchronized fun reject(st: Station) { rejected[normUrl(st.url)] = System.currentTimeMillis() }

    @Synchronized fun pendingCount(want: (Station) -> Boolean) = pending.values.count(want)

    @Synchronized fun all(): List<Found> = map.values.toList()
    @Synchronized fun size() = map.size
    @Synchronized fun countFor(key: String, g: Genre? = null) = map.values.count { matchesRegion(it.s, key) && matchesGenre(it.s, g) }

    @Synchronized fun clear(c: Context) { map.clear(); urls.clear(); pending.clear(); file(c).delete(); pendingFile(c).delete() }

    fun genre(s: Station): String {
        val t = s.tags.split(",").map { it.trim().lowercase() }.firstOrNull { it.length >= 2 } ?: return "other"
        return t.take(24)
    }
}

/** Plans which radio-browser queries to run so that every run reaches stations the previous runs did not. */
object Discovery {
    private val SEEDS = listOf("pop", "rock", "news", "talk", "jazz", "classical", "electronic", "hip hop", "latin", "reggae", "country", "sports",
        "kpop", "blues", "metal", "oldies", "dance", "christian", "ambient", "folk", "world", "indie", "soul", "religion", "kids", "community", "80s", "90s", "top 40")

    class Req(val path: String, val onDone: (Int) -> Unit)

    /** Genre mode ("all the K-pop / rock stations"): bigger pages, only that tag, deeper on every run. */
    private fun planGenre(p: SharedPreferences, cc: String, q: String, g: Genre): List<Req> {
        val reqs = ArrayList<Req>()
        val base = StringBuilder("/json/stations/search?hidebroken=true")
        if (cc.isNotEmpty()) base.append("&countrycode=").append(ccOf(cc))
        if (stateOf(cc).isNotEmpty()) base.append("&state=").append(java.net.URLEncoder.encode(stateOf(cc), "UTF-8"))
        if (q.isNotEmpty()) base.append("&name=").append(java.net.URLEncoder.encode(q, "UTF-8"))
        for (tag in g.api.take(2)) {
            val k = "goff_${cc}_${g.id}_$tag"; val off = p.getInt(k, 0); val limit = 150
            reqs.add(Req(StringBuilder(base).append("&limit=$limit&tag=").append(java.net.URLEncoder.encode(tag, "UTF-8")).append("&order=clickcount&reverse=true&offset=").append(off).toString()) { n ->
                p.edit().putInt(k, if (n < limit) 0 else off + limit).apply() })
        }
        reqs.add(Req(StringBuilder(base).append("&limit=100&tag=").append(java.net.URLEncoder.encode(g.api[0], "UTF-8")).append("&order=random").toString()) { })
        return reqs
    }

    /** Today's most listened stations for a region / genre (the directory's clickcount = clicks in the last 24 h). */
    fun topPath(cc: String, g: Genre?): String {
        val sb = StringBuilder("/json/stations/search?hidebroken=true&limit=100&order=clickcount&reverse=true")
        if (cc.isNotEmpty()) sb.append("&countrycode=").append(ccOf(cc))
        if (stateOf(cc).isNotEmpty()) sb.append("&state=").append(java.net.URLEncoder.encode(stateOf(cc), "UTF-8"))
        if (g != null) sb.append("&tag=").append(java.net.URLEncoder.encode(g.api[0], "UTF-8"))
        return sb.toString()
    }

    fun plan(p: SharedPreferences, cc: String, q: String, g: Genre? = null): List<Req> {
        if (g != null) return planGenre(p, cc, q, g)
        // a province / state is small enough to read in big pages (Ontario has ~450 stations, Mendoza ~40)
        val limit = if (stateOf(cc).isNotEmpty()) 300 else 60
        val key = "$cc|${q.lowercase()}"
        val base = StringBuilder("/json/stations/search?limit=$limit&hidebroken=true")
        if (cc.isNotEmpty()) base.append("&countrycode=").append(ccOf(cc))
        if (stateOf(cc).isNotEmpty()) base.append("&state=").append(java.net.URLEncoder.encode(stateOf(cc), "UTF-8"))
        val reqs = ArrayList<Req>()

        // 1) popularity ranking, next page each time (keeps going deeper)
        val off = p.getInt("off_$key", 0)
        val main = StringBuilder(base)
        if (q.isNotEmpty()) main.append("&name=").append(java.net.URLEncoder.encode(q, "UTF-8"))
        main.append("&order=clickcount&reverse=true&offset=").append(off)
        reqs.add(Req(main.toString()) { n -> p.edit().putInt("off_$key", if (n < limit) 0 else off + limit).apply() })

        // 1b) a province / state (Mendoza, Ontario…): the directory rarely fills in the state, so also look in the
        //     whole country for stations named after the region or one of its towns (a few different towns each run).
        if (stateOf(cc).isNotEmpty() && q.isEmpty()) {
            val country = "/json/stations/search?limit=100&hidebroken=true&countrycode=" + ccOf(cc)
            val places = placesOf(cc)
            val k = "place_$cc"; val start = p.getInt(k, 0)
            val pick = (listOf(places[0]) + (0 until 3).map { places[(1 + (start + it) % (places.size - 1).coerceAtLeast(1)).coerceAtMost(places.size - 1)] }).distinct()
            p.edit().putInt(k, (start + 3) % (places.size - 1).coerceAtLeast(1)).apply()
            // stations known to be from this region whose province the directory leaves blank: fetched by id, one request
            REGION_IDS[cc]?.let { ids -> reqs.add(Req("/json/stations/byuuid?uuids=" + ids.joinToString(",")) { }) }
            for (pl in pick) {
                val enc = java.net.URLEncoder.encode(pl, "UTF-8")
                reqs.add(Req("$country&name=$enc&order=clickcount&reverse=true") { })
                reqs.add(Req("$country&tag=$enc&order=clickcount&reverse=true") { })
            }
        }

        // 2) random sample: different stations on every run
        val rnd = StringBuilder(base)
        if (q.isNotEmpty()) rnd.append("&name=").append(java.net.URLEncoder.encode(q, "UTF-8"))
        rnd.append("&order=random")
        reqs.add(Req(rnd.toString()) { })

        // 3) genre expansion: tags seen in this country (or seeds), the least explored first
        val tagsKnown = HashMap<String, Int>()
        for (f in StationDb.all()) if (matchesRegion(f.s, cc))
            for (t in f.s.tags.split(",")) { val k = t.trim().lowercase(); if (k.length in 2..24) tagsKnown[k] = (tagsKnown[k] ?: 0) + 1 }
        val pool = (tagsKnown.keys + SEEDS).distinct()
        // the random tie-break must be drawn ONCE per tag: calling random() inside the comparator made TimSort throw "Comparison method violates its general contract"
        val keyed = pool.associateWith { t -> p.getInt("tag_${cc}_$t", 0) * 1000 + (0..999).random() }
        val ranked = pool.sortedBy { keyed[it] }
        val tags = if (q.isNotEmpty()) listOf(q.lowercase()) else ranked.take(2)
        for (t in tags) {
            val k = "tag_${cc}_$t"; val o = p.getInt(k, 0)
            val sb = StringBuilder(base).append("&tag=").append(java.net.URLEncoder.encode(t, "UTF-8"))
                .append("&order=clickcount&reverse=true&offset=").append(o * limit)
            reqs.add(Req(sb.toString()) { n -> p.edit().putInt(k, if (n < limit) 0 else o + 1).apply() })
        }
        return reqs
    }
}
