package com.mas.satlive

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * قائمة القنوات الشفافة فوق الفيديو: تُفتح من زر أعلى اليمين (رأسي أو أفقي)،
 * وبمجرد اختيار قناة تُغلق تلقائياً ونُشغّل القناة.
 */
class ChannelOverlay(
    private val act: AppCompatActivity,
    private val number: (Channel) -> Int,
    private val onPick: (Channel) -> Unit,
    private val onClose: () -> Unit
) : FrameLayout(act) {

    private val rv: RecyclerView
    private val title: TextView
    private val ad = Ad()

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(Color.parseColor("#B3000000"))
        setOnClickListener { onClose() }

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#E61B1F33"), Color.parseColor("#E6101220"))
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#66FFB74D"))
            }
            setOnClickListener { /* الضغط داخل البطاقة لا يُغلق القائمة */ }
        }

        title = TextView(act).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#FFCC80"))
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(6))
        }
        card.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        rv = RecyclerView(act).apply {
            layoutManager = LinearLayoutManager(act)
            adapter = ad
            setBackgroundColor(Color.TRANSPARENT)
        }
        card.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // الارتفاع يأخذ ارتفاع مساحة الفيديو نفسها، حتى تظهر القائمة كاملة في الرأسي والأفقي
        addView(
            card,
            FrameLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        )
    }

    fun show(list: List<Channel>, header: String, currentIdx: Int) {
        title.text = header
        ad.submit(list, currentIdx)
        visibility = View.VISIBLE
        bringToFront()
    }

    fun hide() {
        visibility = View.GONE
    }

    private inner class Ad : RecyclerView.Adapter<Ad.VH>() {
        private var data: List<Channel> = emptyList()
        private var cur = -1

        fun submit(d: List<Channel>, c: Int) {
            data = d
            cur = c
            notifyDataSetChanged()
        }

        inner class VH(val row: LinearLayout, val num: TextView, val name: TextView) : RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
            val row = LinearLayout(p.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(10), dp(9), dp(10), dp(9))
            }
            val num = TextView(p.context).apply {
                setTextColor(Color.parseColor("#FFB74D"))
                textSize = 12f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            val name = TextView(p.context).apply {
                setTextColor(Color.WHITE)
                textSize = 14f
                maxLines = 1
            }
            row.addView(num, LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            return VH(row, num, name)
        }

        override fun getItemCount() = data.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val c = data[pos]
            h.num.text = if (c.idx == 0) "●" else number(c).toString()
            h.name.text = c.name
            h.row.setBackgroundColor(if (c.idx == cur) Color.argb(60, 255, 152, 0) else Color.TRANSPARENT)
            h.row.setOnClickListener { onPick(c) }
        }
    }
}
