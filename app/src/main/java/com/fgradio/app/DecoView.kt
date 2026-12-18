package com.fgradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/** Seasonal decoration: a few symbols (snow, leaves, petals…) drifting down over the screen. Doesn't take touches. */
class DecoView(ctx: Context, private val symbols: String) : View(ctx) {
    private class P(var x: Float, var y: Float, val speed: Float, val size: Float, val sway: Float, val phase: Float, val ch: String, val alpha: Int)

    private val glyphs = symbols.codePoints().toArray().map { String(Character.toChars(it)) }.filter { it.isNotBlank() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val parts = ArrayList<P>()
    private var last = 0L
    private val density = ctx.resources.displayMetrics.density

    init {
        isClickable = false; isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun spawn(top: Boolean): P {
        val w = width.coerceAtLeast(1).toFloat(); val h = height.coerceAtLeast(1).toFloat()
        return P(
            Random.nextFloat() * w, if (top) -Random.nextFloat() * 40 * density else Random.nextFloat() * h,
            (18 + Random.nextFloat() * 30) * density, (10 + Random.nextFloat() * 10) * density,
            (6 + Random.nextFloat() * 14) * density, Random.nextFloat() * 6.28f,
            glyphs[Random.nextInt(glyphs.size)], 70 + Random.nextInt(90)
        )
    }

    override fun onDraw(c: Canvas) {
        if (glyphs.isEmpty() || width == 0) return
        val now = System.nanoTime()
        val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
        last = now
        val count = ((width * height) / (95_000f * density * density)).toInt().coerceIn(10, 26)
        while (parts.size < count) parts.add(spawn(false))
        val t = now / 1e9f
        for (i in parts.indices) {
            var p = parts[i]
            p.y += p.speed * dt
            if (p.y > height + p.size) { p = spawn(true); parts[i] = p }
            paint.textSize = p.size
            paint.alpha = p.alpha
            c.drawText(p.ch, p.x + sin(t * 0.8f + p.phase) * p.sway, p.y, paint)
        }
        postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); last = 0L }
}
