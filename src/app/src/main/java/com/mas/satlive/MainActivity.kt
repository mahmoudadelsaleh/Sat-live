package com.mas.satlive

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.net.http.SslError
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

// ───────────────────────── البيانات والإعدادات ─────────────────────────

fun brandSpannable(): CharSequence {
    val s = android.text.SpannableString("SatLiveMas")
    s.setSpan(android.text.style.ForegroundColorSpan(Color.WHITE), 0, 3, 0)
    s.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#FF9800")), 3, 7, 0)
    s.setSpan(android.text.style.ForegroundColorSpan(Color.WHITE), 7, 10, 0)
    s.setSpan(android.text.style.StyleSpan(Typeface.BOLD_ITALIC), 0, 10, 0)
    return s
}

data class Channel(val idx: Int, val name: String, val id: Int = -1, val handle: Int = -1, val tp: Int = -1)
data class Rate(val kbps: Int, val gapMs: Int)

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("satlive", Context.MODE_PRIVATE)
    private fun s(k: String, d: String): String = p.getString(k, d) ?: d
    private fun ps(k: String, v: String) { p.edit().putString(k, v).apply() }
    private fun i(k: String, d: Int): Int = p.getInt(k, d)
    private fun pi(k: String, v: Int) { p.edit().putInt(k, v).apply() }

    var host: String
        get() = s("host", "192.168.1.88")
        set(v) { ps("host", v.trim()) }
    var streamPort: Int
        get() = i("sport", 9891)
        set(v) { pi("sport", v) }
    var webPort: Int
        get() = i("wport", 9890)
        set(v) { pi("wport", v) }
    var webPath: String
        get() = s("wpath", "/Index.htm")
        set(v) { ps("wpath", if (v.startsWith("/")) v.trim() else "/" + v.trim()) }
    var user: String
        get() = s("user", "root")
        set(v) { ps("user", v) }
    var pass: String
        get() = s("pass", "root")
        set(v) { ps("pass", v) }
    var bufferMs: Int
        get() = i("buf", 3000)
        set(v) { pi("buf", v) }
    var thresholdKbps: Int
        get() = i("thr", 3500)
        set(v) { pi("thr", v) }
    var hideHeavy: Boolean
        get() = p.getBoolean("hide", false)
        set(v) { p.edit().putBoolean("hide", v).apply() }
    var webHttps: Boolean
        get() = p.getBoolean("whttps", false)
        set(v) { p.edit().putBoolean("whttps", v).apply() }
    var okAfterDigits: Boolean
        get() = p.getBoolean("okdig", false)
        set(v) { p.edit().putBoolean("okdig", v).apply() }
    var syncReceiver: Boolean
        get() = p.getBoolean("syncrx", true)
        set(v) { p.edit().putBoolean("syncrx", v).apply() }
    var useIds: Boolean
        get() = p.getBoolean("useids", false)
        set(v) { p.edit().putBoolean("useids", v).apply() }
    var remoteTheme: Int
        get() = i("rtheme", 0)
        set(v) { pi("rtheme", v) }
    var volEst: Int
        get() = i("volest", 16)
        set(v) { pi("volest", v) }
    var orientMode: Int
        get() = i("orient", 0)
        set(v) { pi("orient", v) }
    var imported: Boolean
        get() = p.getBoolean("imported", false)
        set(v) { p.edit().putBoolean("imported", v).apply() }

    var autoRadio: Boolean
        get() = p.getBoolean("autoradio", true)
        set(v) { p.edit().putBoolean("autoradio", v).apply() }

    fun macroList(): MutableList<Pair<String, List<String>>> {
        val out = mutableListOf<Pair<String, List<String>>>()
        for (ln in s("macros", "").lines()) {
            if (ln.isBlank()) continue
            val a = ln.split("|", limit = 2)
            if (a.size < 2) continue
            val keys = a[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (keys.isNotEmpty()) out.add(Pair(a[0], keys))
        }
        return out
    }

    fun saveMacros(list: List<Pair<String, List<String>>>) {
        ps("macros", list.joinToString("\n") { "${it.first.replace('|', '/').replace('\n', ' ')}|${it.second.joinToString(",")}" })
    }

    fun tpInfo(tp: Int): TpInfo? {
        for (ln in s("tpinfo", "").lines()) {
            val a = ln.split("|")
            if (a.size == 6 && a[0].toIntOrNull() == tp) {
                val f = a[1].toIntOrNull(); val sr = a[3].toIntOrNull(); val o = a[4].toIntOrNull()
                if (f != null && sr != null && o != null) return TpInfo(f, a[2], sr, o, a[5] == "1")
            }
        }
        return null
    }

    fun saveTpInfo(tp: Int, t: TpInfo) {
        val keep = s("tpinfo", "").lines().filter { it.isNotBlank() && it.split("|").getOrNull(0)?.toIntOrNull() != tp }
        ps("tpinfo", (keep + "$tp|${t.freq}|${t.pol}|${t.sr}|${t.orbit10}|${if (t.west) 1 else 0}").joinToString("\n"))
    }

    var bufBoost: Int
        get() = i("bufboost", 0).coerceIn(0, 10)
        set(v) { pi("bufboost", v.coerceIn(0, 10)) }
    var swDecode: Boolean
        get() = p.getBoolean("swdec", false)
        set(v) { p.edit().putBoolean("swdec", v).apply() }
    var clockFix: Boolean
        get() = p.getBoolean("clockfix", false)
        set(v) { p.edit().putBoolean("clockfix", v).apply() }
    var scaleMode: Int
        get() = i("scalemode", 0)
        set(v) { pi("scalemode", v) }
    var satsLoaded: Boolean
        get() = p.getBoolean("satsloaded", false)
        set(v) { p.edit().putBoolean("satsloaded", v).apply() }

    fun satName(hi: Int): String? {
        for (ln in s("satnames", "").lines()) {
            val a = ln.split("|", limit = 2)
            if (a.size == 2 && a[0].toIntOrNull() == hi && a[1].isNotBlank()) return a[1]
        }
        return null
    }

    fun saveSatNames(m: Map<Int, String>) {
        ps("satnames", m.entries.joinToString("\n") { "${it.key}|${it.value.replace('\n', ' ')}" })
        p.edit().putBoolean("satsloaded", true).apply()
    }

    fun favs(): MutableMap<String, Int> {
        val m = mutableMapOf<String, Int>()
        for (ln in s("favs", "").lines()) {
            val a = ln.split("|")
            if (a.size == 2) { val v = a[1].toIntOrNull(); if (v != null && v != 0) m[a[0]] = v }
        }
        return m
    }

    fun saveFavs(m: Map<String, Int>) {
        ps("favs", m.entries.filter { it.value != 0 }.joinToString("\n") { "${it.key}|${it.value}" })
    }

    var lastIdx: Int
        get() = i("last", 0)
        set(v) { pi("last", v) }

    var channels: List<Channel>
        get() {
            val l = s("channels", "").lines().mapNotNull { ln ->
                val a = ln.split("|")
                if (a.size < 2) null else a[0].toIntOrNull()?.let { idx ->
                    Channel(
                        idx, a[1],
                        a.getOrNull(2)?.toIntOrNull() ?: -1,
                        a.getOrNull(3)?.toIntOrNull() ?: -1,
                        a.getOrNull(4)?.toIntOrNull() ?: -1
                    )
                }
            }
            return if (l.isEmpty() && !p.contains("channels")) (1..7).map { Channel(it, "CHANNEL$it") } else l
        }
        set(v) {
            ps("channels", v.joinToString("\n") {
                "${it.idx}|${it.name.replace('\n', ' ').replace('|', '/')}|${it.id}|${it.handle}|${it.tp}"
            })
        }

    fun rates(): MutableMap<Int, Rate> {
        val m = mutableMapOf<Int, Rate>()
        for (ln in s("rates", "").lines()) {
            val a = ln.split("|")
            if (a.size == 3) {
                val id = a[0].toIntOrNull(); val k = a[1].toIntOrNull(); val g = a[2].toIntOrNull()
                if (id != null && k != null && g != null) m[id] = Rate(k, g)
            }
        }
        return m
    }

    fun saveRates(m: Map<Int, Rate>) {
        ps("rates", m.entries.joinToString("\n") { "${it.key}|${it.value.kbps}|${it.value.gapMs}" })
    }

    fun url(idx: Int): String =
        if (idx == 0) "http://$host:$streamPort/live/" else "http://$host:$streamPort/live/$idx"

    fun isHeavy(idx: Int, m: Map<Int, Rate>): Boolean {
        val r = m[idx] ?: return false
        return r.kbps > thresholdKbps || r.gapMs > 1500
    }

    fun bufferFor(idx: Int, m: Map<Int, Rate>): Int =
        (if (isHeavy(idx, m)) maxOf(bufferMs, minOf(bufferMs * 2, 20000)) else bufferMs) + bufBoost * 1000
}

