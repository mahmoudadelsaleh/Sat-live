package com.mas.satlive

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/**
 * نافذة الفيديو: مكوّن مستقل جوه تاب المشاهدة. ليه اسمه وأبعاده وحالته،
 * وهو اللي بيكبر ويلف بنفسه — التاب والصفجة والشريط والبار ما بيتغيّروش معاه.
 *
 * الحالات:
 *  - NORMAL  : ارتفاعه ثابت فوق التاب، والصفحة فاضية تحته بالقائمة والأزرار.
 *  - ENLARGED: بيملأ مساحة التاب كلها (فوق شريط التابات) ويغطّي القائمة، من غير أي تغيير في التطبيق.
 *  - ROTATED : زي ENLARGED وكمان طبقة الفيديو ملفوفة ٩٠ درجة جوه النافذة نفسها.
 */
class VideoWindow(ctx: Context) : FrameLayout(ctx) {
    enum class State { NORMAL, ENLARGED, ROTATED }

    var state: State = State.NORMAL
        private set

    /** الطبقة اللي بتتلف في وضع ROTATED (سطح الفيديو). */
    var videoLayer: View? = null

    private var normalHeight = 0
    var onStateChanged: ((State) -> Unit)? = null

    fun setNormalHeight(px: Int) {
        normalHeight = px
        if (state == State.NORMAL) applyState()
    }

    fun toggleEnlarge() {
        setState(if (state == State.NORMAL) State.ENLARGED else State.NORMAL)
    }

    fun toggleRotate() {
        setState(if (state == State.ROTATED) State.ENLARGED else State.ROTATED)
    }

    fun setState(s: State) {
        if (s == state) return
        state = s
        applyState()
        onStateChanged?.invoke(s)
    }

    private fun applyState() {
        val lp = layoutParams ?: return
        lp.height = if (state == State.NORMAL) normalHeight else LayoutParams.MATCH_PARENT
        lp.width = LayoutParams.MATCH_PARENT
        if (lp is LayoutParams) lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        layoutParams = lp
        requestLayout()
        val layer = videoLayer
        if (layer != null) {
            layer.rotation = if (state == State.ROTATED) 90f else 0f
            if (state == State.ROTATED) {
                // بعد اللف العرض والطول بيتبادلو، فبنكبّر الطبقة تغطي النافذة
                post {
                    val w = width
                    val h = height
                    if (w > 0 && h > 0) {
                        layer.scaleX = h.toFloat() / w
                        layer.scaleY = w.toFloat() / h
                    }
                }
            } else {
                layer.scaleX = 1f
                layer.scaleY = 1f
            }
        }
    }
}
