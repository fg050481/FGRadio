package com.fgradio.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** The live views every skin has to arrange inside the player card. */
class PlayerViews(val time: TextView, val marq: TextView, val stateTv: TextView, val song: TextView, val viz: VisualizerView) {
    fun detach() { for (v in listOf<View>(time, marq, stateTv, song, viz)) (v.parent as? ViewGroup)?.removeView(v) }
}

/**
 * A skin = a theme (colors) + a builder that lays out the player card + a style for the transport buttons.
 * To add a skin: implement this, add it to [Skins.all]. Nothing else in the activity needs to change.
 * The builder gets a fresh card every time; if it throws, the activity logs it and falls back to [DefaultSkin].
 */
interface Skin {
    val id: Int
    fun title(es: Boolean): String
    /** null = use the user's chosen color theme */
    val theme: Theme?
    /** Arrange [v] inside [card]; return the animated deck (or null for a static skin). */
    fun build(a: MainActivity, v: PlayerViews, card: LinearLayout): Deck?
    fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {}
}

object Skins {
    val all: List<Skin> by lazy { listOf(DefaultSkin, CassetteSkin, ReelSkin, RobotSkin, SilverSkin, StormSkin, NeonGridSkin) }
    fun byId(id: Int): Skin = all.firstOrNull { it.id == id } ?: DefaultSkin
}

private fun fullLP() = ViewGroup.LayoutParams.MATCH_PARENT
private fun wrapLP() = ViewGroup.LayoutParams.WRAP_CONTENT

private fun multiline(v: PlayerViews) {
    v.song.ellipsize = TextUtils.TruncateAt.MARQUEE; v.song.isSingleLine = true; v.song.marqueeRepeatLimit = -1; v.song.isSelected = true
}

private fun styleKeys(a: MainActivity, ctrl: LinearLayout, top: String, bottom: String, edge: String, text: String, radius: Int) {
    for (i in 0 until ctrl.childCount) (ctrl.getChildAt(i) as TextView).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor(top), Color.parseColor(bottom)))
            .apply { cornerRadius = a.dp(radius).toFloat(); setStroke(a.dp(2), Color.parseColor(edge)) }
        setTextColor(Color.parseColor(text))
    }
}

/** Classic bevelled keys: light edge top-left, dark edge bottom-right, flat face (like an old desktop player). */
private fun bevelKeys(a: MainActivity, ctrl: LinearLayout, faceTop: String, faceBottom: String, light: String, dark: String, icon: String) {
    val e = a.dp(2)
    for (i in 0 until ctrl.childCount) (ctrl.getChildAt(i) as TextView).apply {
        val layers = arrayOf(
            GradientDrawable().apply { setColor(Color.parseColor(dark)); cornerRadius = a.dp(3).toFloat() },
            GradientDrawable().apply { setColor(Color.parseColor(light)); cornerRadius = a.dp(3).toFloat() },
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor(faceTop), Color.parseColor(faceBottom))).apply { cornerRadius = a.dp(2).toFloat() },
        )
        background = android.graphics.drawable.LayerDrawable(layers).apply {
            setLayerInset(1, 0, 0, e, e)      // light: top + left
            setLayerInset(2, e, e, e, e)      // face
        }
        setTextColor(Color.parseColor(icon))
    }
}

/** Puts a fixed-shape deck view in the middle of the available width (used when it is drawn smaller than the screen). */
private fun centered(a: MainActivity, v: View): FrameLayout = FrameLayout(a).apply {
    addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
}

object DefaultSkin : Skin {
    override val id = 0
    override fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {
        bevelKeys(a, ctrl, "#4A5163", "#343947", "#8C95AB", "#101318", "#C9D0DE")
        playBtn.setTextColor(a.th.led)
    }
    override fun title(es: Boolean) = if (es) "Predeterminado" else "Default"
    override val theme: Theme? = null
    override fun build(a: MainActivity, v: PlayerViews, card: LinearLayout): Deck? {
        val lcd = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = a.bg(a.th.lcd, 8, Color.BLACK, 2); setPadding(a.dp(8), a.dp(6), a.dp(8), a.dp(6)) }
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(v.time)
        val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        info.addView(v.marq); info.addView(v.stateTv)
        top.addView(info, a.lp(0, wrapLP(), 1f))
        lcd.addView(top); lcd.addView(v.song)
        lcd.addView(v.viz, a.lp(fullLP(), a.dp(56), 0f, 0, 4))
        card.addView(lcd)
        return null
    }
}

