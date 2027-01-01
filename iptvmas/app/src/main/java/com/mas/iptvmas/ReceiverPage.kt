package com.mas.iptvmas

import android.content.Intent
import android.net.Uri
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
import java.io.File

/** تبويب «الرسيفر»: بحث، جلب القنوات والمحطات، تصدير m3u، وتعديل الآيبي. */
class ReceiverPage(private val act: AppCompatActivity, private val prefs: Prefs) : ScrollView(act) {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var box: LinearLayout
    private lateinit var ipField: EditText
    private lateinit var portField: EditText
    private lateinit var statusTv: TextView
    private lateinit var summaryCard: LinearLayout
    private lateinit var summaryTv: TextView
    private lateinit var exportsBox: LinearLayout

    private var tvList: List<RxChannel> = emptyList()
    private var radioList: List<RxChannel> = emptyList()
    private var satNames: Map<Int, String> = emptyMap()
    private var lastHost = ""
    private var lastPort = 9890
    private var busy = false
    private var pendingText = ""
    private var pendingName = "iptvmas.m3u"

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

        val card = Ui.card(act)
        card.addView(Ui.tv(act, "📡  الرسيفر", 16f, Ui.TEXT, true))
        card.addView(
            Ui.tv(act, "بندوّر على الرسيفر في الشبكة، بنجيب قنواته ومحطاته، وبنصدّرها ملف m3u فيه الأقمار والتلفزيون والراديو.", 11f, Ui.DIM)
                .apply { setPadding(0, Ui.dp(act, 6), 0, Ui.dp(act, 6)) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        ipField = Ui.field(act, "192.168.1.88", prefs.receiverHost).apply {
            inputType = InputType.TYPE_CLASS_TEXT
        }
        portField = Ui.field(act, "9890", prefs.receiverPort.toString(), true)
        row.addView(ipField, LinearLayout.LayoutParams(0, WRAP, 3f))
        row.addView(portField, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 8) })
        card.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 4) })

        val buttons = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scanBtn = Ui.button(act, "🔍  بحث في الشبكة")
        scanBtn.setOnClickListener { scan() }
        val fetchBtn = Ui.button(act, "⤓  جلب القنوات", true)
        fetchBtn.setOnClickListener { fetch() }
        buttons.addView(scanBtn, LinearLayout.LayoutParams(0, WRAP, 1f))
        buttons.addView(fetchBtn, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 8) })
        card.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })

        statusTv = Ui.tv(act, "البورت الافتراضي 9890.", 11f, Ui.DIM).apply {
            setPadding(0, Ui.dp(act, 8), 0, 0)
        }
        card.addView(statusTv, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))

        summaryCard = Ui.card(act).apply { visibility = View.GONE }
        summaryTv = Ui.tv(act, "", 12f, Ui.TEXT)
        summaryCard.addView(Ui.tv(act, "نتيجة الفحص", 13f, Ui.ACCENT2, true))
        summaryCard.addView(summaryTv, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 6) })
        box.addView(summaryCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })

        val expCard = Ui.card(act)
        expCard.addView(Ui.tv(act, "تصدير الملف", 13f, Ui.ACCENT2, true))
        expCard.addView(
            Ui.tv(act, "الملف بيطلع مجموعات: Sat¹TV و Sat¹Radio لكل قمر بالترتيب، وكل قناة باسمها ورقمها ورابط ip:port/live/<رقم>.", 11f, Ui.DIM)
                .apply { setPadding(0, Ui.dp(act, 4), 0, 0) },
            LinearLayout.LayoutParams(MATCH, WRAP)
        )
        val expRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val expBtn = Ui.button(act, "⤒  تصدير M3U", true)
        expBtn.setOnClickListener { exportNow() }
        val editBtn = Ui.button(act, "✎  تعديل الآيبي")
        editBtn.setOnClickListener { editIpDialog() }
        expRow.addView(expBtn, LinearLayout.LayoutParams(0, WRAP, 1f))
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
        val port = portField.text.toString().trim().toIntOrNull() ?: 9890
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
                    statusTv.text = "لقينا الرسيفر على " + found + ":" + port
                }
            }
        }.start()
    }

    private fun fetch() {
        val host = ipField.text.toString().trim()
        val port = portField.text.toString().trim().toIntOrNull() ?: 9890
        if (host.isBlank()) {
            toast("اكتب آيبي الرسيفر أو دوس «بحث»")
            return
        }
        if (busy) return
        busy = true
        prefs.receiverHost = host
        prefs.receiverPort = port
        statusTv.text = "بنكلّم الرسيفر…"
        Thread {
            val rx = ReceiverClient(host, port)
            val log = StringBuilder()
            if (!rx.probe()) {
                ui {
                    busy = false
                    statusTv.text = "الرسيفر مش بيرد على " + host + ":" + port
                }
                return@Thread
            }
            val orig = rx.currentService()
            if (orig == 2) rx.switchType(1)
            ui { statusTv.text = "بنجيب قنوات التلفزيون…" }
            val tvRes = rx.fetchList({ n -> ui { statusTv.text = "تلفزيون: " + n + " قناة…" } }, log)
            ui { statusTv.text = "بنحوّل الرسيفر لوضع الراديو…" }
            var radioRes: Pair<List<RxChannel>, Map<Int, String>> = emptyList<RxChannel>() to emptyMap()
            if (rx.switchType(2)) {
                radioRes = rx.fetchList({ n -> ui { statusTv.text = "راديو: " + n + " محطة…" } }, log)
            }
            rx.switchType(orig)
            val tvl = tvRes.first
            val rdl = radioRes.first
            val names = HashMap<Int, String>()
            names.putAll(tvRes.second)
            names.putAll(radioRes.second)
            ui {
                busy = false
                tvList = tvl
                radioList = rdl
                satNames = names
                lastHost = host
                lastPort = port
                renderSummary(log.toString())
            }
        }.start()
    }

    private fun tvTpSat(): Map<Int, Int> {
        val m = HashMap<Int, Int>()
        for (c in tvList) if (c.sat >= 0 && c.tp >= 0) m[c.tp shr 16] = c.sat
        return m
    }

    private fun radioTpSat(): Map<Int, Int> {
        val m = HashMap<Int, Int>()
        for (c in radioList) if (c.sat >= 0 && c.tp >= 0) m[c.tp shr 16] = c.sat
        return m
    }

    private fun satOf(c: RxChannel, tpSat: Map<Int, Int>): String {
        val key = if (c.sat >= 0) c.sat else tpSat[c.tp shr 16] ?: -1
        val nm = satNames[key]
        return if (nm.isNullOrBlank()) "قمر" else nm
    }

    private fun satOrder(): List<String> {
        val order = ArrayList<String>()
        val tvTp = tvTpSat()
        for (c in tvList) {
            val s = satOf(c, tvTp)
            if (!order.contains(s)) order.add(s)
        }
        val rdTp = radioTpSat()
        for (c in radioList) {
            val s = satOf(c, rdTp)
            if (!order.contains(s)) order.add(s)
        }
        return order
    }

    /** الملف النهائي: لكل قمر مجموعة تلفزيون وبعدها راديو، وترقيم متصل 1..n. */
    private fun buildList(host: String, port: Int): List<Channel> {
        val order = satOrder()
        val tvTp = tvTpSat()
        val rdTp = radioTpSat()
        val tvBySat = LinkedHashMap<String, MutableList<RxChannel>>()
        for (c in tvList) tvBySat.getOrPut(satOf(c, tvTp)) { ArrayList() }.add(c)
        val rdBySat = LinkedHashMap<String, MutableList<RxChannel>>()
        for (c in radioList) rdBySat.getOrPut(satOf(c, rdTp)) { ArrayList() }.add(c)

        val out = ArrayList<Channel>()
        var n = 0
        for (i in order.indices) {
            val s = order[i]
            val tag = "Sat" + M3u.sup(i + 1)
            val tvs = tvBySat[s]
            if (tvs != null) for (c in tvs) {
                n++
                out.add(Channel(c.name, "http://" + host + ":" + port + "/live/" + n, tag + "TV", n))
            }
            val rds = rdBySat[s]
            if (rds != null) for (c in rds) {
                n++
                out.add(Channel(c.name, "http://" + host + ":" + port + "/live/" + n, tag + "Radio", n))
            }
        }
        return out
    }

    private fun header(host: String, port: Int, count: Int): String {
        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        sb.append("# IPTVmas — قائمة قنوات الرسيفر\n")
        sb.append("# الرسيفر: ").append(host).append(':').append(port).append('\n')
        sb.append("# القنوات: ").append(count).append('\n')
        val order = satOrder()
        for (i in order.indices) sb.append("# Sat").append(M3u.sup(i + 1)).append(" = ").append(order[i]).append('\n')
        return sb.toString()
    }

    private fun renderSummary(log: String) {
        summaryCard.visibility = View.VISIBLE
        val sb = StringBuilder()
        sb.append("تلفزيون: ").append(tvList.size).append(" قناة\n")
        sb.append("راديو: ").append(radioList.size).append(" محطة\n")
        val order = satOrder()
        sb.append("أقمار: ").append(order.size).append('\n')
        for (i in order.indices) sb.append("   Sat").append(M3u.sup(i + 1)).append(" = ").append(order[i]).append('\n')
        if (tvList.isEmpty() && radioList.isEmpty()) {
            sb.append("\nالرسيفر رد لكن مفيش قنوات اتقرأت.\n")
            sb.append(log.take(700))
            statusTv.text = "مفيش قنوات — شوف التفاصيل تحت."
        } else {
            sb.append("\nالملف هيتبني على ").append(lastHost).append(':').append(lastPort).append("/live/<رقم>")
            statusTv.text = "تم — " + tvList.size + " قناة تلفزيون و" + radioList.size + " محطة راديو"
        }
        summaryTv.text = sb.toString()
    }

    private fun exportNow() {
        if (tvList.isEmpty() && radioList.isEmpty()) {
            toast("اجلب قنوات الرسيفر الأول")
            return
        }
        val host = if (lastHost.isNotBlank()) lastHost else (ipField.text.toString().trim())
        val port = if (lastPort > 0) lastPort else (portField.text.toString().trim().toIntOrNull() ?: 9890)
        val list = buildList(host, port)
        if (list.isEmpty()) {
            toast("مفيش قنوات تتصدّر")
            return
        }
        val name = "IPTVmas_" + host.replace('.', '-') + "_" + list.size + ".m3u"
        val text = header(host, port, list.size) + M3u.build(list)
        val f = File(prefs.exportsDir(), name)
        try {
            f.writeText(text)
        } catch (e: Exception) {
            toast("تعذّر حفظ الملف")
            return
        }
        prefs.addExport(Export(name, f.absolutePath, host, port, list.size, System.currentTimeMillis()))
        renderExports()
        showExport(f, text, list.size)
    }

    private fun showExport(f: File, text: String, count: Int) {
        val preview = text.lineSequence().take(24).joinToString("\n")
        val tv = Ui.tv(act, preview, 11f, Ui.DIM).apply {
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
                pendingName = f.name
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
            val date = java.text.SimpleDateFormat("d MMM yyyy · HH:mm", java.util.Locale("ar")).format(java.util.Date(e.at))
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
        val list = prefs.exports
        if (list.isEmpty()) {
            toast("مفيش ملفات مصدّرة — صدّر ملف الأول")
            return
        }
        val names = ArrayList<String>()
        for (e in list) names.add(e.name)
        names.add("📂  ملف m3u من الجهاز")
        AlertDialog.Builder(act)
            .setTitle("تعديل الآيبي في أنهي ملف؟")
            .setItems(names.toTypedArray()) { _, which ->
                if (which < list.size) editIpFor(list[which])
                else try {
                    pickToEdit.launch(arrayOf("*/*"))
                } catch (e: Exception) {
                    toast("تعذّر فتح مستعرض الملفات")
                }
            }
            .show()
    }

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
        val port = Ui.field(act, "البورت", if (oldPort > 0) oldPort.toString() else "9890", true)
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
                val p = port.text.toString().trim().toIntOrNull() ?: 9890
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
