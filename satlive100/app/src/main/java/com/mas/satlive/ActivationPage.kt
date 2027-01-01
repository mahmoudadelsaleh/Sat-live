package com.mas.satlive

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** تبويب التفعيل: الحالة، كود الجهاز، الخطط، وكود التفعيل. */
class ActivationPage(private val act: AppCompatActivity) : ScrollView(act) {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private lateinit var tvState: TextView
    private lateinit var etCode: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val plans = listOf(
        "أسبوع مجاناً بالمشاهدة (تجربة)",
        "٣ شهور — ١٠ جنيه (بالمشاهدة)",
        "٦ شهور — ٢٠ جنيه (بالمشاهدة)",
        "سنة — ٣٠ جنيه (بالمشاهدة)",
        "دائم — ٤٠ جنيه (بالمشاهدة)",
        "تمديد أسبوع بكود"
    )

    init {
        setBackgroundColor(Color.parseColor("#0F0E2A"))
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(12), dp(16), dp(28))
        }
        fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(act).apply {
            text = t; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun lp(top: Int = 8) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

        col.addView(tv("الاشتراك والتفعيل", 18f, Color.parseColor("#FF9800"), true).apply { gravity = Gravity.CENTER }, lp(0))
        tvState = tv("", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = UiKit.grad(act, Color.parseColor("#2A2C44"), Color.parseColor("#181A2C"), Color.parseColor("#4A4D70"), false, 16)
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }
        col.addView(tvState, lp(10))

        col.addView(tv("كود جهازك (أرسله للمطوّر):", 12f, Color.LTGRAY), lp(14))
        col.addView(tv(License.deviceCode(act), 20f, Color.parseColor("#FFB74D"), true).apply {
            gravity = Gravity.CENTER; typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
        }, lp(2))
        col.addView(TextView(act).apply {
            text = "نسخ كود الجهاز"; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(9), dp(8), dp(9))
            background = UiKit.keyBg(act, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 40)
            setOnClickListener {
                val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("code", License.deviceCode(act)))
                android.widget.Toast.makeText(act, "تم النسخ", android.widget.Toast.LENGTH_SHORT).show()
            }
        }, lp(6))

        col.addView(tv("الخطط", 14f, Color.parseColor("#FF9800"), true), lp(16))
        for (p in plans) col.addView(tv("• " + p, 13f), lp(3))

        col.addView(TextView(act).apply {
            text = "طلب التفعيل من المطوّر عبر واتساب"; textSize = 13f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = UiKit.keyBg(act, Color.parseColor("#1AA654"), Color.parseColor("#7FE8A9"), false, 40)
            setPadding(dp(10), dp(11), dp(10), dp(11))
            setOnClickListener { whatsapp() }
        }, lp(14))

        col.addView(tv("كود التفعيل", 14f, Color.parseColor("#FF9800"), true), lp(16))
        etCode = EditText(act).apply {
            hint = "الصق كود التفعيل هنا"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE; textSize = 12f; minLines = 3
            gravity = Gravity.TOP or Gravity.START
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        col.addView(etCode, lp(4))
        col.addView(TextView(act).apply {
            text = "تفعيل"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = UiKit.keyBg(act, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 40)
            setPadding(dp(8), dp(11), dp(8), dp(11))
            setOnClickListener { activate() }
        }, lp(8))

        addView(col)
        refresh()
    }

    fun refresh() {
        val st = License.check(act)
        tvState.text = when {
            st.active && st.kind == "trial" -> "✅ ${st.title}\n${License.remaining(st)}"
            st.active -> "✅ ${st.title}\n${License.remaining(st)}"
            else -> "⛔ ${st.title}\nفعّل لمتابعة كل المزايا"
        }
        tvState.setTextColor(if (st.active) Color.parseColor("#A5D6A7") else Color.parseColor("#EF9A9A"))
    }

    private fun activate() {
        val err = License.activate(act, etCode.text.toString())
        if (err != null) {
            android.app.AlertDialog.Builder(act).setTitle("تعذّر التفعيل").setMessage(err)
                .setPositiveButton("حسناً", null).show()
        } else {
            android.widget.Toast.makeText(act, "تم التفعيل ✓", android.widget.Toast.LENGTH_LONG).show()
            refresh()
        }
    }

    private fun whatsapp() {
        val msg = "السلام عليكم، أريد تفعيل تطبيق SATipMAS.\nكود الجهاز: " + License.deviceCode(act)
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + License.WA_NUMBER + "?text=" + Uri.encode(msg))))
        } catch (e: Exception) {
            android.widget.Toast.makeText(act, "تعذّر فتح واتساب", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
