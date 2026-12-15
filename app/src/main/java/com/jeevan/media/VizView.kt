package com.jeevan.media

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Real-time spectrum drawn from FFT data. Tap to switch between bars and a circle. */
class VizView(c: Context, private val color: Int) : View(c) {
    private val n = 36
    private val level = FloatArray(n)
    private val shown = FloatArray(n)
    private var style = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@VizView.color; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()

    init { setOnClickListener { style = (style + 1) % 2; invalidate() } }

    /** fft: [dc, nyquist, re1, im1, re2, im2, ...] as signed bytes. */
    fun feed(fft: ByteArray) {
        val bins = fft.size / 2
        if (bins < 4) return
        for (b in 0 until n) {
            val lo = (1 + ((b.toFloat() / n).pow(2.2f) * (bins - 2))).toInt().coerceIn(1, bins - 1)
            val hi = (1 + (((b + 1).toFloat() / n).pow(2.2f) * (bins - 2))).toInt().coerceIn(lo, bins - 1)
            var sum = 0f
            for (k in lo..hi) sum += hypot(fft[2 * k].toFloat(), fft[2 * k + 1].toFloat())
            val avg = sum / (hi - lo + 1)
            level[b] = kotlin.math.sqrt((avg / 110f).coerceIn(0f, 1f))
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        for (i in 0 until n) shown[i] = maxOf(level[i], shown[i] * 0.86f)
        val w = width.toFloat(); val h = height.toFloat()
        if (style == 0) {
            val slot = w / n
            val bw = slot * 0.62f
            for (i in 0 until n) {
                val bh = maxOf(slot * 0.5f, shown[i] * h * 0.9f)
                val x = i * slot + (slot - bw) / 2
                rect.set(x, h - bh, x + bw, h)
                paint.alpha = (110 + shown[i] * 145).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(rect, bw / 2, bw / 2, paint)
            }
        } else {
            val cx = w / 2; val cy = h / 2
            val r0 = min(w, h) * 0.22f
            val len = min(w, h) * 0.26f
            paint.strokeWidth = min(w, h) * 0.025f
            for (i in 0 until n * 2) {
                val v = shown[if (i < n) i else 2 * n - 1 - i]
                val a = (i.toFloat() / (n * 2)) * 6.2831855f - 1.5707964f
                val l = r0 + maxOf(len * 0.08f, v * len)
                paint.alpha = (110 + v * 145).toInt().coerceIn(0, 255)
                canvas.drawLine(cx + cos(a) * r0, cy + sin(a) * r0, cx + cos(a) * l, cy + sin(a) * l, paint)
            }
        }
        if (shown.any { it > 0.01f }) postInvalidateOnAnimation()
    }
}
