package com.fgradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * "Cassette deck" skin: a drawn compact cassette (textured shell, index label, colour band, tape window)
 * whose reels turn slowly while the radio plays; the tape moves from one reel to the other when a local file plays.
 * The normal info views (station, song, time, state) are placed inside it, so every feature keeps working.
 */
class CassetteView(ctx: Context) : ViewGroup(ctx), Deck {

    override var playing = false
    override var progress = 0.5f // 0..1: how much tape is on the right reel

    lateinit var labelBox: View   // station + song, handwritten-style on the index label
    lateinit var timeBox: View    // counter window
    lateinit var stateBox: View   // small status line

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private var angL = 0f
    private var angR = 0f
    private var last = 0L

    init { setWillNotDraw(false) }

    private fun fx(f: Float) = width * f
    private fun fy(f: Float) = height * f

    private val LB = floatArrayOf(0.10f, 0.112f, 0.90f, 0.262f)
    private val TB = floatArrayOf(0.38f, 0.735f, 0.62f, 0.835f)
    private val SB = floatArrayOf(0.25f, 0.865f, 0.75f, 0.96f)

    /** Most height (px) it may take; 0 = no limit. */
    var maxH = 0

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        // keeps its shape; if it would be taller than maxH, it is drawn smaller (and centred by its parent)
        var w = MeasureSpec.getSize(wSpec)
        var h = (w * 0.64f).toInt()
        if (maxH in 1 until h) { h = maxH; w = (h / 0.64f).toInt() }
        setMeasuredDimension(w, h)
        fun exact(v: View, a: FloatArray) =
            v.measure(MeasureSpec.makeMeasureSpec((w * (a[2] - a[0])).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((h * (a[3] - a[1])).toInt(), MeasureSpec.EXACTLY))
        exact(labelBox, LB); exact(timeBox, TB); exact(stateBox, SB)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        fun place(v: View, a: FloatArray) = v.layout((w * a[0]).toInt(), (h * a[1]).toInt(), (w * a[2]).toInt(), (h * a[3]).toInt())
        place(labelBox, LB); place(timeBox, TB); place(stateBox, SB)
    }

    private fun reel(canvas: Canvas, cx: Float, cy: Float, tapeR: Float, hubR: Float, ang: Float) {
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#3B2A1C")
        canvas.drawCircle(cx, cy, tapeR, p)
        p.color = Color.parseColor("#55402B"); p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f
        canvas.drawCircle(cx, cy, tapeR - 2f, p)
        // silver ring + white hub
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#9FA6AD"); canvas.drawCircle(cx, cy, hubR * 1.18f, p)
        p.color = Color.parseColor("#ECE7DB"); canvas.drawCircle(cx, cy, hubR, p)
        p.color = Color.parseColor("#1A1612"); canvas.drawCircle(cx, cy, hubR * 0.62f, p)
        p.color = Color.parseColor("#ECE7DB")
        for (i in 0 until 6) {
            val a = ang + i * (Math.PI.toFloat() / 3f)
            p.style = Paint.Style.STROKE; p.strokeWidth = hubR * 0.22f; p.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(cx + cos(a) * hubR * 0.40f, cy + sin(a) * hubR * 0.40f, cx + cos(a) * hubR * 0.66f, cy + sin(a) * hubR * 0.66f, p)
        }
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#7C858E"); canvas.drawCircle(cx, cy, hubR * 0.16f, p)
    }

    private fun screw(c: Canvas, x: Float, y: Float, r: Float) {
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#8E8578"); c.drawCircle(x, y, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Color.parseColor("#2E2924")
        c.drawLine(x - r * 0.6f, y - r * 0.6f, x + r * 0.6f, y + r * 0.6f, p); c.drawLine(x - r * 0.6f, y + r * 0.6f, x + r * 0.6f, y - r * 0.6f, p)
        p.style = Paint.Style.FILL
    }

    /** fine woven-grille texture */
    private fun grille(c: Canvas, l: Float, t: Float, r: Float, b: Float, alpha: Int) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = Color.argb(alpha, 255, 255, 255)
        var x = l; while (x < r) { c.drawLine(x, t, x, b, p); x += 6f }
        var y = t; while (y < b) { c.drawLine(l, y, r, y, p); y += 6f }
        p.style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 16L else (now - last).coerceIn(0L, 80L)
        last = now

