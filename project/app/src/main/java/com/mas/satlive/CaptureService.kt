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
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * لقطة شاشة، وتسجيل فيديو بالصوت، وتسجيل صوت لوحده — كلها من مشغل الفيديو.
 *
 * الفيديو: MediaProjection → VirtualDisplay → MediaCodec (H.264) → MediaMuxer.
 * الصوت: AudioRecord بـ AudioPlaybackCapture (أندرويد ١٠ وأحدث) عشان يسجل صوت القناة
 * نفسه مش صوت الغرفة؛ وأقل من ١٠ بينزل على المايك.
 * التسجيل بيتم في الكاش وبعدين بيتنشر في المعرض/الملفات عند الإيقاف.
 */
class CaptureService : Service() {

    companion object {
        const val ACTION_SHOT = "com.mas.satlive.cap.SHOT"
        const val ACTION_REC_VIDEO = "com.mas.satlive.cap.RECV"
        const val ACTION_REC_AUDIO = "com.mas.satlive.cap.RECA"
        const val ACTION_STOP = "com.mas.satlive.cap.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "satlive_capture"
        private const val NOTIF_ID = 4711

        @Volatile var recordingVideo = false
        @Volatile var recordingAudio = false

        /** نداء من الخدمة للواجهة: rec-start / rec-stop / shot-ok / shot-fail / fail:… */
        @Volatile var listener: ((String) -> Unit)? = null
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    private var vCodec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var vTrack = -1
    private var aTrack = -1
    private var muxStarted = false
    private var samples = 0L
    @Volatile private var audioDead = false
    @Volatile private var finished = false
    @Volatile private var shotDone = false
    private var videoFile: File? = null
    @Volatile private var stopping = false

    private var aCodec: MediaCodec? = null
    private var record: AudioRecord? = null
    private var wavFile: File? = null
    private var wavOut: FileOutputStream? = null
    private var wavBytes = 0L

    private val bufInfo = MediaCodec.BufferInfo()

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
        // الإيقاف بيتنفذ قبل أي إشعار: لو الفورجراوند اتطلب من غير بروجيكشن شغال، أندرويد ١٤ بيرفضه
        if (action == ACTION_STOP) { stopEverything(true); return START_NOT_STICKY }
        if (recordingVideo || recordingAudio) {
            listener?.invoke("fail:فيه تسجيل شغال — أوقفه الأول")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        finished = false
        startAsForeground(action)
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (code == 0 || data == null) { finish("لم يصل إذن التسجيل"); return START_NOT_STICKY }
        beginProjection(code, data, action)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopEverything(false)
        thread?.quitSafely()
        super.onDestroy()
    }

    // ───── إشعار الخدمة الأمامية ─────

    private fun startAsForeground(action: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL_ID, "التسجيل واللقطات", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when (action) {
            ACTION_REC_VIDEO -> "سات لايف 2: تسجيل فيديو"
            ACTION_REC_AUDIO -> "سات لايف 2: تسجيل صوت"
            else -> "سات لايف 2: لقطة شاشة"
        }
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(if (action == ACTION_SHOT) "جارٍ الحفظ…" else "اضغط إيقاف للإنهاء")
            .setOngoing(true)
            .setContentIntent(open)
        if (action != ACTION_SHOT) b.addAction(0, "إيقاف", stop)
        val n: Notification = b.build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    // ───── بدء الالتقاط ─────

    private fun beginProjection(code: Int, data: Intent, action: String) {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = try { mgr.getMediaProjection(code, data) } catch (e: Exception) { null }
        if (mp == null) { finish("تعذّر بدء التقاط الشاشة"); return }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { handler?.post { stopEverything(true) } }
        }, handler)
        when (action) {
            ACTION_SHOT -> takeShot()
            ACTION_REC_AUDIO -> startAudioOnly()
            else -> startVideoWithAudio()
        }
    }

