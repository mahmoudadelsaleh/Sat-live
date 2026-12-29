package com.mas.satlive

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.NetworkCapabilities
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
import java.net.Inet4Address
import java.net.NetworkInterface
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
class RemoteView(
    private val act: AppCompatActivity,
    private val host: Host,
    /** تاب الريموت الجديد: ريموت لوحده بعرض النص، ومعلومات القناة مخفية (مكانها بقى قائمة القنوات). */
    private val compact: Boolean = false
) : FrameLayout(act) {
    interface Host {
        fun requestLogo(name: String)
        fun remoteVisible(): Boolean
        fun onCurrent(cur: CurChannel?)
        fun streaming(): Boolean
    }

    private val store = Store(act.applicationContext)
    private val api: ReceiverApi get() = ReceiverApi.shared(act)
    private val exec = Executors.newSingleThreadExecutor()
    /** منفّذ مستقل للأزرار حتى لا ينتظر خلف تحديث معلومات القناة. */
    private val keyExec = Executors.newSingleThreadExecutor()
    @Volatile private var lastKeyAt = 0L
    private val h = Handler(Looper.getMainLooper())
    private var repeater: Runnable? = null
    private var theme: RemoteTheme = REMOTE_THEMES[store.remoteTheme.coerceIn(0, REMOTE_THEMES.size - 1)]
    private var lastCur: CurChannel? = null
    private var currentName = ""
    private var muted = false

    private lateinit var logoImg: ImageView
    private lateinit var logoInitial: TextView
    private lateinit var tvName: TextView
    private lateinit var tvNum: TextView
    private lateinit var tvFreq: TextView
    private lateinit var tvSat: TextView
    private lateinit var tvVol: TextView
    private lateinit var volBar: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var tvInfoPort: TextView
    private lateinit var tvInfoNet: TextView
    private lateinit var tvInfoState: TextView

    // كاش: قراءة الشبكة والبروفايل والشعار بتحصل في الخلفية، مش على الخيط الرئيسي مع كل تحديث
    @Volatile private var cachedIp: String? = null
    private var ipAt = 0L
    @Volatile private var infoPort = -1
    private val logoCache = HashMap<String, Bitmap?>()
    private var logoFor = ""

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val GREEN = hex("#66BB6A")
    private val ORANGE = hex("#FFB74D")
    private val RED = hex("#EF5350")

    private val chKeys = setOf(
        "channel_up", "channel_down", "up", "down", "enter", "recall", "tv_radio", "fav", "pageup", "pagedown",
        "source", "sat", "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"
    )

    private val refreshLater = Runnable { refreshNow() }

    private val poll = object : Runnable {
        override fun run() {
            val quiet = System.currentTimeMillis() - lastKeyAt > 1500
            // أثناء البث مفيش أي طلب من عندنا خالص — الرسيفر بيتفرّغ للبث.
            // ضغطات الريموت مسموحة دايماً لأنها بطلب منه.
            if (host.remoteVisible() && quiet && !host.streaming()) refreshNow()
            h.postDelayed(this, 6000L)
        }
    }

    init {
        setBackgroundColor(hex("#0B0B10"))
        build()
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
        val info = buildInfo()
        if (compact) info.visibility = View.GONE
        root.addView(buildRemote(), LinearLayout.LayoutParams(0, MATCH, if (compact) 1f else 1.12f))
        root.addView(info, LinearLayout.LayoutParams(0, MATCH, if (compact) 0f else 0.98f).apply { marginStart = dp(6) })
        addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        applyCurrent(lastCur)
        setVol(store.volEst)
    }

    private fun key(
        label: String, name: String, base: Int = theme.key, textColor: Int = Color.WHITE,
        size: Float = 9.5f, radius: Int = 24, repeat: Boolean = false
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
        text = t; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        background = flatPress(24)
        attach(this, name, true)
    }

    private fun buildRemote(): View {
        val t = theme
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = grad(t.bodyTop, t.bodyBottom, t.stroke, false, 20)
            setPadding(dp(3), dp(4), dp(3), dp(4))
        }
        fun rowOf(weight: Float, vararg cells: Pair<View, Float>) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for ((v, w) in cells) {
                r.addView(v, LinearLayout.LayoutParams(0, MATCH, w).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
            }
            body.addView(r, LinearLayout.LayoutParams(MATCH, 0, weight))
        }
        fun eq(weight: Float, vararg views: View) = rowOf(weight, *views.map { it to 1f }.toTypedArray())

        // طاقة | الاسم | كتم
        rowOf(
            1.0f,
            key("⏻", "power", hex("#D32020"), size = 16f) to 1f,
            brand() to 1.6f,
            key("MUTE", "mute", size = 9f) to 1f
        )
        // الألوان
        eq(0.8f,
            key("", "red", hex("#D93232")), key("", "green", hex("#2FAE4B")),
            key("", "yellow", hex("#E9C61E")), key("", "blue", hex("#2C70DA")))
        eq(0.8f,
            key("◀◀", "rewind", size = 10f), key("▶▶", "fast_forward", size = 10f),
            key("|◀◀", "previous", size = 9f), key("▶▶|", "next", size = 9f))
        eq(0.8f,
            key("▶", "play", size = 11f), key("❚❚", "pause", size = 9f),
            key("■", "stop", size = 11f), key("SAT", "sat", size = 9f))
        eq(0.8f,
            key("SUBTITLE", "subtitle", size = 6f), key("TEXT", "text", size = 8f),
            key("RECALL", "recall", size = 7f), key("AUDIO", "audio", size = 7f))

        // لوحة الاتجاهات 3×3
        val grid = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        fun grow(weight: Float, a: View, b: View, c: View) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(a, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
            r.addView(b, LinearLayout.LayoutParams(0, MATCH, 1.5f).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
            r.addView(c, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
            grid.addView(r, LinearLayout.LayoutParams(MATCH, 0, weight))
        }
        grow(1f, circle(key("EPG", "epg", size = 7f, radius = 200)),
            key("▲", "up", size = 14f, repeat = true), circle(key("i", "info", size = 13f, radius = 200)))
        grow(1.3f, key("◀", "left", size = 14f, repeat = true),
            circle(key("OK", "enter", shade(t.key, 0.8f), size = 14f, radius = 200)),
            key("▶", "right", size = 14f, repeat = true))
        grow(1f, circle(key("MENU", "menu", size = 6f, radius = 200)),
            key("▼", "down", size = 14f, repeat = true), circle(key("EXIT", "exit", size = 6f, radius = 200)))
        body.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 4.2f))

        // VOL | FAV-REC | PAGE
        val mid = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        mid.addView(rocker("VOL", "volumn_up", "volumn_down"),
            LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(4), dp(2), dp(4), dp(2)) })
        val ctr = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        ctr.addView(circle(key("FAV", "fav", size = 8f, radius = 200)), LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        ctr.addView(circle(key("REC", "record", size = 8f, radius = 200)), LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        mid.addView(ctr, LinearLayout.LayoutParams(0, MATCH, 1f))
        mid.addView(rocker("PAGE", "pageup", "pagedown"),
            LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(4), dp(2), dp(4), dp(2)) })
        body.addView(mid, LinearLayout.LayoutParams(MATCH, 0, 2.7f))

        // الأرقام
        val d = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
        for (r in listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))) {
            eq(0.8f, *r.map { key("$it", d[it], size = 12f) }.toTypedArray())
        }
        eq(0.8f, key("L/M", "mixer", size = 7f), key("0", "zero", size = 12f), key("TV/RADIO", "tv_radio", size = 5.5f))

        return body
    }

    private fun buildInfo(): View {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            background = grad(hex("#1E1F2D"), hex("#12131C"), hex("#30324A"), false, 22)
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        fun txt(size: Float, color: Int, bold: Boolean = false) = TextView(act).apply {
            textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun lp(top: Int = 6) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

        val logoBox = FrameLayout(act).apply {
            background = grad(hex("#2A2C42"), hex("#1A1B2A"), hex("#4A4D70"), true, 0)
        }
        logoImg = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(10), dp(10), dp(10), dp(10)) }
        logoInitial = TextView(act).apply { textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        logoBox.addView(logoImg, FrameLayout.LayoutParams(MATCH, MATCH))
        logoBox.addView(logoInitial, FrameLayout.LayoutParams(MATCH, MATCH))
        logoBox.setOnLongClickListener {
            if (currentName.isNotEmpty()) host.requestLogo(currentName)
            true
        }
        col.addView(logoBox, LinearLayout.LayoutParams(dp(58), dp(58)))
        col.addView(txt(7.5f, Color.GRAY).apply { text = "اضغط مطولاً على الشعار لتغييره" }, lp(2))

        tvName = txt(13f, Color.WHITE, true).apply { maxLines = 2 }
        col.addView(tvName, lp(6))
        tvNum = txt(11f, hex("#CFD0DA")); col.addView(tvNum, lp(4))
        tvFreq = txt(11f, hex("#CFD0DA")); col.addView(tvFreq, lp(3))
        tvSat = txt(11f, hex("#CFD0DA")); col.addView(tvSat, lp(3))

        // بطاقة معلومات سريعة: المنفذ، حالة الشبكة، وحالة التشغيل/التسجيل
        tvInfoPort = txt(10f, hex("#90CAF9")); col.addView(tvInfoPort, lp(10))
        tvInfoNet = txt(10f, hex("#B0BEC5")); col.addView(tvInfoNet, lp(3))
        tvInfoState = txt(11f, ORANGE, true); col.addView(tvInfoState, lp(3))

        tvVol = txt(11f, hex("#CFD0DA")); col.addView(tvVol, lp(12))
        volBar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 32
            progressTintList = ColorStateList.valueOf(theme.accent)
        }
        col.addView(volBar, LinearLayout.LayoutParams(MATCH, dp(10)).apply { topMargin = dp(4) })

        val ex = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun mk(label: String, name: String, rep: Boolean) = key(label, name, size = 10f, radius = 40, repeat = rep)
        ex.addView(mk("CH −", "channel_down", true), LinearLayout.LayoutParams(0, dp(36), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        ex.addView(mk("CH +", "channel_up", true), LinearLayout.LayoutParams(0, dp(36), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        col.addView(ex, lp(14))
        val ex2 = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        ex2.addView(mk("SOURCE", "source", false), LinearLayout.LayoutParams(0, dp(36), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        ex2.addView(mk("VFMT", "vfmt", false), LinearLayout.LayoutParams(0, dp(36), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        col.addView(ex2, lp(6))

        col.addView(TextView(act).apply {
            text = "🎨 لون الريموت"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = keyBg(hex("#34364F"), 40)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { chooseTheme() }
        }, lp(14))

        tvStatus = txt(10f, Color.GRAY).apply { typeface = Typeface.MONOSPACE; text = "● جاهز" }
        col.addView(tvStatus, lp(10))

        return ScrollView(act).apply {
            isFillViewport = true
            addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun chooseTheme() {
        val names = REMOTE_THEMES.map { it.name }.toTypedArray()
        AlertDialog.Builder(act)
            .setTitle("لون الريموت")
            .setSingleChoiceItems(names, store.remoteTheme.coerceIn(0, names.size - 1)) { d, which ->
                store.remoteTheme = which
                theme = REMOTE_THEMES[which]
                d.dismiss()
                build()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    // ───── معلومات القناة ─────

    private fun norm(x: String) = x.lowercase().replace(Regex("\\s+"), " ").trim()

    fun refreshNow() {
        exec.execute {
            // قراءة الشبكة (NetworkInterface) والبروفايل كانت على الخيط الرئيسي مع كل تحديث
            if (System.currentTimeMillis() - ipAt > 30000) {
                cachedIp = localIp()
                ipAt = System.currentTimeMillis()
            }
            val p = try { Profiles.active(act)?.port ?: -1 } catch (e: Exception) { -1 }
            infoPort = if (p > 0) p else store.webPort
            val cur = api.currentChannel()
            post { lastCur = cur; applyCurrent(cur) }
        }
    }

    fun refreshLogo() { setLogo(currentName) }

    /** يستخدمها التطبيق لما يقرأ القناة الحالية بنفسه، عشان ما نكررش نفس الطلب. */
    fun applyCurrentExternal(cur: CurChannel?) {
        lastCur = cur
        applyCurrent(cur)
    }

    /**
     * الشعار: كان بيتقرأ من الملفات ويتفك ترميزه على الخيط الرئيسي مع كل تحديث للقناة.
     * بقى كاش في الذاكرة، وأول قراءة بتحصل في الخلفية والحرف الأول بيظهر فورًا.
     */
    private fun setLogo(name: String) {
        logoFor = name
        if (logoCache.containsKey(name)) {
            applyLogo(name, logoCache[name])
            return
        }
        applyLogo(name, null)
        if (name.isEmpty()) {
            logoCache[name] = null
            return
        }
        exec.execute {
            val b = LogoStore.load(act, name)
            if (logoCache.size > 24) logoCache.clear()
            logoCache[name] = b
            post { if (logoFor == name) applyLogo(name, b) }
        }
    }

    private fun applyLogo(name: String, bmp: Bitmap?) {
        if (bmp != null) {
            logoImg.setImageBitmap(bmp)
            logoInitial.visibility = View.GONE
        } else {
            logoImg.setImageDrawable(null)
            logoInitial.visibility = View.VISIBLE
            logoInitial.text = name.trim().firstOrNull { it.isLetterOrDigit() }?.toString() ?: "•"
        }
    }

    private fun applyCurrent(cur: CurChannel?) {
        host.onCurrent(cur)
        refreshInfo()
        if (cur == null) {
            currentName = ""
            tvName.text = "غير متصل"
            tvNum.text = ""; tvFreq.text = ""; tvSat.text = ""
            setLogo("")
            return
        }
        val name = cur.name.trim().replace(Regex("\\s+"), " ")
        currentName = name
        tvName.text = name
        setLogo(name)
        // شعار القناة من الرسيفر نفسه: محاولة واحدة لكل قناة، ولو مفيش نفضل على أول حرف.
        if (LogoStore.load(act, name) == null) {
            exec.execute {
                val got = try { LogoFetch.ensure(act, api, cur.id, name) } catch (e: Exception) { false }
                if (got) post { if (currentName == name) { logoCache.remove(name); refreshLogo() } }
            }
        }
        val chs = store.channels
        val pos = chs.indexOfFirst { (it.id >= 0 && it.id == cur.id) || norm(it.name) == norm(name) }
        tvNum.text = "رقم القناة: " + (if (pos >= 0) "${pos + 1}" else "—")
        val info = if (cur.tp >= 0) store.tpInfo(cur.tp) else null
        val satName = if (cur.tp >= 0) store.satName(cur.tp shr 16) else null
        if (info != null) {
            tvFreq.text = "التردد: ${info.freq} ${info.pol} ${info.sr}"
            tvSat.text = "القمر: " + (if (satName != null) "$satName • " else "") + satLabel(info.orbit10, info.west)
        } else {
            tvSat.text = if (cur.tp >= 0) "القمر: ${satName ?: "#" + (cur.tp shr 16)} • TP ${cur.tp and 0xFFFF}" else ""
            if (cur.tp < 0) {
                tvFreq.text = ""
            } else if (host.streaming()) {
                // قراءة التردد تفتح اتصال بث ثانٍ على الرسيفر؛ نتجنبها أثناء المشاهدة كي لا تتقطع الصورة
                tvFreq.text = "التردد: يُقرأ عند إيقاف المشاهدة"
            } else {
                tvFreq.text = "التردد: جارٍ القراءة…"
                TpSniffer.fetch(store, cur.tp) { res ->
                    post {
                        if (res != null) applyCurrent(lastCur) else tvFreq.text = "التردد: غير متاح من الرسيفر"
                    }
                }
            }
        }
    }

    /** المنفذ النشط وحالة الشبكة وحالة التشغيل/التسجيل في الريموت. */
    private fun refreshInfo() {
        try {
            tvInfoPort.text = "المنفذ: ${if (infoPort > 0) infoPort else store.webPort} • بث ${store.streamPort}"
            tvInfoNet.text = netText()
            tvInfoState.text = stateText()
        } catch (e: Exception) { }
    }

    private fun netText(): String = try {
        val cm = act.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val wifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val ip = cachedIp
        (if (wifi) "📶 واي فاي" else "📡 شبكة أخرى") + (if (ip != null) " • $ip" else "")
    } catch (e: Exception) {
        "الشبكة: غير معروفة"
    }

    private fun localIp(): String? = try {
        val en = NetworkInterface.getNetworkInterfaces()
        var found: String? = null
        while (en != null && en.hasMoreElements()) {
            val ni = en.nextElement()
            val n = ni.name.lowercase()
            if (!ni.isUp || ni.isLoopback || n.startsWith("rmnet") || n.startsWith("tun") || n.startsWith("dummy")) continue
            for (ia in ni.interfaceAddresses) {
                val a = ia.address
                if (a is Inet4Address && a.isSiteLocalAddress) {
                    found = a.hostAddress
                    break
                }
            }
            if (found != null) break
        }
        found
    } catch (e: Exception) {
        null
    }

    private fun stateText(): String {
        val p = if (host.streaming()) "▶ يعمل" else "⏹ متوقف"
        return if (ScreenCaptureService.recording) "$p • ⏺ يسجّل" else p
    }

    // ───── الصوت (تقديري) ─────

    private fun setVol(v: Int) {
        val x = v.coerceIn(0, 32)
        store.volEst = x
        volBar.progress = if (muted) 0 else x
        tvVol.text = if (muted) "الصوت: 🔇 مكتوم" else "الصوت: $x / 32 (تقديري)"
    }

    // ───── الإرسال ─────

    @SuppressLint("ClickableViewAccessibility")
    private fun attach(v: View, name: String, repeat: Boolean) {
        v.setOnClickListener {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            Clicks.tick(act)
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
        lastKeyAt = System.currentTimeMillis()
        status("⟳ $name", ORANGE)
        val t0 = System.currentTimeMillis()
        keyExec.execute {
            // البروفايل النشط يحدد كيف يُرسل الأمر: Availink أو Enigma2 أو GX6605 أو مخصص
            val res = RemoteSend.send(act, store, name)
            val ms = System.currentTimeMillis() - t0
            post {
                if (res.ok) {
                    status("✓ $name (${ms}ms)", GREEN)
                    onKeyOk(name)
                } else {
                    status("✗ $name ${res.detail.take(60)}", RED)
                }
            }
        }
    }

    private fun onKeyOk(name: String) {
        when (name) {
            "volumn_up" -> { muted = false; setVol(store.volEst + 1) }
            "volumn_down" -> { muted = false; setVol(store.volEst - 1) }
            "mute" -> { muted = !muted; setVol(store.volEst) }
            // زر TV/RADIO يقلب وضع الرسيفر، فنحدّث ما نعرفه عنه حتى لا نضغطه مرتين بلا داعٍ
            "tv_radio" -> store.rxMode = if (store.rxMode == 1) 0 else 1
        }
        // تحديث واحد بعد آخر ضغطة، مش طلب لكل ضغطة (الرسيفر بخيط واحد)
        if (name in chKeys) {
            h.removeCallbacks(refreshLater)
            h.postDelayed(refreshLater, 1500)
        }
    }
}