        // plastic shell with texture and a soft inner bevel
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#2F2A25")
        rect.set(0f, 0f, w, h); canvas.drawRoundRect(rect, w * 0.035f, w * 0.035f, p)
        grille(canvas, w * 0.02f, h * 0.02f, w * 0.98f, h * 0.98f, 14)
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.parseColor("#4F463D")
        rect.set(2f, 2f, w - 2f, h - 2f); canvas.drawRoundRect(rect, w * 0.035f, w * 0.035f, p)
        for ((sx, sy) in listOf(0.045f to 0.065f, 0.955f to 0.065f, 0.045f to 0.935f, 0.955f to 0.935f)) screw(canvas, fx(sx), fy(sy), w * 0.016f)
        // corner tape-guide discs at the bottom
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#6F675C")
        canvas.drawCircle(fx(0.105f), fy(0.86f), w * 0.035f, p); canvas.drawCircle(fx(0.895f), fy(0.86f), w * 0.035f, p)
        p.strokeWidth = 2f; canvas.drawCircle(fx(0.105f), fy(0.86f), w * 0.02f, p); canvas.drawCircle(fx(0.895f), fy(0.86f), w * 0.02f, p)
        p.style = Paint.Style.FILL

        // paper label: index area (ruled), colour band, bottom strip
        p.color = Color.parseColor("#EFE8D4")
        rect.set(fx(0.07f), fy(0.075f), fx(0.93f), fy(0.70f)); canvas.drawRoundRect(rect, w * 0.018f, w * 0.018f, p)
        p.color = Color.parseColor("#1E7F86")
        rect.set(fx(0.07f), fy(0.275f), fx(0.93f), fy(0.585f)); canvas.drawRect(rect, p)
        p.color = Color.parseColor("#E9A23B")
        rect.set(fx(0.07f), fy(0.272f), fx(0.93f), fy(0.279f)); canvas.drawRect(rect, p)
        // index ruling + tiny caption
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = Color.parseColor("#AFC3D6")
        canvas.drawLine(fx(0.10f), fy(0.165f), fx(0.90f), fy(0.165f), p)
        canvas.drawLine(fx(0.10f), fy(0.215f), fx(0.90f), fy(0.215f), p)
        canvas.drawLine(fx(0.10f), fy(0.265f), fx(0.90f), fy(0.265f), p)
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#4A4A4A"); p.textSize = h * 0.032f; p.textAlign = Paint.Align.LEFT; p.letterSpacing = 0.12f
        canvas.drawText("INDEX", fx(0.10f), fy(0.108f), p)
        p.letterSpacing = 0f

