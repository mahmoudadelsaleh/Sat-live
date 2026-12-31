package com.mas.satlive

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

data class RemoteTheme(val name: String, val bodyTop: Int, val bodyBottom: Int, val stroke: Int, val key: Int, val accent: Int)

private fun hex(s: String) = Color.parseColor(s)

val REMOTE_THEMES = listOf(
    RemoteTheme("كلاسيك رمادي (الأصلي)", hex("#3A3B40"), hex("#17181B"), hex("#55565C"), hex("#2F2F34"), hex("#FF9800")),
    RemoteTheme("أسود", hex("#242426"), hex("#060607"), hex("#3C3C40"), hex("#1E1E21"), hex("#FF9800")),
    RemoteTheme("أزرق ليلي", hex("#22345F"), hex("#0B1226"), hex("#4466B0"), hex("#1F3158"), hex("#4FC3F7")),
    RemoteTheme("أخضر داكن", hex("#1F4436"), hex("#0A1914"), hex("#3F8268"), hex("#1C3D30"), hex("#66BB6A")),
    RemoteTheme("عنابي", hex("#51212E"), hex("#1A0A10"), hex("#93455A"), hex("#44222C"), hex("#FF7043")),
    RemoteTheme("ذهبي", hex("#54461F"), hex("#1B1608"), hex("#A68B33"), hex("#42371A"), hex("#FFD54F")),
    RemoteTheme("فضي", hex("#B7BAC2"), hex("#80838D"), hex("#DADCE2"), hex("#5E616B"), hex("#FF9800"))
)

/** إطار مربّع يتّخذ أصغر بعد (لأزرار دائرية في خلايا غير مربعة). */
class FitSquare(ctx: Context) : FrameLayout(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        val s = minOf(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        val spec = MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY)
        super.onMeasure(spec, spec)
    }
}

/**
 * صفحة الريموت: ريموت كامل على شكل الأصلي يتكيّف مع ارتفاع الشاشة بلا تمرير،
 * ولوحة جانبية بمعلومات القناة الحالية (اسم، رقم، تردد، قمر، شعار) وتقدير مستوى الصوت.
 */
class RemoteView(private val act: AppCompatActivity, private val host: Host) : FrameLayout(act) {
    interface Host {
        fun requestLogo(name: String)
        fun remoteVisible(): Boolean
        fun onCurrent(cur: CurChannel?)
        /** زر TV/RADIO في الريموت: مش بيتبعت للرسيفر مباشرة، التطبيق بيسأل ويجلب قنوات الراديو. */
        fun onRadioKey()
        /** البث شغال؟ لو أيوه مفيش أي طلب دوري للرسيفر. */
        fun streaming(): Boolean
        /** تبديل القائمة بين القنوات (٠) والمحطات (١). */
        fun onListKind(kind: Int)
        /** اتغيّرت القناة من الريموت: نافذة البث المصغّرة تعيد التشغيل. */
        fun onChannelKey()
        /** الريموت مقفول لحد ما يبقى فيه ترخيص ساري. */
        fun licenceBlocked(): Boolean
        /** إشعار هادي باللي ناقص. */
        fun licenceNotice()
        /** رسالة قصيرة «غير مشترك» على أزرار الريموت المقفولة. */
        fun licenceToast()
    }

    private val store = Store(act.applicationContext)
    private val api: ReceiverApi get() = ReceiverApi.shared(act)
    private val exec = Executors.newSingleThreadExecutor()
    private val h = Handler(Looper.getMainLooper())
    private var repeater: Runnable? = null
    private var theme: RemoteTheme = REMOTE_THEMES[store.remoteTheme.coerceIn(0, REMOTE_THEMES.size - 1)]
    private var lastCur: CurChannel? = null
    private var currentName = ""
    private var muted = false

    private lateinit var tvName: TextView
    private lateinit var tvNum: TextView
    private lateinit var tvStatus: TextView
    private var listHost: FrameLayout? = null
    /** نافذة البث المصغّرة اللي بتاخد سطح الفيديو وقت ما تاب الريموت ظاهر. */
    val preview: FrameLayout by lazy { FrameLayout(act).apply { setBackgroundColor(Color.BLACK) } }
    private var listAdapter: RecyclerView.Adapter<*>? = null
    private var lamp: IrLampView? = null

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val GREEN = hex("#66BB6A")
    private val ORANGE = hex("#FFB74D")
    private val RED = hex("#EF5350")
    private val AMBER = hex("#FFC107")

