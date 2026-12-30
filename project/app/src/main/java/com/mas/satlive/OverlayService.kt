package com.mas.satlive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

/**
 * الزر العائم: بيخفي البرنامج ويسيب دايرة خافتة على حرف الشاشة فيها صورة المستخدم
 * واسم القناة الشغّالة. الضغط عليها بيرجّع البرنامج وبتختفي هي.
 * خدمة أمامية عشان أندرويد ما يقتلش العملية والبث شغال.
 */
class OverlayService : Service() {

    companion object {
        private const val CHANNEL = "satlive_floating"
        private const val NOTIF_ID = 4321

        /** اسم القناة أو المحطة اللي بيتكتب على الزر. */
        @Volatile var label: String = ""
        /** مسار صورة المستخدم (اختياري). */
        @Volatile var photo: String = ""

        private var inst: OverlayService? = null

        fun refresh() {
            inst?.let { s -> s.h.post { s.updateUi() } }
        }

        fun stopIt(ctx: Context) {
            try { ctx.stopService(Intent(ctx, OverlayService::class.java)) } catch (e: Exception) { }
        }
    }

    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var root: FrameLayout? = null
    private var photoView: ImageView? = null
    private var initial: TextView? = null
    private var nameView: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        inst = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification())
        if (root == null) addOverlay()
        updateUi()
        return START_STICKY
    }

    override fun onDestroy() {
        inst = null
        removeOverlay()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, "الزر العائم", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            mgr.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("سات لايف 2")
            .setContentText(if (label.isBlank()) "الزر العائم شغال" else "شغال على: $label")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun addOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return
        val manager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = manager

        val size = dp(64)
        val box = FrameLayout(this)
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#B3000000"))
            setStroke(dp(2), Color.parseColor("#66FFFFFF"))
        }
        box.background = bg
        box.alpha = 0.62f

        val pv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        box.addView(pv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        photoView = pv

        val ini = TextView(this).apply {
            textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        box.addView(ini, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        initial = ini

        val name = TextView(this).apply {
            textSize = 10f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(2), dp(1), dp(2), dp(1))
            setBackgroundColor(Color.parseColor("#99000000"))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        nameView = name

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(box, LinearLayout.LayoutParams(size, size))
            addView(name, LinearLayout.LayoutParams(dp(110), LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        }
        root = FrameLayout(this).apply { addView(col) }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(6)
        lp.y = resources.displayMetrics.heightPixels / 3
        params = lp

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        root?.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (kotlin.math.abs(dx) > dp(6) || kotlin.math.abs(dy) > dp(6)) moved = true
                    lp.x = startX + dx.toInt()
                    lp.y = startY + dy.toInt()
                    try { manager.updateViewLayout(root, lp) } catch (ex: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openApp()
                    true
                }
                else -> false
            }
        }

        try {
            manager.addView(root, lp)
        } catch (e: Exception) {
            root = null
        }
    }

    private fun removeOverlay() {
        val r = root ?: return
        try { wm?.removeView(r) } catch (e: Exception) { }
        root = null
    }

    private fun openApp() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        } catch (e: Exception) { }
        stopSelf()
    }

    private fun updateUi() {
        val nm = label.ifBlank { "سات لايف 2" }
        nameView?.text = nm
        val bmp = loadPhoto()
        if (bmp != null) {
            photoView?.setImageBitmap(bmp)
            photoView?.visibility = View.VISIBLE
            initial?.visibility = View.GONE
        } else {
            photoView?.setImageDrawable(null)
            photoView?.visibility = View.GONE
            initial?.visibility = View.VISIBLE
            initial?.text = nm.trim().firstOrNull()?.toString() ?: "•"
        }
    }

    private fun loadPhoto(): Bitmap? {
        val p = photo
        if (p.isBlank()) return null
        return try {
            val f = File(p)
            if (!f.exists()) null else BitmapFactory.decodeFile(f.absolutePath)
        } catch (e: Exception) {
            null
        }
    }
}