object CassetteSkin : Skin {
    override val id = 1
    override fun title(es: Boolean) = if (es) "Casete 📼" else "Cassette deck 📼"
    override val theme: Theme? get() = CASSETTE
    override fun build(a: MainActivity, v: PlayerViews, card: LinearLayout): Deck? {
        val th = a.th
        val ink = Color.parseColor("#2B3C8F") // blue pen on the index label
        v.marq.setTextColor(ink); v.marq.textSize = 15f; v.marq.gravity = Gravity.CENTER; v.marq.typeface = Typeface.create("cursive", Typeface.NORMAL)
        v.song.setTextColor(Color.parseColor("#4A4A4A")); v.song.textSize = 11f; v.song.maxLines = 1; v.song.setPadding(0, 0, 0, 0); v.song.gravity = Gravity.CENTER
        multiline(v)
        v.time.textSize = 15f; v.time.minWidth = 0; v.time.gravity = Gravity.CENTER; v.time.setShadowLayer(8f, 0f, 0f, th.led2)
        v.stateTv.gravity = Gravity.CENTER; v.stateTv.setTextColor(Color.parseColor("#C9B48A")); v.stateTv.textSize = 10f
        val cv = CassetteView(a).apply { maxH = a.dp(165) }
        val label = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        label.addView(v.marq, a.lp(fullLP(), wrapLP())); label.addView(v.song, a.lp(fullLP(), wrapLP()))
        val tbox = FrameLayout(a).apply { addView(v.time, FrameLayout.LayoutParams(-1, -1)) }
        val sbox = FrameLayout(a).apply { addView(v.stateTv, FrameLayout.LayoutParams(-1, -1)) }
        cv.labelBox = label; cv.timeBox = tbox; cv.stateBox = sbox
        cv.addView(label); cv.addView(tbox); cv.addView(sbox)
        val mL = LedMeterView(a, true).apply { spectrum = { v.viz.real } }
        val mR = LedMeterView(a, false).apply { spectrum = { v.viz.real } }
        val deck = object : Deck {
            override var playing: Boolean
                get() = cv.playing
                set(x) { cv.playing = x; mL.playing = x; mR.playing = x; cv.invalidate(); mL.invalidate(); mR.invalidate() }
            override var progress: Float
                get() = cv.progress
                set(x) { cv.progress = x }
        }
        val rowC = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        rowC.addView(mL, a.lp(a.dp(22), ViewGroup.LayoutParams.MATCH_PARENT, 0f, 0, 2, 4, 2))
        rowC.addView(centered(a, cv), a.lp(0, wrapLP(), 1f))
        rowC.addView(mR, a.lp(a.dp(22), ViewGroup.LayoutParams.MATCH_PARENT, 0f, 4, 2, 0, 2))
        card.addView(rowC, a.lp(fullLP(), wrapLP()))
        val strip = LinearLayout(a).apply { background = a.bg(th.lcd, 8, Color.BLACK, 2); setPadding(a.dp(6), a.dp(4), a.dp(6), a.dp(4)) }
        strip.addView(v.viz, a.lp(fullLP(), a.dp(40)))
        card.addView(strip, a.lp(fullLP(), wrapLP(), 0f, 0, 6))
        return deck
    }
    override fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {
        styleKeys(a, ctrl, "#CFC7B6", "#8E8578", "#3A342D", "#2B2118", 5)
        playBtn.setTextColor(Color.parseColor("#B3261E"))
    }
}

