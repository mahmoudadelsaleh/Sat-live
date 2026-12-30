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
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * تاب التفعيل: صفحة واحدة بلا تمرير — كود الجهاز، الخطط كأزرار،
 * وخانة كود التفعيل أو التمديد. كل حاجة على قد الشاشة.
 */
class ActivationPanel(private val act: AppCompatActivity, private val onChanged: () -> Unit) {
    val view: View
    private lateinit var tvState: TextView
    private lateinit var etCode: EditText

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = UiKit.dp(act, v)

    /** الخطط كلها مع المشاهدة. الاسم اللي بيروح للمطوّر في واتساب. */
    private val plans = listOf(
        "10 جنيه — 3 شهور" to "3 شهور (10 جنيه)",
        "20 جنيه — 6 شهور" to "6 شهور (20 جنيه)",
        "30 جنيه — سنة" to "سنة (30 جنيه)",
        "40 جنيه — دائم" to "دائم (40 جنيه)"
    )

    init {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(act).apply {
            text = t; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun lp(top: Int = 6) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

        col.addView(tv("الاشتراك والتفعيل", 18f, Color.parseColor("#FF9800"), true)
            .apply { gravity = Gravity.CENTER }, lp(0))

        tvState = tv("", 14f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = UiKit.grad(act, Color.parseColor("#2A2C44"), Color.parseColor("#181A2C"), Color.parseColor("#4A4D70"), false, 14)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        col.addView(tvState, lp(8))

        // كود الجهاز وبجانبه زر النسخ — سطر واحد
        val codeRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        codeRow.addView(MaterialButton(act).apply {
            text = "نسخ"
            textSize = 12f
            minWidth = 0
            setOnClickListener { Clicks.tick(act); copy(License.deviceCode(act)) }
        }, LinearLayout.LayoutParams(WRAP, dp(40)))
        codeRow.addView(tv(License.deviceCode(act), 17f, Color.parseColor("#FFB74D"), true).apply {
            gravity = Gravity.CENTER; typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(6) })
        col.addView(codeRow, lp(8))

        col.addView(tv("خطط الاشتراك (كلها مع المشاهدة)", 13f, Color.parseColor("#FF9800"), true), lp(6))

        // أزرار الخطط: صفّان، كل زر بيبعت الاسم للمطوّر
        fun planBtn(i: Int): TextView = TextView(act).apply {
            text = plans[i].first
            textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            minHeight = dp(40)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = UiKit.keyBg(act, Color.parseColor("#34364F"), Color.parseColor("#FF9800"), false, 18)
            setOnClickListener { Clicks.tick(act); openWhatsapp(plans[i].second) }
        }
        val rowPlans1 = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        rowPlans1.addView(planBtn(0), LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        rowPlans1.addView(planBtn(1), LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        col.addView(rowPlans1, lp(4))
        val rowPlans2 = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        rowPlans2.addView(planBtn(2), LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        rowPlans2.addView(planBtn(3), LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        col.addView(rowPlans2, lp(4))

        col.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.grad(act, Color.parseColor("#2BD36E"), Color.parseColor("#1AA654"), Color.parseColor("#7FE8A9"), false, 24)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            elevation = dp(4).toFloat()
            isClickable = true
            setOnClickListener { Clicks.tick(act); askPlanThenWhatsapp() }
            addView(tv("💬", 18f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(30), dp(30)))
            addView(tv("طلب التفعيل من المطوّر عبر واتساب", 13f, Color.WHITE, true).apply {
                setPadding(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }, lp(10))

        col.addView(tv("كود التفعيل أو كود التمديد", 13f, Color.parseColor("#FF9800"), true), lp(8))
        etCode = EditText(act).apply {
            hint = "الصق الكود هنا"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE; textSize = 11f
            minLines = 1; maxLines = 3
            gravity = Gravity.TOP or Gravity.START
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        col.addView(etCode, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2) })
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(MaterialButton(act).apply {
            text = "لصق"
            setOnClickListener { Clicks.tick(act); paste() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
        row.addView(MaterialButton(act).apply {
            text = "تفعيل"
            setOnClickListener { Clicks.tick(act); activate() }
        }, LinearLayout.LayoutParams(0, dp(42), 2f))
        col.addView(row, lp(6))

        view = col
        refresh()
    }

    fun refresh() {
        val st = License.check(act)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val until = if (st.expiry == Long.MAX_VALUE) "دائم" else fmt.format(Date(st.expiry))
        tvState.text = when {
            st.active && st.kind == "trial" -> "✅ ${st.title}\n${License.remaining(st)}"
            st.active -> "✅ ${st.title}\nينتهي: $until  •  ${License.remaining(st)}"
            else -> "⛔ ${st.title}\nفعّل التطبيق لمتابعة الاستخدام"
        }
        tvState.setTextColor(if (st.active) Color.parseColor("#A5D6A7") else Color.parseColor("#EF9A9A"))
    }

    private fun copy(text: String) {
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("كود الجهاز", text))
        Toast.makeText(act, "تم النسخ", Toast.LENGTH_SHORT).show()
    }

    private fun paste() {
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        if (t.isNullOrBlank()) Toast.makeText(act, "لا يوجد نص منسوخ", Toast.LENGTH_SHORT).show() else etCode.setText(t.trim())
    }

    private fun activate() {
        val err = License.activate(act, etCode.text.toString())
        if (err != null) {
            AlertDialog.Builder(act).setTitle("تعذّر التفعيل").setMessage(err).setPositiveButton("حسناً", null).show()
        } else {
            Toast.makeText(act, "تم ✓", Toast.LENGTH_LONG).show()
            refresh()
            onChanged()
        }
    }

    private fun askPlanThenWhatsapp() {
        AlertDialog.Builder(act)
            .setTitle("اختر الخطة")
            .setItems(plans.map { it.first }.toTypedArray()) { _, i -> openWhatsapp(plans[i].second) }
            .show()
    }

    private fun openWhatsapp(plan: String) {
        val msg = "السلام عليكم، أريد تفعيل تطبيق SatLiveMas.\nالخطة: $plan\nكود الجهاز: ${License.deviceCode(act)}"
        val uri = Uri.parse("https://wa.me/${License.WA_NUMBER}?text=" + Uri.encode(msg))
        try { act.startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (e: Exception) {
            Toast.makeText(act, "تعذّر فتح واتساب", Toast.LENGTH_SHORT).show()
        }
    }
}
