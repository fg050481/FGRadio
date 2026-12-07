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

/**
 * "Cassette deck" skin: a drawn compact cassette whose two reels turn while the radio plays
 * (the tape moves from one reel to the other when a local file plays). The normal info views
 * (station, song, time, state) are placed inside it, so every feature keeps working.
 */
class CassetteView(ctx: Context) : ViewGroup(ctx), Deck {

    override var playing = false
    override var progress = 0.5f // 0..1: how much tape is on the right reel

    lateinit var labelBox: View   // station + song, on the paper label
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

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val h = (w * 0.64f).toInt()
        setMeasuredDimension(w, h)
        fun exact(v: View, l: Float, t: Float, r: Float, b: Float) =
            v.measure(MeasureSpec.makeMeasureSpec((w * (r - l)).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((h * (b - t)).toInt(), MeasureSpec.EXACTLY))
        exact(labelBox, 0.10f, 0.095f, 0.90f, 0.265f)
        exact(timeBox, 0.38f, 0.695f, 0.62f, 0.80f)
        exact(stateBox, 0.25f, 0.84f, 0.75f, 0.935f)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        fun place(v: View, a: Float, bt: Float, c: Float, d: Float) = v.layout((w * a).toInt(), (h * bt).toInt(), (w * c).toInt(), (h * d).toInt())
        place(labelBox, 0.10f, 0.095f, 0.90f, 0.265f)
        place(timeBox, 0.38f, 0.695f, 0.62f, 0.80f)
        place(stateBox, 0.25f, 0.84f, 0.75f, 0.935f)
    }

