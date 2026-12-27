package com.mas.satlive.probe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * SatLive Probe: فحص شبكة الرسيفرات — اكتشاف، منافذ، مسارات API، أشكال البث، ولقطة الشاشة.
 * كل الفحص محدود: مهلة لكل طلب، سقف لعدد الطلبات، وزر إيقاف.
 */
class ProbeActivity : AppCompatActivity() {

    private val report = StringBuilder()
    private lateinit var resultsBox: LinearLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var fUser: EditText
    private lateinit var fPass: EditText
    private lateinit var fLogin: EditText
    @Volatile private var running = false
    @Volatile private var cancel = false



    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }
        root.addView(TextView(this).apply {
            text = "SatLive Probe"
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "فحص شبكة الرسيفرات: اكتشاف، منافذ، مسارات API، أشكال البث، ولقطة الشاشة"
            setTextColor(Color.parseColor("#B0BEC5"))
            textSize = 11f
            setPadding(0, dp(2), 0, dp(8))
        })

        // بيانات الدخول: بتتستخدم على أي جهاز محمي، وبنفس أسلوب التطبيق الرئيسي
        val creds = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fUser = EditText(this).apply {
            hint = "يوزر"
            setText("root")
            setTextColor(Color.WHITE)
            textSize = 12f
            setHintTextColor(Color.GRAY)
        }
        fPass = EditText(this).apply {
            hint = "باسورد"
            setText("root")
            setTextColor(Color.WHITE)
            textSize = 12f
            setHintTextColor(Color.GRAY)
        }
        fLogin = EditText(this).apply {
            hint = "مسار الدخول"
            setText("/m/Login.htm")
            setTextColor(Color.WHITE)
            textSize = 12f
            setHintTextColor(Color.GRAY)
        }
        creds.addView(fUser, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f))
        creds.addView(fPass, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f))
        creds.addView(fLogin, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f))
        root.addView(creds)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(action("▶ ابدأ الفحص", Color.parseColor("#66BB6A")) { start() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        buttons.addView(action("⏹ إيقاف", Color.parseColor("#EF5350")) { cancel = true }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        root.addView(buttons)

        status = TextView(this).apply {
            text = "جاهز. اضغط «ابدأ الفحص» والموبايل على نفس شبكة الرسيفر."
            setTextColor(Color.parseColor("#FFCC80"))
            textSize = 12f
            setPadding(0, dp(8), 0, dp(6))
        }
        root.addView(status)

        resultsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this)
        scroll.addView(resultsBox)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(action("📋 نسخ التقرير", Color.parseColor("#4FC3F7")) { copyReport() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        bottom.addView(action("📤 مشاركة", Color.parseColor("#FFB74D")) { shareReport() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        bottom.addView(action("🧹 مسح", Color.WHITE) { clear() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        root.addView(bottom)

        setContentView(root)

        val last = File(filesDir, "last_report.txt")
        if (last.exists()) {
            try {
                val txt = last.readText()
                report.append(txt)
                for (l in txt.lines()) addLine(l, false)
                status.text = "آخر تقرير محفوظ على الجهاز. اضغط «ابدأ الفحص» لتقرير جديد."
            } catch (e: Exception) { }
        }
    }

    private fun action(t: String, color: Int, a: () -> Unit) = TextView(this).apply {
        text = t
        setTextColor(color)
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(11), dp(10), dp(11))
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#3A3D5C"), Color.parseColor("#262840"))
        ).apply {
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor("#55587A"))
        }
        setOnClickListener { a() }
    }

    private fun addLine(text: String, scrollToEnd: Boolean = true) {
        if (text.isBlank()) return
        val tv = TextView(this).apply {
            this.text = text
            textSize = 11.5f
            setTextColor(
                when {
                    text.startsWith("✅") -> Color.parseColor("#A5D6A7")
                    text.startsWith("❌") -> Color.parseColor("#EF9A9A")
                    text.startsWith("⚠") -> Color.parseColor("#FFCC80")
                    text.startsWith("—") -> Color.parseColor("#90CAF9")
                    else -> Color.WHITE
                }
            )
            typeface = if (text.startsWith("—")) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
            setPadding(0, dp(2), 0, dp(2))
        }
        resultsBox.addView(tv)
        if (scrollToEnd) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun log(text: String) {
        report.append(text).append('\n')
        runOnUiThread { addLine(text) }
    }

    private fun clear() {
        if (running) {
            toast("أوقف الفحص الأول")
            return
        }
        resultsBox.removeAllViews()
        report.setLength(0)
        status.text = "جاهز."
    }

    private fun copyReport() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("satlive-probe", report.toString()))
        toast("تم نسخ التقرير")
    }

    private fun shareReport() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "تقرير SatLive Probe")
            putExtra(Intent.EXTRA_TEXT, report.toString())
        }
        try {
            startActivity(Intent.createChooser(i, "مشاركة التقرير"))
        } catch (e: Exception) {
            toast("تعذّرت المشاركة")
        }
    }

    private fun save() {
        try {
            File(filesDir, "last_report.txt").writeText(report.toString())
        } catch (e: Exception) { }
    }

    private fun start() {
        if (running) {
            toast("الفحص شغّال")
            return
        }
        running = true
        cancel = false
        resultsBox.removeAllViews()
        report.setLength(0)
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
        log("— تقرير SatLive Probe — $stamp")
        Thread { scan() }.start()
    }

    private fun setStatus(t: String) = runOnUiThread { status.text = t }

    private fun scan() {
        try {
            Engine.run(
                this,
                fUser.text.toString().trim(),
                fPass.text.toString(),
                fLogin.text.toString().trim(),
                { line -> log(line) },
                { st -> setStatus(st) },
                { cancel }
            )
        } catch (e: Exception) {
            log("❌ خطأ في الفحص: " + e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            finishScan()
        }
    }

    private fun finishScan() {
        log("")
        log("— انتهى الفحص")
        save()
        running = false
        runOnUiThread {
            status.text = if (cancel) "تم الإيقاف. التقرير محفوظ على الجهاز." else "انتهى الفحص. التقرير محفوظ على الجهاز."
        }
    }
}
