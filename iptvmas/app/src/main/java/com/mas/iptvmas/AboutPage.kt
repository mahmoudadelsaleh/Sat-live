package com.mas.iptvmas

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity

/** تبويب «حول»: بيانات التطبيق والمطوّر. */
class AboutPage(private val act: AppCompatActivity) : ScrollView(act) {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    init {
        setBackgroundColor(Ui.BG)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(act, 20), Ui.dp(act, 26), Ui.dp(act, 20), Ui.dp(act, 30))
        }
        addView(box, LayoutParams(MATCH, WRAP))

        val photo = ImageView(act).apply {
            setImageResource(R.drawable.dev_photo)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        box.addView(photo, LinearLayout.LayoutParams(Ui.dp(act, 108), Ui.dp(act, 108)))

        box.addView(
            Ui.tv(act, "IPTVmas", 24f, Ui.TEXT, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(act, 14), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        box.addView(
            Ui.tv(act, "مشغل IPTV مستقل", 13f, Ui.ACCENT2, true).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        val version = try {
            val pi = act.packageManager.getPackageInfo(act.packageName, 0)
            pi.versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
        box.addView(
            Ui.tv(act, "الإصدار " + version + "  ·  " + act.packageName, 11f, Ui.DIM).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(act, 8), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        val card = Ui.card(act)
        card.addView(Ui.tv(act, "التطبيق بيعمل إيه", 14f, Ui.TEXT, true))
        val lines = listOf(
            "▶  بيشغّل قنوات IPTV من سيرفر Xtream أو رابط m3u أو ملف m3u أو رابط مباشر.",
            "📡  بيدوّر على الرسيفر في الشبكة ويجيب قنواته ومحطاته وأسماء الأقمار.",
            "⤒  بيصدّرها ملف m3u مجموعات Sat¹TV و Sat¹Radio لكل قمر بالترتيب.",
            "✎  بتعدّل الآيبي جوه الملف وتصدّره تاني برابط رسيفر تاني.",
            "🔒  تطبيق مستقل تماماً — مش بيتحكم في الرسيفر ولا بيلمس أي تطبيق تاني."
        )
        for (l in lines) {
            card.addView(
                Ui.tv(act, l, 12f, Ui.DIM).apply { setPadding(0, Ui.dp(act, 8), 0, 0) },
                LinearLayout.LayoutParams(MATCH, WRAP)
            )
        }
        box.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 18) })

        val dev = Ui.card(act)
        dev.addView(Ui.tv(act, "المطوّر", 12f, Ui.ACCENT2, true))
        dev.addView(Ui.tv(act, "محمود عادل", 16f, Ui.TEXT, true).apply { setPadding(0, Ui.dp(act, 6), 0, 0) })
        dev.addView(
            Ui.tv(act, "IPTVmas — نسخة 1.0", 11f, Ui.DIM).apply { setPadding(0, Ui.dp(act, 4), 0, 0) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        box.addView(dev, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 12) })

        box.addView(
            Ui.tv(act, "صنع بحب لمحمود عادل ❤", 11f, Ui.DIM).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(act, 22), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        box.visibility = View.VISIBLE
    }
}
