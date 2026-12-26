package com.mas.satlive

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import kotlin.concurrent.thread

/**
 * ريموت رسيفرات GX6605 (Qmax MST-999 H2 Mini وأشباهه) عبر بروتوكول GMScreen على المنفذ 20000.
 * تخطيط الأزرار مطابق للريموت الأصلي. الأرقام 0-9 مضبوطة افتراضياً،
 * وبقية الأزرار تُعايَر بالضغط المطوّل (جرّب الأكواد حتى يتحرك الرسيفر ثم احفظ).
 */
class GmRemoteActivity : AppCompatActivity() {
    private val gm = GmHub.get()
    private lateinit var tvStatus: TextView
    private lateinit var etIp: EditText
    private val prefs by lazy { getSharedPreferences("gm", Context.MODE_PRIVATE) }
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val ACCENT = Color.parseColor("#FF9800")
    private val KEY = Color.parseColor("#2F2F34")
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private var repeater: Runnable? = null

    // رموز KeyValue المستعملة في تطبيق GMScreen (للتجربة عند المعايرة)
    private val candidates = intArrayOf(
        1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25,
        27, 28, 31, 32, 39, 40, 41, 42, 44, 46, 56, 57, 59, 60, 61, 62, 63, 64, 65, 82
    )

    private fun dp(v: Int) = UiKit.dp(this, v)

    private fun defaultCode(name: String): Int = when (name) {
        "D1" -> 1; "D2" -> 2; "D3" -> 3; "D4" -> 4; "D5" -> 5
        "D6" -> 6; "D7" -> 7; "D8" -> 8; "D9" -> 9; "D0" -> 10
        else -> -1
    }

