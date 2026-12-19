package com.fgradio.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** Spectrum visualizer with several effects. Uses real FFT data when available, else a simulation. */
class VisualizerView(ctx: Context) : View(ctx) {

    companion object {
        val NAMES_EN = listOf("Bars", "Mirror", "Radial", "Area", "LED matrix", "Line", "Stars", "Spectrogram", "Pulse", "Dots", "Double wave", "Bubbles")
        val NAMES = listOf("Barras", "Espejo", "Radial", "Área", "Matriz LED", "Línea", "Estrellas", "Espectrograma", "Pulso", "Puntos", "Onda doble", "Burbujas")
    }

    var mode = 0
    var color = Color.GREEN
    var playing = false

    @Volatile var real: FloatArray? = null
    @Volatile var realAt = 0L

    private val vals = FloatArray(64)
    private val peaks = FloatArray(64)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var shader: Shader? = null
    private var rot = 0f
    private var frame = 0
    private var phase = 0f
    private var lastPulse = 0
    private val starA = FloatArray(90) { Random.nextFloat() * 6.283f }
    private val starD = FloatArray(90) { Random.nextFloat() * 300f }
    private val starS = FloatArray(90) { 0.4f + Random.nextFloat() * 1.4f }
    private val hist = Array(64) { FloatArray(28) }
    private val rings = ArrayList<FloatArray>()
    private val bubbles = ArrayList<FloatArray>()
    private val hsv = FloatArray(3)