fun parseM3u(text: String): List<Channel> {
    val out = mutableListOf<Channel>()
    var name: String? = null
    val re = Regex("/live/(\\d+)")
    for (raw in text.lineSequence()) {
        val l = raw.trim()
        if (l.startsWith("#EXTINF")) {
            name = l.substringAfter(",", "").trim()
        } else if (l.isNotEmpty() && !l.startsWith("#")) {
            val idx = re.find(l)?.groupValues?.get(1)?.toIntOrNull()
            if (idx != null) {
                out.add(Channel(idx, if (name.isNullOrBlank()) "CHANNEL$idx" else name!!))
            }
            name = null
        }
    }
    return out
}

// ───────────────────────── صفحة الرسيفر (9890) ─────────────────────────

class WebActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val s = Store(this)
        val wv = WebView(this)
        setContentView(wv)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.webViewClient = object : WebViewClient() {
            override fun onReceivedHttpAuthRequest(
                view: WebView, handler: HttpAuthHandler, host: String, realm: String
            ) {
                handler.proceed(s.user, s.pass)
            }

            // شهادة الرسيفر موقّعة ذاتياً: نقبلها لآيبي الرسيفر فقط
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                if (Uri.parse(error.url).host == s.host) handler.proceed() else handler.cancel()
            }
        }
        val scheme = if (s.webHttps) "https" else "http"
        wv.loadUrl("$scheme://${s.host}:${s.webPort}${s.webPath}")
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (wv.canGoBack()) wv.goBack() else finish()
            }
        })
    }
}

// ───────────────────────── الشاشة الرئيسية ─────────────────────────

class MainActivity : AppCompatActivity() {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val allReceiverName = "القناة الحالية في الرسيفر"

    private lateinit var store: Store
    private lateinit var libVLC: LibVLC
    private lateinit var player: MediaPlayer
    private lateinit var vlcLayout: VLCVideoLayout
    private lateinit var videoBox: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var spinner: ProgressBar
    private lateinit var nowPlaying: TextView
    private lateinit var btnMute: TextView
    private lateinit var btnBuf: TextView
    private lateinit var btnPlay: TextView
    private lateinit var btnPlayPanel: TextView
    private var userPaused = false
    private val catNames = arrayOf("أخبار", "رياضة", "دراما", "أفلام", "وثائقي")
    private val catIcons = arrayOf("📰", "⚽", "🎭", "🎬", "🌍")
    private var catFilter = -1          // -1 الكل، 0..4 تصنيف، 9 كل المفضلات
    private var favs: MutableMap<String, Int> = mutableMapOf()
    private lateinit var chipsBar: android.widget.HorizontalScrollView
    private val chips = ArrayList<TextView>()
    private lateinit var btnPrevOv: TextView
    private lateinit var btnNextOv: TextView
    private lateinit var adapter: ChannelAdapter
    private lateinit var btnTp: TextView
    private lateinit var btnMode: TextView
    private lateinit var header: LinearLayout
    private lateinit var hdrSub: TextView
    private lateinit var tabs: android.widget.HorizontalScrollView
    private lateinit var tabViews: List<TextView>
    private lateinit var pager: StripPager
    private lateinit var remotePage: RemoteView
    private lateinit var tvPage: TvPageView
    private lateinit var gxPage: GxPageView
    private lateinit var padPage: GamepadPageView
    private lateinit var macroPage: MacroPageView
    private val pollHandler = Handler(Looper.getMainLooper())
    private var syncRunnable: Runnable? = null
    private var startupSynced = false
    private lateinit var btnOrient: TextView
    private var currentPage = 0
    private var licState: License.State? = null
    private var overlay: FrameLayout? = null
    private var videoHome: ViewGroup? = null
    private var videoIndex = 0
    private var tvName = ""
    private var playName = ""
    private var viewerOpened = false
    private var startupDone = false
    private var logoTarget = ""
    private var tvTp = -1
    private var sameTpOnly = false
    @Volatile private var switchToken = 0
    @Volatile private var switching = false
    @Volatile private var lastSwitchAt = 0L
    private val rxExec = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val handler = Handler(Looper.getMainLooper())
    private var current: Channel? = null
    private var stopped = true
    private var started = false
    private var muted = false
    private var fullscreen = false
    private var scanning = false
    private var cancelScan = false
    private var filter = ""
    private var rates: MutableMap<Int, Rate> = mutableMapOf()
    private var settingsDialog: AlertDialog? = null

