package com.mas.iptvmas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

/** تبويب «الرسيفر»: بحث، جلب القنوات، عرضها، تصدير m3u، وتعديل الآيبي. */
class ReceiverPage(
    private val act: AppCompatActivity,
    private val prefs: Prefs,
    private val onPlay: (List<Channel>, Int, String) -> Unit
) : ScrollView(act) {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var box: LinearLayout
    private lateinit var ipField: EditText
    private lateinit var webField: EditText
    private lateinit var streamField: EditText
    private lateinit var userField: EditText
    private lateinit var passField: EditText
    private lateinit var statusTv: TextView
    private lateinit var summaryCard: LinearLayout
    private lateinit var summaryTv: TextView
    private lateinit var showListBtn: TextView
    private lateinit var exportBtn: TextView
    private lateinit var editBtn: TextView
    private lateinit var exportsBox: LinearLayout

    private var tvList: List<RxChannel> = emptyList()
    private var radioList: List<RxChannel> = emptyList()
    private var satNames: Map<Int, String> = emptyMap()
    private var built: List<Channel> = emptyList()
    private var rxHost = ""
    private var rxWebPort = 9890
    private var rxStreamPort = 9891
    private var busy = false
    private var lastLog = ""
    private var pendingText = ""

    private val saveAs = act.registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null && pendingText.isNotEmpty()) {
            try {
                act.contentResolver.openOutputStream(uri)?.use { it.write(pendingText.toByteArray(Charsets.UTF_8)) }
                toast("تم الحفظ")
            } catch (e: Exception) {
                toast("تعذّر الحفظ")
            }
        }
        pendingText = ""
    }

    private val pickToEdit = act.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val t = try {
                act.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
            } catch (e: Exception) {
                null
            }
            if (t.isNullOrBlank()) toast("تعذّر قراءة الملف") else askHostFor(t, "ملف من الجهاز")
        }
    }

    init {
        setBackgroundColor(Ui.BG)
        box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 24))
        }
        addView(box, LayoutParams(MATCH, WRAP))

        // ── الاتصال بالرسيفر ──
        val card = Ui.card(act)
        card.addView(Ui.tv(act, "📡  الرسيفر", 16f, Ui.TEXT, true))
        card.addView(
            Ui.tv(act, "بندوّر على الرسيفر، بنجيب قنواته ومحطاته، وبنصدّرها ملف m3u.", 11f, Ui.DIM)
                .apply { setPadding(0, Ui.dp(act, 6), 0, Ui.dp(act, 6)) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        ipField = Ui.field(act, "192.168.1.110", prefs.receiverHost).apply { inputType = InputType.TYPE_CLASS_TEXT }
        card.addView(Ui.label(act, "آيبي الرسيفر"), LinearLayout.LayoutParams(MATCH, WRAP))
        card.addView(ipField, LinearLayout.LayoutParams(MATCH, WRAP))

        val ports = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        webField = Ui.field(act, "9890", prefs.receiverWebPort.toString(), true)
        streamField = Ui.field(act, "9891", prefs.receiverStreamPort.toString(), true)
        val webCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        webCol.addView(Ui.label(act, "بورت الصفحة"), LinearLayout.LayoutParams(MATCH, WRAP))
        webCol.addView(webField, LinearLayout.LayoutParams(MATCH, WRAP))
        val strCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        strCol.addView(Ui.label(act, "بورت البث"), LinearLayout.LayoutParams(MATCH, WRAP))
        strCol.addView(streamField, LinearLayout.LayoutParams(MATCH, WRAP))
        ports.addView(webCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        ports.addView(strCol, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 8) })
        card.addView(ports, LinearLayout.LayoutParams(MATCH, WRAP))

        val creds = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        userField = Ui.field(act, "root", prefs.receiverUser)
        passField = Ui.field(act, "root", prefs.receiverPass)
        userField.layoutDirection = View.LAYOUT_DIRECTION_LTR
        passField.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val uCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        uCol.addView(Ui.label(act, "يوزر الرسيفر"), LinearLayout.LayoutParams(MATCH, WRAP))
        uCol.addView(userField, LinearLayout.LayoutParams(MATCH, WRAP))
        val pCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        pCol.addView(Ui.label(act, "الباسورد"), LinearLayout.LayoutParams(MATCH, WRAP))
        pCol.addView(passField, LinearLayout.LayoutParams(MATCH, WRAP))
        creds.addView(uCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        creds.addView(pCol, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 8) })
        card.addView(creds, LinearLayout.LayoutParams(MATCH, WRAP))

        val buttons = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scanBtn = Ui.button(act, "🔍  بحث")
        scanBtn.setOnClickListener { scan() }
        val fetchBtn = Ui.button(act, "⤓  جلب القنوات", true)
        fetchBtn.setOnClickListener { fetch() }
        buttons.addView(scanBtn, LinearLayout.LayoutParams(0, WRAP, 1f))
        buttons.addView(fetchBtn, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 8) })
        card.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })

        statusTv = Ui.tv(act, "الصفحة على 9890 والبث على 9891 في الغالب.", 11f, Ui.DIM).apply {
            setPadding(0, Ui.dp(act, 8), 0, 0)
        }
        statusTv.setOnClickListener { if (lastLog.isNotBlank()) showLog() }
        card.addView(statusTv, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))

        // ── النتيجة ──
        summaryCard = Ui.card(act).apply { visibility = View.GONE }
        summaryCard.addView(Ui.tv(act, "نتيجة الجلب", 13f, Ui.ACCENT2, true))
        summaryTv = Ui.tv(act, "", 12f, Ui.TEXT).apply { setPadding(0, Ui.dp(act, 6), 0, 0) }
        summaryCard.addView(summaryTv, LinearLayout.LayoutParams(MATCH, WRAP))
        showListBtn = Ui.button(act, "👁  عرض القنوات وروابطها")
        showListBtn.setOnClickListener { showChannelList() }
        summaryCard.addView(showListBtn, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })
        box.addView(summaryCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })

        // ── الملف ──
        val expCard = Ui.card(act)
        expCard.addView(Ui.tv(act, "الملف", 13f, Ui.ACCENT2, true))
        expCard.addView(
            Ui.tv(act, "مجموعات Sat¹TV و Sat¹Radio لكل قمر بالترتيب، وكل قناة باسمها ورقمها ورابط ip:port/live/<رقم> على بورت البث.", 11f, Ui.DIM)
                .apply { setPadding(0, Ui.dp(act, 4), 0, 0) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        val expRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        exportBtn = Ui.button(act, "⤒  تصدير M3U", true)
        exportBtn.setOnClickListener { exportNow() }
        editBtn = Ui.button(act, "✎  تعديل الآيبي")
        editBtn.setOnClickListener { editIpDialog() }
        expRow.addView(exportBtn, LinearLayout.LayoutParams(0, WRAP, 1f))
        expRow.addView(editBtn, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 8) })
        expCard.addView(expRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })
        box.addView(expCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })

        exportsBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        box.addView(exportsBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 6) })
        renderExports()
    }

    private fun ui(block: () -> Unit) {
        act.runOnUiThread(block)
    }

    private fun toast(t: String) {
        android.widget.Toast.makeText(act, t, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun scan() {
        val port = webField.text.toString().trim().toIntOrNull() ?: 9890
        statusTv.text = "بندوّر على الرسيفر في الشبكة…"
        Thread {
            val found = try {
                Scan.find(act, port) { ip -> ui { ipField.setText(ip) } }
            } catch (e: Exception) {
                null
            }
            ui {
                if (found == null) statusTv.text = "مفيش رسيفر رد على البورت " + port + " — جرّب تكتب الآيبي بإيدك."
                else {
                    ipField.setText(found)
                    statusTv.text = "لقينا الرسيفر على " + found + ":" + port + " — دوس «جلب القنوات»."
                }
            }
        }.start()
    }

    private fun fetch() {
        val host = ipField.text.toString().trim()
        if (host.isBlank()) {
            toast("اكتب آيبي الرسيفر أو دوس «بحث»")
            return
        }
        if (busy) return
        busy = true
        val web = webField.text.toString().trim().toIntOrNull() ?: 9890
        val stream = streamField.text.toString().trim().toIntOrNull() ?: 9891
        val user = userField.text.toString().trim().ifBlank { "root" }
        val pass = passField.text.toString()
        prefs.receiverHost = host
        prefs.receiverWebPort = web
        prefs.receiverStreamPort = stream
        prefs.receiverUser = user
        prefs.receiverPass = pass
        statusTv.text = "بنكلّم الرسيفر…"
        Thread {
            val rx = ReceiverClient(host, web, user, pass, act)
            val log = StringBuilder()
            var err = ""
            try {
                val wp = rx.findWebPort(listOf(web, 9890, 9891, 80))
                rx.webPort = wp
                ui { statusTv.text = "بورت الصفحة " + wp + " — بنجيب قنوات التلفزيون…" }
                if (!rx.probe()) {
                    err = "الرسيفر مش بيرد على " + host + ":" + wp
                } else {
                    val orig = rx.currentService()
                    if (orig == 2) rx.switchType(1)
                    val tvRes = rx.fetchList({ n -> ui { statusTv.text = "تلفزيون: " + n + " قناة…" } }, log)
                    ui { statusTv.text = "بنحوّل الرسيفر لوضع الراديو…" }
                    var radioRes: Pair<List<RxChannel>, Map<Int, String>> = emptyList<RxChannel>() to emptyMap()
                    if (rx.switchType(2)) {
                        radioRes = rx.fetchList({ n -> ui { statusTv.text = "راديو: " + n + " محطة…" } }, log)
                    }
                    rx.switchType(orig)
                    ui { statusTv.text = "بندوّر على بورت البث…" }
                    val sp = rx.findStreamPort(listOf(stream, wp, 9890, 9891, 80))
                    val names = HashMap<Int, String>()
                    names.putAll(tvRes.second)
                    names.putAll(radioRes.second)
                    val tvl = tvRes.first
                    val rdl = radioRes.first
                    val list = ChannelFile.build(tvl, rdl, names, host, sp)
                    ui {
                        busy = false
                        tvList = tvl
                        radioList = rdl
                        satNames = names
                        rxHost = host
                        rxWebPort = wp
                        rxStreamPort = sp
                        built = list
                        webField.setText(wp.toString())
                        streamField.setText(sp.toString())
                        lastLog = log.toString()
                        renderSummary()
                        if (list.isEmpty()) showLog()
                    }
                    return@Thread
                }
            } catch (e: Exception) {
                err = e.javaClass.simpleName + ": " + (e.message ?: "")
            }
            ui {
                busy = false
                lastLog = log.toString() + err
                statusTv.text = if (err.isNotBlank()) err else "مفيش قنوات اتقرأت"
                showLog()
            }
        }.start()
    }

    private fun renderSummary() {
        summaryCard.visibility = View.VISIBLE
        val order = ChannelFile.satOrder(tvList, radioList, satNames)
        val sb = StringBuilder()
        sb.append("تلفزيون: ").append(tvList.size).append(" قناة\n")
        sb.append("راديو: ").append(radioList.size).append(" محطة\n")
        sb.append("أقمار: ").append(order.size).append('\n')
        for (i in order.indices) sb.append("   Sat").append(M3u.sup(i + 1)).append(" = ").append(order[i]).append('\n')
        sb.append("\nالروابط على ").append(rxHost).append(':').append(rxStreamPort).append("/live/<رقم>")
        summaryTv.text = sb.toString()
        statusTv.text = "تم — " + built.size + " قناة جاهزة للتصدير"
        showListBtn.text = "👁  عرض " + built.size + " قناة وروابطها"
        showListBtn.visibility = if (built.isEmpty()) View.GONE else View.VISIBLE
        exportBtn.isEnabled = built.isNotEmpty()
    }

    private fun showLog() {
        val text = if (lastLog.isBlank()) "مفيش تفاصيل." else lastLog
        val tv = Ui.tv(act, text, 10f, Ui.DIM).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(act).apply {
            setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 4))
            addView(tv)
        }
        AlertDialog.Builder(act)
            .setTitle("تشخيص الرسيفر")
            .setView(scroll)
            .setPositiveButton("نسخ") { _, _ ->
                val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("diag", text))
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showChannelList() {
        if (built.isEmpty()) {
            toast("اجلب القنوات الأول")
            return
        }
        val all = built
        var favOnly = false
        val rv = RecyclerView(act)
        rv.layoutManager = LinearLayoutManager(act)
        val ad = ChannelAdapter(
            act,
            { pos -> onPlay((rv.adapter as ChannelAdapter).items, pos, "قنوات الرسيفر") },
            { pos ->
                val a = rv.adapter as ChannelAdapter
                val items = a.items
                val c = items.getOrNull(pos)
                if (c != null) {
                    val key = c.key("receiver")
                    val acts = ArrayList<String>()
                    acts.add("▶  تشغيل")
                    acts.add("🔗  نسخ الرابط")
                    if (prefs.pin.isNotBlank() && !prefs.lockAll) acts.add(if (prefs.isLocked(key)) "🔓  فتح القناة" else "🔒  قفل القناة")
                    AlertDialog.Builder(act).setTitle(c.name).setItems(acts.toTypedArray()) { _, which ->
                        when (which) {
                            0 -> onPlay(items, pos, "قنوات الرسيفر")
                            1 -> {
                                val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("url", c.url))
                            }
                            else -> {
                                prefs.toggleLock(key)
                                a.notifyItemChanged(pos)
                            }
                        }
                    }.setNegativeButton("إغلاق", null).show()
                }
            },
            { c -> prefs.isFav(c.key("receiver")) },
            { pos ->
                val a = rv.adapter as ChannelAdapter
                val c = a.items.getOrNull(pos)
                if (c != null) {
                    prefs.toggleFav(c.key("receiver"))
                    a.notifyItemChanged(pos)
                }
            },
            { c -> prefs.isLocked(c.key("receiver")) }
        )
        rv.adapter = ad
        ad.items = all

        val wrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(act, 8), Ui.dp(act, 8), Ui.dp(act, 8), Ui.dp(act, 8))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val filterBtn = Ui.button(act, "★ المفضلة")
        filterBtn.setOnClickListener {
            favOnly = !favOnly
            ad.items = if (favOnly) all.filter { prefs.isFav(it.key("receiver")) } else all
            filterBtn.text = if (favOnly) "★ المفضلة فقط" else "★ المفضلة"
        }
        wrap.addView(filterBtn, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = Ui.dp(act, 6) })
        wrap.addView(rv, LinearLayout.LayoutParams(MATCH, Ui.dp(act, 400)))
        AlertDialog.Builder(act)
            .setTitle("قنوات الرسيفر — " + all.size)
            .setView(wrap)
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun exportNow() {
        if (built.isEmpty()) {
            toast("اجلب قنوات الرسيفر الأول")
            return
        }
        val text = ChannelFile.text(tvList, radioList, satNames, rxHost, rxStreamPort)
        val name = "IPTVmas_" + rxHost.replace('.', '-') + "_" + built.size + ".m3u"
        val f = File(prefs.exportsDir(), name)
        try {
            f.writeText(text)
        } catch (e: Exception) {
            toast("تعذّر حفظ الملف: " + (e.message ?: ""))
            return
        }
        prefs.addExport(Export(name, f.absolutePath, rxHost, rxStreamPort, built.size, System.currentTimeMillis()))
        renderExports()
        showExport(f, text, built.size)
    }

    private fun showExport(f: File, text: String, count: Int) {
        val preview = text.lineSequence().take(26).joinToString("\n")
        val tv = Ui.tv(act, preview, 10f, Ui.DIM).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(act).apply {
            setPadding(Ui.dp(act, 16), Ui.dp(act, 10), Ui.dp(act, 16), Ui.dp(act, 4))
            addView(tv)
        }
        AlertDialog.Builder(act)
            .setTitle("الملف جاهز — " + count + " قناة")
            .setView(scroll)
            .setPositiveButton("مشاركة") { _, _ -> share(f) }
            .setNeutralButton("حفظ باسم…") { _, _ ->
                pendingText = text
                try {
                    saveAs.launch(f.name)
                } catch (e: Exception) {
                    toast("تعذّر فتح مستعرض الملفات")
                }
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun share(f: File) {
        try {
            val uri = FileProvider.getUriForFile(act, act.packageName + ".files", f)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "audio/x-mpegurl"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, f.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            act.startActivity(Intent.createChooser(i, "مشاركة ملف القنوات"))
        } catch (e: Exception) {
            toast("تعذّرت المشاركة")
        }
    }

    private fun renderExports() {
        exportsBox.removeAllViews()
        val list = prefs.exports
        if (list.isEmpty()) return
        exportsBox.addView(
            Ui.tv(act, "ملفات مصدّرة", 13f, Ui.ACCENT2, true).apply { setPadding(0, Ui.dp(act, 10), 0, Ui.dp(act, 4)) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        for (e in list) {
            val card = Ui.card(act)
            card.addView(Ui.tv(act, e.name, 13f, Ui.TEXT, true))
            val date = java.text.SimpleDateFormat("d MMM yyyy · HH:mm", java.util.Locale.US).format(java.util.Date(e.at))
            card.addView(
                Ui.tv(act, e.count.toString() + " قناة  ·  " + e.host + ":" + e.port + "  ·  " + date, 11f, Ui.DIM)
                    .apply { setPadding(0, Ui.dp(act, 4), 0, 0) },
                LinearLayout.LayoutParams(MATCH, WRAP)
            )
            val actions = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val sh = Ui.button(act, "مشاركة")
            sh.setOnClickListener { share(File(e.path)) }
            val ed = Ui.button(act, "تعديل الآيبي")
            ed.setOnClickListener { editIpFor(e) }
            val rm = Ui.button(act, "حذف")
            rm.setOnClickListener {
                prefs.removeExport(e.path)
                renderExports()
            }
            actions.addView(sh, LinearLayout.LayoutParams(0, WRAP, 1f))
            actions.addView(ed, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 6) })
            actions.addView(rm, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 6) })
            card.addView(actions, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 8) })
            exportsBox.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 8) })
        }
    }

    private fun editIpDialog() {
        val names = ArrayList<String>()
        val actions = ArrayList<Int>()
        if (built.isNotEmpty()) {
            names.add("📡  قائمة الرسيفر الحالية (" + built.size + " قناة)")
            actions.add(0)
        }
        val exps = prefs.exports
        for (e in exps) {
            names.add("📄  " + e.name)
            actions.add(1)
        }
        names.add("📂  ملف m3u من الجهاز")
        actions.add(2)
        AlertDialog.Builder(act)
            .setTitle("تعديل الآيبي في أنهي ملف؟")
            .setItems(names.toTypedArray()) { _, which ->
                when (actions[which]) {
                    0 -> askHostFor(buildCurrentText(), "قائمة الرسيفر")
                    1 -> editIpFor(exps[which - (if (built.isNotEmpty()) 1 else 0)])
                    else -> try {
                        pickToEdit.launch(arrayOf("*/*"))
                    } catch (e: Exception) {
                        toast("تعذّر فتح مستعرض الملفات")
                    }
                }
            }
            .show()
    }

    private fun buildCurrentText(): String = ChannelFile.text(tvList, radioList, satNames, rxHost, rxStreamPort)

    private fun editIpFor(e: Export) {
        val text = try {
            File(e.path).readText()
        } catch (x: Exception) {
            toast("تعذّر قراءة الملف")
            return
        }
        askHostFor(text, e.name, e.host, e.port)
    }

    private fun askHostFor(text: String, label: String, oldHost: String = "", oldPort: Int = 0) {
        val host = Ui.field(act, "الآيبي الجديد", oldHost)
        val port = Ui.field(act, "البورت", if (oldPort > 0) oldPort.toString() else rxStreamPort.toString(), true)
        host.layoutDirection = View.LAYOUT_DIRECTION_LTR
        port.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(act, 18), Ui.dp(act, 10), Ui.dp(act, 18), Ui.dp(act, 6))
        }
        col.addView(Ui.label(act, "الآيبي"), LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(host, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(Ui.label(act, "البورت"), LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(port, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(
            Ui.tv(act, "هيتبدّل الآيبي في كل روابط الملف، ويتحفظ ملف جديد.", 11f, Ui.DIM)
                .apply { setPadding(0, Ui.dp(act, 10), 0, 0) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        AlertDialog.Builder(act)
            .setTitle("تعديل الآيبي — " + label)
            .setView(col)
            .setPositiveButton("تعديل وتصدير") { _, _ ->
                val h = host.text.toString().trim()
                val p = port.text.toString().trim().toIntOrNull() ?: 9891
                if (h.isEmpty()) {
                    toast("اكتب الآيبي")
                    return@setPositiveButton
                }
                val newText = M3u.rewriteHost(text, h, p)
                val count = newText.lineSequence().count { it.trim().startsWith("http", true) }
                val name = "IPTVmas_" + h.replace('.', '-') + "_" + count + ".m3u"
                val f = File(prefs.exportsDir(), name)
                try {
                    f.writeText(newText)
                } catch (x: Exception) {
                    toast("تعذّر الحفظ")
                    return@setPositiveButton
                }
                prefs.addExport(Export(name, f.absolutePath, h, p, count, System.currentTimeMillis()))
                renderExports()
                showExport(f, newText, count)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }
}
