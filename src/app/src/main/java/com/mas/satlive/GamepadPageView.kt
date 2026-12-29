package com.mas.satlive

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

/**
 * صفحة ذراع الألعاب: أزرار على شكل ذراع تحكّم ترسل أوامر الرسيفر نفسه
 * (اتجاهات، OK، ألوان، قنوات، صوت)، مع مدخل لذراع البلوتوث الكامل.
 */
class GamepadPageView(private val act: AppCompatActivity) : FrameLayout(act) {
    private val api = ReceiverApi.shared(act)
    private val exec = Executors.newSingleThreadExecutor()
    private val store = Store(act.applicationContext)
    private lateinit var tvStatus: TextView

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = Pad.dp(act, v)

    init {
        setBackgroundColor(Pad.DARK)
        build()
    }

    private fun send(name: String) {
        if (::tvStatus.isInitialized) tvStatus.text = "● أرسلت $name"
        exec.execute {
            try {
                val ok = api.key(name)
                post { if (::tvStatus.isInitialized) tvStatus.text = if (ok.code in 200..299) "● متصل" else "● الرسيفر رفض الأمر" }
            } catch (e: Exception) {
                post { if (::tvStatus.isInitialized) tvStatus.text = "● تعذّر الإرسال" }
            }
        }
    }

    private fun btn(label: String, key: String, size: Float = 15f, base: Int = Pad.KEY, round: Boolean = true): TextView =
        Pad.key(act, label, size, base) { send(key) }.apply {
            if (round) background = UiKit.keyBg(act, base, Pad.ACCENT, true, 200)
        }

    private fun build() {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            setPadding(dp(10), dp(8), dp(10), dp(16))
        }
        col.addView(Pad.title(act, "ذراع الألعاب"))
        tvStatus = Pad.status(act)
        col.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP))

        // الأزرار العلوية
        col.addView(
            Pad.row(act, 50,
                btn("L2", "volumn_down", 11f, Color.parseColor("#4A148C")) to 1f,
                btn("L1", "pageup", 11f, Color.parseColor("#4A148C")) to 1f,
                null to 0.6f,
                btn("R1", "pagedown", 11f, Color.parseColor("#4A148C")) to 1f,
                btn("R2", "volumn_up", 11f, Color.parseColor("#4A148C")) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        // D-pad
        col.addView(Pad.row(act, 64, null to 1f, btn("▲", "up", 18f) to 1.2f, null to 1f), LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(
            Pad.row(act, 68,
                btn("◀", "left", 18f) to 1f,
                btn("OK", "enter", 15f, Color.parseColor("#E65100")) to 1.2f,
                btn("▶", "right", 18f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        col.addView(Pad.row(act, 64, null to 1f, btn("▼", "down", 18f) to 1.2f, null to 1f), LinearLayout.LayoutParams(MATCH, WRAP))

        // A B X Y
        col.addView(
            Pad.row(act, 64,
                btn("X", "menu", 20f, Color.parseColor("#0D47A1")) to 1f,
                btn("Y", "info", 20f, Color.parseColor("#F9A825")) to 1f,
                btn("A", "enter", 20f, Color.parseColor("#1B5E20")) to 1f,
                btn("B", "exit", 20f, Color.parseColor("#B71C1C")) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        col.addView(
            Pad.row(act, 54,
                btn("SELECT", "exit", 11f) to 1f,
                btn("MENU", "menu", 11f) to 1f,
                btn("START", "enter", 11f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        col.addView(
            Pad.row(act, 50,
                btn("CH −", "channel_down", 12f) to 1f,
                btn("CH +", "channel_up", 12f) to 1f,
                btn("TV/RADIO", "tv_radio", 10f) to 1f,
                btn("FAV", "fav", 11f) to 1f),
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        col.addView(Pad.text(act, "أزرار الذراع ترسل أوامر الرسيفر نفسه، فتشغّل القوائم والألعاب اللي عليه.", 12f, Color.GRAY)
            .apply { setPadding(0, dp(12), 0, dp(8)) }, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(Pad.key(act, "ذراع بلوتوث كامل (شاشة أفقية)", 13f, Color.parseColor("#263238")) {
            try {
                act.startActivity(Intent(act, GamepadActivity::class.java))
            } catch (e: Exception) {
                if (::tvStatus.isInitialized) tvStatus.text = "تعذّر فتح ذراع البلوتوث"
            }
        }, LinearLayout.LayoutParams(MATCH, dp(52)).apply { setMargins(0, dp(4), 0, 0) })

        addView(ScrollView(act).apply { addView(col) }, LayoutParams(MATCH, MATCH))
    }
}
