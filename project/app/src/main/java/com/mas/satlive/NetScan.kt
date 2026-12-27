package com.mas.satlive

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/** نتيجة طلب HTTP خفيف: الحالة والنوع وأول بايتات عشان نصنّف الرد. */
data class HttpOut(
    val url: String,
    val status: Int,
    val type: String,
    val server: String,
    val location: String,
    val body: String,
    val ms: Long,
    val kind: String
)

/**
 * أدوات المسح على مراحل: منافذ، طلبات HTTP قصيرة، تصنيف البث (TS/HLS)، RTSP، RTMP، وبانر ADB.
 * كل شيء بمهل قصيرة وقفل فوري للاتصال — الرسيفر سيرفر بخيط واحد وأي بث مفتوح بيوقف الباقي.
 */
object NetScan {

    /** منافذ شائعة على الرسيفرات وأجهزة الأندرويد والشاشات الذكية. */
    val PORTS: List<Pair<Int, String>> = listOf(
        80 to "HTTP",
        443 to "HTTPS",
        554 to "RTSP (ومنه SAT>IP القياسي)",
        1234 to "بث/تحكم",
        1935 to "RTMP",
        3000 to "LG webOS",
        3001 to "LG webOS",
        5000 to "DLNA/ويب",
        5001 to "DLNA/ويب",
        5555 to "ADB (أندرويد)",
        6466 to "ريموت Android TV v1",
        6467 to "ريموت Android TV v2",
        7000 to "AirPlay",
        7001 to "AirPlay",
        8000 to "HTTP بديل",
        8001 to "Enigma2 / Samsung",
        8002 to "Samsung",
        8008 to "Chromecast",
        8009 to "Cast (Google TV)",
        8060 to "Roku",
        8080 to "HTTP بديل",
        8081 to "HTTP بديل",
        8200 to "DLNA",
        8443 to "HTTPS بديل",
        8554 to "RTSP بديل",
        8888 to "HTTP بديل",
        9000 to "HTTP/تحكم",
        9090 to "webOS/تحكم",
        9197 to "LG تحكم",
        9890 to "Availink (واجهة JSON)",
        9891 to "Availink (بث HTTP-TS)",
        20000 to "GX6605 تحكم",
        32400 to "Plex",
        49000 to "تحكم/ويب",
        12345 to "HTTP/تحكم"
    )

    /** مسارات تعريف الجهاز (مش بث). */
    val ID_PATHS = listOf(
        "/", "/device_desc.xml", "/description.xml", "/rootDesc.xml", "/status",
        "/json/system/version", "/api/system/version", "/api/channel/webversion",
        "/web/about", "/cgi-bin/status", "/info", "/api/info"
    )

    /** مسارات البث الشائعة على الرسيفرات. */
    val STREAM_PATHS = listOf(
        "/live", "/live/", "/live/1", "/live/0", "/stream", "/1.ts", "/tv.ts", "/mpegts",
        "/hls/live.m3u8", "/playlist.m3u8", "/live.m3u8", "/tv.m3u8", "/index.m3u8"
    )

