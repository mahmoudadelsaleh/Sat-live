package com.mas.satlive.probe

import android.content.Context
import android.net.wifi.WifiManager
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class Host(val ip: String, val source: String, val server: String = "")

data class PortHit(val ip: String, val port: Int)

data class HttpProbe(
    val url: String,
    val method: String,
    val status: Int,
    val type: String,
    val first: String,
    val body: String,
    val ms: Long,
    val ok: Boolean,
    val server: String = "",
    val location: String = "",
    val needsLogin: Boolean = false
) {
    fun line(): String = (if (ok) "✅ " else "❌ ") + method + " " + url + " → " + status +
        (if (type.isNotBlank()) " • " + type else "") + " • " + ms + "ms"
}

data class StreamProbe(val url: String, val kind: String, val ok: Boolean, val detail: String) {
    fun line(): String = (if (ok) "✅ " else "❌ ") + kind + " • " + url + " — " + detail
}

/** كل الفحص هنا: اكتشاف، منافذ، مسارات API، بث، ولقطة شاشة. كل شيء محدود بمهلة وإلغاء. */
object Net {

    val SCAN_PORTS = intArrayOf(80, 8080, 8081, 8001, 9890, 554, 1234, 20000, 6466, 6467, 22, 23, 9090, 49000)

    /** مسارات عائلة Sat2IP/Availink على رسيفر SP1506 — تُفحص بعد الدخول. */
    val RECEIVER_PATHS = listOf(
        // النظام
        "/json/system/version", "/json/system/info", "/json/system/status",
        "/api/system/version", "/api/system/info", "/api/channel/webversion",
        // القنوات
        "/json/channel/current",
        "/json/channel/listrange?start=0&end=4",
        "/json/channel/listrange?start=0&end=4&service=1",
        "/json/channel/listrange?start=0&end=4&service=2",
        "/json/channel/listrange?start=0&end=4&service=0",
        "/json/channel/listrange?start=0&end=4&type=1",
        "/json/channel/listrange?start=0&end=4&type=2",
        "/json/channel/listrange?start=0&end=4&is_radio=1",
        "/json/channel/list/num", "/json/channel/list", "/json/channel/listradio",
        "/json/channel/radio/list", "/json/channel/list/radio",
        "/api/channel/servicenum?operate=getservice_num",
        "/api/channel/servicenum?operate=getservice_list",
        "/api/channel/servicenum?operate=getradio_num",
        "/api/channel/switch", "/api/channel/handle/switch", "/api/channel/check/switch",
        // الترددات والأقمار
        "/json/tuner/status", "/json/tuner/list", "/json/tuner/info",
        "/json/transponder/status", "/json/transponder/list",
        "/json/satellite/list", "/json/sat/list", "/json/subs",
        // الإشارة والجودة
        "/json/signal", "/json/tuner/signal", "/json/signal/status", "/json/signal/quality",
        "/json/quality", "/json/tuner/quality", "/json/lock/status", "/api/tuner/signal",
        // اللقطة
        "/json/screenshot", "/snapshot.jpg", "/capture", "/json/snapshot",
        "/screenshot.png", "/screen.jpg", "/image.jpg",
        // EPG والتسجيل
        "/json/epg/list", "/json/epg/current", "/json/epg",
        "/json/record/list", "/json/recording/list", "/json/record/status", "/json/pvr/list",
        // الصوت
        "/json/volume", "/json/volume/get", "/json/audio/volume", "/json/mute", "/api/volume",
        // الريموت والصفحات
        "/api/ir/power", "/api/ir/info", "/api/ir/tv_radio",
        "/device_desc.xml", "/", "/Index.htm", "/m/Login.htm", "/status"
    )

    /** مسارات خفيفة للأجهزة اللي مش رسيفر (راوتر/كاميرا/غير معروف). */
    val LIGHT_PATHS = listOf("/", "/device_desc.xml", "/status", "/login", "/web/about")