    private val pickLogo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && logoTarget.isNotEmpty()) {
            if (LogoStore.save(this, logoTarget, uri)) { remotePage.refreshLogo(); toast("تم حفظ الشعار") }
            else toast("تعذّر قراءة الصورة")
        }
    }

    private val pickM3u = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val t = try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            } catch (e: Exception) { null }
            if (t != null) importM3u(t)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 28) {
            val at = window.attributes
            at.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = at
        }
        store = Store(this)
        rates = store.rates()
        favs = store.favs()
        libVLC = LibVLC(this, ArrayList<String>())
        player = MediaPlayer(libVLC)
        player.setEventListener { e ->
            val t = e.type
            val buffering = e.buffering
            runOnUiThread { onPlayerEvent(t, buffering) }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            keepScreenOn = true
        }

        // الفيديو
        videoBox = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        vlcLayout = VLCVideoLayout(this)
        videoBox.addView(vlcLayout, FrameLayout.LayoutParams(MATCH, MATCH))
        spinner = ProgressBar(this).apply { visibility = View.GONE }
        videoBox.addView(spinner, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        nowPlaying = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#99000000"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        videoBox.addView(nowPlaying, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START))
        val btnFull = TextView(this).apply {
            text = "⛶"; textSize = 26f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { toggleFullscreen() }
        }
        videoBox.addView(btnFull, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END))
        val btnAspect = TextView(this).apply {
            text = "◫"; textSize = 24f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { cycleScale() }
        }
        videoBox.addView(btnAspect, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START))
        btnPlay = TextView(this).apply {
            text = "⏹"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = UiKit.grad(this@MainActivity, Color.parseColor("#B3303050"), Color.parseColor("#B3101020"),
                Color.parseColor("#66FFFFFF"), false, 30)
            setPadding(dp(22), dp(6), dp(22), dp(6))
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); togglePlay(); revealPlay() }
        }
        videoBox.addView(btnPlay, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(8)
        })
        btnPlay.alpha = 0.45f
        videoBox.setOnClickListener { revealPlay() }
        btnPrevOv = TextView(this).apply {
            text = "‹"; textSize = 48f; setTextColor(Color.WHITE); visibility = View.GONE
            setPadding(dp(16), 0, dp(16), 0); setOnClickListener { step(-1) }
        }
        btnNextOv = TextView(this).apply {
            text = "›"; textSize = 48f; setTextColor(Color.WHITE); visibility = View.GONE
            setPadding(dp(16), 0, dp(16), 0); setOnClickListener { step(1) }
        }
        videoBox.addView(btnPrevOv, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START))
        videoBox.addView(btnNextOv, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.END))
        header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(6), dp(6))
        }
        val brandBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandBox.addView(TextView(this).apply { text = brandSpannable(); textSize = 18f })
        hdrSub = TextView(this).apply { textSize = 11f; setTextColor(Color.parseColor("#9E9E9E")); text = store.host }
        brandBox.addView(hdrSub)
        header.addView(brandBox, LinearLayout.LayoutParams(0, WRAP, 1f))
        fun hbtn(t: String, size: Float, color: Int, a: () -> Unit) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener { a() }
        }
        header.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_whatsapp)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { openWhatsapp() }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        header.addView(hbtn("⚙", 24f, Color.WHITE) { showSettings() })
        header.addView(hbtn("☰", 26f, Color.WHITE) { showMenu() })
        header.addView(hbtn("⏻", 22f, Color.parseColor("#EF5350")) { confirmExit() })
        root.addView(videoBox, LinearLayout.LayoutParams(MATCH, dp(230)))

        // لوحة التحكم
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(2))
        }
        fun btn(t: String, a: () -> Unit): TextView = TextView(this).apply {
            text = t; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            minHeight = dp(44)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = UiKit.keyBg(this@MainActivity, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 40)
            elevation = dp(4).toFloat()
            isClickable = true
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                a()
            }
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN ->
                        v.animate().scaleX(0.94f).scaleY(0.94f).translationZ(-dp(3).toFloat()).setDuration(70).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).translationZ(0f).setDuration(90).start()
                }
                false
            }
        }
        fun lp() = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(btn("السابقة") { step(-1) }, lp())
        row1.addView(btn("التالية") { step(1) }, lp())
        btnMute = btn("كتم") { toggleMute() }
        row1.addView(btnMute, lp())
        btnPlayPanel = btn("") { togglePlay() }
        row1.addView(btnPlayPanel, lp())
        panel.addView(row1)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val search = EditText(this).apply {
            hint = "بحث عن قناة"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            setSingleLine(); textSize = 14f
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filter = s?.toString() ?: ""; refreshList() }
            })
        }
        row2.addView(search, LinearLayout.LayoutParams(0, WRAP, 1f))
        panel.addView(row2)

        val rowB = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnTp = btn("نفس التردد") { toggleSameTp() }
        btnMode = btn("") { toggleMode() }
        rowB.addView(btnTp, lp())
        rowB.addView(btnMode, lp())
        btnOrient = btn("") { cycleOrient() }
        rowB.addView(btnOrient, lp())
        panel.addView(rowB)

        val rowC = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnBuf = btn("") { bumpBuffer() }
        btnBuf.setOnLongClickListener { resetBuffer(); true }
        rowC.addView(btnBuf, LinearLayout.LayoutParams(0, WRAP, 2.2f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        rowC.addView(btn("تصفير") { resetBuffer() }, lp())
        panel.addView(rowC)
        updateToggleLabels()
        updateBufLabel()

        root.addView(panel, LinearLayout.LayoutParams(MATCH, WRAP))

        // قائمة القنوات
        adapter = ChannelAdapter()
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            setHasFixedSize(true)
            itemAnimator = null
        }
        chipsBar = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        val chipDefs = listOf(Pair("الكل", -1), Pair("★ المفضلة", 9)) +
            catNames.indices.map { Pair("${catIcons[it]} ${catNames[it]}", it) }
        for ((label, code) in chipDefs) {
            val t = TextView(this).apply {
                text = label; textSize = 13f; gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(6), dp(14), dp(6))
                tag = code
                setOnClickListener { catFilter = code; updateChips(); refreshList() }
            }
            chips.add(t)
            chipRow.addView(t, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        chipsBar.addView(chipRow)
        root.addView(chipsBar, LinearLayout.LayoutParams(MATCH, WRAP))
        updateChips()
        root.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        remotePage = RemoteView(this, object : RemoteView.Host {
            override fun requestLogo(name: String) { logoTarget = name; pickLogo.launch(arrayOf("image/*")) }
            override fun remoteVisible(): Boolean = started
            override fun onCurrent(cur: CurChannel?) { updateHeader(cur) }
            override fun streaming(): Boolean = viewerOpened && !stopped
        })

        tvPage = TvPageView(this)
        gxPage = GxPageView(this)
        padPage = GamepadPageView(this)
        macroPage = MacroPageView(this)

        // شريط تابات واحد قابل للسحب أفقياً، وكل التابات في مبدّل واحد متصل.
        tabs = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), 0, dp(6), dp(4))
        }
        val titles = arrayOf("الريموت", "المشاهدة", "التلفزيون", "GX", "الألعاب", "المبرمج")
        tabViews = titles.mapIndexed { i, title ->
            TextView(this).apply {
                text = title; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener { pager.currentItem = i }
            }
        }
        for (t in tabViews) {
            tabRow.addView(t, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        tabs.addView(tabRow)

        pager = StripPager(this, listOf(remotePage, root, tvPage, gxPage, padPage, macroPage))
        pager.onPageChanged = { pos -> onPageChanged(pos) }
        pager.swipeBlockers = listOf(chipsBar)

        val all = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            keepScreenOn = true
        }
        all.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))
        all.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP))
        all.addView(pager, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(all)
        selectTab(0)

        val last = store.lastIdx
        current = allChannels().firstOrNull { it.idx == last } ?: store.channels.firstOrNull()
        refreshList()
        applyOrientationForPage()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreen) toggleFullscreen() else confirmExit()
            }
        })
    }

    override fun onStart() {
        super.onStart()
        val lic = License.check(this)
        licState = lic
        if (!lic.active) {
            startActivity(Intent(this, ActivationActivity::class.java))
            return
        }
        if (lic.kind == "trial") toast("تجربة مجانية: " + License.remaining(lic))
        started = true
        startSyncPoll()
        player.attachViews(vlcLayout, null, false, false)
        applyScale()
        if (!scanning) current?.let { play(it) }
        refreshTvInfo()
        if (!startupDone) { startupDone = true; startupFlow() } else checkReceiverOnStart()
    }

    override fun onStop() {
        super.onStop()
        stopSyncPoll()
        started = false
        stopPlayback()
        player.detachViews()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) ReceiverApi.logoutShared()
        player.release()
        libVLC.release()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (currentPage == 1 && store.orientMode == 0) {
            if (c.orientation == Configuration.ORIENTATION_LANDSCAPE) enterVideoFullscreen(false)
            else if (fullscreen) exitVideoFullscreen()
        }
    }

    // ───── التشغيل ─────

    private fun allChannels(): List<Channel> = listOf(Channel(0, allReceiverName)) + store.channels

    private fun favKey(c: Channel) = if (c.id >= 0) "i${c.id}" else "x${c.idx}"
    private fun favMask(c: Channel): Int = favs[favKey(c)] ?: 0

    private fun catOk(c: Channel): Boolean {
        if (catFilter == -1 || c.idx == 0) return true
        val m = favMask(c)
        return if (catFilter == 9) m != 0 else (((m shr catFilter) and 1) == 1)
    }

    private fun updateChips() {
        for (t in chips) {
            val sel = (t.tag as Int) == catFilter
            t.setTextColor(if (sel) Color.BLACK else Color.WHITE)
            t.background = if (sel)
                UiKit.grad(this, Color.parseColor("#FFB74D"), Color.parseColor("#F57C00"), Color.parseColor("#FFE0B2"), false, 20)
            else
                UiKit.grad(this, Color.parseColor("#3A3D5C"), Color.parseColor("#262840"), Color.parseColor("#55587A"), false, 20)
        }
    }

    private fun editCats(c: Channel) {
        var mask = favMask(c)
        val labels = Array(catNames.size) { "${catIcons[it]} ${catNames[it]}" }
        val checked = BooleanArray(catNames.size) { ((mask shr it) and 1) == 1 }
        AlertDialog.Builder(this)
            .setTitle(c.name.trim())
            .setMultiChoiceItems(labels, checked) { _, which, on ->
                mask = if (on) mask or (1 shl which) else mask and (1 shl which).inv()
            }
            .setPositiveButton("حفظ") { _, _ ->
                val k = favKey(c)
                if (mask == 0) favs.remove(k) else favs[k] = mask
                store.saveFavs(favs)
                refreshList()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun items(): List<Channel> = allChannels().filter { c ->
        (filter.isBlank() || c.name.contains(filter, true) || c.idx.toString() == filter.trim()) &&
            !(store.hideHeavy && store.isHeavy(c.idx, rates)) &&
            (!sameTpOnly || tvTp < 0 || c.idx == 0 || c.tp == tvTp) &&
            catOk(c)
    }

    private fun refreshList() {
        adapter.submit(items(), rates, store.thresholdKbps, current?.idx ?: -1)
    }

    private fun copyText(t: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("log", t))
    }

    /** يبحث عن الرسيفر في الشبكة ويحدّث الآيبي (يفيد عند تغيّر الشبكة أو تشغيل الهوت سبوت). */
    private fun autoDiscover(silent: Boolean) {
        thread {
            val found = Discovery.find(this, store.webPort)
            runOnUiThread {
                if (found == null) {
                    if (!silent) toast("لم أجد الرسيفر على هذه الشبكة")
                } else if (found.host != store.host || found.port != store.webPort) {
                    store.host = found.host
                    store.webPort = found.port
                    ReceiverApi.reset()
                    toast("تم اكتشاف الرسيفر: ${found.host}")
                    if (started && !scanning) current?.let { play(it) }
                    refreshTvInfo()
                } else if (!silent) {
                    toast("الرسيفر موجود على ${found.host}")
                }
            }
        }
    }

    private fun startupFlow() {
        thread {
            var ok = Discovery.reachable(store.host, store.webPort)
            if (!ok) {
                val f = Discovery.find(this, store.webPort)
                if (f != null) {
                    store.host = f.host
                    store.webPort = f.port
                    ReceiverApi.reset()
                    ok = true
                    runOnUiThread { toast("تم اكتشاف الرسيفر: ${f.host}") }
                }
            }
            if (!ok) {
                runOnUiThread {
                    hdrSub.text = "${store.host} • غير متصل"
                    toast("لم أجد الرسيفر على الشبكة")
                }
                return@thread
            }
            runOnUiThread { syncWithReceiver() }
            if (!store.imported || !store.satsLoaded) importFromReceiver(true)
        }
    }

    private fun onPageChanged(pos: Int) {
        if (pos == 1 && licState?.viewing == false) {
            toast("خطتك الحالية بدون المشاهدة. للترقية راسل المطوّر عبر واتساب 💬")
            pager.currentItem = 0
            return
        }
        currentPage = pos
        selectTab(pos)
        refreshHeader()
        if (pos == 1) {
            viewerOpened = true
            if (stopped && started && !userPaused) current?.let { startStream(it) }
        } else if (pos == 0) {
            remotePage.refreshNow()
        }
        if (pos == 0 || pos == 1) startSyncPoll() else stopSyncPoll()
        if (pos == 2) tvPage.onShown()
        if (pos == 3) gxPage.onShown()
        applyOrientationForPage()
    }

    private fun selectTab(i: Int) {
        val on = Color.parseColor("#FF9800")
        val off = Color.parseColor("#9E9E9E")
        for ((k, t) in tabViews.withIndex()) {
            t.setTextColor(if (k == i) on else off)
            t.paintFlags = if (k == i) t.paintFlags or Paint.UNDERLINE_TEXT_FLAG
            else t.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
        }
        val target = tabViews.getOrNull(i) ?: return
        target.post {
            target.requestRectangleOnScreen(
                android.graphics.Rect(target.left - dp(36), 0, target.right + dp(36), target.height), true
            )
        }
    }

    private fun checkReceiverOnStart() {
        thread { if (!Discovery.reachable(store.host, store.webPort)) autoDiscover(true) }
    }

    private fun norm(x: String) = x.lowercase().replace(Regex("\\s+"), " ").trim()

    private fun refreshTvInfo() {
        thread {
            val cur = ReceiverApi.shared(this).currentChannel()
            runOnUiThread { updateHeader(cur) }
        }
    }

    /** يقرأ القناة الشغالة فعلاً على الرسيفر ويوافق التطبيق عليها من أول فتحة. */
    private fun syncWithReceiver() {
        thread {
            val cur = try { ReceiverApi.shared(this).currentChannel() } catch (e: Exception) { null }
            runOnUiThread { onReceiverChannel(cur) }
        }
    }

    private fun onReceiverChannel(cur: CurChannel?) {
        updateHeader(cur)
        remotePage.applyCurrentExternal(cur)
        if (cur == null) return
        val ch = allChannels().firstOrNull {
            (it.id >= 0 && it.id == cur.id) || norm(it.name) == norm(cur.name)
        }
        val settled = !switching && System.currentTimeMillis() - lastSwitchAt > 2500
        if (settled && ch != null && ch.idx != current?.idx) {
            current = ch
            store.lastIdx = ch.idx
            refreshList()
            if (store.syncReceiver && viewerOpened && started && !userPaused && !stopped) startStream(ch)
        }
        if (!startupSynced) {
            startupSynced = true
            // لو الرسيفر على راديو، التطبيق يفتح على المحطة المباشرة ويشغّلها.
            if (cur.radio && store.autoRadio && started && licState?.viewing != false && ch != null) {
                pager.currentItem = 1
            }
        }
    }

    /** متابعة القناة الحالية كل ٦ ثوانٍ وانت على تاب الريموت أو المشاهدة. */
    private fun startSyncPoll() {
        stopSyncPoll()
        val r = object : Runnable {
            override fun run() {
                if (started && !scanning) {
                    thread {
                        val cur = try { ReceiverApi.shared(this@MainActivity).currentChannel() } catch (e: Exception) { null }
                        if (cur != null) runOnUiThread { onReceiverChannel(cur) }
                    }
                }
                pollHandler.postDelayed(this, 6000)
            }
        }
        syncRunnable = r
        pollHandler.postDelayed(r, 6000)
    }

    private fun stopSyncPoll() {
        syncRunnable?.let { pollHandler.removeCallbacks(it) }
        syncRunnable = null
    }

    private fun showMenu() {
        val labels = arrayOf(
            "الريموت", "المشاهدة", "الإعدادات", "ريموت Qmax GX6605", "ريموت Google TV", "ذراع الألعاب",
            "الريموت المبرمج", "ضبط الطبق", "مشاركة صور وفيديو", "تشخيص الرسيفر", "الاشتراك والتفعيل",
            "طريقة التشغيل", "عن البرنامج والمطوّر", "خروج"
        )
        AlertDialog.Builder(this)
            .setTitle("SatLiveMas")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> pager.currentItem = 0
                    1 -> pager.currentItem = 1
                    2 -> showSettings()
                    3 -> pager.currentItem = 3
                    4 -> pager.currentItem = 2
                    5 -> pager.currentItem = 4
                    6 -> pager.currentItem = 5
                    7 -> startActivity(Intent(this, SignalActivity::class.java).putExtra("idx", current?.idx ?: 0))
                    8 -> startActivity(Intent(this, MediaShareActivity::class.java))
                    9 -> startActivity(Intent(this, DiagActivity::class.java))
                    10 -> startActivity(Intent(this, ActivationActivity::class.java))
                    11 -> startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "help"))
                    12 -> startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "about"))
                    13 -> confirmExit()
                }
            }
            .show()
    }

    private fun openWhatsapp() {
        val msg = "السلام عليكم، بخصوص تطبيق SatLiveMas.\nكود الجهاز: " + License.deviceCode(this)
        val uri = android.net.Uri.parse("https://wa.me/" + License.WA_NUMBER + "?text=" + android.net.Uri.encode(msg))
        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (e: Exception) { toast("تعذّر فتح واتساب") }
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("الخروج")
            .setMessage("إغلاق SatLiveMas؟")
            .setPositiveButton("خروج") { _, _ -> finishAffinity() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun updateToggleLabels() {
        btnTp.text = if (sameTpOnly) "✓ نفس التردد" else "نفس التردد"
        btnMode.text = if (store.syncReceiver) "مع التلفاز" else "محلي فقط"
        btnOrient.text = when (store.orientMode) { 1 -> "أفقي مثبّت"; 2 -> "رأسي مثبّت"; else -> "تدوير تلقائي" }
    }

    private fun toggleSameTp() {
        sameTpOnly = !sameTpOnly
        updateToggleLabels()
        if (sameTpOnly) {
            if (tvTp < 0) toast("جارٍ قراءة تردد قناة التلفاز…")
            refreshTvInfo()
        }
        refreshList()
    }

    private fun toggleMode() {
        store.syncReceiver = !store.syncReceiver
        updateToggleLabels()
        toast(if (store.syncReceiver) "اختيار القناة يغيّر التلفاز أيضاً" else "الاختيار على الهاتف فقط")
    }

    /** userPick=true: المستخدم اختار قناة؛ نضغط رقمها على ريموت الرسيفر (لو الوضع "مع التلفاز") ونشغّل البث فوراً. */
    private fun play(ch: Channel, userPick: Boolean = false) {
        if (userPick) userPaused = false
        if (userPick && ch.idx != 0) {
            if (store.syncReceiver) {
                val token = ++switchToken
                switching = true
                rxExec.execute {
                    val api = ReceiverApi.shared(this)
                    try {
                    // طلب تبديل واحد مباشر أسرع بكتير من ضغط أرقام القناة، ولو الرسيفر رفضه نرجع للأرقام.
                    val direct = try { api.switchChannel(ch).ok } catch (e: Exception) { false }
                    var ok = direct
                    if (!ok) {
                        ok = api.sendChannelNumber(ch.idx, store.okAfterDigits) { token != switchToken }
                        if (ok) {
                            var tries = 0
                            while (tries++ < 8) {
                                val cur = api.currentChannel()
                                if (cur != null && (cur.id == ch.id || norm(cur.name) == norm(ch.name))) break
                                try { Thread.sleep(300) } catch (e: Exception) { }
                            }
                        }
                    }
                    if (ok) {
                        runOnUiThread { if (ch.tp >= 0) tvTp = ch.tp; refreshList(); remotePage.refreshNow() }
                    }
                    } finally {
                        lastSwitchAt = System.currentTimeMillis()
                        switching = false
                    }
                }
            } else if (ch.tp >= 0 && tvTp >= 0 && ch.tp != tvTp) {
                toast("هذه القناة على تردد مختلف عن قناة التلفاز، قد تتأثر أو لا تعمل")
            }
        }
        startStream(ch)
    }

    private fun startStream(ch: Channel) {
        if (!viewerOpened || userPaused) return
        if (licState?.viewing == false) return
        handler.removeCallbacksAndMessages(null)
        current = ch
        store.lastIdx = ch.idx
        stopped = false
        nowPlaying.text = ch.name
        playName = ch.name.trim()
        refreshHeader()
        val ms = store.bufferFor(ch.idx, rates)
        val m = Media(libVLC, Uri.parse(store.url(ch.idx)))
        m.setHWDecoderEnabled(!store.swDecode, false)
        if (store.clockFix) {
            m.addOption(":clock-jitter=0")
            m.addOption(":clock-synchro=0")
        }
        m.addOption(":network-caching=$ms")
        m.addOption(":live-caching=$ms")
        player.setMedia(m)
        m.release()
        player.play()
        spinner.visibility = View.VISIBLE
        updatePlayButtons()
        adapter.setCurrent(ch.idx)
    }

    private fun stopPlayback() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        player.stop()
        updatePlayButtons()
    }

    private val fadeRunnable = Runnable { btnPlay.animate().alpha(playBaseAlpha()).setDuration(400).start() }

    private fun playBaseAlpha() = if (fullscreen) 0.18f else 0.45f

    /** يُظهر زر التشغيل/الإيقاف لحظياً عند لمس الفيديو ثم يبهت من جديد. */
    private fun revealPlay() {
        btnPlay.animate().cancel()
        btnPlay.alpha = 0.95f
        window.decorView.removeCallbacks(fadeRunnable)
        window.decorView.postDelayed(fadeRunnable, 2500)
    }

    private fun updatePlayButtons() {
        btnPlay.text = if (stopped) "▶" else "⏹"
        btnPlayPanel.text = if (stopped) "▶ تشغيل" else "⏹ إيقاف"
    }

    /** إيقاف/تشغيل البث يدوياً: بعد الإيقاف لا يعيد التطبيق تشغيله تلقائياً. */
    private fun togglePlay() {
        if (!stopped) {
            userPaused = true
            stopPlayback()
            spinner.visibility = View.GONE
            playName = ""
            refreshHeader()
        } else {
            userPaused = false
            current?.let { startStream(it) }
        }
        updatePlayButtons()
    }

    private fun onPlayerEvent(type: Int, buffering: Float) {
        when (type) {
            MediaPlayer.Event.Buffering ->
                spinner.visibility = if (buffering < 100f) View.VISIBLE else View.GONE
            MediaPlayer.Event.Playing -> spinner.visibility = View.GONE
            MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached -> {
                if (!stopped) {
                    spinner.visibility = View.VISIBLE
                    handler.postDelayed({ current?.let { play(it) } }, 2000)
                }
            }
        }
    }

    private fun step(d: Int) {
        val chs = items().filter { it.idx != 0 }.ifEmpty { store.channels }
        val i = chs.indexOfFirst { it.idx == current?.idx }
        val n = if (i < 0) 0 else (i + d + chs.size) % chs.size
        play(chs[n], true)
    }

    private fun vol(dir: Int) {
        (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
            .adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    private fun toggleMute() {
        muted = !muted
        player.setVolume(if (muted) 0 else 100)
        btnMute.text = if (muted) "إلغاء الكتم" else "كتم"
    }

    // ───── ملء الشاشة ─────

    private fun setBars(visible: Boolean) {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        if (visible) {
            c.show(WindowInsetsCompat.Type.systemBars())
        } else {
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** ملء الشاشة لعرض القناة: نخفي كل ما حول الفيديو ونكبّره دون نقل نافذته (نقلها كان يسبب شاشة سوداء). */
    private fun enterVideoFullscreen(forceLandscape: Boolean) {
        if (fullscreen) return
        fullscreen = true
        header.visibility = View.GONE
        tabs.visibility = View.GONE
        panel.visibility = View.GONE
        chipsBar.visibility = View.GONE
        list.visibility = View.GONE
        (videoBox.layoutParams as? LinearLayout.LayoutParams)?.let { it.height = MATCH; videoBox.layoutParams = it }
        btnPrevOv.visibility = View.VISIBLE
        btnNextOv.visibility = View.VISIBLE
        pager.isUserInputEnabled = false
        remotePage.visibility = View.GONE
        setBars(false)
        if (forceLandscape) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        btnPlay.alpha = playBaseAlpha()
    }

    private fun exitVideoFullscreen() {
        if (!fullscreen) return
        fullscreen = false
        header.visibility = View.VISIBLE
        tabs.visibility = View.VISIBLE
        panel.visibility = View.VISIBLE
        chipsBar.visibility = View.VISIBLE
        list.visibility = View.VISIBLE
        (videoBox.layoutParams as? LinearLayout.LayoutParams)?.let { it.height = dp(230); videoBox.layoutParams = it }
        btnPrevOv.visibility = View.GONE
        btnNextOv.visibility = View.GONE
        pager.isUserInputEnabled = true
        remotePage.visibility = View.VISIBLE
        setBars(true)
        btnPlay.alpha = playBaseAlpha()
    }

    private val scaleTypes = arrayOf(
        MediaPlayer.ScaleType.SURFACE_BEST_FIT, MediaPlayer.ScaleType.SURFACE_FIT_SCREEN,
        MediaPlayer.ScaleType.SURFACE_FILL, MediaPlayer.ScaleType.SURFACE_16_9,
        MediaPlayer.ScaleType.SURFACE_4_3, MediaPlayer.ScaleType.SURFACE_ORIGINAL
    )
    private val scaleNames = arrayOf("ملاءمة", "ملء بالقص", "تمديد", "16:9", "4:3", "الحجم الأصلي")

    private fun applyScale() {
        try { player.setVideoScale(scaleTypes[store.scaleMode.coerceIn(0, scaleTypes.size - 1)]) } catch (e: Exception) { }
    }

    private fun cycleScale() {
        store.scaleMode = (store.scaleMode + 1) % scaleTypes.size
        applyScale()
        toast("الشاشة: ${scaleNames[store.scaleMode]}")
    }

    private fun toggleFullscreen() {
        if (fullscreen) {
            exitVideoFullscreen()
            if (store.orientMode == 1) store.orientMode = 0
            requestedOrientation = if (store.orientMode == 2) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            window.decorView.postDelayed({ applyOrientationForPage() }, 1500)
        } else {
            enterVideoFullscreen(true)
        }
        updateToggleLabels()
    }

    private val bufRestart = Runnable { if (started) current?.let { startStream(it) } }

    private fun scheduleBufferRestart() {
        window.decorView.removeCallbacks(bufRestart)
        window.decorView.postDelayed(bufRestart, 800)
    }

    private fun updateBufLabel() {
        val total = (store.bufferMs + store.bufBoost * 1000) / 1000.0
        btnBuf.text = "بفر +١ث   (${store.bufBoost}/10 • ${String.format(Locale.US, "%.1f", total)}ث)"
    }

    private fun bumpBuffer() {
        if (store.bufBoost >= 10) {
            toast("وصلت للحد الأقصى: ١٠ ضغطات (+١٠ ثوانٍ)")
            return
        }
        store.bufBoost = store.bufBoost + 1
        updateBufLabel()
        scheduleBufferRestart()
    }

    private fun resetBuffer() {
        store.bufBoost = 0
        updateBufLabel()
        scheduleBufferRestart()
    }

    private fun cycleOrient() {
        store.orientMode = (store.orientMode + 1) % 3
        updateToggleLabels()
        applyOrientationForPage()
        toast(when (store.orientMode) {
            1 -> "العرض مثبّت أفقياً بكامل الشاشة"
            2 -> "العرض مثبّت رأسياً في أعلى الشاشة"
            else -> "تدوير تلقائي"
        })
    }

    private fun applyOrientationForPage() {
        if (fullscreen) return
        if (currentPage != 1) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            return
        }
        when (store.orientMode) {
            1 -> enterVideoFullscreen(true)
            2 -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun updateHeader(cur: CurChannel?) {
        if (cur == null) {
            tvName = ""
        } else {
            val changed = tvTp != cur.tp
            tvTp = cur.tp
            tvName = cur.name.trim().replace(Regex("\\s+"), " ")
            if (changed) refreshList()
        }
        refreshHeader()
    }

    private fun refreshHeader() {
        val n = when {
            currentPage == 1 && playName.isNotEmpty() -> "📱 $playName"
            tvName.isNotEmpty() -> "📺 $tvName"
            else -> "غير متصل"
        }
        hdrSub.text = "${store.host} • $n"
    }

    // ───── الإعدادات ─────

    private fun showSettings() {
        val ll = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        fun field(label: String, v: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText {
            ll.addView(TextView(this).apply { text = label; textSize = 12f; setPadding(0, dp(10), 0, 0) })
            val e = EditText(this).apply { setText(v); inputType = type; setSingleLine() }
            ll.addView(e)
            return e
        }
        val num = InputType.TYPE_CLASS_NUMBER
        val fHost = field("آيبي الرسيفر", store.host)
        val fSp = field("بورت البث", store.streamPort.toString(), num)
        val fWp = field("بورت صفحة الرسيفر", store.webPort.toString(), num)
        val fPath = field("مسار صفحة الرسيفر (مثل /m/Login.htm)", store.webPath)
        val fUser = field("اليوزر", store.user)
        val fPass = field("الباسورد", store.pass)
        val fBuf = field("حجم البفر (مللي ثانية)", store.bufferMs.toString(), num)
        val fThr = field("حد القناة الثقيلة (kb/s)", store.thresholdKbps.toString(), num)
        val cb = CheckBox(this).apply { text = "إخفاء القنوات الثقيلة"; isChecked = store.hideHeavy }
        ll.addView(cb)
        val cbHttps = CheckBox(this).apply { text = "صفحة الرسيفر HTTPS (شهادة ذاتية)"; isChecked = store.webHttps }
        ll.addView(cbHttps)
        val cbIds = CheckBox(this).apply { text = "روابط البث برقم القناة (id) بدل الترتيب"; isChecked = store.useIds }
        ll.addView(cbIds)
        val cbSync = CheckBox(this).apply { text = "تغيير القناة في الرسيفر عند اختيارها"; isChecked = store.syncReceiver }
        ll.addView(cbSync)
        val cbRadio = CheckBox(this).apply { text = "تشغيل محطة الراديو تلقائياً عند فتح التطبيق"; isChecked = store.autoRadio }
        ll.addView(cbRadio)
        val cbOk = CheckBox(this).apply { text = "إرسال OK بعد رقم القناة"; isChecked = store.okAfterDigits }
        ll.addView(cbOk)
        val cbSw = CheckBox(this).apply { text = "فك الترميز برمجياً (جرّبه إذا تقطعت الصورة)"; isChecked = store.swDecode }
        ll.addView(cbSw)
        val cbClk = CheckBox(this).apply { text = "تحسين مزامنة الساعة (يساعد أحياناً في التقطيع)"; isChecked = store.clockFix }
        ll.addView(cbClk)
        ll.addView(MaterialButton(this).apply {
            text = "بحث تلقائي عن الرسيفر"
            setOnClickListener { settingsDialog?.dismiss(); toast("جارٍ البحث…"); autoDiscover(false) }
        })
        ll.addView(MaterialButton(this).apply {
            text = "فحص جودة القنوات (٥ ثوانٍ لكل قناة)"
            setOnClickListener { settingsDialog?.dismiss(); scanAll() }
        })
        ll.addView(MaterialButton(this).apply {
            text = "استيراد القنوات من الرسيفر"
            setOnClickListener { store.useIds = cbIds.isChecked; settingsDialog?.dismiss(); importFromReceiver() }
        })
        ll.addView(MaterialButton(this).apply {
            text = "استيراد قنوات من ملف M3U"
            setOnClickListener { settingsDialog?.dismiss(); pickM3u.launch(arrayOf("*/*")) }
        })
        ll.addView(MaterialButton(this).apply {
            text = "استيراد M3U من النص المنسوخ"
            setOnClickListener {
                settingsDialog?.dismiss()
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                if (t.isNullOrBlank()) toast("لا يوجد نص منسوخ") else importM3u(t)
            }
        })
        settingsDialog = AlertDialog.Builder(this)
            .setTitle("الإعدادات")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("حفظ") { _, _ ->
                store.host = fHost.text.toString()
                store.streamPort = fSp.text.toString().toIntOrNull() ?: 9891
                store.webPort = fWp.text.toString().toIntOrNull() ?: 9890
                store.webPath = fPath.text.toString().ifBlank { "/" }
                store.user = fUser.text.toString()
                store.pass = fPass.text.toString()
                store.bufferMs = (fBuf.text.toString().toIntOrNull() ?: 3000).coerceIn(300, 20000)
                store.thresholdKbps = fThr.text.toString().toIntOrNull() ?: 3500
                updateBufLabel()
                store.hideHeavy = cb.isChecked
                store.webHttps = cbHttps.isChecked
                store.useIds = cbIds.isChecked
                store.syncReceiver = cbSync.isChecked
                store.autoRadio = cbRadio.isChecked
                store.okAfterDigits = cbOk.isChecked
                store.swDecode = cbSw.isChecked
                store.clockFix = cbClk.isChecked
                ReceiverApi.reset()
                updateToggleLabels()
                refreshList()
                current?.let { play(it) }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun importFromReceiver(silent: Boolean = false) {
        val dlg: AlertDialog? = if (silent) null else AlertDialog.Builder(this)
            .setTitle("قراءة القنوات من الرسيفر")
            .setMessage("جارٍ الاتصال…")
            .setCancelable(false)
            .create().also { it.show() }
        thread {
            val api = ReceiverApi.shared(this)
            val dbg = StringBuilder()
            val sats = HashMap<Int, String>()
            // الأولوية للمسح: القنوات الجديدة مش بتتحط فوق القديمة.
            runOnUiThread {
                store.channels = emptyList()
                rates.clear()
                store.saveRates(rates)
                store.imported = false
                current = Channel(0, allReceiverName)
                refreshList()
                dlg?.setMessage("تم مسح القائمة القديمة، جارٍ تنزيل القنوات…")
            }
            val list = try {
                api.fetchChannels({ n -> if (dlg != null) runOnUiThread { dlg.setMessage("تم مسح القديم — نزّل $n قناة…") } }, dbg, sats)
            } catch (e: Exception) {
                dbg.append(e.javaClass.simpleName + ": " + (e.message ?: ""))
                emptyList()
            }
            runOnUiThread {
                if (dlg != null && dlg.isShowing) dlg.dismiss()
                if (list.isEmpty()) {
                    if (silent) {
                        toast("القائمة اتمسحت، وجلب القنوات فشل. جرّبها من الإعدادات")
                    } else {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("raw", dbg.toString()))
                        AlertDialog.Builder(this)
                            .setTitle("تعذّرت قراءة القنوات")
                            .setMessage("تم نسخ رد الرسيفر، الصقه في المحادثة.\n\n" + dbg.toString().take(500))
                            .setPositiveButton("حسناً", null)
                            .show()
                    }
                } else {
                    val mapped = LinkedHashMap<String, Channel>()
                    for (it in list) {
                        val idx = if (store.useIds && it.id >= 0) it.id else it.pos
                        val key = "$idx|${norm(it.name)}"
                        if (!mapped.containsKey(key)) {
                            mapped[key] = Channel(idx, it.name, it.id, it.handle, it.tp)
                        }
                    }
                    store.channels = mapped.values.toList()
                    store.imported = true
                    store.saveSatNames(sats)
                    rates.clear()
                    store.saveRates(rates)
                    val last = store.lastIdx
                    current = allChannels().firstOrNull { it.idx == last } ?: store.channels.firstOrNull()
                    refreshList()
                    toast("تم جلب ${list.size} قناة")
                    remotePage.refreshNow()
                    if (started && !scanning) current?.let { play(it) }
                }
            }
        }
    }

    private fun importM3u(text: String) {
        val l = parseM3u(text)
        if (l.isEmpty()) { toast("لم أجد قنوات بصيغة /live/رقم"); return }
        Regex("http://([^:/\\s]+):(\\d+)/live/").find(text)?.let {
            store.host = it.groupValues[1]
            store.streamPort = it.groupValues[2].toIntOrNull() ?: store.streamPort
        }
        store.channels = emptyList()
        refreshList()
        store.channels = l
        refreshList()
        toast("تم استيراد ${l.size} قناة بدل القائمة القديمة")
        if (started && !scanning) current?.let { play(it) }
    }

    // ───── فحص القنوات ─────

    private fun scanAll() {
        if (scanning) return
        val chs = items().filter { it.idx != 0 }
        AlertDialog.Builder(this)
            .setTitle("فحص القنوات")
            .setMessage("هجرّب كل قناة حوالي ٥ ثوانٍ ويقيس معدل البث وانقطاعه، ويتوقف العرض أثناء الفحص (${chs.size} قناة ≈ ${chs.size * 6 / 60 + 1} دقيقة). القنوات الأعلى من الحد المحدد تتعلّم بتحذير ويزيد لها البفر تلقائياً.")
            .setPositiveButton("ابدأ") { _, _ -> runScan(chs) }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun runScan(chs: List<Channel>) {
        scanning = true
        cancelScan = false
        stopPlayback()
        val dlg = AlertDialog.Builder(this)
            .setTitle("جارٍ الفحص")
            .setMessage("…")
            .setCancelable(false)
            .setNegativeButton("إيقاف") { _, _ -> cancelScan = true }
            .create()
        dlg.show()
        thread {
            for ((i, ch) in chs.withIndex()) {
                if (cancelScan) break
                runOnUiThread { dlg.setMessage("${i + 1}/${chs.size}: ${ch.name}") }
                val r = measure(ch)
                runOnUiThread { rates[ch.idx] = r; refreshList() }
            }
            runOnUiThread {
                store.saveRates(rates)
                scanning = false
                if (dlg.isShowing) dlg.dismiss()
                toast("انتهى الفحص")
                if (started) current?.let { play(it) }
            }
        }
    }

    private fun measure(ch: Channel): Rate {
        var c: HttpURLConnection? = null
        return try {
            val conn = URL(store.url(ch.idx)).openConnection() as HttpURLConnection
            c = conn
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            val ins = conn.inputStream
            val buf = ByteArray(65536)
            val t0 = System.nanoTime()
            var tStart = 0L; var tLast = 0L; var total = 0L; var maxGap = 0L
            var first = true
            while (System.nanoTime() - t0 < 5_000_000_000L) {
                val n = ins.read(buf)
                if (n < 0) break
                val now = System.nanoTime()
                if (first) { first = false; tStart = now; tLast = now; continue }
                if (now - tLast > maxGap) maxGap = now - tLast
                tLast = now
                total += n
            }
            val secs = (tLast - tStart) / 1e9
            if (first || secs < 2.0) Rate(-1, 0)
            else Rate((total * 8 / secs / 1000).toInt(), (maxGap / 1_000_000).toInt())
        } catch (e: Exception) {
            Rate(-1, 0)
        } finally {
            c?.disconnect()
        }
    }

    // ───── محوّل القائمة ─────

    inner class ChannelAdapter : RecyclerView.Adapter<ChannelAdapter.VH>() {
        private var data: List<Channel> = emptyList()
        private var rt: Map<Int, Rate> = emptyMap()
        private var thr = 3500
        private var cur = -1

        fun submit(d: List<Channel>, r: Map<Int, Rate>, t: Int, c: Int) {
            data = d; rt = r.toMap(); thr = t; cur = c
            notifyDataSetChanged()
        }

        fun setCurrent(c: Int) { cur = c; notifyDataSetChanged() }

        inner class VH(val row: LinearLayout, val num: TextView, val name: TextView, val tags: TextView, val rate: TextView) :
            RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
            val ctx = p.context
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }
            val num = TextView(ctx).apply {
                setTextColor(Color.parseColor("#FFB74D")); textSize = 14f; gravity = Gravity.CENTER
            }
            val name = TextView(ctx).apply { setTextColor(Color.WHITE); textSize = 16f }
            val tags = TextView(ctx).apply { textSize = 13f; setPadding(dp(4), 0, dp(6), 0) }
            val rate = TextView(ctx).apply { textSize = 12f }
            row.addView(num, LinearLayout.LayoutParams(dp(36), WRAP))
            row.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(tags, LinearLayout.LayoutParams(WRAP, WRAP))
            row.addView(rate, LinearLayout.LayoutParams(WRAP, WRAP))
            return VH(row, num, name, tags, rate)
        }

        override fun getItemCount() = data.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val c = data[pos]
            h.num.text = if (c.idx == 0) "●" else c.idx.toString()
            val sameTp = tvTp >= 0 && c.tp == tvTp && c.idx != 0
            h.name.text = (if (sameTp) "● " else "") + c.name
            h.name.setTextColor(if (sameTp) Color.parseColor("#A5D6A7") else Color.WHITE)
            val r = rt[c.idx]
            if (r == null) {
                h.rate.text = ""
            } else if (r.kbps < 0) {
                h.rate.text = "؟"; h.rate.setTextColor(Color.GRAY)
            } else {
                val mb = String.format(Locale.US, "%.1f Mb/s", r.kbps / 1000.0)
                if (r.kbps > thr || r.gapMs > 1500) {
                    h.rate.text = "⚠ $mb"; h.rate.setTextColor(Color.parseColor("#FF9800"))
                } else {
                    h.rate.text = mb; h.rate.setTextColor(Color.parseColor("#66BB6A"))
                }
            }
            h.row.setBackgroundColor(if (c.idx == cur) Color.argb(51, 255, 152, 0) else Color.TRANSPARENT)
            val m = if (c.idx == 0) 0 else favMask(c)
            val sb = StringBuilder()
            for (k in catIcons.indices) if (((m shr k) and 1) == 1) sb.append(catIcons[k])
            h.tags.text = sb.toString()
            h.row.setOnClickListener { play(c, true) }
            h.row.setOnLongClickListener { if (c.idx != 0) editCats(c); true }
        }
    }
}