    fun portOpen(ip: String, port: Int, timeoutMs: Int = 400): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
        true
    } catch (e: Exception) {
        false
    }

    /** فحص منافذ جهاز واحد بتزامن محدود. */
    fun scanPorts(ip: String, onOpen: (Int, String) -> Unit, onProgress: (Int, Int) -> Unit, done: () -> Unit) {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        val total = PORTS.size
        val n = java.util.concurrent.atomic.AtomicInteger(0)
        for ((port, label) in PORTS) {
            pool.execute {
                if (portOpen(ip, port)) onOpen(port, label)
                onProgress(n.incrementAndGet(), total)
            }
        }
        pool.shutdown()
        try { pool.awaitTermination(20, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { }
        done()
    }

    /** طلب HTTP قصير: نقرأ أول ٤ كيلو ونقفل على طول. */
    fun http(ip: String, port: Int, path: String, timeoutMs: Int = 2500, tls: Boolean = false): HttpOut {
        val scheme = if (tls || port == 443 || port == 8443) "https" else "http"
        val url = "$scheme://$ip:$port" + (if (path.startsWith("/")) path else "/$path")
        var c: HttpURLConnection? = null
        val t0 = System.currentTimeMillis()
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = timeoutMs
            cn.readTimeout = timeoutMs
            cn.instanceFollowRedirects = false
            cn.setRequestProperty("User-Agent", "SatLiveMas/1.4.9")
            cn.setRequestProperty("Connection", "close")
            // شهادات ذاتية على أجهزة الشاشات: نقبلها للمسح فقط
            if (cn is javax.net.ssl.HttpsURLConnection) {
                try {
                    cn.sslSocketFactory = trustAll()
                    cn.setHostnameVerifier { _, _ -> true }
                } catch (e: Exception) { }
            }
            val status = cn.responseCode
            val type = (cn.contentType ?: "").substringBefore(';')
            val stream = try { if (status < 400) cn.inputStream else cn.errorStream } catch (e: Exception) { null }
            val buf = ByteArray(4096)
            var got = 0
            try { if (stream != null) got = stream.read(buf) } catch (e: Exception) { }
            try { stream?.close() } catch (e: Exception) { }
            try { cn.disconnect() } catch (e: Exception) { }
            val body = if (got > 0) text(buf, got) else ""
            HttpOut(url, status, type, cn.getHeaderField("Server") ?: "", cn.getHeaderField("Location") ?: "",
                body, System.currentTimeMillis() - t0, kind(buf, got, type, body))
        } catch (e: Exception) {
            HttpOut(url, -1, "", "", "", e.javaClass.simpleName + ": " + (e.message ?: ""), System.currentTimeMillis() - t0, "لا رد")
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    /** طلب POST قصير بنفس أسلوب http — لفحص «الإرسال والاستجابة». */
    fun httpPost(ip: String, port: Int, path: String, form: String, timeoutMs: Int = 2500): HttpOut {
        val scheme = if (port == 443 || port == 8443) "https" else "http"
        val url = "$scheme://$ip:$port" + (if (path.startsWith("/")) path else "/$path")
        var c: HttpURLConnection? = null
        val t0 = System.currentTimeMillis()
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = "POST"
            cn.connectTimeout = timeoutMs
            cn.readTimeout = timeoutMs
            cn.instanceFollowRedirects = false
            cn.doOutput = true
            cn.setRequestProperty("User-Agent", "SatLiveMas/1.4.11")
            cn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            cn.setRequestProperty("Connection", "close")
            if (cn is javax.net.ssl.HttpsURLConnection) {
                try {
                    cn.sslSocketFactory = trustAll()
                    cn.setHostnameVerifier { _, _ -> true }
                } catch (e: Exception) { }
            }
            cn.outputStream.use { it.write(form.toByteArray()) }
            val status = cn.responseCode
            val type = (cn.contentType ?: "").substringBefore(';')
            val stream = try { if (status < 400) cn.inputStream else cn.errorStream } catch (e: Exception) { null }
            val buf = ByteArray(4096)
            var got = 0
            try { if (stream != null) got = stream.read(buf) } catch (e: Exception) { }
            try { stream?.close() } catch (e: Exception) { }
            try { cn.disconnect() } catch (e: Exception) { }
            val body = if (got > 0) text(buf, got) else ""
            HttpOut(url, status, type, cn.getHeaderField("Server") ?: "", cn.getHeaderField("Location") ?: "",
                body, System.currentTimeMillis() - t0, kind(buf, got, type, body))
        } catch (e: Exception) {
            HttpOut(url, -1, "", "", "", e.javaClass.simpleName + ": " + (e.message ?: ""), System.currentTimeMillis() - t0, "لا رد")
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    private fun trustAll(): javax.net.ssl.SSLSocketFactory {
        val tm = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) { }
            override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) { }
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        val ctx = javax.net.ssl.SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<javax.net.ssl.TrustManager>(tm), null)
        return ctx.socketFactory
    }

    private fun text(b: ByteArray, n: Int): String {
        val printable = b.take(n).count { it.toInt() in 9..126 || it.toInt() < 0 }
        if (printable < n / 2) return "بيانات غير نصية ($n بايت)"
        val s = String(b, 0, n, Charsets.UTF_8).replace(Regex("\\s+"), " ").trim()
        return if (s.length > 200) s.take(200) + "…" else s
    }

    /** تصنيف أول بايتات الرد: TS، HLS، JSON، HTML، أو غيره. */
    fun kind(b: ByteArray, n: Int, type: String, body: String): String {
        if (n <= 0) return "فاضي"
        val t = type.lowercase()
        if (body.startsWith("#EXTM3U") || body.contains("#EXT-X-") || t.contains("mpegurl")) return "HLS"
        if (t.contains("mp2t")) return "TS"
        var sync = -1
        for (i in 0 until minOf(n, 400)) {
            if ((b[i].toInt() and 0xFF) == 0x47 && i + 188 < n && (b[i + 188].toInt() and 0xFF) == 0x47) {
                sync = i
                break
            }
        }
        if (sync >= 0) return "TS"
        val head = body.trimStart()
        if (head.startsWith("{")) return "JSON"
        if (head.startsWith("<")) return "HTML/XML"
        return "نص"
    }

    /** RTSP حقيقي على TCP: OPTIONS أو DESCRIBE، وقراءة سطر الحالة. */
    fun rtsp(ip: String, port: Int, path: String, method: String = "DESCRIBE"): String {
        val p = if (path.startsWith("/")) path else "/$path"
        var s: Socket? = null
        return try {
            val sock = Socket()
            s = sock
            sock.connect(InetSocketAddress(ip, port), 2000)
            sock.soTimeout = 2500
            val url = "rtsp://$ip:$port$p"
            val req = if (method == "OPTIONS") {
                "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: SatLiveMas/1.4.9\r\n\r\n"
            } else {
                "DESCRIBE $url RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: SatLiveMas/1.4.9\r\nAccept: application/sdp\r\n\r\n"
            }
            sock.getOutputStream().apply { write(req.toByteArray()); flush() }
            val buf = ByteArray(4096)
            val n = try { sock.getInputStream().read(buf) } catch (e: Exception) { -1 }
            if (n <= 0) "لا يوجد رد"
            else {
                val txt = String(buf, 0, n, Charsets.ISO_8859_1)
                val first = txt.lineSequence().firstOrNull()?.trim() ?: ""
                val codec = Regex("a=rtpmap:\\d+\\s+([A-Za-z0-9\\-]+)/").findAll(txt).map { it.groupValues[1] }.distinct().toList()
                val media = Regex("(?m)^m=(\\w+)").findAll(txt).map { it.groupValues[1] }.distinct().toList()
                buildString {
                    append(if (first.isBlank()) "رد غير مفهوم" else first.removePrefix("RTSP/1.0 ").trim())
                    if (media.isNotEmpty()) append(" • ").append(media.joinToString(","))
                    if (codec.isNotEmpty()) append(" • ").append(codec.joinToString(","))
                }
            }
        } catch (e: Exception) {
            e.javaClass.simpleName + ": " + (e.message ?: "")
        } finally {
            try { s?.close() } catch (e: Exception) { }
        }
    }

    /** علامات SAT>IP القياسي في وصف الجهاز (UPnP). */
    val SATIP_MARKERS = listOf("X_SATIPCAP", "SAT>IP", "satip")

    fun looksLikeSatIp(text: String): Boolean = SATIP_MARKERS.any { text.contains(it, true) }

    /**
     * SAT>IP القياسي مش HTTP-TS: تحكم RTSP بمعاملات الموالف (src/freq/pol/msys/sr/pids)
     * والبث بيرجع RTP/UDP. هنا بنجرّب DESCRIBE بطلب SAT>IP ونشوف هل بيرد 200 بـSDP.
     */
    fun satipDescribe(ip: String, port: Int = 554): String {
        val query = "/?src=1&freq=12545&pol=h&ro=0.35&msys=dvbs2&mtype=8psk&plts=off&sr=27500&fec=34&pids=0"
        var sock: Socket? = null
        return try {
            val s = Socket()
            sock = s
            s.connect(InetSocketAddress(ip, port), 2000)
            s.soTimeout = 2500
            val url = "rtsp://$ip:$port$query"
            val req = "DESCRIBE $url RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: SatLiveMas/1.4.12\r\nAccept: application/sdp\r\n\r\n"
            s.getOutputStream().apply { write(req.toByteArray()); flush() }
            val buf = ByteArray(4096)
            val n = try { s.getInputStream().read(buf) } catch (e: Exception) { -1 }
            if (n <= 0) "لا يوجد رد"
            else {
                val txt = String(buf, 0, n, Charsets.ISO_8859_1)
                val first = txt.lineSequence().firstOrNull()?.trim() ?: ""
                val hasSdp = txt.contains("m=video") || txt.contains("a=control")
                buildString {
                    append(if (first.isBlank()) "رد غير مفهوم" else first.removePrefix("RTSP/1.0 ").trim())
                    if (hasSdp) append(" • SDP موجود")
                }
            }
        } catch (e: Exception) {
            e.javaClass.simpleName + ": " + (e.message ?: "")
        } finally {
            try { sock?.close() } catch (e: Exception) { }
        }
    }

    /** RTMP: مصافحة أولية (C0+C1) وننتظر S0/S1. */
    fun rtmp(ip: String, port: Int): Boolean = try {
        Socket().use { sock ->
            sock.connect(InetSocketAddress(ip, port), 2000)
            sock.soTimeout = 2000
            val c = ByteArray(1537)
            c[0] = 3
            sock.getOutputStream().apply { write(c); flush() }
            val buf = ByteArray(16)
            val n = try { sock.getInputStream().read(buf) } catch (e: Exception) { -1 }
            n > 0 && (buf[0].toInt() and 0xFF) == 3
        }
    } catch (e: Exception) {
        false
    }

    /** بانر أول بايتات من منفذ خام (ADB وغيره). */
    fun banner(ip: String, port: Int, timeoutMs: Int = 1800): String = try {
        Socket().use { sock ->
            sock.connect(InetSocketAddress(ip, port), timeoutMs)
            sock.soTimeout = timeoutMs
            val buf = ByteArray(64)
            val n = try { sock.getInputStream().read(buf) } catch (e: Exception) { -1 }
            if (n <= 0) "" else String(buf, 0, n, Charsets.ISO_8859_1).replace(Regex("[^\\x20-\\x7E]"), "").trim()
        }
    } catch (e: Exception) {
        ""
    }
}
