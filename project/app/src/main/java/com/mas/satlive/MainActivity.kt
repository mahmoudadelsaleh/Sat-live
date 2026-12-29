package com.mas.satlive

import android.Manifest
import android.app.Activity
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
import android.graphics.Typeface
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Rational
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
import androidx.core.content.ContextCompat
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

data class Channel(
    val idx: Int, val name: String, val id: Int = -1, val handle: Int = -1, val tp: Int = -1,
    val isRadio: Boolean = false, val num: Int = -1,
    /** معرّف الخدمة على Enigma2 (الحقل الرابع في مرجع الخدمة). اختياري ويُحفظ كحقل ثامن. */
    val sid: String = ""
)
data class Rate(val kbps: Int, val gapMs: Int)

class Store(ctx: Context) {
    private val app: Context = ctx.applicationContext
    private val p = ctx.getSharedPreferences("satlive", Context.MODE_PRIVATE)
    private fun s(k: String, d: String): String = p.getString(k, d) ?: d
    private fun ps(k: String, v: String) { p.edit().putString(k, v).apply() }
    private fun i(k: String, d: Int): Int = p.getInt(k, d)
    private fun pi(k: String, v: Int) { p.edit().putInt(k, v).apply() }

    var host: String
        get() = s("host", "192.168.1.88")
        set(v) {
            ps("host", v.trim())
            // البروفايل النشط يمشي ورا العنوان الجديد، وإلا الروابط تفضل على القديم
            Profiles.syncHost(app, v.trim())
        }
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

    /** وضع الرسيفر: -1 غير معروف، 0 تلفزيون، 1 راديو. */
    var rxMode: Int
        get() = i("rxmode", -1)
        set(v) { pi("rxmode", v) }

    /** آخر عدد قنوات قرأناه من الرسيفر، حتى لا نجلب القوائم مرتين بلا تغيير. */
    var tvCount: Int
        get() = i("tvcount", -1)
        set(v) { pi("tvcount", v) }

    var radioCount: Int
        get() = i("radiocount", -1)
        set(v) { pi("radiocount", v) }

    /** الدخول التلقائي في صورة داخل صورة عند الخروج من التطبيق أثناء المشاهدة. */
    var pipAuto: Boolean
        get() = p.getBoolean("pipauto", true)
        set(v) { p.edit().putBoolean("pipauto", v).apply() }

    /** شارة الراديو العائمة فوق شاشة الراديو — بتتطفي من الإعدادات. */
    var radioBadge: Boolean
        get() = p.getBoolean("radiobadge", true)
        set(v) { p.edit().putBoolean("radiobadge", v).apply() }

