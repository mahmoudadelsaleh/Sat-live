package com.mas.satlive

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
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
import kotlin.concurrent.thread

/**
 * صفحة ريموت GX (رسيفرات GX6605 / GMScreen على المنفذ 20000) داخل التمرير المتصل.
 * الأرقام لها أكواد جاهزة، وأي زر تاني يتعاير بالضغط المطوّل وكتابة الكود.
 */
class GxPageView(private val act: AppCompatActivity) : FrameLayout(act) {
    private val prefs = act.getSharedPreferences("gm", Context.MODE_PRIVATE)
    private val gm = GmHub.get()
    private lateinit var etIp: EditText
    private lateinit var tvStatus: TextView

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = Pad.dp(act, v)

    init {
        setBackgroundColor(Pad.DARK)
        gm.useXml = prefs.getBoolean("xml", true)
        build()
        gm.onState = { s -> post { if (::tvStatus.isInitialized) tvStatus.text = s } }
    }

    /** يُنادى لما يُفتح التاب، فما نفتحش اتصال من أول تشغيل التطبيق. */
    fun onShown() {
        if (etIp.text.isNotBlank() && !gm.ready) connect()
    }

    private fun defaultCode(name: String): Int = when (name) {
        "D1" -> 1; "D2" -> 2; "D3" -> 3; "D4" -> 4; "D5" -> 5
        "D6" -> 6; "D7" -> 7; "D8" -> 8; "D9" -> 9; "D0" -> 10
        else -> -1
    }

    private fun codeOf(name: String): Int = prefs.getInt("k_$name", defaultCode(name))

    private fun key(label: String, name: String, size: Float = 12f, base: Int = Pad.KEY): TextView =
        Pad.key(act, label, size, base, onPress = {
            val code = codeOf(name)
            if (code < 0) {
                calibrate(name, label)
            } else if (gm.ready) {
                gm.key(code)
            } else {
                tvStatus.text = "غير متصل بالرسيفر — اضغط اتصال"
            }
        }, onLong = { calibrate(name, label) })

    private fun build() {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            setPadding(dp(10), dp(8), dp(10), dp(16))
        }
        col.addView(Pad.title(act, "ريموت GX (GX6605)"))

