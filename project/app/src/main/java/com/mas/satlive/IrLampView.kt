package com.mas.satlive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.min

/**
 * لمبة الريموت على شكل باعث: نقطة ملوّنة تحتها/فوقها أقواس أشعة،
 * كأن الريموت بيبعت للرسيفر. الأخضر وقت الإرسال، الأحمر لما يفشل، الأصفر استعداد.
 */
class IrLampView(ctx: Context) : View(ctx) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    var lampColor: Int = Color.parseColor("#FFC107")
        set(v) {
            field = v
            invalidate()
        }

    var beaming: Boolean = false
        set(v) {
            field = v
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val r = minOf(width.toFloat(), height * 1.4f) * 0.16f
        val cy = height * 0.70f

        // الأشعة: تلات أقواس فوق النقطة
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.34f
        paint.color = lampColor
        for (i in 0..2) {
            paint.alpha = if (beaming) (215 - i * 55) else (70 - i * 16)
            val rr = r * (1.55f + i * 0.95f)
            rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
            canvas.drawArc(rect, 205f, 130f, false, paint)
        }

        // النقطة نفسها
        paint.style = Paint.Style.FILL
        paint.color = lampColor
        paint.alpha = 255
        canvas.drawCircle(cx, cy, r, paint)
    }
}
