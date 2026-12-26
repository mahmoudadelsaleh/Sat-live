package com.mas.satlive

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

/** بروفايلات الرسيفر: إضافة وتعديل وتفعيل واختبار، وبحث في الشبكة، واستيراد M3U. */
class ProfileActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var box: LinearLayout
    private var busy: AlertDialog? = null

    private val pickM3u = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val txt = try {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        } catch (e: Exception) {
            null
        }
        if (txt == null) {
            toast("تعذّر قراءة الملف")
            return@registerForActivityResult
        }
        val list = parseM3u(txt)
        if (list.isEmpty()) {
            toast("لم أجد قنوات في الملف (لازم روابط فيها /live/رقم أو EXTINF)")
            return@registerForActivityResult
        }
        store.channels = list
        store.imported = true
        toast("تم استيراد ${list.size} قناة من القائمة")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "‹ رجوع"
            setTextColor(Color.parseColor("#FF9800"))
            textSize = 15f
            setPadding(dp(6), dp(6), dp(14), dp(6))
            setOnClickListener { finish() }
        })
        head.addView(TextView(this).apply {
            text = "الرسيفر والبروفايلات"
            setTextColor(Color.WHITE)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(head)

        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(box) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun action(t: String, a: () -> Unit) = TextView(this).apply {
            text = t
            setTextColor(Color.WHITE)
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
        root.addView(action("➕ إضافة بروفايل") { edit(null) }, lp())
        root.addView(action("🔍 بحث في الشبكة (SSDP / mDNS / فحص المنافذ)") { discover() }, lp())
        root.addView(action("📄 استيراد قائمة M3U من ملف") { pickM3u.launch(arrayOf("*/*")) }, lp())
        root.addView(action("🎛 الريموت المبرمج للبروفايل النشط") {
            startActivity(Intent(this, RemoteMapActivity::class.java))
        }, lp())
        val p = Profiles.active(this)
        if (p != null && p.protocol == Protocols.ENIGMA2) {
            root.addView(action("⬇ جلب القنوات من Enigma2 (غير مؤكد)") { fetchEnigma(p) }, lp())
        }
        setContentView(root)
        render()
    }

    private fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(8)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#1E1F2D"), Color.parseColor("#12131C"))
        ).apply {
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor("#30324A"))
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    private fun render() {
        box.removeAllViews()
        val list = Profiles.list(this)
        val activeId = Profiles.activeId(this)
        if (list.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "لا يوجد بروفايل بعد. أضف واحداً أو ابحث في الشبكة."
                setTextColor(Color.parseColor("#B0BEC5"))
                textSize = 13f
                setPadding(dp(6), dp(16), dp(6), dp(6))
            })
            return
        }
        for (p in list) {
            val c = card()
            val title = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            title.addView(TextView(this).apply {
                text = p.name + (if (p.id == activeId) "  ●" else "")
                setTextColor(if (p.id == activeId) Color.parseColor("#FFB74D") else Color.WHITE)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            title.addView(TextView(this).apply {
                text = Protocols.label(p.protocol)
                setTextColor(if (Protocols.verified(p.protocol)) Color.parseColor("#66BB6A") else Color.parseColor("#FFB74D"))
                textSize = 11f
            })
            c.addView(title)
            c.addView(TextView(this).apply {
                text = p.host + ":" + p.port + (if (p.controlPort > 0) " • تحكم " + p.controlPort else "")
                setTextColor(Color.parseColor("#B0BEC5"))
                textSize = 12f
                setPadding(0, dp(4), 0, 0)
            })
            c.addView(TextView(this).apply {
                text = p.template
                setTextColor(Color.parseColor("#78909C"))
                textSize = 11f
                setPadding(0, dp(2), 0, dp(6))
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun small(t: String, color: Int, a: () -> Unit) = TextView(this).apply {
                text = t
                setTextColor(color)
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(7), dp(10), dp(7))
                setOnClickListener { a() }
            }
            row.addView(small("تفعيل", Color.parseColor("#66BB6A")) {
                Profiles.setActive(this, p.id)
                store.host = p.host
                store.webPort = p.port
                ReceiverApi.reset()
                toast("تم تفعيل ${p.name}")
                render()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(small("اختبار ومعاينة", Color.parseColor("#4FC3F7")) { test(p) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f))
            row.addView(small("تعديل", Color.WHITE) { edit(p) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(small("حذف", Color.parseColor("#EF9A9A")) {
                AlertDialog.Builder(this).setTitle("حذف ${p.name}").setMessage("حذف البروفايل؟")
                    .setPositiveButton("حذف") { _, _ ->
                        Profiles.remove(this, p.id)
                        render()
                    }
                    .setNegativeButton("إلغاء", null).show()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            c.addView(row)
            if (!Protocols.verified(p.protocol)) {
                c.addView(TextView(this).apply {
                    text = "⚠ " + Profiles.noteFor(p.protocol)
                    setTextColor(Color.parseColor("#FFCC80"))
                    textSize = 11f
                    setPadding(0, dp(6), 0, 0)
                })
            }
            box.addView(c)
        }
    }

    private fun edit(existing: ReceiverProfile?) {
        val ll = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(6), dp(18), dp(6))
        }
        fun field(label: String, value: String, num: Boolean = false): EditText {
            ll.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.parseColor("#B0BEC5"))
                setPadding(0, dp(8), 0, 0)
            })
            val e = EditText(this).apply {
                setText(value)
                setSingleLine()
                if (num) inputType = InputType.TYPE_CLASS_NUMBER
            }
            ll.addView(e)
            return e
        }
        var protocol = existing?.protocol ?: Protocols.AVAILINK
        val fName = field("اسم البروفايل", existing?.name ?: "رسيفر جديد")
        val fHost = field("آيبي الرسيفر", existing?.host ?: store.host)
        val fPort = field("بورت البث/الواجهة", (existing?.port ?: Profiles.defaultPort(protocol)).toString(), true)
        val fCtrl = field("بورت التحكم TCP (اختياري)", (existing?.controlPort ?: Profiles.defaultControlPort(protocol)).toString(), true)
        val fTpl = field("قالب رابط البث ({ip} {port} {ch} {id} {sid} {freq})", existing?.template ?: Profiles.defaultTemplate(protocol))
        val note = TextView(this).apply {
            text = "⚠ " + Profiles.noteFor(protocol)
            setTextColor(Color.parseColor("#FFCC80"))
            textSize = 11f
            setPadding(0, dp(8), 0, 0)
        }
        val protoBtn = TextView(this).apply {
            text = "البروتوكول: " + Protocols.label(protocol) + "  (اضغط للتغيير)"
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2A2C42"))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener {
                val idx = Protocols.all.indexOf(protocol)
                protocol = Protocols.all[(idx + 1) % Protocols.all.size]
                text = "البروتوكول: " + Protocols.label(protocol) + "  (اضغط للتغيير)"
                fPort.setText(Profiles.defaultPort(protocol).toString())
                fCtrl.setText(Profiles.defaultControlPort(protocol).toString())
                fTpl.setText(Profiles.defaultTemplate(protocol))
                note.text = "⚠ " + Profiles.noteFor(protocol)
            }
        }
        ll.addView(protoBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        ll.addView(note)

        val dlg = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "بروفايل جديد" else "تعديل البروفايل")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("حفظ", null)
            .setNegativeButton("إلغاء", null)
            .setNeutralButton("اختبار", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val host = fHost.text.toString().trim()
                if (host.isBlank()) {
                    toast("اكتب آيبي الرسيفر")
                    return@setOnClickListener
                }
                val name = fName.text.toString().trim().ifBlank { "رسيفر" }
                val port = fPort.text.toString().toIntOrNull() ?: Profiles.defaultPort(protocol)
                val ctrl = fCtrl.text.toString().toIntOrNull() ?: 0
                val tpl = fTpl.text.toString().trim().ifBlank { Profiles.defaultTemplate(protocol) }
                val cmds = when {
                    existing != null && existing.protocol == protocol && existing.commands.isNotEmpty() -> existing.commands
                    else -> Profiles.commandsFor(protocol)
                }
                val p = ReceiverProfile(
                    existing?.id ?: java.util.UUID.randomUUID().toString().take(8),
                    name, host, port, protocol, tpl, ctrl, cmds
                )
                Profiles.upsert(this, p)
                if (Profiles.activeId(this).isBlank()) Profiles.setActive(this, p.id)
                dlg.dismiss()
                render()
                toast("تم حفظ البروفايل")
            }
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val p = ReceiverProfile(
                    existing?.id ?: "test", fName.text.toString().trim().ifBlank { "اختبار" },
                    fHost.text.toString().trim(), fPort.text.toString().toIntOrNull() ?: Profiles.defaultPort(protocol),
                    protocol, fTpl.text.toString().trim().ifBlank { Profiles.defaultTemplate(protocol) },
                    fCtrl.text.toString().toIntOrNull() ?: 0, Profiles.commandsFor(protocol)
                )
                test(p)
            }
        }
        dlg.show()
    }

    private fun sampleChannel() = Channel(1, "اختبار", 1, -1, -1, false, 1, "1")

    private fun test(p: ReceiverProfile) {
        val url = Profiles.buildUrl(p, sampleChannel())
        val dlg = AlertDialog.Builder(this)
            .setTitle("اختبار البروفايل")
            .setMessage("جارٍ قراءة أول بايتات من:\n$url")
            .setNegativeButton("إغلاق", null)
            .create()
        dlg.show()
        thread {
            val v = Probe.test(url)
            runOnUiThread {
                val kindLabel = when (v.kind) {
                    "MPEG-TS" -> "✅ بث MPEG-TS"
                    "HLS" -> "✅ قائمة HLS"
                    "AUTH" -> "🔒 يحتاج يوزر/باسورد"
                    else -> "⚠ غير مؤكد"
                }
                AlertDialog.Builder(this)
                    .setTitle(kindLabel)
                    .setMessage(v.detail + "\n\n" + url)
                    .setPositiveButton("معاينة في المشغّل") { _, _ ->
                        startActivity(Intent(this, PreviewActivity::class.java).putExtra("url", url).putExtra("label", p.name))
                    }
                    .setNegativeButton("إغلاق", null)
                    .show()
                dlg.dismiss()
            }
        }
    }

    private fun discover() {
        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        val status = TextView(this).apply {
            text = "جارٍ البحث: SSDP ثم mDNS ثم فحص الشبكة…"
            setTextColor(Color.parseColor("#FFCC80"))
            textSize = 12f
        }
        listBox.addView(status)
        val dlg = AlertDialog.Builder(this)
            .setTitle("أجهزة على الشبكة")
            .setView(ScrollView(this).apply { addView(listBox) })
            .setNegativeButton("إغلاق", null)
            .create()
        dlg.show()
        NetDiscover.search(
            this,
            { d ->
                runOnUiThread {
                    status.text = "اضغط على الجهاز لإضافة بروفايل له"
                    val row = TextView(this).apply {
                        text = d.name + "\n" + d.host + (if (d.port > 0) ":" + d.port else "") +
                            "  •  " + d.via + "  •  " + Protocols.label(d.protocol)
                        setTextColor(Color.WHITE)
                        textSize = 13f
                        setPadding(dp(8), dp(10), dp(8), dp(10))
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor("#1E1F2D"))
                            cornerRadius = dp(12).toFloat()
                        }
                        setOnClickListener {
                            dlg.dismiss()
                            edit(Profiles.preset(d.name, d.host, d.port, d.protocol))
                        }
                    }
                    listBox.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
                }
            },
            {
                runOnUiThread {
                    status.text = "انتهى البحث. لو لم يظهر رسيفرك اكتب الآيبي يدوياً من «إضافة بروفايل»."
                }
            }
        )
    }

    private fun fetchEnigma(p: ReceiverProfile) {
        busy = AlertDialog.Builder(this).setTitle("جلب القنوات").setMessage("جارٍ القراءة من ${p.host}…").setCancelable(false).show()
        thread {
            val list = try {
                EnigmaFetch.fetch(p, store.user, store.pass)
            } catch (e: Exception) {
                emptyList()
            }
            runOnUiThread {
                busy?.dismiss()
                busy = null
                if (list.isEmpty()) {
                    toast("لم أستطع قراءة القنوات. جرّب استيراد ملف M3U من واجهة الرسيفر.")
                } else {
                    store.channels = list
                    store.imported = true
                    toast("تم جلب ${list.size} قناة من Enigma2")
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        busy?.dismiss()
        busy = null
    }
}

/** قراءة قنوات Enigma2 من /web/getallservices (غير مؤكدة على جهازه). */
object EnigmaFetch {
    fun fetch(p: ReceiverProfile, user: String, pass: String): List<Channel> {
        val port = if (p.port > 0) p.port else 80
        val url = java.net.URL("http://${p.host}:$port/web/getallservices")
        val cn = url.openConnection() as java.net.HttpURLConnection
        cn.connectTimeout = 6000
        cn.readTimeout = 15000
        val auth = android.util.Base64.encodeToString("$user:$pass".toByteArray(), android.util.Base64.NO_WRAP)
        cn.setRequestProperty("Authorization", "Basic $auth")
        val txt = cn.inputStream.bufferedReader().use { it.readText() }
        cn.disconnect()
        val refs = Regex("<e2servicereference>(.*?)</e2servicereference>", RegexOption.DOT_MATCHES_ALL)
            .findAll(txt).map { it.groupValues[1] }.toList()
        val names = Regex("<e2servicename>(.*?)</e2servicename>", RegexOption.DOT_MATCHES_ALL)
            .findAll(txt).map { it.groupValues[1] }.toList()
        val out = ArrayList<Channel>()
        for (i in refs.indices) {
            val ref = refs[i]
            if (ref.contains("/")) continue
            val sid = ref.split(":").getOrNull(3) ?: continue
            if (sid == "0") continue
            val name = names.getOrNull(i)?.trim().orEmpty().ifBlank { "خدمة $sid" }
            val isRadio = ref.startsWith("1:0:2")
            val num = out.size + 1
            out.add(Channel(if (isRadio) num + 10000 else num, name, -1, -1, -1, isRadio, num, sid))
        }
        return out
    }
}