    private fun reel(canvas: Canvas, cx: Float, cy: Float, tapeR: Float, hubR: Float, ang: Float) {
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#3B2A1C")
        canvas.drawCircle(cx, cy, tapeR, p)
        p.color = Color.parseColor("#55402B"); p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f
        canvas.drawCircle(cx, cy, tapeR - 2f, p)
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#ECE7DB")
        canvas.drawCircle(cx, cy, hubR, p)
        p.color = Color.parseColor("#1A1612")
        canvas.drawCircle(cx, cy, hubR * 0.62f, p)
        // six teeth of the hub, rotating
        p.color = Color.parseColor("#ECE7DB")
        for (i in 0 until 6) {
            val a = ang + i * (Math.PI.toFloat() / 3f)
            val x1 = cx + cos(a) * hubR * 0.40f; val y1 = cy + sin(a) * hubR * 0.40f
            val x2 = cx + cos(a) * hubR * 0.66f; val y2 = cy + sin(a) * hubR * 0.66f
            p.style = Paint.Style.STROKE; p.strokeWidth = hubR * 0.22f; p.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(x1, y1, x2, y2, p)
        }
        p.style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 16L else (now - last).coerceIn(0L, 80L)
        last = now

        // plastic body
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#2E2924")
        rect.set(0f, 0f, w, h); canvas.drawRoundRect(rect, w * 0.035f, w * 0.035f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#4A423A")
        rect.set(2f, 2f, w - 2f, h - 2f); canvas.drawRoundRect(rect, w * 0.035f, w * 0.035f, p)
        // corner screws
        p.style = Paint.Style.FILL
        for ((sx, sy) in listOf(0.04f to 0.06f, 0.96f to 0.06f, 0.04f to 0.94f, 0.96f to 0.94f)) {
            p.color = Color.parseColor("#8E8578"); canvas.drawCircle(fx(sx), fy(sy), w * 0.014f, p)
            p.color = Color.parseColor("#3A342D"); canvas.drawLine(fx(sx) - w * 0.009f, fy(sy), fx(sx) + w * 0.009f, fy(sy), p.apply { strokeWidth = 2f; style = Paint.Style.STROKE })
            p.style = Paint.Style.FILL
        }
        // paper label
        p.color = Color.parseColor("#E9DFC4")
        rect.set(fx(0.07f), fy(0.07f), fx(0.93f), fy(0.585f)); canvas.drawRoundRect(rect, w * 0.02f, w * 0.02f, p)
        p.color = Color.parseColor("#C0392B")
        rect.set(fx(0.07f), fy(0.07f), fx(0.93f), fy(0.088f)); canvas.drawRoundRect(rect, w * 0.01f, w * 0.01f, p)
        p.color = Color.parseColor("#E0A43A")
        rect.set(fx(0.07f), fy(0.088f), fx(0.93f), fy(0.098f)); canvas.drawRect(rect, p)
        p.color = Color.parseColor("#B9AE92"); p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f
        canvas.drawLine(fx(0.10f), fy(0.275f), fx(0.90f), fy(0.275f), p)
        p.style = Paint.Style.FILL

        // tape window
        p.color = Color.parseColor("#14110F")
        rect.set(fx(0.20f), fy(0.285f), fx(0.80f), fy(0.545f)); canvas.drawRoundRect(rect, w * 0.025f, w * 0.025f, p)
        val cy = fy(0.415f)
        val hubR = fy(0.062f); val maxR = fy(0.118f)
        val lx = fx(0.34f); val rx = fx(0.66f)
        val tl = hubR + (maxR - hubR) * (1f - progress).coerceIn(0f, 1f)
        val tr = hubR + (maxR - hubR) * progress.coerceIn(0f, 1f)
        if (playing) {
            // the reel with less tape turns faster
            angL += dt * 0.0045f * (maxR / tl); angR += dt * 0.0045f * (maxR / tr)
        }
        // tape path to the bottom rollers
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#3B2A1C")
        canvas.drawLine(lx - tl * 0.7f, cy + tl * 0.7f, fx(0.27f), fy(0.545f), p)
        canvas.drawLine(rx + tr * 0.7f, cy + tr * 0.7f, fx(0.73f), fy(0.545f), p)
        p.style = Paint.Style.FILL
        reel(canvas, lx, cy, tl, hubR, angL)
        reel(canvas, rx, cy, tr, hubR, angR)
        // window glass reflection
        p.color = Color.argb(28, 255, 255, 255)
        path.reset(); path.moveTo(fx(0.22f), fy(0.295f)); path.lineTo(fx(0.46f), fy(0.295f)); path.lineTo(fx(0.38f), fy(0.535f)); path.lineTo(fx(0.22f), fy(0.535f)); path.close()
        canvas.drawPath(path, p)

        // lower trapezoid with the two holes and rollers
        p.color = Color.parseColor("#1D1915")
        path.reset(); path.moveTo(fx(0.17f), fy(0.99f)); path.lineTo(fx(0.83f), fy(0.99f)); path.lineTo(fx(0.77f), fy(0.62f)); path.lineTo(fx(0.23f), fy(0.62f)); path.close()
        canvas.drawPath(path, p)
        p.color = Color.parseColor("#0C0A08")
        canvas.drawCircle(fx(0.30f), fy(0.80f), fy(0.045f), p); canvas.drawCircle(fx(0.70f), fy(0.80f), fy(0.045f), p)
        p.color = Color.parseColor("#8E8578")
        canvas.drawCircle(fx(0.27f), fy(0.62f), fy(0.022f), p); canvas.drawCircle(fx(0.73f), fy(0.62f), fy(0.022f), p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#3B2A1C")
        canvas.drawLine(fx(0.27f), fy(0.64f), fx(0.73f), fy(0.64f), p)
        p.style = Paint.Style.FILL
        // counter window background (the time TextView sits on top)
        p.color = Color.parseColor("#0E0B08")
        rect.set(fx(0.38f), fy(0.695f), fx(0.62f), fy(0.80f)); canvas.drawRoundRect(rect, w * 0.012f, w * 0.012f, p)

        if (playing) postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); last = 0L; invalidate() }
}
