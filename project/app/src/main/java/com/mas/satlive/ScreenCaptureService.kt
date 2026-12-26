package com.mas.satlive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.MediaScannerConnection
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * تسجيل الشاشة (جودة متوسطة) ولقطة الشاشة عبر MediaProjection،
 * بخدمة أمامية من نوع mediaProjection كما يشترط أندرويد 14.
 */
class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.mas.satlive.capture.START"
        const val ACTION_SHOT = "com.mas.satlive.capture.SHOT"
        const val ACTION_STOP = "com.mas.satlive.capture.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "satlive_capture"
        private const val NOTIF_ID = 4711

        /** تقرأها الواجهة لتعرف أن التسجيل شغّال. */
        @Volatile var recording = false

        /** نداء من الخدمة إلى الواجهة: rec-start / rec-stop / shot-ok / shot-fail / fail:… */
        @Volatile var listener: ((String) -> Unit)? = null
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var recorder: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null
    private var videoUri: Uri? = null
    private var videoPath: String? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val t = HandlerThread("satlive-capture")
        t.start()
        thread = t
        handler = Handler(t.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_STOP
        startAsForeground(action == ACTION_START)
        when (action) {
            ACTION_STOP -> stopAll()
            ACTION_START, ACTION_SHOT -> {
                val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
                val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
                if (code != 0 && data != null) beginProjection(code, data, action == ACTION_START)
                else finish("لم يصل إذن التسجيل")
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { stopRecording(false) } catch (e: Exception) { }
        try { reader?.close() } catch (e: Exception) { }
        reader = null
        try { display?.release() } catch (e: Exception) { }
        display = null
        try { projection?.stop() } catch (e: Exception) { }
        projection = null
        thread?.quitSafely()
        super.onDestroy()
    }

    // ───── الإشعار والخدمة الأمامية ─────

    private fun startAsForeground(record: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL_ID, "التسجيل ولقطة الشاشة", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_foreground)
            .setContentTitle(if (record) "SatLiveMas: تسجيل الشاشة" else "SatLiveMas: لقطة شاشة")
            .setContentText(if (record) "جارٍ تسجيل الشاشة…" else "جارٍ حفظ الصورة…")
            .setOngoing(true)
            .setContentIntent(open)
        if (record) {
            val stop = PendingIntent.getService(
                this, 1,
                Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(0, "إيقاف", stop)
        }
        val n: Notification = b.build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    // ───── بدء الالتقاط ─────

    private fun beginProjection(code: Int, data: Intent, record: Boolean) {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = try { mgr.getMediaProjection(code, data) } catch (e: Exception) { null }
        if (mp == null) {
            finish("تعذّر بدء التقاط الشاشة")
            return
        }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                handler?.post { stopAll() }
            }
        }, handler)
        if (record) startRecording() else takeShot()
    }

    private fun screenSize(): IntArray {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(m)
        return intArrayOf(m.widthPixels, m.heightPixels, m.densityDpi)
    }

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    // ───── التسجيل ─────

    private fun startRecording() {
        val m = screenSize()
        val w0 = m[0]
        val h0 = m[1]
        val dpi = m[2]
        // جودة متوسطة: أقصى 1280×720 مع الحفاظ على نسبة الشاشة
        val scale = minOf(1280f / w0, 720f / h0, 1f)
        var w = ((w0 * scale).toInt() / 2) * 2
        var h = ((h0 * scale).toInt() / 2) * 2
        if (w < 2) w = 2
        if (h < 2) h = 2
        val name = "SatLive-" + stamp() + ".mp4"
        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        try {
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoSize(w, h)
            rec.setVideoFrameRate(30)
            rec.setVideoEncodingBitRate(4_000_000)
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SatLive")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val u = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                if (u == null) {
                    finish("تعذّر إنشاء ملف التسجيل")
                    return
                }
                videoUri = u
                val p = contentResolver.openFileDescriptor(u, "w")
                if (p == null) {
                    finish("تعذّر فتح ملف التسجيل")
                    return
                }
                pfd = p
                rec.setOutputFile(p.fileDescriptor)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SatLive")
                dir.mkdirs()
                val f = File(dir, name)
                videoPath = f.absolutePath
                rec.setOutputFile(f.absolutePath)
            }
            rec.prepare()
            recorder = rec
            display = projection?.createVirtualDisplay(
                "SatLiveRec", w, h, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, handler
            )
            rec.start()
            recording = true
            listener?.invoke("rec-start")
        } catch (e: Exception) {
            finish("تعذّر بدء التسجيل: " + (e.message ?: ""))
        }
    }

    private fun stopRecording(notify: Boolean) {
        try { recorder?.stop() } catch (e: Exception) { }
        try { recorder?.reset() } catch (e: Exception) { }
        try { recorder?.release() } catch (e: Exception) { }
        recorder = null
        recording = false
        try { display?.release() } catch (e: Exception) { }
        display = null
        try { pfd?.close() } catch (e: Exception) { }
        pfd = null
        val u = videoUri
        if (u != null) {
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                try { contentResolver.update(u, v, null, null) } catch (e: Exception) { }
            }
            videoUri = null
        }
        val path = videoPath
        if (path != null) {
            try { MediaScannerConnection.scanFile(this, arrayOf(path), arrayOf("video/mp4"), null) } catch (e: Exception) { }
            videoPath = null
        }
        if (notify) listener?.invoke("rec-stop")
    }

    // ───── لقطة الشاشة ─────

    private fun takeShot() {
        val m = screenSize()
        val w = m[0]
        val h = m[1]
        val dpi = m[2]
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ rd ->
            val img = try { rd.acquireLatestImage() } catch (e: Exception) { null }
            if (img == null) return@setOnImageAvailableListener
            try {
                val plane = img.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val rowPadding = rowStride - pixelStride * w
                val padded = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                val shot = Bitmap.createBitmap(padded, 0, 0, w, h)
                saveShot(shot)
                if (shot !== padded) padded.recycle()
                shot.recycle()
            } catch (e: Exception) {
                listener?.invoke("shot-fail")
            } finally {
                try { img.close() } catch (e: Exception) { }
                handler?.post { stopAll() }
            }
        }, handler)
        display = projection?.createVirtualDisplay(
            "SatLiveShot", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler
        )
    }

    private fun saveShot(bmp: Bitmap) {
        val name = "SatLive-" + stamp() + ".png"
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SatLive")
                }
                val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (u == null) {
                    listener?.invoke("shot-fail")
                    return
                }
                contentResolver.openOutputStream(u)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SatLive")
                dir.mkdirs()
                val f = File(dir, name)
                FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                MediaScannerConnection.scanFile(this, arrayOf(f.absolutePath), arrayOf("image/png"), null)
            }
            listener?.invoke("shot-ok")
        } catch (e: Exception) {
            listener?.invoke("shot-fail")
        }
    }

    // ───── الإنهاء ─────

    private fun finish(msg: String) {
        listener?.invoke("fail:$msg")
        stopAll()
    }

    private fun stopAll() {
        if (stopping) return
        stopping = true
        stopRecording(true)
        try { reader?.close() } catch (e: Exception) { }
        reader = null
        try { display?.release() } catch (e: Exception) { }
        display = null
        try { projection?.stop() } catch (e: Exception) { }
        projection = null
        try { stopForeground(true) } catch (e: Exception) { }
        stopSelf()
    }
}
