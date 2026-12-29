package com.mas.satlive

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** صوت ضغطة زي ريموت حقيقي (بيحترم إعدادات النظام). */
object Clicks {
    fun tick(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.playSoundEffect(android.media.AudioManager.FX_KEY_CLICK)
        } catch (e: Exception) { }
    }
}

/** أدوات مشتركة لصفحات الريموتات الجديدة (تلفزيون، GX، ذراع، مبرمج). */
object Pad {
    val ACCENT: Int = Color.parseColor("#FF9800")
    val KEY: Int = Color.parseColor("#34364F")
    val DARK: Int = Color.parseColor("#0B0B10")

    fun dp(ctx: Context, v: Int) = UiKit.dp(ctx, v)

    fun text(ctx: Context, s: String, size: Float = 12f, color: Int = Color.WHITE, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    fun key(
        ctx: Context,
        label: String,
        size: Float = 13f,
        base: Int = KEY,
        accent: Int = ACCENT,
        onLong: (() -> Unit)? = null,
        minH: Int = 46,
        onPress: () -> Unit
    ): TextView = TextView(ctx).apply {
        text = label
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        minHeight = dp(ctx, minH)
        setPadding(dp(ctx, 6), dp(ctx, 8), dp(ctx, 6), dp(ctx, 8))
        background = UiKit.keyBg(ctx, base, accent, false, 40)
        elevation = dp(ctx, 3).toFloat()
        isClickable = true
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            Clicks.tick(ctx)
            onPress()
        }
        if (onLong != null) {
            isLongClickable = true
            setOnLongClickListener {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onLong()
                true
            }
        }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
            }
            false
        }
    }

    fun row(ctx: Context, heightDp: Int, vararg cells: Pair<View?, Float>): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            for ((v, weight) in cells) {
                if (v == null) {
                    addView(View(ctx), LinearLayout.LayoutParams(0, dp(ctx, heightDp), weight))
                } else {
                    addView(
                        v,
                        LinearLayout.LayoutParams(0, dp(ctx, heightDp), weight).apply {
                            setMargins(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3))
                        }
                    )
                }
            }
        }

    /** صف يتمدّد على المساحة المتاحة: كل خلية تاخد وزنها من الارتفاع المتبقي، بلا تمرير. */
    fun rowW(ctx: Context, vararg cells: Pair<View?, Float>): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            for ((v, weight) in cells) {
                if (v == null) {
                    addView(View(ctx), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight))
                } else {
                    addView(
                        v,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
                            setMargins(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3))
                        }
                    )
                }
            }
        }

    fun title(ctx: Context, s: String): TextView = text(ctx, s, 16f, ACCENT, true).apply {
        setPadding(0, dp(ctx, 6), 0, dp(ctx, 6))
    }

    fun status(ctx: Context): TextView = text(ctx, "● غير متصل", 11f, Color.GRAY).apply {
        typeface = Typeface.MONOSPACE
        setPadding(0, dp(ctx, 4), 0, dp(ctx, 8))
    }
}