    /** بعد انتهاء الاشتراك الريموت بيقبل الصوت وتغيير القناة بس، وكل حاجة تانية بتتقفل. */
    private val licenceFreeKeys = setOf("volumn_up", "volumn_down", "channel_up", "channel_down", "tv_radio")

    private val chKeys = setOf(
        "channel_up", "channel_down", "up", "down", "enter", "recall", "tv_radio", "fav", "pageup", "pagedown",
        "source", "sat", "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"
    )

    private val poll = object : Runnable {
        override fun run() {
            if (host.remoteVisible() && !host.streaming()) refreshNow()
            h.postDelayed(this, 6000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Int) = v * resources.displayMetrics.density

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        h.post(poll)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        h.removeCallbacks(poll)
        stopRepeat()
    }

    // ───── ألوان وأشكال ─────

    private fun shade(c: Int, f: Float): Int {
        val r = (((c shr 16) and 255) * f).toInt().coerceIn(0, 255)
        val g = (((c shr 8) and 255) * f).toInt().coerceIn(0, 255)
        val b = ((c and 255) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun grad(top: Int, bottom: Int, stroke: Int, oval: Boolean, radiusDp: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
            if (oval) shape = GradientDrawable.OVAL else cornerRadius = dpf(radiusDp)
            setStroke(dp(1), stroke)
        }

    private fun keyBg(base: Int, radiusDp: Int): StateListDrawable {
        val normal = grad(shade(base, 1.35f), shade(base, 0.7f), shade(base, 1.9f), false, radiusDp)
        val pressed = grad(shade(base, 0.55f), shade(base, 0.85f), theme.accent, false, radiusDp)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }
    }

    private fun flatPress(radiusDp: Int): StateListDrawable = StateListDrawable().apply {
        val p = GradientDrawable().apply { setColor(hex("#44FFFFFF")); cornerRadius = dpf(radiusDp) }
        addState(intArrayOf(android.R.attr.state_pressed), p)
        addState(intArrayOf(), GradientDrawable().apply { setColor(Color.TRANSPARENT) })
    }

    // ───── بناء الواجهة ─────

    private fun build() {
        removeAllViews()
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        // الريموت المرسوم في حاوية، واللمبة في نص حافته العليا بين زر الإغلاق والكتم
        val remoteHost = FrameLayout(act)
        remoteHost.addView(buildRemote(), FrameLayout.LayoutParams(MATCH, MATCH))
        lamp = IrLampView(act).apply { lampColor = AMBER }
        remoteHost.addView(lamp, FrameLayout.LayoutParams(dp(90), dp(26), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        root.addView(remoteHost, LinearLayout.LayoutParams(0, MATCH, 1.75f))
        root.addView(buildSide(), LinearLayout.LayoutParams(0, MATCH, 1f).apply { marginStart = dp(6) })
        addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        mountList()
        applyCurrent(lastCur)
    }

    private fun key(
        label: String, name: String, base: Int = theme.key, textColor: Int = Color.WHITE,
        size: Float = 11f, radius: Int = 40, repeat: Boolean = false
    ): TextView = TextView(act).apply {
        text = label; textSize = size; setTextColor(textColor); gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        background = keyBg(base, radius)
        attach(this, name, repeat)
    }

    private fun circle(v: View): FrameLayout = FrameLayout(act).apply {
        addView(
            FitSquare(act).apply { addView(v, FrameLayout.LayoutParams(MATCH, MATCH)) },
            FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER)
        )
    }

    private fun brand(): TextView = TextView(act).apply {
        val s = SpannableString("SatLiveMas")
        s.setSpan(ForegroundColorSpan(Color.WHITE), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(theme.accent), 3, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(Color.WHITE), 7, 10, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(StyleSpan(Typeface.BOLD_ITALIC), 0, 10, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text = s; textSize = 13f; gravity = Gravity.CENTER
    }

    private fun rocker(label: String, plus: String, minus: String): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = grad(shade(theme.key, 1.5f), shade(theme.key, 0.55f), shade(theme.key, 2f), false, 60)
        addView(rockerHalf("+", plus), LinearLayout.LayoutParams(MATCH, 0, 1f))
        addView(TextView(act).apply {
            text = label; textSize = 9f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD; includeFontPadding = false
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        addView(rockerHalf("−", minus), LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    private fun rockerHalf(t: String, name: String): TextView = TextView(act).apply {
        text = t; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        background = flatPress(40)
        attach(this, name, true)
    }

    private val colourKeys = listOf("red", "green", "yellow", "blue")
    private val colourHex = listOf("#D93232", "#2FAE4B", "#E9C61E", "#2C70DA")
    private var colourIdx = 0

    /** الأربعة أزرار زي الريموت الأصلي: أحمر، أخضر، أصفر، أزرق — كل واحد بوظيفته. */
    private fun colourKey(i: Int): TextView = TextView(act).apply {
        text = ""; gravity = Gravity.CENTER
        background = keyBg(hex(colourHex[i]), 40)
        isClickable = true
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            send(colourKeys[i])
        }
    }

    /** زر الطاقة برمز مرسوم، لأن ⏻ بيطلع مربع فاضي على سامسونج. */
    private fun powerKey(): FrameLayout = FrameLayout(act).apply {
        background = keyBg(hex("#D32020"), 40)
        isClickable = true
        addView(PowerIconView(act, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        attach(this, "power", false)
    }

    private fun buildRemote(): View {
        val t = theme
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = grad(t.bodyTop, t.bodyBottom, t.stroke, false, 26)
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        /** إطار خفيف حوالين أي كتلة عشان المجموعات تبان منفصلة. */
        fun boxed(weight: Float, inner: View) {
            val box = FrameLayout(act).apply {
                background = grad(hex("#1B1C2B"), hex("#12131F"), hex("#33354E"), false, 18)
                setPadding(dp(2), dp(2), dp(2), dp(2))
                addView(inner, FrameLayout.LayoutParams(MATCH, MATCH))
            }
            body.addView(box, LinearLayout.LayoutParams(MATCH, 0, weight).apply { topMargin = dp(3) })
        }

        /** مجموعة أزرار في إطار خفيف: كل كتلة (طاقة/نقل/اتجاهات/أرقام) بتبان لوحدها. */
        fun group(weight: Float, vararg cells: Pair<View, Float>) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for ((v, w) in cells) {
                r.addView(v, LinearLayout.LayoutParams(0, MATCH, w).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            boxed(weight, r)
        }

        fun eqGroup(weight: Float, vararg views: View) =
            group(weight, *views.map { it to 1f }.toTypedArray())

        // ١) الطاقة | عجلة الثيمات | الكتم
        group(
            1.05f,
            powerKey() to 1f,
            circle(ColourWheelView(act, REMOTE_THEMES.map { it.accent }, { i ->
                h.post {
                    store.remoteTheme = i
                    theme = REMOTE_THEMES[i]
                    build()
                }
            }).apply { selected = store.remoteTheme }) to 1.5f,
            key("MUTE", "mute", size = 9f) to 1f
        )

        // ٢) الألوان الأربعة زي الريموت الأصلي
        eqGroup(0.62f, colourKey(0), colourKey(1), colourKey(2), colourKey(3))

        // ٣) النقل — كتلة واحدة
        eqGroup(0.8f,
            key("|◀◀", "previous", size = 10f),
            key("◀◀", "rewind", size = 11f),
            key("▶", "play", size = 11f),
            key("❚❚", "pause", size = 10f),
            key("▶▶", "fast_forward", size = 11f),
            key("▶▶|", "next", size = 10f),
            key("■", "stop", size = 11f))

        // ٤) النصوص والصوت — أصغر وأهدى من أزرار التشغيل
        group(0.55f,
            key("SUBTITLE", "subtitle", size = 6f) to 1f,
            key("TEXT", "text", size = 7f) to 1f,
            key("AUDIO", "audio", size = 7f) to 1f,
            key("RECALL", "recall", size = 6f) to 1f,
            key("SAT", "sat", size = 7f) to 1f)

        // ٥) لوحة الاتجاهات 3×3
        val grid = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        fun grow(weight: Float, a: View, b: View, c: View) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(a, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            r.addView(b, LinearLayout.LayoutParams(0, MATCH, 1.5f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            r.addView(c, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            grid.addView(r, LinearLayout.LayoutParams(MATCH, 0, weight))
        }
        grow(1f, circle(key("EPG", "epg", size = 6f, radius = 200)),
            key("▲", "up", size = 14f, repeat = true), circle(key("i", "info", size = 9f, radius = 200)))
        grow(1f, key("◀", "left", size = 14f, repeat = true),
            circle(key("OK", "enter", shade(t.key, 0.8f), size = 14f, radius = 200)),
            key("▶", "right", size = 14f, repeat = true))
        grow(1f, circle(key("MENU", "menu", size = 6f, radius = 200)),
            key("▼", "down", size = 14f, repeat = true), circle(key("EXIT", "exit", size = 6f, radius = 200)))
        boxed(3.5f, grid)

        // ٦) الصوت | المفضلة والتسجيل | الصفحات
        val mid = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        mid.addView(rocker("VOL", "volumn_up", "volumn_down"),
            LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(4), dp(2), dp(4), dp(2)) })
        val ctr = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        ctr.addView(circle(key("FAV", "fav", size = 8f, radius = 200)), LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        ctr.addView(circle(key("REC", "record", size = 8f, radius = 200)), LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        mid.addView(ctr, LinearLayout.LayoutParams(0, MATCH, 1f))
        mid.addView(rocker("PAGE", "pageup", "pagedown"),
            LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(4), dp(2), dp(4), dp(2)) })
        boxed(2.4f, mid)

        // ٧) الأرقام — لوحة واحدة مترابطة
        val pad = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        fun padRow(vararg views: View) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (v in views) r.addView(v, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            pad.addView(r, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        val d = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
        padRow(key("1", d[1], size = 15f), key("2", d[2], size = 15f), key("3", d[3], size = 15f))
        padRow(key("4", d[4], size = 15f), key("5", d[5], size = 15f), key("6", d[6], size = 15f))
        padRow(key("7", d[7], size = 15f), key("8", d[8], size = 15f), key("9", d[9], size = 15f))
        padRow(key("L/M", "mixer", size = 8f), key("0", d[0], size = 15f), key("TV/RADIO", "tv_radio", size = 6f))
        boxed(3.0f, pad)

        return body
    }

    /** العمود الشمال: صورة مصغّرة للقناة، وأيقونتا القوائم، والقائمة نفسها. */
    private fun buildSide(): View {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            background = grad(hex("#1E1F2D"), hex("#12131C"), hex("#30324A"), false, 22)
            setPadding(dp(6), dp(8), dp(6), dp(6))
        }
        fun txt(size: Float, color: Int, bold: Boolean = false) = TextView(act).apply {
            textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

        // نافذة بث الفيديو للقناة الشغالة على الرسيفر (سطح الفيديو بيتنقل هنا وقت ما التاب ده ظاهر)
        (preview.parent as? ViewGroup)?.removeView(preview)
        col.addView(preview, LinearLayout.LayoutParams(MATCH, dp(104)).apply { topMargin = dp(2) })

        tvName = txt(13f, Color.WHITE, true).apply { maxLines = 2 }
        col.addView(tvName, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        tvNum = txt(11f, hex("#CFD0DA"))
        col.addView(tvNum, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2) })

        // أيقونتان بس: قنوات ومحطات
        val icons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun iconBtn(t: String, a: () -> Unit) = TextView(act).apply {
            text = t; textSize = 16f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = keyBg(hex("#34364F"), 40)
            setOnClickListener { Clicks.tick(act); a() }
        }
        icons.addView(iconBtn("📺") { host.onListKind(0) },
            LinearLayout.LayoutParams(0, dp(34), 1f).apply { setMargins(dp(2), dp(6), dp(2), dp(4)) })
        icons.addView(iconBtn("📻") { host.onListKind(1) },
            LinearLayout.LayoutParams(0, dp(34), 1f).apply { setMargins(dp(2), dp(6), dp(2), dp(4)) })
        col.addView(icons)

        listHost = FrameLayout(act)
        col.addView(listHost, LinearLayout.LayoutParams(MATCH, 0, 1f))

        tvStatus = txt(9f, Color.GRAY).apply { typeface = Typeface.MONOSPACE; text = "● جاهز"; maxLines = 1 }
        col.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(3) })
        return col
    }

    /** القائمة بتتحط هنا من الشاشة الرئيسية (نفس المحوّل اللي فوق الفيديو). */
    fun attachList(a: RecyclerView.Adapter<*>) {
        listAdapter = a
        mountList()
    }

    private fun mountList() {
        val host = listHost ?: return
        val a = listAdapter ?: return
        host.removeAllViews()
        val rv = RecyclerView(act).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(act)
            adapter = a
            setBackgroundColor(Color.TRANSPARENT)
        }
        host.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    // ───── معلومات القناة ─────

    private fun norm(x: String) = x.lowercase().replace(Regex("\\s+"), " ").trim()

    fun refreshNow() {
        exec.execute {
            val cur = api.currentChannel()
            post { lastCur = cur; applyCurrent(cur) }
        }
    }

    /** الشعار اتشال من العمود لما مكانه بقى نافذة بث؛ بنسيب النداء عشان باقي الشاشة ما تتأثرش. */
    fun refreshLogo() { }

    private fun applyCurrent(cur: CurChannel?) {
        host.onCurrent(cur)
        if (cur == null) {
            currentName = ""
            tvName.text = "غير متصل"
            tvNum.text = ""
            setLamp(RED)
            return
        }
        val name = cleanChannelName(cur.name)
        currentName = name
        tvName.text = name
        val chs = store.channels
        val pos = chs.indexOfFirst { (it.id >= 0 && it.id == cur.id) || norm(it.name) == norm(name) }
        tvNum.text = "رقم القناة: " + (if (pos >= 0) "${pos + 1}" else "—")
        setLamp(AMBER)
    }

    private fun setLamp(c: Int) {
        val l = lamp ?: return
        l.lampColor = c
        l.beaming = (c == GREEN)
    }

    // ───── الإرسال ─────

    @SuppressLint("ClickableViewAccessibility")
    private fun attach(v: View, name: String, repeat: Boolean) {
        v.setOnClickListener {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            send(name)
        }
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
        if (repeat) v.setOnLongClickListener {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            startRepeat(name)
            true
        }
    }

    private fun startRepeat(name: String) {
        stopRepeat()
        val r = object : Runnable {
            override fun run() {
                send(name)
                h.postDelayed(this, 200)
            }
        }
        repeater = r
        h.post(r)
    }

    private fun stopRepeat() {
        repeater?.let { h.removeCallbacks(it) }
        repeater = null
    }

    private fun status(t: String, color: Int) {
        tvStatus.setTextColor(color)
        tvStatus.text = t
    }

    private fun send(name: String) {
        val locked = host.licenceBlocked()
        if (locked && name !in licenceFreeKeys) {
            // مشتركش: الرسالة بس، والزر ما بيعملش حاجة
            status("غير مشترك", RED)
            setLamp(RED)
            host.licenceToast()
            return
        }
        // وقت الترخيص المقفول، TV/RADIO بيتبعت للرسيفر زي الريموت الأصلي — من غير جلب محطات
        if (name == "tv_radio" && !locked) { host.onRadioKey(); return }
        status("● $name", ORANGE)
        setLamp(GREEN)
        exec.execute {
            val r = api.key(name)
            post {
                if (r.code in 200..299) {
                    status("✓ $name", GREEN)
                    setLamp(AMBER)
                    onKeyOk(name)
                } else {
                    status("✗ $name (${r.code}) ${r.body.take(40)} | login=${api.lastLogin?.code}", RED)
                    setLamp(RED)
                }
            }
        }
    }

    private fun onKeyOk(name: String) {
        when (name) {
            "mute" -> muted = !muted
            "volumn_up", "volumn_down" -> muted = false
        }
        if (name in chKeys) {
            postDelayed({ refreshNow() }, 1500)
            host.onChannelKey()
        }
    }

    // البناء في الآخر بعد ما كل الخصائص اتظبطت: أي مفتاح بيقرأ من قائمة أو عدّاد
    // كان ممكن يلاقيها null لو البناء اتنفذ قبل تعريفها (ده سبب كراش زر الألوان).
    init {
        setBackgroundColor(hex("#0B0B10"))
        build()
    }
}
