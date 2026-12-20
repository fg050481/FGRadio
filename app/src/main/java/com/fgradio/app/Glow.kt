package com.fgradio.app

import android.graphics.BlendMode
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View

/**
 * A neon glow over a whole screen, without touching any view: the bright, colourful parts (LEDs, visualizer,
 * lit buttons, selected tabs, accents) are copied, blurred and lit back on top ("bloom"). White text and grey
 * surfaces hardly glow, so everything stays readable. Nothing moves; it is only drawn. Android 12+.
 */
object Glow {
    fun apply(v: View, density: Float) {
        if (Build.VERSION.SDK_INT < 31) return
        try {
            val sat = 2f; val bright = 0.5f; val cut = 0.30f; val gain = 1.1f
            // per colour: how much it stands out from grey (sat) + a little of its brightness, minus a threshold
            val d = (sat + bright - sat / 3f) * gain; val o = -sat / 3f * gain; val off = -cut * 255f * gain
            val pick = ColorMatrix(floatArrayOf(
                d, o, o, 0f, off,
                o, d, o, 0f, off,
                o, o, d, 0f, off,
                0f, 0f, 0f, 1f, 0f))
            val lit = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(pick))
            val r = 8f * density
            val halo = RenderEffect.createBlurEffect(r, r, lit, Shader.TileMode.DECAL)
            val same = RenderEffect.createOffsetEffect(0f, 0f)
            v.setRenderEffect(RenderEffect.createBlendModeEffect(halo, same, BlendMode.SCREEN))
        } catch (t: Throwable) {
            AppLog.e("ui", "glow not available", t)
        }
    }
}