object ReelSkin : Skin {
    override val id = 2
    override fun title(es: Boolean) = if (es) "Estudio de carretes 🎛" else "Studio reel 🎛"
    override val theme: Theme? get() = REEL
    override fun build(a: MainActivity, v: PlayerViews, card: LinearLayout): Deck? {
        val th = a.th
        v.marq.setTextColor(th.led); v.marq.textSize = 13f; v.marq.gravity = Gravity.CENTER_HORIZONTAL
        v.song.setTextColor(th.txt); v.song.textSize = 11f; v.song.maxLines = 1; v.song.setPadding(0, 0, 0, 0); v.song.gravity = Gravity.CENTER_HORIZONTAL
        multiline(v)
        v.time.textSize = 20f; v.time.minWidth = 0; v.time.gravity = Gravity.CENTER; v.time.setShadowLayer(10f, 0f, 0f, th.led2)
        v.stateTv.gravity = Gravity.CENTER; v.stateTv.textSize = 10f
        val rv = ReelDeckView(a).apply { maxH = a.dp(185) }
        rv.spectrum = { v.viz.real }
        val label = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(a.dp(4), 0, a.dp(4), 0) }
        label.addView(v.marq, a.lp(fullLP(), wrapLP())); label.addView(v.song, a.lp(fullLP(), wrapLP()))
        val tbox = FrameLayout(a).apply { addView(v.time, FrameLayout.LayoutParams(-1, -1)) }
        val sbox = FrameLayout(a).apply { addView(v.stateTv, FrameLayout.LayoutParams(-1, -1)) }
        rv.labelBox = label; rv.timeBox = tbox; rv.stateBox = sbox
        rv.addView(label); rv.addView(tbox); rv.addView(sbox)
        card.addView(centered(a, rv), a.lp(fullLP(), wrapLP()))
        val strip = LinearLayout(a).apply { background = a.bg(th.lcd, 8, th.led2, 2); setPadding(a.dp(6), a.dp(4), a.dp(6), a.dp(4)) }
        strip.addView(v.viz, a.lp(fullLP(), a.dp(40)))
        card.addView(strip, a.lp(fullLP(), wrapLP(), 0f, 0, 6))
        return rv
    }
    override fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {
        styleKeys(a, ctrl, "#3C444C", "#22282D", "#0C0F11", "#FF9A3C", 4)
        playBtn.setTextColor(Color.parseColor("#5CFF7A"))
    }
}

/** Original robot-head skin: forehead screen, speaker-cone ears, LED mouth. */
object RobotSkin : Skin {
    override val id = 3
    override fun title(es: Boolean) = if (es) "Robo-cabeza 🤖" else "Robo-head 🤖"
    override val theme: Theme? get() = ROBOT
    override fun build(a: MainActivity, v: PlayerViews, card: LinearLayout): Deck? {
        val g = Color.parseColor("#7CF2C9")
        v.marq.setTextColor(g); v.marq.textSize = 12f; v.marq.gravity = Gravity.CENTER; v.marq.typeface = Typeface.MONOSPACE
        v.song.setTextColor(Color.parseColor("#C9FFF0")); v.song.textSize = 10f; v.song.maxLines = 1; v.song.setPadding(0, 0, 0, 0); v.song.gravity = Gravity.CENTER
        multiline(v)
        v.time.setTextColor(g); v.time.textSize = 14f; v.time.minWidth = 0; v.time.gravity = Gravity.CENTER; v.time.setShadowLayer(8f, 0f, 0f, Color.parseColor("#1FB58F"))
        v.stateTv.gravity = Gravity.CENTER; v.stateTv.setTextColor(Color.parseColor("#5BB8A2")); v.stateTv.textSize = 9f
        val hv = RobotHeadView(a).apply { maxH = a.dp(200) }
        hv.spectrum = { v.viz.real }
        val label = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(a.dp(4), 0, a.dp(4), 0) }
        label.addView(v.marq, a.lp(fullLP(), wrapLP())); label.addView(v.song, a.lp(fullLP(), wrapLP()))
        val tbox = FrameLayout(a).apply { addView(v.time, FrameLayout.LayoutParams(-1, -1)) }
        val sbox = FrameLayout(a).apply { addView(v.stateTv, FrameLayout.LayoutParams(-1, -1)) }
        hv.labelBox = label; hv.timeBox = tbox; hv.stateBox = sbox
        hv.addView(label); hv.addView(tbox); hv.addView(sbox)
        card.addView(centered(a, hv), a.lp(fullLP(), wrapLP()))
        val strip = LinearLayout(a).apply { background = a.bg(a.th.lcd, 8, Color.parseColor("#2F6F63"), 2); setPadding(a.dp(6), a.dp(4), a.dp(6), a.dp(4)) }
        strip.addView(v.viz, a.lp(fullLP(), a.dp(36)))
        card.addView(strip, a.lp(fullLP(), wrapLP(), 0f, 0, 6))
        return hv
    }
    override fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {
        styleKeys(a, ctrl, "#9CEFD9", "#5BBFA6", "#2F6F63", "#0B2B25", 14)
        playBtn.setTextColor(Color.parseColor("#C0392B"))
    }
}