    /** أشكال روابط البث اللي بنجرّبها، ومنها روابط من غير رقم قناة. */
    fun streamUrls(ip: String, port: Int): List<Pair<String, String>> = listOf(
        "http://$ip:$port/live/0" to "HTTP-TS /live/0",
        "http://$ip:$port/live/1" to "HTTP-TS /live/1",
        "http://$ip:$port/live/" to "HTTP-TS /live/ (بدون رقم)",
        "http://$ip:$port/stream" to "HTTP-TS /stream",
        "http://$ip:$port/1.ts" to "HTTP-TS /1.ts",
        "http://$ip:$port/hls/live.m3u8" to "HLS /hls/live.m3u8",
        "http://$ip:$port/playlist.m3u8" to "HLS /playlist.m3u8",
        "http://$ip:$port/live.m3u8" to "HLS /live.m3u8",
        "http://$ip:$port/" to "HTTP الجذر",
        "rtsp://$ip:554/" to "RTSP DESCRIBE /",
        "rtsp://$ip:554/stream" to "RTSP DESCRIBE /stream",
        "rtsp://$ip:554/live" to "RTSP DESCRIBE /live"
    )

    fun snapshotPaths(): List<String> = listOf(
        "/json/screenshot", "/snapshot.jpg", "/capture", "/json/snapshot", "/image.jpg", "/screen.jpg", "/screenshot.png"
    )

    // ───── الاكتشاف ─────

