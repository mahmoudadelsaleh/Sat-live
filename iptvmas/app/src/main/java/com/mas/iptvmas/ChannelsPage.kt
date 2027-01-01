package com.mas.iptvmas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** تبويب «قنواتي»: قائمة قنوات المصدر الحالي مع بحث ومجموعات. */
class ChannelsPage(
    private val act: AppCompatActivity,
    private val prefs: Prefs,
    private val onPlay: (List<Channel>, Int, String, String) -> Unit,
    private val onGoSources: () -> Unit
) : LinearLayout(act) {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var adapter: ChannelAdapter
    private lateinit var listView: RecyclerView
    private lateinit var sourceBtn: TextView
    private lateinit var statusTv: TextView
    private lateinit var emptyTv: TextView
    private lateinit var chipsRow: LinearLayout
    private lateinit var search: EditText

    private var all: List<Channel> = emptyList()
    private var shown: List<Channel> = emptyList()
    private var groupFilter = ""
    private var query = ""
    private var fetching = false
    private var chipsKey = ""
    private val FAV = "__fav__"

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
        setPadding(Ui.dp(act, 12), Ui.dp(act, 8), Ui.dp(act, 12), 0)
        layoutDirection = View.LAYOUT_DIRECTION_RTL

        val row = LinearLayout(act).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        sourceBtn = Ui.button(act, "لا يوجد مصدر").apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setOnClickListener { pickSource() }
        }
        val refresh = Ui.button(act, "⟳").apply {
            textSize = 18f
            setOnClickListener { fetchActive() }
        }
        row.addView(sourceBtn, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(refresh, LinearLayout.LayoutParams(Ui.dp(act, 54), WRAP).apply { marginStart = Ui.dp(act, 8) })
        addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        statusTv = Ui.tv(act, "", 11f, Ui.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(act, 6), 0, 0)
        }
        addView(statusTv, LinearLayout.LayoutParams(MATCH, WRAP))

        search = Ui.field(act, "🔍  ابحث عن قناة…")
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString() ?: ""
                render()
            }
        })
        addView(search, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 8) })

        val chipsScroll = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        chipsRow = LinearLayout(act).apply {
            orientation = HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        chipsScroll.addView(chipsRow, FrameLayout.LayoutParams(WRAP, WRAP))
        addView(chipsScroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 8) })

        val container = FrameLayout(act)
        listView = RecyclerView(act).apply {
            layoutManager = LinearLayoutManager(act)
            adapter = ChannelAdapter(
                act,
                { pos -> playAt(pos) },
                { pos -> infoAt(pos) },
                { c -> prefs.isFav(c.key(prefs.activeSourceId)) },
                { pos -> toggleFav(pos) },
                { c -> prefs.isLocked(c.key(prefs.activeSourceId)) }
            )
            setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 16))
            clipToPadding = false
        }
        this.adapter = listView.adapter as ChannelAdapter
        emptyTv = Ui.tv(act, "", 12f, Ui.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(Ui.dp(act, 18), Ui.dp(act, 30), Ui.dp(act, 18), Ui.dp(act, 18))
        }
        container.addView(listView, FrameLayout.LayoutParams(MATCH, MATCH))
        container.addView(emptyTv, FrameLayout.LayoutParams(MATCH, WRAP).apply { gravity = Gravity.TOP })
        addView(container, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    fun reload() {
        val s = prefs.activeSource()
        if (s == null) {
            sourceBtn.text = "لا يوجد مصدر — أضف من «المصادر»"
            all = emptyList()
            render()
            return
        }
        prefs.activeSourceId = s.id
        sourceBtn.text = s.name + "   ▾"
        all = prefs.loadChannels(s.id)
        render()
        if (all.isEmpty() && s.type != "direct" && !fetching) fetch(s)
    }

    fun fetchActive() {
        val s = prefs.activeSource()
        if (s == null) {
            onGoSources()
            return
        }
        if (s.type == "direct") {
            statusTv.text = "ده رابط واحد — شغّله من تبويب «المصادر»"
            return
        }
        fetch(s)
    }

    private fun fetch(s: Source) {
        if (fetching) return
        fetching = true
        statusTv.text = "جارٍ تحميل القنوات من " + s.name + "…"
        Thread {
            var r: List<Channel> = emptyList()
            var err = ""
            try {
                r = when (s.type) {
                    "xtream" -> Net.xtreamChannels(s)
                    "m3u" -> M3u.parse(Net.text(s.url))
                    "file" -> prefs.loadChannels(s.id)
                    else -> emptyList()
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            act.runOnUiThread {
                fetching = false
                if (r.isEmpty()) {
                    statusTv.text = "تعذّر التحميل" + (if (err.isNotBlank()) " — " + err else " — راجع بيانات المصدر")
                } else {
                    statusTv.text = ""
                    prefs.saveChannels(s.id, r)
                    if (prefs.activeSource()?.id == s.id) {
                        all = r
                        render()
                    }
                }
            }
        }.start()
    }

    private fun pickSource() {
        val list = prefs.sources
        if (list.isEmpty()) {
            onGoSources()
            return
        }
        val names = list.map { it.name + "  ·  " + it.typeLabel() }.toTypedArray()
        AlertDialog.Builder(act)
            .setTitle("اختار المصدر")
            .setItems(names) { _, which ->
                prefs.activeSourceId = list[which].id
                reload()
            }
            .setPositiveButton("إدارة المصادر") { _, _ -> onGoSources() }
            .show()
    }

    private fun toggleFav(pos: Int) {
        val c = shown.getOrNull(pos) ?: return
        prefs.toggleFav(c.key(prefs.activeSourceId))
        adapter.notifyItemChanged(pos)
        if (groupFilter == FAV) render()
    }

    private fun playAt(pos: Int) {
        val c = shown.getOrNull(pos) ?: return
        adapter.current = pos
        onPlay(shown, pos, prefs.activeSource()?.name ?: "IPTV", prefs.activeSourceId)
    }

    private fun infoAt(pos: Int) {
        val c = shown.getOrNull(pos) ?: return
        val key = c.key(prefs.activeSourceId)
        val locked = prefs.isLocked(key)
        val actions = ArrayList<String>()
        actions.add("▶  تشغيل")
        actions.add("🔗  نسخ الرابط")
        if (prefs.pin.isNotBlank() && !prefs.lockAll) actions.add(if (locked) "🔓  فتح القناة" else "🔒  قفل القناة")
        AlertDialog.Builder(act)
            .setTitle(c.name)
            .setItems(actions.toTypedArray()) { _, which ->
                when (which) {
                    0 -> playAt(pos)
                    1 -> {
                        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("url", c.url))
                    }
                    else -> {
                        prefs.toggleLock(key)
                        render()
                    }
                }
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun render() {
        val groups = LinkedHashSet<String>()
        for (c in all) if (c.group.isNotBlank()) groups.add(c.group)
        val key = groups.joinToString("|")
        if (key != chipsKey) {
            chipsKey = key
            chipsRow.removeAllViews()
            addChip("★ المفضلة", FAV)
            addChip("الكل", "")
            for (g in groups) addChip(g, g)
        }
        val q = query.trim().lowercase()
        val sid = prefs.activeSourceId
        shown = all.filter { c ->
            val gOk = when {
                groupFilter.isEmpty() -> true
                groupFilter == FAV -> prefs.isFav(c.key(sid))
                else -> c.group == groupFilter
            }
            gOk && (q.isEmpty() || c.name.lowercase().contains(q))
        }
        adapter.items = shown
        adapter.current = -1
        val empty = shown.isEmpty()
        listView.visibility = if (empty) View.GONE else View.VISIBLE
        emptyTv.visibility = if (empty) View.VISIBLE else View.GONE
        emptyTv.text = when {
            all.isEmpty() -> "لا توجد قنوات بعد.\n\nأضف مصدراً من تبويب «المصادر»\nأو اجلب قنوات الرسيفر من تبويب «الرسيفر»."
            groupFilter == FAV -> "مفيش قنوات في المفضلة لسه.\nدوس ☆ جنب أي قناة عشان تضيفها."
            else -> "مفيش نتائج مطابقة."
        }
    }

    private fun addChip(label: String, value: String) {
        val t = TextView(act).apply {
            text = label
            textSize = 11f
            setPadding(Ui.dp(act, 12), Ui.dp(act, 7), Ui.dp(act, 12), Ui.dp(act, 7))
            setTextColor(if (value == groupFilter) Color.BLACK else Ui.TEXT)
            background = if (value == groupFilter) Ui.round(act, Ui.ACCENT, Ui.ACCENT, 20)
            else Ui.pressed(act, Ui.CARD, Ui.ACCENT, 20)
            setOnClickListener {
                groupFilter = value
                chipsKey = ""
                render()
            }
        }
        chipsRow.addView(t, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = Ui.dp(act, 6) })
    }
}
