package com.mas.satlive

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * مبدّل صفحات بسيط: صفحة واحدة ظاهرة والباقي خارج الشاشة، بحجم الحاوية دائماً (حتى بعد تدوير الشاشة).
 * السحب بالإصبع لليمين = الصفحة التالية (الترتيب من اليمين لليسار).
 */
class SimplePager(ctx: Context, private val pages: List<View>) : FrameLayout(ctx) {
    var onPageChanged: ((Int) -> Unit)? = null
    var isUserInputEnabled = true
    private var cur = 0
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var swiping = false

    var currentItem: Int
        get() = cur
        set(v) { goTo(v) }

    init {
        for (p in pages) {
            addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun offset(i: Int): Float = when {
        i == cur -> 0f
        i > cur -> -width.toFloat()
        else -> width.toFloat()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        for (i in pages.indices) {
            pages[i].animate().cancel()
            pages[i].translationX = offset(i)
        }
    }

    fun goTo(i: Int, animate: Boolean = true) {
        val n = i.coerceIn(0, pages.size - 1)
        if (n == cur) return
        val prev = cur
        cur = n
        val w = width.toFloat()
        val sign = if (n > prev) -1f else 1f
        for (k in pages.indices) {
            val v = pages[k]
            v.animate().cancel()
            val target = offset(k)
            if (animate && w > 0f && (k == prev || k == n)) {
                if (k == n) v.translationX = sign * w
                v.animate().translationX(target).setDuration(220).start()
            } else {
                v.translationX = target
            }
        }
        onPageChanged?.invoke(n)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isUserInputEnabled) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; swiping = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!swiping && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.8f) {
                    swiping = true
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!swiping) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_UP -> {
                val dx = ev.x - downX
                if (abs(dx) > UiKit.dp(context, 60)) goTo(if (dx > 0) cur + 1 else cur - 1)
                swiping = false
            }
            MotionEvent.ACTION_CANCEL -> swiping = false
        }
        return true
    }
}
