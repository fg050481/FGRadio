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
    val local: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("url", url).put("country", country)
        .put("cc", cc).put("bitrate", bitrate).put("tags", tags).put("local", local)

    companion object {
        fun from(o: JSONObject) = Station(
            o.optString("id"), o.optString("title"), o.optString("url"), o.optString("country"),
            o.optString("cc"), o.optInt("bitrate"), o.optString("tags"), o.optBoolean("local")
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

val BACKUP = listOf(
    Station("b0", "SomaFM Groove Salad", "https://ice1.somafm.com/groovesalad-128-mp3", "United States", "US", 128, "ambient, chill"),
    Station("b1", "SomaFM Secret Agent", "https://ice1.somafm.com/secretagent-128-mp3", "United States", "US", 128, "lounge"),
    Station("b2", "SomaFM Defcon", "https://ice1.somafm.com/defcon-128-mp3", "United States", "US", 128, "electronic"),
    Station("b3", "Radio Paradise", "https://stream.radioparadise.com/mp3-128", "United States", "US", 128, "eclectic, rock"),
    Station("b4", "KEXP Seattle", "https://kexp.streamguys1.com/kexp160.aac", "United States", "US", 160, "indie")
)
