package com.fgradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * "Robo-head" skin (original design): a mint-green robot head. The forehead is a black screen (station / song / time),
 * both ears are speaker cones that pulse with the music, the eyes look around, the antenna blinks and the mouth is an LED equalizer.
 */
class RobotHeadView(ctx: Context) : ViewGroup(ctx), Deck {
    override var playing = false
    override var progress = 0.5f
    var spectrum: (() -> FloatArray?)? = null
    lateinit var labelBox: View
    lateinit var timeBox: View
    lateinit var stateBox: View

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var lvL = 0f; private var lvR = 0f
    private val bars = FloatArray(14)
    private var t = 0f
    private var last = 0L
    private var look = 0f; private var lookTo = 0f; private var nextLook = 0L

    init { setWillNotDraw(false) }

    /** Most height (px) it may take; 0 = no limit. */
    var maxH = 0

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        // keeps its shape; if it would be taller than maxH, it is drawn smaller (and centred by its parent)
        var w = MeasureSpec.getSize(wSpec)
        var h = (w * 0.98f).toInt()
        if (maxH in 1 until h) { h = maxH; w = (h / 0.98f).toInt() }
        setMeasuredDimension(w, h)
        fun ex(v: View, l: Float, tp: Float, rr: Float, b: Float) =
            v.measure(MeasureSpec.makeMeasureSpec((w * (rr - l)).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((h * (b - tp)).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY))
        ex(labelBox, 0.255f, 0.165f, 0.745f, 0.300f)
        ex(timeBox, 0.255f, 0.305f, 0.50f, 0.385f)
        ex(stateBox, 0.50f, 0.305f, 0.745f, 0.385f)
    }

    override fun onLayout(changed: Boolean, l: Int, tp: Int, rr: Int, b: Int) {
        val w = rr - l; val h = b - tp
        fun pl(v: View, a: Float, bt: Float, c: Float, d: Float) = v.layout((w * a).toInt(), (h * bt).toInt(), (w * c).toInt(), (h * d).toInt())
        pl(labelBox, 0.255f, 0.165f, 0.745f, 0.300f)
        pl(timeBox, 0.255f, 0.305f, 0.50f, 0.385f)
        pl(stateBox, 0.50f, 0.305f, 0.745f, 0.385f)
    }

    private fun level(sp: FloatArray?, low: Boolean): Float {
        if (!playing) return 0f
        if (sp == null || sp.size < 8) return 0.25f + Random.nextFloat() * 0.45f
        val half = sp.size / 2
        var a = 0f; var n = 0
        val range = if (low) 0 until half else half until sp.size
        for (i in range) { a += sp[i]; n++ }
        return if (n == 0) 0f else (a / n * (if (low) 2.4f else 3.6f)).coerceIn(0f, 1f)
    }