        // tape window (dark), reels, middle viewing window
        p.color = Color.parseColor("#14110F")
        rect.set(fx(0.20f), fy(0.292f), fx(0.80f), fy(0.558f)); canvas.drawRoundRect(rect, w * 0.025f, w * 0.025f, p)
        val cy = fy(0.425f)
        val hubR = fy(0.058f); val maxR = fy(0.118f)
        val lx = fx(0.335f); val rx = fx(0.665f)
        val tl = hubR + (maxR - hubR) * (1f - progress).coerceIn(0f, 1f)
        val tr = hubR + (maxR - hubR) * progress.coerceIn(0f, 1f)
        if (playing) { // slow, calm movement; the reel with less tape turns a bit faster
            angL += dt * 0.0016f * (maxR / tl); angR += dt * 0.0016f * (maxR / tr)
        }
        // middle viewing window showing the tape pack
        p.color = Color.parseColor("#2A2623"); rect.set(fx(0.435f), fy(0.305f), fx(0.565f), fy(0.545f)); canvas.drawRoundRect(rect, 8f, 8f, p)
        p.color = Color.parseColor("#C98E3E"); val tw = fx(0.03f) + fx(0.05f) * progress
        rect.set(fx(0.5f) - tw / 2f, fy(0.31f), fx(0.5f) + tw / 2f, fy(0.54f)); canvas.drawRect(rect, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f; p.color = Color.argb(120, 255, 255, 255)
        for (i in 0..6) { val yy = fy(0.33f + i * 0.033f); canvas.drawLine(fx(0.445f), yy, fx(0.455f), yy, p); canvas.drawLine(fx(0.545f), yy, fx(0.555f), yy, p) }
        p.style = Paint.Style.FILL
        reel(canvas, lx, cy, tl, hubR, angL)
        reel(canvas, rx, cy, tr, hubR, angR)
        // glass glint
        p.color = Color.argb(26, 255, 255, 255)
        path.reset(); path.moveTo(fx(0.22f), fy(0.30f)); path.lineTo(fx(0.42f), fy(0.30f)); path.lineTo(fx(0.34f), fy(0.55f)); path.lineTo(fx(0.22f), fy(0.55f)); path.close()
        canvas.drawPath(path, p)

        // side letter + bottom strip of the label
        p.color = Color.parseColor("#E9F4F4"); p.textSize = h * 0.11f; p.isFakeBoldText = true; p.textAlign = Paint.Align.CENTER
        canvas.drawText("A", fx(0.135f), fy(0.505f), p)
        p.isFakeBoldText = false
        p.color = Color.parseColor("#2B2B2B"); p.textSize = h * 0.03f; p.textAlign = Paint.Align.LEFT; p.letterSpacing = 0.06f
        canvas.drawText("TYPE I · NORMAL", fx(0.10f), fy(0.66f), p)
        p.letterSpacing = 0f
        p.color = Color.parseColor("#1E7F86"); p.style = Paint.Style.FILL
        path.reset(); path.moveTo(fx(0.47f), fy(0.625f)); path.lineTo(fx(0.54f), fy(0.625f)); path.lineTo(fx(0.54f), fy(0.60f)); path.lineTo(fx(0.60f), fy(0.645f)); path.lineTo(fx(0.54f), fy(0.69f)); path.lineTo(fx(0.54f), fy(0.665f)); path.lineTo(fx(0.47f), fy(0.665f)); path.close()
        canvas.drawPath(path, p)
        p.color = Color.parseColor("#1E7F86"); p.textSize = h * 0.075f; p.isFakeBoldText = true; p.textAlign = Paint.Align.RIGHT
        canvas.drawText("FGRADIO", fx(0.90f), fy(0.675f), p)
        p.isFakeBoldText = false

        // lower trapezoid: textured, with two holes, rollers and a centre screw
        p.color = Color.parseColor("#26211C")
        path.reset(); path.moveTo(fx(0.17f), fy(0.99f)); path.lineTo(fx(0.83f), fy(0.99f)); path.lineTo(fx(0.77f), fy(0.715f)); path.lineTo(fx(0.23f), fy(0.715f)); path.close()
        canvas.drawPath(path, p)
        canvas.save(); canvas.clipPath(path); grille(canvas, fx(0.17f), fy(0.715f), fx(0.83f), fy(0.99f), 22); canvas.restore()
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#0C0A08")
        canvas.drawCircle(fx(0.30f), fy(0.865f), fy(0.04f), p); canvas.drawCircle(fx(0.70f), fy(0.865f), fy(0.04f), p)
        p.color = Color.parseColor("#9A9186")
        canvas.drawCircle(fx(0.27f), fy(0.715f), fy(0.02f), p); canvas.drawCircle(fx(0.73f), fy(0.715f), fy(0.02f), p)
        screw(canvas, fx(0.5f), fy(0.972f), w * 0.011f)
        // counter window background (time text sits on top)
        p.color = Color.parseColor("#0E0B08")
        rect.set(fx(0.38f), fy(0.735f), fx(0.62f), fy(0.835f)); canvas.drawRoundRect(rect, w * 0.012f, w * 0.012f, p)

        if (playing) postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); last = 0L; invalidate() }
}

/** Vertical LED level meter (green → amber → red), driven by the visualizer spectrum. */
class LedMeterView(ctx: Context, private val low: Boolean) : View(ctx) {
    var playing = false
    var spectrum: (() -> FloatArray?)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = 0f
    private val SEG = 12

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val sp = spectrum?.invoke()
        val target = if (!playing) 0f else if (sp != null && sp.size >= 8) {
            val half = sp.size / 2
            val range = if (low) 0 until half else half until sp.size
            var a = 0f; for (i in range) a += sp[i]
            (a / range.count() * (if (low) 2.4f else 3.6f)).coerceIn(0f, 1f)
        } else 0.3f + Random.nextFloat() * 0.45f
        level += (target - level) * (if (target > level) 0.35f else 0.10f)
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#14181B")
        c.drawRoundRect(RectF(0f, 0f, w, h), 8f, 8f, p)
        val gap = h * 0.012f; val sh = (h - gap * (SEG + 1)) / SEG
        val lit = (level * SEG + 0.5f).toInt()
        for (i in 0 until SEG) {
            val on = i < lit
            val col = when { i >= SEG - 2 -> "#E04B3A"; i >= SEG - 4 -> "#F2B134"; else -> "#6DE04A" }
            p.color = if (on) Color.parseColor(col) else Color.argb(40, 255, 255, 255)
            val y = h - gap - (i + 1) * sh - i * gap
            c.drawRoundRect(RectF(w * 0.18f, y, w * 0.82f, y + sh), 3f, 3f, p)
        }
        if (playing || level > 0.02f) postInvalidateOnAnimation()
    }
}
