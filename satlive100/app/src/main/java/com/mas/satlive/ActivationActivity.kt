package com.mas.satlive

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** شاشة الاشتراك والتفعيل. */
class ActivationActivity : AppCompatActivity() {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private lateinit var tvState: TextView
    private lateinit var etCode: EditText

    private fun dp(v: Int) = UiKit.dp(this, v)

    private val plans = listOf(
        "أسبوع مجاناً بالمشاهدة (تجربة)" to "تجربة أسبوع",
        "٣ شهور — ١٠ جنيه (بالمشاهدة)" to "٣ شهور (١٠ جنيه)",
        "٦ شهور — ٢٠ جنيه (بالمشاهدة)" to "٦ شهور (٢٠ جنيه)",
        "سنة — ٣٠ جنيه (بالمشاهدة)" to "سنة (٣٠ جنيه)",
        "دائم — ٤٠ جنيه (بالمشاهدة)" to "دائم (٤٠ جنيه)",
        "تمديد أسبوع بكود" to "تمديد أسبوع"
    )

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(18), dp(18), dp(30))
        }
        fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun lp(top: Int = 8) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

        col.addView(TextView(this).apply { text = brandSpannable(); textSize = 28f; gravity = Gravity.CENTER }, lp(0))
        col.addView(tv("الاشتراك والتفعيل", 18f, Color.parseColor("#FF9800"), true).apply { gravity = Gravity.CENTER }, lp(2))

        tvState = tv("", 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = UiKit.grad(this@ActivationActivity, Color.parseColor("#2A2C44"), Color.parseColor("#181A2C"), Color.parseColor("#4A4D70"), false, 16)
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }
        col.addView(tvState, lp(14))

        col.addView(tv("كود جهازك (أرسله للمطوّر):", 13f, Color.LTGRAY), lp(16))
        val codeBox = tv(License.deviceCode(this), 22f, Color.parseColor("#FFB74D"), true).apply {
            gravity = Gravity.CENTER; typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        col.addView(codeBox, lp(4))
        col.addView(MaterialButton(this).apply {
            text = "نسخ كود الجهاز"
            setOnClickListener { copy("كود الجهاز", License.deviceCode(this@ActivationActivity)) }
        }, lp(4))

        col.addView(tv("الخطط", 15f, Color.parseColor("#FF9800"), true), lp(18))
        col.addView(tv(plans.joinToString("\n") { "• " + it.first }, 14f).apply { setLineSpacing(0f, 1.3f) }, lp(4))

        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.grad(this@ActivationActivity, Color.parseColor("#2BD36E"), Color.parseColor("#1AA654"), Color.parseColor("#7FE8A9"), false, 28)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            elevation = dp(4).toFloat()
            isClickable = true
            setOnClickListener { askPlanThenWhatsapp() }
            addView(ImageView(this@ActivationActivity).apply { setImageResource(R.drawable.ic_whatsapp) },
                LinearLayout.LayoutParams(dp(38), dp(38)))
            addView(tv("طلب التفعيل من المطوّر عبر واتساب", 15f, Color.WHITE, true).apply {
                setPadding(dp(10), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }, lp(18))

        col.addView(tv(if (License.integrityOk(this)) "✔ نسخة موثوقة" else "⚠ بصمة التوقيع: " + License.signatureHash(this).take(16), 11f, Color.GRAY), lp(14))
        col.addView(tv("كود التفعيل", 15f, Color.parseColor("#FF9800"), true), lp(20))
        etCode = EditText(this).apply {
            hint = "الصق كود التفعيل هنا"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE; textSize = 12f
            minLines = 3; gravity = Gravity.TOP or Gravity.START
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        col.addView(etCode, lp(4))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(MaterialButton(this).apply { text = "لصق"; setOnClickListener { paste() } },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(6) })
        row.addView(MaterialButton(this).apply { text = "تفعيل"; setOnClickListener { activate() } },
            LinearLayout.LayoutParams(0, WRAP, 2f))
        col.addView(row, lp(6))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(col)
        })
        refresh()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (License.check(this@ActivationActivity).active) finish() else finishAffinity()
            }
        })
    }

    private fun refresh() {
        val st = License.check(this)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val until = if (st.expiry == Long.MAX_VALUE) "دائم" else fmt.format(Date(st.expiry))
        tvState.text = when {
            st.active && st.kind == "trial" -> "✅ ${st.title}\n${License.remaining(st)}"
            st.active -> "✅ ${st.title}\nينتهي: $until  •  ${License.remaining(st)}"
            else -> "⛔ ${st.title}\nفعّل التطبيق لمتابعة الاستخدام"
        }
        tvState.setTextColor(if (st.active) Color.parseColor("#A5D6A7") else Color.parseColor("#EF9A9A"))
    }

    private fun copy(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, "تم النسخ", Toast.LENGTH_SHORT).show()
    }

    private fun paste() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        if (t.isNullOrBlank()) Toast.makeText(this, "لا يوجد نص منسوخ", Toast.LENGTH_SHORT).show() else etCode.setText(t.trim())
    }

    private fun activate() {
        val err = License.activate(this, etCode.text.toString())
        if (err != null) {
            AlertDialog.Builder(this).setTitle("تعذّر التفعيل").setMessage(err).setPositiveButton("حسناً", null).show()
        } else {
            Toast.makeText(this, "تم التفعيل ✓", Toast.LENGTH_LONG).show()
            refresh()
            finish()
        }
    }

    private fun askPlanThenWhatsapp() {
        AlertDialog.Builder(this)
            .setTitle("اختر الخطة")
            .setItems(plans.map { it.first }.toTypedArray()) { _, i -> openWhatsapp(plans[i].second) }
            .show()
    }

    private fun openWhatsapp(plan: String) {
        val msg = "السلام عليكم، أريد تفعيل تطبيق SatLiveMas.\nالخطة: $plan\nكود الجهاز: ${License.deviceCode(this)}"
        val uri = Uri.parse("https://wa.me/${License.WA_NUMBER}?text=" + Uri.encode(msg))
        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (e: Exception) {
            Toast.makeText(this, "تعذّر فتح واتساب", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }
}