    private fun screenSize(): IntArray {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(m)
        return intArrayOf(m.widthPixels, m.heightPixels, m.densityDpi)
    }

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    private fun even(v: Int) = if (v % 2 == 0) v else v - 1

    // ───── فيديو + صوت ─────

    private fun startVideoWithAudio() {
        val m = screenSize()
        val scale = minOf(1280f / m[0], 720f / m[1], 1f)
        val w = even((m[0] * scale).toInt()).coerceAtLeast(2)
        val h = even((m[1] * scale).toInt()).coerceAtLeast(2)
        try {
            val f = File(cacheDir, "SatLive-" + stamp() + ".mp4")
            videoFile = f
            muxer = MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            val vc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            vc.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = vc.createInputSurface()
            vc.start()
            vCodec = vc

            display = projection?.createVirtualDisplay(
                "SatLiveRec", w, h, m[2],
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, input, null, handler
            )

            startAudioEncoder()
            recordingVideo = true
            listener?.invoke("rec-start")
            drainVideo()
            drainAudio()
        } catch (e: Exception) {
            finish("تعذّر بدء التسجيل: " + (e.message ?: ""))
        }
    }

    private fun startAudioEncoder() {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val ac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        ac.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        ac.start()
        val rec = openAudioRecord()
        if (rec == null) {
            // من غير صوت برضه بنسجل الصورة، أحسن من ملف فاضي
            audioDead = true
            aCodec = null
            try { ac.stop() } catch (e: Exception) { }
            try { ac.release() } catch (e: Exception) { }
            return
        }
        aCodec = ac
        record = rec
    }

