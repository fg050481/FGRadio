package com.fgradio.app

import org.json.JSONObject

data class Station(
    val id: String,
    val title: String,
    val url: String,
    val country: String = "",
    val cc: String = "",
    val bitrate: Int = 0,
    val tags: String = "",
    val local: Boolean = false,
    val state: String = "",
    val pop: Int = 0 // popularity: directory clicks + votes (0 = unknown yet)
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("url", url).put("country", country)
        .put("cc", cc).put("bitrate", bitrate).put("tags", tags).put("local", local).put("state", state).put("pop", pop)

    companion object {
        fun from(o: JSONObject) = Station(
            o.optString("id"), o.optString("title"), o.optString("url"), o.optString("country"),
            o.optString("cc"), o.optInt("bitrate"), o.optString("tags"), o.optBoolean("local"), o.optString("state"), o.optInt("pop")
        )
    }
}

fun flag(cc: String): String {
    if (cc.length != 2) return "📻"
    val u = cc.uppercase()
    return String(Character.toChars(0x1F1E6 + (u[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (u[1] - 'A')))
}

class Theme(
    val name: String, val bg: Int, val panel: Int, val edge: Int, val lcd: Int,
    val led: Int, val led2: Int, val txt: Int, val mut: Int, val btn: Int
)

private fun c(v: Long) = v.toInt()

val THEMES = listOf(
    Theme("Clásico", c(0xFF14161C), c(0xFF232733), c(0xFF3A4052), c(0xFF031007), c(0xFF3DFF5E), c(0xFF1F9A38), c(0xFFD9DEEE), c(0xFF8D96B0), c(0xFF343A4E)),
    Theme("Neón", c(0xFF0B0820), c(0xFF1B1340), c(0xFF4A2FA0), c(0xFF05031A), c(0xFF34E3FF), c(0xFF1A7F95), c(0xFFE6E9FF), c(0xFF9A93D0), c(0xFF33237A)),
    Theme("Ámbar", c(0xFF1A1209), c(0xFF2F2312), c(0xFF5A4524), c(0xFF120A02), c(0xFFFFB02E), c(0xFF9A6510), c(0xFFF3E6C4), c(0xFFA08A63), c(0xFF4B3A1D)),
    Theme("Rubí", c(0xFF1A0A0C), c(0xFF331216), c(0xFF7A2A32), c(0xFF140203), c(0xFFFF4D4D), c(0xFFA01F1F), c(0xFFF3DADA), c(0xFFB08A8E), c(0xFF5A2029)),
    Theme("Synthwave", c(0xFF12002B), c(0xFF1E0A45), c(0xFFFF2BD6), c(0xFF0A001A), c(0xFF00F0FF), c(0xFFFF2BD6), c(0xFFF0E6FF), c(0xFFB98CFF), c(0xFF3A1380)),
    Theme("Bosque", c(0xFF0E1A10), c(0xFF1D3321), c(0xFF3F6B3A), c(0xFF030D05), c(0xFFB6FF4A), c(0xFF5A9A1A), c(0xFFE0F0DC), c(0xFF8AAB88), c(0xFF2F5133)),
    Theme("Mono", c(0xFF0A0A0A), c(0xFF1C1C1C), c(0xFF555555), c(0xFF000000), c(0xFFFFFFFF), c(0xFF888888), c(0xFFEEEEEE), c(0xFF999999), c(0xFF333333))
)

/** Palette of the "Cassette deck" skin (dark wood + amber). */
val CASSETTE = Theme("Cassette", c(0xFF2A1F17), c(0xFF3B2D22), c(0xFF6B5238), c(0xFF0E0B08), c(0xFFFFB030), c(0xFF9A6A1A), c(0xFFF1E6D0), c(0xFFB09A7A), c(0xFF5A4630))

/** Palette of the "Studio reel" skin (graphite + copper + green LED). */
val REEL = Theme("Studio", c(0xFF14171A), c(0xFF1F2428), c(0xFF444C55), c(0xFF050806), c(0xFF5CFF7A), c(0xFF2E9A44), c(0xFFE4E8EC), c(0xFF8C97A3), c(0xFF2F363D))

/** Palette of the "Robo-head" skin (mint + teal). */
val ROBOT = Theme("Robot", c(0xFF0F2623), c(0xFF17403A), c(0xFF2F6F63), c(0xFF05100E), c(0xFF7CF2C9), c(0xFF1FB58F), c(0xFFE3FFF7), c(0xFF7FB8AA), c(0xFF245A50))

val BACKUP = listOf(
    Station("b0", "SomaFM Groove Salad", "https://ice1.somafm.com/groovesalad-128-mp3", "United States", "US", 128, "ambient, chill"),
    Station("b1", "SomaFM Secret Agent", "https://ice1.somafm.com/secretagent-128-mp3", "United States", "US", 128, "lounge"),
    Station("b2", "SomaFM Defcon", "https://ice1.somafm.com/defcon-128-mp3", "United States", "US", 128, "electronic"),
    Station("b3", "Radio Paradise", "https://stream.radioparadise.com/mp3-128", "United States", "US", 128, "eclectic, rock"),
    Station("b4", "KEXP Seattle", "https://kexp.streamguys1.com/kexp160.aac", "United States", "US", 160, "indie")
)

/** Region keys: "AR" = whole country, "AR:Mendoza" = one province/state of it. */
fun ccOf(key: String) = key.substringBefore(':')
fun stateOf(key: String) = if (key.contains(':')) key.substringAfter(':') else ""
fun matchesRegion(s: Station, key: String): Boolean {
    if (key.isEmpty()) return true
    if (s.cc != ccOf(key)) return false
    val st = stateOf(key)
    return st.isEmpty() || s.state.equals(st, ignoreCase = true)
}

/** A music genre the user can filter by. [match] = words looked for in a station's tags / name, [api] = tags asked to the directory. */
class Genre(val id: String, val en: String, val es: String, val match: List<String>, val api: List<String>)

val GENRES = listOf(
    Genre("kpop", "🇰🇷 K-Pop", "🇰🇷 K-Pop", listOf("kpop", "k-pop", "korean pop", "k pop"), listOf("kpop", "k-pop")),
    Genre("rock", "🎸 Rock", "🎸 Rock", listOf("rock"), listOf("rock", "classic rock")),
    Genre("pop", "🎤 Pop", "🎤 Pop", listOf("pop"), listOf("pop", "top 40")),
    Genre("hiphop", "🎧 Hip-hop / Rap", "🎧 Hip-hop / Rap", listOf("hip hop", "hip-hop", "hiphop", "rap"), listOf("hip hop", "rap")),
    Genre("electronic", "💿 Electronic / Dance", "💿 Electrónica / Dance", listOf("electronic", "electro", "edm", "house", "techno", "trance", "dance"), listOf("electronic", "dance", "house")),
    Genre("latin", "💃 Latin", "💃 Latina", listOf("latin", "salsa", "cumbia", "reggaeton", "bachata", "tropical", "latina"), listOf("latin", "cumbia", "salsa")),
    Genre("folk", "🪕 Folk / Folklore", "🪕 Folklore", listOf("folk", "folklore", "folclore", "tango"), listOf("folk", "folklore")),
    Genre("jazz", "🎷 Jazz", "🎷 Jazz", listOf("jazz"), listOf("jazz", "smooth jazz")),
    Genre("classical", "🎻 Classical", "🎻 Clásica", listOf("classical", "clasica", "clásica", "opera", "baroque"), listOf("classical", "classic")),
    Genre("reggae", "🌴 Reggae", "🌴 Reggae", listOf("reggae", "ska", "dub"), listOf("reggae")),
    Genre("country", "🤠 Country", "🤠 Country", listOf("country"), listOf("country")),
    Genre("metal", "🤘 Metal", "🤘 Metal", listOf("metal", "hard rock", "punk"), listOf("metal", "punk")),
    Genre("blues", "🎺 Blues / Soul", "🎺 Blues / Soul", listOf("blues", "soul", "r&b", "rnb", "funk"), listOf("blues", "soul")),
    Genre("oldies", "📻 Oldies / Retro", "📻 Retro", listOf("oldies", "70s", "80s", "90s", "retro", "classic hits"), listOf("oldies", "80s", "90s")),
    Genre("chill", "🌙 Chill / Ambient", "🌙 Chill / Ambient", listOf("chill", "ambient", "lounge", "relax", "lofi", "lo-fi"), listOf("chillout", "ambient", "lounge")),
    Genre("news", "📰 News / Talk", "📰 Noticias / Charla", listOf("news", "talk", "noticias", "information"), listOf("news", "talk")),
    Genre("sports", "⚽ Sports", "⚽ Deportes", listOf("sport", "deporte", "futbol"), listOf("sports")),
    Genre("christian", "🙏 Religious", "🙏 Religiosa", listOf("christian", "gospel", "religion", "catholic", "worship"), listOf("christian", "religion")),
    Genre("indie", "🎹 Indie / Alternative", "🎹 Indie / Alternativa", listOf("indie", "alternative", "alternativ"), listOf("indie", "alternative")),
    Genre("kids", "🧸 Kids", "🧸 Infantil", listOf("kids", "children", "infantil"), listOf("kids"))
)

fun genreById(id: String): Genre? = GENRES.firstOrNull { it.id == id }
fun matchesGenre(s: Station, g: Genre?): Boolean {
    if (g == null) return true
    val hay = (s.tags + "," + s.title).lowercase()
    return g.match.any { hay.contains(it) }
}

private val SPOKEN = listOf("news", "talk", "noticias", "information", "sport", "deporte", "religion", "christian", "gospel", "catholic", "worship", "kids", "children", "podcast", "weather", "politic", "education")
/** 0 = music, 1 = news / talk / sports / religious / other spoken. Shown after the music ones, never dropped. */
fun spokenTier(s: Station): Int {
    val hay = (s.tags + "," + s.title).lowercase()
    return if (SPOKEN.any { hay.contains(it) }) 1 else 0
}
