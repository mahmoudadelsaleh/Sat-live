package com.mas.satlive

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.roundToInt

/**
 * مبدّل صفحات متصل: كل التابات أبناء حقيقيون في شريط أفقي واحد، والسحب يمر بينهم،
 * وعند رفع الإصبع يستقر على أقرب صفحة. الترتيب من اليمين لليسار: الصفحة 0 على أقصى اليمين.
 *
 * (النسخة الأولى كانت تحرّك الصفحات بـ translationX وتستقر على حدود الشاشة، وده اللي طلّع شاشة فاضية
 *  لما الأبعاد تتقاس بعد أول رسم — الشريط الأفقي بيوزّع الصفحات بالـ layout نفسه فما فيش حسابات إزاحة.)
 */
class StripPager(ctx: Context, private val pages: List<View>) : HorizontalScrollView(ctx) {
    var onPageChanged: ((Int) -> Unit)? = null
    var isUserInputEnabled = true
    var swipeBlockers: List<View> = emptyList()

    private val row: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var cur = 0
    private var downX = 0f
    private var downY = 0f
    private var blockedStart = false
    private val snapTask = Runnable { snapToNearest() }

    init {
        // مفيش استرجاع لموضع الشريط: التطبيق بيفتح على الصفحة ٠ دايماً
        isSaveEnabled = false
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        overScrollMode = OVER_SCROLL_NEVER
        layoutDirection = LAYOUT_DIRECTION_LTR
        row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = LAYOUT_DIRECTION_LTR
        }
        // نضيف بالعكس: الصفحة 0 تبقى أقصى اليمين
        for (i in pages.indices.reversed()) {
            row.addView(pages[i], LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        Log.i("SatLive", "StripPager: ${pages.size} صفحات")
    }

    var currentItem: Int
        get() = cur
        set(v) { goTo(v) }

    private fun pageX(i: Int): Int = (pages.size - 1 - i) * width

    private fun applyWidths(w: Int) {
        if (w <= 0) return
        for (k in 0 until row.childCount) {
            val v = row.getChildAt(k)
            val lp = v.layoutParams as LinearLayout.LayoutParams
            if (lp.width != w || lp.height != LayoutParams.MATCH_PARENT) {
                lp.width = w
                lp.height = LayoutParams.MATCH_PARENT
                v.layoutParams = lp
            }
        }
        val rp = row.layoutParams as LayoutParams
        val wantW = w * pages.size
        if (rp.width != wantW || rp.height != LayoutParams.MATCH_PARENT) {
            rp.width = wantW
            rp.height = LayoutParams.MATCH_PARENT
            row.layoutParams = rp
        }
    }

    private var positioned = false

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        positioned = false
        applyWidths(w)
        if (w > 0) post {
            if (width > 0) {
                scrollTo(pageX(cur), 0)
                positioned = true
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // أول layout بعد القياس: نثبّت الموضع على الصفحة الحالية بعد ما الصفحات تاخد عرضها
        if (!positioned && width > 0) {
            positioned = true
            scrollTo(pageX(cur), 0)
        }
    }

    fun goTo(i: Int, animate: Boolean = true) {
        val n = i.coerceIn(0, pages.size - 1)
        val prev = cur
        cur = n
        handler.removeCallbacks(snapTask)
        if (width <= 0) {
            // لسه ما اتقاسش: نثبّت بعد القياس بدل ما الشريط يقف بين صفحتين
            post { if (width > 0) scrollTo(pageX(cur), 0) }
        } else {
            val x = pageX(n)
            if (animate) smoothScrollTo(x, 0) else scrollTo(x, 0)
        }
        if (n != prev) onPageChanged?.invoke(n)
    }

    /** بلا قصور: الشريط بيستقر على أقرب صفحة بدل ما يكمل لنص الصفحة التالية. */
    override fun onRestoreInstanceState(state: android.os.Parcelable?) {
        // بنتجاهل أي موضع محفوظ من النظام تماماً: التطبيق بيفتح على الصفحة ٠
        if (width > 0) scrollTo(pageX(cur), 0)
    }

    override fun fling(velocityX: Int) {
        // مقصود: السحب يتحرك بالإصبع بس، والاستقرار بيحصل عند الرفع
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
                blockedStart = swipeBlockers.any { inside(it, ev.x, ev.y) }
            }
        }
        if (blockedStart) return false
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!isUserInputEnabled) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> downX = ev.x
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = ev.x - downX
                val slop = 60f * resources.displayMetrics.density
                // سحب دائري: من آخر تاب لسحب زيادة نلف لأول تاب، والعكس
                if (pages.size > 1 && dx < -slop && cur == pages.size - 1 && scrollX <= 0) {
                    goTo(0); return true
                }
                if (pages.size > 1 && dx > slop && cur == 0 && scrollX >= pageX(0) - 2) {
                    goTo(pages.size - 1); return true
                }
                handler.removeCallbacks(snapTask)
                handler.postDelayed(snapTask, 60)
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun snapToNearest() {
        if (width <= 0) return
        val k = (scrollX.toFloat() / width).roundToInt().coerceIn(0, pages.size - 1)
        val target = k * width
        smoothScrollTo(target, 0)
        val page = (pages.size - 1 - k).coerceIn(0, pages.size - 1)
        if (page != cur) {
            cur = page
            onPageChanged?.invoke(page)
        }
    }
}
