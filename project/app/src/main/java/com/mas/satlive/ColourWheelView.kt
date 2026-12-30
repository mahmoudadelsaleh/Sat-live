package com.mas.satlive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sqrt

/**
 * عجلة ألوان الريموت: دايرة مقسّمة أقواس من المركز، كل قوس لون،
 * والضغط على قوس بيغيّر لون الريموت على طول.
 */
class ColourWheelView(
    ctx: Context,
    private val colours: List<Int>,
    private val onPick: (Int) -> Unit
) : View(ctx) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var pressed = -1

    var selected: Int = 0
        set(v) { field = v; invalidate() }

    override fun onMeasure(w: Int, h: Int) {
        val s = min(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        val spec = MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY)
        super.onMeasure(spec, spec)
    }

    override fun onDraw(canvas: Canvas) {
        val pad = width * 0.05f
        rect.set(pad, pad, width - pad, height - pad)
        val n = colours.size.coerceAtLeast(1)
        val sweep = 360f / n
        for (i in 0 until n) {
            paint.style = Paint.Style.FILL
            paint.color = colours[i]
            paint.alpha = if (pressed < 0 || pressed == i) 255 else 90
            canvas.drawArc(rect, i * sweep - 90f, sweep - 2f, true, paint)
        }
        paint.alpha = 255
        paint.color = Color.parseColor("#0E0F15")
        canvas.drawCircle(width / 2f, height / 2f, width * 0.22f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width * 0.02f
        paint.color = Color.parseColor("#66FFFFFF")
        canvas.drawCircle(width / 2f, height / 2f, width * 0.22f, paint)
        paint.style = Paint.Style.FILL
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = arcAt(e.x, e.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val a = arcAt(e.x, e.y)
                if (a != pressed) { pressed = a; invalidate() }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val a = pressed
                pressed = -1
                invalidate()
                if (a in colours.indices && e.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                    onPick(a)
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    /** أي قوس تحت الإصبع. المركز نفسه بيرجّع -1. */
    private fun arcAt(x: Float, y: Float): Int {
        val cx = width / 2f
        val cy = height / 2f
        val dx = x - cx
        val dy = y - cy
        if (sqrt(dx * dx + dy * dy) < width * 0.24f) return -1
        var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
        if (deg < 0) deg += 360f
        val n = colours.size.coerceAtLeast(1)
        return (deg / (360f / n)).toInt().coerceIn(0, n - 1)
    }
}
