package com.mas.satlive

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.annotation.SuppressLint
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
import kotlin.math.abs
import kotlin.math.roundToInt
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

data class Channel(val idx: Int, val name: String, val id: Int = -1, val handle: Int = -1, val tp: Int = -1, val radio: Boolean = false, val link: String = "")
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
        get() = i("buf", 1500)
        set(v) { pi("buf", v.coerceIn(300, 30000)) }
    var liveMs: Int
        get() = i("livems", 1200)
        set(v) { pi("livems", v.coerceIn(300, 30000)) }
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

    var iptvHost: String
        get() = s("ihost", "")
        set(v) { ps("ihost", v.trim()) }
    var iptvPort: String
        get() = s("iport", "8080")
        set(v) { ps("iport", v.trim()) }
    var iptvUser: String
        get() = s("iuser", "")
        set(v) { ps("iuser", v.trim()) }
    var iptvPass: String
        get() = s("ipass", "")
        set(v) { ps("ipass", v.trim()) }
    var iptvDirect: String
        get() = s("idirect", "")
        set(v) { ps("idirect", v.trim()) }
    var iptvList: List<Channel>
        get() = s("iptvlist", "").lines().mapNotNull { ln ->
            val a = ln.split("|", limit = 2)
            if (a.size == 2 && a[1].isNotBlank()) Channel(0, a[0], -1, -1, -1, false, a[1]) else null
        }
        set(v) { ps("iptvlist", v.joinToString("\n") { it.name.replace('|', '/') + "|" + it.link }) }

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

    var relTagged: Boolean
        get() = p.getBoolean("reltagged", false)
        set(v) { p.edit().putBoolean("reltagged", v).apply() }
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
                        a.getOrNull(4)?.toIntOrNull() ?: -1,
                        a.getOrNull(5) == "1"
                    )
                }
            }
            return l
        }
        set(v) {
            ps("channels", v.joinToString("\n") {
                "${it.idx}|${it.name.replace('\n', ' ').replace('|', '/')}|${it.id}|${it.handle}|${it.tp}|${if (it.radio) 1 else 0}"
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
    private lateinit var btnFull: TextView
    private lateinit var btnAspect: TextView
    private lateinit var btnLock: TextView
    private lateinit var hud: TextView
    private var locked = false
    private var gestureMode = 0
    private var startVol = 0
    private var startBright = 0.5f
    private lateinit var btnPlayPanel: TextView
    private var userPaused = false
    private val catNames = arrayOf("أخبار", "رياضة", "دراما", "أفلام", "وثائقي", "دينية")
    private val catIcons = arrayOf("📰", "⚽", "🎭", "🎬", "🌍", "🕌")
    private val catOrder = intArrayOf(5, 0, 1, 2, 3, 4)   // ترتيب العرض: الدينية أولاً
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
    private lateinit var tabs: LinearLayout
    private lateinit var tabRemote: TextView
    private lateinit var tabView: TextView
    private lateinit var pager: SimplePager
    private lateinit var remotePage: RemoteView
    private lateinit var btnOrient: TextView
    private lateinit var iptvPage: IptvPage
    private lateinit var radioScreen: FrameLayout
    private lateinit var visualizer: VisualizerView
    private lateinit var levelBar: ProgressBar
    private lateinit var radioMicHint: TextView
    private lateinit var radioName: TextView
    private lateinit var playerPanel: LinearLayout
    private lateinit var cacheLbl: TextView
    private lateinit var liveLbl: TextView
    private lateinit var clockLbl: TextView
    private lateinit var decodeLbl: TextView
    private val audioTap = AudioTap()
    private var micAsked = false

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            radioMicHint.visibility = View.GONE
            if (radioScreen.visibility == View.VISIBLE) audioTap.start()
        } else {
            radioMicHint.text = "المؤشرات محتاجة إذن الميكروفون من إعدادات التطبيق"
            radioMicHint.visibility = View.VISIBLE
        }
    }
    private lateinit var activationPage: ActivationPage
    private lateinit var remotesPage: ScrollView
    private val tabViews = ArrayList<TextView>()
    private lateinit var vlcMini: VLCVideoLayout
    private var videoTarget = -1
    private lateinit var topBar: LinearLayout
    private lateinit var lockBadge: TextView
    private lateinit var sidePanel: FrameLayout
    private lateinit var sideTitle: TextView
    private lateinit var panelAdapter: ChannelAdapter
    private lateinit var panelList: RecyclerView
    private var panelMode = -1
    private var expiredMode = false
    private lateinit var icoPlay: TextView
    private lateinit var icoBuf: TextView
    private lateinit var icoLock: TextView
    private lateinit var remoteAdapter: ChannelAdapter
    private var remoteListMode = 0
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

    private val pickIptv = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val t = try { contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
            if (t != null) iptvPage.loadM3u(t)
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
        btnFull = TextView(this).apply {
            text = "⛶"; textSize = 26f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { toggleFullscreen() }
        }
        videoBox.addView(btnFull, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END))
        btnAspect = TextView(this).apply {
            text = "◫"; textSize = 24f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { cycleScale() }
        }
        videoBox.addView(btnAspect, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START))
        btnLock = TextView(this).apply {
            text = "🔓"; textSize = 22f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { if (!locked) setLocked(true) else toast("اضغط مطولاً على القفل لفتحه") }
            setOnLongClickListener { if (locked) setLocked(false); true }
        }
        videoBox.addView(btnLock, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END))
        // مؤشر منتصف الفيديو عند الإيقاف/التشغيل بالنقر المزدوج
        btnPlay = TextView(this).apply {
            text = "⏸"; textSize = 40f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            alpha = 0f; isClickable = false
            background = UiKit.grad(this@MainActivity, Color.parseColor("#80000000"), Color.parseColor("#80000000"), Color.TRANSPARENT, true, 0)
        }
        videoBox.addView(btnPlay, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
        hud = TextView(this).apply {
            textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; alpha = 0f
            background = UiKit.grad(this@MainActivity, Color.parseColor("#B3000000"), Color.parseColor("#B3000000"), Color.TRANSPARENT, false, 18)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        videoBox.addView(hud, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(10) })
        // ───── شاشة الراديو: صورة المطور + شريط بعرض الشاشة + مؤشر صوت حقيقي ─────
        radioScreen = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B0B12"))
            visibility = View.GONE
        }
        visualizer = VisualizerView(this)
        radioScreen.addView(visualizer, FrameLayout.LayoutParams(MATCH, MATCH))
        radioScreen.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.dev_photo_round)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(dp(120), dp(120), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(24) })
        radioName = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 2
        }
        radioScreen.addView(radioName, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(152) })
        radioScreen.addView(TextView(this).apply {
            text = "📻 RadioMAS"
            textSize = 15f
            setTextColor(Color.parseColor("#FFB74D"))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(182) })
        levelBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FFB74D"))
        }
        radioScreen.addView(levelBar, FrameLayout.LayoutParams(MATCH, dp(10), Gravity.BOTTOM).apply { bottomMargin = dp(30) })
        radioMicHint = TextView(this).apply {
            text = "اسمح بالميكروفون تتحرك المؤشرات على الصوت الحقيقي"
            textSize = 11f
            setTextColor(Color.parseColor("#9E9E9E"))
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        radioScreen.addView(radioMicHint, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(46) })
        videoBox.addView(radioScreen, FrameLayout.LayoutParams(MATCH, MATCH))

        // ───── شريط الأيقونات الصغيرة: يظهر ٣ ثوانٍ عند لمس الشاشة ثم يختفي ─────
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = UiKit.grad(this@MainActivity, Color.parseColor("#CC000000"), Color.parseColor("#55000000"), Color.TRANSPARENT, false, 0)
            visibility = View.GONE
        }
        fun barIcon(t: String, size: Float = 19f, a: () -> Unit): TextView = TextView(this).apply {
            text = t; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(9), dp(5), dp(9), dp(5))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                a()
                showTopBar()
            }
        }
        icoPlay = barIcon("⏸", 17f) { togglePlay() }
        icoBuf = barIcon("⏱", 17f) { bumpBuffer() }
        icoBuf.setOnLongClickListener {
            resetBuffer()
            toast("تم تصفير البفر")
            showTopBar()
            true
        }
        icoLock = barIcon("🔓", 17f) { setLocked(true) }
        topBar.addView(barIcon("📺") { togglePanel(0) }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("📻") { togglePanel(1) }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("📡") { togglePanel(2) }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("▼", 17f) { step(-1) }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("▲", 17f) { step(1) }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(icoPlay, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(icoBuf, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("⛶", 17f) { cycleScale() }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("◈", 17f) { visualizer.cycleShape(); toast("المؤشر: " + visualizer.shapeName) }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("⚙", 17f) {
            playerPanel.visibility = if (playerPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            refreshPlayerPanel()
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(icoLock, LinearLayout.LayoutParams(WRAP, WRAP))
        topBar.addView(barIcon("✕", 17f) { pager.currentItem = 0 }, LinearLayout.LayoutParams(WRAP, WRAP))
        videoBox.addView(topBar, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START))

        lockBadge = TextView(this).apply {
            text = "🔒"; textSize = 20f; setTextColor(Color.WHITE); alpha = 0.4f
            setPadding(dp(14), dp(6), dp(14), dp(6)); visibility = View.GONE
            setOnClickListener { toast("اضغط مطولاً على القفل لفتحه") }
            setOnLongClickListener { setLocked(false); true }
        }
        videoBox.addView(lockBadge, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })

        // اللوحة الجانبية الشفافة (٣٠٪ من العرض) لقنوات الرسيفر أو محطات الراديو
        sidePanel = object : FrameLayout(this) {
            override fun onMeasure(w: Int, h: Int) {
                val full = MeasureSpec.getSize(w)
                super.onMeasure(MeasureSpec.makeMeasureSpec((full * 0.30f).toInt(), MeasureSpec.EXACTLY), h)
            }
        }.apply {
            background = UiKit.grad(this@MainActivity, Color.parseColor("#E6000000"), Color.parseColor("#CC000000"), Color.parseColor("#40FFFFFF"), false, 0)
            visibility = View.GONE
        }
        val sideCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val sideHead = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sideTitle = TextView(this).apply {
            text = "قنوات الرسيفر"; textSize = 12f; setTextColor(Color.parseColor("#FFB74D")); typeface = Typeface.DEFAULT_BOLD
        }
        sideHead.addView(sideTitle, LinearLayout.LayoutParams(0, WRAP, 1f))
        sideHead.addView(TextView(this).apply {
            text = "✕"; textSize = 15f; setTextColor(Color.WHITE); setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { togglePanel(panelMode) }
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        sideCol.addView(sideHead, LinearLayout.LayoutParams(MATCH, WRAP))
        sideCol.addView(EditText(this).apply {
            hint = "بحث"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); setSingleLine(); textSize = 12f
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filter = s?.toString() ?: ""; refreshList() }
            })
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun qchip(label: String, code: Int): TextView = TextView(this).apply {
            text = label; textSize = 11f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = UiKit.grad(this@MainActivity, Color.parseColor("#3A3D5C"), Color.parseColor("#262840"), Color.parseColor("#55587A"), false, 16)
            setOnClickListener { catFilter = code; updateChips(); refreshList() }
        }
        quick.addView(qchip("الكل", -1), LinearLayout.LayoutParams(0, WRAP, 1f))
        quick.addView(qchip("★", 9), LinearLayout.LayoutParams(0, WRAP, 1f))
        quick.addView(qchip("📻", 8), LinearLayout.LayoutParams(0, WRAP, 1f))
        sideCol.addView(quick, LinearLayout.LayoutParams(MATCH, WRAP))
        panelAdapter = ChannelAdapter()
        panelList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = panelAdapter
        }
        sideCol.addView(panelList, LinearLayout.LayoutParams(MATCH, 0, 1f))
        sidePanel.addView(sideCol, FrameLayout.LayoutParams(MATCH, MATCH))
        videoBox.addView(sidePanel, FrameLayout.LayoutParams(WRAP, MATCH, Gravity.END))

        // ⚙ إعدادات التشغيل: كاشينج وتأخير وفك ترميز — للمشغل فقط
        playerPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = UiKit.grad(this@MainActivity, Color.parseColor("#F2101024"), Color.parseColor("#F20B0A1F"), Color.parseColor("#66FFB74D"), false, 18)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        fun prow(label: String, minus: () -> Unit, plus: () -> Unit): Pair<LinearLayout, TextView> {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val t = TextView(this).apply { text = label; textSize = 12f; setTextColor(Color.WHITE) }
            r.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
            val m = TextView(this).apply {
                text = "−"; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(10), dp(2), dp(10), dp(2))
                background = UiKit.keyBg(this@MainActivity, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 30)
                setOnClickListener { minus() }
            }
            val p = TextView(this).apply {
                text = "+"; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(10), dp(2), dp(10), dp(2))
                background = UiKit.keyBg(this@MainActivity, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 30)
                setOnClickListener { plus() }
            }
            r.addView(m, LinearLayout.LayoutParams(dp(40), dp(34)))
            r.addView(p, LinearLayout.LayoutParams(dp(40), dp(34)).apply { marginStart = dp(6) })
            return r to t
        }
        playerPanel.addView(TextView(this).apply {
            text = "إعدادات التشغيل"; textSize = 15f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        })
        playerPanel.addView(TextView(this).apply {
            text = "الكاشينج والتأخير بيتطبقوا على القناة الحالية أول ما تدوس «تطبيق»."
            textSize = 10f; setTextColor(Color.GRAY); setPadding(0, dp(4), 0, dp(8))
        })
        val cr = prow("الكاشينج", { store.bufferMs = store.bufferMs - 250; refreshPlayerPanel() },
            { store.bufferMs = store.bufferMs + 250; refreshPlayerPanel() })
        cacheLbl = cr.second
        playerPanel.addView(cr.first, LinearLayout.LayoutParams(MATCH, WRAP))
        val lr = prow("تأخير البث", { store.liveMs = store.liveMs - 250; refreshPlayerPanel() },
            { store.liveMs = store.liveMs + 250; refreshPlayerPanel() })
        liveLbl = lr.second
        playerPanel.addView(lr.first, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        clockLbl = TextView(this).apply {
            textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = UiKit.keyBg(this@MainActivity, Color.parseColor("#34364F"), Color.parseColor("#FF9800"), false, 30)
            setOnClickListener { store.clockFix = !store.clockFix; refreshPlayerPanel() }
        }
        playerPanel.addView(clockLbl, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        decodeLbl = TextView(this).apply {
            textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = UiKit.keyBg(this@MainActivity, Color.parseColor("#34364F"), Color.parseColor("#FF9800"), false, 30)
            setOnClickListener { store.swDecode = !store.swDecode; refreshPlayerPanel() }
        }
        playerPanel.addView(decodeLbl, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        val pActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        pActions.addView(TextView(this).apply {
            text = "تطبيق"; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(9), dp(8), dp(9))
            background = UiKit.keyBg(this@MainActivity, Color.parseColor("#1AA654"), Color.parseColor("#7FE8A9"), false, 30)
            setOnClickListener {
                playerPanel.visibility = View.GONE
                current?.let { startStream(it, true) }
            }
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        pActions.addView(TextView(this).apply {
            text = "إغلاق"; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(9), dp(8), dp(9))
            background = UiKit.keyBg(this@MainActivity, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 30)
            setOnClickListener { playerPanel.visibility = View.GONE }
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(8) })
        playerPanel.addView(pActions, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        videoBox.addView(playerPanel, FrameLayout.LayoutParams(dp(300), WRAP, Gravity.CENTER))
        refreshPlayerPanel()

        setupGestures()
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
        header.addView(hbtn("☰", 26f, Color.WHITE) { showMenu() })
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
        }
        chipsBar = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        val chipDefs = listOf(Pair("الكل", -1), Pair("★ المفضلة", 9), Pair("📻 راديو", 8)) +
            catOrder.map { Pair("${catIcons[it]} ${catNames[it]}", it) }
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
            override fun remoteVisible(): Boolean = started && currentPage == 0
            override fun onCurrent(cur: CurChannel?) { updateHeader(cur) }
            override fun streaming(): Boolean = viewerOpened && !stopped
            override fun onMiniTap() { togglePlay() }
            override fun miniPlaying(): Boolean = started && !stopped
            override fun onListMode(mode: Int) {
                remoteListMode = mode
                refreshList()
            }
        })
        vlcMini = VLCVideoLayout(this)
        remotePage.attachMini(vlcMini)
        audioTap.onSpectrum = { d ->
            runOnUiThread {
                visualizer.push(d)
                var sum = 0f
                for (v in d) sum += v
                levelBar.progress = ((sum / d.size) * 130f).toInt().coerceIn(0, 100)
            }
        }

        // قنوات ومحطات تحت زر لون الريموت في تاب الريموت
        val rl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        remoteAdapter = ChannelAdapter(true)
        rl.addView(RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = remoteAdapter
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        remotePage.attachLists(rl)

        tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4))
        }
        tabRemote = TextView(this).apply {
            text = "الريموت"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(24), dp(6), dp(24), dp(6)); setOnClickListener { pager.currentItem = 0 }
        }
        tabView = TextView(this).apply {
            text = "المشاهدة"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(24), dp(6), dp(24), dp(6)); setOnClickListener { pager.currentItem = 1 }
        }
        fun tabOf(label: String, idx: Int): TextView = TextView(this).apply {
            text = label; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(6), dp(16), dp(6))
            setOnClickListener { pager.currentItem = idx }
        }
        tabViews.add(tabRemote)
        tabViews.add(tabView)
        tabViews.add(tabOf("IPTV", 2))
        tabViews.add(tabOf("التفعيل", 3))
        tabViews.add(tabOf("ريموتات", 4))
        for (t in tabViews) tabs.addView(t)
        val tabScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs, FrameLayout.LayoutParams(WRAP, WRAP))
        }

        iptvPage = IptvPage(this, store, { name, url -> playLink(name, url) }, { pickIptv.launch(arrayOf("*/*")) })
        activationPage = ActivationPage(this)
        remotesPage = buildRemotesPage()
        pager = SimplePager(this, listOf(remotePage, root, iptvPage, activationPage, remotesPage))
        pager.onPageChanged = { pos -> onPageChanged(pos) }

        val all = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            keepScreenOn = true
        }
        all.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))
        all.addView(tabScroll, LinearLayout.LayoutParams(MATCH, WRAP))
        all.addView(pager, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(all)
        selectTab(0)

        val last = store.lastIdx
        current = allChannels().firstOrNull { it.idx == last } ?: store.channels.firstOrNull()
        refreshList()
        applyOrientationForPage()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (locked) toast("الشاشة مقفلة: اضغط مطولاً على 🔒 لفتحها")
                else if (currentPage == 1) pager.currentItem = 0
                else if (fullscreen) toggleFullscreen() else confirmExit()
            }
        })
    }

    override fun onStart() {
        super.onStart()
        val lic = License.check(this)
        licState = lic
        expiredMode = !lic.active
        if (!lic.active) toast("الاشتراك انتهى — التفعيل من تاب الاشتراك، والقناة الحالية شغالة")
        else if (lic.kind == "trial") toast("تجربة مجانية: " + License.remaining(lic))
        started = true
        viewerOpened = true
        watchHandler.removeCallbacks(rxWatch)
        watchHandler.postDelayed(rxWatch, 60_000)
        videoTarget = -1
        useVideoSurface(if (fullscreen) 0 else 1)
        bindLan()
        ensureStreamPort()
        refreshTvInfo()
        if (!startupDone) {
            startupDone = true
            startupFlow()
        } else {
            checkReceiverOnStart()
            syncCurrentFromReceiver()
            if (!scanning) current?.let { play(it) }
        }
    }

    override fun onStop() {
        super.onStop()
        started = false
        watchHandler.removeCallbacks(rxWatch)
        audioTap.stop()
        stopPlayback()
        player.detachViews()
        videoTarget = -1
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) ReceiverApi.logoutShared()
        unbindLan()
        player.release()
        libVLC.release()
    }

    /** الخروج من التطبيق أثناء التشغيل: يكمل في نافذة عائمة صغيرة (صورة داخل صورة). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (started && !stopped && Build.VERSION.SDK_INT >= 26) {
            try {
                val b = android.app.PictureInPictureParams.Builder()
                b.setAspectRatio(android.util.Rational(16, 9))
                enterPictureInPictureMode(b.build())
            } catch (e: Exception) { }
        }
    }

    override fun onPictureInPictureModeChanged(isIn: Boolean, c: Configuration) {
        super.onPictureInPictureModeChanged(isIn, c)
        header.visibility = if (isIn) View.GONE else View.VISIBLE
        tabs.visibility = if (isIn) View.GONE else View.VISIBLE
        if (isIn) {
            topBar.visibility = View.GONE
            lockBadge.visibility = View.GONE
            sidePanel.visibility = View.GONE
            panelMode = -1
        } else {
            applyOrientationForPage()
        }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (currentPage == 1 && !fullscreen) enterVideoFullscreen(false)
        useVideoSurface(if (currentPage == 1) 0 else 1)
    }

    // ───── التشغيل ─────

    private fun allChannels(): List<Channel> = listOf(Channel(0, allReceiverName)) + store.channels

    private fun favKey(c: Channel) = if (c.radio) "r${c.id}" else if (c.id >= 0) "i${c.id}" else "x${c.idx}"
    private fun favMask(c: Channel): Int = favs[favKey(c)] ?: 0

    private fun catOk(c: Channel): Boolean {
        if (catFilter == -1 || c.idx == 0) return true
        if (catFilter == 8) return c.radio
        val m = favMask(c)
        return if (catFilter == 9) ((m shr 6) and 1) == 1 else (((m shr catFilter) and 1) == 1)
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

    private fun isFav(c: Channel): Boolean = ((favMask(c) shr 6) and 1) == 1

    private fun toggleFav(c: Channel) {
        val k = favKey(c)
        val m = favs[k] ?: 0
        val now = m xor (1 shl 6)
        if (now == 0) favs.remove(k) else favs[k] = now
        store.saveFavs(favs)
        refreshList()
        toast(if (((now shr 6) and 1) == 1) "أُضيفت للمفضلة ★" else "أُزيلت من المفضلة")
    }

    private fun editCats(c: Channel) {
        var mask = favMask(c)
        val labels = Array(catOrder.size) { "${catIcons[catOrder[it]]} ${catNames[catOrder[it]]}" }
        val checked = BooleanArray(catOrder.size) { ((mask shr catOrder[it]) and 1) == 1 }
        AlertDialog.Builder(this)
            .setTitle(c.name.trim())
            .setMultiChoiceItems(labels, checked) { _, which, on ->
                val bit = catOrder[which]
                mask = if (on) mask or (1 shl bit) else mask and (1 shl bit).inv()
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

    private fun normAr(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            when {
                ch == 'ـ' || ch in 'ً'..'ٟ' -> {}
                ch == 'أ' || ch == 'إ' || ch == 'آ' -> sb.append('ا')
                ch == 'ة' -> sb.append('ه')
                ch == 'ى' -> sb.append('ي')
                ch.isLetterOrDigit() -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private val relKeys = listOf(
        "قران", "مكه", "المدينه", "الحرم", "اسلام", "السنه", "اقرا", "الرحمه", "وصال", "صفا", "المجد", "اذان",
        "ازهر", "الله", "محمد", "دينيه", "quran", "makkah", "mecca", "madina", "islam", "sunna", "iqra", "azhar",
        "hadith", "kaaba", "resala", "risala"
    )

    /** يضع تصنيف «دينية» على القنوات التي يدل اسمها على ذلك (يمكنك تعديله يدوياً بالضغط المطوّل). */
    private fun autoTagReligious(): Int {
        var n = 0
        for (c in store.channels) {
            if (c.radio && false) continue
            val nm = normAr(c.name)
            if (relKeys.any { nm.contains(it) }) {
                val k = favKey(c)
                val m = favs[k] ?: 0
                if ((m shr 5) and 1 == 0) { favs[k] = m or (1 shl 5); n++ }
            }
        }
        store.saveFavs(favs)
        refreshList()
        return n
    }

    private fun items(): List<Channel> = allChannels().filter { c ->
        (filter.isBlank() || c.name.contains(filter, true) || c.idx.toString() == filter.trim()) &&
            !(store.hideHeavy && store.isHeavy(c.idx, rates)) &&
            (!sameTpOnly || tvTp < 0 || c.idx == 0 || c.tp == tvTp) &&
            catOk(c)
    }

    private fun refreshList() {
        val src = items()
        val shown = when (panelMode) {
            1 -> src.filter { it.radio }
            0 -> src.filter { !it.radio || it.idx == 0 }
            2 -> store.iptvList.withIndex()
                .map { (i, c) -> Channel(200000 + i, c.name, -1, -1, -1, false, c.link) }
                .filter { filter.isBlank() || it.name.contains(filter, true) }
            else -> src
        }
        adapter.submit(shown, rates, store.thresholdKbps, current?.idx ?: -1)
        if (::panelAdapter.isInitialized) panelAdapter.submit(shown, rates, store.thresholdKbps, current?.idx ?: -1)
        if (::remoteAdapter.isInitialized) {
            val r = if (remoteListMode == 1) src.filter { it.radio } else src.filter { !it.radio }
            remoteAdapter.submit(r, rates, store.thresholdKbps, current?.idx ?: -1)
        }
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

    private fun importRadio(silent: Boolean = false) {
        if (!silent) toast("جارٍ تحويل الرسيفر لوضع الراديو… قد تتغير شاشة التلفاز لحظات")
        val resume = started && !stopped
        if (resume) runOnUiThread { stopPlayback() }
        thread {
            val dbg = StringBuilder()
            val list = try { ReceiverApi.shared(this).fetchRadio(dbg) } catch (e: Exception) { dbg.append(e.javaClass.simpleName); emptyList() }
            runOnUiThread {
                if (list.isEmpty()) {
                    if (silent) return@runOnUiThread
                    copyText(dbg.toString())
                    AlertDialog.Builder(this).setTitle("تعذّر جلب الراديو")
                        .setMessage("تم نسخ التفاصيل، الصقها في المحادثة.\n\n" + dbg.toString().take(400))
                        .setPositiveButton("حسناً", null).show()
                } else {
                    val seen = HashSet<String>()
                    val radios = ArrayList<Channel>()
                    for (c in list) {
                        val nm = c.name.trim().replace(Regex("\\s+"), " ")
                        if (!seen.add("n" + nm.lowercase())) continue
                        radios.add(Channel(100000 + radios.size + 1, nm, c.id, c.handle, c.tp, true))
                    }
                    store.channels = store.channels.filter { !it.radio } + radios
                    refreshList()
                    toast("تم جلب " + radios.size + " محطة راديو")
                    if (resume) current?.let { play(it) }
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
                    if (!scanning) current?.let { play(it) }
                }
                return@thread
            }
            runOnUiThread { refreshTvInfo(); remotePage.refreshNow() }
            if (!store.imported || !store.satsLoaded) importFromReceiver(true)
            Thread.sleep(1200)
            if (store.channels.none { it.radio }) importRadio(true)
            runOnUiThread { syncCurrentFromReceiver() }
        }
    }

    private fun onPageChanged(pos: Int) {
        if (pos == 1 && expiredMode) {
            toast("الاشتراك انتهى — فعّل لمتابعة المشاهدة")
            startActivity(Intent(this, ActivationActivity::class.java))
            pager.currentItem = 0
            return
        }
        if (pos == 1 && licState?.viewing == false) {
            toast("خطتك الحالية بدون المشاهدة. للترقية راسل المطوّر عبر واتساب 💬")
            pager.currentItem = 0
            return
        }
        currentPage = pos
        if (pos == 3) activationPage.refresh()
        selectTab(pos)
        refreshHeader()
        if (pos == 1) {
            viewerOpened = true
            if (stopped && started && !userPaused) current?.let { startStream(it) }
        } else {
            remotePage.refreshNow()
        }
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
    }

    /** تبويب الريموتات الإضافية: كل واحد يفتح شاشته. */
    private fun buildRemotesPage(): ScrollView {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(14), dp(16), dp(24))
        }
        col.addView(TextView(this).apply {
            text = "الريموتات الإضافية"; textSize = 18f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        })
        fun item(label: String, hint: String, run: () -> Unit) {
            col.addView(TextView(this).apply {
                text = label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.RIGHT
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = UiKit.keyBg(this@MainActivity, Color.parseColor("#232538"), Color.parseColor("#FF9800"), false, 30)
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
            col.addView(TextView(this).apply {
                text = hint; textSize = 11f; setTextColor(Color.GRAY); gravity = Gravity.RIGHT
                setPadding(dp(12), dp(2), dp(12), 0)
            }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        item("ريموت Qmax GX6605", "ريموت الرسيفر البديل عبر الشبكة، مع تعليم الأزرار") {
            startActivity(Intent(this, GmRemoteActivity::class.java))
        }
        item("ريموت Google TV", "اقتران بالتلفاز والتحكم فيه من الهاتف") {
            startActivity(Intent(this, TvRemoteActivity::class.java))
        }
        item("ذراع الألعاب", "ذراع افتراضي بعصوين وأزرار وزنادين") {
            startActivity(Intent(this, GamepadActivity::class.java))
        }
        item("ضبط الطبق", "قياس جودة البث بالصفير") {
            startActivity(Intent(this, SignalActivity::class.java).putExtra("idx", current?.idx ?: 0))
        }
        item("مشاركة صور وفيديو", "إرسال الملفات إلى أجهزة DLNA") {
            startActivity(Intent(this, MediaShareActivity::class.java))
        }
        item("تشخيص الرسيفر", "نسخ تفاصيل الاتصال عند طلب الدعم") {
            startActivity(Intent(this, DiagActivity::class.java))
        }
        item("طريقة التشغيل", "شرح كل جزء في التطبيق") {
            startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "help"))
        }
        item("عن البرنامج والمطوّر", "SATipMAS والإصدار والمطوّر") {
            startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "about"))
        }
        return ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(col)
        }
    }

    /** تشغيل رابط IPTV في المشغل المدمج. */
    private fun playLink(name: String, url: String) {
        userPaused = false
        val ch = Channel(300000 + (name.hashCode() and 0xFFFF), name, -1, -1, -1, false, url)
        pager.currentItem = 1
        play(ch)
    }

    private fun checkReceiverOnStart() {
        thread { if (!Discovery.reachable(store.host, store.webPort)) autoDiscover(true) }
    }

    /**
     * بورت البث: بعض الرسيفرات لا تفتح 9891 أصلاً وتخدم /live على بورت الصفحة نفسه.
     * نجرّب البورت المضبوط أولاً، ولو مش شغال نجرب بورت الصفحة ثم 80 — مرة واحدة في الجلسة.
     */
    @Volatile private var streamPortOk = false

    private fun ensureStreamPort() {
        if (streamPortOk) return
        thread {
            if (Discovery.reachable(store.host, store.streamPort, 900)) { streamPortOk = true; return@thread }
            for (p in listOf(store.webPort, 80)) {
                if (p == store.streamPort) continue
                if (streamProbe(store.host, p)) {
                    store.streamPort = p
                    streamPortOk = true
                    runOnUiThread {
                        toast("بث الرسيفر يعمل على البورت $p")
                        if (started && !stopped) current?.let { startStream(it, true) }
                    }
                    return@thread
                }
            }
        }
    }

    private fun streamProbe(host: String, port: Int): Boolean {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL("http://$host:$port/live/1").openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 1500
            cn.readTimeout = 1500
            cn.instanceFollowRedirects = false
            cn.responseCode in 200..399
        } catch (e: Exception) {
            false
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    // ───── شبكة الواي فاي المحلية ─────

    private var boundNetwork: android.net.Network? = null
    private var lanCallback: android.net.ConnectivityManager.NetworkCallback? = null

    private fun isPrivateHost(h: String): Boolean {
        val x = h.trim()
        return x.startsWith("192.168.") || x.startsWith("10.") || x == "127.0.0.1" ||
            (x.startsWith("172.") && (x.split(".").getOrNull(1)?.toIntOrNull() ?: 0) in 16..31)
    }

    /**
     * لو الواي فاي متصل بشبكة محلية بدون إنترنت، أندرويد بيخلّي بيانات الموبايل هي الشبكة الافتراضية
     * فالطلبات للرسيفر على 192.168.x تخرج على الخلية وما توصلش. نربط العملية بشبكة الواي فاي.
     */
    private fun bindLan() {
        if (lanCallback != null || !isPrivateHost(store.host)) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val req = android.net.NetworkRequest.Builder()
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            val cb = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    boundNetwork = network
                    try { cm.bindProcessToNetwork(network) } catch (e: Exception) { }
                }

                override fun onLost(network: android.net.Network) {
                    if (boundNetwork == network) {
                        boundNetwork = null
                        try { cm.bindProcessToNetwork(null) } catch (e: Exception) { }
                    }
                }
            }
            lanCallback = cb
            cm.requestNetwork(req, cb)
        } catch (e: Exception) {
        }
    }

    private fun unbindLan() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            lanCallback?.let { cm.unregisterNetworkCallback(it) }
            cm.bindProcessToNetwork(null)
        } catch (e: Exception) {
        }
        lanCallback = null
        boundNetwork = null
    }

    /** حراسة العنوان: كل دقيقة نتأكد أن الرسيفر ما زال على نفس الآيبي، وإلا نتبعه. */
    private val watchHandler = Handler(Looper.getMainLooper())
    private val rxWatch = object : Runnable {
        override fun run() {
            if (!started) return
            thread { if (!Discovery.reachable(store.host, store.webPort, 900)) recoverHost() }
            watchHandler.postDelayed(this, 120_000)
        }
    }

    private fun refreshTvInfo() {
        thread {
            val cur = ReceiverApi.shared(this).currentChannel()
            runOnUiThread { updateHeader(cur) }
        }
    }

    private fun showMenu() {
        val labels = arrayOf(
            "الريموت", "المشاهدة", "الإعدادات", "ريموت Qmax GX6605", "ريموت Google TV", "ذراع الألعاب",
            "ضبط الطبق", "مشاركة صور وفيديو", "تشخيص الرسيفر", "الاشتراك والتفعيل", "طريقة التشغيل",
            "عن البرنامج والمطوّر", "خروج"
        )
        AlertDialog.Builder(this)
            .setTitle("SatLiveMas")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> pager.currentItem = 0
                    1 -> pager.currentItem = 1
                    2 -> showSettings()
                    3 -> startActivity(Intent(this, GmRemoteActivity::class.java))
                    4 -> startActivity(Intent(this, TvRemoteActivity::class.java))
                    5 -> startActivity(Intent(this, GamepadActivity::class.java))
                    6 -> startActivity(Intent(this, SignalActivity::class.java).putExtra("idx", current?.idx ?: 0))
                    7 -> startActivity(Intent(this, MediaShareActivity::class.java))
                    8 -> startActivity(Intent(this, DiagActivity::class.java))
                    9 -> startActivity(Intent(this, ActivationActivity::class.java))
                    10 -> startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "help"))
                    11 -> startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "about"))
                    12 -> confirmExit()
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
    private var radioMode = false

    private fun play(ch: Channel, userPick: Boolean = false) {
        if (userPick && expiredMode) {
            toast("الاشتراك انتهى — فعّل لتغيير القناة")
            startActivity(Intent(this, ActivationActivity::class.java))
            return
        }
        if (userPick) userPaused = false
        if (userPick && ch.idx != 0 && ch.link.isEmpty()) {
            if (ch.radio) {
                if (!store.syncReceiver) { toast("محطات الراديو تحتاج وضع «مع التلفاز»"); return }
                val token = ++switchToken
                current = ch
                store.lastIdx = ch.idx
                playName = ch.name.trim()
                refreshHeader()
                adapter.setCurrent(ch.idx)
                rxExec.execute {
                    val api = ReceiverApi.shared(this)
                    if (!radioMode) { api.key("tv_radio"); try { Thread.sleep(900) } catch (e: Exception) { } }
                    radioMode = true
                    api.sendChannelNumber(ch.idx - 100000, store.okAfterDigits) { token != switchToken }
                    try { Thread.sleep(1800) } catch (e: Exception) { }
                    if (token == switchToken) runOnUiThread { startStream(ch); remotePage.refreshNow() }
                }
                return
            }
            if (store.syncReceiver) {
                val token = ++switchToken
                rxExec.execute {
                    val api = ReceiverApi.shared(this)
                    if (radioMode) { api.key("tv_radio"); radioMode = false; try { Thread.sleep(900) } catch (e: Exception) { } }
                    val ok = api.sendChannelNumber(ch.idx, store.okAfterDigits) { token != switchToken }
                    if (ok && ch.tp >= 0) runOnUiThread { tvTp = ch.tp; refreshList() }
                    if (ok) { try { Thread.sleep(2500) } catch (e: Exception) { }; runOnUiThread { remotePage.refreshNow() } }
                }
            } else if (ch.tp >= 0 && tvTp >= 0 && ch.tp != tvTp) {
                toast("هذه القناة على تردد مختلف عن قناة التلفاز، قد تتأثر أو لا تعمل")
            }
        }
        startStream(ch, userPick)
    }

    private var playingUrl = ""

    private fun startStream(ch: Channel, force: Boolean = false) {
        if (!viewerOpened || userPaused) return
        if (licState?.viewing == false) return
        val src = if (ch.link.isNotEmpty()) ch.link else store.url(if (ch.radio) 0 else ch.idx)
        if (!force && !stopped && src == playingUrl) return
        handler.removeCallbacksAndMessages(null)
        current = ch
        store.lastIdx = ch.idx
        stopped = false
        nowPlaying.text = ch.name
        playName = ch.name.trim()
        refreshHeader()
        val ms = store.bufferFor(ch.idx, rates)
        playingUrl = src
        val m = Media(libVLC, Uri.parse(src))
        m.setHWDecoderEnabled(!store.swDecode, false)
        for (o in PlaybackOptions.forUrl(src, ms, store.liveMs, store.clockFix)) m.addOption(o)
        player.setMedia(m)
        m.release()
        player.play()
        spinner.visibility = View.VISIBLE
        updatePlayButtons()
        adapter.setCurrent(ch.idx)
        updateRadioScreen()
    }

    private fun stopPlayback() {
        stopped = true
        playingUrl = ""
        bufferingSince = 0L
        updateRadioScreen()
        handler.removeCallbacksAndMessages(null)
        player.stop()
        updatePlayButtons()
    }

    private val fadeRunnable = Runnable { btnPlay.animate().alpha(0f).setDuration(350).start() }

    private fun playBaseAlpha() = 0f

    /** يعرض أيقونة الحالة (⏸/▶) لحظياً في منتصف الفيديو بعد النقر المزدوج. */
    private fun revealPlay() {
        btnPlay.animate().cancel()
        btnPlay.text = if (stopped) "⏸" else "▶"
        btnPlay.alpha = 0.9f
        window.decorView.removeCallbacks(fadeRunnable)
        window.decorView.postDelayed(fadeRunnable, 700)
    }

    private fun updatePlayButtons() {
        btnPlayPanel.text = if (stopped) "▶ تشغيل" else "⏹ إيقاف"
        if (::icoPlay.isInitialized) icoPlay.text = if (stopped) "▶" else "⏸"
        if (::remotePage.isInitialized) remotePage.setMiniPlaying(!stopped)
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
            MediaPlayer.Event.Buffering -> {
                spinner.visibility = if (buffering < 100f) View.VISIBLE else View.GONE
                if (buffering < 100f) {
                    if (bufferingSince == 0L) {
                        bufferingSince = System.currentTimeMillis()
                        handler.postDelayed(stallCheck, 12_000)
                    }
                } else {
                    bufferingSince = 0L
                }
            }
            MediaPlayer.Event.Playing -> { spinner.visibility = View.GONE; errorCount = 0; bufferingSince = 0L }
            MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached -> {
                if (!stopped) {
                    spinner.visibility = View.VISIBLE
                    errorCount++
                    if (errorCount == 3 && store.bufferMs < 8000) {
                        store.bufferMs = store.bufferMs + 1000
                        toast("القناة متعثرة: زوّدت الكاشينج لـ${store.bufferMs} مللي")
                    }
                    if (errorCount >= 5 && !store.swDecode) {
                        store.swDecode = true
                        toast("فك الترميز بقى برمجياً للقناة دي")
                    }
                    if (errorCount <= 2) recoverHost()
                    val wait = if (errorCount <= 2) 2500L else 10000L
                    handler.postDelayed({ current?.let { play(it) } }, wait)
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
        showControls()
        pager.isUserInputEnabled = false
        remotePage.visibility = View.GONE
        setBars(false)
        if (forceLandscape) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        btnPlay.alpha = playBaseAlpha()
        useVideoSurface(0)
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
        showControls()
        pager.isUserInputEnabled = true
        remotePage.visibility = View.VISIBLE
        setBars(true)
        btnPlay.alpha = playBaseAlpha()
        useVideoSurface(1)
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

    private val hideControls = Runnable { setControls(false) }
    private val hudHide = Runnable { hud.animate().alpha(0f).setDuration(250).start() }

    private fun showHud(t: String) {
        hud.text = t
        hud.animate().cancel()
        hud.alpha = 1f
        window.decorView.removeCallbacks(hudHide)
        window.decorView.postDelayed(hudHide, 800)
    }

    private val hideTop = Runnable { if (topBar.visibility == View.VISIBLE) topBar.visibility = View.GONE }

    private fun setControls(show: Boolean) {
        val rest = show && !locked
        topBar.visibility = if (rest) View.VISIBLE else View.GONE
        topBar.alpha = 1f
        lockBadge.visibility = if (locked) View.VISIBLE else View.GONE
        btnLock.visibility = View.GONE
        btnFull.visibility = View.GONE
        btnAspect.visibility = View.GONE
        btnPrevOv.visibility = View.GONE
        btnNextOv.visibility = View.GONE
    }

    private fun showTopBar() {
        if (locked) { lockBadge.visibility = View.VISIBLE; return }
        topBar.visibility = View.VISIBLE
        topBar.alpha = 1f
        window.decorView.removeCallbacks(hideTop)
        window.decorView.postDelayed(hideTop, 3000)
    }

    private fun showControls() {
        setControls(true)
        window.decorView.removeCallbacks(hideTop)
        window.decorView.postDelayed(hideTop, 3000)
    }

    private fun setLocked(v: Boolean) {
        locked = v
        icoLock.text = if (v) "🔒" else "🔓"
        pager.isUserInputEnabled = !v && !fullscreen
        if (v) { topBar.visibility = View.GONE; lockBadge.visibility = View.VISIBLE }
        else { lockBadge.visibility = View.GONE; showControls() }
        toast(if (v) "تم قفل لمس الشاشة" else "تم فتح القفل")
    }

    private fun currentBrightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0f) return b
        return try {
            android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (e: Exception) { 0.5f }
    }

    private fun setBrightness(v: Float) {
        val at = window.attributes
        at.screenBrightness = v
        window.attributes = at
    }

    /** إيماءات الفيديو: سحب رأسي يمين=الصوت ويسار=السطوع، نقر مزدوج=تشغيل/إيقاف، نقرة=إظهار الأزرار. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val gd = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean { gestureMode = 0; return true }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { showControls(); return true }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (locked) { showControls(); return true }
                videoBox.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                togglePlay()
                revealPlay()
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (locked || e1 == null) return false
                if (gestureMode == 0) {
                    val ay = abs(e2.y - e1.y)
                    if (ay > dp(14) && ay > abs(e2.x - e1.x) * 1.5f) {
                        gestureMode = if (e1.x > videoBox.width / 2f) 1 else 2
                        if (gestureMode == 1) startVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        else startBright = currentBrightness()
                    } else {
                        return false
                    }
                }
                val frac = (e1.y - e2.y) / videoBox.height.toFloat()
                if (gestureMode == 1) {
                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val v = (startVol + frac * max * 1.4f).roundToInt().coerceIn(0, max)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                    showHud("🔊 " + (v * 100 / max) + "%")
                } else {
                    val bb = (startBright + frac * 1.4f).coerceIn(0.02f, 1f)
                    setBrightness(bb)
                    showHud("☀ " + (bb * 100).toInt() + "%")
                }
                return true
            }
        })
        videoBox.setOnTouchListener { _, ev -> gd.onTouchEvent(ev); true }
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

    private val bufRestart = Runnable { if (started) current?.let { startStream(it, true) } }

    private fun scheduleBufferRestart() {
        window.decorView.removeCallbacks(bufRestart)
        window.decorView.postDelayed(bufRestart, 800)
    }

    private fun updateBufLabel() {
        val total = (store.bufferMs + store.bufBoost * 1000) / 1000.0
        btnBuf.text = "بفر +١ث   (${store.bufBoost}/10 • ${String.format(Locale.US, "%.1f", total)}ث)"
        if (::icoBuf.isInitialized) icoBuf.text = "⏱" + store.bufBoost
    }

    private fun bumpBuffer() {
        if (store.bufBoost >= 10) {
            resetBuffer()
            toast("تصفير البفر بعد ١٠ ضغطات")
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
        if (currentPage != 1) {
            if (fullscreen) exitVideoFullscreen()
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            useVideoSurface(1)
            return
        }
        if (store.orientMode == 2) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            if (fullscreen) exitVideoFullscreen()
        } else if (!fullscreen) {
            enterVideoFullscreen(true)
        }
        useVideoSurface(0)
    }

    private fun refreshPlayerPanel() {
        if (!::cacheLbl.isInitialized) return
        cacheLbl.text = "الكاشينج: ${store.bufferMs} مللي"
        liveLbl.text = "تأخير البث: ${store.liveMs} مللي"
        clockLbl.text = if (store.clockFix) "✓ إصلاح التوقيت" else "إصلاح التوقيت"
        decodeLbl.text = if (store.swDecode) "فك الترميز: برمجي" else "فك الترميز: هاردوير"
    }

    /** شاشة الراديو تظهر لما تكون القناة الشغالة محطة راديو. */
    private fun updateRadioScreen() {
        val show = !stopped && current?.radio == true
        radioScreen.visibility = if (show) View.VISIBLE else View.GONE
        if (show) radioName.text = current?.name?.trim().orEmpty()
        if (show) {
            if (AudioTap.hasPermission(this)) {
                radioMicHint.visibility = View.GONE
                audioTap.start()
            } else {
                radioMicHint.visibility = View.VISIBLE
                if (!micAsked) {
                    micAsked = true
                    askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            }
        } else {
            audioTap.stop()
            radioMicHint.visibility = View.GONE
        }
    }

    /** ينقل صورة المشغل بين نافذة المشاهدة الكبيرة والنافذة الصغيرة (0 كبيرة، 1 صغيرة). */
    private fun useVideoSurface(target: Int) {
        if (videoTarget == target) return
        videoTarget = target
        if (!started) return
        try { player.detachViews() } catch (e: Exception) { }
        val v = if (target == 1) vlcMini else vlcLayout
        try { player.attachViews(v, null, false, false); applyScale() } catch (e: Exception) { }
    }

    /** فتح/غلق اللوحة الجانبية: 0 قنوات الرسيفر، 1 محطات الراديو. */
    private fun togglePanel(mode: Int) {
        if (sidePanel.visibility == View.VISIBLE && panelMode == mode) {
            sidePanel.visibility = View.GONE
            panelMode = -1
            refreshList()
            return
        }
        panelMode = mode
        sideTitle.text = when (mode) {
            1 -> "محطات الراديو"
            2 -> "قنوات IPTV"
            else -> "قنوات الرسيفر"
        }
        catFilter = if (mode == 1) 8 else -1
        if (mode == 2 && store.iptvList.isEmpty()) {
            toast("لا توجد قنوات IPTV — أضفها من تاب IPTV")
        }
        updateChips()
        refreshList()
        sidePanel.visibility = View.VISIBLE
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
        val cbOk = CheckBox(this).apply { text = "إرسال OK بعد رقم القناة"; isChecked = store.okAfterDigits }
        ll.addView(cbOk)
        val cbSw = CheckBox(this).apply { text = "فك الترميز برمجياً (جرّبه إذا تقطعت الصورة)"; isChecked = store.swDecode }
        ll.addView(cbSw)
        val cbClk = CheckBox(this).apply { text = "تحسين مزامنة الساعة (يساعد أحياناً في التقطيع)"; isChecked = store.clockFix }
        ll.addView(cbClk)
        ll.addView(MaterialButton(this).apply {
            text = "جلب محطات الراديو (تجريبي)"
            setOnClickListener { settingsDialog?.dismiss(); importRadio() }
        })
        ll.addView(MaterialButton(this).apply {
            text = "تصنيف القنوات الدينية تلقائياً"
            setOnClickListener { settingsDialog?.dismiss(); toast("تم تصنيف " + autoTagReligious() + " قناة") }
        })
        ll.addView(MaterialButton(this).apply {
            text = "بحث تلقائي عن الرسيفر"
            setOnClickListener { settingsDialog?.dismiss(); toast("جارٍ البحث…"); autoDiscover(false) }
        })
        ll.addView(MaterialButton(this).apply {
            text = "فحص جودة القنوات (ثانية لكل قناة)"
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
        ll.addView(MaterialButton(this).apply {
            text = "⏻ إغلاق البرنامج"
            setBackgroundColor(Color.parseColor("#B71C1C"))
            setTextColor(Color.WHITE)
            setOnClickListener { settingsDialog?.dismiss(); confirmExit() }
        })
        settingsDialog = AlertDialog.Builder(this)
            .setTitle("الإعدادات")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("حفظ") { _, _ ->
                store.host = fHost.text.toString()
                store.streamPort = fSp.text.toString().toIntOrNull() ?: 9891
                store.webPort = fWp.text.toString().toIntOrNull() ?: 9890
                store.user = fUser.text.toString()
                store.pass = fPass.text.toString()
                store.bufferMs = (fBuf.text.toString().toIntOrNull() ?: 1500).coerceIn(300, 20000)
                store.thresholdKbps = fThr.text.toString().toIntOrNull() ?: 3500
                updateBufLabel()
                store.hideHeavy = cb.isChecked
                store.webHttps = cbHttps.isChecked
                store.useIds = cbIds.isChecked
                store.syncReceiver = cbSync.isChecked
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
            val list = try {
                api.fetchChannels({ n -> if (dlg != null) runOnUiThread { dlg.setMessage("تمت قراءة $n قناة…") } }, dbg, sats)
            } catch (e: Exception) {
                dbg.append(e.javaClass.simpleName + ": " + (e.message ?: ""))
                emptyList()
            }
            runOnUiThread {
                if (dlg != null && dlg.isShowing) dlg.dismiss()
                if (list.isEmpty()) {
                    if (silent) {
                        toast("تعذّر جلب القنوات تلقائياً، جرّبها من الإعدادات")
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
                    val seen = HashSet<String>()
                    val clean = ArrayList<Channel>()
                    for (c in list) {
                        val nm = c.name.trim().replace(Regex("\\s+"), " ")
                        val k = if (c.id >= 0) "i" + c.id else "n" + nm.lowercase()
                        if (!seen.add(k)) continue
                        clean.add(Channel(if (store.useIds && c.id >= 0) c.id else c.pos, nm, c.id, c.handle, c.tp))
                    }
                    store.channels = clean + store.channels.filter { it.radio }
                    store.imported = true
                    store.saveSatNames(sats)
                    if (!store.relTagged) { autoTagReligious(); store.relTagged = true }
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
        store.channels = l
        refreshList()
        toast("تم استيراد ${l.size} قناة")
        if (started && !scanning) current?.let { play(it) }
    }

    // ───── فحص القنوات ─────

    private fun scanAll() {
        if (scanning) return
        val chs = items().filter { it.idx != 0 }
        AlertDialog.Builder(this)
            .setTitle("فحص القنوات")
            .setMessage("هجرّب كل قناة ثانية واحدة ويقيس معدل البث وانقطاعه، ويتوقف العرض أثناء الفحص (${chs.size} قناة ≈ ${(chs.size + 59) / 60} دقيقة). القنوات الأعلى من الحد المحدد تتعلّم بتحذير ويزيد لها البفر تلقائياً.")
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
            while (System.nanoTime() - t0 < 1_000_000_000L) {
                val n = ins.read(buf)
                if (n < 0) break
                val now = System.nanoTime()
                if (first) { first = false; tStart = now; tLast = now; continue }
                if (now - tLast > maxGap) maxGap = now - tLast
                tLast = now
                total += n
            }
            val secs = (tLast - tStart) / 1e9
            if (first || secs < 0.35) Rate(-1, 0)
            else Rate((total * 8 / secs / 1000).toInt(), (maxGap / 1_000_000).toInt())
        } catch (e: Exception) {
            Rate(-1, 0)
        } finally {
            c?.disconnect()
        }
    }

    // ───── متابعة الرسيفر: آيبي جديد أو قناة جديدة ─────

    @Volatile private var recovering = false
    private var errorCount = 0
    private var bufferingSince = 0L

    /** لو الصورة قعدت بتفرّغ أكتر من ١٢ ثانية: نكبّر الكاشينج ونعيد التشغيل بدل ما تفضل واقفة. */
    private val stallCheck = object : Runnable {
        override fun run() {
            if (stopped) return
            if (bufferingSince > 0 && System.currentTimeMillis() - bufferingSince >= 12_000) {
                bufferingSince = 0L
                if (store.bufferMs < 8000) store.bufferMs = store.bufferMs + 1000
                current?.let { startStream(it, true) }
                return
            }
            handler.postDelayed(this, 4000)
        }
    }

    /** لو تغيّر آيبي الرسيفر: نبحث عنه من جديد، وكل روابط القنوات تتبع العنوان الجديد تلقائياً. */
    private var lastRecoverAt = 0L

    private fun recoverHost() {
        if (recovering) return
        val now = System.currentTimeMillis()
        if (now - lastRecoverAt < 120_000L) return
        lastRecoverAt = now
        recovering = true
        thread {
            try {
                if (!Discovery.reachable(store.host, store.webPort)) {
                    val f = Discovery.find(this, store.webPort)
                    if (f != null && (f.host != store.host || f.port != store.webPort)) {
                        store.host = f.host
                        store.webPort = f.port
                        streamPortOk = false
                        ReceiverApi.reset()
                        runOnUiThread {
                            hdrSub.text = store.host
                            toast("تغيّر آيبي الرسيفر: " + f.host)
                        }
                    }
                }
            } catch (e: Exception) {
            } finally {
                recovering = false
            }
        }
    }

    /** يقرأ القناة التي يعرضها الرسيفر الآن ويشغّلها عند فتح التطبيق. */
    private fun syncCurrentFromReceiver() {
        thread {
            val cur = try { ReceiverApi.shared(this).currentChannel() } catch (e: Exception) { null }
            runOnUiThread {
                if (cur == null) {
                    if (current == null) current = allChannels().firstOrNull()
                    if (started && !scanning && !userPaused) current?.let { play(it) }
                    return@runOnUiThread
                }
                val nm = cur.name.trim().replace(Regex("\\s+"), " ")
                val hit = store.channels.firstOrNull {
                    !it.radio && ((it.id >= 0 && it.id == cur.id) || it.name.trim().replace(Regex("\\s+"), " ").equals(nm, true))
                }
                val pick = hit ?: current ?: allChannels().firstOrNull()
                if (pick != null) {
                    current = pick
                    store.lastIdx = pick.idx
                    adapter.setCurrent(pick.idx)
                    refreshHeader()
                    if (started && !scanning && !userPaused) play(pick)
                }
            }
        }
    }

    // ───── محوّل القائمة ─────

    inner class ChannelAdapter(private val compact: Boolean = false) : RecyclerView.Adapter<ChannelAdapter.VH>() {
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
                setPadding(dp(if (compact) 4 else 14), dp(if (compact) 7 else 13), dp(if (compact) 4 else 14), dp(if (compact) 7 else 13))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }
            val num = TextView(ctx).apply {
                setTextColor(Color.parseColor("#FFB74D")); textSize = if (compact) 11f else 14f
                gravity = Gravity.CENTER
            }
            val name = TextView(ctx).apply {
                setTextColor(Color.WHITE); textSize = if (compact) 12f else 16f
                if (compact) { gravity = Gravity.RIGHT; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            }
            val tags = TextView(ctx).apply { textSize = if (compact) 10f else 13f; setPadding(dp(4), 0, dp(6), 0) }
            val rate = TextView(ctx).apply { textSize = if (compact) 10f else 12f }
            row.addView(num, LinearLayout.LayoutParams(dp(if (compact) 26 else 36), WRAP))
            row.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(tags, LinearLayout.LayoutParams(WRAP, WRAP))
            row.addView(rate, LinearLayout.LayoutParams(WRAP, WRAP))
            return VH(row, num, name, tags, rate)
        }

        override fun getItemCount() = data.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val c = data[pos]
            h.num.text = if (c.idx == 0) "●" else if (c.radio) "📻" else c.idx.toString()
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
            val isCur = c.idx == cur
            val outline = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (isCur) Color.argb(51, 255, 152, 0) else Color.TRANSPARENT)
                if (isCur) setStroke(dp(2), Color.parseColor("#43A047"))
                else if (sameTp) setStroke(dp(2), Color.parseColor("#FDD835"))
            }
            h.row.background = outline
            val m = if (c.idx == 0) 0 else favMask(c)
            val sb = StringBuilder()
            if (((m shr 6) and 1) == 1) sb.append("★")
            for (k in catIcons.indices) if (((m shr k) and 1) == 1) sb.append(catIcons[k])
            h.tags.text = sb.toString()
            h.row.setOnClickListener { play(c, true) }
            h.row.setOnLongClickListener {
                if (c.idx == 0) return@setOnLongClickListener true
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(c.name.trim())
                    .setItems(arrayOf(
                        if (isFav(c)) "★ إزالة من المفضلة" else "★ أضف إلى المفضلة",
                        "🏷 تعديل التصنيفات"
                    )) { _, w -> if (w == 0) toggleFav(c) else editCats(c) }
                    .show()
                true
            }
        }
    }
}