// ---------------------------------------------------------------- retro desktop-player skins
/** Faceplate backgrounds drawn in code: brushed metal, a stormy night with lightning, a neon grid. */
/** The user's own background picture for the retro skins: copied once, scaled down, kept in the app's files. */
object SkinPhoto {
    private var cached: android.graphics.Bitmap? = null
    fun file(c: android.content.Context) = java.io.File(c.filesDir, "skin_photo.jpg")
    fun get(c: android.content.Context): android.graphics.Bitmap? {
        cached?.let { return it }
        val f = file(c); if (!f.exists()) return null
        return try { android.graphics.BitmapFactory.decodeFile(f.path).also { cached = it } } catch (e: Throwable) { null }
    }
    fun save(c: android.content.Context, u: android.net.Uri): Boolean = try {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (o.outWidth / (sample * 2) >= 900 || o.outHeight / (sample * 2) >= 900) sample *= 2
        val b = c.contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) }
        if (b == null) false else {
            file(c).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
            cached = b; true
        }
    } catch (e: Throwable) { false }
    fun clear(c: android.content.Context) { file(c).delete(); cached = null }
}

private class FaceplateDrawable(private val kind: Int, private val density: Float, private val photo: android.graphics.Bitmap? = null) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        // black & white, then coloured like the skin's display: green (neon), blue (storm), steel (silver)
        val (r, g, b) = when (kind) { 2 -> Triple(0.35f, 1.25f, 0.5f); 1 -> Triple(0.55f, 0.75f, 1.3f); else -> Triple(0.9f, 0.95f, 1.05f) }
        colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(
            0.299f * r, 0.587f * r, 0.114f * r, 0f, 0f,
            0.299f * g, 0.587f * g, 0.114f * g, 0f, 0f,
            0.299f * b, 0.587f * b, 0.114f * b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f)))
        alpha = when (kind) { 2 -> 210; 1 -> 150; else -> 110 }
    }
    /** Draws the photo filling the panel (centre-cropped). */
    private fun drawPhoto(c: Canvas, w: Float, h: Float) {
        val ph = photo ?: return
        val sw = ph.width.toFloat(); val sh = ph.height.toFloat()
        val k = maxOf(w / sw, h / sh)
        val cw = w / k; val ch = h / k
        val src = android.graphics.Rect(((sw - cw) / 2).toInt(), ((sh - ch) / 3).toInt(), ((sw + cw) / 2).toInt(), ((sh - ch) / 3 + ch).toInt())
        c.drawBitmap(ph, src, android.graphics.RectF(0f, 0f, w, h), photoPaint)
    }
    override fun draw(c: Canvas) {
        val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat(); val r = 12 * density
        c.save(); c.translate(b.left.toFloat(), b.top.toFloat())
        val clip = Path().apply { addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW) }
        c.clipPath(clip)
        when (kind) {
            0 -> { // brushed silver
                p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(Color.parseColor("#F1F3F5"), Color.parseColor("#BFC4CA"), Color.parseColor("#DADEE2"), Color.parseColor("#A9AFB6")), floatArrayOf(0f, 0.45f, 0.55f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p); p.shader = null
                drawPhoto(c, w, h)
                val rnd = java.util.Random(7)
                var y = 0f
                while (y < h) { p.color = Color.argb(18 + rnd.nextInt(22), if (rnd.nextBoolean()) 255 else 0, if (rnd.nextBoolean()) 255 else 0, 255); p.strokeWidth = density * 0.6f; c.drawLine(0f, y, w, y, p); y += density * (1f + rnd.nextFloat() * 1.6f) }
                p.style = Paint.Style.STROKE; p.strokeWidth = 2 * density; p.color = Color.parseColor("#80FFFFFF"); c.drawRoundRect(density, density, w - density, h - density, r, r, p)
                p.style = Paint.Style.FILL
            }
            1 -> { // storm: night sky, clouds and lightning
                p.shader = LinearGradient(0f, 0f, w, h, intArrayOf(Color.parseColor("#0B1030"), Color.parseColor("#22356E"), Color.parseColor("#0A0F26")), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p); p.shader = null
                drawPhoto(c, w, h)
                val rnd = java.util.Random(42)
                for (i in 0 until 14) { p.color = Color.argb(28, 150, 170, 230); c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, (30 + rnd.nextFloat() * 60) * density, p) }
                p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
                for (bolt in 0 until 2) {
                    path.reset(); var x = w * (0.35f + bolt * 0.33f); var y = -4f; path.moveTo(x, y)
                    while (y < h) { x += (rnd.nextFloat() - 0.5f) * 38 * density; y += (10 + rnd.nextFloat() * 18) * density; path.lineTo(x, y)
                        if (rnd.nextFloat() < 0.25f) { path.moveTo(x, y); path.lineTo(x + (rnd.nextFloat() - 0.3f) * 40 * density, y + 22 * density); path.moveTo(x, y) } }
                    p.color = Color.argb(70, 120, 160, 255); p.strokeWidth = 7 * density; c.drawPath(path, p)
                    p.color = Color.argb(200, 225, 235, 255); p.strokeWidth = 1.6f * density; c.drawPath(path, p)
                }
                p.style = Paint.Style.FILL
            }
            else -> { // neon grid
                c.drawColor(Color.parseColor("#020C05"))
                drawPhoto(c, w, h)
                p.color = Color.argb(40, 57, 255, 106); p.strokeWidth = density * 0.8f
                val step = 14 * density
                var x = 0f; while (x < w) { c.drawLine(x, 0f, x, h, p); x += step }
                var y = 0f; while (y < h) { c.drawLine(0f, y, w, y, p); y += step }
                p.color = Color.argb(22, 0, 0, 0); y = 0f; while (y < h) { c.drawRect(0f, y, w, y + density, p); y += 3 * density }
                p.shader = android.graphics.RadialGradient(w * 0.5f, h * 0.45f, w * 0.6f, Color.argb(60, 57, 255, 106), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * density; p.color = Color.parseColor("#39FF6A"); c.drawRoundRect(density, density, w - density, h - density, r, r, p)
                p.style = Paint.Style.FILL
            }
        }
        c.restore()
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Shared layout of the three retro skins: a title strip, a time window + a title window, and the spectrum below. */
private abstract class RetroSkin(
    override val id: Int, private val en: String, private val es: String, private val kind: Int,
    private val label: String, private val labelColor: String, private val lineColor: String,
    private val timeColor: String, private val textColor: String, private val subColor: String, private val windowEdge: String,
    private val font: Typeface,
) : Skin {
    override fun title(es: Boolean) = if (es) this.es else en
    override fun build(a: MainActivity, v: PlayerViews, card: LinearLayout): Deck? {
        // with a background photo the display windows are see-through, so the picture shows behind the text
        val winColor = if (SkinPhoto.get(a) != null) (a.th.lcd and 0x00FFFFFF) or 0x8C000000.toInt() else a.th.lcd
        val plate = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = FaceplateDrawable(kind, a.resources.displayMetrics.density, SkinPhoto.get(a)); setPadding(a.dp(10), a.dp(6), a.dp(10), a.dp(10)) }
        // title strip:  ═══ LABEL ═══
        val bar = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        fun line() = View(a).apply { background = GradientDrawable().apply { setColor(Color.parseColor(lineColor)); cornerRadius = a.dp(2).toFloat() } }
        bar.addView(line(), a.lp(0, a.dp(3), 1f))
        bar.addView(TextView(a).apply { text = label; textSize = 11f; letterSpacing = 0.25f; typeface = Typeface.create(font, Typeface.BOLD); setTextColor(Color.parseColor(labelColor)); setPadding(a.dp(10), 0, a.dp(10), 0) })
        bar.addView(line(), a.lp(0, a.dp(3), 1f))
        plate.addView(bar, a.lp(fullLP(), wrapLP(), 0f, 0, 0, 0, 6))
        fun window() = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(winColor); cornerRadius = a.dp(4).toFloat(); setStroke(a.dp(2), Color.parseColor(windowEdge)) }
            setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(4))
        }
        val row = LinearLayout(a)
        val tw = window()
        v.time.setTextColor(Color.parseColor(timeColor)); v.time.textSize = 24f; v.time.minWidth = 0; v.time.gravity = Gravity.CENTER
        v.time.typeface = Typeface.create(font, Typeface.BOLD); v.time.setShadowLayer(10f, 0f, 0f, Color.parseColor(timeColor))
        v.stateTv.setTextColor(Color.parseColor(subColor)); v.stateTv.textSize = 9f; v.stateTv.gravity = Gravity.CENTER; v.stateTv.typeface = font
        tw.addView(v.time, a.lp(fullLP(), wrapLP())); tw.addView(v.stateTv, a.lp(fullLP(), wrapLP()))
        row.addView(tw, a.lp(a.dp(112), fullLP(), 0f, 0, 0, 6))
        val iw = window()
        v.marq.setTextColor(Color.parseColor(textColor)); v.marq.textSize = 14f; v.marq.typeface = Typeface.create(font, Typeface.BOLD); v.marq.gravity = Gravity.START
        v.song.setTextColor(Color.parseColor(subColor)); v.song.textSize = 11f; v.song.setPadding(0, a.dp(2), 0, 0); v.song.gravity = Gravity.START; v.song.typeface = font
        multiline(v)
        iw.addView(v.marq, a.lp(fullLP(), wrapLP())); iw.addView(v.song, a.lp(fullLP(), wrapLP()))
        row.addView(iw, a.lp(0, a.dp(58), 1f))
        plate.addView(row, a.lp(fullLP(), a.dp(58)))
        val strip = LinearLayout(a).apply { background = GradientDrawable().apply { setColor(winColor); cornerRadius = a.dp(4).toFloat(); setStroke(a.dp(2), Color.parseColor(windowEdge)) }; setPadding(a.dp(6), a.dp(4), a.dp(6), a.dp(4)) }
        strip.addView(v.viz, a.lp(fullLP(), a.dp(40)))
        plate.addView(strip, a.lp(fullLP(), wrapLP(), 0f, 0, 6))
        card.addView(plate, a.lp(fullLP(), wrapLP()))
        return null
    }
}

