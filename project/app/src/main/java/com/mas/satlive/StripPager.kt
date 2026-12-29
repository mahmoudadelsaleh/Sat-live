package com.mas.satlive

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * مبدّل صفحات متصل: كل التابات في شريط واحد، والسحب يحرّك الشريط كله ويستقر على أقرب صفحة،
 * فالتمرير يستمر من أول تاب لآخره بدل ما يقف عند حدود كل صفحة.
 * الترتيب من اليمين لليسار: الصفحة 0 على أقصى اليمين.
 */
class StripPager(ctx: Context, private val pages: List<View>) : FrameLayout(ctx) {
    var onPageChanged: ((Int) -> Unit)? = null
    var isUserInputEnabled = true

    /** مناطق لا يبدأ السحب منها (شريط أقسام أفقي مثلاً). */
    var swipeBlockers: List<View> = emptyList()

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var cur = 0
    private var offset = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var blockedStart = false
    private var startOffset = 0f
    private var anim: ValueAnimator? = null

    init {
        for (p in pages) {
            addView(p, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    var currentItem: Int
        get() = cur
        set(v) { goTo(v) }

    private fun baseFor(i: Int): Float = -(pages.size - 1 - i) * width.toFloat()

    private fun applyOffsets() {
        val w = width.toFloat()
        for (i in pages.indices) {
            pages[i].translationX = (pages.size - 1 - i) * w + offset
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        anim?.cancel()
        offset = baseFor(cur)
        applyOffsets()
    }

    fun goTo(i: Int, animate: Boolean = true) {
        val n = i.coerceIn(0, pages.size - 1)
        val prev = cur
        cur = n
        val target = baseFor(n)
        anim?.cancel()
        if (!animate || width == 0) {
            offset = target
            applyOffsets()
        } else {
            val from = offset
            anim = ValueAnimator.ofFloat(from, target).apply {
                duration = 220
                addUpdateListener { a ->
                    offset = a.animatedValue as Float
                    applyOffsets()
                }
                start()
            }
        }
        if (n != prev) onPageChanged?.invoke(n)
    }

    private fun inside(zone: View, x: Float, y: Float): Boolean {
        if (zone.visibility != View.VISIBLE || zone.height == 0) return false
        val a = IntArray(2)
        val b = IntArray(2)
        zone.getLocationOnScreen(a)
        getLocationOnScreen(b)
        val left = (a[0] - b[0]).toFloat()
        val top = (a[1] - b[1]).toFloat()
        return x >= left && x <= left + zone.width && y >= top && y <= top + zone.height
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isUserInputEnabled || pages.size < 2) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragging = false
                blockedStart = swipeBlockers.any { inside(it, ev.x, ev.y) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (blockedStart) return false
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!dragging && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.8f) {
                    dragging = true
                    startOffset = offset
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val min = baseFor(pages.size - 1)
                val max = baseFor(0)
                val raw = startOffset + (ev.x - downX)
                offset = when {
                    raw > max -> max + (raw - max) * 0.35f
                    raw < min -> min + (raw - min) * 0.35f
                    else -> raw
                }
                applyOffsets()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val w = width.toFloat().coerceAtLeast(1f)
                val moved = ev.x - downX
                val target = if (abs(moved) > w * 0.2f) {
                    if (moved < 0) cur + 1 else cur - 1
                } else {
                    ((pages.size - 1) + offset / w).roundToInt()
                }
                dragging = false
                goTo(target.coerceIn(0, pages.size - 1), true)
            }
        }
        return true
    }
}