    private fun speaker(c: Canvas, cx: Float, cy: Float, R: Float, lv: Float) {
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#12302B"); c.drawCircle(cx, cy, R, p)
        p.color = Color.parseColor("#2F6F63"); c.drawCircle(cx, cy, R * 0.86f, p)
        val cone = R * (0.58f + lv * 0.08f)
        p.color = Color.parseColor("#0B1F1C"); c.drawCircle(cx, cy, cone, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = R * 0.06f; p.color = Color.parseColor("#3FA08E")
        c.drawCircle(cx, cy, cone * 0.8f, p); c.drawCircle(cx, cy, cone * 0.52f, p)
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#5BE3C9"); c.drawCircle(cx, cy, cone * (0.22f + lv * 0.12f), p)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 16L else (now - last).coerceIn(0L, 80L); last = now
        t += dt / 1000f
        val sp = spectrum?.invoke()
        val tl = level(sp, true); val tr = level(sp, false)
        lvL += (tl - lvL) * (if (tl > lvL) 0.35f else 0.10f)
        lvR += (tr - lvR) * (if (tr > lvR) 0.35f else 0.10f)
        for (i in bars.indices) {
            val x = i / (bars.size - 1f)
            val src = if (sp != null && sp.size >= 16 && playing) sp[(x * 40).toInt().coerceIn(0, sp.size - 1)] else if (playing) 0.2f + Random.nextFloat() * 0.6f else 0f
            bars[i] += (src - bars[i]) * (if (src > bars[i]) 0.4f else 0.12f)
        }
        if (playing && now > nextLook) { lookTo = (Random.nextFloat() - 0.5f) * 2f; nextLook = now + 900 + Random.nextLong(1800) }
        if (!playing) lookTo = 0f
        look += (lookTo - look) * 0.12f

        // antenna
        p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.012f; p.color = Color.parseColor("#6FB5A6")
        c.drawLine(w * 0.5f, h * 0.085f, w * 0.5f, h * 0.035f, p)
        val blink = playing && sin(t * 6f) > 0f
        p.style = Paint.Style.FILL; p.color = if (blink) Color.parseColor("#FF5A4D") else Color.parseColor("#7A2B26")
        c.drawCircle(w * 0.5f, h * 0.03f, w * 0.022f, p)

        // ears (speakers) + side brackets
        val sr = w * 0.085f; val sy = h * 0.52f
        p.color = Color.parseColor("#4E9C8D"); r.set(w * 0.10f, h * 0.42f, w * 0.20f, h * 0.62f); c.drawRoundRect(r, w * 0.02f, w * 0.02f, p)
        r.set(w * 0.80f, h * 0.42f, w * 0.90f, h * 0.62f); c.drawRoundRect(r, w * 0.02f, w * 0.02f, p)
        speaker(c, w * 0.085f, sy, sr, lvL); speaker(c, w * 0.915f, sy, sr, lvR)

        // head
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#8FE3CF")
        r.set(w * 0.17f, h * 0.085f, w * 0.83f, h * 0.985f); c.drawRoundRect(r, w * 0.09f, w * 0.09f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.014f; p.color = Color.parseColor("#2F6F63"); c.drawRoundRect(r, w * 0.09f, w * 0.09f, p)
        // forehead screen
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#2F6F63"); r.set(w * 0.225f, h * 0.135f, w * 0.775f, h * 0.425f); c.drawRoundRect(r, w * 0.03f, w * 0.03f, p)
        p.color = Color.parseColor("#05100E"); r.set(w * 0.24f, h * 0.15f, w * 0.76f, h * 0.41f); c.drawRoundRect(r, w * 0.02f, w * 0.02f, p)
        p.strokeWidth = 1f; p.style = Paint.Style.STROKE; p.color = Color.argb(22, 120, 255, 220)
        var yy = h * 0.155f; while (yy < h * 0.405f) { c.drawLine(w * 0.25f, yy, w * 0.75f, yy, p); yy += 4f }
        // progress line on the screen's bottom edge
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#1B3B35"); r.set(w * 0.255f, h * 0.395f, w * 0.745f, h * 0.402f); c.drawRect(r, p)
        p.color = Color.parseColor("#5BE3C9"); r.set(w * 0.255f, h * 0.395f, w * (0.255f + 0.49f * progress.coerceIn(0f, 1f)), h * 0.402f); c.drawRect(r, p)

        // eyes
        val ey = h * 0.535f; val er = w * 0.075f
        for (sx in floatArrayOf(0.36f, 0.64f)) {
            p.style = Paint.Style.FILL; p.color = Color.parseColor("#F4FFFB"); c.drawCircle(w * sx, ey, er, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.01f; p.color = Color.parseColor("#2F6F63"); c.drawCircle(w * sx, ey, er, p)
            val lid = if (playing && abs(sin(t * 0.9f)) > 0.985f) 0.15f else 1f // occasional blink
            p.style = Paint.Style.FILL; p.color = Color.parseColor("#0B1F1C")
            r.set(w * sx + look * er * 0.35f - er * 0.42f, ey - er * 0.42f * lid, w * sx + look * er * 0.35f + er * 0.42f, ey + er * 0.42f * lid)
            c.drawOval(r, p)
            p.color = Color.WHITE; c.drawCircle(w * sx + look * er * 0.35f - er * 0.14f, ey - er * 0.16f * lid, er * 0.1f, p)
        }
        // cheeks
        p.color = Color.argb(70, 255, 120, 140); c.drawCircle(w * 0.27f, h * 0.62f, w * 0.03f, p); c.drawCircle(w * 0.73f, h * 0.62f, w * 0.03f, p)

        // LED mouth (mini equalizer)
        p.color = Color.parseColor("#0B1F1C"); r.set(w * 0.29f, h * 0.68f, w * 0.71f, h * 0.9f); c.drawRoundRect(r, w * 0.03f, w * 0.03f, p)
        val bw = (w * 0.40f) / bars.size; val rows = 6
        val rh = (h * 0.2f) / rows
        for (i in bars.indices) {
            val lit = (bars[i] * rows + 0.4f).toInt().coerceIn(if (playing) 1 else 0, rows)
            for (k in 0 until rows) {
                p.color = if (k < lit) (if (k >= rows - 1) Color.parseColor("#FF7A59") else if (k >= rows - 3) Color.parseColor("#FFD24A") else Color.parseColor("#5BF0A8")) else Color.argb(36, 255, 255, 255)
                val x = w * 0.30f + i * bw; val y = h * 0.89f - (k + 1) * rh
                r.set(x + bw * 0.12f, y + rh * 0.12f, x + bw * 0.88f, y + rh * 0.88f); c.drawRect(r, p)
            }
        }
        if (playing || lvL > 0.02f || lvR > 0.02f) postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); last = 0L; invalidate() }
}
