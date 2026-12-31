package com.mas.satlive

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.io.BufferedOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * مشاركة صور وفيديو من الهاتف إلى أي جهاز عرض DLNA على الشبكة (تلفاز/رسيفر يدعم MediaRenderer).
 * التطبيق يشغّل خادم HTTP مصغّر للملفات المختارة ويرسل الرابط للجهاز عبر UPnP AVTransport.
 */
class MediaShareActivity : AppCompatActivity() {
    data class Renderer(val label: String, val host: String, val controlUrl: String, val serviceType: String)
    data class Item(val id: Int, val uri: Uri, val name: String, val mime: String)

    private val renderers = ArrayList<Renderer>()
    private var selected = 0
    private val items = ArrayList<Item>()
    private var nextId = 1
    private lateinit var server: MiniServer
    private lateinit var tvStatus: TextView
    private lateinit var group: RadioGroup
    private lateinit var itemBox: LinearLayout
    private lateinit var store: Store

    private val pick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        for (u in uris) addItem(u)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun setStatus(t: String) = runOnUiThread { tvStatus.text = t }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        server = MiniServer(this)
        server.start()

        val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(14), dp(14), dp(24))
        }
        fun tv(t: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color)
        }
        col.addView(tv("مشاركة صور وفيديو", 20f, Color.parseColor("#FF9800")))
        col.addView(tv("اختر جهاز العرض (يجب أن يدعم DLNA وعلى نفس الشبكة) ثم الملفات واضغط إرسال.", 12f, Color.LTGRAY),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4); bottomMargin = dp(8) })

        col.addView(MaterialButton(this).apply {
            text = "بحث عن أجهزة العرض"
            setOnClickListener { discoverAsync() }
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        group = RadioGroup(this)
        col.addView(group, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })

        col.addView(MaterialButton(this).apply {
            text = "اختيار صور / فيديو"
            setOnClickListener { pick.launch(arrayOf("image/*", "video/*")) }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        itemBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(itemBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })

        col.addView(MaterialButton(this).apply {
            text = "إيقاف العرض"
            setOnClickListener { stopRender() }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })

        tvStatus = tv("", 13f, Color.parseColor("#FFB74D")).apply { gravity = Gravity.START }
        col.addView(tvStatus, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(col)
        })
        discoverAsync()
    }

    override fun onDestroy() {
        super.onDestroy()
        server.stop()
    }

    // ───── الملفات ─────

    private fun addItem(u: Uri) {
        var name = "ملف"
        try {
            contentResolver.query(u, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) name = c.getString(i) ?: name
            }
        } catch (e: Exception) { }
        val mime = contentResolver.getType(u) ?: "application/octet-stream"
        val item = Item(nextId++, u, name, mime)
        items.add(item)
        server.items[item.id] = Pair(u, mime)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        row.addView(TextView(this).apply {
            text = (if (mime.startsWith("video")) "🎬 " else "🖼 ") + name
            setTextColor(Color.WHITE); textSize = 14f; maxLines = 2
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(MaterialButton(this).apply {
            text = "إرسال"
            setOnClickListener { sendItem(item) }
        })
        itemBox.addView(row)
    }

    // ───── البحث عن أجهزة العرض ─────

    private fun discoverAsync() {
        setStatus("جارٍ البحث عن أجهزة العرض…")
        thread {
            val found = discover()
            runOnUiThread {
                renderers.clear(); renderers.addAll(found)
                group.removeAllViews()
                selected = 0
                renderers.forEachIndexed { i, r ->
                    group.addView(RadioButton(this).apply {
                        id = View.generateViewId()
                        text = r.label + " (" + r.host + ")"
                        setTextColor(Color.WHITE)
                        isChecked = i == 0
                        setOnClickListener { selected = i }
                    })
                }
                tvStatus.text = when {
                    found.isEmpty() ->
                        "لم أجد أي جهاز عرض DLNA. الرسيفر ${store.host} لا يعلن خدمة عرض (ظهر عنده خدمة الويب فقط)، " +
                            "فالمشاركة إليه غير ممكنة بهذه الطريقة."
                    found.none { it.host == store.host } ->
                        "وجدت ${found.size} جهاز. الرسيفر ${store.host} ليس بينها (لا يعلن خدمة عرض)."
                    else -> "وجدت ${found.size} جهاز."
                }
            }
        }
    }

    private fun discover(): List<Renderer> {
        val locations = LinkedHashSet<String>()
        var lock: WifiManager.MulticastLock? = null
        var sock: DatagramSocket? = null
        try {
            try {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                lock = wm.createMulticastLock("satlive-share")
                lock.setReferenceCounted(false)
                lock.acquire()
            } catch (e: Exception) { }
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 600
            for (st in listOf("urn:schemas-upnp-org:device:MediaRenderer:1", "urn:schemas-upnp-org:service:AVTransport:1")) {
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n").toByteArray()
                for (k in 0 until 2) {
                    try { s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900)) } catch (e: Exception) { }
                }
            }
            val end = System.currentTimeMillis() + 3500
            val buf = ByteArray(2048)
            val re = Regex("(?i)^location:\\s*(\\S+)", RegexOption.MULTILINE)
            while (System.currentTimeMillis() < end) {
                val pk = DatagramPacket(buf, buf.size)
                try { s.receive(pk) } catch (e: SocketTimeoutException) { continue }
                val txt = String(pk.data, 0, pk.length, Charsets.ISO_8859_1)
                re.find(txt)?.let { locations.add(it.groupValues[1]) }
            }
        } catch (e: Exception) {
        } finally {
            try { sock?.close() } catch (e: Exception) { }
            try { lock?.release() } catch (e: Exception) { }
        }
        val out = ArrayList<Renderer>()
        for (loc in locations) {
            val xml = httpGet(loc) ?: continue
            val name = tag(xml, "friendlyName") ?: "جهاز"
            for (m in Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
                val blk = m.groupValues[1]
                val type = tag(blk, "serviceType") ?: continue
                if (!type.contains("AVTransport", true)) continue
                val ctrl = tag(blk, "controlURL") ?: continue
                try {
                    val abs = URL(URL(loc), ctrl).toString()
                    val host = URL(loc).host
                    if (out.none { it.controlUrl == abs }) out.add(Renderer(name, host, abs, type))
                } catch (e: Exception) { }
            }
        }
        return out
    }

    private fun tag(x: String, t: String): String? =
        Regex("<$t>(.*?)</$t>", RegexOption.DOT_MATCHES_ALL).find(x)?.groupValues?.get(1)?.trim()

    private fun httpGet(u: String): String? {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL(u).openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 2500
            cn.readTimeout = 2500
            cn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) { null } finally { try { c?.disconnect() } catch (e: Exception) { } }
    }

    // ───── الإرسال (UPnP AVTransport) ─────

    private fun sendItem(item: Item) {
        if (renderers.isEmpty()) { setStatus("اختر جهاز عرض أولاً (زر البحث)."); return }
        val r = renderers[selected.coerceIn(0, renderers.size - 1)]
        setStatus("جارٍ إرسال ${item.name} إلى ${r.label}…")
        thread {
            val local = try {
                DatagramSocket().use { s -> s.connect(InetAddress.getByName(r.host), 9); s.localAddress.hostAddress }
            } catch (e: Exception) { null }
            if (local == null) { setStatus("تعذّر تحديد عنوان الهاتف على الشبكة."); return@thread }
            val url = "http://$local:${server.port}/m/${item.id}"
            val cls = if (item.mime.startsWith("video")) "object.item.videoItem" else "object.item.imageItem.photo"
            val didl = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
                "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
                "<item id=\"${item.id}\" parentID=\"0\" restricted=\"1\"><dc:title>${esc(item.name)}</dc:title>" +
                "<upnp:class>$cls</upnp:class><res protocolInfo=\"http-get:*:${item.mime}:*\">${esc(url)}</res></item></DIDL-Lite>"
            val c1 = soap(r, "SetAVTransportURI",
                "<InstanceID>0</InstanceID><CurrentURI>${esc(url)}</CurrentURI><CurrentURIMetaData>${esc(didl)}</CurrentURIMetaData>")
            val c2 = if (c1 in 200..299) soap(r, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>") else -1
            setStatus(
                if (c1 in 200..299 && c2 in 200..299) "تم الإرسال: ${item.name}"
                else "فشل الإرسال (SetURI=$c1 ، Play=$c2). الجهاز قد لا يدعم هذا النوع من الملفات."
            )
        }
    }

    private fun stopRender() {
        if (renderers.isEmpty()) return
        val r = renderers[selected.coerceIn(0, renderers.size - 1)]
        thread {
            val c = soap(r, "Stop", "<InstanceID>0</InstanceID>")
            setStatus(if (c in 200..299) "تم إيقاف العرض" else "تعذّر الإيقاف ($c)")
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    private fun soap(r: Renderer, action: String, args: String): Int {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL(r.controlUrl).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = "POST"
            cn.doOutput = true
            cn.connectTimeout = 4000
            cn.readTimeout = 8000
            cn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            cn.setRequestProperty("SOAPACTION", "\"${r.serviceType}#$action\"")
            val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
                "<u:$action xmlns:u=\"${r.serviceType}\">$args</u:$action></s:Body></s:Envelope>"
            cn.outputStream.use { o -> o.write(body.toByteArray(Charsets.UTF_8)) }
            cn.responseCode
        } catch (e: Exception) { -1 } finally { try { c?.disconnect() } catch (e: Exception) { } }
    }
}

/** خادم HTTP مصغّر يقدّم الملفات المختارة (مع Range للفيديو). */
class MiniServer(private val ctx: Context) {
    val items = ConcurrentHashMap<Int, Pair<Uri, String>>()
    @Volatile var port = 0
    private var ss: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start() {
        if (ss != null) return
        val s = ServerSocket(0)
        ss = s
        port = s.localPort
        pool.execute {
            while (!s.isClosed) {
                try {
                    val c = s.accept()
                    pool.execute { handle(c) }
                } catch (e: Exception) { break }
            }
        }
    }

    fun stop() {
        try { ss?.close() } catch (e: Exception) { }
        pool.shutdownNow()
    }

    private fun notFound(out: BufferedOutputStream) {
        out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun handle(s: Socket) {
        try {
            s.soTimeout = 20000
            val rd = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val req = rd.readLine() ?: return
            val parts = req.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            var range: String? = null
            while (true) {
                val l = rd.readLine() ?: break
                if (l.isEmpty()) break
                if (l.lowercase().startsWith("range:")) range = l.substring(6).trim()
            }
            val out = BufferedOutputStream(s.getOutputStream())
            val id = Regex("/m/(\\d+)").find(parts[1])?.groupValues?.get(1)?.toIntOrNull()
            val entry = if (id != null) items[id] else null
            if (entry == null) { notFound(out); return }
            val afd = ctx.contentResolver.openAssetFileDescriptor(entry.first, "r")
            if (afd == null) { notFound(out); return }
            afd.use { fd ->
                var total = fd.length
                if (total < 0) total = fd.parcelFileDescriptor.statSize
                var start = 0L
                var end = total - 1
                var partial = false
                val rm = if (range != null) Regex("bytes=(\\d*)-(\\d*)").find(range!!) else null
                if (rm != null) {
                    val a = rm.groupValues[1]
                    val b2 = rm.groupValues[2]
                    if (a.isNotEmpty()) {
                        start = a.toLong()
                        if (b2.isNotEmpty()) end = minOf(b2.toLong(), total - 1)
                    } else if (b2.isNotEmpty()) {
                        start = maxOf(0L, total - b2.toLong())
                    }
                    partial = true
                }
                if (start > end) { start = 0; end = total - 1; partial = false }
                val len = end - start + 1
                val hdr = StringBuilder()
                hdr.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                hdr.append("Content-Type: ${entry.second}\r\n")
                hdr.append("Content-Length: $len\r\n")
                hdr.append("Accept-Ranges: bytes\r\n")
                if (partial) hdr.append("Content-Range: bytes $start-$end/$total\r\n")
                hdr.append("transferMode.dlna.org: Streaming\r\n")
                hdr.append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n")
                hdr.append("Connection: close\r\n\r\n")
                out.write(hdr.toString().toByteArray(Charsets.ISO_8859_1))
                if (method != "HEAD") {
                    val ins = fd.createInputStream()
                    var left = start
                    while (left > 0) {
                        val n = ins.skip(left)
                        if (n <= 0) break
                        left -= n
                    }
                    val buf = ByteArray(64 * 1024)
                    var remain = len
                    while (remain > 0) {
                        val n = ins.read(buf, 0, minOf(buf.size.toLong(), remain).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n)
                        remain -= n
                    }
                }
                out.flush()
            }
        } catch (e: Exception) {
        } finally {
            try { s.close() } catch (e: Exception) { }
        }
    }
}
