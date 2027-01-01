package com.mas.iptvmas

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** أدوات رسم مشتركة: ألوان وخطوط وأزرار مجسّمة. */
object Ui {
    val BG = Color.parseColor("#0B0A1F")
    val CARD = Color.parseColor("#191735")
    val CARD2 = Color.parseColor("#2A2760")
    val ACCENT = Color.parseColor("#FF9800")
    val ACCENT2 = Color.parseColor("#FFB74D")
    val TEXT = Color.WHITE
    val DIM = Color.parseColor("#9E9BB5")
    val OK = Color.parseColor("#66BB6A")
    val BAD = Color.parseColor("#EF5350")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun shade(c: Int, f: Float): Int {
        val r = (((c shr 16) and 255) * f).toInt().coerceIn(0, 255)
        val g = (((c shr 8) and 255) * f).toInt().coerceIn(0, 255)
        val b = ((c and 255) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun round(ctx: Context, fill: Int, stroke: Int, radiusDp: Int, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusDp * ctx.resources.displayMetrics.density
            if (strokeDp > 0) setStroke(dp(ctx, strokeDp), stroke)
        }

    fun pressed(ctx: Context, base: Int, accent: Int, radiusDp: Int = 14): StateListDrawable {
        val normal = round(ctx, base, shade(base, 1.7f), radiusDp)
        val down = round(ctx, shade(base, 0.7f), accent, radiusDp, 2)
        val focused = round(ctx, shade(base, 1.35f), accent, radiusDp, 3)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), down)
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), normal)
        }
    }

    /** هل الجهاز تلفاز أندرويد؟ */
    fun isTv(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

    fun tv(ctx: Context, text: String, size: Float, color: Int = TEXT, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    fun button(ctx: Context, label: String, primary: Boolean = false): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(if (primary) Color.BLACK else TEXT)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(ctx, 12), dp(ctx, 11), dp(ctx, 12), dp(ctx, 11))
            background = pressed(ctx, if (primary) ACCENT else CARD2, ACCENT, 14)
            isClickable = true
            isFocusable = true
        }

    fun field(ctx: Context, hint: String, value: String = "", numeric: Boolean = false): EditText =
        EditText(ctx).apply {
            this.hint = hint
            setHintTextColor(DIM)
            setTextColor(TEXT)
            textSize = 14f
            setSingleLine()
            setText(value)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(ACCENT))
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
            setPadding(dp(ctx, 6), dp(ctx, 8), dp(ctx, 6), dp(ctx, 8))
        }

    fun label(ctx: Context, text: String): TextView =
        tv(ctx, text, 12f, ACCENT2, true).apply {
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 2))
        }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = round(ctx, CARD, shade(CARD, 1.8f), 18)
        setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    fun margin(ctx: Context, v: View, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): View {
        v.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(ctx, l)
            topMargin = dp(ctx, t)
            rightMargin = dp(ctx, r)
            bottomMargin = dp(ctx, b)
        }
        return v
    }
}
