package com.mas.satlive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * مؤشر صوت متعدد الأشكال على نمط Winamp: أعمدة، أعمدة متطابقة، دائرة، موجات، نقاط، ومكعبات.
 * كل الأشكال بتتحرك على نفس بيانات الصوت الحقيقية.
 */
class VisualizerView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var levels = FloatArray(AudioTap.BANDS)
    private var smooth = FloatArray(AudioTap.BANDS)
    private var peaks = FloatArray(AudioTap.BANDS)
    var shape = 0
        private set

    private val shapeNames = arrayOf("أعمدة", "أعمدة متطابقة", "دائرة", "موجات", "نقاط", "مكعبات")
    val shapeName: String get() = shapeNames[shape % shapeNames.size]

    init {
        paint.style = Paint.Style.FILL
    }

    fun cycleShape() { shape = (shape + 1) % shapeNames.size; invalidate() }

    fun push(data: FloatArray) {
        for (i in levels.indices) {
            val v = if (i < data.size) data[i] else 0f
            levels[i] = v
            smooth[i] = smooth[i] * 0.55f + v * 0.45f
            if (v > peaks[i]) peaks[i] = v else peaks[i] = maxOf(0f, peaks[i] - 0.012f)
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawColor(Color.TRANSPARENT)
        paint.shader = LinearGradient(0f, h, 0f, 0f,
            intArrayOf(Color.parseColor("#FF9800"), Color.parseColor("#FFD54F"), Color.parseColor("#4FC3F7")),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        when (shape) {
            0 -> bars(canvas, w, h, false)
            1 -> bars(canvas, w, h, true)
            2 -> circle(canvas, w, h)
            3 -> wave(canvas, w, h)
            4 -> dots(canvas, w, h)
            else -> blocks(canvas, w, h)
        }
        paint.shader = null
    }

    private fun bars(canvas: Canvas, w: Float, h: Float, mirror: Boolean) {
        val n = smooth.size
        val gap = w * 0.004f
        val bw = (w - gap * (n + 1)) / n
        for (i in 0 until n) {
            val v = smooth[i].coerceIn(0f, 1f)
            val bh = maxOf(h * 0.02f, v * h * 0.92f)
            val x = gap + i * (bw + gap)
            if (mirror) {
                canvas.drawRect(x, h / 2 - bh / 2, x + bw, h / 2 + bh / 2, paint)
            } else {
                canvas.drawRect(x, h - bh, x + bw, h, paint)
                paint.alpha = 90
                canvas.drawRect(x, h - peaks[i] * h * 0.92f - 3f, x + bw, h - peaks[i] * h * 0.92f, paint)
                paint.alpha = 255
            }
        }
    }

    private fun circle(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2
        val cy = h / 2
        val r0 = min(w, h) * 0.16f
        val n = smooth.size
        for (i in 0 until n) {
            val a = (i.toFloat() / n) * 2f * Math.PI.toFloat() - Math.PI.toFloat() / 2
            val len = r0 * 0.4f + smooth[i].coerceIn(0f, 1f) * min(w, h) * 0.3f
            val x1 = cx + cos(a) * r0
            val y1 = cy + sin(a) * r0
            val x2 = cx + cos(a) * (r0 + len)
            val y2 = cy + sin(a) * (r0 + len)
            paint.strokeWidth = maxOf(2f, min(w, h) * 0.012f)
            paint.style = Paint.Style.STROKE
            canvas.drawLine(x1, y1, x2, y2, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private fun wave(canvas: Canvas, w: Float, h: Float) {
        val n = smooth.size
        paint.strokeWidth = maxOf(2f, h * 0.012f)
        paint.style = Paint.Style.STROKE
        for (line in 0 until 3) {
            val path = android.graphics.Path()
            for (x in 0..(w.toInt() step 4)) {
                val t = x / w
                val idx = (t * (n - 1)).toInt().coerceIn(0, n - 1)
                val amp = smooth[idx].coerceIn(0f, 1f) * h * 0.35f
                val y = h / 2 + sin(t * 18f + line * 1.7f) * amp
                if (x == 0) path.moveTo(x.toFloat(), y) else path.lineTo(x.toFloat(), y)
            }
            paint.alpha = 255 - line * 70
            canvas.drawPath(path, paint)
        }
        paint.alpha = 255
        paint.style = Paint.Style.FILL
    }

    private fun dots(canvas: Canvas, w: Float, h: Float) {
        val n = smooth.size
        val cols = 12
        val rows = 8
        val cw = w / cols
        val ch = h / rows
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val idx = ((r * cols + c) % n)
                val v = smooth[idx].coerceIn(0f, 1f)
                if (v * rows < (rows - r)) continue
                val rad = min(cw, ch) * 0.26f
                paint.alpha = (120 + 135 * v).toInt()
                canvas.drawCircle(cw * c + cw / 2, ch * r + ch / 2, rad, paint)
            }
        }
        paint.alpha = 255
    }

    private fun blocks(canvas: Canvas, w: Float, h: Float) {
        val n = smooth.size
        for (i in 0 until n) {
            val v = smooth[i].coerceIn(0f, 1f)
            val steps = 10
            val on = (v * steps).toInt()
            val bw = w / n
            for (s in 0 until steps) {
                if (s >= on) break
                val bh = h / steps
                val left = i * bw + bw * 0.15f
                val top = h - (s + 1) * bh + bh * 0.15f
                paint.alpha = (60 + 195 * (s.toFloat() / steps)).toInt()
                canvas.drawRect(left, top, left + bw * 0.7f, top + bh * 0.7f, paint)
            }
        }
        paint.alpha = 255
    }
}
