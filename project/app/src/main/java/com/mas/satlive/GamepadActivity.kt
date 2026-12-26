package com.mas.satlive

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/** حالة الذراع: أزرار HID (1..16)، قبعة اتجاهات، عصوان، وزنادان. */
class PadState {
    var buttons = 0
    var hat = 0          // 0 محايد، 1..8 باتجاه عقارب الساعة من الأعلى
    var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f
    var lt = 0f; var rt = 0f
}

object PadBit {
    const val A = 0; const val B = 1; const val X = 3; const val Y = 4
    const val L1 = 6; const val R1 = 7; const val L2 = 8; const val R2 = 9
    const val SELECT = 10; const val START = 11; const val MODE = 12
    const val THUMBL = 13; const val THUMBR = 14
}

interface PadBackend {
    fun send(s: PadState)
    fun close()
}

/** عبر شبكة Wi-Fi إلى Google TV: أزرار رقمية (A/B/X/Y/الأسهم…) كأحداث لوحة مفاتيح/ذراع. */
class TvKeysBackend(private val atv: AtvClient) : PadBackend {
    private var prevButtons = 0
    private var prevDirs = 0
    // فهرس البت ← رمز KeyEvent (-1 = غير مستخدم)
    private val map = intArrayOf(96, 97, -1, 99, 100, -1, 102, 103, 104, 105, 109, 108, 110, 106, 107)

    override fun send(s: PadState) {
        for (i in map.indices) {
            if (map[i] < 0) continue
            val now = (s.buttons shr i) and 1
            val was = (prevButtons shr i) and 1
            if (now != was) atv.key(map[i], if (now == 1) 1 else 2)
        }
        var dirs = 0
        when (s.hat) {
            1 -> dirs = 1; 2 -> dirs = 1 or 8; 3 -> dirs = 8; 4 -> dirs = 2 or 8
            5 -> dirs = 2; 6 -> dirs = 2 or 4; 7 -> dirs = 4; 8 -> dirs = 1 or 4
        }
        if (s.ly < -0.55f) dirs = dirs or 1
        if (s.ly > 0.55f) dirs = dirs or 2
        if (s.lx < -0.55f) dirs = dirs or 4
        if (s.lx > 0.55f) dirs = dirs or 8
        val codes = intArrayOf(19, 20, 21, 22)
        for (b in 0..3) {
            val now = (dirs shr b) and 1
            val was = (prevDirs shr b) and 1
            if (now != was) atv.key(codes[b], if (now == 1) 1 else 2)
        }
        prevButtons = s.buttons
        prevDirs = dirs
    }

    override fun close() {}
}

/** ذراع بلوتوث حقيقي (HID Gamepad) يعمل كجهاز ذراع للتلفاز/الحاسوب. يتطلب أندرويد 9+. */
@RequiresApi(28)
@SuppressLint("MissingPermission")
class BtHidBackend(private val ctx: Context, private val onStatus: (String) -> Unit) : PadBackend {
    private val adapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
    private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    private val exec = Executors.newSingleThreadExecutor()

