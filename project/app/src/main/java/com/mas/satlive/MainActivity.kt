package com.mas.satlive

import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.Manifest
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.util.Rational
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
import androidx.viewpager2.widget.ViewPager2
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

/**
 * أسماء القنوات بتيجي من الرسيفر وفيها كشيدة (U+0640) في أول الاسم وآخره،
 * وهي اللي بتخلي الاسم ما يدخلش في سطر واحد. بنشيلها من الطرفين مع أي فراغ زايد.
 */
fun cleanChannelName(s: String): String {
    val t = s.trim().trim { it == '\u0640' || it == ' ' || it == '\u00A0' || it == '\t' }
    return t.replace(Regex("\\s+"), " ").trim { it == '\u0640' || it == ' ' }
}

fun brandSpannable(): CharSequence {
    val s = android.text.SpannableString("SatLiveMas")
    s.setSpan(android.text.style.ForegroundColorSpan(Color.WHITE), 0, 3, 0)
    s.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#FF9800")), 3, 7, 0)
    s.setSpan(android.text.style.ForegroundColorSpan(Color.WHITE), 7, 10, 0)
    s.setSpan(android.text.style.StyleSpan(Typeface.BOLD_ITALIC), 0, 10, 0)
    return s
}

data class Channel(
    val idx: Int, val name: String, val id: Int = -1, val handle: Int = -1, val tp: Int = -1,
    val radio: Boolean = false
)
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
    /** دوران الصورة جوه مشغل الفيديو: 0 / 90 / 180 / 270. */
    var videoRot: Int
        get() = i("vrot", 0)
        set(v) { pi("vrot", ((v % 360) + 360) % 360) }

    /** حجم مشغل الفيديو: 0 أصغر مقاس، 1 كبير، 2 أفقي ملء الشاشة، 3 رأسي. */
    var videoStage: Int
        get() = i("vstage", 0).coerceIn(0, 3)
        set(v) {
            val x = v.coerceIn(0, 3)
            pi("vstage", x)
            pi("orient", when (x) { 2 -> 1; 3 -> 2; else -> 0 })
        }

    var orientMode: Int
        get() = i("orient", 1)
        set(v) { pi("orient", v) }
    var imported: Boolean
        get() = p.getBoolean("imported", false)
        set(v) { p.edit().putBoolean("imported", v).apply() }

    /** وضع الرسيفر كما نعرفه: 0 تلفزيون (الافتراضي)، 1 راديو. */
    var rxMode: Int
        get() = i("rxmode", 0)
        set(v) { pi("rxmode", v) }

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
            if (l.isNotEmpty()) return l
            // مفيش قنوات محفوظة: مفيش أي قناة وهمية. البديل الوحيد قناة واحدة
            // لكل نوع على البث الرئيسي (ip:port/live)، وبتظهر بس لما يكون الرسيفر معروف.
            if (host.isBlank()) return emptyList()
            return listOf(Channel(0, "البث الرئيسي"), Channel(0, "الراديو الرئيسي", radio = true))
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

    /** تأخير البث بالثواني: من ١ لـ ١٢، الافتراضي ٣. */
    var delaySec: Int
        get() = i("delaysec", 3).coerceIn(1, 12)
        set(v) { pi("delaysec", v.coerceIn(1, 12)) }

    fun bufferFor(idx: Int, m: Map<Int, Rate>): Int = delaySec * 1000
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
    /** سطح تاني لنافذة الريموت: كل سطح ثابت في مكانه، والمشغّل هو اللي يتربط باللي قدام. */
    private lateinit var vlcPreview: VLCVideoLayout
    private var boundLayout: VLCVideoLayout? = null
    private lateinit var videoBox: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var spinner: ProgressBar
    private lateinit var nowPlaying: TextView
    private lateinit var btnMute: TextView
    private lateinit var btnBuf: TextView
    private lateinit var btnPrevOv: TextView
    private lateinit var btnNextOv: TextView
    private lateinit var adapter: ChannelAdapter
    private lateinit var remoteAdapter: ChannelAdapter
    private lateinit var stripRow: LinearLayout
    private lateinit var toolRow: LinearLayout
    private val hideStripR = Runnable { if (::listOverlay.isInitialized) listOverlay.visibility = View.GONE }
    private lateinit var listOverlay: LinearLayout
    private var listKind = 0
    private var floatingMode = false
    private var liveNum = -1
    private var previewActive = false
    @Volatile private var tvFetching = false
    @Volatile private var radioFetching = false
    private var liveName = ""
    private lateinit var btnTp: TextView
    private lateinit var btnMode: TextView
    private lateinit var header: LinearLayout
    private lateinit var hdrSub: TextView
    private lateinit var tabs: LinearLayout
    private lateinit var tabRemote: TextView
    private lateinit var tabView: TextView
    private var tabViews: List<TextView> = emptyList()
    private var activationPanel: ActivationPanel? = null
    private lateinit var pager: ViewPager2
    private lateinit var remotePage: RemoteView
    private lateinit var btnOrient: TextView
    private var currentPage = 0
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
    private var controlsDlg: AlertDialog? = null
    private var licGate: License.Gate? = null
    private var pendingCapture = ""
    private val projMgr by lazy {
        getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    }
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) launchProjection()
        else { pendingCapture = ""; toast("التسجيل محتاج إذن الميكروفون") }
    }
    private val askProjection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val act = pendingCapture
        pendingCapture = ""
        if (res.resultCode == RESULT_OK && res.data != null && act.isNotEmpty()) {
            CaptureService.listener = { msg -> runOnUiThread { onCaptureMsg(msg) } }
            val i = Intent(this, CaptureService::class.java).setAction(act)
                .putExtra(CaptureService.EXTRA_CODE, res.resultCode)
                .putExtra(CaptureService.EXTRA_DATA, res.data)
            try { startForegroundService(i) } catch (e: Exception) { toast("تعذّر بدء الالتقاط") }
        } else {
            toast("من غير إذن التقاط الشاشة مش هينفع")
        }
    }
    /** منتهي الاشتراك: الصورة نافذة صغيرة نضيفة بدون أي زر عليها. */
    private var gateChrome = false
    private lateinit var gateNotice: TextView
    private var quickBarView: LinearLayout? = null
    private lateinit var lockChip: TextView
    private var locked = false
    private var tapCount = 0
    private var tapStart = 0L
    private var tapInMiddle = false
    private var gDownX = 0f
    private var gDownY = 0f
    private var gMoved = false
    private var gSwipe = 0          // 0 مفيش، 1 صوت، 2 سطوع
    private var gStartVol = 0
    private var gStartBright = -1f
    private lateinit var indicator: TextView
    private var topRightView: LinearLayout? = null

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

    private val pickFloatPhoto = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val ok = try {
                contentResolver.openInputStream(uri)?.use { ins ->
                    java.io.File(filesDir, "float_photo").outputStream().use { out -> ins.copyTo(out) }
                }
                true
            } catch (e: Exception) { false }
            toast(if (ok) "تم حفظ صورة الزر العائم" else "تعذّر حفظ الصورة")
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        rates = store.rates()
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
            text = "⛶"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            minWidth = dp(44); minHeight = dp(44)
            background = UiKit.grad(this@MainActivity, Color.parseColor("#E6101220"), Color.parseColor("#E6000000"), Color.parseColor("#99FFB74D"), false, 22)
            elevation = dp(4).toFloat()
            setOnClickListener { Clicks.tick(this@MainActivity); toggleVideoSize() }
        }
        val btnCtl = TextView(this).apply {
            text = "☰"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            minWidth = dp(44); minHeight = dp(44)
            background = UiKit.grad(this@MainActivity, Color.parseColor("#E6101220"), Color.parseColor("#E6000000"), Color.parseColor("#99FFB74D"), false, 22)
            elevation = dp(4).toFloat()
            setOnClickListener { Clicks.tick(this@MainActivity); showControls() }
        }
        val topRight = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topRight.addView(btnCtl)
        topRight.addView(btnFull)
        topRightView = topRight
        videoBox.addView(topRight, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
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
        gateNotice = TextView(this).apply {
            text = "انتهى الاشتراك • فعّل"; textSize = 11f
            setTextColor(Color.parseColor("#FFB74D"))
            setPadding(dp(8), dp(4), dp(8), dp(4))
            visibility = View.GONE
            setOnClickListener { Clicks.tick(this@MainActivity); pager.currentItem = 2 }
        }
        header.addView(gateNotice)
        header.addView(hbtn("⛶", 22f, Color.WHITE) { cycleVideoStage() })
        header.addView(hbtn("☰", 26f, Color.WHITE) { showMenu() })
        root.addView(videoBox, LinearLayout.LayoutParams(MATCH, if (store.videoStage == 1) 0 else dp(200), if (store.videoStage == 1) 1f else 0f))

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
        row1.addView(btn("صوت −") { vol(AudioManager.ADJUST_LOWER) }, lp())
        row1.addView(btn("صوت +") { vol(AudioManager.ADJUST_RAISE) }, lp())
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

        val rowD = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rowD.addView(btn("🔄 تحديث القنوات") { importFromReceiver() }, lp())
        rowD.addView(btn("◱ زر عائم") { startFloating() }, lp())
        panel.addView(rowD)
        updateToggleLabels()
        updateBufLabel()

        // كل أزرار المشاهدة اتلمّت في أيقونة واحدة على الفيديو (☰)، فمفيش شريط تحت الفيديو

        // شريط القنوات على مشغل الفيديو: صف واحد على الحافة العريضة، بيختفي لوحده
        adapter = ChannelAdapter()
        remoteAdapter = ChannelAdapter()
        stripRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        toolRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
            addView(stripRow, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(toolRow, LinearLayout.LayoutParams(WRAP, WRAP).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(5)
                bottomMargin = dp(6)
            })
        }
        videoBox.addView(listOverlay, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        fun qbtn(t: String, a: () -> Unit): TextView = TextView(this).apply {
            text = t; textSize = 18f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minWidth = dp(44); minHeight = dp(44)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = UiKit.grad(this@MainActivity, Color.parseColor("#E6101220"), Color.parseColor("#E6000000"), Color.parseColor("#99FFB74D"), false, 22)
            elevation = dp(4).toFloat()
            setOnClickListener { Clicks.tick(this@MainActivity); a() }
        }
        val quickBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        quickBar.addView(qbtn("📺") { toggleList(0) })
        quickBar.addView(qbtn("📻") { toggleList(1) })
        quickBar.addView(qbtn("🔄") { cycleVideoRot() })
        quickBar.addView(qbtn("🔒") { cycleOrientLegacy() })
        quickBar.addView(qbtn("⧉") { enterPip() })
        quickBarView = quickBar
        videoBox.addView(quickBar, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(dp(6), dp(6), 0, 0) })

        // شريحة القفل: بتظهر بس لما الفيديو يكون مقفول
        lockChip = TextView(this).apply {
            text = "🔒 مقفول"; textSize = 12f; setTextColor(Color.WHITE)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = UiKit.grad(this@MainActivity, Color.parseColor("#CC000000"), Color.parseColor("#99000000"), Color.parseColor("#66FFFFFF"), false, 20)
            visibility = View.GONE
            isClickable = false
            isFocusable = false
        }
        videoBox.addView(lockChip, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(10), dp(10)) })

        // مؤشر صغير للصوت والسطوع، بيختفي لوحده
        indicator = TextView(this).apply {
            textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = UiKit.grad(this@MainActivity, Color.parseColor("#CC000000"), Color.parseColor("#99000000"), Color.parseColor("#66FFFFFF"), false, 26)
            visibility = View.GONE
            isClickable = false; isFocusable = false
        }
        videoBox.addView(indicator, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))

        // لمس الفيديو: سحب رأسي يمين = صوت، شمال = سطوع، ضغطة في النص = إيقاف/تشغيل،
        // ضغطتين = ملء الشاشة، ثلاث = قفل. السحب ما بيتحسبش ضغطة، والضغطة بتستنى
        // ٣٥٠ مللي ثانية قبل ما تنفّذ عشان الضغطتين والتلاتة ياخدوا حقهم.
        videoBox.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gDownX = e.x; gDownY = e.y; gMoved = false; gSwipe = 0
                    gStartVol = (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                        .getStreamVolume(AudioManager.STREAM_MUSIC)
                    val a = window.attributes
                    gStartBright = if (a.screenBrightness < 0f) -1f else a.screenBrightness
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - gDownX
                    val dy = e.y - gDownY
                    if (gSwipe == 0) {
                        if (kotlin.math.abs(dy) > dp(18) && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                            if (!locked) gSwipe = if (gDownX > v.width / 2f) 1 else 2
                            gMoved = true
                        } else if (kotlin.math.abs(dx) > dp(18)) {
                            gMoved = true
                        }
                    }
                    if (gSwipe != 0) {
                        val frac = (gDownY - e.y) / (v.height * 0.6f)
                        if (gSwipe == 1) applyVolume(frac) else applyBright(frac)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (gSwipe != 0) hideIndSoon()
                    else if (!gMoved) onVideoTap(e.x, v.width)
                    gSwipe = 0
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (gSwipe != 0) hideIndSoon()
                    gSwipe = 0
                }
            }
            true
        }
        remotePage = RemoteView(this, object : RemoteView.Host {
            override fun requestLogo(name: String) { logoTarget = name; pickLogo.launch(arrayOf("image/*")) }
            override fun remoteVisible(): Boolean = started
            override fun onCurrent(cur: CurChannel?) { updateHeader(cur) }
            override fun onRadioKey() { askRadio() }
            override fun streaming(): Boolean = started && !stopped
            override fun onChannelKey() { if (currentPage == 0) startLivePreview() }
            override fun licenceBlocked(): Boolean = licGate?.remoteBlocked == true
            override fun licenceNotice() { showGateNotice() }
            override fun licenceToast() { toast("غير مشترك — فعّل من صفحة التفعيل") }
            override fun onListKind(kind: Int) {
                if (licGate?.watchBlocked == true) { showGateNotice(); return }
                if (kind == 1 && store.channels.none { it.radio }) { askRadio(); return }
                listKind = kind
                refreshList()
            }
        })
        remotePage.attachList(remoteAdapter)
        vlcPreview = VLCVideoLayout(this)
        remotePage.preview.addView(vlcPreview, FrameLayout.LayoutParams(MATCH, MATCH))

        tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4))
        }
        // أربع تابات: الريموت، المشاهدة، التفعيل، الإعدادات
        activationPanel = ActivationPanel(this) { refreshList(); applyLicenseGate() }
        val pages = listOf(remotePage, root, activationPanel!!.view, buildSettingsPage())
        val titles = listOf("الريموت", "المشاهدة", "التفعيل", "الإعدادات")
        tabViews = titles.mapIndexed { i, title ->
            TextView(this).apply {
                text = title; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(8), dp(6), dp(8))
                setOnClickListener {
                    Clicks.tick(this@MainActivity)
                    pager.currentItem = i
                }
            }
        }
        for (t in tabViews) tabs.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))

        pager = ViewPager2(this)
        pager.adapter = PagesAdapter(pages)
        pager.offscreenPageLimit = 1
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) { onPageChanged(position) }
        })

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

        // البرنامج بيفتح افتراضياً على القناة المباشرة اللي الرسيفر شغال عليها
        current = allChannels().first()
        refreshList()
        // نقرا الترخيص الأول، وبعدين نقرر — مش بنقفل حاجة قبل ما نعرف حالتنا
        applyLicenseGate()
        applyOrientationForPage()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreen) toggleFullscreen() else confirmExit()
            }
        })
    }

    override fun onStart() {
        super.onStart()
        started = true
        floatingMode = false
        OverlayService.stopIt(this)
        player.attachViews(vlcLayout, null, false, true)
        player.setVideoScale(MediaPlayer.ScaleType.SURFACE_BEST_FIT)
        boundLayout = vlcLayout
        window.decorView.post { applyPageVideo() }
        refreshTvInfo()
        if (!startupDone) { startupDone = true; startupFlow() } else checkReceiverOnStart()
    }

    override fun onStop() {
        super.onStop()
        started = false
        // ولو البرنامج مخفي ورا الزر العائم، البث بيفضل شغال
        if (!floatingMode && !isInPictureInPictureMode) {
            stopPlayback()
            player.detachViews()
            boundLayout = null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) ReceiverApi.logoutShared()
        player.release()
        libVLC.release()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (isInPictureInPictureMode) return
        if (currentPage == 1 && store.orientMode == 0) {
            if (c.orientation == Configuration.ORIENTATION_LANDSCAPE) enterVideoFullscreen(false)
            else if (fullscreen) exitVideoFullscreen()
        }
    }

    // ───── التشغيل ─────

    private fun allChannels(): List<Channel> = listOf(Channel(0, allReceiverName)) + store.channels

    /** قائمة واحدة في المرة: قنوات التلفزيون (وفيها صفّ القناة المباشرة) أو محطات الراديو. */
    private fun items(): List<Channel> {
        val base = if (listKind == 1) store.channels.filter { it.radio } else allChannels().filter { !it.radio }
        return base.filter { c ->
            (filter.isBlank() || c.name.contains(filter, true) || c.idx.toString() == filter.trim()) &&
                !(store.hideHeavy && c.idx != 0 && store.isHeavy(c.idx, rates)) &&
                (!sameTpOnly || tvTp < 0 || c.idx == 0 || c.tp == tvTp)
        }
    }

    private fun refreshList() {
        val it = items()
        adapter.submit(it, rates, store.thresholdKbps, current?.idx ?: -1)
        if (::remoteAdapter.isInitialized) remoteAdapter.submit(it, rates, store.thresholdKbps, current?.idx ?: -1)
        if (::stripRow.isInitialized) refreshStrip(it)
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
            runOnUiThread { refreshTvInfo(); remotePage.refreshNow() }
            if (!store.imported) importFromReceiver(true)
        }
    }

    private fun onPageChanged(pos: Int) {
        currentPage = pos
        selectTab(pos)
        refreshHeader()
        if (pos == 1) viewerOpened = true
        // الأول نظبط الحجم والاتجاه، وبعدين ننقل السطح ونشغّل — عشان السطح يكون جاهز قبل البث
        applyOrientationForPage()
        applyPageVideo()
        if (pos != 0 && pos != 1) remotePage.refreshNow()
    }

    private fun selectTab(i: Int) {
        val on = Color.parseColor("#FF9800")
        val off = Color.parseColor("#9E9E9E")
        if (tabViews.isNotEmpty()) {
            for ((k, t) in tabViews.withIndex()) {
                t.setTextColor(if (k == i) on else off)
                t.paintFlags = if (k == i) t.paintFlags or Paint.UNDERLINE_TEXT_FLAG
                else t.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
            }
            if (i == 2) activationPanel?.refresh()
            return
        }
        tabRemote.setTextColor(if (i == 0) on else off)
        tabView.setTextColor(if (i == 1) on else off)
        tabRemote.paintFlags = if (i == 0) tabRemote.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        else tabRemote.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
        tabView.paintFlags = if (i == 1) tabView.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        else tabView.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
    }

    private fun checkReceiverOnStart() {
        thread { if (!Discovery.reachable(store.host, store.webPort)) autoDiscover(true) }
    }

    private fun refreshTvInfo() {
        thread {
            val cur = ReceiverApi.shared(this).currentChannel()
            runOnUiThread { updateHeader(cur) }
        }
    }

    private fun showMenu() {
        val labels = arrayOf(
            "التحكم في الفيديو", "الريموت", "المشاهدة", "الإعدادات", "صورة الزر العائم",
            "عن البرنامج والمطوّر", "خروج"
        )
        AlertDialog.Builder(this)
            .setTitle("SatLiveMas")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> showControls()
                    1 -> pager.currentItem = 0
                    2 -> pager.currentItem = 1
                    3 -> showSettings()
                    4 -> pickFloatPhoto.launch(arrayOf("image/*"))
                    5 -> startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "about"))
                    6 -> confirmExit()
                }
            }
            .show()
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
        if (userPick && licGate?.watchBlocked == true) { showGateNotice(); return }
        if (userPick && ch.idx != 0) {
            if (store.syncReceiver) {
                val token = ++switchToken
                rxExec.execute {
                    val api = ReceiverApi.shared(this)
                    // وضع الرسيفر لازم يطابق نوع القناة، وإلا الأرقام تروح لقائمة تانية
                    val want = if (ch.radio) 1 else 0
                    var modeOk = true
                    if (store.rxMode != want) {
                        modeOk = api.switchMode(if (ch.radio) 2 else 1)
                        if (modeOk) store.rxMode = want
                    }
                    if (!modeOk) {
                        // ما بنبعتش رقم القناة: كان هيروح لقائمة الوضع التاني
                        val modeName = if (ch.radio) "الراديو" else "التلفزيون"
                        runOnUiThread {
                            AlertDialog.Builder(this)
                                .setTitle("الرسيفر ما أكّدش تحويل الوضع")
                                .setMessage(
                                    "ما اتأكدتش إن الرسيفر اتحوّل لوضع $modeName، فما بعتّش رقم المحطة — " +
                                        "عشان ما تشتغلش قناة تانية بالغلط.\n\n" +
                                        "بص على شاشة الرسيفر، ولو لزم اضغط TV/RADIO من الريموت."
                                )
                                .setPositiveButton("حسناً", null)
                                .show()
                        }
                        return@execute
                    }
                    val ok = api.sendChannelNumber(ch.idx, store.okAfterDigits) { token != switchToken }
                    if (ok && ch.tp >= 0) runOnUiThread { tvTp = ch.tp; refreshList() }
                    if (ok) { try { Thread.sleep(2500) } catch (e: Exception) { }; runOnUiThread { remotePage.refreshNow() } }
                }
            } else if (ch.tp >= 0 && tvTp >= 0 && ch.tp != tvTp) {
                toast("هذه القناة على تردد مختلف عن قناة التلفاز، قد تتأثر أو لا تعمل")
            }
        }
        startStream(ch)
        if (ch.idx == 0) resolveLive()
    }

    private fun startStream(ch: Channel) {
        if (licGate?.let { it.watchBlocked && !it.blocked } == true) { showGateNotice(); return }
        if (!viewerOpened) return
        handler.removeCallbacksAndMessages(null)
        current = ch
        store.lastIdx = ch.idx
        stopped = false
        nowPlaying.text = ch.name
        // صفّ «القناة الحالية» مش اسم قناة؛ نعرض اسم القناة اللي الرسيفر عليها فعلاً
        playName = if (ch.idx == 0 && tvName.isNotEmpty()) tvName else ch.name.trim()
        OverlayService.label = ch.name.trim()
        OverlayService.refresh()
        refreshHeader()
        val ms = store.bufferFor(ch.idx, rates)
        val m = Media(libVLC, Uri.parse(store.url(ch.idx)))
        m.setHWDecoderEnabled(true, false)
        m.addOption(":network-caching=$ms")
        m.addOption(":live-caching=$ms")
        player.setMedia(m)
        m.release()
        player.play()
        spinner.visibility = View.VISIBLE
        adapter.setCurrent(ch.idx)
    }

    private fun stopPlayback() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        player.stop()
    }

    private fun onPlayerEvent(type: Int, buffering: Float) {
        when (type) {
            MediaPlayer.Event.Buffering ->
                spinner.visibility = if (buffering < 100f) View.VISIBLE else View.GONE
            MediaPlayer.Event.Playing -> spinner.visibility = View.GONE
            MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached -> {
                if (!stopped) {
                    spinner.visibility = View.VISIBLE
                    handler.postDelayed({
                        if (previewActive) startLivePreview() else current?.let { play(it) }
                    }, 2000)
                }
            }
        }
    }

    private fun step(d: Int) {
        // التنقل بين قنوات نفس النوع بس: ما نقلبش وضع الرسيفر بالسهم
        val sameKind = current?.radio ?: false
        val chs = store.channels.filter { !(store.hideHeavy && store.isHeavy(it.idx, rates)) && it.radio == sameKind }
            .ifEmpty { store.channels }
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

    /** ملء الشاشة لعرض القناة فقط: ننقل نافذة الفيديو وحدها فوق كل شيء. */
    /**
     * ملء الشاشة من غير ما نلمس سطح الفيديو: بنخفي الهيدر والتابات ونخلي الصورة تاخد الشاشة.
     * نقل الصورة لحاوية تانية كان بيفصل السطح ويعيد ربطه والبث الحي ما بيرجعش يعرض — الشاشة تفضل سوداء.
     */
    private fun enterVideoFullscreen(forceLandscape: Boolean) {
        if (fullscreen) return
        fullscreen = true
        header.visibility = View.GONE
        tabs.visibility = View.GONE
        btnPrevOv.visibility = View.VISIBLE
        btnNextOv.visibility = View.VISIBLE
        pager.isUserInputEnabled = false
        setBars(false)
        (videoBox.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.height = 0
            it.weight = 1f
            videoBox.layoutParams = it
        }
        if (forceLandscape) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        // لو البث وقف في رحلة تغيير الاتجاه، نعيد تشغيله مرة واحدة بعد ما الشكل يستقر
        window.decorView.postDelayed({
            if (started && !stopped && currentPage == 1 && !player.isPlaying) current?.let { startStream(it) }
        }, 1200)
    }

    private fun exitVideoFullscreen() {
        if (!fullscreen) return
        fullscreen = false
        header.visibility = View.VISIBLE
        tabs.visibility = View.VISIBLE
        btnPrevOv.visibility = View.GONE
        btnNextOv.visibility = View.GONE
        pager.isUserInputEnabled = true
        setBars(true)
        applyVideoSize()
    }

    /** تكبير المشغّل بس: من غير ما الهيدر ولا التابات ولا اتجاه الشاشة يتغيّروا. */
    private fun toggleVideoSize() {
        store.videoStage = if (store.videoStage == 1) 0 else 1
        applyVideoSize()
        toast(if (store.videoStage == 1) "المشغّل: كبير" else "المشغّل: أصغر مقاس")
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
        btnBuf.text = "تأخير البث: ${store.delaySec} ث"
    }

    /** كل ضغطة تزوّد ثانية، من ١ لـ ١٢، وبعد ١٢ ترجع لـ ١. */
    private fun bumpBuffer() {
        store.delaySec = if (store.delaySec >= 12) 1 else store.delaySec + 1
        updateBufLabel()
        scheduleBufferRestart()
    }

    private fun resetBuffer() {
        store.delaySec = 3
        updateBufLabel()
        scheduleBufferRestart()
    }

    /** حجم الفيديو: أصغر ← كبير ← أفقي ملء الشاشة ← رأسي. */
    private fun cycleVideoStage() {
        if (gateChrome) { showGateNotice(); return }
        store.videoStage = (store.videoStage + 1) % 4
        applyVideoStage()
    }

    private fun applyVideoStage() {
        val st = store.videoStage
        if (fullscreen && st < 2) exitVideoFullscreen()
        applyVideoSize()
        applyOrientationForPage()
        toast(
            when (st) {
                0 -> "حجم الفيديو: أصغر مقاس"
                1 -> "حجم الفيديو: كبير"
                2 -> "الفيديو: أفقي بكامل الشاشة"
                else -> "الفيديو: رأسي أعلى الشاشة"
            }
        )
    }

    /** دوران الصورة جوه المشغّل: 90 و270 بتصغّر الصورة عشان تدخل في النافذة. */
    private fun applyVideoRotation() {
        val deg = store.videoRot
        for (v in listOfNotNull(vlcLayout, if (::vlcPreview.isInitialized) vlcPreview else null)) {
            v.pivotX = v.width / 2f
            v.pivotY = v.height / 2f
            v.rotation = deg.toFloat()
            v.scaleX = 1f
            v.scaleY = 1f
            val pw = (v.parent as? View)?.width ?: 0
            val ph = (v.parent as? View)?.height ?: 0
            if ((deg == 90 || deg == 270) && pw > 0 && ph > 0 && v.width > 0 && v.height > 0) {
                val sc = minOf(pw.toFloat() / v.height, ph.toFloat() / v.width)
                v.scaleX = sc
                v.scaleY = sc
            }
        }
    }

    private fun cycleVideoRot() {
        store.videoRot = store.videoRot + 90
        applyVideoRotation()
        toast("دوران الصورة: ${store.videoRot}°")
    }

    private fun applyVideoSize() {
        if (fullscreen) return
        val lp = videoBox.layoutParams as? LinearLayout.LayoutParams ?: return
        val big = !gateChrome && (store.videoStage == 1 || currentPage == 1)
        if (big) { lp.height = 0; lp.weight = 1f } else { lp.height = dp(200); lp.weight = 0f }
        videoBox.layoutParams = lp
    }

    private fun cycleOrient() {
        cycleVideoStage()
    }

    private fun cycleOrientLegacy() {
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
        if (fullscreen || isInPictureInPictureMode) return
        if (currentPage == 0) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            return
        }
        when (store.orientMode) {
            1 -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            2 -> { if (fullscreen) exitVideoFullscreen(); requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            else -> { if (fullscreen) exitVideoFullscreen(); requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
        }
    }

    private fun updateHeader(cur: CurChannel?) {
        if (cur == null) {
            tvName = ""
        } else {
            val changed = tvTp != cur.tp
            tvTp = cur.tp
            if (cur.service == 2) store.rxMode = 1 else if (cur.service == 1) store.rxMode = 0
            tvName = cur.name.trim().replace(Regex("\\s+"), " ")
            if (changed) refreshList()
        }
        refreshHeader()
    }

    private fun refreshHeader() {
        val n = when {
            currentPage == 1 && playName.isNotEmpty() ->
                "📱 $playName" + (if (liveNum > 0 && playName == liveName) " • رقم $liveNum" else "")
            tvName.isNotEmpty() -> "📺 $tvName"
            else -> "غير متصل"
        }
        hdrSub.text = "${store.host} • $n"
    }

    // ───── الإعدادات ─────

    private class Form(val view: View, val save: () -> Unit)

    private fun buildSettingsForm(): Form {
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
        val fBuf = field("تأخير البث (ثوانٍ ١–١٢)", store.delaySec.toString(), num)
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
        val save: () -> Unit = {
            store.host = fHost.text.toString()
            store.streamPort = fSp.text.toString().toIntOrNull() ?: 9891
            store.webPort = fWp.text.toString().toIntOrNull() ?: 9890
            store.webPath = fPath.text.toString().ifBlank { "/" }
            store.user = fUser.text.toString()
            store.pass = fPass.text.toString()
            store.delaySec = (fBuf.text.toString().toIntOrNull() ?: 3).coerceIn(1, 12)
            store.thresholdKbps = fThr.text.toString().toIntOrNull() ?: 3500
            updateBufLabel()
            store.hideHeavy = cb.isChecked
            store.webHttps = cbHttps.isChecked
            store.useIds = cbIds.isChecked
            store.syncReceiver = cbSync.isChecked
            store.okAfterDigits = cbOk.isChecked
            ReceiverApi.reset()
            updateToggleLabels()
            refreshList()
            current?.let { play(it) }
        }
        return Form(ll, save)
    }

    private fun showSettings() {
        val form = buildSettingsForm()
        settingsDialog = AlertDialog.Builder(this)
            .setTitle("الإعدادات")
            .setView(ScrollView(this).apply { addView(form.view) })
            .setPositiveButton("حفظ") { _, _ -> form.save() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    /** تاب الإعدادات: نفس الحقول داخل الصفحة. */
    private fun buildSettingsPage(): View {
        val form = buildSettingsForm()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(10), dp(14), dp(24))
        }
        col.addView(TextView(this).apply {
            text = "الإعدادات"; textSize = 20f; setTextColor(Color.parseColor("#FF9800"))
            setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(form.view, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(MaterialButton(this).apply {
            text = "حفظ الإعدادات"
            setOnClickListener {
                Clicks.tick(this@MainActivity)
                form.save()
                toast("تم الحفظ ✓")
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })
        // آخر زر من تحت: إغلاق البرنامج
        col.addView(MaterialButton(this).apply {
            text = "إغلاق البرنامج"
            setBackgroundColor(Color.parseColor("#B3261E"))
            setTextColor(Color.WHITE)
            setOnClickListener { Clicks.tick(this@MainActivity); confirmExit() }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(28) })
        return ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(col)
        }
    }

    private fun importFromReceiver(silent: Boolean = false) {
        if (!silent && licGate?.watchBlocked == true) { showGateNotice(); return }
        if (tvFetching) return          // مفيش تنزيل مكرر: طلب واحد بس في المرة
        tvFetching = true
        val dlg: AlertDialog? = if (silent) null else AlertDialog.Builder(this)
            .setTitle("قراءة القنوات من الرسيفر")
            .setMessage("جارٍ الاتصال…")
            .setCancelable(false)
            .create().also { it.show() }
        thread {
            val api = ReceiverApi.shared(this)
            val dbg = StringBuilder()
            val list = try {
                api.fetchChannels({ n -> if (dlg != null) runOnUiThread { dlg.setMessage("تمت قراءة $n قناة…") } }, dbg)
            } catch (e: Exception) {
                dbg.append(e.javaClass.simpleName + ": " + (e.message ?: ""))
                emptyList()
            }
            tvFetching = false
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
                    store.channels = list.map {
                        Channel(
                            if (store.useIds && it.id >= 0) it.id else it.pos,
                            cleanChannelName(it.name), it.id, it.handle, it.tp
                        )
                    } + store.channels.filter { it.radio }
                    store.imported = true
                    rates.clear()
                    store.saveRates(rates)
                    val last = store.lastIdx
                    current = allChannels().firstOrNull { it.idx == last } ?: store.channels.first()
                    refreshList()
                    toast("تم جلب ${list.size} قناة")
                    remotePage.refreshNow()
                    if (started && !scanning) current?.let { play(it) }
                    // المحطات كمان بتنزل لوحدها مرة واحدة، لو مش موجودة
                    if (store.channels.none { it.radio } && !radioFetching) importRadio(silent = true)
                }
            }
        }
    }

    /** زر 📻 (TV/RADIO): تبديل وضع واحد، جلب، رجوع — بس عند الضغط، مش عند كل تشغيل. */
    private fun askRadio() {
        if (licGate?.remoteBlocked == true) { showGateNotice(); return }
        AlertDialog.Builder(this)
            .setTitle("قنوات الراديو")
            .setMessage(
                "هجيب قنوات الراديو من الرسيفر: هيتحوّل لوضع الراديو ثانية، أقرأ القنوات، وأرجّعه زي ما كان.\n\n" +
                    "ده مش بيغيّر ولا بيمسح أي قناة عندك."
            )
            .setPositiveButton("أكمل") { _, _ -> importRadio() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun importRadio(silent: Boolean = false) {
        if (radioFetching) return
        radioFetching = true
        val dlg = if (silent) null else AlertDialog.Builder(this)
            .setTitle("قراءة قنوات الراديو")
            .setMessage("جارٍ التبديل لوضع الراديو…")
            .setCancelable(false)
            .create().also { it.show() }
        thread {
            val api = ReceiverApi.shared(this)
            val dbg = StringBuilder()
            var list: List<ApiChannel> = emptyList()
            var back = false
            // الوضع اللي الرسيفر كان عليه قبل أي حاجة — هو اللي بنرجّع له في الآخر
            val before = try { api.currentChannel()?.service ?: -1 } catch (e: Exception) { -1 }
            val target = if (before == 2) 2 else 1
            try {
                api.switchMode(2, dbg)
                list = api.fetchChannels({ n ->
                    if (dlg != null && dlg.isShowing) runOnUiThread { dlg.setMessage("تمت قراءة $n قناة راديو…") }
                }, dbg)
                back = api.switchMode(target, dbg)
            } catch (e: Exception) {
                dbg.append(e.javaClass.simpleName + ": " + (e.message ?: ""))
            }
            radioFetching = false
            runOnUiThread {
                if (dlg != null && dlg.isShowing) dlg.dismiss()
                if (back) store.rxMode = if (target == 2) 1 else 0
                val backName = if (target == 2) "الراديو" else "التلفزيون"
                val backNote = if (back) "الرسيفر رجع لوضع $backName."
                    else "ما اتأكدتش إن الرسيفر رجع لوضع $backName — بص على شاشته واضغط TV/RADIO لو لزم."
                if (list.isEmpty()) {
                    if (silent) return@runOnUiThread
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("raw", dbg.toString()))
                    AlertDialog.Builder(this)
                        .setTitle("تعذّرت قراءة قنوات الراديو")
                        .setMessage(backNote + "\nتم نسخ رد الرسيفر، الصقه في المحادثة.\n\n" + dbg.toString().take(500))
                        .setPositiveButton("حسناً", null)
                        .show()
                } else {
                    val radio = list.map {
                        Channel(
                            if (store.useIds && it.id >= 0) it.id else it.pos,
                            cleanChannelName(it.name), it.id, it.handle, it.tp, true
                        )
                    }
                    store.channels = store.channels.filter { !it.radio } + radio
                    listKind = 1
                    if (::listOverlay.isInitialized) listOverlay.visibility = View.VISIBLE
                    refreshList()
                    toast("تم جلب ${list.size} قناة راديو — $backNote")
                    remotePage.refreshNow()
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

    // ───── القوائم والزر العائم وصورة في صورة ─────

    /** يفتح قائمة القنوات أو المحطات فوق الفيديو، وضغطة تانية تقفلها. */
    private fun toggleList(kind: Int) {
        if (licGate?.watchBlocked == true) { showGateNotice(); return }
        if (kind == 1 && store.channels.none { it.radio }) { askRadio(); return }
        if (listOverlay.visibility == View.VISIBLE && listKind == kind) { hideList(); return }
        listKind = kind
        refreshList()
        listOverlay.visibility = View.VISIBLE
        listOverlay.bringToFront()
        handler.removeCallbacks(hideStripR)
        handler.postDelayed(hideStripR, 2000)
    }

    /** ضغطة تانية أو انتهاء الثانيتين: الشريط يختفي. */
    private fun hideList() {
        handler.removeCallbacks(hideStripR)
        if (::listOverlay.isInitialized) listOverlay.visibility = View.GONE
    }

    /** رقم القناة اللي الرسيفر شغال عليها فعلاً، عشان صفّ القناة المباشرة يبقى رقمه معروف. */
    private fun resolveLive() {
        thread {
            val cur = ReceiverApi.shared(this).currentChannel() ?: return@thread
            val nm = cleanChannelName(cur.name)
            val pos = store.channels.indexOfFirst {
                !it.radio && ((it.id >= 0 && it.id == cur.id) || cleanChannelName(it.name) == nm)
            }
            runOnUiThread {
                liveName = nm
                liveNum = if (pos >= 0) pos + 1 else -1
                refreshHeader()
            }
        }
    }

    /** الصورة في صورة من نافذة الفيديو نفسها، بمستطيلها عشان الحركة تطلع منها. */
    private fun enterPip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            AlertDialog.Builder(this)
                .setTitle("صورة في صورة")
                .setMessage("الموبايل ده ما بيدعمش صورة في صورة، فمش هينفع نعرض الفيديو في نافذة صغيرة فوق التطبيقات.")
                .setPositiveButton("حسناً", null)
                .show()
            return
        }
        if (isInPictureInPictureMode) return
        if (currentPage != 1) pager.currentItem = 1
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .apply { videoSourceRect()?.let { setSourceRectHint(it) } }
            .build()
        val ok = try { enterPictureInPictureMode(params) } catch (e: Exception) { false }
        if (!ok) {
            AlertDialog.Builder(this)
                .setTitle("صورة في صورة")
                .setMessage(
                    "الجهاز رفض تشغيل صورة في صورة.\n\n" +
                        "في موبايلات بتقفلها من إعدادات النظام — افتح إعدادات الشاشة أو التطبيقات، " +
                        "اسمح بها لسات لايف 2، وجرّب تاني."
                )
                .setPositiveButton("حسناً", null)
                .show()
        }
    }

    /** مستطيل نافذة الفيديو على الشاشة، مقصوص على حدود الشاشة. */
    private fun videoSourceRect(): Rect? {
        val v = videoBox
        if (v.width <= 0 || v.height <= 0) return null
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val dm = resources.displayMetrics
        val l = loc[0].coerceIn(0, dm.widthPixels)
        val t = loc[1].coerceIn(0, dm.heightPixels)
        val r = (loc[0] + v.width).coerceIn(0, dm.widthPixels)
        val b = (loc[1] + v.height).coerceIn(0, dm.heightPixels)
        if (r <= l || b <= t) return null
        return Rect(l, t, r, b)
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, c: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, c)
        if (isInPip) {
            controlsDlg?.dismiss()
            if (::listOverlay.isInitialized) listOverlay.visibility = View.GONE
            quickBarView?.visibility = View.GONE
            topRightView?.visibility = View.GONE
            nowPlaying.visibility = View.GONE
            if (::lockChip.isInitialized) lockChip.visibility = View.GONE
            spinner.visibility = View.GONE
            header.visibility = View.GONE
            tabs.visibility = View.GONE
        } else {
            if (!fullscreen) {
                header.visibility = View.VISIBLE
                tabs.visibility = View.VISIBLE
            }
            setLocked(locked)
        }
    }

    private fun floatPhotoPath(): String = java.io.File(filesDir, "float_photo").absolutePath

    /** يخفي البرنامج ويسيب الزر العائم على حرف الشاشة. */
    private fun startFloating() {
        if (!Settings.canDrawOverlays(this)) {
            toast("اسمح لسات لايف 2 إنه يظهر فوق التطبيقات، وبعدين اضغط الزر تاني")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } catch (e: Exception) { }
            return
        }
        OverlayService.label = playName.ifEmpty { tvName }
        OverlayService.photo = floatPhotoPath()
        try {
            startForegroundService(Intent(this, OverlayService::class.java))
        } catch (e: Exception) {
            toast("تعذّر تشغيل الزر العائم")
            return
        }
        floatingMode = true
        moveTaskToBack(true)
    }

    // ───── بوابة الترخيص ─────

    /**
     * بتتقرا بعد بناء الواجهة: لو مفيش ترخيص ساري، البرنامج بيفتح على صفحة التفعيل
     * والتابات التانية بتتقفل — والصفحة نفسها مفتوحة دايماً.
     */
    private fun applyLicenseGate() {
        val g = License.gate(this)
        licGate = g
        // التابات كلها مفتوحة دايماً، والبث اللي شغال ما بيتقطعش:
        // اللي بيتقفل هو التبديل والريموت والقوائم، وبإشعار هادي في الهيدر
        for (t in tabViews) { t.isEnabled = true; t.alpha = 1f }
        pager.isUserInputEnabled = true
        val show = g.blocked || g.watchBlocked
        gateNotice.visibility = if (show) View.VISIBLE else View.GONE
        gateNotice.text = if (g.blocked) "انتهى الاشتراك • فعّل" else "من غير مشاهدة • فعّل"
        // منتهي الاشتراك: نشيل كل زر من على الصورة ونصغّر النافذة — والترخيص الساري زي ما هو
        gateChrome = g.blocked
        val chrome = !gateChrome && !isInPictureInPictureMode
        quickBarView?.visibility = if (chrome) View.VISIBLE else View.GONE
        topRightView?.visibility = if (chrome) View.VISIBLE else View.GONE
        if (::nowPlaying.isInitialized) nowPlaying.visibility = if (chrome) View.VISIBLE else View.GONE
        if (gateChrome) { locked = false; if (::lockChip.isInitialized) lockChip.visibility = View.GONE }
        if (gateChrome && fullscreen) exitVideoFullscreen()
        applyVideoSize()
        if (!gateChrome) applyOrientationForPage()
        if (show) activationPanel?.refresh()
    }

    /** إشعار هادي، مش شاشة مسدودة: بيقول إيه اللي ناقص وفيه طريق للتفعيل. */
    private fun showGateNotice() {
        if (isFinishing) return
        val g = licGate ?: return
        val msg = if (g.blocked)
            "القناة الشغالة شغالة زي ما هي، ومفيش قطع للصورة.\n\n" +
                "من الريموت لسه شغال: الصوت، وزرّي القناة فوق وتحت.\n" +
                "اللي وقف: باقي أزرار الريموت، وقوائم القنوات والمحطات، والتبديل من التطبيق — " +
                "لحد ما تدخل كود ساري. وفيه تجربة أسبوع من أول تشغيل، وبعدها خطة."
        else
            "الخطة اللي عندك تحكم فقط من غير مشاهدة.\n\nالريموت شغال عادي، والمشاهدة محتاجة خطة مع المشاهدة."
        AlertDialog.Builder(this)
            .setTitle(if (g.blocked) "الاشتراك انتهى" else "المشاهدة مش في خطتك")
            .setMessage(msg)
            .setPositiveButton("صفحة التفعيل") { _, _ -> pager.currentItem = 2 }
            .setNegativeButton("لاحقاً", null)
            .show()
    }

    // ───── التحكم على الفيديو وصاحب سطح البث ─────

    /** كل أزرار المشاهدة في أيقونة واحدة على الفيديو. */
    private fun showControls() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        lateinit var delayBtn: TextView
        fun b(t: String, a: () -> Unit): TextView = TextView(this).apply {
            text = t; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            minHeight = dp(46)
            setPadding(dp(6), dp(8), dp(6), dp(8))
            background = UiKit.keyBg(this@MainActivity, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 22)
            setOnClickListener { Clicks.tick(this@MainActivity); a() }
        }
        fun row(vararg v: TextView) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (x in v) r.addView(x, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            col.addView(r)
        }
        row(
            b("السابقة") { step(-1) },
            b("التالية") { step(1) },
            b("كتم") { toggleMute() }
        )
        row(
            b("صوت −") { vol(AudioManager.ADJUST_LOWER) },
            b("صوت +") { vol(AudioManager.ADJUST_RAISE) },
            b("حجم المشغّل") { toggleVideoSize() }
        )
        delayBtn = b("تأخير البث: ${store.delaySec} ث") {
            bumpBuffer()
            delayBtn.text = "تأخير البث: ${store.delaySec} ث"
        }
        delayBtn.setOnLongClickListener { resetBuffer(); delayBtn.text = "تأخير البث: ${store.delaySec} ث"; true }
        row(delayBtn, b("تصفير") { resetBuffer(); delayBtn.text = "تأخير البث: ${store.delaySec} ث" })
        row(
            b("📺 القنوات") { toggleList(0); dismissControls() },
            b("📻 المحطات") { toggleList(1); dismissControls() },
            b("بحث") { searchDialog() }
        )
        row(
            b("🔄 تحديث القنوات") { importFromReceiver() },
            b("⧉ صورة في صورة") { enterPip() },
            b("◱ زر عائم") { startFloating() }
        )
        row(
            b("نفس التردد") { toggleSameTp() },
            b("مع التلفاز") { toggleMode() },
            b("دوران الصورة") { cycleVideoRot() }
        )
        controlsDlg = AlertDialog.Builder(this)
            .setTitle("التحكم")
            .setView(ScrollView(this).apply { addView(col) })
            .setNegativeButton("تم") { _, _ -> }
            .create()
        controlsDlg?.show()
    }

    private fun dismissControls() { controlsDlg?.dismiss() }

    private val tapResetR = Runnable { tapCount = 0 }
    private val singleTapR = Runnable {
        if (tapCount == 1) {
            tapCount = 0
            if (tapInMiddle) togglePlayPause()
        }
    }
    private val dblTapR = Runnable {
        if (tapCount == 2) { tapCount = 0; toggleFullscreen() }
    }
    private val hideIndR = Runnable {
        indicator.animate().alpha(0f).setDuration(500)
            .withEndAction { indicator.visibility = View.GONE }.start()
    }

    private fun onVideoTap(x: Float, w: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        if (tapCount == 0 || now - tapStart > 700) {
            tapCount = 1
            tapStart = now
            tapInMiddle = x > w * 0.32f && x < w * 0.68f
        } else tapCount++
        handler.removeCallbacks(tapResetR)
        handler.removeCallbacks(singleTapR)
        handler.removeCallbacks(dblTapR)
        when {
            tapCount >= 3 -> { tapCount = 0; setLocked(!locked) }
            locked -> handler.postDelayed(tapResetR, 700)
            tapCount == 1 -> handler.postDelayed(singleTapR, 350)
            else -> handler.postDelayed(dblTapR, 320)
        }
    }

    private fun togglePlayPause() {
        try {
            if (player.isPlaying) { player.pause(); showInd("⏸ إيقاف مؤقت") }
            else { player.play(); showInd("▶ تشغيل") }
            hideIndSoon()
        } catch (e: Exception) { }
    }

    private fun applyVolume(frac: Float) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (gStartVol + (frac * max).toInt()).coerceIn(0, max)
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) } catch (e: Exception) { }
        showInd("🔊 ${target * 100 / max}%")
    }

    private fun applyBright(frac: Float) {
        val base = if (gStartBright >= 0f) gStartBright else 0.5f
        val target = (base + frac).coerceIn(0.05f, 1f)
        try {
            val lp = window.attributes
            lp.screenBrightness = target
            window.attributes = lp
        } catch (e: Exception) { }
        showInd("☀ ${(target * 100).toInt()}%")
    }

    private fun showInd(t: String) {
        if (gateChrome) return
        indicator.animate().cancel()
        indicator.alpha = 1f
        indicator.text = t
        indicator.visibility = View.VISIBLE
    }

    private fun hideIndSoon() {
        handler.removeCallbacks(hideIndR)
        handler.postDelayed(hideIndR, 700)
    }

    /** قفل الفيديو: الأزرار اللي على الصورة تختفي، واللمس ما بيعملش حاجة غير ثلاث ضغطات. */
    private fun setLocked(v: Boolean) {
        locked = v
        // منتهي الاشتراك: مفيش أي حاجة على الصورة، ولا شريحة القفل
        if (::lockChip.isInitialized) lockChip.visibility = if (v && !gateChrome) View.VISIBLE else View.GONE
        val chrome = !v && !gateChrome && !isInPictureInPictureMode
        quickBarView?.visibility = if (chrome) View.VISIBLE else View.GONE
        topRightView?.visibility = if (chrome) View.VISIBLE else View.GONE
        if (::nowPlaying.isInitialized) nowPlaying.visibility = if (chrome) View.VISIBLE else View.GONE
        if (v && ::listOverlay.isInitialized) listOverlay.visibility = View.GONE
        if (v && ::indicator.isInitialized) indicator.visibility = View.GONE
    }

    private fun searchDialog() {
        val e = EditText(this).apply {
            hint = "اسم القناة أو رقمها"; setText(filter); setSingleLine()
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        AlertDialog.Builder(this)
            .setTitle("بحث في القائمة")
            .setView(e)
            .setPositiveButton("بحث") { _, _ ->
                filter = e.text.toString()
                listOverlay.visibility = View.VISIBLE
                refreshList()
            }
            .setNegativeButton("مسح") { _, _ -> filter = ""; refreshList() }
            .show()
    }

    /**
     * سطحين ثابتين: واحد في تاب المشاهدة وواحد في نافذة الريموت.
     * بنربط المشغّل بالسطح اللي قدام بدل ما ننقل نفس الـView بين حاويتين —
     * النقل كان بيسيب السطح بحجمه القديم فيرسم بره مكانه (فيديو مقلوب الحجم أو أسود).
     */
    private fun bindVideo(watch: Boolean) {
        val target = if (watch) vlcLayout else vlcPreview
        if (boundLayout === target) return
        try { player.detachViews() } catch (e: Exception) { }
        try {
            player.attachViews(target, null, false, true)
            player.setVideoScale(MediaPlayer.ScaleType.SURFACE_BEST_FIT)
        } catch (e: Exception) { }
        boundLayout = target
        target.post { applyVideoRotation() }
    }

    /** القناة الشغالة على الرسيفر من الرابط الثابت /live/ — بتعيد التشغيل لما القناة تتغير. */
    private fun startLivePreview() {
        if (!started) return
        if (licGate?.let { it.watchBlocked && !it.blocked } == true) return
        handler.removeCallbacksAndMessages(null)
        stopped = false
        previewActive = true
        try {
            val ms = store.bufferFor(0, rates)
            val m = Media(libVLC, Uri.parse(store.url(0)))
            m.setHWDecoderEnabled(true, false)
            m.addOption(":network-caching=$ms")
            m.addOption(":live-caching=$ms")
            player.setMedia(m)
            m.release()
            player.play()
        } catch (e: Exception) { }
    }

    private fun applyPageVideo() {
        if (!started) return
        when (currentPage) {
            0 -> { bindVideo(false); startLivePreview() }
            1 -> {
                bindVideo(true)
                if (videoBox.width == 0 || videoBox.height == 0) {
                    // السطح لسه ما اتقاسش بعد تغيير الاتجاه: نستنى دورة رسم واحدة
                    videoBox.post { if (currentPage == 1) applyPageVideo() }
                    return
                }
                if (previewActive || stopped) {
                    previewActive = false
                    current?.let { startStream(it) }
                }
            }
        }
    }

    // ───── شريط القنوات على المشغّل ─────

    private fun startCapture(action: String) {
        if (action == CaptureService.ACTION_STOP) {
            try { startService(Intent(this, CaptureService::class.java).setAction(action)) } catch (e: Exception) { }
            return
        }
        pendingCapture = action
        val needsMic = action == CaptureService.ACTION_REC_VIDEO || action == CaptureService.ACTION_REC_AUDIO
        if (needsMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            launchProjection()
        }
    }

    private fun launchProjection() {
        if (pendingCapture.isEmpty()) return
        try {
            askProjection.launch(projMgr.createScreenCaptureIntent())
        } catch (e: Exception) {
            pendingCapture = ""
            toast("التقاط الشاشة مش متاح على الجهاز ده")
        }
    }

    private fun onCaptureMsg(msg: String) {
        when {
            msg.startsWith("shot-ok") -> toast("اتحفظت اللقطة في " + msg.substringAfter(':', "Pictures/SatLive"))
            msg == "shot-fail" -> toast("تعذّر حفظ اللقطة")
            msg == "rec-start" -> { toast("بدأ التسجيل — زر الإيقاف في الإشعار أو من الشريط"); refreshStrip(items()) }
            msg == "rec-stop" -> { toast("خلص التسجيل"); refreshStrip(items()) }
            msg.startsWith("rec-saved") -> toast("اتحفظ في " + msg.substringAfter(':', ""))
            msg.startsWith("fail:") -> toast(msg.removePrefix("fail:"))
        }
    }

    /**
     * شريطين على حافة الفيديو، شفافين وبيتلموا مع بعض بضغطة أو بعد ثانيتين:
     * فوق: أيقونات القنوات مفرودة، وتحت: صف صغير بأدوات البث (بفر، لقطة، تسجيل فيديو، تسجيل صوت).
     */
    private fun refreshStrip(list: List<Channel>) {
        // حارس: أي عطل في الشريط بيخفيه ويسيب التطبيق فاتح، مش بيوقّعه
        try {
            buildStrip(list)
        } catch (e: Throwable) {
            try { if (::listOverlay.isInitialized) listOverlay.visibility = View.GONE } catch (t: Throwable) { }
        }
    }

    private fun buildStrip(list: List<Channel>) {
        if (!::stripRow.isInitialized || !::toolRow.isInitialized) return
        stripRow.removeAllViews()
        val max = 12
        for (c in list.take(max)) {
            val cell = TextView(this).apply {
                text = if (c.idx == 0) "●" else if (c.radio) "📻" else c.idx.toString()
                textSize = 11f
                setTextColor(if (c.idx == current?.idx) Color.parseColor("#FF9800") else Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 1
                background = UiKit.grad(
                    this@MainActivity, Color.parseColor("#55000000"), Color.parseColor("#33000000"),
                    Color.parseColor("#66FFFFFF"), true, 0
                )
                setOnClickListener { Clicks.tick(this@MainActivity); hideList(); play(c, true) }
            }
            stripRow.addView(cell, LinearLayout.LayoutParams(0, dp(26), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        if (list.size > max) {
            stripRow.addView(TextView(this).apply {
                text = "+${list.size - max}"
                textSize = 10f; setTextColor(Color.parseColor("#CFD0DA")); gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, dp(26), 0.8f))
        }

        toolRow.removeAllViews()
        val cell = LinearLayout.LayoutParams(dp(46), dp(26)).apply { setMargins(dp(3), 0, dp(3), 0) }

        toolRow.addView(stripIcon("🎚", false) {
            bumpBuffer()
            toast("تأخير البث: ${store.delaySec} ث")
        }.apply {
            setOnLongClickListener { resetBuffer(); toast("تأخير البث: ${store.delaySec} ث"); true }
        }, cell)

        toolRow.addView(stripIcon("📷", false) { startCapture(CaptureService.ACTION_SHOT) }, cell)

        val recVideo = CaptureService.recordingVideo
        toolRow.addView(stripIcon("⏺", recVideo) {
            startCapture(if (recVideo) CaptureService.ACTION_STOP else CaptureService.ACTION_REC_VIDEO)
        }, cell)

        val recAudio = CaptureService.recordingAudio
        toolRow.addView(stripIcon("🎙", recAudio) {
            startCapture(if (recAudio) CaptureService.ACTION_STOP else CaptureService.ACTION_REC_AUDIO)
        }, cell)
    }

    private fun stripIcon(t: String, active: Boolean, a: () -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 12f; gravity = Gravity.CENTER
        setTextColor(if (active) Color.parseColor("#FF5252") else Color.WHITE)
        background = UiKit.grad(
            this@MainActivity,
            if (active) Color.parseColor("#66FF5252") else Color.parseColor("#66000000"),
            Color.parseColor("#33000000"), Color.parseColor("#66FFFFFF"), true, 0
        )
        setOnClickListener { Clicks.tick(this@MainActivity); a() }
    }

    /** صف واحد أفقي: كل قناة شريحة صغيرة برقمها واسمها، وتنضغط تشغّل. */
    inner class StripAdapter : RecyclerView.Adapter<StripAdapter.VH>() {
        private var data: List<Channel> = emptyList()
        private var cur = -1

        fun submit(d: List<Channel>, c: Int) {
            data = d; cur = c; notifyDataSetChanged()
        }

        inner class VH(val box: LinearLayout, val num: TextView, val name: TextView) :
            RecyclerView.ViewHolder(box)

        override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
            val ctx = p.context
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(4), dp(8), dp(4))
                layoutParams = RecyclerView.LayoutParams(dp(92), dp(54)).apply { setMargins(dp(3), 0, dp(3), 0) }
                background = UiKit.grad(this@MainActivity, Color.parseColor("#E61A1C2E"), Color.parseColor("#E60B0C16"), Color.parseColor("#66595C80"), false, 16)
                isClickable = true
            }
            val num = TextView(ctx).apply {
                textSize = 14f; setTextColor(Color.parseColor("#FFB74D")); gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            val name = TextView(ctx).apply {
                textSize = 10f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            box.addView(num, LinearLayout.LayoutParams(MATCH, WRAP))
            box.addView(name, LinearLayout.LayoutParams(MATCH, WRAP))
            return VH(box, num, name)
        }

        override fun getItemCount() = data.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val c = data[pos]
            h.num.text = if (c.idx == 0) "●" else c.idx.toString()
            h.name.text = cleanChannelName(c.name)
            h.box.alpha = if (c.idx == cur) 1f else 0.8f
            h.box.setOnClickListener {
                Clicks.tick(this@MainActivity)
                hideList()
                play(c, true)
            }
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

        inner class VH(val row: LinearLayout, val num: TextView, val name: TextView, val rate: TextView) :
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
            // اسم القناة في سطر واحد دايماً: يصغّر شوية وبعدين يتقصّر بنقط، وارتفاع الصف ثابت
            val name = TextView(ctx).apply {
                setTextColor(Color.WHITE)
                textSize = 16f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    this, 11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP
                )
            }
            val rate = TextView(ctx).apply { textSize = 12f }
            row.addView(num, LinearLayout.LayoutParams(dp(36), WRAP))
            row.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(rate, LinearLayout.LayoutParams(WRAP, WRAP))
            return VH(row, num, name, rate)
        }

        override fun getItemCount() = data.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val c = data[pos]
            h.num.text = if (c.idx == 0) "●" else c.idx.toString()
            val sameTp = tvTp >= 0 && c.tp == tvTp && c.idx != 0
            h.name.text = (if (sameTp) "● " else "") + (if (c.radio) "📻 " else "") + cleanChannelName(c.name)
            h.name.setTextColor(if (sameTp) Color.parseColor("#A5D6A7") else Color.WHITE)
            val r = if (c.radio) null else rt[c.idx]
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
            h.row.setOnClickListener { play(c, true) }
        }
    }
}

class PagesAdapter(private val views: List<View>) : RecyclerView.Adapter<PagesAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v)

    override fun getItemCount() = views.size
    override fun getItemViewType(position: Int) = position

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = views[viewType]
        (v.parent as? ViewGroup)?.removeView(v)
        v.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {}
}