    /** ركن الشارة: 0 أعلى يمين، 1 أعلى يسار، 2 أسفل يمين، 3 أسفل يسار. */
    var badgeCorner: Int
        get() = i("badgecorner", 3)
        set(v) { pi("badgecorner", v) }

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
                        a.getOrNull(4)?.toIntOrNull() ?: -1,
                        a.getOrNull(5) == "1",
                        a.getOrNull(6)?.toIntOrNull() ?: -1,
                        a.getOrNull(7) ?: ""
                    )
                }
            }
            return if (l.isEmpty()) (1..7).map { Channel(it, "CHANNEL$it") } else l
        }
        set(v) {
            ps("channels", v.joinToString("\n") {
                "${it.idx}|${it.name.replace('\n', ' ').replace('|', '/')}|${it.id}|${it.handle}|${it.tp}|${if (it.isRadio) 1 else 0}|${it.num}|${it.sid.replace('|', '/')}"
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

    /**
     * رابط البث: لو فيه بروفايل رسيفر نشط نستخدم قالبه (Availink أو Enigma2 أو غيره)،
     * وإلا نرجع للسلوك القديم: رقم القناة الحقيقي (id) إن وُجد، وإلا ترتيبها في القائمة.
     */
    fun url(ch: Channel): String {
        val prof = Profiles.active(app)
        // القالب بيحدد شكل الرابط بس؛ العنوان بيتقرأ من إعدادات الرسيفر في لحظة الاستخدام
        if (prof != null && prof.template.isNotBlank()) return Profiles.buildUrl(prof.copy(host = host), ch)
        return url(if (ch.id >= 0) ch.id else ch.idx)
    }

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

    /**
     * صفّ مثبّت فوق القائمة للقناة أو المحطة الشغالة في الرسيفر.
     * مش جزء من التخزين ولا من الترقيم، ومش بيتحسب في أي عملية على القنوات.
     */
    private val PINNED_IDX = -777
    @Volatile private var pinned: Channel? = null

    private lateinit var store: Store
    private lateinit var libVLC: LibVLC
    private lateinit var player: MediaPlayer
    private lateinit var vlcLayout: VLCVideoLayout
    private lateinit var videoBox: VideoWindow
    private lateinit var pageColumn: LinearLayout
    private lateinit var remoteList: RecyclerView
    private lateinit var tvList: RecyclerView
    private lateinit var radioList: RecyclerView
    private lateinit var remoteAdapter: ChannelAdapter
    private lateinit var tvAdapter: ChannelAdapter
    private lateinit var radioAdapter: ChannelAdapter
    private var pageViews: List<View> = emptyList()
    private lateinit var panel: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var spinner: ProgressBar
    private lateinit var nowPlaying: TextView
    private lateinit var btnMute: TextView
    private lateinit var btnBuf: TextView
    private lateinit var btnPlay: TextView
    private lateinit var btnPlayPanel: TextView
    private var userPaused = false
    private val catNames = arrayOf("أخبار", "رياضة", "دراما", "أفلام", "وثائقي", "ديني")
    private val catIcons = arrayOf("📰", "⚽", "🎭", "🎬", "🌍", "🕌")
    private var catFilter = -1          // -1 الكل، 0..5 تصنيف، 9 كل المفضلات
    private var typeFilter = 0          // 0 = تلفزيون، 1 = راديو
    private var touchLocked = false
    private var lockOverlay: View? = null
    private var favs: MutableMap<String, Int> = mutableMapOf()
    private lateinit var chipsBar: android.widget.HorizontalScrollView
    private lateinit var typeBar: LinearLayout
    private val chips = ArrayList<TextView>()
    private val typeBtns = ArrayList<TextView>()
    private lateinit var btnPrevOv: TextView
    private lateinit var btnNextOv: TextView
    private lateinit var adapter: ChannelAdapter
    private lateinit var btnTp: TextView
    private lateinit var btnMode: TextView
    private lateinit var header: LinearLayout
    private lateinit var hdrSub: TextView
    private lateinit var tabs: LinearLayout
    private lateinit var tabViews: List<TextView>
    private lateinit var pager: StripPager
    private lateinit var remotePage: RemoteView
    private lateinit var tvPage: TvPageView
    private lateinit var gxPage: GxPageView
    private lateinit var padPage: GamepadPageView
    private lateinit var macroPage: MacroPageView
    private var activationPanel: ActivationPanel? = null
    private lateinit var btnFloat: TextView
    private val pollHandler = Handler(Looper.getMainLooper())
    private var syncRunnable: Runnable? = null
    private var startupSynced = false
    @Volatile private var switching = false
    @Volatile private var lastSwitchAt = 0L
    private lateinit var btnOrient: TextView
    private lateinit var btnAspect: TextView
    private lateinit var topBar: LinearLayout
    private lateinit var btnListOv: TextView
    private lateinit var btnRec: TextView
    private lateinit var btnShot: TextView
    private lateinit var btnPip: TextView
    private lateinit var radioStage: RadioStage
    private lateinit var pipCard: RadioPipCard
    private lateinit var radioBadge: RadioBadge
    private var overlayList: ChannelOverlay? = null
    private var pipMode = false
    private var pendingCapture = 0
    private var scanCancel = false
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
    private var lastRadio = false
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

    private val pickM3u = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val t = try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            } catch (e: Exception) { null }
            if (t != null) importM3u(t)
        }
    }

    /** نتيجة إذن التقاط الشاشة: نشغّل خدمة التسجيل أو نأخذ لقطة. */
    private val askCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val d = res.data
        if (res.resultCode == Activity.RESULT_OK && d != null) {
            val i = Intent(this, ScreenCaptureService::class.java).apply {
                action = if (pendingCapture == 2) ScreenCaptureService.ACTION_SHOT else ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_CODE, res.resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, d)
            }
            try {
                ContextCompat.startForegroundService(this, i)
            } catch (e: Exception) {
                toast("تعذّر بدء التقاط الشاشة")
            }
        } else {
            toast("تم إلغاء إذن التقاط الشاشة")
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
        // البروفايل النشط هو المصدر: نزامن الآيبي والبورت مع الإعدادات القديمة
        Profiles.active(this)?.let { pf ->
            if (pf.host.isNotBlank()) {
                store.host = pf.host
                if (pf.protocol == Protocols.AVAILINK) store.webPort = pf.port
                ReceiverApi.reset()
            }
        }
        // 1.4.4: تنظيف محطات الراديو القديمة اللي اتخزنت بأسماء قنوات التلفزيون (خلل 1.4.3)
        run {
            val tv = store.channels.filter { !it.isRadio }
            val rd = store.channels.filter { it.isRadio }
            if (rd.isNotEmpty() && tv.isNotEmpty()) {
                val tvn = tv.map { it.name.lowercase().replace(Regex("\\s+"), " ").trim() }.toSet()
                val hits = rd.count { tvn.contains(it.name.lowercase().replace(Regex("\\s+"), " ").trim()) }
                if (hits * 4 >= rd.size * 3) {
                    store.channels = tv
                    store.radioCount = 0
                }
            }
        }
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
        pageColumn = root

        // الفيديو
        // نافذة الفيديو مكوّن مستقل: ليها حالتها وأبعادها، والتاب مجرد حاوية
        videoBox = VideoWindow(this).apply { setBackgroundColor(Color.BLACK) }
        vlcLayout = VLCVideoLayout(this)
        videoBox.addView(vlcLayout, FrameLayout.LayoutParams(MATCH, MATCH))
        spinner = ProgressBar(this).apply { visibility = View.GONE }
        videoBox.addView(spinner, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        radioStage = RadioStage(this).apply { visibility = View.GONE }
        videoBox.addView(radioStage, FrameLayout.LayoutParams(MATCH, MATCH))
        // كارت الراديو في صورة داخل صورة: بيغطي النافذة بدل آخر صورة تلفزيون مجمّدة
        pipCard = RadioPipCard(this).apply { visibility = View.GONE }
        videoBox.addView(pipCard, FrameLayout.LayoutParams(MATCH, MATCH))
        // شارة عائمة صغيرة: بتتبدّل بين الصورة وكلمة «راديو» + اسم المحطة ورقمها
        radioBadge = RadioBadge(this).apply {
            visibility = View.GONE
            alpha = 0.82f
            onCorner = { c -> store.badgeCorner = c }
        }
        videoBox.addView(radioBadge, FrameLayout.LayoutParams(WRAP, WRAP))
        nowPlaying = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#99000000"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        videoBox.addView(nowPlaying, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START))
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun topBtn(t: String, size: Float, a: () -> Unit): TextView = TextView(this).apply {
            text = t; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(9), dp(3), dp(9), dp(3))
            background = UiKit.grad(this@MainActivity, Color.parseColor("#B3101020"), Color.parseColor("#B3000000"),
                Color.parseColor("#66FFFFFF"), false, 18)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                Clicks.tick(this@MainActivity)
                a()
            }
        }
        fun topLp() = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(4) }
        btnListOv = topBtn("☰", 17f) { toggleChannelOverlay() }
        btnRec = topBtn("⏺", 15f) { if (ScreenCaptureService.recording) stopCapture() else startCapture(true) }
        btnShot = topBtn("📷", 14f) { startCapture(false) }
        btnPip = topBtn("⧉", 16f) { enterPip() }
        // زر الأيقونة العائمة للراديو بس — التلفزيون ليه زر التصغير ⧉
        btnFloat = topBtn("📻", 14f) { showRadioFloat() }
        btnFloat.visibility = View.GONE
        topBar.addView(btnListOv, topLp())
        topBar.addView(btnRec, topLp())
        topBar.addView(btnShot, topLp())
        topBar.addView(btnPip, topLp())
        val btnBig = topBtn("⛶", 17f) { toggleFullscreen() }
        btnBig.setOnLongClickListener {
            Clicks.tick(this@MainActivity)
            videoBox.toggleRotate()
            fullscreen = videoBox.state != VideoWindow.State.NORMAL
            true
        }
        topBar.addView(btnBig, topLp())
        topBar.addView(btnFloat, topLp())
        videoBox.addView(topBar, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.RIGHT).apply {
            topMargin = dp(2); rightMargin = dp(4)
        })
        btnAspect = TextView(this).apply {
            text = "◫"; textSize = 22f; setTextColor(Color.WHITE)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener { cycleScale() }
        }
        videoBox.addView(btnAspect, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.LEFT))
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
        setupVideoGestures()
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
        // مساحة محجوزة في العمود بنفس ارتفاع النافذة في وضعها العادي
        root.addView(View(this), LinearLayout.LayoutParams(MATCH, dp(230)))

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
        btnMode = btn("") { toggleMode() }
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
        val rel = catNames.size - 1
        val chipDefs = listOf(
            Pair("الكل", -1),
            Pair("${catIcons[rel]} ${catNames[rel]}", rel),
            Pair("★ المفضلة", 9)
        ) + catNames.indices.filter { it != rel }.map { Pair("${catIcons[it]} ${catNames[it]}", it) }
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
        typeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((i, label) in listOf("📺 تلفزيون", "📻 راديو").withIndex()) {
            val t = TextView(this).apply {
                text = label; textSize = 13f; gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener { switchType(i) }
            }
            typeBtns.add(t)
            typeBar.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) })
        }
        val btnFetchList = TextView(this).apply {
            text = "⟳"; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                chooseFetch()
            }
        }
        val btnDelList = TextView(this).apply {
            text = "🗑"; textSize = 14f; setTextColor(Color.parseColor("#EF9A9A")); gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                confirmDelete(typeFilter == 1)
            }
        }
        typeBar.addView(btnFetchList, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(2), 0, dp(2), 0) })
        typeBar.addView(btnDelList, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(2), 0, dp(6), 0) })
        root.addView(typeBar, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(chipsBar, LinearLayout.LayoutParams(MATCH, WRAP))
        updateChips()
        updateTypeBtns()
        root.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        remotePage = RemoteView(this, object : RemoteView.Host {
            override fun requestLogo(name: String) { logoTarget = name; pickLogo.launch(arrayOf("image/*")) }
            override fun remoteVisible(): Boolean = started
            override fun onCurrent(cur: CurChannel?) { updateHeader(cur) }
            override fun streaming(): Boolean = viewerOpened && !stopped
        }, compact = true)

        // الصفحات الأصلية دايماً موجودة. أي صفحة جديدة تفشل في البناء ما تمنعش التطبيق من الفتح.
        // الترتيب: الريموت، المشاهدة، ريموت جوجل تي في، الضبط، طريقة التشغيل، التفعيل، عن البرنامج.
        // أربع تابات: الريموت، مشغل الفيديو، طريقة العمل، التفعيل
        val pages = mutableListOf<View>()
        val titles = mutableListOf<String>()
        try {
            pages.add(buildRemoteTab()); titles.add("الريموت")
            pages.add(buildPlayerTab()); titles.add("مشغل الفيديو")
            pages.add(ScrollView(this).apply {
                setBackgroundColor(Color.parseColor("#0F0E2A"))
                addView(InfoPages.help(this@MainActivity))
            }); titles.add("طريقة العمل")
            activationPanel = ActivationPanel(this) { refreshList() }
            pages.add(ScrollView(this).apply {
                setBackgroundColor(Color.parseColor("#0F0E2A"))
                addView(activationPanel!!.view)
            }); titles.add("التفعيل")
        } catch (t: Throwable) {
            Log.e("SatLive", "تعذّر بناء التابات", t)
            pages.clear(); pages.add(remotePage); pages.add(root)
            titles.clear(); titles.add("الريموت"); titles.add("المشاهدة")
        }

        // كل التابات ظاهرة بعرض متساوٍ، مش شريط بيتسحب ويخفي بعضها. صفّين في شريط واحد
        // تحت الصفحات، فكل ريموت ياخد المساحة اللي فوق الشريط كاملة.
        tabs = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(4))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        tabViews = titles.mapIndexed { i, title ->
            TextView(this).apply {
                text = title; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 2
                minHeight = dp(40)
                setPadding(dp(2), dp(4), dp(2), dp(4))
                background = UiKit.keyBg(this@MainActivity, Color.parseColor("#2A2C46"), Color.parseColor("#FF9800"), false, 10)
                elevation = dp(2).toFloat()
                isClickable = true
                setOnClickListener {
                    Clicks.tick(this@MainActivity)
                    pager.currentItem = i
                }
            }
        }
        val tabRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val tabRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        for ((i, t) in tabViews.withIndex()) {
            (if (i < 4) tabRow1 else tabRow2).addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        tabs.addView(tabRow1, LinearLayout.LayoutParams(MATCH, WRAP))
        if (tabRow2.childCount > 0) tabs.addView(tabRow2, LinearLayout.LayoutParams(MATCH, WRAP))

        pageViews = pages.toList()
        pager = StripPager(this, pages)
        pager.onPageChanged = { pos -> onPageChanged(pos) }
        // أي لمسة تبدأ على مشغّل الفيديو ملك المشغّل (ضغطة/ضغطتان/ثلاث)، مبدّل الصفحات ما بياخدهاش
        pager.swipeBlockers = listOf(chipsBar, typeBar, videoBox, radioStage)
        Log.i("SatLive", "built tabs=${titles.size} pages=${pages.size}")
        pager.post {
            Log.i("SatLive", "pager=${pager.width}x${pager.height} page0=${pages[0].width}x${pages[0].height} vis=${pages[0].visibility}")
        }

        val all = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            keepScreenOn = true
        }
        all.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))
        all.addView(pager, LinearLayout.LayoutParams(MATCH, 0, 1f))
        all.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(all)
        selectTab(0)
        // التطبيق بيفتح على تاب الريموت بالهوية مش بالرقم
        pager.post { pager.goTo(pages.indexOf(remotePage).coerceAtLeast(0), false) }

        val last = store.lastIdx
        current = allChannels().firstOrNull { it.idx == last } ?: store.channels.first()
        refreshList()
        applyOrientationForPage()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreen) toggleFullscreen() else confirmExit()
            }
        })

        ScreenCaptureService.listener = { e -> runOnUiThread { onCaptureEvent(e) } }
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
        if (::radioStage.isInitialized) radioStage.setActive(true)
        // رجعنا من الأيقونة العائمة: نقفلها ونكمّل البث اللي شغّال زي ما هو
        val cameFromFloat = RadioFloatService.running
        if (cameFromFloat) RadioFloatService.stop(this)
        RadioFloatService.onStopRequested = { stopPlayback() }
        if (!scanning && !cameFromFloat) current?.let { play(it) }
        refreshTvInfo()
        if (!startupDone) { startupDone = true; startupFlow() } else checkReceiverOnStart()
    }

    override fun onStop() {
        super.onStop()
        stopSyncPoll()
        started = false
        // لو كارت المحطة العائم شغّال، البث بيفضل شغّال في الخلفية
        if (!RadioFloatService.running) {
            stopPlayback()
            player.detachViews()
        }
        // مفيش حركة ولا مؤقّتات في الخلفية
        if (::radioStage.isInitialized) radioStage.setActive(false)
        if (::radioBadge.isInitialized) radioBadge.setActive(false)
        if (::pipCard.isInitialized) pipCard.setActive(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::radioBadge.isInitialized) radioBadge.release()
        ScreenCaptureService.listener = null
        RadioFloatService.onStopRequested = null
        if (isFinishing) ReceiverApi.logoutShared()
        player.release()
        libVLC.release()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (pipMode) return
        if (currentPage == 1 && store.orientMode == 0) {
            if (c.orientation == Configuration.ORIENTATION_LANDSCAPE) enterVideoFullscreen(false)
            else if (fullscreen) exitVideoFullscreen()
        }
    }

    // ───── التشغيل ─────

    private fun allChannels(): List<Channel> = listOf(Channel(0, allReceiverName)) + store.channels

    /** مفتاح المفضلة: نفس صيغة النسخ السابقة للتلفزيون، وبادئة مختلفة للراديو حتى لا يتعارضا. */
    private fun favKey(c: Channel) = when {
        c.isRadio && c.id >= 0 -> "ri${c.id}"
        c.isRadio -> "rx${c.idx}"
        c.id >= 0 -> "i${c.id}"
        else -> "x${c.idx}"
    }
    private fun favMask(c: Channel): Int = favs[favKey(c)] ?: 0

    private fun catOk(c: Channel): Boolean {
        if (catFilter == -1 || c.idx == 0) return true
        val m = favMask(c)
        return if (catFilter == 9) m != 0 else (((m shr catFilter) and 1) == 1)
    }

    private fun updateTypeBtns() {
        for ((i, t) in typeBtns.withIndex()) {
            val sel = i == typeFilter
            t.setTextColor(if (sel) Color.BLACK else Color.WHITE)
            t.background = if (sel)
                UiKit.grad(this, Color.parseColor("#FFB74D"), Color.parseColor("#F57C00"), Color.parseColor("#FFE0B2"), false, 20)
            else
                UiKit.grad(this, Color.parseColor("#3A3D5C"), Color.parseColor("#262840"), Color.parseColor("#55587A"), false, 20)
        }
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

    /** قائمة التلفزيون وحدها، أو محطات الراديو وحدها. */
    private fun typeList(radio: Boolean): List<Channel> = store.channels.filter { it.isRadio == radio }

    @Volatile private var numCache: Map<Int, Int> = emptyMap()

    /** أرقام كل قائمة تبدأ من ١، تُحسب مرة واحدة عند كل تحديث. */
    private fun rebuildNumbers() {
        val m = HashMap<Int, Int>()
        store.channels.filter { !it.isRadio }.forEachIndexed { i, c -> m[c.idx] = i + 1 }
        store.channels.filter { it.isRadio }.forEachIndexed { i, c -> m[c.idx] = i + 1 }
        numCache = m
    }

    /** رقم القناة داخل قائمتها: يبدأ من ١ ولا يتكرر داخل القائمة. */
    private fun numberOf(c: Channel): Int = numCache[c.idx] ?: (if (c.num > 0) c.num else c.idx)

    private fun items(): List<Channel> {
        val radio = typeFilter == 1
        val base = if (radio) typeList(true) else listOf(Channel(0, allReceiverName)) + typeList(false)
        val list = base.filter { c ->
            (filter.isBlank() || c.name.contains(filter, true) || numberOf(c).toString() == filter.trim()) &&
                !(store.hideHeavy && c.idx != 0 && store.isHeavy(c.idx, rates)) &&

                catOk(c)
        }
        val pin = pinnedFor(radio, list) ?: return list
        return listOf(pin) + list
    }

    /**
     * القناة الشغالة تتثبّت أول القائمة — بشرط إنها من نفس التبويب،
     * وإنها مش موجودة في القائمة أصلًا (عشان ما تتكرّرش).
     */
    private fun pinnedFor(radio: Boolean, list: List<Channel>): Channel? {
        val p = pinned ?: return null
        if (p.name.isBlank()) return null
        if (p.isRadio != radio) return null
        val key = p.name.trim().lowercase().replace(Regex("\\s+"), " ")
        val dup = list.any { c ->
            c.idx != 0 && ((p.id >= 0 && c.id >= 0 && c.id == p.id) ||
                c.name.trim().lowercase().replace(Regex("\\s+"), " ") == key)
        }
        return if (dup) null else p
    }

    private fun refreshList() {
        rebuildNumbers()
        adapter.submit(items(), rates, store.thresholdKbps, current?.idx ?: -1)
        submitPanes()
        updateRadioStage()
    }

    private fun tvChannels(): List<Channel> {
        val pin = pinned
        return (if (pin != null && !pin.isRadio) listOf(pin) else emptyList()) + store.channels.filter { !it.isRadio }
    }

    private fun radioChannels(): List<Channel> = store.channels.filter { it.isRadio }

    /** القوائم الثلاث الجديدة (تاب الريموت، وقنوات ومحطات تاب المشغل) بتتحدّث مع بعض. */
    /** التحديد بيتحرّك في كل القوائم (تاب الريموت وقنوات ومحطات تاب المشغل) مع بعض. */
    private fun setCurrentEverywhere(idx: Int) {
        adapter.setCurrent(idx)
        if (::tvAdapter.isInitialized) {
            tvAdapter.setCurrent(idx)
            radioAdapter.setCurrent(idx)
            remoteAdapter.setCurrent(idx)
        }
    }

    private fun submitPanes() {
        if (!::tvAdapter.isInitialized) return
        val cur = current?.idx ?: -1
        tvAdapter.submit(tvChannels(), rates, store.thresholdKbps, cur)
        radioAdapter.submit(radioChannels(), rates, store.thresholdKbps, cur)
        remoteAdapter.submit(if (typeFilter == 1) radioChannels() else tvChannels(), rates, store.thresholdKbps, cur)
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
                    // تغيّر آيبي الرسيفر: البث الحالي لازم يتعاد على العنوان الجديد من غير ما يلمس حاجة
                    if (started && !stopped) current?.let { startStream(it) }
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
            if (!store.imported) {
                importFromReceiver(2, true)
            } else {
                // ٥) لا نجلب القنوات مرتين إلا لو تغيّر عددها على الرسيفر
                val api = ReceiverApi.shared(this)
                var need = false
                try {
                    val tvN = api.fetchCount(false)
                    if (tvN != null) {
                        if (store.tvCount >= 0 && tvN != store.tvCount) need = true else store.tvCount = tvN
                    }
                    // عدد الراديو ما بيتقاسش بنفس الطريقة (القائمة بتتعلّم أو بتتجاب صراحة)
                } catch (e: Exception) { }
                if (need) importFromReceiver(2, true)
            }
        }
    }

    private fun onPageChanged(pos: Int) {
        pager.isUserInputEnabled = pos != 1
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
            // أثناء البث مفيش طلب من عندنا؛ اللي معروف عن القناة موجود عندنا بالفعل
            if (stopped) remotePage.refreshNow()
        }
        if (pos == 0 || pos == 1) startSyncPoll() else stopSyncPoll()
        if (pos == 2 && ::tvPage.isInitialized) tvPage.onShown()
        if (pos == 3) activationPanel?.refresh()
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

    private fun checkReceiverOnStart() {
        thread { if (!Discovery.reachable(store.host, store.webPort)) autoDiscover(true) }
    }

    private var loginErrorShown = false

    /** سبب فشل الدخول على الرسيفر، أو null لو الدخول سليم. */
    private fun loginProblem(api: ReceiverApi): String? {
        val r = api.lastLogin ?: return null
        if (r.code in 200..399) return null
        return when (r.code) {
            401, 403 -> "اسم المستخدم أو الباسورد غير صحيح، راجعها في الإعدادات"
            -1 -> "تعذّر الوصول للرسيفر\n${api.lastUrl}\n${r.body}"
            else -> "الرسيفر رفض الدخول (${r.code})"
        }
    }

    private fun refreshTvInfo() {
        thread {
            val api = ReceiverApi.shared(this)
            val cur = api.currentChannel()
            val err = loginProblem(api)
            runOnUiThread {
                updateHeader(cur)
                if (cur == null && err != null && !loginErrorShown) {
                    loginErrorShown = true
                    toast(err)
                }
            }
        }
    }

    private fun norm(x: String) = x.lowercase().replace(Regex("\\s+"), " ").trim()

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
            if (cur.service == 2 && store.autoRadio && started && licState?.viewing != false) {
                pager.currentItem = 1
                if (!userPaused) playPinned()
            }
        }
    }

    /** متابعة القناة الحالية كل ٦ ثوانٍ وانت على تاب الريموت أو المشاهدة. */
    private fun startSyncPoll() {
        stopSyncPoll()
        // أثناء البث مفيش أي استعلام دوري: الرسيفر بيتفرّغ للبث، وأزرار الريموت شغّالة عادي
        if (started && !stopped) return
        val r = object : Runnable {
            override fun run() {
                if (started && !scanning && stopped) {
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

    // ───── التابات الأربعة الجديدة ─────

    /** تاب الريموت: ريموت حقيقي على اليمين، وعلى الشمال أيقونتان 📺 📻 فوق قائمة القنوات أو المحطات. */
    private fun buildRemoteTab(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        row.addView(remotePage, LinearLayout.LayoutParams(0, MATCH, 1.2f))
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val icons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        icons.addView(fetchIcon("📺") {
            // نفس مسار القائمة ☰ المعروف: اختيار النوع ثم الجلب
            Log.i("SatLive", "زر 📺: جلب قنوات التلفزيون")
            typeFilter = 0
            updateTypeBtns()
            refreshList()
            toast("جارٍ جلب قنوات التلفزيون…")
            importFromReceiver(0)
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        icons.addView(fetchIcon("📻") {
            Log.i("SatLive", "زر 📻: جلب محطات الراديو")
            typeFilter = 1
            updateTypeBtns()
            refreshList()
            toast("جارٍ جلب محطات الراديو…")
            importFromReceiver(1)
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        left.addView(icons, LinearLayout.LayoutParams(MATCH, WRAP))
        remoteAdapter = ChannelAdapter()
        remoteList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.remoteAdapter
        }
        left.addView(remoteList, LinearLayout.LayoutParams(MATCH, 0, 1f))
        row.addView(left, LinearLayout.LayoutParams(0, MATCH, 1f))
        return row
    }

    /** أيقونة جلب مجسّمة: 📺 للقنوات، 📻 للمحطات. */
    private fun fetchIcon(label: String, a: () -> Unit): TextView = TextView(this).apply {
        text = label; textSize = 22f; gravity = Gravity.CENTER
        background = UiKit.keyBg(this@MainActivity, Color.parseColor("#2A2C46"), Color.parseColor("#FF9800"), false, 14)
        elevation = dp(3).toFloat()
        isClickable = true
        setPadding(dp(2), dp(10), dp(2), dp(10))
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            Clicks.tick(this@MainActivity)
            a()
        }
    }

    /**
     * تاب مشغل الفيديو: النافذة ٣٥٪ من الأعلى، وتحتها شريط تحكّم في النافذة بس،
     * والباقي مقسوم مستطيلين: قنوات التلفزيون ومحطات الراديو.
     */
    private fun buildPlayerTab(): View {
        val videoH = (resources.displayMetrics.heightPixels * 35) / 100
        val page = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0F0E2A")) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        col.addView(View(this), LinearLayout.LayoutParams(MATCH, videoH))
        col.addView(buildWindowControls(), LinearLayout.LayoutParams(MATCH, WRAP))
        tvAdapter = ChannelAdapter()
        radioAdapter = ChannelAdapter()
        tvList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.tvAdapter
        }
        radioList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.radioAdapter
        }
        val panes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        panes.addView(listPane("📺 القنوات", tvList), LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        panes.addView(listPane("📻 المحطات", radioList), LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        col.addView(panes, LinearLayout.LayoutParams(MATCH, 0, 1f))
        page.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        page.addView(videoBox, FrameLayout.LayoutParams(MATCH, videoH, Gravity.TOP))
        videoBox.setNormalHeight(videoH)
        videoBox.videoLayer = vlcLayout
        return page
    }

    private fun listPane(title: String, rv: RecyclerView): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = UiKit.grad(this@MainActivity, Color.parseColor("#1A1B30"), Color.parseColor("#101124"), Color.parseColor("#3A3C58"), false, 12)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        box.addView(TextView(this).apply {
            text = title; textSize = 12f; setTextColor(Color.parseColor("#FF9800"))
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(rv, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return box
    }

    /** شريط تحكّم نافذة الفيديو بس: تشغيل/إيقاف، تكبير، لف، مقياس الصورة، صورة داخل صورة، السابق/التالي، البفر. */
    private fun buildWindowControls(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        fun btn(label: String, a: () -> Unit): TextView = TextView(this).apply {
            text = label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = UiKit.keyBg(this@MainActivity, Color.parseColor("#2A2C46"), Color.parseColor("#FF9800"), false, 12)
            elevation = dp(3).toFloat()
            isClickable = true
            setPadding(dp(2), dp(9), dp(2), dp(9))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                Clicks.tick(this@MainActivity)
                a()
            }
        }
        val items: List<Pair<String, () -> Unit>> = listOf(
            "⏯" to { togglePlay(); revealPlay() },
            "⛶" to { toggleFullscreen() },
            "⟳" to { videoBox.toggleRotate(); fullscreen = videoBox.state != VideoWindow.State.NORMAL },
            "◫" to { cycleScale() },
            "⧉" to { enterPip() },
            "‹" to { step(-1) },
            "›" to { step(1) },
            "بفر+" to { bumpBuffer() }
        )
        for (item in items) {
            row.addView(btn(item.first) { item.second() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        return row
    }

    private fun showMenu() {
        val labels = arrayOf(
            "الريموت", "المشاهدة", "الضبط", "ريموت جوجل تي في", "ريموت GX", "ذراع الألعاب", "الريموت المبرمج",
            "جلب القنوات من الرسيفر", "حذف كل قنوات التلفزيون", "حذف كل محطات الراديو",
            "تسجيل الشاشة أو لقطة", "صورة داخل صورة",
            "ريموت Qmax GX6605", "ريموت Google TV", "ذراع الألعاب",
            "ضبط الطبق", "مشاركة صور وفيديو", "تشخيص الرسيفر", "الاشتراك والتفعيل",
            "طريقة التشغيل", "عن البرنامج والمطوّر",
            "الرسيفر والبروفايلات", "الريموت المبرمج", "مسح الشبكة على مراحل", "خروج"
        )
        AlertDialog.Builder(this)
            .setTitle("SatLiveMas")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> pager.currentItem = 0
                    1 -> pager.currentItem = 1
                    2 -> pager.currentItem = 3
                    3 -> pager.currentItem = 2
                    4 -> startActivity(Intent(this, GmRemoteActivity::class.java))
                    5 -> startActivity(Intent(this, GamepadActivity::class.java))
                    6 -> startActivity(Intent(this, RemoteMapActivity::class.java))
                    7 -> chooseFetch()
                    8 -> confirmDelete(false)
                    9 -> confirmDelete(true)
                    10 -> chooseCapture()
                    11 -> enterPip()
                    12 -> startActivity(Intent(this, GmRemoteActivity::class.java))
                    13 -> startActivity(Intent(this, TvRemoteActivity::class.java))
                    14 -> startActivity(Intent(this, GamepadActivity::class.java))
                    15 -> startActivity(Intent(this, SignalActivity::class.java).putExtra("idx", current?.idx ?: 0))
                    16 -> startActivity(Intent(this, MediaShareActivity::class.java))
                    17 -> startActivity(Intent(this, DiagActivity::class.java))
                    18 -> pager.currentItem = 5
                    19 -> pager.currentItem = 4
                    20 -> pager.currentItem = 6
                    21 -> startActivity(Intent(this, ProfileActivity::class.java))
                    22 -> startActivity(Intent(this, RemoteMapActivity::class.java))
                    23 -> startActivity(Intent(this, ScanActivity::class.java))
                    24 -> confirmExit()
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
        btnMode.text = if (store.syncReceiver) "مع التلفاز" else "محلي فقط"
        btnOrient.text = when (store.orientMode) { 1 -> "أفقي مثبّت"; 2 -> "رأسي مثبّت"; else -> "تدوير تلقائي" }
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
                showHint("⏳ جارٍ تبديل القناة…")
                pollHandler.postDelayed({
                    if (switching) {
                        switching = false
                        lastSwitchAt = System.currentTimeMillis()
                        showHint("الرسيفر ما استجابش — القناة اتغيّرت على الهاتف بس")
                    }
                }, 9000)
                rxExec.execute {
                    val api = ReceiverApi.shared(this)
                    var switchedOk = false
                    try {
                        // ٣) نضبط الرسيفر على راديو أو تلفزيون أولاً، ثم نرسل رقم القناة
                        ensureReceiverMode(api, ch.isRadio)
                        val sameTp = !ch.isRadio && ch.tp >= 0 && ch.tp == tvTp
                        var ok = false
                        if (sameTp) ok = api.switchChannel(ch).ok
                        val num = if (ch.num > 0) ch.num else numberOf(ch)
                        if (!ok) ok = api.sendChannelNumber(num, store.okAfterDigits) { token != switchToken }
                        switchedOk = ok
                        if (ok && ch.tp >= 0) runOnUiThread { tvTp = ch.tp; refreshList() }
                        if (ok && token == switchToken) runOnUiThread { remotePage.refreshNow() }
                    } catch (e: Exception) {
                        switchedOk = false
                    } finally {
                        lastSwitchAt = System.currentTimeMillis()
                        switching = false
                        val done = switchedOk
                        runOnUiThread { showHint(if (done) "تم تبديل القناة" else "الرسيفر ما استجابش — جرّب تاني") }
                    }
                }
            } else if (ch.tp >= 0 && tvTp >= 0 && ch.tp != tvTp) {
                toast("هذه القناة على تردد مختلف عن قناة التلفاز، قد تتأثر أو لا تعمل")
            }
        }
        startStream(ch)
    }

    /**
     * يضبط الرسيفر على تلفزيون أو راديو قبل اختيار القناة.
     * الوضع بقى مقروء من رد الرسيفر نفسه (service في /json/channel/current) وبيتحدّث مع كل قراءة،
     * فما بنضغطش tv_radio إلا لو الوضع مختلف فعلاً، وما بنستناش وقت ثابت:
     * بنضغط ونتابع لحد ما الرسيفر يقول إنه اتغيّر (كان 600ms ثابتة بتتضاف لكل تغيير قناة).
     */
    /**
     * الصفّ المثبّت: بث القناة الشغّالة من الرابط اللي من غير رقم (live/)،
     * يعني اللي الرسيفر عارضه دلوقتي — ومن غير أي أمر تغيير قناة.
     * لو المشاهدة لسه ما اتفتحتش، الضغط بيحدّث بيانات القناة وبس.
     */
    private fun playPinned() {
        val p = pinned ?: return
        if (!viewerOpened) {
            refreshTvInfo()
            toast("القناة الشغّالة: ${p.name}")
            return
        }
        userPaused = false
        stopped = false
        // idx = 0 معناها رابط /live بدون رقم (نفس صفّ «القناة الحالية في الرسيفر»)
        startStream(Channel(0, p.name, p.id, -1, p.tp, p.isRadio, 0))
    }

    private fun ensureReceiverMode(api: ReceiverApi, radio: Boolean) {
        val want = if (radio) 1 else 0
        val known = store.rxMode
        if (known == want) return          // آخر قراءة من الرسيفر تقول الوضع مطابق
        if (known < 0 && !radio) return    // مش معروف والتلفزيون هو الأصل، فلا نضغط بلا داعٍ
        api.switchMode(if (radio) 2 else 1, null) { false }
    }

    private fun startStream(ch: Channel) {
        if (!viewerOpened || userPaused) return
        if (licState?.viewing == false) return
        handler.removeCallbacksAndMessages(null)
        current = ch
        store.lastIdx = ch.idx
        stopped = false
        // سطح الفيديو لازم يكون ظاهر قبل بدء التشغيل، وإلا أول إطار ممكن يضيع بعد الراديو
        vlcLayout.visibility = if (ch.isRadio) View.GONE else View.VISIBLE
        nowPlaying.text = ch.name
        playName = ch.name.trim()
        refreshHeader()
        val sameTp = !ch.isRadio && ch.tp >= 0 && ch.tp == tvTp
        val ms = if (sameTp) minOf(store.bufferFor(ch.idx, rates), 1200) else store.bufferFor(ch.idx, rates)
        val m = Media(libVLC, Uri.parse(store.url(ch)))
        m.setHWDecoderEnabled(!store.swDecode, false)
        if (store.clockFix) {
            m.addOption(":clock-jitter=0")
            m.addOption(":clock-synchro=0")
        }
        m.addOption(":network-caching=$ms")
        m.addOption(":live-caching=$ms")
        player.stop()
        player.setMedia(m)
        m.release()
        player.play()
        stopSyncPoll()
        spinner.visibility = View.VISIBLE
        updatePlayButtons()
        setCurrentEverywhere(ch.idx)
        updateRadioStage()
    }

    private fun stopPlayback() {
        stopped = true
        if (currentPage == 0 || currentPage == 1) startSyncPoll()
        handler.removeCallbacksAndMessages(null)
        player.stop()
        updatePlayButtons()
        updateRadioStage()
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

    // ───── إيماءات الفيديو: صوت يمين، سطوع شمال، دبل تاب تشغيل، ضغط مطوّل قفل ─────

    private var gStartX = 0f
    private var gStartY = 0f
    private var gLastY = 0f
    private var gMode = 0          // 0 لا شيء، 1 صوت، 2 سطوع
    private var hintView: TextView? = null

    private var tapCount = 0
    private var lastTapAt = 0L
    private val tapAction = Runnable {
        if (tapCount == 2) {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            togglePlay()
            revealPlay()
        }
        tapCount = 0
    }

    /** ضغطة تُظهر زر التشغيل، ضغطتان تشغيل/إيقاف، ثلاث ضغطات متتابعة قفل أو فتح اللمس. */
    private fun onVideoTap() {
        val now = System.currentTimeMillis()
        if (now - lastTapAt > 520) tapCount = 0
        tapCount++
        lastTapAt = now
        revealPlay()
        window.decorView.removeCallbacks(tapAction)
        when {
            tapCount >= 3 -> {
                tapCount = 0
                window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                setTouchLock(!touchLocked)
            }
            tapCount == 2 -> window.decorView.postDelayed(tapAction, 360)
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupVideoGestures() {
        videoBox.setOnTouchListener { v, e ->
            if (touchLocked) return@setOnTouchListener true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { gStartX = e.x; gStartY = e.y; gLastY = e.y; gMode = 0 }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - gStartX
                    val dy = e.y - gStartY
                    if (gMode == 0 && kotlin.math.abs(dy) > dp(24) && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f) {
                        gMode = if (e.x > v.width / 2f) 1 else 2
                        gLastY = e.y
                    }
                    if (gMode != 0) {
                        val unit = dp(20).toFloat()
                        val steps = ((gLastY - e.y) / unit).toInt()
                        if (steps != 0) {
                            gLastY -= steps * unit
                            if (gMode == 1) {
                                val dir = if (steps > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                                repeat(kotlin.math.abs(steps)) { vol(dir) }
                                showHint(if (steps > 0) "🔊 صوت +" else "🔉 صوت −")
                            } else {
                                changeBrightness(steps * 0.04f)
                            }
                        }
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val still = kotlin.math.abs(e.x - gStartX) < dp(22) && kotlin.math.abs(e.y - gStartY) < dp(22)
                    if (gMode == 0 && still) onVideoTap()
                    gMode = 0
                }
                MotionEvent.ACTION_CANCEL -> gMode = 0
            }
            true
        }
    }

    private fun changeBrightness(d: Float) {
        val cur = window.attributes.screenBrightness
        val base = if (cur < 0f) 0.5f else cur
        val v = (base + d).coerceIn(0.05f, 1f)
        val lp = window.attributes
        lp.screenBrightness = v
        window.attributes = lp
        showHint("☀ ${(v * 100).toInt()}%")
    }

    private fun showHint(t: String) {
        val tv = hintView ?: TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f
            background = UiKit.grad(this@MainActivity, Color.parseColor("#CC101010"), Color.parseColor("#99000000"), Color.parseColor("#66FFFFFF"), false, 20)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }.also {
            videoBox.addView(it, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(10) })
            hintView = it
        }
        tv.text = t
        tv.bringToFront()
        tv.visibility = View.VISIBLE
        tv.animate().cancel()
        tv.alpha = 1f
        tv.animate().alpha(0f).setStartDelay(800).setDuration(300).withEndAction { tv.visibility = View.GONE }.start()
    }

    private fun setTouchLock(on: Boolean) {
        touchLocked = on
        if (on) {
            if (lockOverlay == null) {
                val ov = FrameLayout(this).apply {
                    // خفيف جداً عشان ما يغطّيش الصورة، والمؤشر نفسه صغير فوق
                    setBackgroundColor(Color.parseColor("#1A000000"))
                    isClickable = true
                }
                // ٦) ثلاث ضغطات متتابعة على الشاشة المقفلة تفتح القفل من جديد
                var taps = 0
                var lastAt = 0L
                ov.setOnTouchListener { _, e ->
                    if (e.actionMasked == MotionEvent.ACTION_UP) {
                        val now = System.currentTimeMillis()
                        if (now - lastAt > 600) taps = 0
                        taps++
                        lastAt = now
                        if (taps >= 3) {
                            taps = 0
                            setTouchLock(false)
                        }
                    }
                    false
                }
                val b = TextView(this).apply {
                    text = "🔒 مقفول • ٣ ضغطات للفتح"
                    textSize = 11f; setTextColor(Color.parseColor("#FFE0B2")); gravity = Gravity.CENTER
                    background = UiKit.grad(this@MainActivity, Color.parseColor("#B3222222"), Color.parseColor("#B3111111"), Color.parseColor("#66FFB74D"), false, 30)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    setOnClickListener { setTouchLock(false) }
                }
                ov.addView(b, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                    topMargin = dp(6)
                })
                videoBox.addView(ov, FrameLayout.LayoutParams(MATCH, MATCH))
                lockOverlay = ov
            }
            // القفل بيخلي الصورة نضيفة: شريط صغير فوق بس، والأزرار بتختفي لحد الفتح
            topBar.visibility = View.GONE
            btnAspect.visibility = View.GONE
            showHint("🔒 اللمس مقفل — ٣ ضغطات تفتحه")
        } else {
            lockOverlay?.let { videoBox.removeView(it) }
            lockOverlay = null
            if (!pipMode) {
                topBar.visibility = View.VISIBLE
                btnAspect.visibility = View.VISIBLE
            }
            showHint("🔓 اللمس مفتوح")
        }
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
        val chs = items().filter { it.idx != 0 && it.idx != PINNED_IDX }.ifEmpty { store.channels }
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

    /**
     * التكبير بقى خاص بنافذة الفيديو لوحدها: بتغيّر أبعادها هي بس.
     * مفيش أي لمس للتاب ولا للصفحة ولا لشريط التابات ولا لاتجاه التطبيق.
     */
    private fun enterVideoFullscreen(forceLandscape: Boolean) {
        if (pipMode) return
        fullscreen = true
        videoBox.setState(VideoWindow.State.ENLARGED)
        btnPrevOv.visibility = View.VISIBLE
        btnNextOv.visibility = View.VISIBLE
        btnPlay.alpha = playBaseAlpha()
        if (forceLandscape) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun exitVideoFullscreen() {
        if (!fullscreen) return
        fullscreen = false
        videoBox.setState(VideoWindow.State.NORMAL)
        btnPrevOv.visibility = View.GONE
        btnNextOv.visibility = View.GONE
        hideChannelOverlay()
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
        if (currentPage != 1) return
        if (videoBox.state == VideoWindow.State.NORMAL) enterVideoFullscreen(false) else exitVideoFullscreen()
        updateToggleLabels()
    }

    /**
     * زر الأيقونة العائمة: للراديو بس. بيظهر الأيقونة فوق التطبيقات ويروح بالتطبيق للخلفية والبث شغّال.
     * التلفزيون مالوش علاقة بالزر ده — التلفزيون ليه زر تصغير ⧉ وتكبير بالضغط المزدوج على الصورة.
     */
    private fun showRadioFloat() {
        val ch = current ?: return
        if (ch.idx == 0 || !ch.isRadio) return
        if (!android.provider.Settings.canDrawOverlays(this)) {
            toast("اسمح للتطبيق يعرض الأيقونة العائمة")
            try {
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:$packageName")
                    )
                )
            } catch (e: Exception) { }
            return
        }
        if (RadioFloatService.running) {
            RadioFloatService.stop(this)
            toast("تم إخفاء الأيقونة العائمة")
            return
        }
        RadioFloatService.start(this, ch.name.trim(), numberOf(ch).toString())
        sendAppBack()
    }

    /**
     * التطبيق لازم يروح للخلفية فعلاً لما الأيقونة العائمة تظهر. moveTaskToBack لوحدها
     * مش مضمونة، فبنتأكد بعد لحظة: لو النافذة لسه في المقدمة بنروح للشاشة الرئيسية.
     */
    private fun sendAppBack() {
        val moved = moveTaskToBack(true)
        window.decorView.postDelayed({
            if (!moved || hasWindowFocus()) {
                try {
                    startActivity(
                        Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: Exception) { }
            }
        }, 400)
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
            // الرسيفر بيقول وضعه في service: 1 تلفزيون، 2 راديو — نحدّث معرفتنا بدل التخمين
            if (cur.service == 2) store.rxMode = 1 else if (cur.service == 1) store.rxMode = 0
            val changed = tvTp != cur.tp
            tvTp = cur.tp
            tvName = cur.name.trim().replace(Regex("\\s+"), " ")
            // القناة الشغالة على الرسيفر بتظهر مثبّتة أول القائمة (اسمها ومعرّفها وخدمتها)
            val nm = cur.name.trim().replace(Regex("\\s+"), " ")
            if (nm.isNotEmpty()) {
                val key = nm.lowercase()
                val isRadio = when {
                    cur.service == 2 -> true
                    cur.service == 1 -> false
                    else -> store.channels.any { it.isRadio && it.name.trim().lowercase() == key }
                }
                val pin = Channel(PINNED_IDX, nm, cur.id, -1, cur.tp, isRadio, 0)
                val old = pinned
                if (old == null || old.name != pin.name || old.id != pin.id || old.isRadio != pin.isRadio || old.tp != pin.tp) {
                    pinned = pin
                    refreshList()
                }
            } else if (pinned != null) {
                pinned = null
                refreshList()
            }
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

    private class Form(val view: View, val save: () -> Unit)

    /** حقول الضبط نفسها، يستخدمها نافذة الإعدادات وتاب الضبط. */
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
        val cbBadge = CheckBox(this).apply { text = "شارة الراديو العائمة فوق شاشة المحطة"; isChecked = store.radioBadge }
        ll.addView(cbBadge)
        ll.addView(MaterialButton(this).apply {
            text = "بحث تلقائي عن الرسيفر"
            setOnClickListener { Clicks.tick(this@MainActivity); settingsDialog?.dismiss(); toast("جارٍ البحث…"); autoDiscover(false) }
        })
        ll.addView(MaterialButton(this).apply {
            text = "فحص جودة القنوات (٥ ثوانٍ لكل قناة)"
            setOnClickListener { Clicks.tick(this@MainActivity); settingsDialog?.dismiss(); scanAll() }
        })
        ll.addView(MaterialButton(this).apply {
            text = "استيراد القنوات من الرسيفر"
            setOnClickListener { store.useIds = cbIds.isChecked; settingsDialog?.dismiss(); chooseFetch() }
        })
        ll.addView(MaterialButton(this).apply {
            text = "استيراد قنوات من ملف M3U"
            setOnClickListener { Clicks.tick(this@MainActivity); settingsDialog?.dismiss(); pickM3u.launch(arrayOf("*/*")) }
        })
        ll.addView(MaterialButton(this).apply {
            text = "استيراد M3U من النص المنسوخ"
            setOnClickListener {
                Clicks.tick(this@MainActivity)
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
            store.bufferMs = (fBuf.text.toString().toIntOrNull() ?: 3000).coerceIn(300, 20000)
            store.thresholdKbps = fThr.text.toString().toIntOrNull() ?: 3500
            updateBufLabel()
            store.hideHeavy = cb.isChecked
            store.webHttps = cbHttps.isChecked
            store.useIds = cbIds.isChecked
            store.syncReceiver = cbSync.isChecked
            store.okAfterDigits = cbOk.isChecked
            store.swDecode = cbSw.isChecked
            store.clockFix = cbClk.isChecked
            store.radioBadge = cbBadge.isChecked
            ReceiverApi.reset()
            loginErrorShown = false
            updateToggleLabels()
            refreshList()
            updateRadioStage()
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

    /** تاب الضبط: نفس الحقول داخل الصفحة، بزر حفظ ظاهر. */
    private fun buildSettingsPage(): View {
        val form = buildSettingsForm()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(10), dp(14), dp(18))
        }
        col.addView(TextView(this).apply {
            text = "الضبط"; textSize = 20f; setTextColor(Color.parseColor("#FF9800"))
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
        return ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(col)
        }
    }

    private fun chooseFetch() {
        val opts = arrayOf(
            "قنوات التلفزيون فقط", "محطات الراديو فقط", "التلفزيون والراديو معاً",
            "تعلّم قائمة الراديو بالمسح (أبطأ لكنه يشتغل لو القائمة مش بترجع)"
        )
        AlertDialog.Builder(this)
            .setTitle("جلب القنوات من الرسيفر")
            .setItems(opts) { _, which ->
                if (which == 3) learnRadioList() else importFromReceiver(which)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    /** mode: 0 تلفزيون فقط، 1 راديو فقط، 2 الاثنان معاً. */
    private fun importFromReceiver(mode: Int = 2, silent: Boolean = false) {
        val wantTv = mode == 0 || mode == 2
        val wantRadio = mode == 1 || mode == 2
        val dlg: AlertDialog? = if (silent) null else AlertDialog.Builder(this)
            .setTitle("قراءة القنوات من الرسيفر")
            .setMessage("جارٍ الاتصال…")
            .setCancelable(false)
            .create().also { it.show() }
        thread {
          try {
            Log.i("SatLive", "بدء الجلب: ${store.host}:${store.webPort}${store.webPath} mode=$mode")
            val api = ReceiverApi.shared(this)
            val dbg = StringBuilder()
            val sats = HashMap<Int, String>()
            val progress = { n: Int -> if (dlg != null) runOnUiThread { dlg.setMessage("تمت قراءة $n قناة…") } }
            // ٠) نحفظ وضع الرسيفر وقناته قبل أي تبديل، ونرجّعهم مهما حصل
            val saved = try { api.saveState() } catch (e: Exception) { null }
            var tv: List<ApiChannel> = emptyList()
            var radio: List<ApiChannel> = emptyList()
            try {
                // ١) التلفزيون: القائمة بتتبع وضع الرسيفر، فلازم يكون على التلفزيون الأول
                if (wantTv) {
                    api.switchMode(1, dbg)
                    tv = try {
                        api.fetchChannels(progress, dbg, sats)
                    } catch (e: Exception) {
                        dbg.append(e.javaClass.simpleName + ": " + (e.message ?: "") + "\n")
                        emptyList<ApiChannel>()
                    }
                }
                // أسماء التلفزيون نمرّرها لطلب الراديو حتى نرفض أي رد هو قائمة التلفزيون نفسها
                val tvNames = HashSet<String>()
                if (wantTv) {
                    tvNames.addAll(api.normalizedNames(tv))
                } else {
                    tvNames.addAll(store.channels.filter { !it.isRadio }.map { it.name.lowercase().replace(Regex("\\s+"), " ").trim() })
                }
                // ٢) الراديو: مسار الوضع الأول — نحوّل للراديو ونقرأ، لأن ده المجرّب على جهازه
                if (wantRadio) {
                    api.switchMode(2, dbg)
                    radio = try {
                        fetchRadioList(api, progress, dbg, tvNames)
                    } catch (e: Exception) {
                        dbg.append("radio: " + e.javaClass.simpleName + ": " + (e.message ?: "") + "\n")
                        emptyList<ApiChannel>()
                    }
                }
            } finally {
                // ٣) نرجّع وضع الرسيفر وقناته زي ما كانوا، حتى لو الجلب فشل أو اتلغى
                try { api.restoreState(saved, dbg) } catch (e: Exception) {
                    dbg.append("restore: " + e.javaClass.simpleName + ": " + (e.message ?: "") + "\n")
                }
            }
            runOnUiThread {
                if (dlg != null && dlg.isShowing) dlg.dismiss()
                if ((wantTv && tv.isEmpty()) && (wantRadio && radio.isEmpty())) {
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
                    return@runOnUiThread
                }
                val before = store.channels
                // المسح الأول: القنوات الجديدة مش بتتحط فوق القديمة. لو الجلب رجع فاضي بترجع القائمة زي ما كانت.
                runOnUiThread {
                    val keep = when {
                        wantTv && wantRadio -> emptyList()
                        wantTv -> before.filter { it.isRadio }
                        else -> before.filter { !it.isRadio }
                    }
                    store.channels = keep
                    refreshList()
                    refreshOverlay()
                    dlg?.setMessage("تم مسح القائمة القديمة، جارٍ تنزيل القنوات…")
                }
                val newTv = tv.map {
                    Channel(
                        if (store.useIds && it.id >= 0) it.id else it.pos,
                        it.name, it.id, it.handle, it.tp, false, it.pos
                    )
                }
                // ترقيم الراديو يُزاح بعيداً عن أرقام التلفزيون حتى لا يتعارض الاثنان في التخزين
                val newRadio = radio.map {
                    Channel(
                        (if (store.useIds && it.id >= 0) it.id else it.pos) + 10000,
                        it.name, it.id, it.handle, it.tp, true, it.pos
                    )
                }
                // لو رجع الجلب فاضي (رفض الرسيفر أو مفيش محطات) نسيبه زي ما هو ولا نمسح قائمة شغالة
                val tvFinal = if (wantTv && newTv.isNotEmpty()) newTv else before.filter { !it.isRadio }
                val radioFinal = if (wantRadio && newRadio.isNotEmpty()) newRadio else before.filter { it.isRadio }
                val after = tvFinal + radioFinal
                fun diff(a: List<Channel>, b: List<Channel>) = a.size != b.size ||
                    a.zip(b).any { it.first.idx != it.second.idx || it.first.name != it.second.name }
                val changed = (wantTv && diff(before.filter { !it.isRadio }, newTv)) ||
                    (wantRadio && diff(before.filter { it.isRadio }, newRadio))
                store.channels = after
                store.imported = true
                if (wantTv && newTv.isNotEmpty()) store.tvCount = newTv.size
                if (wantRadio && newRadio.isNotEmpty()) store.radioCount = newRadio.size
                if (wantTv && sats.isNotEmpty()) store.saveSatNames(sats)
                if (changed) {
                    rates.clear()
                    store.saveRates(rates)
                }
                if (wantTv && tv.isEmpty()) toast("لم أجد قنوات تلفزيون")
                if (wantRadio && radio.isEmpty()) toast("لم أجد محطات راديو على الرسيفر، والقائمة القديمة زي ما هي")
                val last = store.lastIdx
                current = allChannels().firstOrNull { it.idx == last } ?: store.channels.firstOrNull()
                refreshList()
                refreshOverlay()
                if (!silent) toast("تم جلب ${after.size} قناة ومحطة")
                Log.i("SatLive", "انتهى الجلب: tv=${tv.size} radio=${radio.size} محفوظ=${after.size}")
                remotePage.refreshNow()
                if (started && !scanning) current?.let { play(it) }
            }
            } catch (t: Throwable) {
                // أي انهيار في مسار الجلب يظهر على الشاشة بدل ما التطبيق يقفل في صمت
                Log.e("SatLive", "فشل مسح الجلب", t)
                runOnUiThread {
                    if (dlg != null && dlg.isShowing) dlg.dismiss()
                    AlertDialog.Builder(this)
                        .setTitle("تعذّر جلب القنوات")
                        .setMessage("${t.javaClass.simpleName}: ${t.message ?: ""}\n\n" + (t.stackTrace.take(3).joinToString("\n") { it.toString() }))
                        .setPositiveButton("حسناً", null)
                        .show()
                }
            }
        }
    }

    /**
     * قائمة الراديو على رسيفرات Availink: القائمة بتتبع وضع الرسيفر نفسه (service: 1 تلفزيون، 2 راديو)،
     * مفيش معامل في الطلب بيغيّرها. الترتيب: وضع الراديو (المجرّب على جهازه)، ثم service=2،
     * ثم service=0 مع فصل العناصر بالخدمة. لو كل ده رجع قائمة التلفزيون، نرجّع فاضي.
     */
    private fun fetchRadioList(
        api: ReceiverApi, progress: (Int) -> Unit, dbg: StringBuilder, tvNames: Set<String>
    ): List<ApiChannel> {
        // ١) مسار الوضع (المجرّب على جهازه): الرسيفر بيتحوّل للراديو قبل النداء، والقائمة بتتبع الوضع
        val mode = api.fetchList(null, progress, dbg)
        if (mode.isNotEmpty() && !looksLikeTv(mode, tvNames)) {
            dbg.append("الراديو من وضع الرسيفر: ${mode.size}\n")
            return mode.mapIndexed { i, c -> c.copy(pos = i + 1, isRadio = true) }
        }
        dbg.append("وضع الراديو رجع ${mode.size} عنصر ومش راديو\n")

        // ٢) service=2 مباشرة (احتياطي)
        val s2 = api.fetchList(2, progress, dbg)
        if (s2.isNotEmpty() && !looksLikeTv(s2, tvNames)) {
            dbg.append("الراديو من service=2: ${s2.size}\n")
            return s2.mapIndexed { i, c -> c.copy(pos = i + 1, isRadio = true) }
        }
        dbg.append("service=2 رجع ${s2.size} عنصر ومش راديو\n")

        // ٢) service=0 (كل الخدمات) ثم نفصل بالحقل service جوه كل عنصر
        val s0 = api.fetchList(0, progress, dbg)
        if (s0.isNotEmpty()) {
            val only = s0.filter { it.service == 2 || (it.service < 0 && it.isRadio) }
            if (only.isNotEmpty() && !looksLikeTv(only, tvNames)) {
                dbg.append("الراديو من service=0: ${only.size} من ${s0.size}\n")
                return only.mapIndexed { i, c -> c.copy(pos = i + 1, isRadio = true) }
            }
            dbg.append("service=0 رجع ${s0.size} عنصر ومفيش فيهم راديو\n")
        }

        dbg.append("كل محاولات الراديو رجعت قائمة التلفزيون أو فاضية\n")
        return emptyList()
    }

    /** هل الرد هو قائمة التلفزيون نفسها؟ */
    private fun looksLikeTv(got: List<ApiChannel>, tvNames: Set<String>): Boolean {
        if (tvNames.isEmpty() || got.isEmpty()) return false
        val hits = got.count { tvNames.contains(it.name.lowercase().replace(Regex("\\s+"), " ").trim()) }
        return hits * 4 >= got.size * 3
    }

    /** حل أخير: تعلّم محطات الراديو بالمسح — يحوّل الرسيفر للراديو ويجرّب الأرقام ويقرأ اسم كل محطة. */
    private fun learnRadioList() {
        AlertDialog.Builder(this)
            .setTitle("تعلّم قائمة الراديو بالمسح")
            .setMessage(
                "التطبيق هيحوّل الرسيفر للراديو، وبعدين يجرّب الأرقام من ١ لآخر رقم ويقرأ اسم كل محطة من الرسيفر نفسه، " +
                    "وبعدها يرجّع وضعك وقناتك زي ما كانوا.\n\nالوقت المتوقع من دقيقتين لخمس دقائق. تقدر توقف في أي لحظة " +
                    "وكل اللي اتجمع هيتحفظ."
            )
            .setPositiveButton("ابدأ") { _, _ -> runRadioScan() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun runRadioScan() {
        val api = ReceiverApi.shared(this)
        scanCancel = false
        val dlg = AlertDialog.Builder(this)
            .setTitle("مسح محطات الراديو")
            .setMessage("…")
            .setCancelable(false)
            .setNegativeButton("إيقاف") { _, _ -> scanCancel = true }
            .create()
        dlg.show()
        thread {
            val dbg = StringBuilder()
            val saved = try { api.saveState() } catch (e: Exception) { null }
            val found = LinkedHashMap<Int, ApiChannel>()
            var total = 0
            try {
                api.switchMode(2, dbg)
                // الأرقام دي مجرد تلميح لآخر الرقم اللي نجرّبه، مش عدد نثق فيه
                total = api.serviceCount(dbg) ?: api.listNum(dbg) ?: 0
                if (total <= 0) total = 300
                if (total > 900) total = 900
                var lastId = -2
                for (n in 1..total) {
                    if (scanCancel) break
                    val done = n
                    runOnUiThread { if (dlg.isShowing) dlg.setMessage("أجرّب رقم $done من $total — لقيت ${found.size} محطة") }
                    api.sendChannelNumber(n, store.okAfterDigits) { scanCancel }
                    try { Thread.sleep(260) } catch (e: Exception) { }
                    val cur = api.currentChannel() ?: continue
                    val nm = cur.name.trim()
                    if (nm.isEmpty()) continue
                    if (cur.id == lastId) continue
                    lastId = cur.id
                    if (!found.containsKey(n)) {
                        found[n] = ApiChannel(n, cur.id, nm, -1, cur.tp, -1, true)
                    }
                }
            } catch (e: Exception) {
                dbg.append("scan: " + (e.message ?: ""))
            } finally {
                // مهما حصل — حتى لو المسح اتوقف في النص — نرجّع وضع الرسيفر وقناته
                try { api.restoreState(saved, dbg) } catch (e: Exception) { }
            }
            runOnUiThread {
                if (dlg.isShowing) dlg.dismiss()
                if (found.isEmpty()) {
                    toast("لم أجد محطات. جرّب تاني والرسيفر شغّال على الراديو.")
                } else {
                    val radio = found.entries.map { e ->
                        Channel(10000 + e.key, e.value.name, e.value.id, -1, e.value.tp, true, e.key)
                    }
                    store.channels = store.channels.filter { !it.isRadio } + radio
                    store.radioCount = radio.size
                    refreshList()
                    refreshOverlay()
                    toast("تم تعلّم ${radio.size} محطة راديو")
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
        val chs = items().filter { it.idx != 0 && it.idx != PINNED_IDX }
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
            val conn = URL(store.url(ch)).openConnection() as HttpURLConnection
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

    // ───── فصل التلفزيون عن الراديو ─────

    private fun switchType(i: Int) {
        if (typeFilter == i) return
        typeFilter = i
        updateTypeBtns()
        refreshList()
        refreshOverlay()
        updateRadioStage()
    }

    /**
     * كل حاجة بتخص وضع الراديو: كارت الراديو، الفيديو المخفي، الشارة العائمة، وكارت صورة داخل صورة.
     * الفيديو بيتشال خالص في وضع الراديو عشان ما تفضلش آخر صورة تلفزيون مجمّدة ورا الكارت.
     */
    private fun updateRadioStage() {
        if (!::radioStage.isInitialized || !::pipCard.isInitialized || !::radioBadge.isInitialized) return
        val ch = current
        // تظهر شاشة الراديو حين تكون المحطة المشغّلة راديو، أو حين تكون قائمة الراديو مفتوحة ولا شيء يعمل
        val radioNow = (ch != null && ch.idx != 0 && ch.isRadio) || (typeFilter == 1 && stopped)
        val playing = ch != null && ch.isRadio && !stopped
        val name = ch?.name?.trim().orEmpty()
        val title = if (name.isEmpty()) "اختر محطة راديو" else name
        val sub = if (ch != null && ch.idx != 0) "محطة رقم ${numberOf(ch)}" else "بث راديو مباشر"

        vlcLayout.visibility = if (radioNow) View.GONE else View.VISIBLE
        // التلفزيون: زر تصغير الفيديو. الراديو: زر الأيقونة العائمة. مفيش زر بيتقاسم الاتنين.
        if (::btnPip.isInitialized) btnPip.visibility = if (radioNow) View.GONE else View.VISIBLE
        if (::btnFloat.isInitialized) btnFloat.visibility = if (radioNow) View.VISIBLE else View.GONE

        if (pipMode) {
            radioStage.visibility = View.GONE
            radioBadge.visibility = View.GONE
            radioBadge.setActive(false)
            pipCard.visibility = if (radioNow) View.VISIBLE else View.GONE
            if (radioNow) {
                pipCard.bind(title, sub)
                pipCard.setPlaying(playing)
                pipCard.setActive(true)
                pipCard.setVolume(store.volEst)
            } else {
                pipCard.setActive(false)
            }
            return
        }

        pipCard.visibility = View.GONE
        pipCard.setActive(false)
        if (!radioNow) {
            radioStage.visibility = View.GONE
            radioBadge.visibility = View.GONE
            radioBadge.setActive(false)
            return
        }
        radioStage.visibility = View.VISIBLE
        radioStage.bind(title, sub)
        radioStage.setPlaying(playing)
        radioStage.setVolume(store.volEst)
        val showBadge = store.radioBadge
        radioBadge.visibility = if (showBadge) View.VISIBLE else View.GONE
        if (showBadge) {
            radioBadge.bind(title, sub)
            radioBadge.setPlaying(playing)
            radioBadge.setActive(true)
            radioBadge.applyCorner(store.badgeCorner)
        } else {
            radioBadge.setActive(false)
        }
    }

    private fun confirmDelete(radio: Boolean) {
        val what = if (radio) "كل محطات الراديو" else "كل قنوات التلفزيون"
        val n = store.channels.count { it.isRadio == radio }
        if (n == 0) {
            toast("لا يوجد $what")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("حذف $what")
            .setMessage("سيتم حذف $n ${if (radio) "محطة" else "قناة"} من التطبيق فقط، والرسيفر لا يتأثر.\nهل تريد المتابعة؟")
            .setPositiveButton("حذف") { _, _ -> deleteAll(radio) }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun deleteAll(radio: Boolean) {
        val removed = store.channels.filter { it.isRadio == radio }
        if (removed.isEmpty()) return
        val ids = removed.map { it.idx }.toSet()
        store.channels = store.channels.filter { it.isRadio != radio }
        rates.keys.removeAll { ids.contains(it) }
        store.saveRates(rates)
        if (radio) store.radioCount = 0 else store.tvCount = 0
        if (current?.isRadio == radio) {
            current = if (radio) typeList(true).firstOrNull() else typeList(false).firstOrNull()
            if (current == null) {
                stopPlayback()
                nowPlaying.text = ""
                playName = ""
                refreshHeader()
            }
        }
        refreshList()
        refreshOverlay()
        toast(if (radio) "تم حذف محطات الراديو" else "تم حذف قنوات التلفزيون")
    }

    // ───── قائمة القنوات الشفافة ─────

    private fun toggleChannelOverlay() {
        if (overlayList?.isShown == true) hideChannelOverlay() else showChannelOverlay()
    }

    private fun showChannelOverlay() {
        if (pipMode) return
        val ov = overlayList ?: ChannelOverlay(
            this,
            { ch -> numberOf(ch) },
            { ch -> hideChannelOverlay(); play(ch, true) },
            { hideChannelOverlay() }
        ).also {
            it.visibility = View.GONE
            videoBox.addView(it, FrameLayout.LayoutParams(MATCH, MATCH))
            overlayList = it
        }
        ov.show(items().filter { it.idx != PINNED_IDX }, if (typeFilter == 1) "📻 المحطات" else "📺 القنوات", current?.idx ?: -1)
        ov.bringToFront()
        topBar.bringToFront()
    }

    private fun hideChannelOverlay() {
        overlayList?.hide()
    }

    private fun refreshOverlay() {
        if (overlayList?.isShown == true) showChannelOverlay()
    }

    // ───── تسجيل الشاشة ولقطة الشاشة ─────

    private fun chooseCapture() {
        val opts = arrayOf(
            if (ScreenCaptureService.recording) "إيقاف التسجيل" else "بدء تسجيل الشاشة",
            "لقطة شاشة"
        )
        AlertDialog.Builder(this)
            .setTitle("الشاشة")
            .setItems(opts) { _, which ->
                if (which == 0) {
                    if (ScreenCaptureService.recording) stopCapture() else startCapture(true)
                } else {
                    startCapture(false)
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun startCapture(record: Boolean) {
        pendingCapture = if (record) 1 else 2
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 77)
        }
        if (Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 78)
        }
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        try {
            askCapture.launch(mgr.createScreenCaptureIntent())
        } catch (e: Exception) {
            toast("تعذّر طلب إذن التقاط الشاشة")
        }
    }

    private fun stopCapture() {
        try {
            startService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
        } catch (e: Exception) {
            toast("تعذّر إيقاف التسجيل")
        }
    }

    private fun onCaptureEvent(e: String) {
        when {
            e == "rec-start" -> {
                if (::btnRec.isInitialized) btnRec.setTextColor(Color.parseColor("#EF5350"))
                toast("بدأ تسجيل الشاشة، أوقفه من نفس الزر")
            }
            e == "rec-stop" -> {
                if (::btnRec.isInitialized) btnRec.setTextColor(Color.WHITE)
                toast("تم حفظ التسجيل في الأفلام ← SatLive")
            }
            e == "shot-ok" -> toast("تم حفظ الصورة في الصور ← SatLive")
            e == "shot-fail" -> toast("تعذّر حفظ الصورة")
            e.startsWith("fail:") -> toast(e.removePrefix("fail:"))
        }
    }

    // ───── صورة داخل صورة ─────

    /** شكل نافذة صورة داخل صورة: نسبة الفيديو، ومصدرها مستطيل نافذة الفيديو نفسه. */
    private fun pipParams(): PictureInPictureParams {
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        try {
            val r = android.graphics.Rect()
            if (videoBox.getGlobalVisibleRect(r) && r.width() > 0 && r.height() > 0) b.setSourceRectHint(r)
        } catch (e: Exception) { }
        return b.build()
    }

    private fun pipSourceHint() {
        try {
            if (Build.VERSION.SDK_INT >= 26) setPictureInPictureParams(pipParams())
        } catch (e: Exception) { }
    }

    private fun enterPip(): Boolean {
        if (Build.VERSION.SDK_INT < 26) {
            toast("الصورة داخل صورة تحتاج أندرويد ٨ أو أحدث")
            return false
        }
        if (stopped || current == null) {
            toast("شغّل قناة أولاً")
            return false
        }
        return try {
            enterPictureInPictureMode(pipParams())
        } catch (e: Exception) {
            toast("تعذّر تفعيل الصورة داخل صورة")
            false
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (store.pipAuto && !pipMode && !stopped && currentPage == 1 && Build.VERSION.SDK_INT >= 26) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            // في صورة داخل صورة: نافذة الفيديو بس. نروح لصفحة المشاهدة ونخفي كل حاجة تانية
            pager.goTo(1, false)
            header.visibility = View.GONE
            if (::pageColumn.isInitialized) pageColumn.visibility = View.GONE
            // ولا صفحة تانية تترسم في نافذة صورة داخل صورة، حتى لو الشريط متزحزح
            pageViews.forEachIndexed { i, v -> if (i != 1) v.alpha = 0f }
            pipSourceHint()
            tabs.visibility = View.GONE
            panel.visibility = View.GONE
            chipsBar.visibility = View.GONE
            typeBar.visibility = View.GONE
            list.visibility = View.GONE
            topBar.visibility = View.GONE
            btnAspect.visibility = View.GONE
            nowPlaying.visibility = View.GONE
            btnPlay.visibility = View.GONE
            btnPrevOv.visibility = View.GONE
            btnNextOv.visibility = View.GONE
            hintView?.visibility = View.GONE
            lockOverlay?.visibility = View.GONE
            hideChannelOverlay()
            overlayList?.visibility = View.GONE
            videoBox.setState(VideoWindow.State.ENLARGED)
            // في وضع الراديو بيظهر كارت المحطة بدل آخر صورة تلفزيون
            updateRadioStage()
        } else {
            pageViews.forEach { it.alpha = 1f }
            if (::pageColumn.isInitialized) pageColumn.visibility = View.VISIBLE
            topBar.visibility = View.VISIBLE
            btnAspect.visibility = View.VISIBLE
            nowPlaying.visibility = View.VISIBLE
            btnPlay.visibility = View.VISIBLE
            lockOverlay?.visibility = View.VISIBLE
            if (fullscreen) {
                btnPrevOv.visibility = View.VISIBLE
                btnNextOv.visibility = View.VISIBLE
            } else {
                btnPrevOv.visibility = View.GONE
                btnNextOv.visibility = View.GONE
            }
            updateRadioStage()
            if (!fullscreen) {
                header.visibility = View.VISIBLE
                tabs.visibility = View.VISIBLE
                panel.visibility = View.VISIBLE
                chipsBar.visibility = View.VISIBLE
                typeBar.visibility = View.VISIBLE
                list.visibility = View.VISIBLE
                videoBox.setState(VideoWindow.State.NORMAL)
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
            val isPin = c.idx == PINNED_IDX
            h.num.text = when {
                isPin -> "📡"
                c.idx == 0 -> "●"
                else -> numberOf(c).toString()
            }
            val sameTp = !isPin && tvTp >= 0 && c.tp == tvTp && c.idx != 0
            h.name.text = (if (sameTp) "● " else "") + c.name
            h.name.setTextColor(
                when {
                    isPin -> Color.parseColor("#FFD54F")
                    sameTp -> Color.parseColor("#A5D6A7")
                    else -> Color.WHITE
                }
            )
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
            h.row.setBackgroundColor(
                when {
                    isPin -> Color.argb(56, 255, 179, 0)
                    c.idx == cur -> Color.argb(51, 255, 152, 0)
                    else -> Color.TRANSPARENT
                }
            )
            val m = if (c.idx == 0 || isPin) 0 else favMask(c)
            val sb = StringBuilder()
            for (k in catIcons.indices) if (((m shr k) and 1) == 1) sb.append(catIcons[k])
            // مؤشر صغير إن دي القناة الشغالة دلوقتي على الرسيفر
            h.tags.text = if (isPin) "● مباشر" else sb.toString()
            h.tags.setTextColor(if (isPin) Color.parseColor("#EF5350") else Color.parseColor("#9E9E9E"))
            h.row.setOnClickListener {
                if (isPin) playPinned() else play(c, true)
            }
            h.row.setOnLongClickListener { if (c.idx != 0 && !isPin) editCats(c); true }
        }
    }
}
