package com.mas.satlive

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.util.Collections

/**
 * مسح الشبكة على مراحل:
 * ١) أجهزة (IP hosts) ← ٢) اختيار جهاز ← ٣) منافذ ← ٤) بروتوكولات البث والإرسال/الاستقبال ← ٥) الريموت والخلاصة.
 * معمّم على أي رسيفر من أي معالج، رسيفرات أندرويد، أندرويد مدمج في الشاشة، Google TV، وأي شاشة ذكية.
 */
class ScanActivity : AppCompatActivity() {

    private val store by lazy { Store(this) }

    private lateinit var body: LinearLayout
    private lateinit var stepsBar: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var btnMain: TextView
    private lateinit var btnBack: TextView

    private lateinit var manualField: android.widget.EditText
    private val hosts = LinkedHashMap<String, FoundDevice>()
    private var chosen = ""
    private val ports = ArrayList<Pair<Int, String>>()
    private val findings = ArrayList<String>()
    private var streamUrl = ""
    private var ident = ""
    private var family = ""
    private var step = 0
    private var busy = false
    @Volatile private var stopFlag = false
    private val report = StringBuilder()

    private val stepNames = arrayOf("الأجهزة", "الجهاز", "المنافذ", "البروتوكولات", "الريموت", "الخلاصة")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(6))
        }
        head.addView(TextView(this).apply {
            text = "مسح الشبكة على مراحل"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(this).apply {
            text = "إغلاق ✕"
            setTextColor(Color.parseColor("#B0BEC5"))
            textSize = 13f
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { stopFlag = true; finish() }
        })
        root.addView(head)

        stepsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), 0, dp(8), dp(6))
        }
        root.addView(stepsBar)

        // المسار اليدوي: أول حاجة على الشاشة — اكتب IP أو IP:port وادخل على طول
        val manualCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(6))
        }
        manualCard.addView(TextView(this).apply {
            text = "✏️ أو اظبط العنوان يدويًا: اكتب IP أو IP:port (مثال 192.168.1.88:9890)"
            setTextColor(Color.parseColor("#90CAF9"))
            textSize = 11f
        })
        val manualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
        }
        manualField = android.widget.EditText(this).apply {
            hint = "192.168.1.88 أو 192.168.1.88:9890"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#78909C"))
            textSize = 13f
            setSingleLine()
            setBackgroundColor(Color.parseColor("#1A1A2E"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setText(store.host)
        }
        manualRow.addView(manualField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(6), 0) })
        manualRow.addView(button("▶ ابدأ على العنوان", "#4FC3F7") { startManual(manualField.text.toString()) })
        manualCard.addView(manualRow)
        root.addView(manualCard)

        statusText = TextView(this).apply {
            text = "اختار: اكتب عنوان يدوي فوق، أو اكتشف الأجهزة على الشبكة."
            setTextColor(Color.parseColor("#FFCC80"))
            textSize = 11.5f
            setPadding(dp(12), 0, dp(12), dp(6))
        }
        root.addView(statusText)

        val scroll = ScrollView(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(10), dp(10))
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), dp(10))
        }
        btnBack = button("↩ السابق", "#78909C") { if (step > 0) { step--; render() } }
        btnMain = button("▶ ابدأ الاكتشاف", "#66BB6A") { mainAction() }
        bar.addView(btnBack, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        bar.addView(btnMain, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f).apply { setMargins(dp(3), 0, dp(3), 0) })
        root.addView(bar)

        setContentView(root)
        render()
    }

    override fun onDestroy() {
        stopFlag = true
        super.onDestroy()
    }

    // ───── الواجهة ─────

    private fun button(text: String, colorHex: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor(colorHex))
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(10), dp(10), dp(10))
        background = UiKit.grad(
            this@ScanActivity, Color.parseColor("#3A3D5C"), Color.parseColor("#262840"),
            Color.parseColor("#55587A"), false, 14
        )
        setOnClickListener { if (!busy) onClick() else toast("فيه فحص شغّال، استنى") }
    }

    private fun row(text: String, color: Int = Color.WHITE, size: Float = 12f, click: (() -> Unit)? = null): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = size
            typeface = Typeface.MONOSPACE
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A1A2E"))
                cornerRadius = dp(10).toFloat()
            }
            if (click != null) setOnClickListener { if (!busy) click() else toast("فيه فحص شغّال، استنى") }
        }

    private fun section(title: String) {
        body.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#90CAF9"))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(10), dp(4), dp(4))
        })
    }

    private fun render() {
        stepsBar.removeAllViews()
        for (i in stepNames.indices) {
            val on = i == step
            stepsBar.addView(TextView(this).apply {
                text = "${i + 1}. ${stepNames[i]}"
                textSize = 9.5f
                setTextColor(if (on) Color.parseColor("#0F0E2A") else Color.parseColor("#B0BEC5"))
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (on) "#FFB74D" else "#1A1A2E"))
                    cornerRadius = dp(10).toFloat()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(1), 0, dp(1), 0) })
        }

        body.removeAllViews()
        btnMain.text = when (step) {
            0 -> "▶ ابدأ الاكتشاف"
            1 -> "🔌 فحص المنافذ"
            2 -> "🎛 فحص البروتوكولات"
            3 -> "📡 فحص الريموت"
            4 -> "📋 الخلاصة"
            else -> "تم"
        }
        btnBack.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        when (step) {
            0 -> renderHosts()
            1 -> renderChosen()
            2 -> renderPorts()
            3 -> renderProtocols()
            4 -> renderRemote()
            else -> renderSummary()
        }
    }

    private fun mainAction() {
        when (step) {
            0 -> discover()
            1 -> { step = 2; render(); scanPortsNow() }
            2 -> { step = 3; render(); runProtocols() }
            3 -> { step = 4; render(); detectRemote() }
            4 -> { step = 5; render() }
            else -> finish()
        }
    }

    // ───── ١) الأجهزة ─────

    private fun renderHosts() {
        section("١) أجهزة الشبكة (${hosts.size})")
        if (hosts.isEmpty()) {
            body.addView(row("لسه ما اكتشفناش حاجة. اضغط «ابدأ الاكتشاف» تحت.\nالاكتشاف: SSDP + mDNS + فحص سريع للشبكة المحلية."))
            return
        }
        for ((ip, d) in hosts) {
            val extra = buildString {
                if (d.name.isNotBlank()) append(d.name)
                if (d.hint.isNotBlank()) append(" • ").append(d.hint)
                append(" • ").append(d.via)
            }
            body.addView(row("📶 $ip\n$extra", Color.WHITE, 12f) { chooseHost(ip) })
            body.addView(space())
        }
        body.addView(row("اضغط على أي IP تختاره، وبعدها نفحص منافذه."))
    }

    private fun space() = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(6)) }

    private fun discover() {
        if (busy) return
        busy = true
        stopFlag = false
        hosts.clear()
        render()
        status("🔎 بندوّر على أجهزة: SSDP و mDNS وبعدها فحص الشبكة…")
        Thread {
            try {
                NetDiscover.search(this, { d ->
                    val cur = hosts[d.host]
                    if (cur == null) {
                        hosts[d.host] = d
                    } else if (cur.port == 0 && d.port != 0) {
                        hosts[d.host] = d
                    }
                    runOnUiThread { render() }
                }, {
                    runOnUiThread {
                        busy = false
                        status(if (hosts.isEmpty()) "ما لقيناش أجهزة. تأكد إن الموبايل على نفس شبكة الجهاز." else "لقينا ${hosts.size} جهاز. اختار واحد.")
                        render()
                    }
                })
            } catch (e: Exception) {
                runOnUiThread { busy = false; status("خطأ في الاكتشاف: ${e.message}"); render() }
            }
        }.start()
    }

    /**
     * مسار يدوي: IP أو IP:port → على طول مرحلة المنافذ (أو البروتوكولات لو المنفذ مكتوب)،
     * من غير اكتشاف ومن غير خطوة اختيار الجهاز.
     */
    private fun startManual(raw: String) {
        val s = raw.trim().replace("http://", "").replace("https://", "").trimEnd('/')
        val m = Regex("^(\\d{1,3}(?:\\.\\d{1,3}){3})(?::(\\d{1,5}))?$").find(s)
        if (m == null) {
            toast("اكتب عنوان صحيح زي 192.168.1.88 أو 192.168.1.88:9890")
            return
        }
        val ip = m.groupValues[1]
        val port = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..65535 }
        chosen = ip
        hosts[ip] = FoundDevice(ip, port ?: 0, "عنوان يدوي", "manual", Protocols.CUSTOM, "من الإدخال اليدوي")
        ports.clear()
        findings.clear()
        streamUrl = ""
        ident = ""
        family = ""
        if (port != null) {
            val label = NetScan.PORTS.firstOrNull { it.first == port }?.second ?: "منفذ مخصص"
            ports.add(port to label)
            step = 3
            render()
            status("بنفحص البروتوكولات على $ip:$port — ولو عايز فحص كل المنافذ ارجع خطوة واحدة")
            runProtocols()
        } else {
            step = 2
            render()
            status("بنفحص منافذ $ip…")
            scanPortsNow()
        }
    }

    private fun chooseHost(ip: String) {
        chosen = ip
        ports.clear()
        findings.clear()
        streamUrl = ""
        ident = ""
        family = ""
        step = 1
        render()
    }

    // ───── ٢) الجهاز المختار ─────

    private fun renderChosen() {
        section("٢) الجهاز المختار")
        body.addView(row("🎯 $chosen\n${hosts[chosen]?.name ?: ""} ${hosts[chosen]?.hint ?: ""}", Color.parseColor("#A5D6A7"), 13f))
        body.addView(space())
        body.addView(row("الخطوة الجاية: فحص منافذ الجهاز (${NetScan.PORTS.size} منفذ معروف للرسيفرات وأجهزة أندرويد والشاشات).\nاضغط «فحص المنافذ» تحت."))
    }

    // ───── ٣) المنافذ ─────

    private fun renderPorts() {
        section("٣) المنافذ المفتوحة (${ports.size})")
        if (ports.isEmpty()) {
            body.addView(row(if (busy) "بيفحص المنافذ…" else "ما لقيناش منافذ مفتوحة على الجهاز ده."))
            return
        }
        for ((p, label) in ports) {
            body.addView(row("✅ $p — $label", Color.parseColor("#A5D6A7"), 12f))
            body.addView(space())
        }
        body.addView(row("المنافذ دي هي أساس المرحلة اللي بعدها: البث (TS/HLS/RTSP/RTMP) والتحكم (ريموت/اقتران)."))
    }

    private fun scanPortsNow() {
        if (busy) return
        busy = true
        stopFlag = false
        ports.clear()
        render()
        status("🔌 بيفحص منافذ $chosen…")
        Thread {
            NetScan.scanPorts(chosen, { p, label ->
                synchronized(ports) { ports.add(p to label) }
                runOnUiThread { render() }
            }, { n, total -> status("🔌 فحص المنافذ: $n من $total") }, {
                runOnUiThread {
                    synchronized(ports) { ports.sortBy { it.first } }
                    busy = false
                    status(if (ports.isEmpty()) "مفيش منافذ مفتوحة." else "لقينا ${ports.size} منفذ مفتوح. التالي: البروتوكولات.")
                    render()
                }
            })
        }.start()
    }

    // ───── ٤) البروتوكولات ─────

    private fun renderProtocols() {
        section("٤) البروتوكولات (بث / إرسال / استقبال)")
        if (findings.isEmpty()) {
            body.addView(row(if (busy) "بيفحص البروتوكولات…" else "لسه ما فحصناش. اضغط «فحص البروتوكولات» تحت."))
            return
        }
        for (f in findings) {
            val ok = f.startsWith("✅")
            body.addView(row(f, if (ok) Color.parseColor("#A5D6A7") else Color.parseColor("#B0BEC5"), 11.5f))
            body.addView(space())
        }
        if (streamUrl.isNotBlank()) {
            body.addView(row("▶ جرّب تشغيل: $streamUrl", Color.parseColor("#FFB74D"), 12f) { preview(streamUrl) })
        }
        body.addView(row("ملاحظة: بث UDP/RTP الخام ما ينفعش يتأكد بطلب HTTP — محتاج مستقبل حزم فعلي، وده مش بيتم هنا."))
    }

    private fun runProtocols() {
        if (busy) return
        busy = true
        stopFlag = false
        findings.clear()
        streamUrl = ""
        render()
        Thread {
            try {
                val httpPorts = ports.filter { isHttp(it.first) }.map { it.first }.take(3)
                val hasRtsp = ports.any { it.first == 554 || it.first == 8554 }

                // أ) تعريف الجهاز
                status("🔎 تعريف الجهاز…")
                for (port in httpPorts) {
                    for (path in NetScan.ID_PATHS.take(7)) {
                        if (stopFlag) return@Thread
                        val o = NetScan.http(chosen, port, path)
                        if (o.status in 200..299 && o.body.isNotBlank() && o.kind != "TS") {
                            ident = "$path → ${o.status} • ${o.kind} • ${o.body.take(70)}"
                            add("✅ تعريف: http://$chosen:$port$ident")
                            break
                        }
                        pause(150)
                    }
                    if (ident.isNotEmpty()) break
                }
                if (ident.isEmpty()) add("⚠ مفيش مسار تعريف رد بمحتوى معروف")

                // ب) البث عبر HTTP
                status("📺 فحص مسارات البث…")
                for (port in httpPorts) {
                    var found = false
                    for (path in NetScan.STREAM_PATHS) {
                        if (stopFlag) return@Thread
                        val o = NetScan.http(chosen, port, path)
                        if (o.kind == "TS" || o.kind == "HLS") {
                            add("✅ بث ${o.kind}: ${o.url} — ${o.ms}ms")
                            if (streamUrl.isEmpty()) streamUrl = o.url
                            found = true
                        } else if (o.status in 200..299 && o.kind == "HTML/XML") {
                            add("• صفحة ويب: ${o.url} (${o.status})")
                        }
                        pause(200)
                    }
                    if (found) break
                }
                if (streamUrl.isEmpty()) add("⚠ مفيش بث HTTP (TS/HLS) اتأكد على المنافذ المفتوحة")

                // ج) RTSP
                if (hasRtsp) {
                    status("🎥 فحص RTSP…")
                    for (p in ports.filter { it.first == 554 || it.first == 8554 }.map { it.first }) {
                        for (path in listOf("/", "/live", "/stream", "/av0", "/onvif1")) {
                            if (stopFlag) return@Thread
                            val r = NetScan.rtsp(chosen, p, path, if (path == "/") "OPTIONS" else "DESCRIBE")
                            add((if (r.contains("200")) "✅ " else "❌ ") + "RTSP $p$path — $r")
                            if (r.contains("200") && path != "/") break
                            pause(150)
                        }
                    }
                } else {
                    add("• مفيش منفذ RTSP مفتوح (554/8554)")
                }

                // د) RTMP
                if (ports.any { it.first == 1935 }) {
                    status("📡 فحص RTMP…")
                    val ok = NetScan.rtmp(chosen, 1935)
                    add(if (ok) "✅ RTMP شغال على 1935 (مصافحة سليمة)" else "❌ منفذ 1935 مفتوح لكن المصافحة فشلت")
                }

                // هـ) التحكم والأجهزة الذكية
                status("🎛 فحص التحكم…")
                for ((p, label) in ports) {
                    if (stopFlag) return@Thread
                    when (p) {
                        5555 -> {
                            val b = NetScan.banner(chosen, 5555)
                            add(if (b.startsWith("CNXN")) "✅ ADB مفتوح على 5555 — ممكن إرسال أزرار بعد الموافقة على الجهاز"
                            else "• منفذ 5555 مفتوح (بانر: ${b.take(20)})")
                        }
                        6466, 6467 -> add("✅ $label مفتوح — ريموت Android TV/Google TV (محتاج اقتران بكود)")
                        8009 -> add("✅ Cast على 8009 — Google TV/Chromecast (محتاج اقتران)")
                        7000, 7001 -> add("✅ $label مفتوح — AirPlay (محتاج اقتران)")
                        8060 -> add("✅ Roku على 8060 — أزرار HTTP بدون اقتران")
                        8001, 8002 -> add("✅ $label مفتوح — واجهة Samsung/Enigma2")
                        3000, 3001, 9197 -> add("✅ $label مفتوح — تحكم LG webOS (محتاج مفتاح اقتران)")
                        20000 -> add("✅ 20000 مفتوح — تحكم GX6605 (بروتوكول خاص)")
                        9890 -> add("✅ 9890 مفتوح — واجهة Sat2IP/Availink (ريموت HTTP + JSON)")
                    }
                }
                if (findings.none { it.contains("بث") || it.contains("RTSP") }) {
                    add("⚠ ما لقيناش بروتوكول بث معروف على الجهاز ده")
                }
            } catch (e: Exception) {
                add("❌ خطأ في الفحص: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                runOnUiThread {
                    busy = false
                    status("خلصنا البروتوكولات. التالي: طريقة الريموت.")
                    render()
                }
            }
        }.start()
    }

    private fun isHttp(p: Int) = p in listOf(80, 443, 3000, 5000, 5001, 8000, 8001, 8002, 8008, 8060, 8080, 8081, 8443, 8888, 9000, 9090, 9890, 32400, 49000, 12345)

    private fun add(line: String) {
        synchronized(findings) { findings.add(line) }
        report.append(line).append('\n')
        runOnUiThread { render() }
    }

    private fun pause(ms: Long) {
        try { Thread.sleep(ms) } catch (e: Exception) { }
    }

    // ───── ٥) الريموت ─────

    private fun renderRemote() {
        section("٥) طريقة الريموت والبث على الجهاز")
        if (family.isBlank()) {
            body.addView(row(if (busy) "بيحدد نوع الجهاز…" else "اضغط «فحص الريموت» تحت."))
            return
        }
        body.addView(row("النوع المتوقع: $family", Color.parseColor("#FFD54F"), 13f))
        body.addView(space())
        for (l in remoteLines()) {
            body.addView(row(l, Color.WHITE, 11.5f))
            body.addView(space())
        }
    }

    private fun detectRemote() {
        if (busy) return
        busy = true
        Thread {
            family = detectFamily()
            runOnUiThread { busy = false; status("حدّدنا نوع الجهاز: $family"); render() }
        }.start()
    }

    private fun detectFamily(): String {
        val p = ports.map { it.first }
        return when {
            p.contains(9890) || ident.contains("availink", true) -> "Availink / Sat2IP (مثل رسيفرك)"
            ident.contains("enigma", true) || ident.contains("dreambox", true) -> "Enigma2"
            p.contains(20000) -> "GX6605 أو معالج مشابه"
            p.contains(6466) || p.contains(6467) || p.contains(8009) -> "Android TV / Google TV"
            p.contains(5555) -> "أندرويد (ADB مفتوح)"
            p.contains(8001) || p.contains(8002) -> "Samsung Tizen أو Enigma2"
            p.contains(3000) || p.contains(3001) || p.contains(9197) -> "LG webOS"
            p.contains(8060) -> "Roku"
            p.contains(7000) || p.contains(7001) -> "Apple TV / AirPlay"
            else -> "غير معروف"
        }
    }

    private fun remoteLines(): List<String> {
        val p = ports.map { it.first }
        val out = ArrayList<String>()
        when {
            family.startsWith("Availink") -> {
                out.add("الريموت: HTTP — GET/POST /api/ir/<اسم الزر> (up, down, enter, channel_up…).")
                out.add("الدخول: POST /api/login بحقلي UserName وPassword، وبعدها كوكي جلسة.")
                out.add("القنوات: GET /json/channel/listrange، والحالية: /json/channel/current.")
                out.add("التطبيق بيعمل ده بالفعل على الرسيفرات دي.")
            }
            family == "Enigma2" -> {
                out.add("الريموت: HTTP — /web/remotecontrol?command=<رقم>، والقنوات من /web/servicelist.")
                out.add("محتاج تفعيل الويب في الرسيفر (بورت 80 أو 8001) ويوزر/باسورد.")
                out.add("الترميز على السيرفر ممكن يمنع الأوامر — محتاج تجربة.")
            }
            family.startsWith("GX6605") -> {
                out.add("التحكم على بورت 20000 ببروتوكول خاص (TCP) مش HTTP.")
                out.add("محتاج تسجيل جلسة من ريموت الجهاز نفسه لمعرفة صيغة الأوامر.")
                out.add("التطبيق بيكتشف المنفذ بس، ومش بيبعت أوامر من غير الصيغة.")
            }
            family.startsWith("Android TV") || family.startsWith("Google") -> {
                out.add("الريموت بيحتاج اقتران: منفذ 6466/6467 (Android TV Remote Service) مع كود بيظهر على الشاشة.")
                out.add("Cast على 8009 بيحتاج اقتران من التطبيق الرسمي.")
                out.add("التطبيق بيكتشف الخدمات دي، ومش بيقدر يبعت أمر من غير الاقتران.")
            }
            family.startsWith("أندرويد") -> {
                out.add("ADB مفتوح على 5555: ممكن إرسال أزرار بـ adb shell input keyevent بعد الموافقة على بصمة الجهاز.")
                out.add("كمان ممكن سحب/دفع ملفات — بس ده محتاج إذن الجهاز.")
            }
            family.startsWith("Samsung") -> {
                out.add("تحكم Samsung على 8001/8002 بيحتاج اقتران وتأكيد على الشاشة.")
            }
            family.startsWith("LG") -> {
                out.add("تحكم webOS على 3000/3001 بيحتاج مفتاح اقتران.")
            }
            family == "Roku" -> {
                out.add("Roku على 8060: أزرار HTTP مباشرة مثل /keypress/Home بدون اقتران.")
            }
            family.startsWith("Apple") -> {
                out.add("AirPlay على 7000 بيحتاج اقتران (كود).")
            }
            else -> {
                out.add("ما لقيناش واجهة تحكم معروفة على المنافذ المفتوحة.")
                out.add("الطريق الأقرب: تسجيل جلسة الشبكة من ريموت الجهاز أثناء الضغط على زر، ونشوف البروتوكول.")
            }
        }
        out.add("البث: " + if (streamUrl.isNotBlank()) streamUrl else "ما اتأكدش بث على المسارات المعروفة")
        if (p.contains(9890)) out.add("لو الجهاز رسيفر Availink: البث عادةً http://IP:9891/live/<رقم> أو /live على نفس بورت الواجهة.")
        return out
    }

    // ───── ٦) الخلاصة ─────

    private fun renderSummary() {
        section("٦) الخلاصة")
        body.addView(row("الجهاز: $chosen\nالنوع: ${family.ifBlank { "غير معروف" }}\nالمنافذ: ${ports.joinToString(", ") { it.first.toString() }}", Color.WHITE, 12f))
        body.addView(space())
        body.addView(row("البروتوكولات: ${findings.size} نتيجة (شوف مرحلة ٤)", Color.WHITE, 12f))
        body.addView(space())
        if (streamUrl.isNotBlank()) {
            body.addView(row("▶ تشغيل البث المكتشف", Color.parseColor("#FFB74D"), 13f) { preview(streamUrl) })
            body.addView(space())
        }
        body.addView(row("📋 نسخ التقرير", Color.parseColor("#4FC3F7"), 13f) { copyReport() })
        body.addView(space())
        body.addView(row("💾 استخدم الجهاز ده كرسيفر في التطبيق", Color.parseColor("#A5D6A7"), 13f) { useAsDevice() })
        body.addView(space())
        body.addView(row("ما نفعش نتأكد منه هنا: بث UDP/RTP الخام، والريموت اللي محتاج اقتران بكود أو بصمة (Android TV/Google TV، Samsung، LG، AirPlay)."))
    }

    private fun preview(url: String) {
        try {
            startActivity(
                android.content.Intent(this, PreviewActivity::class.java)
                    .putExtra("url", url)
                    .putExtra("label", url)
            )
        } catch (e: Exception) {
            toast("تعذّر فتح المعاينة")
        }
    }

    private fun copyReport() {
        val sb = StringBuilder()
        sb.append("— تقرير مسح الشبكة —\n")
        sb.append("الجهاز: ").append(chosen).append('\n')
        sb.append("النوع: ").append(family.ifBlank { "غير معروف" }).append('\n')
        sb.append("المنافذ: ").append(ports.joinToString(", ") { "${it.first} (${it.second})" }).append('\n')
        sb.append("البروتوكولات:\n")
        for (f in findings) sb.append("  ").append(f).append('\n')
        sb.append("البث: ").append(if (streamUrl.isBlank()) "غير مؤكد" else streamUrl).append('\n')
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("scan", sb.toString()))
        toast("تم نسخ التقرير")
    }

    private fun useAsDevice() {
        if (chosen.isBlank()) return
        store.host = chosen
        val web = ports.firstOrNull { isHttp(it.first) }?.first
        if (web != null) store.webPort = web
        val stream = ports.firstOrNull { it.first == 9891 }?.first
            ?: ports.firstOrNull { it.first == 554 }?.first
            ?: web
        if (stream != null) store.streamPort = stream
        ReceiverApi.reset()
        toast("اتحفظ: ${store.host} • واجهة ${store.webPort} • بث ${store.streamPort}")
        status("اتحفظ كجهاز. لو محتاج بروفايل معيّن، افتح الإعدادات → بروفايلات الرسيفر.")
    }

    private fun status(t: String) {
        runOnUiThread { statusText.text = t }
    }
}