    private fun codeOf(name: String) = prefs.getInt("k_$name", defaultCode(name))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        gm.onState = { s -> runOnUiThread { tvStatus.text = s } }
        gm.useXml = prefs.getBoolean("xml", true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0B10"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        etIp = EditText(this).apply {
            hint = "آيبي الرسيفر"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT; setSingleLine()
            setText(prefs.getString("ip", "") ?: "")
        }
        top.addView(etIp, LinearLayout.LayoutParams(0, WRAP, 1.6f))
        top.addView(MaterialButton(this).apply { text = "بحث"; textSize = 11f; setOnClickListener { scan() } },
            LinearLayout.LayoutParams(0, WRAP, 0.8f).apply { setMargins(dp(2), 0, dp(2), 0) })
        top.addView(MaterialButton(this).apply { text = "اتصال"; textSize = 11f; setOnClickListener { connect() } },
            LinearLayout.LayoutParams(0, WRAP, 0.9f))
        top.addView(MaterialButton(this).apply { text = "⚙"; textSize = 14f; setOnClickListener { options() } },
            LinearLayout.LayoutParams(0, WRAP, 0.6f).apply { setMargins(dp(2), 0, 0, 0) })
        root.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        tvStatus = TextView(this).apply {
            text = gm.state; textSize = 11f; setTextColor(Color.parseColor("#FFB74D")); gravity = Gravity.CENTER
            maxLines = 2
        }
        root.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2); bottomMargin = dp(4) })

        // جسم الريموت
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = UiKit.grad(this@GmRemoteActivity, Color.parseColor("#3A3B40"), Color.parseColor("#17181B"), Color.parseColor("#55565C"), false, 26)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        fun rowOf(weight: Float, vararg cells: Pair<View, Float>) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((v, w) in cells) r.addView(v, LinearLayout.LayoutParams(0, MATCH, w).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            body.addView(r, LinearLayout.LayoutParams(MATCH, 0, weight))
        }
        fun eq(weight: Float, vararg v: View) = rowOf(weight, *v.map { it to 1f }.toTypedArray())
        val spacer = { View(this) }

        rowOf(1.0f, key("POWER", "⏻", Color.parseColor("#D32020"), size = 18f) to 1.4f, spacer() to 1.6f, key("MUTE", "🔇", size = 15f) to 1f)
        eq(0.9f, key("PLAYPAUSE", "▶❚❚", size = 11f), key("USB", "USB■", size = 11f), key("REC", "●", size = 14f), key("INFO", "INFO", size = 11f))
        eq(0.9f,
            key("PREV", "⏮", Color.parseColor("#C62828"), size = 15f), key("NEXT", "⏭", Color.parseColor("#2E7D32"), size = 15f),
            key("REW", "◀◀", Color.parseColor("#C9A800"), size = 13f), key("FF", "▶▶", Color.parseColor("#1565C0"), size = 13f))
        rowOf(0.85f, circle(key("FAV", "FAV", size = 10f, radius = 200)) to 1f, spacer() to 2f, circle(key("SAT", "SAT", size = 10f, radius = 200)) to 1f)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun grow(weight: Float, a: View, b: View, c: View) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(a, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            r.addView(b, LinearLayout.LayoutParams(0, MATCH, 1.5f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            r.addView(c, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            grid.addView(r, LinearLayout.LayoutParams(MATCH, 0, weight))
        }
        grow(1f, View(this), key("UP", "▲", size = 16f, repeat = true), View(this))
        grow(1.3f, key("LEFT", "◀", size = 16f, repeat = true),
            circle(key("OK", "OK", Color.parseColor("#26262B"), size = 15f, radius = 200)), key("RIGHT", "▶", size = 16f, repeat = true))
        grow(1f, circle(key("MENU", "MENU", size = 8f, radius = 200)), key("DOWN", "▼", size = 16f, repeat = true), circle(key("EXIT", "EXIT", size = 8f, radius = 200)))
        body.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 4.0f))

        val mid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.grad(this@GmRemoteActivity, Color.parseColor("#44454B"), Color.parseColor("#141417"), Color.parseColor("#5E5F66"), false, 60)
            addView(key("SUBTITLE", "SUBTITLE", Color.TRANSPARENT, size = 9f, plain = true), LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(key("TXT", "TXT", Color.TRANSPARENT, size = 11f, plain = true), LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        mid.addView(left, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(6), dp(3), dp(6), dp(3)) })
        val ctr = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ctr.addView(circle(key("RECALL", "RECALL", size = 8f, radius = 200)), LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        ctr.addView(circle(key("AUDIO", "AUDIO", size = 8f, radius = 200)), LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        mid.addView(ctr, LinearLayout.LayoutParams(0, MATCH, 1f))
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = UiKit.grad(this@GmRemoteActivity, Color.parseColor("#44454B"), Color.parseColor("#141417"), Color.parseColor("#5E5F66"), false, 60)
            addView(key("PAGEUP", "+", Color.TRANSPARENT, size = 22f, plain = true, repeat = true), LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(TextView(this@GmRemoteActivity).apply { text = "PAGE"; textSize = 9f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD },
                LinearLayout.LayoutParams(MATCH, WRAP))
            addView(key("PAGEDOWN", "−", Color.TRANSPARENT, size = 22f, plain = true, repeat = true), LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        mid.addView(right, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(6), dp(3), dp(6), dp(3)) })
        body.addView(mid, LinearLayout.LayoutParams(MATCH, 0, 2.6f))

        for (r in listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))) {
            eq(0.8f, *r.map { key("D$it", "$it", size = 15f) }.toTypedArray())
        }
        eq(0.8f, key("EPG", "EPG", size = 10f), key("D0", "0", size = 15f), key("TVRADIO", "TV/RADIO", size = 8f))

        root.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
        if (etIp.text.isNotBlank() && !gm.ready) connect()
    }

    override fun onPause() {
        super.onPause()
        stopRepeat()
    }

    // ───── بناء الأزرار ─────

    private fun key(
        name: String, label: String, base: Int = KEY, size: Float = 12f, radius: Int = 40,
        repeat: Boolean = false, plain: Boolean = false
    ): TextView = TextView(this).apply {
        text = label; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        if (!plain) {
            background = UiKit.keyBg(this@GmRemoteActivity, base, ACCENT, false, radius)
        } else {
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#44FFFFFF")); cornerRadius = dp(40).toFloat()
                })
                addState(intArrayOf(), android.graphics.drawable.GradientDrawable().apply { setColor(Color.TRANSPARENT) })
            }
        }
        isClickable = true
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            press(name)
        }
        press(this)
        setOnLongClickListener {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            if (repeat && codeOf(name) >= 0) startRepeat(name) else calibrate(name, label)
            true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun press(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                    stopRepeat()
                }
            }
            false
        }
    }

    private fun circle(v: View): FrameLayout = FrameLayout(this).apply {
        addView(FitSquare(this@GmRemoteActivity).apply { addView(v, FrameLayout.LayoutParams(MATCH, MATCH)) },
            FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
    }

    // ───── الإرسال والمعايرة ─────

    private fun press(name: String) {
        val code = codeOf(name)
        if (code < 0) {
            tvStatus.text = "هذا الزر غير مربوط بعد: اضغط عليه مطولاً للمعايرة"
            return
        }
        if (!gm.ready) { tvStatus.text = "غير متصل بالرسيفر"; return }
        gm.key(code)
        tvStatus.text = name + " ← " + code
    }

    private fun startRepeat(name: String) {
        stopRepeat()
        val r = object : Runnable {
            override fun run() { press(name); h.postDelayed(this, 200) }
        }
        repeater = r
        h.post(r)
    }

    private fun stopRepeat() {
        repeater?.let { h.removeCallbacks(it) }
        repeater = null
    }

    private fun calibrate(name: String, label: String) {
        var idx = -1
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val info = TextView(this).apply {
            text = "زر $label\nجرّب الأكواد بـ«التالي» حتى يتحرك الرسيفر كما يفعل هذا الزر، ثم احفظ."
            textSize = 13f
        }
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER; hint = "الكود"
            setText(if (codeOf(name) >= 0) codeOf(name).toString() else "")
        }
        fun send() {
            val c = et.text.toString().toIntOrNull() ?: return
            if (gm.ready) gm.key(c) else tvStatus.text = "غير متصل بالرسيفر"
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(MaterialButton(this).apply {
            text = "◀ السابق"
            setOnClickListener { idx = if (idx <= 0) candidates.size - 1 else idx - 1; et.setText(candidates[idx].toString()); send() }
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(MaterialButton(this).apply { text = "إرسال"; setOnClickListener { send() } },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        row.addView(MaterialButton(this).apply {
            text = "التالي ▶"
            setOnClickListener { idx = (idx + 1) % candidates.size; et.setText(candidates[idx].toString()); send() }
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        col.addView(info); col.addView(et); col.addView(row)
        AlertDialog.Builder(this)
            .setTitle("معايرة الزر")
            .setView(col)
            .setPositiveButton("حفظ") { _, _ ->
                val c = et.text.toString().toIntOrNull()
                if (c != null) prefs.edit().putInt("k_$name", c).apply()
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
        AlertDialog.Builder(this)
            .setTitle("خيارات")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> { gm.useXml = !gm.useXml; prefs.edit().putBoolean("xml", gm.useXml).apply(); tvStatus.text = "البروتوكول: " + (if (gm.useXml) "XML" else "JSON") }
                    1 -> {
                        val e = prefs.edit()
                        for (k in prefs.all.keys) if (k.startsWith("k_")) e.remove(k)
                        e.apply()
                        tvStatus.text = "تم المسح"
                    }
                }
            }
            .show()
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
            runOnUiThread {
                when {
                    hosts.isEmpty() -> tvStatus.text = "لم أجد رسيفراً. اكتب آيبيه يدوياً."
                    hosts.size == 1 -> { etIp.setText(hosts[0]); tvStatus.text = "وجدت " + hosts[0] }
                    else -> AlertDialog.Builder(this).setTitle("اختر الرسيفر")
                        .setItems(hosts.toTypedArray()) { _, i -> etIp.setText(hosts[i]) }.show()
                }
            }
        }
    }
}
