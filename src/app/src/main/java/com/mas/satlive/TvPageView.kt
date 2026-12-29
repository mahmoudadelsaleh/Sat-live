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
 * صفحة ريموت التلفزيون (Android TV / Google TV) داخل التمرير المتصل.
 * نفس بروتوكول AtvClient الذي في الشاشة القديمة، بواجهة مختصرة تناسب تاب.
 */
class TvPageView(private val act: AppCompatActivity) : FrameLayout(act) {
    private val prefs = act.getSharedPreferences("atv", Context.MODE_PRIVATE)
    private val client = AtvHub.get(act)
    private lateinit var etIp: EditText
    private lateinit var tvStatus: TextView

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = Pad.dp(act, v)

    init {
        setBackgroundColor(Pad.DARK)
        build()
        client.onState = { s -> post { if (::tvStatus.isInitialized) tvStatus.text = s } }
    }

    /** يُنادى لما يُفتح التاب، فما نفتحش اتصال من أول تشغيل التطبيق. */
    fun onShown() {
        if (etIp.text.isNotBlank() && !client.ready) connect()
    }

    private fun key(label: String, code: Int, base: Int = Pad.KEY): TextView =
        Pad.key(act, label, 13f, base) { client.key(code) }

    private fun build() {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            setPadding(dp(10), dp(8), dp(10), dp(16))
        }
        col.addView(Pad.title(act, "ريموت التلفزيون (Google TV)"))

        val top = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        etIp = EditText(act).apply {
            hint = "آيبي التلفاز"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            textSize = 14f; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine()
            setText(prefs.getString("host", "") ?: "")
        }
        top.addView(etIp, LinearLayout.LayoutParams(0, WRAP, 1.6f))
        top.addView(button("بحث") { scan() }, LinearLayout.LayoutParams(0, WRAP, 0.8f))
        top.addView(button("إقران") { pair() }, LinearLayout.LayoutParams(0, WRAP, 0.8f))
        top.addView(button("اتصال") { connect() }, LinearLayout.LayoutParams(0, WRAP, 0.9f))
        col.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        tvStatus = Pad.status(act)
        tvStatus.text = client.state
        col.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(
            Pad.row(act, 52,
                key("⏻", 26, Color.parseColor("#B71C1C")) to 1f,
                key("INPUT", 178) to 1.3f,
                key("⚙", 176) to 1f,
                key("🔍", 84) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(Pad.row(act, 52, null to 1f, key("▲", 19) to 1.3f, null to 1f), LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(
            Pad.row(act, 52, key("◀", 21) to 1f, key("OK", 23, Color.parseColor("#E65100")) to 1.3f, key("▶", 22) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(Pad.row(act, 52, null to 1f, key("▼", 20) to 1.3f, null to 1f), LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(
            Pad.row(act, 52, key("رجوع", 4) to 1f, key("الرئيسية", 3) to 1f, key("قائمة", 82) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 52, key("VOL −", 25) to 1f, key("MUTE", 164) to 1f, key("VOL +", 24) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 52, key("CH −", 167) to 1f, key("CH +", 166) to 1f, key("TV", 170) to 1f, key("GUIDE", 172) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 52, key("⏪", 89) to 1f, key("▶❚❚", 85) to 1f, key("⏩", 90) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(
            Pad.row(act, 52, key("⏮", 88) to 1f, key("■", 86) to 1f, key("⏭", 87) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(Pad.text(act, "أول مرة: اضغط «إقران» فيظهر كود من ٦ خانات على التلفاز، اكتبه هنا.", 12f, Color.GRAY)
            .apply { setPadding(0, dp(12), 0, 0) }, LinearLayout.LayoutParams(MATCH, WRAP))

        addView(ScrollView(act).apply { addView(col) }, LayoutParams(MATCH, MATCH))
    }

    private fun button(label: String, a: () -> Unit): TextView =
        Pad.text(act, label, 12f, Color.WHITE, true).apply {
            background = UiKit.keyBg(act, Color.parseColor("#262840"), Pad.ACCENT, false, 18)
            setPadding(dp(2), dp(10), dp(2), dp(10))
            setOnClickListener { a() }
        }

    private fun host(): String = etIp.text.toString().trim()

    private fun connect() {
        val ip = host()
        if (ip.isEmpty()) { tvStatus.text = "اكتب آيبي التلفاز أو اضغط بحث"; return }
        prefs.edit().putString("host", ip).apply()
        client.connect(ip)
    }

    private fun scan() {
        tvStatus.text = "جارٍ البحث عن أجهزة Google TV…"
        thread {
            val hosts = Discovery.findHosts(6466)
            post {
                when {
                    hosts.isEmpty() -> tvStatus.text = "لم أجد جهازاً. اكتب آيبيه يدوياً."
                    hosts.size == 1 -> { etIp.setText(hosts[0]); tvStatus.text = "وجدت ${hosts[0]}" }
                    else -> AlertDialog.Builder(act).setTitle("اختر التلفاز")
                        .setItems(hosts.toTypedArray()) { _, i -> etIp.setText(hosts[i]) }.show()
                }
            }
        }
    }

    private fun pair() {
        val ip = host()
        if (ip.isEmpty()) { tvStatus.text = "اكتب آيبي التلفاز أولاً"; return }
        tvStatus.text = "جارٍ الإقران… سيظهر كود على شاشة التلفاز"
        thread {
            try {
                val sess = client.startPairing(ip)
                post { askCode(ip, sess) }
            } catch (e: Exception) {
                post { tvStatus.text = "فشل الإقران: ${e.javaClass.simpleName} ${e.message ?: ""}" }
            }
        }
    }

    private fun askCode(ip: String, sess: AtvClient.PairSession) {
        val et = EditText(act).apply {
            hint = "الكود الظاهر على التلفاز (6 خانات)"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
            typeface = Typeface.MONOSPACE
        }
        AlertDialog.Builder(act)
            .setTitle("كود الإقران")
            .setView(et)
            .setCancelable(false)
            .setPositiveButton("تأكيد") { _, _ ->
                val code = et.text.toString()
                thread {
                    val ok = client.finishPairing(sess, code)
                    post {
                        if (ok) {
                            prefs.edit().putString("host", ip).apply()
                            tvStatus.text = "تم الإقران ✓ جارٍ الاتصال…"
                            client.connect(ip)
                        } else {
                            tvStatus.text = "الكود غير صحيح أو انتهت الجلسة، اضغط إقران من جديد."
                        }
                    }
                }
            }
            .setNegativeButton("إلغاء") { _, _ -> try { sess.sock.close() } catch (e: Exception) { } }
            .show()
    }
}
