package com.mas.satlive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.abs

/**
 * كارت المحطة العائم: أيقونة فوق باقي التطبيقات، بتتسحب وبتتنقّل بين أربع حالات:
 * صورة المطوّر ٢ ثانية ← اسم المحطة ٢ ثانية ← رقم المحطة ٢ ثانية ← إيكولايزر ٦ ثوانٍ، وبعدها تكرّر.
 * الضغط على الأيقونة يرجّع التطبيق ويخفيها، وزر ✕ بيوقف البث ويخفيها.
 */
class RadioFloatService : Service() {
    companion object {
        private const val CHANNEL_ID = "satlive_radio_float"
        private const val NOTIF_ID = 4242
        const val EXTRA_NAME = "name"
        const val EXTRA_NUM = "num"

        @Volatile var running = false
        /** بينادى عليه زر ✕ عشان يوقف البث في التطبيق (لو التطبيق لسه عايش). */
        @Volatile var onStopRequested: (() -> Unit)? = null

        fun start(ctx: Context, name: String, num: String) {
            // بنعلّم إنه شغّال فوراً: النشاط بيروح للخلفية في نفس اللحظة وبيقرأ العلامة دي
            running = true
            val i = Intent(ctx, RadioFloatService::class.java).apply {
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_NUM, num)
            }
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Exception) {
                running = false
            }
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, RadioFloatService::class.java)) } catch (e: Exception) { }
        }
    }

    private lateinit var wm: WindowManager
    private var root: View? = null
    private var lp: WindowManager.LayoutParams? = null
    private val h = Handler(Looper.getMainLooper())

    private var ivPhoto: ImageView? = null
    private var tvFallback: TextView? = null
    private var tvName: TextView? = null
    private var tvNum: TextView? = null
    private var eq: EqView? = null

    private var step = -1
    private var stationName = ""
    private var stationNum = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val cycle = object : Runnable {
        override fun run() {
            step = (step + 1) % 4
            show(step)
            h.postDelayed(this, when (step) {
                3 -> 6000L
                else -> 2000L
            })
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        startForegroundSafe()
        try {
            buildOverlay()
        } catch (e: Exception) {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stationName = intent?.getStringExtra(EXTRA_NAME).orEmpty()
        stationNum = intent?.getStringExtra(EXTRA_NUM).orEmpty()
        tvName?.text = stationName.ifBlank { "محطة راديو" }
        tvNum?.text = stationNum
        if (step < 0) {
            h.removeCallbacks(cycle)
            h.post(cycle)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        h.removeCallbacks(cycle)
        eq?.release()
        root?.let { v -> try { wm.removeView(v) } catch (e: Exception) { } }
        root = null
        super.onDestroy()
    }

    private fun startForegroundSafe() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL_ID, "كارت المحطة العائم", NotificationManager.IMPORTANCE_LOW)
                    )
                }
            }
            val pi = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder: Notification.Builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                Notification.Builder(this)
            }
            val n: Notification = builder
                .setContentTitle("سات لايف — البث شغّال")
                .setContentText("اضغط للرجوع للتطبيق")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setOngoing(true)
                .build()
            startForeground(NOTIF_ID, n)
        } catch (e: Exception) { }
    }

    private fun circle(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#1A1A2E"))
        setStroke(dp(2), Color.parseColor("#FF9800"))
    }

    private fun buildOverlay() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val size = dp(84)
        val box = FrameLayout(this).apply {
            background = circle()
            elevation = dp(6).toFloat()
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        // ١) صورة المطوّر، أو نفس بديل الصورة اللي في كارت «عن البرنامج»
        val photo = RadioArt.circlePhoto(this)
        if (photo != null) {
            ivPhoto = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(photo)
                visibility = View.GONE
            }
            box.addView(ivPhoto, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        } else {
            tvFallback = TextView(this).apply {
                text = "مكان صورتك"
                setTextColor(Color.parseColor("#B0BEC5"))
                textSize = 9f
                gravity = Gravity.CENTER
                visibility = View.GONE
                background = circle()
            }
            box.addView(tvFallback, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }

        // ٢) اسم المحطة
        tvName = TextView(this).apply {
            text = stationName
            setTextColor(Color.WHITE)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 3
            setPadding(dp(3), 0, dp(3), 0)
            visibility = View.GONE
        }
        box.addView(tvName, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        // ٣) رقم المحطة
        tvNum = TextView(this).apply {
            text = stationNum
            setTextColor(Color.parseColor("#FFB74D"))
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        box.addView(tvNum, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        // ٤) الإيكولايزر
        val eqv = EqView(this, 9, 0f).apply {
            setPlaying(true)
            setActive(true)
            visibility = View.GONE
        }
        eq = eqv
        box.addView(eqv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34), Gravity.CENTER))

        // زر الإيقاف
        val close = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC212121"))
                setStroke(dp(1), Color.parseColor("#FF7043"))
            }
            setOnClickListener {
                Clicks.tick(this@RadioFloatService)
                try { onStopRequested?.invoke() } catch (e: Exception) { }
                stopSelf()
            }
        }
        box.addView(close, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
            topMargin = -dp(2)
            marginEnd = -dp(2)
        })

        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        params.x = dp(14)
        params.y = dp(200)
        lp = params

        // سحب + ضغطة: السحب يحرّك الأيقونة، والضغطة بترجّع التطبيق وتخفيها
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        box.setOnTouchListener { v, e ->
            val p = lp ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt()
                    val dy = (e.rawY - downY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    p.x = startX + dx
                    p.y = startY + dy
                    try { wm.updateViewLayout(v, p) } catch (ex: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) bringBack()
                    true
                }
                else -> false
            }
        }

        wm.addView(box, params)
        root = box
    }

    private fun show(which: Int) {
        ivPhoto?.visibility = if (which == 0) View.VISIBLE else View.GONE
        tvFallback?.visibility = if (which == 0) View.VISIBLE else View.GONE
        tvName?.visibility = if (which == 1) View.VISIBLE else View.GONE
        tvNum?.visibility = if (which == 2) View.VISIBLE else View.GONE
        eq?.visibility = if (which == 3) View.VISIBLE else View.GONE
    }

    private fun bringBack() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            )
        } catch (e: Exception) { }
        stopSelf()
    }
}
