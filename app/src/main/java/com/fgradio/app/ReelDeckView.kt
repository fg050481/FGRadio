package com.fgradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Common face for the animated deck skins (so the activity can drive either one). */
interface Deck {
    var playing: Boolean
    var progress: Float
}

/**
 * "Studio reel" skin (original design): two big aluminium reels that turn while playing, two analog VU meters
 * whose needles follow the audio, and a green LED display for station / song / time.
 */
class ReelDeckView(ctx: Context) : ViewGroup(ctx), Deck {

    override var playing = false
    override var progress = 0.5f
    var spectrum: (() -> FloatArray?)? = null

    lateinit var labelBox: View
    lateinit var timeBox: View
    lateinit var stateBox: View

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var ang = 0f
    private var last = 0L
    private var vuL = 0f; private var vuR = 0f
    private var tL = 0f; private var tR = 0f

    init { setWillNotDraw(false) }

    /** Most height (px) it may take; 0 = no limit. */
    var maxH = 0

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        // keeps its shape; if it would be taller than maxH, it is drawn smaller (and centred by its parent)
        var w = MeasureSpec.getSize(wSpec)
        var h = (w * 0.80f).toInt()
        if (maxH in 1 until h) { h = maxH; w = (h / 0.80f).toInt() }
        setMeasuredDimension(w, h)
        fun ex(v: View, l: Float, t: Float, rr: Float, b: Float) =
            v.measure(MeasureSpec.makeMeasureSpec((w * (rr - l)).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((h * (b - t)).toInt(), MeasureSpec.EXACTLY))
        ex(labelBox, 0.345f, 0.585f, 0.655f, 0.775f)
        ex(timeBox, 0.345f, 0.79f, 0.52f, 0.95f)
        ex(stateBox, 0.52f, 0.79f, 0.655f, 0.95f)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, rr: Int, b: Int) {
        val w = rr - l; val h = b - t
        fun pl(v: View, a: Float, bt: Float, c: Float, d: Float) = v.layout((w * a).toInt(), (h * bt).toInt(), (w * c).toInt(), (h * d).toInt())
        pl(labelBox, 0.345f, 0.585f, 0.655f, 0.775f)
        pl(timeBox, 0.345f, 0.79f, 0.52f, 0.95f)
        pl(stateBox, 0.52f, 0.79f, 0.655f, 0.95f)
    }

