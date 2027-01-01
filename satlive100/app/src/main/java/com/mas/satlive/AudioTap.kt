package com.mas.satlive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * يقرأ الصوت الحقيقي من الميكروفون (صوت الراديو الخارج من سماعة الهاتف) ويحوّله إلى ٢٤ نطاق ترددي،
 * فالمؤشرات تتحرك على الصوت الفعلي مش على أنيميشن جاهز.
 */
class AudioTap {
    companion object {
        const val BANDS = 24
        fun hasPermission(ctx: Context): Boolean =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    @Volatile private var running = false
    private var thread: Thread? = null
    var onSpectrum: ((FloatArray) -> Unit)? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread { loop() }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        val sr = 44100
        val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8192)
            )
        } catch (e: Exception) {
            return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return
        }
        try {
            rec.startRecording()
        } catch (e: Exception) {
            rec.release()
            return
        }
        val buf = ShortArray(2048)
        val out = FloatArray(BANDS)
        while (running) {
            val n = try { rec.read(buf, 0, buf.size) } catch (e: Exception) { -1 }
            if (n <= 0) {
                try { Thread.sleep(40) } catch (e: InterruptedException) { break }
                continue
            }
            analyse(buf, n, sr, out)
            onSpectrum?.invoke(out.copyOf())
            try { Thread.sleep(28) } catch (e: InterruptedException) { break }
        }
        try { rec.stop() } catch (e: Exception) { }
        rec.release()
    }

    /** Goertzel على ٢٤ نطاق من ٦٠ هرتز إلى ١٢ كيلو، بمقياس لوغاريتمي. */
    private fun analyse(buf: ShortArray, n: Int, sr: Int, out: FloatArray) {
        val size = minOf(n, 2048)
        if (size < 64) { for (i in out.indices) out[i] = 0f; return }
        val lo = 60.0
        val hi = 12000.0
        for (b in 0 until BANDS) {
            val f0 = lo * Math.pow(hi / lo, b.toDouble() / BANDS)
            val f1 = lo * Math.pow(hi / lo, (b + 1).toDouble() / BANDS)
            val f = (f0 + f1) / 2.0
            val w = 2.0 * PI * f / sr
            val cw = cos(w)
            var s0 = 0.0
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until size) {
                s0 = buf[i] / 32768.0 + 2.0 * cw * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = sqrt(s1 * s1 + s2 * s2 - 2.0 * cw * s1 * s2) / size
            val db = 20.0 * kotlin.math.log10(power + 1e-7)
            out[b] = ((db + 60.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
