package com.mas.iptvmas

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** صف قناة: الرقم، الاسم، والمجموعة. */
class ChannelAdapter(
    private val ctx: Context,
    private val onClick: (Int) -> Unit,
    private val onLong: (Int) -> Unit,
    private val isFav: ((Channel) -> Boolean)? = null,
    private val onFav: ((Int) -> Unit)? = null,
    private val isLocked: ((Channel) -> Boolean)? = null
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    var items: List<Channel> = emptyList()
        set(v) {
            field = v
            notifyDataSetChanged()
        }

    var current = -1
        set(v) {
            val old = field
            field = v
            if (old >= 0) notifyItemChanged(old)
            if (v >= 0) notifyItemChanged(v)
        }

    class VH(val row: LinearLayout, val num: TextView, val name: TextView, val group: TextView, val star: TextView) : RecyclerView.ViewHolder(row)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 12))
            isFocusable = true
            isClickable = true
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 6)
            }
        }
        val num = TextView(ctx).apply {
            setTextColor(Ui.ACCENT2)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 42), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val name = TextView(ctx).apply {
            setTextColor(Ui.TEXT)
            textSize = 14f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val group = TextView(ctx).apply {
            setTextColor(Ui.DIM)
            textSize = 10f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(ctx, 8)
            }
        }
        val star = TextView(ctx).apply {
            setTextColor(Ui.ACCENT)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6), 0)
            layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 34), ViewGroup.LayoutParams.WRAP_CONTENT)
            visibility = if (isFav == null) View.GONE else View.VISIBLE
        }
        row.addView(num)
        row.addView(name)
        row.addView(group)
        row.addView(star)
        return VH(row, num, name, group, star)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = items[position]
        h.num.text = if (c.num > 0) c.num.toString() else (position + 1).toString()
        val lockMark = isLocked != null && isLocked(c)
        h.name.text = if (lockMark) "🔒 " + c.name else c.name
        h.group.text = c.group
        h.group.visibility = if (c.group.isBlank()) View.GONE else View.VISIBLE
        h.row.background = if (position == current) Ui.round(ctx, Ui.CARD2, Ui.ACCENT, 14, 2)
        else Ui.pressed(ctx, Ui.CARD, Ui.ACCENT, 14)
        h.star.text = if (isFav != null && isFav(c)) "★" else "☆"
        h.star.setOnClickListener {
            onFav?.invoke(position)
            notifyItemChanged(position)
        }
        h.row.setOnClickListener { onClick(position) }
        h.row.setOnLongClickListener {
            onLong(position)
            true
        }
    }

    override fun getItemCount(): Int = items.size
}