    /** صوت القناة نفسه على أندرويد ١٠+، والمايك قبله. */
    private fun openAudioRecord(): AudioRecord? {
        val sr = 44100
        val chMask = AudioFormat.CHANNEL_IN_STEREO
        val enc = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sr, chMask, enc).coerceAtLeast(4096) * 2
        return try {
            val mp = projection
            if (Build.VERSION.SDK_INT >= 29 && mp != null) {
                val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .build()
                AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(enc).setSampleRate(sr).setChannelMask(chMask).build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setAudioPlaybackCaptureConfig(cfg)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioRecord(android.media.MediaRecorder.AudioSource.MIC, sr, chMask, enc, minBuf)
            }
        } catch (e: Exception) { null }
    }

    private fun drainVideo() {
        Thread {
            val codec = vCodec ?: return@Thread
            try {
                while (!stopping) {
                    val idx = codec.dequeueOutputBuffer(bufInfo, 10_000)
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) continue
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (vTrack < 0) vTrack = muxer?.addTrack(codec.outputFormat) ?: -1
                        tryStartMuxer()
                        continue
                    }
                    if (idx < 0) continue
                    val buf: ByteBuffer? = codec.getOutputBuffer(idx)
                    if (buf != null && bufInfo.size > 0 && (bufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (muxStarted && vTrack >= 0) {
                            buf.position(bufInfo.offset)
                            buf.limit(bufInfo.offset + bufInfo.size)
                            try { muxer?.writeSampleData(vTrack, buf, bufInfo); samples++ } catch (e: Exception) { }
                        }
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            } catch (e: Exception) { }
        }.start()
    }

    private fun drainAudio() {
        Thread {
            val codec = aCodec ?: return@Thread
            val rec = record
            val readBuf = ByteArray(8192)
            try {
                rec?.startRecording()
                while (!stopping) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val ib = codec.getInputBuffer(inIdx)
                        var n = 0
                        if (rec != null) n = rec.read(readBuf, 0, readBuf.size)
                        if (ib != null) {
                            ib.clear()
                            if (n > 0) ib.put(readBuf, 0, n)
                        }
                        codec.queueInputBuffer(inIdx, 0, if (n > 0) n else 0, System.nanoTime() / 1000, 0)
                    }
                    val outIdx = codec.dequeueOutputBuffer(bufInfo, 10_000)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (aTrack < 0) aTrack = muxer?.addTrack(codec.outputFormat) ?: -1
                        tryStartMuxer()
                        continue
                    }
                    if (outIdx >= 0) {
                        val ob: ByteBuffer? = codec.getOutputBuffer(outIdx)
                        if (ob != null && bufInfo.size > 0 && (bufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (muxStarted && aTrack >= 0) {
                                ob.position(bufInfo.offset)
                                ob.limit(bufInfo.offset + bufInfo.size)
                                try { muxer?.writeSampleData(aTrack, ob, bufInfo) } catch (e: Exception) { }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                }
            } catch (e: Exception) { }
        }.start()
    }

    private fun tryStartMuxer() {
        if (muxStarted) return
        if (vTrack < 0) return
        if (aTrack < 0 && !audioDead) return   // مستنيين مسار الصوت، إلا لو اتقرر إن مفيش صوت
        try {
            muxer?.start()
            muxStarted = true
        } catch (e: Exception) { }
    }

    // ───── صوت لوحده ─────

    private fun startAudioOnly() {
        try {
            val f = File(cacheDir, "SatLive-" + stamp() + ".wav")
            wavFile = f
            val out = FileOutputStream(f)
            out.write(ByteArray(44))
            wavOut = out
            wavBytes = 0
            val rec = openAudioRecord() ?: run { finish("تعذّر فتح مصدر الصوت"); return }
            record = rec
            rec.startRecording()
            recordingAudio = true
            listener?.invoke("rec-start")
            Thread {
                val buf = ByteArray(8192)
                try {
                    while (!stopping) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n > 0) { out.write(buf, 0, n); wavBytes += n }
                    }
                } catch (e: Exception) { }
            }.start()
        } catch (e: Exception) {
            finish("تعذّر بدء تسجيل الصوت: " + (e.message ?: ""))
        }
    }

    // ───── لقطة الشاشة ─────

    private fun takeShot() {
        val m = screenSize()
        val w = m[0]
        val h = m[1]
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ rd ->
            val img = try { rd.acquireLatestImage() } catch (e: Exception) { null }
            if (img == null) return@setOnImageAvailableListener
            try {
                val plane = img.planes[0]
                val rowPadding = plane.rowStride - plane.pixelStride * w
                val padded = Bitmap.createBitmap(w + rowPadding / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                val shot = Bitmap.createBitmap(padded, 0, 0, w, h)
                saveShot(shot)
                if (shot !== padded) padded.recycle()
                shot.recycle()
            } catch (e: Exception) {
                listener?.invoke("shot-fail")
            } finally {
                shotDone = true
                try { img.close() } catch (e: Exception) { }
                handler?.post { stopEverything(false) }
            }
        }, handler)
        display = projection?.createVirtualDisplay(
            "SatLiveShot", w, h, m[2],
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler
        )
        if (display == null) { listener?.invoke("shot-fail"); stopEverything(false); return }
        // لو مفيش صورة وصلت في ٤ ثواني، منسيبش الخدمة معلّقة
        handler?.postDelayed({
            if (!shotDone) { listener?.invoke("shot-fail"); stopEverything(false) }
        }, 4000)
    }

    private fun saveShot(bmp: Bitmap) {
        try {
            val f = File(cacheDir, "SatLive-" + stamp() + ".png")
            FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val where = publish(f, 0, "image/png")
            listener?.invoke("shot-ok:$where")
        } catch (e: Exception) {
            listener?.invoke("shot-fail")
        }
    }

    /** ينشر الملف في المعرض (أندرويد ١٠+) أو في مجلد التطبيق، ويرجّع مكانه. */
    private fun publish(f: File, kind: Int, mime: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = when (kind) {
                0 -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                1 -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val rel = when (kind) { 0 -> "Pictures/SatLive"; 1 -> "Movies/SatLive"; else -> "Music/SatLive" }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
            }
            val uri = try { contentResolver.insert(collection, values) } catch (e: Exception) { null }
            if (uri != null) {
                try {
                    contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
                    f.delete()
                    return "$rel/${f.name}"
                } catch (e: Exception) { }
            }
        }
        val sub = when (kind) { 0 -> "Pictures"; 1 -> "Movies"; else -> "Music" }
        val dir = File(getExternalFilesDir(null) ?: filesDir, sub)
        dir.mkdirs()
        val dest = File(dir, f.name)
        if (f.renameTo(dest)) return dest.absolutePath
        return f.absolutePath
    }

    // ───── الإنهاء ─────

    private fun stopEverything(notify: Boolean) {
        if (finished) return
        finished = true
        stopping = true
        try { vCodec?.signalEndOfInputStream() } catch (e: Exception) { }
        try { Thread.sleep(150) } catch (e: Exception) { }
        try { vCodec?.stop() } catch (e: Exception) { }
        try { vCodec?.release() } catch (e: Exception) { }
        vCodec = null
        try { display?.release() } catch (e: Exception) { }
        display = null
        try { if (muxStarted) muxer?.stop() } catch (e: Exception) { }
        try { muxer?.release() } catch (e: Exception) { }
        muxer = null
        muxStarted = false

        try { record?.stop() } catch (e: Exception) { }
        try { record?.release() } catch (e: Exception) { }
        record = null
        try { aCodec?.stop() } catch (e: Exception) { }
        try { aCodec?.release() } catch (e: Exception) { }
        aCodec = null

        val wasVideo = recordingVideo
        val wasAudio = recordingAudio
        recordingVideo = false
        recordingAudio = false

        val out = wavOut
        if (out != null) {
            try {
                out.flush()
                writeWavHeader(out, wavBytes)
                out.close()
            } catch (e: Exception) { }
            wavOut = null
            val f = wavFile
            if (f != null && f.exists()) {
                if (wavBytes > 0) {
                    val where = publish(f, 2, "audio/wav")
                    listener?.invoke("rec-saved:$where")
                } else {
                    f.delete()
                    listener?.invoke("fail:تسجيل الصوت طلع فاضي — جرّب تاني")
                }
            }
            wavFile = null
        }

        val vf = videoFile
        if (vf != null && vf.exists()) {
            if (muxStarted && samples > 0) {
                val where = publish(vf, 1, "video/mp4")
                listener?.invoke("rec-saved:$where")
            } else {
                vf.delete()
                listener?.invoke("fail:التسجيل طلع فاضي — جرّب تاني")
            }
            videoFile = null
        }

        try { projection?.stop() } catch (e: Exception) { }
        projection = null
        if (notify && (wasVideo || wasAudio)) listener?.invoke("rec-stop")
        try { stopForeground(true) } catch (e: Exception) { }
        stopSelf()
    }

    private fun writeWavHeader(out: FileOutputStream, dataLen: Long) {
        val header = ByteArray(44)
        fun putStr(pos: Int, s: String) { for (i in s.indices) header[pos + i] = s[i].code.toByte() }
        fun putInt(pos: Int, v: Int) {
            header[pos] = (v and 0xFF).toByte()
            header[pos + 1] = ((v shr 8) and 0xFF).toByte()
            header[pos + 2] = ((v shr 16) and 0xFF).toByte()
            header[pos + 3] = ((v shr 24) and 0xFF).toByte()
        }
        putStr(0, "RIFF"); putInt(4, (36 + dataLen).toInt()); putStr(8, "WAVE")
        putStr(12, "fmt "); putInt(16, 16); putInt(20, 1); putInt(22, 2)
        putInt(24, 44100); putInt(28, 44100 * 4); putInt(32, 4); putInt(34, 16)
        putStr(36, "data"); putInt(40, dataLen.toInt())
        out.channel.position(0)
        out.write(header)
        out.flush()
    }

    private fun finish(msg: String) {
        listener?.invoke("fail:$msg")
        stopEverything(false)
    }
}
