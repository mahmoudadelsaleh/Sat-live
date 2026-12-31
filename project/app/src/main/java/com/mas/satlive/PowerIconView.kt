package com.mas.satlive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** رمز الطاقة مرسوم بالإيد: الرمز ⏻ مش موجود في خط سامسونج فكان بيطلع مربع فاضي. */
class PowerIconView(ctx: Context, private val color: Int = -1) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        this.color = color
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) * 0.30f
        p.strokeWidth = r * 0.34f
        canvas.drawArc(RectF(cx - r, cy - r * 0.86f, cx + r, cy + r * 1.14f), -62f, 304f, false, p)
        canvas.drawLine(cx, cy - r * 1.55f, cx, cy - r * 0.12f, p)
    }
}