    private val descriptor: ByteArray = intArrayOf(
        0x05, 0x01, 0x09, 0x05, 0xA1, 0x01,
        0x85, 0x01,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
        0x05, 0x01, 0x09, 0x39, 0x15, 0x01, 0x25, 0x08, 0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
        0x45, 0x00, 0x65, 0x00,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
        0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
        0x05, 0x02, 0x09, 0xC4, 0x09, 0xC5, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
        0xC0
    ).map { it.toByte() }.toByteArray()

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            onStatus(if (registered) "جاهز: اختر الجهاز المقترن للاتصال" else "تعذّر تسجيل الذراع")
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> { host = device; onStatus("متصل بـ ${device.name ?: device.address}") }
                BluetoothProfile.STATE_DISCONNECTED -> { if (host == device) host = null; onStatus("انقطع الاتصال") }
                BluetoothProfile.STATE_CONNECTING -> onStatus("جارٍ الاتصال…")
            }
        }
    }

    fun start() {
        val ad = adapter
        if (ad == null || !ad.isEnabled) { onStatus("فعّل البلوتوث أولاً"); return }
        ad.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    val h = proxy as BluetoothHidDevice
                    hid = h
                    val sub = (BluetoothHidDevice.SUBCLASS1_NONE.toInt() or BluetoothHidDevice.SUBCLASS2_GAMEPAD.toInt()).toByte()
                    val sdp = BluetoothHidDeviceAppSdpSettings("SatLiveMas Pad", "Gamepad", "MAS", sub, descriptor)
                    val ok = h.registerApp(sdp, null, null, exec, callback)
                    if (!ok) onStatus("هاتفك لا يدعم وضع ذراع HID")
                }
            }

            override fun onServiceDisconnected(profile: Int) { hid = null }
        }, BluetoothProfile.HID_DEVICE)
    }

    fun bonded(): List<BluetoothDevice> = adapter?.bondedDevices?.toList() ?: emptyList()

    fun connectTo(d: BluetoothDevice) {
        val ok = hid?.connect(d) ?: false
        onStatus(if (ok) "جارٍ الاتصال بـ ${d.name ?: d.address}…" else "تعذّر بدء الاتصال")
    }

    override fun send(s: PadState) {
        val h = hid ?: return
        val d = host ?: return
        val b = ByteArray(9)
        b[0] = (s.buttons and 0xFF).toByte()
        b[1] = ((s.buttons shr 8) and 0xFF).toByte()
        b[2] = (s.hat and 0x0F).toByte()
        fun ax(v: Float) = (v.coerceIn(-1f, 1f) * 127f).toInt().toByte()
        b[3] = ax(s.lx); b[4] = ax(s.ly); b[5] = ax(s.rx); b[6] = ax(s.ry)
        b[7] = (s.rt.coerceIn(0f, 1f) * 255f).toInt().toByte()
        b[8] = (s.lt.coerceIn(0f, 1f) * 255f).toInt().toByte()
        h.sendReport(d, 1, b)
    }

    override fun close() {
        try {
            host?.let { hid?.disconnect(it) }
            hid?.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        } catch (e: Exception) { }
        hid = null
        host = null
    }
}

/** عصا تحكم تناظرية. */
class StickView(ctx: Context, private val onMove: (Float, Float) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 255, 255, 255) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3f * d; color = Color.argb(120, 255, 255, 255)
    }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(210, 255, 152, 0) }
    private var kx = 0f
    private var ky = 0f

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - 4f * d
        val kr = r * 0.42f
        c.drawCircle(cx, cy, r, fill)
        c.drawCircle(cx, cy, r, ring)
        c.drawCircle(cx + kx * (r - kr), cy + ky * (r - kr), kr, knob)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - 4f * d
        val range = r - r * 0.42f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                var dx = (e.x - cx) / range
                var dy = (e.y - cy) / range
                val len = hypot(dx, dy)
                if (len > 1f) { dx /= len; dy /= len }
                kx = dx; ky = dy
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { kx = 0f; ky = 0f }
        }
        invalidate()
        onMove(kx, ky)
        return true
    }
}

/** دواسة تناظرية: موضع الإصبع من الأسفل للأعلى يحدد الضغط. */
class PedalView(ctx: Context, private val label: String, private val tint: Int, private val onValue: (Float) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(50, 255, 255, 255) }
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
    private val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 16f * d; typeface = Typeface.DEFAULT_BOLD
    }
    private var v = 0f

    override fun onDraw(c: Canvas) {
        val rr = 22f * d
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(rect, rr, rr, bg)
        if (v > 0f) c.drawRoundRect(RectF(0f, height * (1f - v), width.toFloat(), height.toFloat()), rr, rr, fg)
        c.drawText(label, width / 2f, height / 2f, tx)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                v = (1f - e.y / height).coerceIn(0.05f, 1f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v = 0f
        }
        invalidate()
        onValue(v)
        return true
    }
}

class GamepadActivity : AppCompatActivity(), SensorEventListener {
    private val st = PadState()
    private var backend: PadBackend? = null
    private lateinit var root: FrameLayout
    private lateinit var statusTv: TextView
    private val h = Handler(Looper.getMainLooper())
    private var scheduled = false
    private var dirs = 0
    private var sensorMgr: SensorManager? = null
    private val prefs by lazy { getSharedPreferences("pad", MODE_PRIVATE) }
    private var mode: Int
        get() = prefs.getInt("mode", 0)
        set(v) { prefs.edit().putInt("mode", v).apply() }
    private var preset: Int
        get() = prefs.getInt("preset", 0)
        set(v) { prefs.edit().putInt("preset", v).apply() }
    private var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(v) { prefs.edit().putBoolean("haptics", v).apply() }
    private var tilt: Boolean
        get() = prefs.getBoolean("tilt", false)
        set(v) { prefs.edit().putBoolean("tilt", v).apply() }
    private var invert: Boolean
        get() = prefs.getBoolean("invert", false)
        set(v) { prefs.edit().putBoolean("invert", v).apply() }

