package com.mas.satlive

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.net.wifi.WifiManager
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.net.HttpURLConnection
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** تشخيص الرسيفر: يجرّب مسارات شائعة على بورت الويب وبورت البث ويعرض الردّ لنسخه وإرساله. */
class DiagActivity : AppCompatActivity() {
    private lateinit var out: TextView

    private val paths = listOf("/", "/Index.htm", "/index.htm", "/desc.xml", "/description.xml", "/rootDesc.xml")

    // يُستخدم لآيبي الرسيفر فقط (شهادته موقّعة ذاتياً)
    private val trustAllFactory by lazy {
        val tm = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, tm, SecureRandom())
        ctx.socketFactory
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val store = Store(this)
        val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(TextView(this).apply {
            text = "تشخيص الرسيفر"; textSize = 18f; setTextColor(Color.parseColor("#FF9800"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        })
        root.addView(MaterialButton(this).apply {
            text = "نسخ النتيجة"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("diag", out.text))
                Toast.makeText(this@DiagActivity, "تم النسخ", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        out = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 11f; setTextColor(Color.WHITE)
            setTextIsSelectable(true); text = "جارٍ الفحص…\n"
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        root.addView(ScrollView(this).apply { addView(out) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
        thread { runProbe(store) }
    }

    private fun runProbe(store: Store) {
        val auth = "Basic " + Base64.encodeToString(
            "${store.user}:${store.pass}".toByteArray(), Base64.NO_WRAP
        )
        val pool = Executors.newFixedThreadPool(8)
        val sb = StringBuilder("host=${store.host}\n")
        sb.append(ssdp(store.host, auth)).append('\n')
        sb.append(apiProbe(store)).append('\n')
        val first = sb.toString()
        runOnUiThread { out.text = first }
        val targets = listOf(store.webPort to "https", store.webPort to "http", store.streamPort to "http")
        for ((port, scheme) in targets) {
            val futures = paths.map { p -> pool.submit(Callable { probe(scheme, store.host, port, p, auth) }) }
            var notFound = 0
            var failed = 0
            sb.append("\n== $scheme://$port ==\n")
            var firstFail: String? = null
            for (f in futures) {
                val r = f.get()
                when {
                    r.startsWith("404 ") -> notFound++
                    r.startsWith("✗") -> { failed++; if (firstFail == null) firstFail = r }
                    else -> sb.append(r).append('\n')
                }
            }
            sb.append("(404: $notFound ، فشل اتصال: $failed)\n")
            if (firstFail != null) sb.append("مثال فشل: $firstFail\n")
            val snapshot = sb.toString()
            runOnUiThread { out.text = snapshot }
        }
        pool.shutdown()
        sb.append("\nانتهى الفحص.")
        val fin = sb.toString()
        runOnUiThread { out.text = fin }
    }

    private fun apiProbe(store: Store): String {
        val api = ReceiverApi(store)
        val sb = StringBuilder("== API http://${store.host}:${store.webPort} ==\n")
        val ok = api.login()
        val lr = api.lastLogin
        sb.append("login=$ok code=${lr?.code} location=${lr?.headers?.get("location")} cookie=${if (api.hasCookie()) "yes" else "no"}\n")
        if (lr != null && lr.code < 0) sb.append(lr.body).append('\n')
        val none = emptyMap<String, String>()
        val rng = mapOf("start" to "0", "end" to "4")
        // الرسيفر سيرفر بخيط واحد: نباعد الطلبات ونضع listrange في الآخر
        val tests = listOf(
            Triple("GET", "/json/system/version", none),
            Triple("GET", "/json/channel/current", none),
            Triple("GET", "/api/channel/servicenum", none),
            Triple("POST", "/api/channel/servicenum", none),
            Triple("POST", "/json/channel/list/num", none),
            Triple("POST", "/api/channel/webversion", none),
            Triple("GET", "/json/tuner/status", none),
            Triple("GET", "/json/signal", none),
            Triple("GET", "/json/channel/listrange", rng),
            Triple("POST", "/json/channel/listrange", rng)
        )
        for ((m, p, prm) in tests) {
            val r = api.call(m, p, prm)
            val limit = if (p.contains("listrange")) 1500 else 400
            if (r.code == 404) sb.append("404 $m $p\n")
            else sb.append("${r.code} $m $p ${if (prm.isNotEmpty()) prm.toString() else ""}\n    ${r.body.take(limit).replace("\n", " ")}\n")
            try { Thread.sleep(600) } catch (e: Exception) { }
        }
        try { api.logout() } catch (e: Exception) { }
        return sb.toString()
    }

    private fun ssdp(host: String, auth: String): String {
        val sb = StringBuilder("== SSDP/UPnP ==\n")
        var lock: WifiManager.MulticastLock? = null
        var sock: DatagramSocket? = null
        val locations = linkedSetOf<String>()
        try {
            try {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                lock = wm.createMulticastLock("satlive")
                lock.setReferenceCounted(false)
                lock.acquire()
            } catch (e: Exception) { }
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 700
            for (st in listOf("ssdp:all", "upnp:rootdevice")) {
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n").toByteArray()
                for (dest in listOf("239.255.255.250", host)) {
                    try { s.send(DatagramPacket(msg, msg.size, InetAddress.getByName(dest), 1900)) } catch (e: Exception) { }
                }
            }
            val end = System.currentTimeMillis() + 4500
            val buf = ByteArray(2048)
            val seen = HashSet<String>()
            while (System.currentTimeMillis() < end) {
                val pk = DatagramPacket(buf, buf.size)
                try { s.receive(pk) } catch (e: SocketTimeoutException) { continue }
                if (pk.address.hostAddress != host) continue
                val txt = String(pk.data, 0, pk.length, Charsets.ISO_8859_1)
                if (!seen.add(txt)) continue
                sb.append(txt.trim()).append("\n--\n")
                Regex("(?i)^location:\\s*(\\S+)", RegexOption.MULTILINE).find(txt)?.let { locations.add(it.groupValues[1]) }
            }
            if (seen.isEmpty()) sb.append("لا ردود SSDP من $host\n")
        } catch (e: Exception) {
            sb.append("خطأ SSDP: ${e.javaClass.simpleName}\n")
        } finally {
            try { sock?.close() } catch (e: Exception) { }
            try { lock?.release() } catch (e: Exception) { }
        }
        for (loc in locations) {
            sb.append("\n-- GET $loc --\n").append(fetchText(loc, auth, 2500)).append('\n')
        }
        return sb.toString()
    }

    private fun fetchText(url: String, auth: String, max: Int): String {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            if (cn is HttpsURLConnection) {
                cn.sslSocketFactory = trustAllFactory
                cn.hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
            c = cn
            cn.connectTimeout = 3000
            cn.readTimeout = 3000
            cn.setRequestProperty("Authorization", auth)
            val code = cn.responseCode
            val st = if (code < 400) cn.inputStream else cn.errorStream
            val sbb = StringBuilder("HTTP $code\n")
            if (st != null) {
                val buf = ByteArray(max)
                var got = 0
                try {
                    while (got < max) {
                        val n = st.read(buf, got, max - got)
                        if (n < 0) break
                        got += n
                    }
                } catch (e: Exception) { }
                for (k in 0 until got) {
                    val ch = buf[k].toInt() and 0xFF
                    sbb.append(if (ch in 32..126 || ch == 10 || ch == 13) ch.toChar() else '.')
                }
            }
            sbb.toString()
        } catch (e: Exception) {
            "✗ ${e.javaClass.simpleName}"
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    private fun probe(scheme: String, host: String, port: Int, path: String, auth: String): String {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL("$scheme://$host:$port$path").openConnection() as HttpURLConnection
            if (cn is HttpsURLConnection) {
                cn.sslSocketFactory = trustAllFactory
                cn.hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
            c = cn
            cn.connectTimeout = 3000
            cn.readTimeout = 3000
            cn.instanceFollowRedirects = false
            cn.setRequestProperty("Authorization", auth)
            val code = cn.responseCode
            if (code == 404) return "404 $path"
            val ct = cn.contentType ?: ""
            val server = cn.getHeaderField("Server") ?: ""
            val loc = cn.getHeaderField("Location") ?: ""
            val wa = cn.getHeaderField("WWW-Authenticate") ?: ""
            val stream = if (code < 400) cn.inputStream else cn.errorStream
            val sbb = StringBuilder()
            if (stream != null) {
                val buf = ByteArray(300)
                var got = 0
                try {
                    while (got < 300) {
                        val n = stream.read(buf, got, 300 - got)
                        if (n < 0) break
                        got += n
                    }
                } catch (e: Exception) { }
                for (k in 0 until got) {
                    val ch = buf[k].toInt() and 0xFF
                    sbb.append(if (ch in 32..126) ch.toChar() else '.')
                }
            }
            val extra = buildString {
                if (server.isNotEmpty()) append(" server=$server")
                if (loc.isNotEmpty()) append(" location=$loc")
                if (wa.isNotEmpty()) append(" www-auth=$wa")
            }
            "$code $path [$ct]$extra\n    ${sbb}"
        } catch (e: Exception) {
            "✗ $path ${e.javaClass.simpleName}"
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }
}