/** Brushed-aluminium hi-fi: chrome keys, deep-blue display. */
private object SilverSkinImpl : RetroSkin(4, "Silver hi-fi 💿", "Hi-fi plateado 💿", 0, "FG · HI-FI", "#4A5058", "#8E959D",
    "#CFE0FF", "#FFFFFF", "#8FB8FF", "#5A6068", Typeface.SANS_SERIF) {
    override val theme: Theme? get() = SILVER
    override fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {
        styleKeys(a, ctrl, "#F6F8FA", "#A4AAB1", "#6E747B", "#23272C", 20)
        playBtn.setTextColor(Color.parseColor("#2D5BD0"))
    }
}
val SilverSkin: Skin get() = SilverSkinImpl

/** Late-90s desktop player on a stormy night: pixel-green display, yellow spectrum, bevelled grey keys. */
private object StormSkinImpl : RetroSkin(5, "Storm 90s ⚡", "Tormenta 90s ⚡", 1, "FGRADIO ⚡", "#E8ECF5", "#C9B23A",
    "#5CFF5C", "#7CFC00", "#B8C4E8", "#3A4A80", Typeface.MONOSPACE) {
    override val theme: Theme? get() = STORM
    override fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {
        bevelKeys(a, ctrl, "#B4BACB", "#7D8498", "#E6EAF4", "#22263A", "#1C2030")
        playBtn.setTextColor(Color.parseColor("#1FAF2F"))
    }
}
val StormSkin: Skin get() = StormSkinImpl

/** Green-on-black neon grid with scanlines. */
private object NeonGridSkinImpl : RetroSkin(6, "Neon grid 🟩", "Rejilla neón 🟩", 2, "FG//GRID", "#39FF6A", "#149A3A",
    "#39FF6A", "#B6FFC8", "#39FF6A", "#1F7A3A", Typeface.MONOSPACE) {
    override val theme: Theme? get() = NEON_GRID
    override fun styleControls(a: MainActivity, ctrl: LinearLayout, playBtn: TextView) {
        styleKeys(a, ctrl, "#0F3A1C", "#03140A", "#39FF6A", "#B6FFC8", 4)
        playBtn.setTextColor(Color.parseColor("#39FF6A"))
    }
}
val NeonGridSkin: Skin get() = NeonGridSkinImpl
