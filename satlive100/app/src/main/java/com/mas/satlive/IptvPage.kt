package com.mas.satlive

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.HttpURLConnection
import java.net.URL

/**
 * تبويب IPTV: رابط + بورت + يوزر + باسورد (Xtream)، أو رابط مباشر، أو ملف m3u/m3u8،
 * وكلها تعمل على مشغل الفيديو المدمج في التطبيق.
 */
class IptvPage(
    private val act: AppCompatActivity,
    private val store: Store,
    private val onPlay: (String, String) -> Unit,
    private val onPickFile: () -> Unit
) : ScrollView(act) {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private lateinit var status: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var fHost: EditText
    private lateinit var fPort: EditText
    private lateinit var fUser: EditText
    private lateinit var fPass: EditText
    private lateinit var fDirect: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(Color.parseColor("#0F0E2A"))
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(10), dp(14), dp(24))
        }
        fun label(t: String) = TextView(act).apply {
            text = t; setTextColor(Color.parseColor("#FFB74D")); textSize = 12f
            typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(10), 0, 0)
        }
        fun field(hint: String, v: String, num: Boolean = false): EditText = EditText(act).apply {
            this.hint = hint; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            setSingleLine(); textSize = 13f; setText(v)
            if (num) inputType = android.text.InputType.TYPE_CLASS_NUMBER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        fun button(t: String, a: () -> Unit) = TextView(act).apply {
            text = t; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = UiKit.keyBg(act, Color.parseColor("#3A3D5C"), Color.parseColor("#FF9800"), false, 40)
            setOnClickListener { a() }
        }

        col.addView(TextView(act).apply {
            text = "IPTV"; textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        status = TextView(act).apply { textSize = 11f; setTextColor(Color.GRAY); gravity = Gravity.CENTER }
        col.addView(status, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })

        col.addView(label("سيرفر (رابط أو آيبي)"), LinearLayout.LayoutParams(MATCH, WRAP))
        fHost = field("مثال: cdn.example.com", store.iptvHost)
        col.addView(fHost)
        col.addView(label("البورت"), LinearLayout.LayoutParams(MATCH, WRAP))
        fPort = field("8080", store.iptvPort, true)
        col.addView(fPort)
        col.addView(label("اليوزر"), LinearLayout.LayoutParams(MATCH, WRAP))
        fUser = field("username", store.iptvUser)
        col.addView(fUser)
        col.addView(label("الباسورد"), LinearLayout.LayoutParams(MATCH, WRAP))
        fPass = field("password", store.iptvPass)
        col.addView(fPass)
        col.addView(button("دخول وجلب القنوات") { fetchXtream() }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })

        col.addView(label("رابط مباشر (m3u8 أو ts أو /live/…)"), LinearLayout.LayoutParams(MATCH, WRAP))
        fDirect = field("https://…/stream.m3u8", store.iptvDirect)
        col.addView(fDirect)
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("تشغيل الرابط") {
            val u = fDirect.text.toString().trim()
            if (u.isEmpty()) toast("اكتب رابطاً أولاً") else {
                store.iptvDirect = u
                onPlay(nameOf(u), u)
            }
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(6) })
        row.addView(button("ملف M3U / M3U8") { onPickFile() }, LinearLayout.LayoutParams(0, WRAP, 1f))
        col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        col.addView(label("القنوات"), LinearLayout.LayoutParams(MATCH, WRAP))
        listBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(listBox, LinearLayout.LayoutParams(MATCH, WRAP))
        addView(col)
        renderList()
    }

    private fun nameOf(u: String): String {
        val n = u.substringAfterLast('/').substringBefore('?')
        return if (n.isBlank()) "IPTV" else n
    }

    private fun toast(t: String) = android.widget.Toast.makeText(act, t, android.widget.Toast.LENGTH_SHORT).show()

    private fun renderList() {
        listBox.removeAllViews()
        val items = store.iptvList
        if (items.isEmpty()) {
            listBox.addView(TextView(act).apply {
                text = "لا توجد قنوات بعد — ادخل بيانات السيرفر أو افتح ملف m3u"
                setTextColor(Color.GRAY); textSize = 12f; setPadding(0, dp(6), 0, 0)
            })
            return
        }
        for (c in items) {
            listBox.addView(TextView(act).apply {
                text = c.name
                textSize = 13f
                setTextColor(Color.WHITE)
                gravity = Gravity.RIGHT
                setPadding(dp(8), dp(9), dp(8), dp(9))
                background = UiKit.keyBg(act, Color.parseColor("#232538"), Color.parseColor("#FF9800"), false, 30)
                setOnClickListener { onPlay(c.name, c.link) }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        }
    }

    /** استيراد قائمة من ملف m3u/m3u8: كل سطر EXTINF اسمه وبعده الرابط. */
    fun loadM3u(text: String) {
        val out = ArrayList<Channel>()
        var name: String? = null
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("#EXTINF")) {
                name = l.substringAfter(',', "").trim().ifBlank { null }
            } else if (l.isNotEmpty() && !l.startsWith("#") &&
                (l.startsWith("http://") || l.startsWith("https://") || l.startsWith("rtmp"))
            ) {
                out.add(Channel(0, name ?: nameOf(l), -1, -1, -1, false, l))
                name = null
            }
        }
        if (out.isEmpty()) { toast("الملف مفيهوش قنوات"); return }
        store.iptvList = out
        renderList()
        status.text = "تم تحميل ${out.size} قناة من الملف"
    }

    private fun fetchXtream() {
        val host = fHost.text.toString().trim().trimEnd('/')
        val port = fPort.text.toString().trim()
        val user = fUser.text.toString().trim()
        val pass = fPass.text.toString().trim()
        if (host.isEmpty() || user.isEmpty()) { toast("اكتب السيرفر واليوزر"); return }
        store.iptvHost = host; store.iptvPort = port; store.iptvUser = user; store.iptvPass = pass
        status.text = "جارٍ الاتصال بالسيرفر…"
        Thread {
            val base = buildBase(host, port)
            val list = try { api(base, user, pass) } catch (e: Exception) { emptyList() }
            act.runOnUiThread {
                if (list.isEmpty()) {
                    status.text = "تعذّر جلب القنوات — راجع البيانات"
                    toast("تعذّر جلب القنوات")
                } else {
                    store.iptvList = list
                    renderList()
                    status.text = "تم جلب ${list.size} قناة"
                }
            }
        }.start()
    }

    private fun buildBase(host: String, port: String): String {
        var h = host
        if (!h.startsWith("http")) h = "http://" + h
        if (port.isNotEmpty() && !h.substringAfter("://").contains(":")) h = "$h:$port"
        return h.trimEnd('/')
    }

    private fun api(base: String, user: String, pass: String): List<Channel> {
        val u = "$base/player_api.php?username=$user&password=$pass&action=get_live_streams"
        val txt = get(u)
        val arr = org.json.JSONArray(txt)
        val out = ArrayList<Channel>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val nm = o.optString("name", "").trim().ifBlank { "CH" }
            val id = o.optString("stream_id", "")
            if (id.isEmpty()) continue
            out.add(Channel(0, nm, -1, -1, -1, false, "$base/live/$user/$pass/$id.m3u8"))
        }
        return out
    }

    private fun get(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
