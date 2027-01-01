package com.mas.iptvmas

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** تبويب «حول»: بيانات التطبيق والمطوّر وقفل القنوات. */
class AboutPage(private val act: AppCompatActivity, private val prefs: Prefs) : ScrollView(act) {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private lateinit var lockCard: LinearLayout

    init {
        setBackgroundColor(Ui.BG)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(act, 20), Ui.dp(act, 24), Ui.dp(act, 20), Ui.dp(act, 30))
        }
        addView(box, LayoutParams(MATCH, WRAP))

        val photo = ImageView(act).apply {
            setImageResource(R.drawable.dev_photo)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        box.addView(photo, LinearLayout.LayoutParams(Ui.dp(act, 96), Ui.dp(act, 96)))

        box.addView(
            Ui.tv(act, "IPTVmas", 24f, Ui.TEXT, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(act, 12), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        box.addView(
            Ui.tv(act, "مشغل IPTV للموبايل والتلفاز", 13f, Ui.ACCENT2, true).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        val version = try {
            act.packageManager.getPackageInfo(act.packageName, 0).versionName ?: "1.0"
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

        // ── قفل القنوات ──
        lockCard = Ui.card(act)
        box.addView(lockCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 16) })
        renderLock()

        val card = Ui.card(act)
        card.addView(Ui.tv(act, "التطبيق بيعمل إيه", 14f, Ui.TEXT, true))
        val lines = listOf(
            "▶  بيشغّل قنوات IPTV من سيرفر Xtream أو رابط m3u أو ملف m3u أو رابط مباشر، بكل الصيغ اللي libVLC بيفتحها.",
            "📺  بيشتغل على الموبايل وعلى تلفاز أندرويد بالريموت، وكله بأسهم الريموت.",
            "⏱  إعدادات الكاشينج والتأخير جوه المشغل نفسه (زرار ⚙).",
            "📡  بيدوّر على الرسيفر ويجيب قنواته ومحطاته وأسماء الأقمار.",
            "⤒  بيصدّرها ملف m3u مجموعات Sat¹TV و Sat¹Radio لكل قمر بالترتيب.",
            "✎  بتعدّل الآيبي جوه أي ملف m3u وتصدّره تاني.",
            "★  مفضلة لكل قناة، و🔒 قفل برقم سري لكل القنوات أو لقنوات معيّنة."
        )
        for (l in lines) {
            card.addView(
                Ui.tv(act, l, 12f, Ui.DIM).apply { setPadding(0, Ui.dp(act, 8), 0, 0) },
                LinearLayout.LayoutParams(MATCH, WRAP)
            )
        }
        box.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 12) })

        val dev = Ui.card(act)
        dev.addView(Ui.tv(act, "المطوّر", 12f, Ui.ACCENT2, true))
        dev.addView(Ui.tv(act, "محمود عادل", 16f, Ui.TEXT, true).apply { setPadding(0, Ui.dp(act, 6), 0, 0) })
        dev.addView(
            Ui.tv(act, "IPTVmas", 11f, Ui.DIM).apply { setPadding(0, Ui.dp(act, 4), 0, 0) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        box.addView(dev, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 12) })

        box.addView(
            Ui.tv(act, "صنع بحب لمحمود عادل ❤", 11f, Ui.DIM).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(act, 20), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        box.visibility = View.VISIBLE
    }

    private fun renderLock() {
        lockCard.removeAllViews()
        lockCard.addView(Ui.tv(act, "🔒  قفل القنوات", 14f, Ui.TEXT, true))
        val hasPin = prefs.pin.isNotBlank()
        lockCard.addView(
            Ui.tv(
                act,
                if (hasPin) "الرقم السري متسجل على الجهاز. مقفول: " + prefs.lockedCount() + " قناة" +
                    (if (prefs.lockAll) " + كل القنوات" else "")
                else "مفيش رقم سري لسه. عيّن رقم، وبعدها تقدر تقفل كل القنوات أو قنوات معيّنة.",
                11f, Ui.DIM
            ).apply { setPadding(0, Ui.dp(act, 6), 0, 0) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )

        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val pinBtn = Ui.button(act, if (hasPin) "تغيير الرقم السري" else "تعيين رقم سري", !hasPin)
        pinBtn.setOnClickListener { pinDialog() }
        row.addView(pinBtn, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (hasPin) {
            val clear = Ui.button(act, "إلغاء القفل")
            clear.setOnClickListener {
                prefs.pin = ""
                prefs.lockAll = false
                renderLock()
            }
            row.addView(clear, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 8) })
        }
        lockCard.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })

        if (hasPin) {
            val all = Ui.button(act, "قفل كل القنوات: " + if (prefs.lockAll) "مفعّل" else "متوقف")
            all.setOnClickListener {
                prefs.lockAll = !prefs.lockAll
                renderLock()
            }
            lockCard.addView(all, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 8) })
            lockCard.addView(
                Ui.tv(act, "لقفل قناة واحدة: اضغط مطوّل على القناة واختار «قفل القناة».", 11f, Ui.DIM)
                    .apply { setPadding(0, Ui.dp(act, 8), 0, 0) },
                LinearLayout.LayoutParams(MATCH, WRAP)
            )
        }
    }

    private fun pinDialog() {
        val p1 = EditText(act).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "الرقم السري (4 أرقام أو أكثر)"
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.DIM)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        val p2 = EditText(act).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "تأكيد الرقم"
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.DIM)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(act, 20), Ui.dp(act, 10), Ui.dp(act, 20), Ui.dp(act, 4))
        }
        col.addView(p1, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(p2, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 8) })
        val dlg = AlertDialog.Builder(act)
            .setTitle("الرقم السري للقنوات")
            .setView(col)
            .setPositiveButton("حفظ", null)
            .setNegativeButton("إلغاء", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val a = p1.text.toString().trim()
                val b = p2.text.toString().trim()
                when {
                    a.length < 4 -> p1.error = "4 أرقام على الأقل"
                    a != b -> p2.error = "الرقمين مش زي بعض"
                    else -> {
                        prefs.pin = a
                        dlg.dismiss()
                        renderLock()
                    }
                }
            }
        }
        dlg.show()
    }
}