    private val permLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> launchBt() }

    private fun dp(v: Int) = UiKit.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.hide(WindowInsetsCompat.Type.systemBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B0B10"))
            keepScreenOn = true
        }
        statusTv = TextView(this).apply {
            setTextColor(Color.parseColor("#FFB74D")); textSize = 12f; gravity = Gravity.CENTER
        }
        setContentView(root)
        sensorMgr = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        buildUi()
        startBackend()
    }

    private fun registerSensor() {
        sensorMgr?.unregisterListener(this)
        if (tilt) sensorMgr?.registerListener(this, sensorMgr?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onResume() {
        super.onResume()
        registerSensor()
    }

    override fun onPause() {
        super.onPause()
        sensorMgr?.unregisterListener(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        backend?.close()
    }

    // ───── الإرسال ─────

    private fun push() {
        if (scheduled) return
        scheduled = true
        h.postDelayed({ scheduled = false; backend?.send(st) }, 12)
    }

    private fun setBtn(bit: Int, down: Boolean) {
        st.buttons = if (down) st.buttons or (1 shl bit) else st.buttons and (1 shl bit).inv()
        push()
    }

    private fun setDir(mask: Int, down: Boolean) {
        dirs = if (down) dirs or mask else dirs and mask.inv()
        st.hat = when (dirs) {
            1 -> 1; 9 -> 2; 8 -> 3; 10 -> 4; 2 -> 5; 6 -> 6; 4 -> 7; 5 -> 8; else -> 0
        }
        push()
    }

    private fun buzz(v: View) {
        if (haptics) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    // ───── الواجهة ─────

    @SuppressLint("ClickableViewAccessibility")
    private fun pad(label: String, sizeW: Int, sizeH: Int, oval: Boolean, base: Int, onChange: (Boolean) -> Unit): TextView =
        TextView(this).apply {
            text = label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = UiKit.keyBg(this@GamepadActivity, base, Color.parseColor("#FF9800"), oval, if (oval) 0 else 22)
            elevation = dp(3).toFloat()
            isClickable = true
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { buzz(v); onChange(true) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onChange(false)
                }
                false
            }
        }

    private fun place(v: View, w: Int, hh: Int, g: Int, mx: Int, my: Int) {
        root.addView(v, FrameLayout.LayoutParams(dp(w), dp(hh), g).apply {
            setMargins(dp(mx), dp(my), dp(mx), dp(my))
        })
    }

    private fun buildUi() {
        root.removeAllViews()
        val dark = Color.parseColor("#2C2D38")
        val face = Color.parseColor("#3A3D5C")

        // الأعلى: حالة + إعدادات + إغلاق
        root.addView(statusTv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(8) })
        val gear = TextView(this).apply {
            text = "⚙"; textSize = 22f; setTextColor(Color.WHITE); setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { showOptions() }
        }
        val close = TextView(this).apply {
            text = "✕"; textSize = 22f; setTextColor(Color.parseColor("#EF5350")); setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { finish() }
        }
        root.addView(gear, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(30); marginEnd = dp(60) })
        root.addView(close, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(30); marginStart = dp(60) })

        // الكتفان
        place(pad("L1", 70, 34, false, dark) { setBtn(PadBit.L1, it) }, 70, 34, Gravity.TOP or Gravity.START, 24, 8)
        place(pad("L2", 70, 34, false, dark) { st.lt = if (it) 1f else 0f; setBtn(PadBit.L2, it) }, 70, 34, Gravity.TOP or Gravity.START, 104, 8)
        place(pad("R1", 70, 34, false, dark) { setBtn(PadBit.R1, it) }, 70, 34, Gravity.TOP or Gravity.END, 24, 8)
        place(pad("R2", 70, 34, false, dark) { st.rt = if (it) 1f else 0f; setBtn(PadBit.R2, it) }, 70, 34, Gravity.TOP or Gravity.END, 104, 8)

        // الوسط: Select / Mode / Start
        root.addView(pad("SELECT", 70, 30, false, dark) { setBtn(PadBit.SELECT, it) },
            FrameLayout.LayoutParams(dp(70), dp(30), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(14); marginEnd = dp(160)
            })
        root.addView(pad("●", 40, 40, true, dark) { setBtn(PadBit.MODE, it) },
            FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(52) })
        root.addView(pad("START", 70, 30, false, dark) { setBtn(PadBit.START, it) },
            FrameLayout.LayoutParams(dp(70), dp(30), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(14); marginStart = dp(160)
            })

        if (preset == 0) buildStandard(face, dark) else buildRacing(face)
        status(statusTv.text.toString())
    }

    private fun buildStandard(face: Int, dark: Int) {
        // عصا يسرى + D-pad
        val left = StickView(this) { x, y -> if (!tilt) { st.lx = x; st.ly = y; push() } }
        root.addView(left, FrameLayout.LayoutParams(dp(150), dp(150), Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(40); topMargin = dp(10)
        })
        val dpad = FrameLayout(this)
        fun d(label: String, g: Int, mask: Int) = dpad.addView(
            pad(label, 46, 46, false, dark) { setDir(mask, it) },
            FrameLayout.LayoutParams(dp(46), dp(46), g)
        )
        d("▲", Gravity.TOP or Gravity.CENTER_HORIZONTAL, 1)
        d("▼", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 2)
        d("◀", Gravity.START or Gravity.CENTER_VERTICAL, 4)
        d("▶", Gravity.END or Gravity.CENTER_VERTICAL, 8)
        root.addView(dpad, FrameLayout.LayoutParams(dp(140), dp(140), Gravity.START or Gravity.BOTTOM).apply {
            marginStart = dp(190); bottomMargin = dp(24)
        })

        // أزرار ABXY + عصا يمنى
        val abxy = FrameLayout(this)
        fun f(label: String, g: Int, bit: Int, color: Int) = abxy.addView(
            pad(label, 52, 52, true, color) { setBtn(bit, it) },
            FrameLayout.LayoutParams(dp(52), dp(52), g)
        )
        f("Y", Gravity.TOP or Gravity.CENTER_HORIZONTAL, PadBit.Y, Color.parseColor("#B8960B"))
        f("A", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, PadBit.A, Color.parseColor("#2E7D32"))
        f("X", Gravity.START or Gravity.CENTER_VERTICAL, PadBit.X, Color.parseColor("#1565C0"))
        f("B", Gravity.END or Gravity.CENTER_VERTICAL, PadBit.B, Color.parseColor("#B71C1C"))
        root.addView(abxy, FrameLayout.LayoutParams(dp(150), dp(150), Gravity.END or Gravity.TOP).apply {
            marginEnd = dp(40); topMargin = dp(60)
        })
        val right = StickView(this) { x, y -> st.rx = x; st.ry = y; push() }
        root.addView(right, FrameLayout.LayoutParams(dp(130), dp(130), Gravity.END or Gravity.BOTTOM).apply {
            marginEnd = dp(190); bottomMargin = dp(24)
        })
    }

    private fun buildRacing(face: Int) {
        // توجيه بالإمالة + دواستان تناظريتان + أزرار
        if (!tilt) { tilt = true; registerSensor() }
        root.addView(PedalView(this, "BRAKE", Color.parseColor("#C62828")) { v -> st.lt = v; setBtn(PadBit.L2, v > 0.5f) },
            FrameLayout.LayoutParams(dp(110), dp(190), Gravity.START or Gravity.BOTTOM).apply { marginStart = dp(40); bottomMargin = dp(20) })
        root.addView(PedalView(this, "GAS", Color.parseColor("#2E7D32")) { v -> st.rt = v; setBtn(PadBit.R2, v > 0.5f) },
            FrameLayout.LayoutParams(dp(110), dp(190), Gravity.END or Gravity.BOTTOM).apply { marginEnd = dp(40); bottomMargin = dp(20) })
        val abxy = FrameLayout(this)
        fun f(label: String, g: Int, bit: Int, color: Int) = abxy.addView(
            pad(label, 48, 48, true, color) { setBtn(bit, it) },
            FrameLayout.LayoutParams(dp(48), dp(48), g)
        )
        f("Y", Gravity.TOP or Gravity.CENTER_HORIZONTAL, PadBit.Y, Color.parseColor("#B8960B"))
        f("A", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, PadBit.A, Color.parseColor("#2E7D32"))
        f("X", Gravity.START or Gravity.CENTER_VERTICAL, PadBit.X, Color.parseColor("#1565C0"))
        f("B", Gravity.END or Gravity.CENTER_VERTICAL, PadBit.B, Color.parseColor("#B71C1C"))
        root.addView(abxy, FrameLayout.LayoutParams(dp(140), dp(140), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(180) })
        root.addView(TextView(this).apply {
            text = "أمِل الهاتف كالمقود للتوجيه"; textSize = 12f; setTextColor(Color.GRAY); gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER).apply { topMargin = dp(10) })
    }

    private fun status(t: String) {
        statusTv.text = t
    }

    // ───── الاتصال ─────

    private fun startBackend() {
        backend?.close()
        backend = null
        if (mode == 1) {
            val atv = AtvHub.get(this)
            val host = getSharedPreferences("atv", MODE_PRIVATE).getString("host", "") ?: ""
            if (host.isEmpty()) { status("اربط تلفاز Google TV أولاً من شاشة «ريموت Google TV»"); return }
            atv.onState = { s -> runOnUiThread { status("Google TV: $s") } }
            if (!atv.ready) atv.connect(host)
            backend = TvKeysBackend(atv)
            status("Google TV عبر الشبكة")
        } else {
            if (Build.VERSION.SDK_INT < 28) { status("بلوتوث HID يحتاج أندرويد 9 أو أحدث"); return }
            if (Build.VERSION.SDK_INT >= 31) {
                val need = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
                    .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
                if (need.isNotEmpty()) { permLauncher.launch(need.toTypedArray()); return }
            }
            launchBt()
        }
    }

    @SuppressLint("NewApi")
    private fun launchBt() {
        if (Build.VERSION.SDK_INT < 28 || mode != 0) return
        backend?.close()
        val b = BtHidBackend(this) { s -> runOnUiThread { status(s) } }
        backend = b
        b.start()
    }

    @SuppressLint("NewApi", "MissingPermission")
    private fun chooseBtHost() {
        val b = backend as? BtHidBackend
        if (b == null) { status("ابدأ وضع البلوتوث أولاً"); return }
        val list = b.bonded()
        if (list.isEmpty()) { status("لا أجهزة مقترنة. اقرن الهاتف بالتلفاز من إعدادات البلوتوث أولاً."); return }
        val names = list.map { it.name ?: it.address }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("اختر الجهاز (التلفاز)")
            .setItems(names) { _, i -> b.connectTo(list[i]) }
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun makeDiscoverable() {
        try {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300))
        } catch (e: Exception) { status("تعذّر فتح إعداد الاكتشاف") }
    }

    private fun showOptions() {
        val items = arrayOf(
            "اتصال بلوتوث HID (ذراع حقيقي)${if (mode == 0) "  ✓" else ""}",
            "اتصال عبر الشبكة (Google TV)${if (mode == 1) "  ✓" else ""}",
            "اختيار الجهاز المقترن (بلوتوث)",
            "جعل الهاتف قابلاً للاكتشاف (للإقران من التلفاز)",
            "النمط: ${if (preset == 0) "قياسي" else "سباق"} (اضغط للتبديل)",
            "الاهتزاز: ${if (haptics) "يعمل" else "متوقف"}",
            "التوجيه بالإمالة: ${if (tilt) "يعمل" else "متوقف"}",
            "عكس اتجاه الإمالة: ${if (invert) "نعم" else "لا"}",
            "خروج من الذراع"
        )
        AlertDialog.Builder(this)
            .setTitle("إعدادات الذراع")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> { mode = 0; startBackend() }
                    1 -> { mode = 1; startBackend() }
                    2 -> chooseBtHost()
                    3 -> makeDiscoverable()
                    4 -> { preset = 1 - preset; if (preset == 0 && tilt) { tilt = false; st.lx = 0f }; buildUi() }
                    5 -> haptics = !haptics
                    6 -> { tilt = !tilt; if (!tilt) { st.lx = 0f; push() }; registerSensor() }
                    7 -> invert = !invert
                    8 -> finish()
                }
            }
            .show()
    }

    // ───── الإمالة ─────

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    @Suppress("DEPRECATION")
    override fun onSensorChanged(e: SensorEvent) {
        if (!tilt) return
        val rot = windowManager.defaultDisplay.rotation
        var a = if (rot == Surface.ROTATION_270) -e.values[1] else e.values[1]
        if (invert) a = -a
        var v = (a / 6f).coerceIn(-1f, 1f)
        if (abs(v) < 0.06f) v = 0f
        if (v != st.lx) { st.lx = v; push() }
    }
}