    private fun bass() = (vals[0] + vals[1] + vals[2]) / 3f
    private fun hsvColor(h: Float, sat: Float, v: Float): Int { hsv[0] = h; hsv[1] = sat; hsv[2] = v; return Color.HSVToColor(hsv) }
    private fun heat(v: Float) = hsvColor(250f - 250f * v, 1f, 0.15f + 0.85f * v)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        shader = LinearGradient(
            0f, h.toFloat(), 0f, 0f,
            intArrayOf(color, Color.parseColor("#FFE23D"), Color.parseColor("#FF3B2D")),
            floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP
        )
    }

    fun refreshColor() {
        onSizeChanged(width, height, width, height)
    }

    private fun update(t: Long) {
        val r = real
        val live = r != null && SystemClock.uptimeMillis() - realAt < 500
        for (i in 0 until 64) {
            val target = if (live) r!![i]
            else if (playing) (0.25f + 0.55f * abs(sin(t / 380f + i * 0.7f)) * (0.6f + 0.4f * sin(t / 900f + i)) +
                    Random.nextFloat() * 0.12f) * (1f - i / 64f * 0.5f)
            else 0f
            vals[i] += (target - vals[i]) * (if (target > vals[i]) 0.5f else 0.2f)
            peaks[i] = max(peaks[i] - 0.012f, vals[i])
        }
    }

    private fun v(i: Int, n: Int) = vals[i * 64 / n].coerceIn(0f, 1f)

    /** Cover picture of the song playing (from the file): a faint full background + a small sharp copy in the corner. */
    var art: android.graphics.Bitmap? = null
        set(v) { field = v; invalidate() }
    /** true = song cover (faint background too); false = station logo (only the small square, on a light tile) */
    var artFaint = true
    /** shown in the corner when there's no picture: the station's flag (or 📻) */
    var badge: String? = null
        set(v) { field = v; invalidate() }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val artPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val artClip = Path()
    private fun drawArt(c: Canvas, w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val b = art
        if (b == null) {
            val t = badge ?: return
            val s = h * 0.5f
            badgePaint.textSize = s * 0.8f; badgePaint.alpha = 220
            c.drawText(t, w - h * 0.07f - s / 2, h * 0.07f + s * 0.8f, badgePaint)
            return
        }
        if (!artFaint) {
            val s = h * 0.55f; val m = h * 0.07f
            val dst = android.graphics.RectF(w - s - m, m, w - m, m + s)
            artPaint.alpha = 235
            badgePaint.color = Color.WHITE; badgePaint.alpha = 225
            c.drawRoundRect(dst, s * 0.14f, s * 0.14f, badgePaint)
            val k = minOf(dst.width() * 0.88f / b.width, dst.height() * 0.88f / b.height)
            val bw = b.width * k; val bh = b.height * k
            c.drawBitmap(b, null, android.graphics.RectF(dst.centerX() - bw / 2, dst.centerY() - bh / 2, dst.centerX() + bw / 2, dst.centerY() + bh / 2), artPaint)
            return
        }
        val k = maxOf(w / b.width, h / b.height)
        val cw = w / k; val ch = h / k
        val src = android.graphics.Rect(((b.width - cw) / 2).toInt(), ((b.height - ch) / 2).toInt(), ((b.width + cw) / 2).toInt(), ((b.height + ch) / 2).toInt())
        artPaint.alpha = 70
        c.drawBitmap(b, src, android.graphics.RectF(0f, 0f, w, h), artPaint)
        val s = h * 0.86f; val m = h * 0.07f
        val dst = android.graphics.RectF(w - s - m, m, w - m, m + s)
        artClip.reset(); artClip.addRoundRect(dst, s * 0.08f, s * 0.08f, Path.Direction.CW)
        c.save(); c.clipPath(artClip); artPaint.alpha = 235; c.drawBitmap(b, null, dst, artPaint); c.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        update(SystemClock.uptimeMillis())
        frame++
        p.shader = null
        p.style = Paint.Style.FILL
        drawArt(canvas, w, h)
        when (mode) {
            0 -> { // bars + peak caps
                val n = 32; val bw = w / n
                for (i in 0 until n) {
                    val bh = max(5f, v(i, n) * h)
                    p.shader = shader
                    canvas.drawRect(i * bw + 2, h - bh, (i + 1) * bw - 2, h, p)
                    p.shader = null; p.color = Color.parseColor("#E8ECF8")
                    val pk = max(5f, peaks[i * 2] * h)
                    canvas.drawRect(i * bw + 2, h - pk - 7, (i + 1) * bw - 2, h - pk - 3, p)
                }
            }
            1 -> { // mirror
                val n = 40; val bw = w / n; val mid = h / 2
                p.shader = shader
                for (i in 0 until n) {
                    val bh = max(3f, v(i, n) * mid)
                    canvas.drawRect(i * bw + 2, mid - bh, (i + 1) * bw - 2, mid + bh, p)
                }
            }
            2 -> { // radial
                val half = 28; val n = half * 2
                val cx = w / 2; val cy = h / 2; val r0 = h * 0.24f
                var bass = 0f
                for (i in 0 until 3) bass += vals[i] / 3f
                rot += 0.004f + bass * 0.03f
                p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.strokeCap = Paint.Cap.ROUND
                for (i in 0 until n) {
                    val vv = v(if (i < half) i else n - 1 - i, half)
                    val a = (i.toFloat() / n * 2 * PI + rot).toFloat()
                    val len = 4f + vv * h * 0.22f
                    p.color = if (vv > 0.8f) Color.parseColor("#FF3B2D") else if (vv > 0.55f) Color.parseColor("#FFE23D") else color
                    canvas.drawLine(cx + cos(a) * r0, cy + sin(a) * r0, cx + cos(a) * (r0 + len), cy + sin(a) * (r0 + len), p)
                }
                p.color = color; p.strokeWidth = 3f
                canvas.drawCircle(cx, cy, r0 - 5f - bass * 10f, p)
            }
            3 -> { // area
                val n = 48
                path.reset(); path.moveTo(0f, h)
                for (i in 0 until n) path.lineTo(i / (n - 1f) * w, h - 3f - v(i, n) * (h - 8f))
                path.lineTo(w, h); path.close()
                p.shader = shader; p.alpha = 130
                canvas.drawPath(path, p)
                p.shader = null; p.alpha = 255
                p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = color
                path.reset()
                for (i in 0 until n) {
                    val x = i / (n - 1f) * w; val y = h - 3f - v(i, n) * (h - 8f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                canvas.drawPath(path, p)
            }
            4 -> { // LED matrix
                val cols = 26; val rows = 9; val cw = w / cols; val ch = h / rows
                for (c in 0 until cols) {
                    val lit = Math.round(v(c, cols) * rows)
                    for (r in 0 until rows) {
                        p.color = if (r < lit) {
                            if (r < rows * 0.6f) color else if (r < rows * 0.85f) Color.parseColor("#FFE23D") else Color.parseColor("#FF3B2D")
                        } else Color.argb(20, 255, 255, 255)
                        canvas.drawRect(c * cw + 2, h - (r + 1) * ch + 2, (c + 1) * cw - 2, h - r * ch - 2, p)
                    }
                }
            }
            5 -> { // line
                val n = 64
                p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = color; p.strokeJoin = Paint.Join.ROUND
                path.reset()
                for (i in 0 until n) {
                    val x = i / (n - 1f) * w; val y = h / 2 - (v(i, n) - 0.15f) * h * 0.6f * (if (i % 2 == 0) 1f else -0.7f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                canvas.drawPath(path, p)
            }
            6 -> { // starfield
                val cx = w / 2; val cy = h / 2; val b = bass()
                for (i in 0 until 90) {
                    starD[i] += starS[i] * (0.6f + b * 9f)
                    if (starD[i] > w * 0.55f) { starD[i] = 3f; starA[i] = Random.nextFloat() * 6.283f }
                    val x = cx + cos(starA[i]) * starD[i]; val y = cy + sin(starA[i]) * starD[i] * (h / w) * 1.6f
                    val z = 1.5f + starD[i] / w * 7f * (1f + b)
                    p.color = hsvColor((starA[i] * 57.3f + frame * 0.7f) % 360f, 0.6f, 1f)
                    canvas.drawRect(x, y, x + z, y + z, p)
                }
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = color
                canvas.drawCircle(cx, cy, 8f + b * h * 0.3f, p)
            }
            7 -> { // spectrogram (scrolling heat map)
                if (frame % 2 == 0) {
                    val first = hist[0]
                    for (i in 0 until 63) hist[i] = hist[i + 1]
                    hist[63] = first
                    for (j in 0 until 28) first[j] = v(j, 28)
                }
                val cw = w / 64; val ch = h / 28
                for (i in 0 until 64) for (j in 0 until 28) {
                    p.color = heat(hist[i][j])
                    canvas.drawRect(i * cw, h - (j + 1) * ch, (i + 1) * cw + 1, h - j * ch + 1, p)
                }
            }
            8 -> { // bass pulse rings
                val cx = w / 2; val cy = h / 2; val b = bass()
                if (b > 0.55f && frame - lastPulse > 10) { rings.add(floatArrayOf(h * 0.1f, 1f)); lastPulse = frame }
                p.style = Paint.Style.STROKE; p.strokeWidth = 4f
                val it = rings.iterator()
                while (it.hasNext()) {
                    val r = it.next(); r[0] += 3.2f + b * 4f; r[1] -= 0.015f
                    if (r[1] <= 0f) { it.remove(); continue }
                    p.color = color; p.alpha = (r[1] * 255).toInt(); canvas.drawCircle(cx, cy, r[0], p)
                }
                p.alpha = 255; p.style = Paint.Style.FILL; p.color = color
                canvas.drawCircle(cx, cy, h * 0.1f + b * h * 0.12f, p)
            }
            9 -> { // dot matrix with falling peaks
                val cols = 24; val rows = 10; val cw = w / cols; val ch = h / rows
                val rad = minOf(cw, ch) / 2f - 1.5f
                for (c in 0 until cols) {
                    val lit = Math.round(v(c, cols) * rows)
                    for (r in 0 until lit) {
                        p.color = if (r < rows * 0.6f) color else if (r < rows * 0.85f) Color.parseColor("#FFE23D") else Color.parseColor("#FF3B2D")
                        canvas.drawCircle(c * cw + cw / 2, h - (r + 0.5f) * ch, rad, p)
                    }
                    val pk = (peaks[c * 64 / cols] * rows).toInt().coerceIn(0, rows - 1)
                    p.color = Color.argb(210, 255, 255, 255)
                    canvas.drawCircle(c * cw + cw / 2, h - (pk + 0.5f) * ch, rad, p)
                }
            }
            10 -> { // double sine wave
                phase += 0.08f + bass() * 0.25f
                p.style = Paint.Style.STROKE; p.strokeWidth = 4f
                for (k in 0..1) {
                    path.reset()
                    val amp = h * 0.12f + (if (k == 0) bass() else vals[20]) * h * 0.35f
                    var x = 0f
                    while (x <= w) {
                        val y = h / 2 + sin(x / w * (6f + k * 3f) * PI.toFloat() + phase * (if (k == 0) 1f else -1.3f)) * amp * sin(x / w * PI.toFloat())
                        if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                        x += 6f
                    }
                    p.color = if (k == 0) color else Color.parseColor("#FF3BD0")
                    canvas.drawPath(path, p)
                }
            }
            else -> { // bubbles
                val b = bass()
                if (frame % 3 == 0 && (b > 0.35f || Random.nextFloat() < 0.05f))
                    bubbles.add(floatArrayOf(Random.nextFloat() * w, h + 10f, 4f + Random.nextFloat() * 10f + b * 14f, 1.2f + Random.nextFloat() * 2.5f, Random.nextFloat() * 360f))
                if (bubbles.size > 70) bubbles.removeAt(0)
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f
                val it = bubbles.iterator()
                while (it.hasNext()) {
                    val bb = it.next(); bb[1] -= bb[3] * (1f + b * 2f); bb[0] += sin(bb[1] / 20f + bb[4]) * 0.8f
                    if (bb[1] < -20f) { it.remove(); continue }
                    p.color = hsvColor(bb[4], 0.5f, 1f); canvas.drawCircle(bb[0], bb[1], bb[2], p)
                }
            }
        }
        postInvalidateOnAnimation()
    }
}