    private fun multicastLock(ctx: Context): WifiManager.MulticastLock? = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wm.createMulticastLock("satlive-probe").apply {
            setReferenceCounted(false)
            acquire()
        }
    } catch (e: Exception) {
        null
    }

    fun ssdp(ctx: Context, cancel: () -> Boolean, onHost: (Host) -> Unit) {
        val lock = multicastLock(ctx)
        var sock: DatagramSocket? = null
        try {
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 500
            for (st in listOf("ssdp:all", "upnp:rootdevice")) {
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n").toByteArray()
                repeat(2) {
                    try {
                        s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900))
                    } catch (e: Exception) { }
                }
            }
            val end = System.currentTimeMillis() + 2600
            val buf = ByteArray(4096)
            val loc = Regex("(?i)location:\\s*http://([^:/\\s]+):(\\d+)")
            val srv = Regex("(?i)server:\\s*(.+)")
            val seen = HashSet<String>()
            while (System.currentTimeMillis() < end && !cancel()) {
                val pk = DatagramPacket(buf, buf.size)
                try {
                    s.receive(pk)
                } catch (e: Exception) {
                    continue
                }
                val txt = String(pk.data, 0, pk.length, Charsets.ISO_8859_1)
                val m = loc.find(txt) ?: continue
                val ip = m.groupValues[1]
                if (!seen.add(ip)) continue
                val server = srv.find(txt)?.groupValues?.get(1)?.trim() ?: ""
                onHost(Host(ip, "SSDP", server))
            }
        } catch (e: Exception) {
        } finally {
            try { sock?.close() } catch (e: Exception) { }
            try { lock?.release() } catch (e: Exception) { }
        }
    }

    fun mdns(ctx: Context, cancel: () -> Boolean, onHost: (Host) -> Unit) {
        val lock = multicastLock(ctx)
        var sock: DatagramSocket? = null
        try {
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 500
            val q = buildQuery(listOf("_http._tcp.local", "_satip._tcp.local", "_rtsp._tcp.local", "_airplay._tcp.local"))
            repeat(2) {
                try {
                    s.send(DatagramPacket(q, q.size, InetAddress.getByName("224.0.0.251"), 5353))
                } catch (e: Exception) { }
            }
            val end = System.currentTimeMillis() + 2000
            val buf = ByteArray(2048)
            val seen = HashSet<String>()
            while (System.currentTimeMillis() < end && !cancel()) {
                val pk = DatagramPacket(buf, buf.size)
                try {
                    s.receive(pk)
                } catch (e: Exception) {
                    continue
                }
                val ip = pk.address?.hostAddress ?: continue
                if (!ip.startsWith("192.168.") && !ip.startsWith("10.") && !ip.startsWith("172.")) continue
                if (seen.add(ip)) onHost(Host(ip, "mDNS"))
            }
        } catch (e: Exception) {
        } finally {
            try { sock?.close() } catch (e: Exception) { }
            try { lock?.release() } catch (e: Exception) { }
        }
    }

    private fun buildQuery(names: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (n in names) {
            for (part in n.split(".")) {
                if (part.isEmpty()) continue
                val b = part.toByteArray(Charsets.US_ASCII)
                out.write(b.size)
                out.write(b)
            }
            out.write(0)
            out.write(byteArrayOf(0, 12, 0, 1))
        }
        return out.toByteArray()
    }

    fun localSubnets(): List<String> {
        val out = LinkedHashSet<String>()
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en != null && en.hasMoreElements()) {
                val ni = en.nextElement()
                val n = ni.name.lowercase()
                if (!ni.isUp || ni.isLoopback || n.startsWith("rmnet") || n.startsWith("tun") || n.startsWith("dummy")) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && a.isSiteLocalAddress) out.add((a.hostAddress ?: continue).substringBeforeLast('.'))
                }
            }
        } catch (e: Exception) { }
        return out.toList()
    }

    /** فحص محدود للشبكة المحلية: /24 كحد أقصى، عدد مسارات محدود، مهلة قصيرة. */
    fun sweep(
        cancel: () -> Boolean,
        onHost: (Host) -> Unit,
        onPort: (PortHit) -> Unit,
        onProgress: (String) -> Unit
    ) {
        val bases = localSubnets().take(2)
        if (bases.isEmpty()) return
        val pool = Executors.newFixedThreadPool(40)
        val counter = AtomicInteger(0)
        for (base in bases) {
            for (h in 1..254) {
                if (cancel()) break
                val ip = "$base.$h"
                pool.execute {
                    if (cancel()) return@execute
                    var alive = false
                    for (p in intArrayOf(9890, 80, 8080, 554)) {
                        if (cancel()) break
                        if (portOpen(ip, p, 260)) {
                            if (!alive) {
                                alive = true
                                onHost(Host(ip, "فحص الشبكة"))
                            }
                            onPort(PortHit(ip, p))
                        }
                    }
                    val n = counter.incrementAndGet()
                    if (n % 25 == 0) onProgress("فحص الشبكة: $n من ${bases.size * 254}")
                }
            }
        }
        pool.shutdown()
        try { pool.awaitTermination(12, TimeUnit.SECONDS) } catch (e: Exception) { }
    }

    fun portOpen(ip: String, port: Int, timeoutMs: Int = 450): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
        true
    } catch (e: Exception) {
        false
    }

    /** فحص المنافذ المعروفة على مضيف واحد، بتزامن محدود. */
    fun scanPorts(ip: String, cancel: () -> Boolean, onPort: (PortHit) -> Unit) {
        val pool = Executors.newFixedThreadPool(6)
        for (p in SCAN_PORTS) {
            pool.execute {
                if (cancel()) return@execute
                if (portOpen(ip, p)) onPort(PortHit(ip, p))
            }
        }
        pool.shutdown()
        try { pool.awaitTermination(8, TimeUnit.SECONDS) } catch (e: Exception) { }
    }

    // ───── مسارات الـAPI ─────

    fun httpProbe(url: String, method: String, cancel: () -> Boolean): HttpProbe {
        var c: HttpURLConnection? = null
        val t0 = System.currentTimeMillis()
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = method
            cn.connectTimeout = 2500
            cn.readTimeout = 4000
            cn.instanceFollowRedirects = false
            cn.setRequestProperty("User-Agent", "SatLiveProbe/1.0")
            if (method == "POST") {
                cn.doOutput = true
                cn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                cn.outputStream.use { it.write(ByteArray(0)) }
            }
            val status = cn.responseCode
            val type = (cn.contentType ?: "").substringBefore(';')
            val stream = if (status < 400) cn.inputStream else cn.errorStream
            val buf = ByteArray(4096)
            var n = 0
            try {
                if (stream != null) n = stream.read(buf)
            } catch (e: Exception) { }
            try { stream?.close() } catch (e: Exception) { }
            val first = if (n > 0) bytesHex(buf, minOf(n, 12)) else ""
            val body = if (n > 0) excerpt(buf, n) else ""
            val ok = status in 200..399
            HttpProbe(url, method, status, type, first, body, System.currentTimeMillis() - t0, ok && !cancel())
        } catch (e: Exception) {
            HttpProbe(url, method, -1, "", "", e.javaClass.simpleName + ": " + (e.message ?: ""), System.currentTimeMillis() - t0, false)
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    private fun bytesHex(b: ByteArray, n: Int): String {
        val sb = StringBuilder()
        for (i in 0 until n) {
            val v = b[i].toInt() and 0xFF
            sb.append(Integer.toHexString(v).padStart(2, '0')).append(' ')
        }
        return sb.toString().trim()
    }

    /** نص مقروء من أول البايتات: JSON كما هو، أو نص HTML مختصر، أو ترميز غير نصي. */
    private fun excerpt(b: ByteArray, n: Int): String {
        val printable = b.take(n).count { it.toInt() in 9..126 || it.toInt() in -128..-1 }
        if (printable < n / 2) return "بيانات غير نصية (" + n + " بايت)"
        val s = String(b, 0, n, Charsets.UTF_8).replace(Regex("\\s+"), " ").trim()
        return if (s.length > 220) s.take(220) + "…" else s
    }

    // ───── البث ─────

    fun streamProbe(url: String, cancel: () -> Boolean): StreamProbe {
        if (url.startsWith("rtsp", true)) return rtspProbe(url, cancel)
        var c: HttpURLConnection? = null
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 2500
            cn.readTimeout = 4000
            cn.instanceFollowRedirects = true
            cn.setRequestProperty("User-Agent", "SatLiveProbe/1.0")
            val status = cn.responseCode
            if (status == 401 || status == 403) return StreamProbe(url, "يحتاج يوزر/باسورد", false, "HTTP $status")
            if (status !in 200..399) return StreamProbe(url, "خطأ", false, "HTTP $status")
            val ct = (cn.contentType ?: "").lowercase()
            val buf = ByteArray(4096)
            var n = 0
            try {
                val ins = cn.inputStream
                n = ins.read(buf)
                ins.close()
            } catch (e: Exception) { }
            if (n <= 0) return StreamProbe(url, "فاضي", false, "لم تصل بيانات")
            val b0 = buf[0].toInt() and 0xFF
            val b1 = if (n > 1) buf[1].toInt() and 0xFF else -1
            var ts = 0
            var i = 0
            while (i + 188 < n) {
                if ((buf[i].toInt() and 0xFF) == 0x47 && (buf[i + 188].toInt() and 0xFF) == 0x47) {
                    ts++
                    if (ts >= 2) break
                }
                i++
            }
            val head = String(buf, 0, minOf(n, 400), Charsets.ISO_8859_1)
            when {
                head.startsWith("#EXTM3U") || head.contains("#EXT-X-") || ct.contains("mpegurl") ->
                    StreamProbe(url, "HLS", true, "قائمة تشغيل m3u8")
                ts >= 2 || ct.contains("mp2t") -> StreamProbe(url, "MPEG-TS", true, "تزامن 0x47 كل 188 بايت")
                b0 == 0xFF && b1 == 0xD8 -> StreamProbe(url, "JPEG", true, "صورة JPEG (ممكن تكون لقطة!)")
                head.trimStart().startsWith("{") || head.trimStart().startsWith("<") ->
                    StreamProbe(url, "نص (JSON/HTML)", false, "رد نصي وليس بث: " + head.take(80).replace(Regex("\\s+"), " "))
                else -> StreamProbe(url, "غير معروف", false, "أول بايت: $b0 • النوع: " + ct.ifBlank { "—" })
            }
        } catch (e: Exception) {
            StreamProbe(url, "خطأ", false, e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    /** RTSP DESCRIBE: نقرأ سطر الحالة والنوع فقط. UDP/RTP مش ممكن فحصه بطلب. */
    private fun rtspProbe(url: String, cancel: () -> Boolean): StreamProbe {
        var s: Socket? = null
        return try {
            val uri = URL(url)
            val sock = Socket()
            s = sock
            sock.connect(InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 554), 2500)
            sock.soTimeout = 3500
            val out = DataOutputStream(sock.getOutputStream())
            val req = "DESCRIBE $url RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: SatLiveProbe/1.0\r\nAccept: application/sdp\r\n\r\n"
            out.write(req.toByteArray())
            out.flush()
            val buf = ByteArray(2048)
            val n = try { sock.getInputStream().read(buf) } catch (e: Exception) { -1 }
            if (n <= 0) return StreamProbe(url, "RTSP", false, "لا يوجد رد")
            val txt = String(buf, 0, n, Charsets.ISO_8859_1)
            val firstLine = txt.lineSequence().firstOrNull() ?: ""
            val ok = firstLine.contains("200")
            StreamProbe(url, "RTSP", ok, firstLine.trim())
        } catch (e: Exception) {
            StreamProbe(url, "RTSP", false, e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try { s?.close() } catch (e: Exception) { }
        }
    }

    fun ipOf(url: String): String = try {
        URL(url).host
    } catch (e: Exception) {
        ""
    }
}