        val top = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        etIp = EditText(act).apply {
            hint = "آيبي الرسيفر"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            textSize = 14f; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine()
            setText(prefs.getString("ip", "") ?: "")
        }
        top.addView(etIp, LinearLayout.LayoutParams(0, WRAP, 1.6f))
        top.addView(button("بحث") { scan() }, LinearLayout.LayoutParams(0, WRAP, 0.8f))
        top.addView(button("اتصال") { connect() }, LinearLayout.LayoutParams(0, WRAP, 0.9f))
        top.addView(button("⚙") { options() }, LinearLayout.LayoutParams(0, WRAP, 0.6f))
        col.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        tvStatus = Pad.status(act)
        tvStatus.text = gm.state
        col.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(
            Pad.row(act, 52,
                key("⏻", "POWER", 16f, Color.parseColor("#B71C1C")) to 1.2f,
                null to 1.6f,
                key("🔇", "MUTE", 14f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 50,
                key("▶❚❚", "PLAYPAUSE", 10f) to 1f,
                key("USB", "USB", 10f) to 1f,
                key("●", "REC", 12f) to 1f,
                key("INFO", "INFO", 10f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 50,
                key("⏮", "PREV", 13f, Color.parseColor("#8E2424")) to 1f,
                key("⏭", "NEXT", 13f, Color.parseColor("#1B5E20")) to 1f,
                key("◀◀", "REW", 11f, Color.parseColor("#7A6600")) to 1f,
                key("▶▶", "FF", 11f, Color.parseColor("#0D47A1")) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 50, key("FAV", "FAV", 10f) to 1f, null to 2f, key("SAT", "SAT", 10f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(Pad.row(act, 50, null to 1f, key("▲", "UP", 15f) to 1.3f, null to 1f), LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(
            Pad.row(act, 54, key("◀", "LEFT", 15f) to 1f, key("OK", "OK", 14f, Color.parseColor("#26262B")) to 1.3f, key("▶", "RIGHT", 15f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 50, key("MENU", "MENU", 8f) to 1f, key("▼", "DOWN", 15f) to 1.3f, key("EXIT", "EXIT", 8f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 44,
                key("SUBTITLE", "SUBTITLE", 8f) to 1f,
                key("TXT", "TXT", 9f) to 1f,
                key("RECALL", "RECALL", 8f) to 1f,
                key("AUDIO", "AUDIO", 8f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(Pad.row(act, 44, key("PAGE +", "PAGEUP", 12f) to 1f, key("PAGE −", "PAGEDOWN", 12f) to 1f), LinearLayout.LayoutParams(MATCH, WRAP))
        for (r in listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))) {
            col.addView(
                Pad.row(act, 46, *r.map { Pair<android.view.View?, Float>(key("$it", "D$it", 14f), 1f) }.toTypedArray()),
                LinearLayout.LayoutParams(MATCH, WRAP)
            )
        }
        col.addView(
            Pad.row(act, 46,
                key("EPG", "EPG", 9f) to 1f,
                key("0", "D0", 14f) to 1f,
                key("TV/RADIO", "TVRADIO", 8f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(Pad.text(act, "الأرقام شغالة جاهزة. أي زر تاني: اضغط عليه مطوّلاً واكتب كوده.", 12f, Color.GRAY)
            .apply { setPadding(0, dp(12), 0, 0) }, LinearLayout.LayoutParams(MATCH, WRAP))

        addView(ScrollView(act).apply { addView(col) }, LayoutParams(MATCH, MATCH))
    }

    private fun button(label: String, a: () -> Unit): TextView =
        Pad.text(act, label, 12f, Color.WHITE, true).apply {
            background = UiKit.keyBg(act, Color.parseColor("#262840"), Pad.ACCENT, false, 18)
            setPadding(dp(2), dp(10), dp(2), dp(10))
            setOnClickListener { a() }
        }

    private fun calibrate(name: String, label: String) {
        val et = EditText(act).apply {
            hint = "كود الزر (رقم)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            setText(if (codeOf(name) >= 0) codeOf(name).toString() else "")
            typeface = Typeface.MONOSPACE
        }
        AlertDialog.Builder(act)
            .setTitle("معايرة زر $label")
            .setMessage("جرّب الأرقام لحد ما الزر يعمل على الرسيفر، وبعدين احفظ.")
            .setView(et)
            .setPositiveButton("حفظ") { _, _ ->
                val c = et.text.toString().toIntOrNull()
                if (c != null) {
                    prefs.edit().putInt("k_$name", c).apply()
                    tvStatus.text = "تم حفظ كود $label = $c"
                }
            }
            .setNeutralButton("مسح الربط") { _, _ -> prefs.edit().remove("k_$name").apply() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun options() {
        val items = arrayOf(
            "بروتوكول الإرسال: " + (if (gm.useXml) "XML" else "JSON") + " (اضغط للتبديل)",
            "مسح كل أكواد المعايرة"
        )
        AlertDialog.Builder(act).setTitle("خيارات GX").setItems(items) { _, i ->
            when (i) {
                0 -> {
                    gm.useXml = !gm.useXml
                    prefs.edit().putBoolean("xml", gm.useXml).apply()
                    tvStatus.text = "البروتوكول: " + (if (gm.useXml) "XML" else "JSON")
                }
                1 -> {
                    val e = prefs.edit()
                    for (k in prefs.all.keys) if (k.startsWith("k_")) e.remove(k)
                    e.apply()
                    tvStatus.text = "تم مسح الأكواد"
                }
            }
        }.show()
    }

    private fun connect() {
        val ip = etIp.text.toString().trim()
        if (ip.isEmpty()) { tvStatus.text = "اكتب آيبي الرسيفر أو اضغط بحث"; return }
        prefs.edit().putString("ip", ip).apply()
        gm.connect(ip)
    }

    private fun scan() {
        tvStatus.text = "جارٍ البحث عن رسيفر على المنفذ 20000…"
        thread {
            val hosts = Discovery.findHosts(20000)
            post {
                when {
                    hosts.isEmpty() -> tvStatus.text = "لم أجد رسيفراً. اكتب آيبيه يدوياً."
                    hosts.size == 1 -> { etIp.setText(hosts[0]); tvStatus.text = "وجدت ${hosts[0]}" }
                    else -> AlertDialog.Builder(act).setTitle("اختر الرسيفر")
                        .setItems(hosts.toTypedArray()) { _, i -> etIp.setText(hosts[i]) }.show()
                }
            }
        }
    }
}
