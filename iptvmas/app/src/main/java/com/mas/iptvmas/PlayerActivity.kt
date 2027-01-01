package com.mas.iptvmas

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** المشغل: ملء الشاشة أفقي، libVLC (نفس مشغل تطبيق الرسيفر)، إيماءات وقائمة جانبية. */
class PlayerActivity : AppCompatActivity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var prefs: Prefs
    private lateinit var settingsPanel: LinearLayout
    private lateinit var cacheLabel: TextView
    private lateinit var liveLabel: TextView
    private lateinit var clockLabel: TextView
    private lateinit var decodeLabel: TextView
    private lateinit var libVLC: LibVLC
    private lateinit var player: MediaPlayer
    private lateinit var vlcLayout: VLCVideoLayout
    private lateinit var root: FrameLayout
    private lateinit var touch: View
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var listView: RecyclerView
    private lateinit var adapter: ChannelAdapter
    private lateinit var spinner: ProgressBar
    private lateinit var hud: TextView
    private lateinit var titleTv: TextView
    private lateinit var subTv: TextView
    private lateinit var playBtn: TextView
    private lateinit var muteBtn: TextView
    private lateinit var lockChip: TextView
    private lateinit var search: EditText

    private var locked = false
    private var gestureMode = 0
    private var startVol = 0
    private var startBright = 0.5f
    private var scaleMode = 0
    private var viewsAttached = false
    private var pinOk = false
    private var errorCount = 0
    private val handler = Handler(Looper.getMainLooper())
    private val hideTask = Runnable { hideBars() }
    private val hudTask = Runnable { hud.visibility = View.GONE }

    private val scaleNames = arrayOf("ملائم", "تكبير", "تمديد", "16:9", "4:3", "أصلي")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        immersive()

        prefs = Prefs(this)
        libVLC = LibVLC(this, ArrayList())
        player = MediaPlayer(libVLC)
        player.setEventListener { e ->
            val t = e.type
            val buffering = e.buffering
            runOnUiThread { onPlayerEvent(t, buffering) }
        }

        buildUi()
        setupGestures()

        adapter.items = Playback.list
        if (Playback.list.isEmpty()) {
            toast("مفيش قنوات في القائمة")
            finish()
            return
        }
        val start = Playback.index.coerceIn(0, Playback.list.size - 1)
        vlcLayout.post {
            attachViews()
            play(start)
        }
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        vlcLayout = VLCVideoLayout(this)
        root.addView(vlcLayout, FrameLayout.LayoutParams(MATCH, MATCH))

        touch = View(this)
        root.addView(touch, FrameLayout.LayoutParams(MATCH, MATCH))

        spinner = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(spinner, FrameLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)).apply { gravity = Gravity.CENTER })

        hud = Ui.tv(this, "", 15f, Ui.TEXT, true).apply {
            setBackgroundColor(Color.parseColor("#B3000000"))
            setPadding(Ui.dp(this@PlayerActivity, 18), Ui.dp(this@PlayerActivity, 10), Ui.dp(this@PlayerActivity, 18), Ui.dp(this@PlayerActivity, 10))
            visibility = View.GONE
        }
        root.addView(hud, FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER })

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#B3000000"))
            setPadding(Ui.dp(this@PlayerActivity, 14), Ui.dp(this@PlayerActivity, 10), Ui.dp(this@PlayerActivity, 14), Ui.dp(this@PlayerActivity, 10))
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        titleTv = Ui.tv(this, "", 15f, Ui.TEXT, true)
        subTv = Ui.tv(this, "", 11f, Ui.DIM)
        titles.addView(titleTv)
        titles.addView(subTv)
        titles.setOnClickListener { showUrlInfo() }
        topBar.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        val close = iconBtn("✕")
        close.setOnClickListener { finish() }
        topBar.addView(close, LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)))
        root.addView(topBar, FrameLayout.LayoutParams(MATCH, WRAP).apply { gravity = Gravity.TOP })

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#B3000000"))
            setPadding(Ui.dp(this@PlayerActivity, 10), Ui.dp(this@PlayerActivity, 8), Ui.dp(this@PlayerActivity, 10), Ui.dp(this@PlayerActivity, 8))
        }
        playBtn = iconBtn("⏸")
        playBtn.setOnClickListener { togglePlay() }
        muteBtn = iconBtn("🔊")
        muteBtn.setOnClickListener { toggleMute() }
        val aspect = iconBtn("⤢")
        aspect.setOnClickListener { cycleScale() }
        val prev = iconBtn("⏮")
        prev.setOnClickListener { step(-1) }
        val next = iconBtn("⏭")
        next.setOnClickListener { step(1) }
        val listBtn = iconBtn("☰")
        listBtn.setOnClickListener { togglePanel() }
        val pipBtn = iconBtn("⧉")
        pipBtn.setOnClickListener { pip() }
        val gearBtn = iconBtn("⚙")
        gearBtn.setOnClickListener { toggleSettings() }
        val lockBtn = iconBtn("🔒")
        lockBtn.setOnClickListener { setLocked(true) }
        for (b in listOf(prev, playBtn, next, muteBtn, aspect, listBtn, gearBtn, pipBtn, lockBtn)) {
            bottomBar.addView(b, LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f))
        }
        root.addView(bottomBar, FrameLayout.LayoutParams(MATCH, WRAP).apply { gravity = Gravity.BOTTOM })

        lockChip = iconBtn("🔓")
        lockChip.visibility = View.GONE
        lockChip.setOnClickListener { setLocked(false) }
        root.addView(lockChip, FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = Ui.dp(this@PlayerActivity, 8)
            rightMargin = Ui.dp(this@PlayerActivity, 10)
        })

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#F20B0A1F"))
            setPadding(Ui.dp(this@PlayerActivity, 10), Ui.dp(this@PlayerActivity, 12), Ui.dp(this@PlayerActivity, 10), Ui.dp(this@PlayerActivity, 10))
            visibility = View.GONE
        }
        val panelHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        panelHead.addView(Ui.tv(this, "القنوات", 14f, Ui.TEXT, true), LinearLayout.LayoutParams(0, WRAP, 1f))
        val pClose = iconBtn("✕")
        pClose.setOnClickListener { togglePanel() }
        panelHead.addView(pClose, LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)))
        panel.addView(panelHead, LinearLayout.LayoutParams(MATCH, WRAP))

        search = Ui.field(this, "🔍  ابحث…")
        search.textSize = 12f
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filterPanel(s?.toString() ?: "")
            }
        })
        panel.addView(search, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(this@PlayerActivity, 8) })

        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@PlayerActivity)
            adapter = ChannelAdapter(
                this@PlayerActivity,
                { pos -> openFromPanel(pos) },
                { pos -> openFromPanel(pos) },
                { ch -> prefs.isFav(ch.key(Playback.sourceId)) },
                { pos ->
                    val ch = this@PlayerActivity.adapter.items.getOrNull(pos)
                    if (ch != null) {
                        prefs.toggleFav(ch.key(Playback.sourceId))
                        this@PlayerActivity.adapter.notifyItemChanged(pos)
                    }
                }
            )
            setPadding(0, Ui.dp(this@PlayerActivity, 8), 0, Ui.dp(this@PlayerActivity, 8))
            clipToPadding = false
        }
        adapter = listView.adapter as ChannelAdapter
        panel.addView(listView, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val panelWidth = (resources.displayMetrics.widthPixels * 0.36f).toInt()
        root.addView(panel, FrameLayout.LayoutParams(panelWidth, MATCH).apply { gravity = Gravity.END })

        settingsPanel = buildSettings()
        root.addView(settingsPanel, FrameLayout.LayoutParams(MATCH, MATCH).apply { gravity = Gravity.CENTER })

        setContentView(root)
        showBars()
    }

    private fun iconBtn(label: String): TextView = TextView(this).apply {
        text = label
        textSize = 17f
        gravity = Gravity.CENTER
        setTextColor(Ui.TEXT)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(Ui.dp(this@PlayerActivity, 4), Ui.dp(this@PlayerActivity, 4), Ui.dp(this@PlayerActivity, 4), Ui.dp(this@PlayerActivity, 4))
        background = Ui.pressed(this@PlayerActivity, Color.parseColor("#2A2760"), Ui.ACCENT, 12)
        isClickable = true
    }

    private fun attachViews() {
        if (viewsAttached) return
        try {
            player.attachViews(vlcLayout, null, false, false)
            viewsAttached = true
        } catch (e: Exception) {
            hud.text = "تعذّر تجهيز شاشة العرض"
            hud.visibility = View.VISIBLE
        }
    }

    private fun onPlayerEvent(type: Int, buffering: Float) {
        when (type) {
            MediaPlayer.Event.Buffering -> spinner.visibility = if (buffering < 100f) View.VISIBLE else View.GONE
            MediaPlayer.Event.Playing -> {
                spinner.visibility = View.GONE
                hud.visibility = View.GONE
                errorCount = 0
                playBtn.text = "⏸"
            }
            MediaPlayer.Event.Paused -> playBtn.text = "▶"
            MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached -> {
                spinner.visibility = View.GONE
                errorCount++
                hud.text = "تعذّر التشغيل — بحاول تاني"
                hud.visibility = View.VISIBLE
                if (errorCount <= 3) handler.postDelayed({ play(Playback.index) }, 2500)
            }
        }
    }

    private fun play(i: Int) {
        val c = Playback.list.getOrNull(i) ?: return
        if (!pinOk && prefs.pin.isNotBlank() && prefs.isLocked(c.key(Playback.sourceId))) {
            askPin { pinOk = true; startPlay(i) }
            return
        }
        startPlay(i)
    }

    private fun askPin(onOk: () -> Unit) {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.DIM)
            hint = "الرقم السري"
            textSize = 18f
            gravity = Gravity.CENTER
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(this@PlayerActivity, 22), Ui.dp(this@PlayerActivity, 10), Ui.dp(this@PlayerActivity, 22), Ui.dp(this@PlayerActivity, 4))
        }
        box.addView(Ui.tv(this, "🔒 القناة مقفولة", 13f, Ui.ACCENT2, true))
        box.addView(input, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(this@PlayerActivity, 8) })
        val dlg = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(box)
            .setPositiveButton("فتح", null)
            .setNegativeButton("رجوع") { _, _ -> finish() }
            .setCancelable(false)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (input.text.toString().trim() == prefs.pin) {
                    dlg.dismiss()
                    onOk()
                } else {
                    input.setText("")
                    input.error = "الرقم غلط"
                }
            }
        }
        dlg.show()
    }

    private fun startPlay(i: Int) {
        val c = Playback.list.getOrNull(i) ?: return
        Playback.index = i
        titleTv.text = c.name
        subTv.text = if (c.group.isNotBlank()) c.group else Playback.title
        adapter.current = i
        spinner.visibility = View.VISIBLE
        hud.visibility = View.GONE
        if (Lan.isPrivate(Uri.parse(c.url).host ?: "")) Lan.bindWifi(this)
        try {
            val m = Media(libVLC, Uri.parse(c.url))
            m.setHWDecoderEnabled(!prefs.swDecode, false)
            m.addOption(":network-caching=" + prefs.cacheMs)
            m.addOption(":live-caching=" + prefs.liveMs)
            if (prefs.clockFix) {
                m.addOption(":clock-jitter=0")
                m.addOption(":clock-synchro=0")
            }
            for (o in c.opts) if (o.startsWith(":")) m.addOption(o)
            player.setMedia(m)
            m.release()
            player.play()
        } catch (e: Exception) {
            hud.text = "تعذّر التشغيل — " + (e.message ?: "")
            hud.visibility = View.VISIBLE
        }
        listView.scrollToPosition(i)
        showBars()
    }

    private fun step(d: Int) {
        if (Playback.list.isEmpty()) return
        val n = Playback.list.size
        play(((Playback.index + d) % n + n) % n)
    }

    private fun openFromPanel(pos: Int) {
        val c = adapter.items.getOrNull(pos) ?: return
        val idx = Playback.list.indexOfFirst { it.url == c.url && it.name == c.name }
        if (idx >= 0) play(idx)
    }

    private fun filterPanel(q: String) {
        val query = q.trim().lowercase()
        adapter.items = if (query.isEmpty()) Playback.list
        else Playback.list.filter { it.name.lowercase().contains(query) || it.group.lowercase().contains(query) }
        adapter.current = Playback.index
    }

    private fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
            playBtn.text = "▶"
        } else {
            player.play()
            playBtn.text = "⏸"
        }
        showBars()
    }

    private fun toggleMute() {
        val muted = player.volume <= 0
        player.setVolume(if (muted) 100 else 0)
        muteBtn.text = if (muted) "🔊" else "🔇"
        showHud(if (muted) "الصوت رجع" else "كتم")
    }

    private fun cycleScale() {
        scaleMode = (scaleMode + 1) % scaleNames.size
        try {
            player.videoScale = when (scaleMode) {
                1 -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                2 -> MediaPlayer.ScaleType.SURFACE_FILL
                3 -> MediaPlayer.ScaleType.SURFACE_16_9
                4 -> MediaPlayer.ScaleType.SURFACE_4_3
                5 -> MediaPlayer.ScaleType.SURFACE_ORIGINAL
                else -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
            }
        } catch (e: Exception) {
        }
        showHud("الشاشة: " + scaleNames[scaleMode])
    }

    private fun togglePanel() {
        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (panel.visibility == View.VISIBLE) {
            adapter.items = Playback.list
            adapter.current = Playback.index
            search.setText("")
        }
    }

    private fun setLocked(v: Boolean) {
        locked = v
        if (v) {
            hideBars()
            panel.visibility = View.GONE
            lockChip.visibility = View.VISIBLE
        } else {
            lockChip.visibility = View.GONE
            showBars()
        }
    }

    private fun showBars() {
        if (locked) return
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE
        handler.removeCallbacks(hideTask)
        handler.postDelayed(hideTask, 4200)
    }

    private fun hideBars() {
        if (locked) return
        if (panel.visibility == View.VISIBLE) return
        topBar.visibility = View.GONE
        bottomBar.visibility = View.GONE
    }

    private fun showHud(t: String) {
        hud.text = t
        hud.visibility = View.VISIBLE
        handler.removeCallbacks(hudTask)
        handler.postDelayed(hudTask, 1100)
    }

    private fun buildSettings(): LinearLayout {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#CC000000"))
            visibility = View.GONE
            isClickable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = Ui.round(this@PlayerActivity, Ui.CARD, Ui.ACCENT, 20)
            setPadding(Ui.dp(this@PlayerActivity, 18), Ui.dp(this@PlayerActivity, 14), Ui.dp(this@PlayerActivity, 18), Ui.dp(this@PlayerActivity, 14))
        }
        card.addView(Ui.tv(this, "إعدادات التشغيل", 16f, Ui.TEXT, true))
        card.addView(
            Ui.tv(this, "الكاشينج والتأخير بيتطبقوا على القناة الحالية أول ما تدوس «تطبيق».", 11f, Ui.DIM)
                .apply { setPadding(0, Ui.dp(this@PlayerActivity, 6), 0, Ui.dp(this@PlayerActivity, 10)) },
            LinearLayout.LayoutParams(WRAP, WRAP)
        )

        fun row(label: String, minus: () -> Unit, plus: () -> Unit): Pair<LinearLayout, TextView> {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val t = Ui.tv(this, label, 12f, Ui.TEXT)
            r.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
            val m = iconBtn("−")
            m.setOnClickListener { minus() }
            val p = iconBtn("+")
            p.setOnClickListener { plus() }
            r.addView(m, LinearLayout.LayoutParams(Ui.dp(this@PlayerActivity, 40), Ui.dp(this@PlayerActivity, 38)))
            r.addView(p, LinearLayout.LayoutParams(Ui.dp(this@PlayerActivity, 40), Ui.dp(this@PlayerActivity, 38)).apply { marginStart = Ui.dp(this@PlayerActivity, 6) })
            return r to t
        }

        val cacheRow = row("الكاشينج", {
            prefs.cacheMs = prefs.cacheMs - 250
            refreshSettings()
        }, {
            prefs.cacheMs = prefs.cacheMs + 250
            refreshSettings()
        })
        cacheLabel = cacheRow.second
        card.addView(cacheRow.first, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(this@PlayerActivity, 6) })

        val liveRow = row("تأخير البث", {
            prefs.liveMs = prefs.liveMs - 250
            refreshSettings()
        }, {
            prefs.liveMs = prefs.liveMs + 250
            refreshSettings()
        })
        liveLabel = liveRow.second
        card.addView(liveRow.first, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(this@PlayerActivity, 6) })

        clockLabel = Ui.button(this, "")
        clockLabel.setOnClickListener {
            prefs.clockFix = !prefs.clockFix
            refreshSettings()
        }
        card.addView(clockLabel, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(this@PlayerActivity, 10) })

        decodeLabel = Ui.button(this, "")
        decodeLabel.setOnClickListener {
            prefs.swDecode = !prefs.swDecode
            refreshSettings()
        }
        card.addView(decodeLabel, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(this@PlayerActivity, 8) })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val apply = Ui.button(this, "تطبيق", true)
        apply.setOnClickListener {
            settingsPanel.visibility = View.GONE
            play(Playback.index)
        }
        val close = Ui.button(this, "إغلاق")
        close.setOnClickListener { settingsPanel.visibility = View.GONE }
        actions.addView(apply, LinearLayout.LayoutParams(0, WRAP, 1f))
        actions.addView(close, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(this@PlayerActivity, 8) })
        card.addView(actions, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(this@PlayerActivity, 14) })

        overlay.addView(card, LinearLayout.LayoutParams(Ui.dp(this@PlayerActivity, 330), WRAP))
        refreshSettings()
        return overlay
    }

    private fun refreshSettings() {
        cacheLabel.text = "الكاشينج: " + prefs.cacheMs + " ms"
        liveLabel.text = "تأخير البث: " + prefs.liveMs + " ms"
        clockLabel.text = "إصلاح التوقيت: " + if (prefs.clockFix) "مفعّل" else "متوقف"
        decodeLabel.text = "فك الترميز: " + if (prefs.swDecode) "سوفت" else "هارد"
    }

    private fun toggleSettings() {
        if (!::settingsPanel.isInitialized) return
        val show = settingsPanel.visibility != View.VISIBLE
        settingsPanel.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            refreshSettings()
            handler.removeCallbacks(hideTask)
        } else {
            showBars()
        }
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> {
                if (settingsPanel.visibility == View.VISIBLE || panel.visibility == View.VISIBLE) return super.onKeyDown(keyCode, event)
                if (bottomBar.visibility != View.VISIBLE) {
                    showBars()
                    return true
                }
            }
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                togglePlay()
                return true
            }
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (bottomBar.visibility != View.VISIBLE) {
                    step(-1)
                    return true
                }
            }
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (bottomBar.visibility != View.VISIBLE) {
                    step(1)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun showUrlInfo() {
        val c = Playback.current() ?: return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(c.name)
            .setMessage(c.url)
            .setPositiveButton("نسخ الرابط") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("url", c.url))
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun brightness(): Float {
        val b = window.attributes.screenBrightness
        return if (b < 0f) 0.5f else b
    }

    private fun setBrightness(v: Float) {
        val a = window.attributes
        a.screenBrightness = v
        window.attributes = a
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                gestureMode = 0
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (locked) return true
                if (panel.visibility == View.VISIBLE) {
                    panel.visibility = View.GONE
                    return true
                }
                if (bottomBar.visibility == View.VISIBLE) hideBars() else showBars()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (locked) return true
                togglePlay()
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (locked || e1 == null) return false
                if (gestureMode == 0) {
                    val ay = abs(e2.y - e1.y)
                    if (ay > Ui.dp(this@PlayerActivity, 14) && ay > abs(e2.x - e1.x) * 1.5f) {
                        gestureMode = if (e1.x > root.width / 2f) 1 else 2
                        if (gestureMode == 1) startVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        else startBright = brightness()
                    } else {
                        return false
                    }
                }
                val frac = (e1.y - e2.y) / root.height.toFloat()
                if (gestureMode == 1) {
                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val v = (startVol + frac * max * 1.4f).roundToInt().coerceIn(0, max)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                    showHud("🔊 " + (v * 100 / max) + "%")
                } else {
                    val b = (startBright + frac * 1.4f).coerceIn(0.02f, 1f)
                    setBrightness(b)
                    showHud("☀ " + (b * 100).toInt() + "%")
                }
                return true
            }
        })
        touch.setOnTouchListener { _, ev ->
            gd.onTouchEvent(ev)
            true
        }
    }

    private fun pip() {
        try {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
        } catch (e: Exception) {
            toast("الصورة المصغرة مش متاحة")
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            hideBars()
            panel.visibility = View.GONE
        } else {
            immersive()
            showBars()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        try {
            player.stop()
            player.detachViews()
            player.release()
            libVLC.release()
        } catch (e: Exception) {
        }
        Lan.unbind(this)
    }

    private fun toast(t: String) {
        android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_SHORT).show()
    }
}
