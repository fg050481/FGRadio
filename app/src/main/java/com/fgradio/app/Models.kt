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
    val pop: Int = 0, // popularity: directory clicks + votes (0 = unknown yet)
    val logo: String = "", // the directory's favicon link (may be empty)
    val artist: String = "", // songs: from the file's tags
    val durMs: Long = 0,      // songs: length (0 = not read yet)
    val votes: Int = 0        // directory listener votes (all-time)
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("url", url).put("country", country)
        .put("cc", cc).put("bitrate", bitrate).put("tags", tags).put("local", local).put("state", state).put("pop", pop).put("logo", logo).put("artist", artist).put("durMs", durMs).put("votes", votes)

    companion object {
        fun from(o: JSONObject) = Station(
            o.optString("id"), o.optString("title"), o.optString("url"), o.optString("country"),
            o.optString("cc"), o.optInt("bitrate"), o.optString("tags"), o.optBoolean("local"), o.optString("state"), o.optInt("pop"), o.optString("logo"),
            o.optString("artist"), o.optLong("durMs"), o.optInt("votes")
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
    val led: Int, val led2: Int, val txt: Int, val mut: Int, val btn: Int,
    /** English name, and what falls across the screen for the seasonal skins ("" = nothing). */
    val en: String = name, val deco: String = ""
)

private fun c(v: Long) = v.toInt()

val THEMES = listOf(
    Theme("Clásico", c(0xFF14161C), c(0xFF232733), c(0xFF3A4052), c(0xFF031007), c(0xFF3DFF5E), c(0xFF1F9A38), c(0xFFD9DEEE), c(0xFF8D96B0), c(0xFF343A4E)),
    Theme("Neón", c(0xFF0B0820), c(0xFF1B1340), c(0xFF4A2FA0), c(0xFF05031A), c(0xFF34E3FF), c(0xFF1A7F95), c(0xFFE6E9FF), c(0xFF9A93D0), c(0xFF33237A)),
    Theme("Ámbar", c(0xFF1A1209), c(0xFF2F2312), c(0xFF5A4524), c(0xFF120A02), c(0xFFFFB02E), c(0xFF9A6510), c(0xFFF3E6C4), c(0xFFA08A63), c(0xFF4B3A1D)),
    Theme("Rubí", c(0xFF1A0A0C), c(0xFF331216), c(0xFF7A2A32), c(0xFF140203), c(0xFFFF4D4D), c(0xFFA01F1F), c(0xFFF3DADA), c(0xFFB08A8E), c(0xFF5A2029)),
    Theme("Synthwave", c(0xFF12002B), c(0xFF1E0A45), c(0xFFFF2BD6), c(0xFF0A001A), c(0xFF00F0FF), c(0xFFFF2BD6), c(0xFFF0E6FF), c(0xFFB98CFF), c(0xFF3A1380)),
    Theme("Bosque", c(0xFF0E1A10), c(0xFF1D3321), c(0xFF3F6B3A), c(0xFF030D05), c(0xFFB6FF4A), c(0xFF5A9A1A), c(0xFFE0F0DC), c(0xFF8AAB88), c(0xFF2F5133)),
    Theme("Mono", c(0xFF0A0A0A), c(0xFF1C1C1C), c(0xFF555555), c(0xFF000000), c(0xFFFFFFFF), c(0xFF888888), c(0xFFEEEEEE), c(0xFF999999), c(0xFF333333)),
    // ---- seasonal skins (index 7+) ----
    Theme("Navidad", c(0xFF0E1A12), c(0xFF1F3324), c(0xFFB8232F), c(0xFF061008), c(0xFFFF3B3B), c(0xFF2FA84F), c(0xFFF7F1E3), c(0xFFC9B37E), c(0xFF5A1A20), "Christmas", "❄❄✦🎄❄🎁"),
    Theme("Invierno", c(0xFF0B1622), c(0xFF17283A), c(0xFF5D86A8), c(0xFF04101C), c(0xFFBFE8FF), c(0xFF4A90C2), c(0xFFEAF6FF), c(0xFF8FA9C0), c(0xFF22405E), "Winter", "❄❅❆"),
    Theme("Año Nuevo", c(0xFF0C0A06), c(0xFF1F1A10), c(0xFFC9A227), c(0xFF070500), c(0xFFFFD54A), c(0xFFB8860B), c(0xFFFFF6DA), c(0xFFB5A27A), c(0xFF3D3213), "New Year", "✨✦★🎆"),
    Theme("San Valentín", c(0xFF1C0A12), c(0xFF341424), c(0xFFE0407A), c(0xFF12030A), c(0xFFFF6FA8), c(0xFFB0306A), c(0xFFFFE6F0), c(0xFFC79AB0), c(0xFF5C1F3B), "Valentine's", "❤♥💕"),
    Theme("Primavera", c(0xFF121A14), c(0xFF22332A), c(0xFFE58FB4), c(0xFF07120A), c(0xFF8CFFB0), c(0xFFE58FB4), c(0xFFF2FFF5), c(0xFFA6C2AE), c(0xFF34503F), "Spring", "🌸✿❀"),
    Theme("Verano", c(0xFF06181C), c(0xFF0F2E35), c(0xFFFFC23D), c(0xFF021014), c(0xFF2FF0E0), c(0xFFFFA62B), c(0xFFF0FFFC), c(0xFF8DBDB8), c(0xFF175058), "Summer", "☀✦🌴"),
    Theme("Otoño", c(0xFF1A110A), c(0xFF2F1E12), c(0xFFB5652B), c(0xFF120902), c(0xFFFF8A2B), c(0xFFB34A12), c(0xFFF6E7D6), c(0xFFB09478), c(0xFF4E2E17), "Autumn", "🍂🍁🍂"),
    Theme("Halloween", c(0xFF0D0812), c(0xFF1E1228), c(0xFFFF7A00), c(0xFF07030B), c(0xFFFF8C1A), c(0xFF8A3FD1), c(0xFFF5E8FF), c(0xFFA592B8), c(0xFF3A1F4F), "Halloween", "🎃🦇👻")
)

/** The seasonal skin for today's date (used by "Auto: by season"). */
fun seasonTheme(cal: java.util.Calendar = java.util.Calendar.getInstance()): Int {
    val m = cal.get(java.util.Calendar.MONTH) + 1
    val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
    val name = when {
        m == 12 && d >= 26 || m == 1 && d <= 6 -> "Año Nuevo"
        m == 12 -> "Navidad"
        m == 2 && d <= 15 -> "San Valentín"
        m == 1 || m == 2 -> "Invierno"
        m in 3..5 -> "Primavera"
        m in 6..8 -> "Verano"
        m == 10 -> "Halloween"
        else -> "Otoño"
    }
    return THEMES.indexOfFirst { it.name == name }.coerceAtLeast(0)
}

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
/**
 * Places that put a station in a province / state. The directory often leaves a station's state empty
 * (or puts its city there), so a station also counts when its state, name or tags name one of these.
 * Ambiguous names (towns that also exist in other provinces) are left out on purpose.
 */
val REGION_PLACES = mapOf(
    "AR:Mendoza" to listOf("mendoza", "mendocino", "mendocina", "godoy cruz", "guaymallen", "lujan de cuyo", "san rafael", "tunuyan",
        "malargue", "tupungato", "general alvear", "uspallata", "valle de uco", "nihuil", "maipu mendoza", "las heras mendoza"),
    "CA:Ontario" to listOf("ontario", "toronto", "ottawa", "mississauga", "brampton", "hamilton", "london", "kitchener", "waterloo",
        "windsor", "sudbury", "thunder bay", "kingston", "barrie", "oshawa", "peterborough", "guelph", "st catharines", "niagara",
        "markham", "belleville", "sault ste marie", "north bay", "timmins", "cornwall", "brantford", "sarnia", "oakville",
        "burlington", "orillia", "owen sound", "chatham", "cambridge", "pembroke", "kenora", "muskoka", "durham", "gta", "cobourg",
        "collingwood", "woodstock", "stratford", "leamington", "elliot lake", "kirkland lake", "huntsville", "parry sound", "napanee")
)

/** Short forms the directory sometimes uses as the state ("ON" for Ontario), already normalised. */
val REGION_ABBR = mapOf("CA:Ontario" to " on ", "AR:Mendoza" to " mza ")

/** Lower case, no accents, only letters/digits separated by single spaces (and a space at each end). */
fun normPlace(t: String): String =
    " " + java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim() + " "

/** The places of a region key (its own name first). */
fun placesOf(key: String): List<String> = (listOf(stateOf(key).lowercase()) + (REGION_PLACES[key] ?: emptyList())).distinct()

/** Stations known to broadcast from a region even though the directory leaves their province blank (Mendoza: the
 *  stations listed on radios-argentinas.org/radio/mendoza that also exist in radio-browser, matched by name). */
val REGION_IDS: Map<String, Set<String>> = mapOf("AR:Mendoza" to setOf(
    "4fd249a7-fe1d-4eba-8959-7758af0d6283",
    "d03caa95-b5b5-46aa-a757-694b5b6e683e",
    "1610b523-af82-4498-8268-143d6e675689",
    "4eaef9f3-41a3-47f2-80fa-a29ce1a1ca95",
    "3cd85ff7-8115-47de-afbb-4aa379598cec",
    "0cde627b-29bb-472a-bb03-e0a6a9ab143b",
    "03576e6b-39ab-4217-96af-40c757096197",
    "f15af84b-34b3-43ba-a039-b80435ae2b6a",
    "637c8f54-4289-4fd7-bec5-71d610622f38",
    "0f5450f3-c703-4eb6-8133-4fa484bdd183",
    "52e8f220-0ac1-46b5-88fb-52ff2e5c40c7",
    "363eb06b-1028-4320-8176-645fd1232794",
    "d3620a48-d512-4b71-ad68-5d47d85d493b",
    "962ca311-0601-11e8-ae97-52543be04c81",
    "d35d966d-e075-4bcd-b927-ed6730d15d37",
    "bb25dda1-9635-4356-b99d-f4505a872d6a",
    "a689f23c-07e8-4945-8c47-d97d42969307",
    "41084b4e-ec96-4a68-bc4f-4e1214deabed",
    "8eac4a93-bafe-4dac-870a-e413bb193494",
    "54a889e3-d464-4c39-a8e0-1c4291242d2b",
    "fb2d2d97-d9a0-456f-8a44-982fc0fa3a55",
    "a7117948-a8f0-4a82-8263-75b523bea3ed",
    "5d4c99e1-7648-41b4-a2b2-d230ae62f7be",
    "e54cdb58-24c6-43b2-bd7c-37624fe2b3f3",
    "055124b3-640e-4496-8904-cb9bb2bda7c3",
    "3c130373-851d-4903-a4dc-e2fbc28e24b4",
    "2f81092c-c81d-4897-ba47-6aeafc3f070d",
    "0df0e998-0342-4c91-9ab0-2d69cc7be7e8",
    "bbdb1401-e3b2-4ddb-a415-fdb52774f1a8",
    "1ae709aa-96b5-4742-a76d-6e18b79b7b45",
    "47b5851d-7ec8-4055-9780-0230d9070abd",
    "2ab7744b-4ba2-4d3d-a72d-5feaf58a4175",
    "f503b363-f832-4479-833e-a27dd17b5c2c",
    "def00be2-f55a-4b45-95e5-780e8d6e8375",
    "0df8c8e2-3534-450e-b49f-57b0df4da67f",
    "d51003e7-3f63-4b8e-b541-920247798beb",
    "536644f4-234f-4135-b3d4-2adcd9d88124",
    "d624a5b7-85c7-40a2-a990-9fd9c4ed3d7d",
    "bd4ca994-5d84-41e6-a671-50f3ff9e28c8",
    "eccafccb-21f5-4a04-8417-ef3a61d42c34",
    "4997c836-d83e-4737-b7a9-32bf89a145a5",
    "b23d1c81-da2b-45b3-a1d8-0d3b2b6f7104"))
/** Normalized place names per region, worked out once (they were rebuilt for every station on every check). */
private val normPlacesCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

fun matchesRegion(s: Station, key: String): Boolean {
    if (key.isEmpty()) return true
    if (s.cc != ccOf(key)) return false
    val st = stateOf(key)
    if (st.isEmpty()) return true
    if (REGION_IDS[key]?.contains(s.id) == true) return true
    val places = normPlacesCache.getOrPut(key) { placesOf(key).map { normPlace(it) } }
    val state = normPlace(s.state)
    // A station whose state names another province/state isn't counted, even if a place word appears in its name.
    if (state.isNotBlank()) return places.any { state.contains(it) } || state == REGION_ABBR[key]
    val text = StationText.place(s)
    return places.any { text.contains(it) }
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

// Retro desktop-player skins (original designs inspired by 2000s PC media players)
val SILVER = Theme("Silver Hi-Fi", c(0xFF2B2F35), c(0xFF3A4048), c(0xFF9AA1A9), c(0xFF0A1030), c(0xFF8FB8FF), c(0xFF3D5FB0), c(0xFFEEF1F4), c(0xFFA3AAB2), c(0xFF4A515A))
val STORM = Theme("Storm", c(0xFF070B1E), c(0xFF111A3A), c(0xFF3A4A80), c(0xFF000000), c(0xFFFFE14A), c(0xFFB39A1A), c(0xFFE8ECF5), c(0xFF8C96B8), c(0xFF262F55))
val NEON_GRID = Theme("Neon Grid", c(0xFF010A04), c(0xFF04160A), c(0xFF1F7A3A), c(0xFF000000), c(0xFF39FF6A), c(0xFF149A3A), c(0xFFD8FFE2), c(0xFF6FA47E), c(0xFF0B2A14))


/**
 * Pre-computed, normalised text of every saved station (lower case, no accents, single spaces), worked out once per
 * station and reused: searching and region filtering become plain substring checks over ready-made strings.
 * A changed station is a new object (copy), so it simply gets a new entry; old ones are dropped when the cache grows.
 */
object StationText {
    private val placeText = java.util.concurrent.ConcurrentHashMap<Station, String>()
    private val searchText = java.util.concurrent.ConcurrentHashMap<Station, String>()
    private fun trim(m: java.util.concurrent.ConcurrentHashMap<Station, String>) { if (m.size > 60_000) m.clear() }
    fun place(s: Station): String = placeText[s] ?: normPlace(s.title + " " + s.tags).also { trim(placeText); placeText[s] = it }
    fun search(s: Station): String = searchText[s] ?: normPlace(s.title + " " + s.tags + " " + s.country + " " + s.state).also { trim(searchText); searchText[s] = it }
    /** Query words (normalised); a station matches when its text contains every word. */
    fun words(q: String): List<String> = normPlace(q).trim().split(' ').filter { it.isNotEmpty() }
    fun matches(s: Station, words: List<String>): Boolean { if (words.isEmpty()) return true; val t = search(s); return words.all { t.contains(it) } }
}