    private fun reel(c: Canvas, cx: Float, cy: Float, R: Float, a: Float) {
        // tape pack seen through the plate
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#2A1E16"); c.drawCircle(cx, cy, R * 0.9f, p)
        // aluminium plate with three windows
        p.color = Color.parseColor("#B9C1C9"); c.drawCircle(cx, cy, R, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = R * 0.05f; p.color = Color.parseColor("#E8EDF1"); c.drawCircle(cx, cy, R * 0.97f, p)
        p.style = Paint.Style.FILL
        for (i in 0 until 3) {
            val t = a + i * (2f * Math.PI.toFloat() / 3f)
            val hx = cx + cos(t) * R * 0.56f; val hy = cy + sin(t) * R * 0.56f
            p.color = Color.parseColor("#3A2A1E"); c.drawCircle(hx, hy, R * 0.27f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = R * 0.03f; p.color = Color.parseColor("#7C858E"); c.drawCircle(hx, hy, R * 0.27f, p)
            p.style = Paint.Style.FILL
        }
        // copper hub with three notches
        p.color = Color.parseColor("#C77D3A"); c.drawCircle(cx, cy, R * 0.2f, p)
        p.color = Color.parseColor("#6B3E17")
        for (i in 0 until 3) {
            val t = a * 1.0f + i * (2f * Math.PI.toFloat() / 3f) + 0.5f
            c.drawCircle(cx + cos(t) * R * 0.12f, cy + sin(t) * R * 0.12f, R * 0.045f, p)
        }
        p.color = Color.parseColor("#1A1410"); c.drawCircle(cx, cy, R * 0.06f, p)
    }

    private fun vu(c: Canvas, x: Float, y: Float, w: Float, h: Float, level: Float, tag: String) {
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#0F1215"); r.set(x - 5, y - 5, x + w + 5, y + h + 5); c.drawRoundRect(r, 10f, 10f, p)
        p.color = Color.parseColor("#EFE6CC"); r.set(x, y, x + w, y + h); c.drawRoundRect(r, 8f, 8f, p)
        val px = x + w / 2f; val py = y + h * 1.05f; val len = h * 0.86f
        for (i in 0..10) {
            val a = Math.toRadians((-50 + i * 10).toDouble()).toFloat()
            val red = i >= 8
            p.style = Paint.Style.STROKE; p.strokeWidth = if (i % 5 == 0) 3f else 2f; p.color = if (red) Color.parseColor("#C0392B") else Color.parseColor("#3B342A")
            c.drawLine(px + sin(a) * len * 0.80f, py - cos(a) * len * 0.80f, px + sin(a) * len * 0.93f, py - cos(a) * len * 0.93f, p)
        }
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#3B342A"); p.textSize = h * 0.2f; p.textAlign = Paint.Align.CENTER
        c.drawText("VU  $tag", px, y + h * 0.42f, p)
        // needle
        val a = Math.toRadians((-50.0 + 100.0 * level))
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#B3261E")
        c.save(); c.clipRect(x, y, x + w, y + h)
        c.drawLine(px, py, px + sin(a).toFloat() * len, py - cos(a).toFloat() * len, p)
        c.restore()
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#20262B"); c.drawCircle(px, y + h, h * 0.09f, p)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 16L else (now - last).coerceIn(0L, 80L); last = now
        if (playing) ang += dt * 0.0042f

        // brushed-metal body
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#1D2125"); r.set(0f, 0f, w, h); c.drawRoundRect(r, w * 0.03f, w * 0.03f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#3C444C"); r.set(2f, 2f, w - 2f, h - 2f); c.drawRoundRect(r, w * 0.03f, w * 0.03f, p)
        p.strokeWidth = 1f; p.color = Color.argb(18, 255, 255, 255)
        var yy = 6f; while (yy < h - 6f) { c.drawLine(8f, yy, w - 8f, yy, p); yy += 5f }

        val R = w * 0.19f; val cy = w * 0.215f
        // tape between the reels (passes the head block)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#3A2A1E")
        c.drawLine(w * 0.26f - R * 0.9f, cy + R * 0.5f, w * 0.40f, w * 0.44f, p)
        c.drawLine(w * 0.74f + R * 0.9f, cy + R * 0.5f, w * 0.60f, w * 0.44f, p)
        c.drawLine(w * 0.40f, w * 0.44f, w * 0.60f, w * 0.44f, p)
        reel(c, w * 0.26f, cy, R, ang)
        reel(c, w * 0.74f, cy, R, ang)

        // head block
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#2B3238"); r.set(w * 0.36f, w * 0.41f, w * 0.64f, w * 0.49f); c.drawRoundRect(r, 14f, 14f, p)
        p.color = Color.parseColor("#C77D3A"); for (i in 0 until 3) c.drawCircle(w * (0.43f + i * 0.07f), w * 0.45f, w * 0.014f, p)

        // VU meters follow the audio
        val sp = spectrum?.invoke()
        var lt: Float; var rt: Float
        if (playing) {
            if (sp != null && sp.size >= 8) {
                val half = sp.size / 2
                var a = 0f; var b = 0f
                for (i in 0 until half) a += sp[i]; for (i in half until sp.size) b += sp[i]
                lt = (a / half * 2.2f).coerceIn(0f, 1f); rt = (b / (sp.size - half) * 3.4f).coerceIn(0f, 1f)
            } else { lt = 0.35f + Random.nextFloat() * 0.4f; rt = 0.35f + Random.nextFloat() * 0.4f }
        } else { lt = 0f; rt = 0f }
        vuL += (lt - vuL) * (if (lt > vuL) 0.35f else 0.08f); vuR += (rt - vuR) * (if (rt > vuR) 0.35f else 0.08f)
        vu(c, w * 0.07f, w * 0.545f, w * 0.245f, w * 0.20f, vuL, "L")
        vu(c, w * 0.685f, w * 0.545f, w * 0.245f, w * 0.20f, vuR, "R")

        // LED display panel (text views sit on top)
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#050806"); r.set(w * 0.335f, w * 0.545f, w * 0.665f, w * 0.76f); c.drawRoundRect(r, 8f, 8f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Color.parseColor("#2E9A44"); c.drawRoundRect(r, 8f, 8f, p)

        // brand plate
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#C77D3A"); p.textAlign = Paint.Align.CENTER; p.textSize = w * 0.04f; p.isFakeBoldText = true
        p.letterSpacing = 0.25f
        c.drawText("FGRADIO  STUDIO", w * 0.5f, w * 0.775f + h * 0.0f - w * 0.0f + w * 0.0f, p.apply { alpha = 0 })
        p.alpha = 255; p.letterSpacing = 0f; p.isFakeBoldText = false

        if (playing) postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); last = 0L; invalidate() }
}
