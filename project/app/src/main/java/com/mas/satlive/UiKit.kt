package com.mas.satlive

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable

/** أدوات رسم مشتركة لأزرار مجسّمة داكنة. */
object UiKit {
    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun shade(c: Int, f: Float): Int {
        val r = (((c shr 16) and 255) * f).toInt().coerceIn(0, 255)
        val g = (((c shr 8) and 255) * f).toInt().coerceIn(0, 255)
        val b = ((c and 255) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun grad(ctx: Context, top: Int, bottom: Int, stroke: Int, oval: Boolean, radiusDp: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
            if (oval) shape = GradientDrawable.OVAL else cornerRadius = radiusDp * ctx.resources.displayMetrics.density
            setStroke(dp(ctx, 1), stroke)
        }

    fun keyBg(ctx: Context, base: Int, accent: Int, oval: Boolean, radiusDp: Int): StateListDrawable {
        val normal = grad(ctx, shade(base, 1.35f), shade(base, 0.7f), shade(base, 1.9f), oval, radiusDp)
        val pressed = grad(ctx, shade(base, 0.55f), shade(base, 0.85f), accent, oval, radiusDp)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }
    }
}
