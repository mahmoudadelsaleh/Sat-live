package com.mas.satlive

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * مسح الشبكة على مراحل، بكل مرحلة واقفة لوحدها:
 * ١) فحص الأجهزة → يقف ويختار IP.
 * ٢) فحص المنافذ → يقف ويختار منفذ.
 * ٣) البروتوكولات (تلقائي أو يدوي) → يشوف المسارات والإرسال والاستجابة ويقف.
 * ٤) الريموت → يقف.
 * ٥) الخلاصة بلغة واضحة + مشاركة التقرير لأي تطبيق ذكاء اصطناعي.
 */
class ScanActivity : AppCompatActivity() {

    private val store by lazy { Store(this) }

    private lateinit var body: LinearLayout
    private lateinit var stepsBar: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var manualField: EditText
    private lateinit var btnMain: TextView
    private lateinit var btnBack: TextView

    private val hosts = LinkedHashMap<String, FoundDevice>()
    private var chosen = ""
    private val ports = ArrayList<Pair<Int, String>>()
    private var selectedPort = -1
    private val findings = ArrayList<String>()
    private var streamUrl = ""
    private var ident = ""
    private var family = ""
    private var step = 0
    private var busy = false
    @Volatile private var stopFlag = false
    private var protoDone = false
    private var satipOk = false
    private var satipHint = false

    private val stepNames = arrayOf("الأجهزة", "المنافذ", "البروتوكولات", "الريموت", "الخلاصة")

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
            setPadding(dp(12), dp(10), dp(12), dp(4))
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

