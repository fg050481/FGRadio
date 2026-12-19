package com.fgradio.app

import android.graphics.Color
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
    val all: List<Skin> by lazy { listOf(DefaultSkin, CassetteSkin, ReelSkin, RobotSkin) }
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

/** Puts a fixed-shape deck view in the middle of the available width (used when it is drawn smaller than the screen). */
private fun centered(a: MainActivity, v: View): FrameLayout = FrameLayout(a).apply {
    addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
}

object DefaultSkin : Skin {
    override val id = 0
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
