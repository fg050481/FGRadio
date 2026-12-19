package com.fgradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.widget.TextView
import kotlin.math.min
import kotlin.math.sin

/**
 * A transport key (⏮ ▶ ⏸ ⏹ ⏭) whose symbol is drawn as a shape, so every key has the same size and style
 * (emoji fonts drew ⏸ and ⏹ as big orange pictures). The symbol uses the key's text colour.
 */
class IconKey(ctx: Context, val icon: Int) : TextView(ctx) {
    companion object { const val PREV = 0; const val PLAY = 1; const val PAUSE = 2; const val STOP = 3; const val NEXT = 4 }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val s = min(w, h) * 0.36f          // symbol size
        val cx = w / 2; val cy = h / 2
        p.color = currentTextColor; p.style = Paint.Style.FILL
        fun tri(left: Float, right: Float, pointRight: Boolean) {
            path.reset()
            if (pointRight) { path.moveTo(left, cy - s / 2); path.lineTo(right, cy); path.lineTo(left, cy + s / 2) }
            else { path.moveTo(right, cy - s / 2); path.lineTo(left, cy); path.lineTo(right, cy + s / 2) }
            path.close(); c.drawPath(path, p)
        }
        val bar = s * 0.22f
        when (icon) {
            PLAY -> tri(cx - s * 0.42f, cx + s * 0.5f, true)
            PAUSE -> { c.drawRect(cx - s * 0.4f, cy - s / 2, cx - s * 0.4f + s * 0.28f, cy + s / 2, p); c.drawRect(cx + s * 0.12f, cy - s / 2, cx + s * 0.4f, cy + s / 2, p) }
            STOP -> c.drawRect(cx - s * 0.42f, cy - s * 0.42f, cx + s * 0.42f, cy + s * 0.42f, p)
            PREV -> { c.drawRect(cx - s * 0.62f, cy - s / 2, cx - s * 0.62f + bar, cy + s / 2, p); tri(cx - s * 0.4f, cx + s * 0.62f, false) }
            NEXT -> { tri(cx - s * 0.62f, cx + s * 0.4f, true); c.drawRect(cx + s * 0.62f - bar, cy - s / 2, cx + s * 0.62f, cy + s / 2, p) }
        }
    }
}

/**
 * The time display. For live radio (text "LIVE") it draws an animated broadcast sign instead:
 * a red dot with radio waves going out on both sides (lighting up one after another) and LIVE under it.
 */
class LiveTimeView(ctx: Context) : TextView(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val red = Color.parseColor("#FF2E2E")
    private val oval = RectF()

    override fun onDraw(c: Canvas) {
        if (text?.toString() != "LIVE") { super.onDraw(c); return }
        val w = (width - paddingLeft - paddingRight).toFloat(); val h = (height - paddingTop - paddingBottom).toFloat()
        c.save(); c.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        val t = SystemClock.uptimeMillis() / 1000f
        val cx = w / 2
        // "LIVE" at the bottom
        p.style = Paint.Style.FILL; p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.CENTER
        p.textSize = min(h * 0.34f, w * 0.30f); p.letterSpacing = 0.08f
        p.color = red; p.alpha = 255
        c.drawText("LIVE", cx, h - p.descent() * 0.6f, p)
        // dot + waves above it
        val top = h - p.textSize * 1.15f
        val cy = top * 0.52f
        val r = min(top * 0.16f, w * 0.06f)
        val blink = 0.5f + 0.5f * sin(t * 6.3f)          // ~1 flash per second
        p.alpha = (40 + 60 * blink).toInt(); c.drawCircle(cx, cy, r * 1.9f, p)   // glow
        p.alpha = (150 + 105 * blink).toInt(); c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.5f; p.strokeCap = Paint.Cap.ROUND
        val step = ((t * 3f) % 4f).toInt()                 // waves light up from the inside out
        for (i in 0 until 3) {
            val rr = r * (2.0f + i * 1.35f)
            if (rr * 0.62f > cy + r * 0.3f || rr > w / 2 - p.strokeWidth) break
            p.alpha = if (i < step) 255 else 70
            oval.set(cx - rr, cy - rr, cx + rr, cy + rr)
            c.drawArc(oval, -38f, 76f, false, p)
            c.drawArc(oval, 142f, 76f, false, p)
        }
        p.style = Paint.Style.FILL
        c.restore()
        if (isShown) postInvalidateDelayed(50)
    }
}