        // المسار اليدوي ثابت فوق: IP أو IP:port
        val manualCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), dp(4))
        }
        manualCard.addView(TextView(this).apply {
            text = "✏️ عنوان يدوي: اكتب IP أو IP:port (مثال 192.168.1.88:9890)"
            setTextColor(Color.parseColor("#90CAF9"))
            textSize = 11f
        })
        val manualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
        }
        manualField = EditText(this).apply {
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

        stepsBar = LinearLayout(this).apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        root.addView(stepsBar)

        statusText = TextView(this).apply {
            text = "ابدأ بفحص الأجهزة، أو اكتب عنوان يدوي فوق."
            setTextColor(Color.parseColor("#FFCC80"))
            textSize = 11.5f
            setPadding(dp(12), 0, dp(12), dp(4))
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
            setPadding(dp(8), dp(4), dp(8), dp(10))
        }
        btnBack = button("↩ السابق", "#78909C") { if (step > 0) { step--; render() } }
        btnMain = button("▶ ابدأ", "#66BB6A") { mainAction() }
        bar.addView(btnBack, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        bar.addView(btnMain, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.7f).apply { setMargins(dp(3), 0, dp(3), 0) })
        root.addView(bar)

        setContentView(root)
        render()
    }

    override fun onDestroy() {
        stopFlag = true
        super.onDestroy()
    }

    // ───── عناصر الواجهة ─────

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
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A1A2E"))
                cornerRadius = dp(10).toFloat()
            }
            if (click != null) setOnClickListener { if (!busy) click() else toast("فيه فحص شغّال، استنى") }
        }

    private fun nextRow(text: String, onClick: () -> Unit) {
        body.addView(space())
        body.addView(row(text, Color.parseColor("#0F0E2A"), 13f, onClick).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#A5D6A7"))
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(10), dp(12), dp(10), dp(12))
            gravity = Gravity.CENTER
        })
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

    private fun space() = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(6)) }

    private fun status(t: String) {
        runOnUiThread { statusText.text = t }
    }

    // ───── العرض حسب المرحلة ─────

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
            0 -> "🔎 فحص الأجهزة (IP)"
            1 -> if (chosen.isBlank()) "اختار IP الأول" else "🔌 فحص منافذ $chosen"
            2 -> if (selectedPort <= 0) "اختار منفذ الأول" else "🤖 فحص تلقائي على $selectedPort"
            3 -> "📡 فحص الريموت"
            else -> "تم"
        }
        btnBack.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        when (step) {
            0 -> renderHosts()
            1 -> renderPorts()
            2 -> renderProtocols()
            3 -> renderRemote()
            else -> renderSummary()
        }
    }

    private fun mainAction() {
        when (step) {
            0 -> discover()
            1 -> if (chosen.isBlank()) toast("اختار IP من القائمة") else scanPortsNow()
            2 -> if (selectedPort <= 0) toast("اختار منفذ من القائمة") else runAuto()
            3 -> detectRemote()
            else -> finish()
        }
    }

    // ───── ١) الأجهزة ─────

    private fun renderHosts() {
        section("١) الأجهزة اللي على الشبكة (${hosts.size})")
        if (hosts.isEmpty()) {
            body.addView(row("لسه ما فيش أجهزة. اضغط «فحص الأجهزة» تحت، أو اكتب عنوان يدوي فوق.\nالفحص: SSDP + mDNS + فحص سريع للشبكة على منافذ الرسيفرات والشاشات."))
            return
        }
        for ((ip, d) in hosts) {
            val sel = ip == chosen
            val extra = buildString {
                if (d.name.isNotBlank()) append(d.name)
                if (d.hint.isNotBlank()) append(" • ").append(d.hint)
                append(" • ").append(d.via)
            }
            body.addView(row((if (sel) "✅ " else "📶 ") + "$ip\n$extra",
                if (sel) Color.parseColor("#A5D6A7") else Color.WHITE, 12f) { chooseHost(ip) })
            body.addView(space())
        }
        if (chosen.isNotBlank()) nextRow("التالي: اختار IP $chosen → فحص المنافذ") { step = 1; render() }
        else body.addView(row("اضغط على IP تختاره، وبعدها «التالي»."))
    }

    private fun discover() {
        if (busy) return
        busy = true
        stopFlag = false
        hosts.clear()
        chosen = ""
        render()
        status("🔎 بندوّر على أجهزة: SSDP و mDNS وبعدها فحص الشبكة…")
        Thread {
            try {
                NetDiscover.search(this, { d ->
                    val cur = hosts[d.host]
                    if (cur == null || (cur.port == 0 && d.port != 0)) hosts[d.host] = d
                    runOnUiThread { render() }
                }, {
                    runOnUiThread {
                        busy = false
                        status(if (hosts.isEmpty()) "ما لقيناش أجهزة. جرّب العنوان اليدوي فوق." else "الفحص وقف. اختار IP من ${hosts.size} جهاز.")
                        render()
                    }
                })
            } catch (e: Exception) {
                runOnUiThread { busy = false; status("خطأ في الفحص: ${e.message}"); render() }
            }
        }.start()
    }

    private fun chooseHost(ip: String) {
        chosen = ip
        ports.clear()
        selectedPort = -1
        findings.clear()
        streamUrl = ""
        ident = ""
        family = ""
        protoDone = false
        render()
    }

    /** عنوان يدوي: IP → مرحلة المنافذ، IP:port → على طول البروتوكولات على المنفذ ده. */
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
        protoDone = false
        if (port != null) {
            ports.add(port to (NetScan.PORTS.firstOrNull { it.first == port }?.second ?: "منفذ مخصص"))
            selectedPort = port
            step = 2
            render()
            status("اختارنا $ip:$port — اضغط «فحص تلقائي» أو اكتب مسار وافحصه يدوي.")
        } else {
            selectedPort = -1
            step = 1
            render()
            status("اختارنا $ip — اضغط «فحص منافذ $ip».")
        }
    }

    // ───── ٢) المنافذ ─────

    private fun renderPorts() {
        section("٢) منافذ $chosen (${ports.size})")
        if (chosen.isBlank()) {
            body.addView(row("اختار IP من المرحلة الأولى الأول."))
            return
        }
        if (ports.isEmpty()) {
            body.addView(row(if (busy) "بيفحص ${NetScan.PORTS.size} منفذ…" else "ما لقيناش منافذ مفتوحة. اضغط «فحص المنافذ» تحت، أو ارجع وغيّر الـIP."))
            return
        }
        for ((p, label) in ports) {
            val sel = p == selectedPort
            body.addView(row((if (sel) "✅ " else "• ") + "$p — $label",
                if (sel) Color.parseColor("#A5D6A7") else Color.WHITE, 12f) { selectedPort = p; render() })
            body.addView(space())
        }
        if (selectedPort > 0) nextRow("التالي: فحص البروتوكولات على المنفذ $selectedPort") { step = 2; render() }
        else body.addView(row("اضغط على المنفذ اللي عايز تفحصه، وبعدها «التالي»."))
    }

    private fun scanPortsNow() {
        if (busy) return
        busy = true
        stopFlag = false
        ports.clear()
        selectedPort = -1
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
                    status("الفحص وقف: ${ports.size} منفذ مفتوح. اختار منفذ.")
                    render()
                }
            })
        }.start()
    }

    // ───── ٣) البروتوكولات ─────

    private fun renderProtocols() {
        section("٣) البروتوكولات على $chosen:$selectedPort")
        if (selectedPort <= 0) {
            body.addView(row("ارجع للمنافذ واختار منفذ الأول."))
            return
        }
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeRow.addView(button("🤖 فحص تلقائي", "#66BB6A") { runAuto() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        modeRow.addView(button("✋ مسار يدوي", "#FFB74D") { runManual() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        body.addView(modeRow)
        body.addView(space())
        val pathRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pathField = EditText(this).apply {
            hint = "مسار يدوي مثل /live/1"
            setText("/live/1")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#78909C"))
            textSize = 12f
            setSingleLine()
            setBackgroundColor(Color.parseColor("#1A1A2E"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        pathRow.addView(pathField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(pathRow)
        body.addView(space())
        if (findings.isEmpty()) {
            body.addView(row(if (busy) "بيفحص…" else "اختار تلقائي (المسارات المعروفة) أو اكتب مسار وافحصه يدوي."))
        } else {
            for (f in findings) {
                val ok = f.startsWith("✅")
                body.addView(row(f, if (ok) Color.parseColor("#A5D6A7") else Color.parseColor("#B0BEC5"), 11.5f))
                body.addView(space())
            }
            if (streamUrl.isNotBlank()) {
                body.addView(row("▶ جرّب تشغيل: $streamUrl", Color.parseColor("#FFB74D"), 12f) { preview(streamUrl) })
            }
            if (protoDone) nextRow("التالي: فحص الريموت") { step = 3; render() }
        }
        body.addView(row("ملاحظة: بث UDP/RTP الخام ما ينفعش يتأكد بطلب HTTP — محتاج مستقبل حزم فعلي."))
    }

    private fun runAuto() {
        if (busy || selectedPort <= 0) return
        busy = true
        stopFlag = false
        findings.clear()
        streamUrl = ""
        protoDone = false
        render()
        Thread {
            try {
                val port = selectedPort
                if (port == 554 || port == 8554) {
                    for (path in listOf("/", "/live", "/stream", "/av0", "/onvif1")) {
                        if (stopFlag) return@Thread
                        val r = NetScan.rtsp(chosen, port, path, if (path == "/") "OPTIONS" else "DESCRIBE")
                        add((if (r.contains("200")) "✅ " else "❌ ") + "RTSP $path — $r")
                        pause(150)
                    }
                    // SAT>IP القياسي: RTSP بمعاملات الموالف، والبث RTP — مش HTTP-TS
                    status("🛰 فحص SAT>IP القياسي…")
                    val sp = NetScan.satipDescribe(chosen, port)
                    satipOk = sp.contains("200") && sp.contains("SDP")
                    add((if (satipOk) "✅ SAT>IP قياسي: " else "❌ مش SAT>IP قياسي: ") + sp)
                } else if (port == 1935) {
                    val ok = NetScan.rtmp(chosen, 1935)
                    add(if (ok) "✅ RTMP شغال (مصافحة سليمة)" else "❌ منفذ مفتوح لكن مصافحة RTMP فشلت")
                } else {
                    // تعريف + مسارات بث + إرسال واستجابة على نفس المنفذ
                    status("🔎 تعريف الجهاز…")
                    for (path in NetScan.ID_PATHS.take(8)) {
                        if (stopFlag) return@Thread
                        val o = NetScan.http(chosen, port, path)
                        if (o.status in 200..299 && o.body.isNotBlank() && o.kind != "TS") {
                            ident = "$path → ${o.status} • ${o.kind} • ${o.body.take(70)}"
                            add("✅ تعريف: $ident")
                            if (NetScan.looksLikeSatIp(o.body)) {
                                satipHint = true
                                add("🛰 وصف الجهاز فيه علامة SAT>IP (X_SATIPCAP) — يستاهل فحص منفذ 554")
                            }
                            break
                        }
                        pause(150)
                    }
                    if (ident.isEmpty()) add("⚠ مفيش مسار تعريف رد بمحتوى")
                    status("📺 فحص مسارات البث…")
                    for (path in NetScan.STREAM_PATHS) {
                        if (stopFlag) return@Thread
                        val o = NetScan.http(chosen, port, path)
                        when {
                            o.kind == "TS" || o.kind == "HLS" -> {
                                add("✅ بث ${o.kind}: ${o.url} — ${o.status} • ${o.ms}ms")
                                if (streamUrl.isEmpty()) streamUrl = o.url
                            }
                            o.status in 300..399 -> add("• تحويل: $path → ${o.status} ${o.location.take(40)}")
                            o.status in 200..299 && o.kind != "فاضي" -> add("• رد: $path → ${o.status} • ${o.kind}")
                        }
                        pause(180)
                    }
                    if (streamUrl.isEmpty()) add("⚠ مفيش بث (TS/HLS) اتأكد على المسارات المعروفة")
                    status("📨 إرسال واستجابة…")
                    val sendPath = if (streamUrl.isNotBlank()) streamUrl.substringAfter(":$port") else "/"
                    val g = NetScan.http(chosen, port, sendPath.ifBlank { "/" })
                    add("📨 استجابة GET $sendPath → ${g.status} • ${g.kind} • ${g.ms}ms")
                    val post = NetScan.httpPost(chosen, port, sendPath.ifBlank { "/" }, "probe=1")
                    add("📨 استجابة POST $sendPath → ${post.status} • ${post.kind} • ${post.ms}ms")
                }
            } catch (e: Exception) {
                add("❌ خطأ: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                runOnUiThread {
                    busy = false
                    protoDone = true
                    status("الفحص وقف. راجع النتائج، وبعدها «التالي: فحص الريموت».")
                    render()
                }
            }
        }.start()
    }

    private fun runManual() {
        if (busy || selectedPort <= 0) return
        val path = (pathField?.text?.toString() ?: "").trim().ifBlank { "/" }
        busy = true
        stopFlag = false
        findings.clear()
        protoDone = false
        render()
        Thread {
            try {
                val port = selectedPort
                if (port == 554 || port == 8554) {
                    val r = NetScan.rtsp(chosen, port, path, "DESCRIBE")
                    add((if (r.contains("200")) "✅ " else "❌ ") + "RTSP $path — $r")
                } else {
                    val g = NetScan.http(chosen, port, path)
                    add("GET $path → ${g.status} • ${g.kind} • ${g.ms}ms" + (if (g.body.isNotBlank()) " ⟵ ${g.body.take(90)}" else ""))
                    if (g.kind == "TS" || g.kind == "HLS") {
                        streamUrl = g.url
                        add("✅ ده بث ${g.kind}: ${g.url}")
                    }
                    val p = NetScan.httpPost(chosen, port, path, "probe=1")
                    add("POST $path → ${p.status} • ${p.kind} • ${p.ms}ms")
                }
            } catch (e: Exception) {
                add("❌ خطأ: ${e.message}")
            } finally {
                runOnUiThread {
                    busy = false
                    protoDone = true
                    status("خلصنا المسار اليدوي.")
                    render()
                }
            }
        }.start()
    }

    private var pathField: EditText? = null

    private fun add(line: String) {
        synchronized(findings) { findings.add(line) }
        runOnUiThread { render() }
    }

    private fun pause(ms: Long) {
        try { Thread.sleep(ms) } catch (e: Exception) { }
    }

    // ───── ٤) الريموت ─────

    private fun renderRemote() {
        section("٤) طريقة الريموت")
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
        nextRow("التالي: الخلاصة") { step = 4; render() }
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
            satipOk -> "SAT>IP قياسي (RTSP + RTP)"
            p.contains(9890) || ident.contains("availink", true) -> "Availink Sat2IP (HTTP-TS + واجهة JSON) — مش SAT>IP قياسي"
            ident.contains("enigma", true) || ident.contains("dreambox", true) -> "Enigma2"
            p.contains(20000) -> "GX6605 أو معالج مشابه"
            p.contains(6466) || p.contains(6467) || p.contains(8009) -> "Android TV / Google TV"
            p.contains(5555) -> "أندرويد (ADB مفتوح)"
            p.contains(8001) || p.contains(8002) -> "Samsung Tizen أو Enigma2"
            p.contains(3000) || p.contains(3001) || p.contains(9197) -> "LG webOS"
            p.contains(8060) -> "Roku"
            p.contains(7000) || p.contains(7001) -> "Apple TV / AirPlay"
            streamUrl.isNotBlank() -> "DVB→IPTV (بث HTTP-TS على مسار خاص بالجهاز)"
            else -> "غير معروف"
        }
    }

    private fun remoteLines(): List<String> {
        val p = ports.map { it.first }
        val out = ArrayList<String>()
        when {
            family.startsWith("SAT>IP") -> {
                out.add("SAT>IP القياسي: تحكم RTSP على 554 بمعاملات الموالف (src، freq، pol، msys، sr، pids)، والبث RTP/UDP.")
                out.add("الريموت مش جزء من المعيار — الأجهزة دي عادةً لسه عندها واجهة ويب أو تطبيق الشركة للتحكم.")
                out.add("التطبيق بيفحص ويثبت وجود SAT>IP، بس مش بيبني رابط بث منه (محتاج ضبط الموالف وRTP).")
            }
            family.startsWith("DVB→IPTV") -> {
                out.add("ده مش معيار: جهاز بيحوّل DVB لـIPTV بمسار HTTP-TS خاص بصانعه (زي /live أو /1.ts).")
                out.add("الرابط اللي اتأكد هو اللي فوق؛ أي قناة تانية غالبًا نفس المسار برقم مختلف.")
                out.add("الريموت بيفضل واجهة الشركة أو HTTP خاص — ما اتأكدش هنا.")
            }
            family.startsWith("Availink") -> {
                out.add("الريموت: HTTP — GET/POST /api/ir/<اسم الزر> (up, down, enter, channel_up…).")
                out.add("الدخول: POST /api/login بحقلي UserName وPassword ← كوكي جلسة.")
                out.add("القنوات: GET /json/channel/listrange، والحالية: /json/channel/current.")
                out.add("التطبيق بيعمل ده بالفعل على الرسيفرات دي.")
            }
            family == "Enigma2" -> {
                out.add("الريموت: HTTP — /web/remotecontrol?command=<رقم>، والقنوات من /web/servicelist.")
                out.add("محتاج تفعيل الويب في الرسيفر (80 أو 8001) ويوزر/باسورد.")
            }
            family.startsWith("GX6605") -> {
                out.add("التحكم على 20000 ببروتوكول TCP خاص، مش HTTP.")
                out.add("محتاج تسجيل جلسة من ريموت الجهاز لمعرفة صيغة الأوامر.")
            }
            family.startsWith("Android TV") || family.startsWith("Google") -> {
                out.add("الريموت محتاج اقتران: 6466/6467 (Android TV Remote) بكود بيظهر على الشاشة.")
                out.add("Cast على 8009 محتاج اقتران كذلك.")
                out.add("التطبيق بيكتشفهم بس، ومش بيبعت أمر من غير اقتران.")
            }
            family.startsWith("أندرويد") -> {
                out.add("ADB على 5555: ممكن إرسال أزرار بـ adb shell input keyevent بعد الموافقة على الجهاز.")
            }
            family.startsWith("Samsung") -> out.add("تحكم Samsung على 8001/8002 محتاج اقتران وتأكيد على الشاشة.")
            family.startsWith("LG") -> out.add("تحكم webOS على 3000/3001 محتاج مفتاح اقتران.")
            family == "Roku" -> out.add("Roku على 8060: أزرار HTTP مباشرة مثل /keypress/Home بدون اقتران.")
            family.startsWith("Apple") -> out.add("AirPlay على 7000 محتاج اقتران بكود.")
            else -> {
                out.add("ما لقيناش واجهة تحكم معروفة على المنافذ المفتوحة.")
                out.add("الطريق الأقرب: تسجيل جلسة الشبكة من ريموت الجهاز أثناء الضغط على زر.")
            }
        }
        out.add("البث: " + if (streamUrl.isNotBlank()) streamUrl else "ما اتأكدش بث على المسارات المعروفة")
        if (p.contains(9890)) out.add("على رسيفرات Availink: البث عادةً http://IP:9891/live/<رقم> أو /live على بورت الواجهة.")
        return out
    }

    // ───── ٥) الخلاصة ─────

    /** خلاصة بلغة واضحة: إيه اللي اتأكد بالظبط، وإيه اللي لسه مش معروف. */
    private fun plainSummary(): List<String> {
        val out = ArrayList<String>()
        out.add("الجهاز: " + chosen.ifBlank { "غير محدد" })
        out.add("بيرد على الشبكة: " + if (chosen.isNotBlank()) "أيوه" else "لسه ما اتأكدش")
        out.add("النوع المتوقع: " + family.ifBlank { "غير معروف" })
        out.add(
            "المنافذ المفتوحة: " + if (ports.isEmpty()) "ما لقيناش"
            else ports.joinToString("، ") { "${it.first} (${it.second})" }
        )
        out.add(
            "البث: " + if (streamUrl.isNotBlank()) "اتأكد على $streamUrl"
            else "ما اتأكدش بث على المسارات اللي جربناها"
        )
        out.add(
            "التحكم: " + when {
                family.startsWith("Availink") -> "HTTP /api/ir — التطبيق بيدعمه"
                family.startsWith("Roku") -> "HTTP على 8060 — بدون اقتران"
                family.startsWith("Enigma2") -> "HTTP /web/remotecontrol — محتاج تفعيل ويب"
                family.contains("Android TV") || family.startsWith("Google") -> "محتاج اقتران بكود — مش آلي"
                family.startsWith("Samsung") || family.startsWith("LG") || family.startsWith("Apple") -> "محتاج اقتران — مش آلي"
                family.startsWith("أندرويد") -> "ADB — محتاج موافقة على الجهاز"
                else -> "ما اتحددش"
            }
        )
        out.add(
            "تصنيف البروتوكول: " + when {
                satipOk -> "SAT>IP قياسي (RTSP + RTP) — اتأكد برد SDP على طلب SAT>IP"
                family.startsWith("Availink") -> "Availink Sat2IP — HTTP-TS + واجهة JSON، وده مش SAT>IP القياسي"
                streamUrl.isNotBlank() -> "DVB→IPTV — بث HTTP-TS على مسار خاص بالجهاز (مش SAT>IP)"
                else -> "ما اتحددش"
            }
        )
        out.add("لسه مش معروف: بث UDP/RTP الخام، وأي ريموت محتاج اقتران أو كود على الشاشة.")
        return out
    }

    private fun renderSummary() {
        section("٥) الخلاصة بلغة واضحة")
        for (l in plainSummary()) {
            body.addView(row(l, Color.WHITE, 12f))
            body.addView(space())
        }
        if (streamUrl.isNotBlank()) {
            body.addView(row("▶ تشغيل البث المكتشف", Color.parseColor("#FFB74D"), 13f) { preview(streamUrl) })
            body.addView(space())
        }
        body.addView(row("🤖 مشاركة التقرير مع تطبيق ذكاء اصطناعي", Color.parseColor("#A5D6A7"), 13f) { shareAi() })
        body.addView(space())
        body.addView(row("📋 نسخ التقرير كبرومبت جاهز", Color.parseColor("#4FC3F7"), 13f) { copyAi() })
        body.addView(space())
        body.addView(row("💾 استخدم الجهاز ده كرسيفر في التطبيق", Color.parseColor("#FFCC80"), 13f) { useAsDevice() })
    }

    /** برومبت جاهز للصق في أي تطبيق ذكاء اصطناعي. */
    private fun aiPrompt(): String = buildString {
        appendLine("أنت خبير شبكات ورسيفرات وأجهزة أندرويد تي في وشاشات ذكية.")
        appendLine("ده تقرير مسح جهاز على شبكة محلية من تطبيق SatLiveMas (ماسح شبكة على مراحل).")
        appendLine("حلّل النتيجة بالعربي وباختصار، وقول لي:")
        appendLine("١) نوع الجهاز على الأرجح وإيه اللي بيدل على كده.")
        appendLine("٢) طرق البث المتاحة، والرابط الأنسب لتشغيل القناة الحالية.")
        appendLine("٣) طريقة التحكم (الريموت): البروتوكول والخطوات، وهل محتاج اقتران أو باسورد.")
        appendLine("٤) أي مسار أو منفذ أو بروتوكول تاني يستحق التجربة، بالأوامر لو ممكن.")
        appendLine()
        appendLine("— بيانات المسح —")
        appendLine("الجهاز: $chosen")
        appendLine("النوع المتوقع: ${family.ifBlank { "غير معروف" }}")
        appendLine("المنافذ المفتوحة: " + ports.joinToString(", ") { "${it.first}=${it.second}" })
        appendLine("المنفذ اللي اتفحص: $selectedPort")
        appendLine("تعريف الجهاز: " + ident.ifBlank { "غير متاح" })
        appendLine("البث المكتشف: " + streamUrl.ifBlank { "لا شيء" })
        appendLine("نتائج البروتوكولات:")
        for (f in findings) appendLine("  - $f")
        appendLine("SAT>IP قياسي: " + if (satipOk) "اتأكد (رد SDP على طلب RTSP بمعاملات الموالف)" else "ما اتأكدش")
        appendLine("ملاحظة: SAT>IP القياسي = RTSP + RTP. DVB→IPTV = بث HTTP-TS على مسار خاص بالجهاز. Availink = HTTP-TS + واجهة JSON. التلاتة مختلفين.")
        appendLine("ملاحظة: بث UDP/RTP الخام مش ممكن التأكد منه بطلب HTTP.")
    }

    private fun shareAi() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "تقرير مسح شبكة — SatLiveMas")
            putExtra(Intent.EXTRA_TEXT, aiPrompt())
        }
        try {
            startActivity(Intent.createChooser(i, "شارك التقرير مع تطبيق ذكاء اصطناعي"))
        } catch (e: Exception) {
            toast("تعذّرت المشاركة — انسخ التقرير بدلًا منها")
        }
    }

    private fun copyAi() {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("scan", aiPrompt()))
        toast("تم نسخ البرومبت — الصقه في أي تطبيق ذكاء اصطناعي")
    }

    private fun preview(url: String) {
        try {
            startActivity(Intent(this, PreviewActivity::class.java).putExtra("url", url).putExtra("label", url))
        } catch (e: Exception) {
            toast("تعذّر فتح المعاينة")
        }
    }

    private fun useAsDevice() {
        if (chosen.isBlank()) return
        store.host = chosen
        val web = (if (selectedPort in listOf(80, 443, 8080, 8001, 9890)) selectedPort else -1)
            .takeIf { it > 0 }
            ?: ports.firstOrNull { it.first in listOf(80, 443, 8080, 8001, 9890) }?.first
        if (web != null) store.webPort = web
        val stream = ports.firstOrNull { it.first == 9891 }?.first ?: web
        if (stream != null) store.streamPort = stream
        ReceiverApi.reset()
        toast("اتحفظ: ${store.host} • واجهة ${store.webPort} • بث ${store.streamPort}")
        status("اتحفظ كجهاز. لو محتاج بروفايل معيّن: الإعدادات ← الرسيفر والبروفايلات.")
    }
}
