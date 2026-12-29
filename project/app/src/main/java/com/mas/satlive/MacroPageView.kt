package com.mas.satlive

import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

/**
 * صفحة الريموت المبرمج: أزرار من عند المستخدم، كل زر يرسل سلسلة أوامر للرسيفر
 * (مثلاً: ١ ثم ٢ ثم ٣، أو MENU ثم DOWN ثم OK).
 */
class MacroPageView(private val act: AppCompatActivity) : FrameLayout(act) {
    private val api = ReceiverApi.shared(act)
    private val exec = Executors.newSingleThreadExecutor()
    private val store = Store(act.applicationContext)
    private lateinit var listBox: LinearLayout
    private lateinit var tvStatus: TextView

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = Pad.dp(act, v)

    private val names = linkedMapOf(
        "▲" to "up", "▼" to "down", "◀" to "left", "▶" to "right", "OK" to "enter",
        "رجوع" to "exit", "قائمة" to "menu", "معلومة" to "info", "EPG" to "epg",
        "CH +" to "channel_up", "CH −" to "channel_down", "VOL +" to "volumn_up", "VOL −" to "volumn_down",
        "TV/RADIO" to "tv_radio", "مفضلة" to "fav", "سابق" to "recall", "صوت" to "audio",
        "0" to "zero", "1" to "one", "2" to "two", "3" to "three", "4" to "four",
        "5" to "five", "6" to "six", "7" to "seven", "8" to "eight", "9" to "nine"
    )

    init {
        setBackgroundColor(Pad.DARK)
        build()
    }

    private fun build() {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            setPadding(dp(10), dp(8), dp(10), dp(16))
        }
        col.addView(Pad.title(act, "الريموت المبرمج"))
        tvStatus = Pad.status(act)
        tvStatus.text = "● اضغط زر لتشغيله، واضغط مطوّلاً لتعديله"
        col.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP))

        listBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(listBox, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(Pad.key(act, "＋ إضافة زر مبرمج", 14f, Color.parseColor("#1B3A2B")) { edit(-1) },
            LinearLayout.LayoutParams(MATCH, dp(52)).apply { setMargins(0, dp(10), 0, 0) })

        addView(ScrollView(act).apply { addView(col) }, LayoutParams(MATCH, MATCH))
        render()
    }

    private fun render() {
        listBox.removeAllViews()
        val macros = store.macroList()
        if (macros.isEmpty()) {
            listBox.addView(Pad.text(act, "لسه مفيش أزرار. اعمل زر يرسل أي سلسلة أوامر تحبها.", 12f, Color.GRAY)
                .apply { setPadding(0, dp(10), 0, dp(10)) }, LinearLayout.LayoutParams(MATCH, WRAP))
            return
        }
        for ((i, m) in macros.withIndex()) {
            val label = m.first
            val keys = m.second
            val b = Pad.key(act, label, 14f, Color.parseColor("#2A2438"), onPress = { run(label, keys) }, onLong = { edit(i) })
            listBox.addView(b, LinearLayout.LayoutParams(MATCH, dp(56)).apply { setMargins(0, dp(4), 0, dp(4)) })
        }
    }

    private fun run(label: String, keys: List<String>) {
        tvStatus.text = "● جارٍ تنفيذ: $label"
        exec.execute {
            var okAll = true
            for (k in keys) {
                try {
                    val r = api.key(k)
                    if (r.code !in 200..299) okAll = false
                } catch (e: Exception) {
                    okAll = false
                }
                try { Thread.sleep(150) } catch (e: Exception) { }
            }
            post { if (::tvStatus.isInitialized) tvStatus.text = if (okAll) "● تم تنفيذ $label" else "● بعض الأوامر لم تصل" }
        }
    }

    private fun edit(index: Int) {
        val macros = store.macroList().toMutableList()
        val existing = if (index in macros.indices) macros[index] else null
        val seq = existing?.second?.toMutableList() ?: mutableListOf<String>()

        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val etName = EditText(act).apply {
            hint = "اسم الزر (مثال: قناة الأفلام)"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
            setText(existing?.first ?: "")
        }
        box.addView(etName, LinearLayout.LayoutParams(MATCH, WRAP))

        val seqText = Pad.text(act, "", 12f, Color.parseColor("#FFCC80")).apply { gravity = Gravity.START }
        fun refreshSeq() {
            seqText.text = if (seq.isEmpty()) "لسه فاضي — اضغط أزرار تحت" else seq.joinToString(" ← ") { nameOf(it) }
        }
        box.addView(seqText, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(8), 0, dp(4)) })
        refreshSeq()

        val scroll = ScrollView(act).apply { layoutParams = LinearLayout.LayoutParams(MATCH, dp(240)) }
        val pad = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val entries = names.entries.toList()
        var i = 0
        while (i < entries.size) {
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            var count = 0
            while (i < entries.size && count < 4) {
                val (label, keyName) = entries[i]
                row.addView(Pad.key(act, label, 11f, Pad.KEY, onPress = {
                    seq.add(keyName)
                    refreshSeq()
                }), LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
                i += 1
                count += 1
            }
            pad.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        scroll.addView(pad)
        box.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP))

        val dlg = AlertDialog.Builder(act)
            .setTitle(if (existing == null) "زر مبرمج جديد" else "تعديل الزر")
            .setView(ScrollView(act).apply { addView(box) })
            .setPositiveButton("حفظ") { _, _ ->
                val name = etName.text.toString().trim().ifBlank { "زر مبرمج" }
                if (seq.isEmpty()) {
                    tvStatus.text = "● الزر من غير أوامر، مش هيتحفظ"
                    return@setPositiveButton
                }
                if (index in macros.indices) macros[index] = Pair(name, seq.toList())
                else macros.add(Pair(name, seq.toList()))
                store.saveMacros(macros)
                render()
                tvStatus.text = "● تم حفظ $name"
            }
            .setNegativeButton("إلغاء", null)
        if (index in macros.indices) {
            dlg.setNeutralButton("حذف") { _, _ ->
                macros.removeAt(index)
                store.saveMacros(macros)
                render()
                tvStatus.text = "● تم حذف الزر"
            }
        }
        dlg.show()
    }

    private fun nameOf(key: String): String = names.entries.firstOrNull { it.value == key }?.key ?: key
}
