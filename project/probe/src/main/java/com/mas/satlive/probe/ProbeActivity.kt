package com.mas.satlive.probe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * SatLive Probe: فحص شبكة الرسيفرات — اكتشاف، منافذ، مسارات API، أشكال البث، ولقطة الشاشة.
 * كل الفحص محدود: مهلة لكل طلب، سقف لعدد الطلبات، وزر إيقاف.
 */
class ProbeActivity : AppCompatActivity() {

    private val report = StringBuilder()
    private lateinit var resultsBox: LinearLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    @Volatile private var running = false
    @Volatile private var cancel = false

    private val maxProbes = 220
    private var probeCount = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }
        root.addView(TextView(this).apply {
            text = "SatLive Probe"
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "فحص شبكة الرسيفرات: اكتشاف، منافذ، مسارات API، أشكال البث، ولقطة الشاشة"
            setTextColor(Color.parseColor("#B0BEC5"))
            textSize = 11f
            setPadding(0, dp(2), 0, dp(8))
        })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(action("▶ ابدأ الفحص", Color.parseColor("#66BB6A")) { start() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        buttons.addView(action("⏹ إيقاف", Color.parseColor("#EF5350")) { cancel = true }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        root.addView(buttons)

        status = TextView(this).apply {
            text = "جاهز. اضغط «ابدأ الفحص» والموبايل على نفس شبكة الرسيفر."
            setTextColor(Color.parseColor("#FFCC80"))
            textSize = 12f
            setPadding(0, dp(8), 0, dp(6))
        }
        root.addView(status)

        resultsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this)
        scroll.addView(resultsBox)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(action("📋 نسخ التقرير", Color.parseColor("#4FC3F7")) { copyReport() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        bottom.addView(action("📤 مشاركة", Color.parseColor("#FFB74D")) { shareReport() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        bottom.addView(action("🧹 مسح", Color.WHITE) { clear() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        root.addView(bottom)

        setContentView(root)

        val last = File(filesDir, "last_report.txt")
        if (last.exists()) {
            try {
                val txt = last.readText()
                report.append(txt)
                for (l in txt.lines()) addLine(l, false)
                status.text = "آخر تقرير محفوظ على الجهاز. اضغط «ابدأ الفحص» لتقرير جديد."
            } catch (e: Exception) { }
        }
    }

    private fun action(t: String, color: Int, a: () -> Unit) = TextView(this).apply {
        text = t
        setTextColor(color)
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(11), dp(10), dp(11))
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#3A3D5C"), Color.parseColor("#262840"))
        ).apply {
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor("#55587A"))
        }
        setOnClickListener { a() }
    }

    private fun addLine(text: String, scrollToEnd: Boolean = true) {
        if (text.isBlank()) return
        val tv = TextView(this).apply {
            this.text = text
            textSize = 11.5f
            setTextColor(
                when {
                    text.startsWith("✅") -> Color.parseColor("#A5D6A7")
                    text.startsWith("❌") -> Color.parseColor("#EF9A9A")
                    text.startsWith("⚠") -> Color.parseColor("#FFCC80")
                    text.startsWith("—") -> Color.parseColor("#90CAF9")
                    else -> Color.WHITE
                }
            )
            typeface = if (text.startsWith("—")) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
            setPadding(0, dp(2), 0, dp(2))
        }
        resultsBox.addView(tv)
        if (scrollToEnd) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun log(text: String) {
        report.append(text).append('\n')
        runOnUiThread { addLine(text) }
    }

    private fun clear() {
        if (running) {
            toast("أوقف الفحص الأول")
            return
        }
        resultsBox.removeAllViews()
        report.setLength(0)
        status.text = "جاهز."
    }

    private fun copyReport() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("satlive-probe", report.toString()))
        toast("تم نسخ التقرير")
    }

    private fun shareReport() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "تقرير SatLive Probe")
            putExtra(Intent.EXTRA_TEXT, report.toString())
        }
        try {
            startActivity(Intent.createChooser(i, "مشاركة التقرير"))
        } catch (e: Exception) {
            toast("تعذّرت المشاركة")
        }
    }

    private fun save() {
        try {
            File(filesDir, "last_report.txt").writeText(report.toString())
        } catch (e: Exception) { }
    }

    private fun start() {
        if (running) {
            toast("الفحص شغّال")
            return
        }
        running = true
        cancel = false
        probeCount = 0
        resultsBox.removeAllViews()
        report.setLength(0)
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
        log("— تقرير SatLive Probe — $stamp")
        Thread { scan() }.start()
    }

    private fun setStatus(t: String) = runOnUiThread { status.text = t }

    private fun budgetLeft(): Boolean = probeCount < maxProbes && !cancel

    private fun scan() {
        try {
            setStatus("١/٥ اكتشاف الأجهزة: SSDP…")
            log("— ١) الاكتشاف")
            val hosts = LinkedHashMap<String, Host>()
            Net.ssdp(this, { cancel }) { h ->
                if (!hosts.containsKey(h.ip)) {
                    hosts[h.ip] = h
                    log("✅ SSDP: ${h.ip}" + (if (h.server.isNotBlank()) " • SERVER: ${h.server}" else ""))
                }
            }
            if (cancel) return finishScan()
            setStatus("١/٥ اكتشاف الأجهزة: mDNS…")
            Net.mdns(this, { cancel }) { h ->
                if (!hosts.containsKey(h.ip)) {
                    hosts[h.ip] = h
                    log("✅ mDNS: ${h.ip}")
                }
            }
            if (cancel) return finishScan()
            setStatus("١/٥ فحص الشبكة المحلية…")
            Net.sweep({ cancel }, { h ->
                if (!hosts.containsKey(h.ip)) {
                    hosts[h.ip] = h
                    log("✅ فحص الشبكة: ${h.ip}")
                }
            }, { hit ->
                log("   منفذ مفتوح ${hit.ip}:${hit.port}")
            }, { p -> setStatus("١/٥ $p") })
            val subnets = Net.localSubnets()
            log(if (subnets.isEmpty()) "⚠ لا توجد شبكة محلية — تأكد من الواي فاي" else "   الشبكات المحلية: " + subnets.joinToString(", "))
            if (hosts.isEmpty()) {
                log("❌ لم يُعثر على أي جهاز. تأكد إن الموبايل على نفس شبكة الرسيفر.")
                return finishScan()
            }

            setStatus("٢/٥ فحص المنافذ…")
            log("")
            log("— ٢) المنافذ المفتوحة")
            val targets = hosts.values.take(6)
            val openByHost = LinkedHashMap<String, MutableList<Int>>()
            for (h in targets) {
                if (cancel) break
                setStatus("٢/٥ فحص منافذ ${h.ip}…")
                val open = ArrayList<Int>()
                Net.scanPorts(h.ip, { cancel }) { hit ->
                    open.add(hit.port)
                    log("✅ ${hit.ip}:${hit.port} مفتوح")
                }
                open.sort()
                openByHost[h.ip] = open
                if (open.isEmpty()) log("❌ ${h.ip}: مفيش أي منفذ من القائمة مفتوح")
                else log("   ${h.ip}: المنافذ المفتوحة " + open.joinToString(", "))
            }

            setStatus("٣/٥ فحص مسارات API…")
            log("")
            log("— ٣) مسارات API (GET و POST)")
            val httpPorts = listOf(80, 8080, 8081, 8001, 9890, 9090, 49000, 1234)
            for ((ip, open) in openByHost) {
                if (cancel) break
                val webPorts = open.filter { httpPorts.contains(it) }.take(3)
                if (webPorts.isEmpty()) {
                    log("⚠ $ip: مفيش منفذ HTTP مفتوح، فما فيش فحص مسارات")
                    continue
                }
                for (port in webPorts) {
                    if (cancel) break
                    val deadline = System.currentTimeMillis() + 90_000
                    log("— $ip:$port")
                    val pool = Executors.newFixedThreadPool(3)
                    val found = Collections.synchronizedList(ArrayList<String>())
                    for (path in Net.API_PATHS) {
                        if (!budgetLeft()) break
                        if (System.currentTimeMillis() > deadline) {
                            log("⚠ انتهت مهلة هذا المنفذ، باقي المسارات ما اتفحصتش")
                            break
                        }
                        pool.execute {
                            if (!budgetLeft()) return@execute
                            probeCount++
                            val url = "http://$ip:$port$path"
                            val g = Net.httpProbe(url, "GET", { cancel })
                            if (g.status != -1) found.add(g.line() + if (g.body.isNotBlank()) "  ⟵ " + g.body else "")
                            if (budgetLeft() && (g.status == -1 || g.status >= 400)) {
                                probeCount++
                                val p = Net.httpProbe(url, "POST", { cancel })
                                if (p.status != -1 && p.status != g.status) {
                                    found.add(p.line() + if (p.body.isNotBlank()) "  ⟵ " + p.body else "")
                                }
                            }
                        }
                    }
                    pool.shutdown()
                    try { pool.awaitTermination(45, TimeUnit.SECONDS) } catch (e: Exception) { }
                    val list = ArrayList(found)
                    if (list.isEmpty()) log("❌ مفيش رد على أي مسار")
                    else for (l in list) log(l)
                }
            }

            setStatus("٤/٥ فحص أشكال البث…")
            log("")
            log("— ٤) البث (TS / HLS / RTSP / UDP)")
            log("   ملاحظة: UDP/RTP مش ممكن فحصه بطلب، محتاج مستقبل حزم.")
            for ((ip, open) in openByHost) {
                if (cancel) break
                val ports = open.filter { httpPorts.contains(it) || it == 554 }.take(3)
                for (port in ports) {
                    if (cancel || !budgetLeft()) break
                    for ((url, label) in Net.streamUrls(ip, port)) {
                        if (!budgetLeft()) break
                        probeCount++
                        val v = Net.streamProbe(url, { cancel })
                        log(if (v.ok) "✅ $label • $url — ${v.detail}" else "❌ $label • $url — ${v.detail}")
                    }
                }
            }

            setStatus("٥/٥ فحص لقطة الشاشة…")
            log("")
            log("— ٥) لقطة شاشة من الرسيفر")
            var shot = false
            for ((ip, open) in openByHost) {
                if (cancel) break
                for (port in open.filter { httpPorts.contains(it) }.take(3)) {
                    for (path in Net.snapshotPaths()) {
                        if (!budgetLeft()) break
                        probeCount++
                        val url = "http://$ip:$port$path"
                        val r = Net.httpProbe(url, "GET", { cancel })
                        val jpeg = r.first.startsWith("ff d8")
                        if (jpeg) {
                            shot = true
                            log("✅ لقطة محتملة: $url → ${r.status} ${r.type} (${r.first})")
                        } else {
                            log("❌ $url → ${if (r.status == -1) "لا رد" else r.status.toString()}")
                        }
                    }
                }
            }
            log("")
            if (shot) {
                log("— الخلاصة: الرسيفر بيوفّر صورة/لقطة على مسار من اللي فوق، وده الطريق الوحيد إن التطبيق يشوف شاشة التلفاز.")
            } else {
                log("— الخلاصة: مفيش أي مسار بيرجّع صورة. يعني مفيش طريقة يشوف التطبيق شاشة التلفاز من غير مصدر تاني زي ADB.")
            }
            if (probeCount >= maxProbes) log("⚠ وصلنا لسقف $maxProbes طلب، الفحص وقف عند السقف.")
        } catch (e: Exception) {
            log("❌ خطأ في الفحص: " + e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            finishScan()
        }
    }

    private fun finishScan() {
        log("")
        log("— انتهى الفحص (${probeCount} طلب)")
        save()
        running = false
        runOnUiThread {
            status.text = if (cancel) "تم الإيقاف. التقرير محفوظ على الجهاز." else "انتهى الفحص. التقرير محفوظ على الجهاز."
        }
    }
}
