package com.mas.satlive

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import kotlin.concurrent.thread

/** ريموت شبكي لأجهزة Android TV / Google TV (مثل شارب) عبر بروتوكول Android TV Remote v2. */
class TvRemoteActivity : AppCompatActivity() {
    private lateinit var client: AtvClient
    private lateinit var etIp: EditText
    private lateinit var tvStatus: TextView
    private val h = Handler(Looper.getMainLooper())
    private var repeater: Runnable? = null
    private val prefs by lazy { getSharedPreferences("atv", MODE_PRIVATE) }
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val ACCENT = Color.parseColor("#FF9800")

    private fun dp(v: Int) = UiKit.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        client = AtvHub.get(this)
        client.onState = { s -> runOnUiThread { tvStatus.text = s } }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(14), dp(14), dp(24))
        }
        col.addView(TextView(this).apply {
            text = "ريموت Google TV"; textSize = 20f; setTextColor(ACCENT); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        etIp = EditText(this).apply {
            hint = "آيبي التلفاز (مثل 192.168.1.22)"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT; setSingleLine()
            setText(prefs.getString("host", "") ?: "")
        }
        col.addView(etIp, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r1.addView(MaterialButton(this).apply { text = "بحث"; setOnClickListener { scanTvs() } }, cellLp())
        r1.addView(MaterialButton(this).apply { text = "إقران"; setOnClickListener { pair() } }, cellLp())
        r1.addView(MaterialButton(this).apply { text = "اتصال"; setOnClickListener { connect() } }, cellLp())
        col.addView(r1, LinearLayout.LayoutParams(MATCH, WRAP))

        tvStatus = TextView(this).apply {
            text = client.state; setTextColor(Color.parseColor("#FFB74D")); textSize = 13f; gravity = Gravity.CENTER
        }
        col.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6); bottomMargin = dp(8) })

        // أزرار التحكم
        col.addView(row(key("⏻", 26, Color.parseColor("#C62828")), key("INPUT", 178), key("⚙", 176), key("🔍", 84)))
        col.addView(row(blank(), key("▲", 19, rep = true), blank()))
        col.addView(row(key("◀", 21, rep = true), key("OK", 23, Color.parseColor("#F08A00")), key("▶", 22, rep = true)))
        col.addView(row(blank(), key("▼", 20, rep = true), blank()))
        col.addView(row(key("رجوع", 4), key("الرئيسية", 3), key("قائمة", 82)))
        col.addView(row(key("VOL −", 25, rep = true), key("MUTE", 164), key("VOL +", 24, rep = true)))
        col.addView(row(key("CH −", 167), key("CH +", 166), key("TV", 170), key("GUIDE", 172)))
        col.addView(row(key("⏪", 89), key("▶❚❚", 85), key("⏩", 90)))
        col.addView(row(key("⏮", 88), key("■", 86), key("⏭", 87)))
        col.addView(row(link("YouTube", "https://www.youtube.com"), link("Netflix", "https://www.netflix.com")))

        col.addView(MaterialButton(this).apply {
            text = "🎮 ذراع الألعاب"
            setOnClickListener { startActivity(Intent(this@TvRemoteActivity, GamepadActivity::class.java)) }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })

        col.addView(TextView(this).apply {
            text = "عند أول استخدام: اضغط «إقران» فيظهر كود من ٦ خانات على التلفاز، أدخله هنا. بعدها يتصل التطبيق تلقائياً."
            textSize = 12f; setTextColor(Color.GRAY)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0B10"))
            addView(col)
        })

        if (etIp.text.isNotBlank() && !client.ready) connect()
    }

    override fun onPause() {
        super.onPause()
        stopRepeat()
    }

    private fun cellLp() = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }

    private fun row(vararg v: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        for (x in v) addView(x, LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
    }

    private fun blank(): View = View(this)

    private fun styled(label: String, base: Int): TextView = TextView(this).apply {
        text = label; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        background = UiKit.keyBg(this@TvRemoteActivity, base, ACCENT, false, 40)
        elevation = dp(3).toFloat()
        isClickable = true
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

    private fun key(label: String, code: Int, base: Int = Color.parseColor("#34364F"), rep: Boolean = false): TextView =
        styled(label, base).apply {
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                client.key(code)
            }
            press(this)
            if (rep) setOnLongClickListener {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                startRepeat(code)
                true
            }
        }

    private fun link(label: String, url: String): TextView =
        styled(label, Color.parseColor("#2E4A3A")).apply {
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                client.openLink(url)
            }
            press(this)
        }

    private fun startRepeat(code: Int) {
        stopRepeat()
        val r = object : Runnable {
            override fun run() {
                client.key(code)
                h.postDelayed(this, 150)
            }
        }
        repeater = r
        h.post(r)
    }

    private fun stopRepeat() {
        repeater?.let { h.removeCallbacks(it) }
        repeater = null
    }

    private fun host(): String = etIp.text.toString().trim()

    private fun connect() {
        val ip = host()
        if (ip.isEmpty()) { tvStatus.text = "اكتب آيبي التلفاز أو اضغط بحث"; return }
        prefs.edit().putString("host", ip).apply()
        client.connect(ip)
    }

    private fun scanTvs() {
        tvStatus.text = "جارٍ البحث عن أجهزة Google TV…"
        thread {
            val hosts = Discovery.findHosts(6466)
            runOnUiThread {
                if (hosts.isEmpty()) {
                    tvStatus.text = "لم أجد جهازاً. تأكد أن التلفاز على نفس الشبكة، أو اكتب آيبيه."
                } else if (hosts.size == 1) {
                    etIp.setText(hosts[0]); tvStatus.text = "وجدت ${hosts[0]}"
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("اختر التلفاز")
                        .setItems(hosts.toTypedArray()) { _, i -> etIp.setText(hosts[i]) }
                        .show()
                }
            }
        }
    }

    private fun pair() {
        val ip = host()
        if (ip.isEmpty()) { tvStatus.text = "اكتب آيبي التلفاز أو اضغط بحث"; return }
        tvStatus.text = "جارٍ الإقران… سيظهر كود على شاشة التلفاز"
        thread {
            try {
                val sess = client.startPairing(ip)
                runOnUiThread { askCode(ip, sess) }
            } catch (e: Exception) {
                runOnUiThread { tvStatus.text = "فشل الإقران: ${e.javaClass.simpleName} ${e.message ?: ""}" }
            }
        }
    }

    private fun askCode(ip: String, sess: AtvClient.PairSession) {
        val et = EditText(this).apply {
            hint = "الكود الظاهر على التلفاز (6 خانات)"; inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("أدخل كود الإقران")
            .setView(et)
            .setCancelable(false)
            .setPositiveButton("تأكيد") { _, _ ->
                val code = et.text.toString()
                thread {
                    val ok = client.finishPairing(sess, code)
                    runOnUiThread {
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
