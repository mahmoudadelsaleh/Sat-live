package com.mas.satlive

import android.content.res.ColorStateList
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * ضبط الطبق: يقرأ بث القناة ويحلّل حزم TS (أخطاء الإرسال، انقطاع العدّادات، فقد التزامن)
 * ويحوّلها إلى نسبة جودة + صفير يزيد سرعته كلما تحسّنت الإشارة.
 */
class SignalActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var list: List<Channel>
    private var pos = 0

    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var gen = 0
    @Volatile private var conn: HttpURLConnection? = null
    private var tone: ToneGenerator? = null
    private var beepOn = true
    private var smoothQ = -1.0
    private var peak = -1
    private var noDataSeconds = 0

    private val pkts = AtomicLong()
    private val nulls = AtomicLong()
    private val tei = AtomicLong()
    private val cc = AtomicLong()
    private val sync = AtomicLong()
    private val bytes = AtomicLong()

    private lateinit var tvCh: TextView
    private lateinit var tvQ: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvInfo: TextView
    private lateinit var tvPeak: TextView
    private lateinit var bar: ProgressBar
    private lateinit var btnSound: MaterialButton

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        list = listOf(Channel(0, "القناة الحالية في الرسيفر")) + store.channels
        val want = intent.getIntExtra("idx", 0)
        pos = list.indexOfFirst { it.idx == want }.coerceAtLeast(0)

        val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            keepScreenOn = true
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        fun tv(size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
            textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        fun lp(top: Int = 8) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

        root.addView(tv(20f, Color.parseColor("#FF9800"), true).apply { text = "ضبط الطبق" }, lp(0))
        tvCh = tv(16f)
        root.addView(tvCh, lp())

        val chRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun bp() = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }
        chRow.addView(MaterialButton(this).apply { text = "القناة السابقة"; setOnClickListener { switchCh(-1) } }, bp())
        chRow.addView(MaterialButton(this).apply { text = "القناة التالية"; setOnClickListener { switchCh(1) } }, bp())
        root.addView(chRow, lp())

        tvQ = tv(72f, Color.GRAY, true).apply { text = "—" }
        root.addView(tvQ, lp(16))
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        root.addView(bar, LinearLayout.LayoutParams(MATCH, dp(14)).apply { topMargin = dp(4) })
        tvStatus = tv(18f).apply { text = "جارٍ الاتصال…" }
        root.addView(tvStatus, lp(12))
        tvInfo = tv(13f, Color.LTGRAY)
        root.addView(tvInfo, lp())
        tvPeak = tv(15f, Color.parseColor("#FFB74D"))
        root.addView(tvPeak, lp(12))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(MaterialButton(this).apply {
            text = "تصفير أعلى قراءة"
            setOnClickListener { peak = -1; renderPeak() }
        }, bp())
        btnSound = MaterialButton(this).apply {
            text = "الصفير: يعمل"
            setOnClickListener {
                beepOn = !beepOn
                text = if (beepOn) "الصفير: يعمل" else "الصفير: متوقف"
            }
        }
        row.addView(btnSound, bp())
        root.addView(row, lp(12))

        root.addView(tv(12f, Color.GRAY).apply {
            text = "حرّك الطبق ببطء وانتظر ثانيتين بعد كل حركة. ١٠٠٪ يعني بث بلا أخطاء، والصفير يسرع كلما تحسنت الإشارة. " +
                "في البث الرقمي لو القراءة ١٠٠٪ ما يظهرش هامش الأمان، فثبّت الطبق في منتصف المنطقة اللي بتفضل فيها ١٠٠٪."
        }, lp(16))
        setContentView(root)
        updateChannelLabel()
    }

    override fun onStart() {
        super.onStart()
        running = true
        try { tone = ToneGenerator(AudioManager.STREAM_MUSIC, 90) } catch (e: Exception) { tone = null }
        startWorker()
        handler.post(tick)
        handler.post(beeper)
    }

    override fun onStop() {
        super.onStop()
        running = false
        stopWorker()
        handler.removeCallbacksAndMessages(null)
        tone?.release(); tone = null
    }

    private fun updateChannelLabel() { tvCh.text = list[pos].name }

    private fun switchCh(d: Int) {
        pos = (pos + d + list.size) % list.size
        updateChannelLabel()
        smoothQ = -1.0; noDataSeconds = 0
        startWorker()
    }

    private fun resetCounters() {
        pkts.set(0); nulls.set(0); tei.set(0); cc.set(0); sync.set(0); bytes.set(0)
    }

    private fun stopWorker() {
        gen++
        try { conn?.disconnect() } catch (e: Exception) { }
        conn = null
    }

    private fun startWorker() {
        stopWorker()
        resetCounters()
        val myGen = gen
        val url = store.url(list[pos].idx)
        thread(name = "ts-reader") { readLoop(url, myGen) }
    }

    private fun readLoop(url: String, myGen: Int) {
        val lastCc = IntArray(8192) { -1 }
        val acc = ByteArray(188 * 600)
        var accLen = 0
        var c: HttpURLConnection? = null
        try {
            val cn = URL(url).openConnection() as HttpURLConnection
            cn.connectTimeout = 6000
            cn.readTimeout = 5000
            c = cn
            conn = cn
            val ins = cn.inputStream
            while (gen == myGen) {
                val n = ins.read(acc, accLen, acc.size - accLen)
                if (n < 0) break
                bytes.addAndGet(n.toLong())
                accLen += n
                var i = 0
                while (i + 188 <= accLen) {
                    if (acc[i].toInt() != 0x47) { sync.incrementAndGet(); i++; continue }
                    if (i + 188 < accLen && acc[i + 188].toInt() != 0x47) { sync.incrementAndGet(); i++; continue }
                    val b1 = acc[i + 1].toInt() and 0xFF
                    val b2 = acc[i + 2].toInt() and 0xFF
                    val b3 = acc[i + 3].toInt() and 0xFF
                    val pid = ((b1 and 0x1F) shl 8) or b2
                    val afc = (b3 shr 4) and 3
                    val cnt = b3 and 0x0F
                    pkts.incrementAndGet()
                    if ((b1 and 0x80) != 0) tei.incrementAndGet()
                    if (pid == 0x1FFF) {
                        nulls.incrementAndGet()
                    } else if ((afc and 1) != 0) {
                        val last = lastCc[pid]
                        if (last >= 0 && cnt != last && cnt != ((last + 1) and 15)) cc.incrementAndGet()
                        lastCc[pid] = cnt
                    }
                    i += 188
                }
                if (i > 0) {
                    System.arraycopy(acc, i, acc, 0, accLen - i)
                    accLen -= i
                }
            }
        } catch (e: Exception) {
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
        if (running && gen == myGen) {
            handler.postDelayed({ if (running && gen == myGen) startWorker() }, 1500)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val p = pkts.getAndSet(0)
            val nl = nulls.getAndSet(0)
            val t = tei.getAndSet(0)
            val c = cc.getAndSet(0)
            val s = sync.getAndSet(0)
            val by = bytes.getAndSet(0)
            val errs = t + c + s
            if (by == 0L) noDataSeconds++ else noDataSeconds = 0
            val raw: Double = when {
                p == 0L && noDataSeconds >= 2 -> -1.0
                p == 0L -> smoothQ.coerceAtLeast(0.0)
                else -> 100.0 - minOf(100.0, errs * 5.0)
            }
            smoothQ = if (smoothQ < 0 || raw < 0) raw else smoothQ * 0.4 + raw * 0.6
            render(smoothQ, errs, by * 8 / 1000, if (p > 0) nl * 100 / p else 0)
            handler.postDelayed(this, 1000)
        }
    }

    private val beeper = object : Runnable {
        override fun run() {
            if (!running) return
            if (beepOn && smoothQ >= 0) {
                try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 50) } catch (e: Exception) { }
            }
            val delay = if (smoothQ < 0) 600L else (1000 - smoothQ * 8.5).toLong().coerceAtLeast(120L)
            handler.postDelayed(this, delay)
        }
    }

    private fun render(q: Double, errs: Long, kbps: Long, nullPct: Long) {
        if (q < 0) {
            tvQ.text = "—"; tvQ.setTextColor(Color.GRAY)
            bar.progress = 0
            tvStatus.text = "لا يصل بث من الرسيفر (لا قفل على القناة أو القناة متوقفة)"
            tvStatus.setTextColor(Color.parseColor("#EF5350"))
            tvInfo.text = ""
            return
        }
        val v = q.toInt()
        val col = when {
            v >= 90 -> Color.parseColor("#66BB6A")
            v >= 60 -> Color.parseColor("#FF9800")
            else -> Color.parseColor("#EF5350")
        }
        tvQ.text = "$v%"; tvQ.setTextColor(col)
        bar.progress = v
        bar.progressTintList = ColorStateList.valueOf(col)
        tvStatus.text = when {
            v >= 90 -> "الإشارة ممتازة بلا أخطاء"
            v >= 60 -> "إشارة متوسطة بها أخطاء"
            else -> "إشارة ضعيفة جداً"
        }
        tvStatus.setTextColor(col)
        tvInfo.text = "المعدل: $kbps kb/s   |   أخطاء/ثانية: $errs   |   حزم فارغة: $nullPct%"
        if (v > peak) peak = v
        renderPeak()
    }

    private fun renderPeak() {
        tvPeak.text = if (peak >= 0) "أعلى قراءة: $peak%" else ""
    }
}
