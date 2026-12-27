package com.mas.satlive.probe

import android.content.Context
import android.util.Base64
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/** جلسة لكل جهاز: كوكيز + تسجيل دخول، وكل الطلبات بعد كده بتستخدم نفس الجلسة. */
class Session(val host: String, var port: Int) {
    private val cookies = LinkedHashMap<String, String>()
    var loggedIn = false
        private set
    var loginNote = ""

    private fun absorb(c: HttpURLConnection) {
        val hs = c.headerFields["Set-Cookie"] ?: return
        for (h in hs) {
            val kv = h.substringBefore(';')
            val k = kv.substringBefore('=').trim()
            val v = kv.substringAfter('=', "").trim()
            if (k.isNotEmpty()) cookies[k] = v
        }
    }

    private fun cookieHeader(): String = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun base(): String = "http://$host:$port"

    fun fetch(
        path: String,
        method: String = "GET",
        form: Map<String, String>? = null,
        follow: Boolean = true,
        basic: Boolean = false,
        user: String = "",
        pass: String = "",
        timeoutMs: Int = 4000
    ): HttpProbe {
        var c: HttpURLConnection? = null
        val t0 = System.currentTimeMillis()
        val url = if (path.startsWith("http")) path else base() + (if (path.startsWith("/")) path else "/$path")
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = method
            cn.connectTimeout = 2500
            cn.readTimeout = timeoutMs
            cn.instanceFollowRedirects = follow
            cn.setRequestProperty("User-Agent", "SatLiveProbe/1.2")
            val ck = cookieHeader()
            if (ck.isNotEmpty()) cn.setRequestProperty("Cookie", ck)
            if (basic) {
                cn.setRequestProperty("Authorization", "Basic " + Base64.encodeToString("$user:$pass".toByteArray(), Base64.NO_WRAP))
            }
            if (method == "POST") {
                cn.doOutput = true
                cn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                val body = (form ?: emptyMap()).entries.joinToString("&") {
                    java.net.URLEncoder.encode(it.key, "UTF-8") + "=" + java.net.URLEncoder.encode(it.value, "UTF-8")
                }
                cn.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = cn.responseCode
            absorb(cn)
            val server = cn.getHeaderField("Server") ?: ""
            val location = cn.getHeaderField("Location") ?: ""
            val type = (cn.contentType ?: "").substringBefore(';')
            val stream = if (status < 400) cn.inputStream else cn.errorStream
            val buf = ByteArray(4096)
            var n = 0
            try { if (stream != null) n = stream.read(buf) } catch (e: Exception) { }
            try { stream?.close() } catch (e: Exception) { }
            val first = if (n > 0) hex(buf, minOf(n, 10)) else ""
            val body = if (n > 0) text(buf, n) else ""
            val needsLogin = status == 401 || status == 403 ||
                (status in 300..399 && Regex("login|signin|auth", RegexOption.IGNORE_CASE).containsMatchIn(location))
            HttpProbe(url, method, status, type, first, body, System.currentTimeMillis() - t0, status in 200..399, server, location, needsLogin)
        } catch (e: Exception) {
            HttpProbe(url, method, -1, "", "", e.javaClass.simpleName + ": " + (e.message ?: ""), System.currentTimeMillis() - t0, false)
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    /** تسجيل دخول: Availink أولاً، ثم نموذج صفحة الدخول، ثم Basic. */
    fun login(user: String, pass: String, loginPath: String, cancelled: () -> Boolean): Boolean {
        if (user.isBlank()) return false
        val r = fetch("/api/login", "POST", mapOf("UserName" to user, "Password" to pass), follow = false)
        if (r.status in 200..399 && (r.location.contains("Index", true) || r.status == 200)) {
            loggedIn = true
            loginNote = "Availink /api/login → ${r.status}"
            return true
        }
        if (cancelled()) return false
        val page = fetch(loginPath.ifBlank { "/m/Login.htm" }, follow = true)
        val formAction = Regex("(?i)<form[^>]+action=[\"']([^\"']+)[\"']").find(page.body)?.groupValues?.get(1)
        val fields = listOf(
            "username" to "password", "user" to "pass", "UserName" to "Password",
            "name" to "password", "usr" to "pwd", "login" to "password"
        )
        for ((u, p) in fields) {
            if (cancelled()) return false
            val action = formAction ?: loginPath.ifBlank { "/m/Login.htm" }
            val r2 = fetch(action, "POST", mapOf(u to user, p to pass), follow = false)
            val success = r2.status in 200..399 && !r2.needsLogin && r2.status != 302 &&
                (r2.location.contains("index", true) || r2.location.isBlank() || r2.status == 200)
            if (success) {
                loggedIn = true
                loginNote = "نموذج $action ($u/$p) → ${r2.status}"
                return true
            }
        }
        if (cancelled()) return false
        val b = fetch("/", basic = true, user = user, pass = pass, follow = true)
        if (b.status in 200..399 && !b.needsLogin) {
            loggedIn = true
            loginNote = "Basic auth → ${b.status}"
            return true
        }
        loginNote = "كل محاولات الدخول فشلت"
        return false
    }

    private fun hex(b: ByteArray, n: Int): String {
        val sb = StringBuilder()
        for (i in 0 until n) sb.append(Integer.toHexString(b[i].toInt() and 0xFF).padStart(2, '0')).append(' ')
        return sb.toString().trim()
    }

    private fun text(b: ByteArray, n: Int): String {
        val printable = b.take(n).count { it.toInt() in 9..126 || it.toInt() < 0 }
        if (printable < n / 2) return "بيانات غير نصية ($n بايت)"
        val s = String(b, 0, n, Charsets.UTF_8).replace(Regex("\\s+"), " ").trim()
        return if (s.length > 200) s.take(200) + "…" else s
    }
}

data class RtspResult(val url: String, val method: String, val status: Int, val ok: Boolean, val detail: String) {
    fun line(): String = (if (ok) "✅ " else "❌ ") + "RTSP $method " + url + " — " + detail
}

data class Ident(val kind: String, val evidence: String, val needsLogin: Boolean)

object Engine {

    private const val MAX_TOTAL = 700
    private const val MAX_PER_HOST = 90
    private var total = 0
    private var hostBudget = 0

    private val HTTP_PORTS = listOf(80, 8080, 8081, 8001, 9890, 9090, 49000, 1234)

    private fun canProbe(cancelled: () -> Boolean): Boolean = !cancelled() && total < MAX_TOTAL && hostBudget < MAX_PER_HOST

    fun run(
        ctx: Context,
        user: String,
        pass: String,
        loginPath: String,
        log: (String) -> Unit,
        status: (String) -> Unit,
        cancelled: () -> Boolean
    ): Int {
        total = 0
        status("١/٥ اكتشاف الأجهزة: SSDP…")
        log("— ١) الاكتشاف")
        val hosts = LinkedHashMap<String, Host>()
        Net.ssdp(ctx, cancelled) { h ->
            if (hosts.put(h.ip, h) == null) log("✅ SSDP: ${h.ip}" + (if (h.server.isNotBlank()) " • ${h.server}" else ""))
        }
        if (cancelled()) return total
        status("١/٥ اكتشاف الأجهزة: mDNS…")
        Net.mdns(ctx, cancelled) { h ->
            if (hosts.put(h.ip, h) == null) log("✅ mDNS: ${h.ip}")
        }
        if (cancelled()) return total
        status("١/٥ فحص الشبكة المحلية…")
        Net.sweep(cancelled, { h ->
            if (hosts.put(h.ip, h) == null) log("✅ فحص الشبكة: ${h.ip}")
        }, { hit -> log("   منفذ مفتوح ${hit.ip}:${hit.port}") }, { p -> status("١/٥ $p") })
        val subnets = Net.localSubnets()
        log(if (subnets.isEmpty()) "⚠ لا توجد شبكة محلية — تأكد من الواي فاي" else "   الشبكات: " + subnets.joinToString(", "))
        if (hosts.isEmpty()) {
            log("❌ لم يُعثر على أي جهاز. تأكد إن الموبايل على نفس شبكة الرسيفر.")
            return total
        }

        status("٢/٥ تعريف الأجهزة وفحص المنافذ…")
        log("")
        log("— ٢) الأجهزة والمنافذ")
        val targets = hosts.values.take(10)
        val info = LinkedHashMap<String, Triple<List<Int>, Ident, Session>>()
        // الرسيفر أولاً، والكاميرات آخراً
        for (h in targets) {
            if (cancelled()) break
            hostBudget = 0
            status("٢/٥ ${h.ip}: فحص المنافذ…")
            val open = ArrayList<Int>()
            Net.scanPorts(h.ip, cancelled) { hit -> open.add(hit.port) }
            open.sort()
            val httpPort = open.firstOrNull { HTTP_PORTS.contains(it) }
            val session = Session(h.ip, httpPort ?: 80)
            var ident = Ident("غير معروف", "مفيش منفذ HTTP", false)
            if (httpPort != null) {
                status("٢/٥ ${h.ip}: تعريف الجهاز…")
                total++
                ident = identify(session)
            }
            log("— ${h.ip}: ${ident.kind} • ${ident.evidence}")
            log("   المنافذ المفتوحة: " + (if (open.isEmpty()) "لا شيء" else open.joinToString(", ")))
            if (ident.needsLogin) {
                status("٢/٥ ${h.ip}: تسجيل دخول…")
                val ok = session.login(user, pass, loginPath, cancelled)
                log(if (ok) "✅ تسجيل دخول ${h.ip}: ${session.loginNote}" else "❌ ${h.ip} يحتاج تسجيل دخول ولم أنجح: ${session.loginNote}")
            }
            info[h.ip] = Triple(open, ident, session)
        }

        status("٣/٥ فحص مسارات API…")
        log("")
        log("— ٣) مسارات API")
        for ((ip, t) in info) {
            if (cancelled()) break
            val open = t.first
            val ident = t.second
            val session = t.third
            hostBudget = 0
            val receiverLike = ident.kind == "رسيفر" || open.contains(9890)
            if (!receiverLike) {
                log("— $ip: ${ident.kind} — ما فحصناش مسارات الرسيفر (توفير للسقف)")
                continue
            }
            if (open.none { HTTP_PORTS.contains(it) }) {
                log("⚠ $ip: مفيش منفذ HTTP مفتوح")
                continue
            }
            val paths = if (ident.kind == "رسيفر") Net.RECEIVER_PATHS else Net.LIGHT_PATHS
            for (path in paths) {
                if (!canProbe(cancelled)) break
                total++
                hostBudget++
                status("٣/٥ $ip: $path")
                val g = session.fetch(path, follow = false)
                if (g.status == -1) continue
                when {
                    g.needsLogin -> log("⚠ $ip$path → ${g.status} يحتاج تسجيل دخول" + (if (g.location.isNotBlank()) " (${g.location})" else ""))
                    g.status in 200..299 && g.body.isNotBlank() -> log("✅ $ip$path → ${g.status} ${g.type} ⟵ ${g.body}")
                    g.status in 200..299 -> log("⚠ $ip$path → ${g.status} ${g.type} بدون محتوى")
                    else -> {
                        if (canProbe(cancelled)) {
                            total++
                            hostBudget++
                            val p = session.fetch(path, "POST", emptyMap(), follow = false)
                            if (p.status in 200..299 && p.status != g.status) {
                                log("✅ POST $ip$path → ${p.status} ⟵ ${p.body}")
                                continue
                            }
                        }
                        log("❌ $ip$path → ${g.status}")
                    }
                }
            }
            if (hostBudget >= MAX_PER_HOST) log("⚠ $ip: وصلنا سقف $MAX_PER_HOST طلب لهذا الجهاز")
        }

        status("٤/٥ فحص RTSP…")
        log("")
        log("— ٤) RTSP (منفذ 554)")
        var rtspAny = false
        for ((ip, t) in info) {
            if (cancelled()) break
            if (!t.first.contains(554)) continue
            if (t.second.kind == "كاميرا") {
                log("— ${ip}:554 كاميرا (${t.second.evidence.take(40)}) — مش هدفنا، ما فحصناش RTSP")
                continue
            }
            rtspAny = true
            log("— $ip:554")
            log(rtsp(ip, 554, "/", "OPTIONS", cancelled).line())
            for (path in listOf("/", "/live", "/stream", "/1", "/channel1", "/av0", "/onvif1")) {
                if (!canProbe(cancelled)) break
                total++
                val d = rtsp(ip, 554, path, "DESCRIBE", cancelled)
                log(d.line())
                if (d.ok) break
            }
        }
        if (!rtspAny) log("   مفيش جهاز بمنفذ 554 مفتوح، فما فيش RTSP نجرّبه")

        status("٥/٥ فحص البث ولقطة الشاشة…")
        log("")
        log("— ٥) البث عبر HTTP ولقطة الشاشة")
        log("   ملاحظة: UDP/RTP مش ممكن فحصه بطلب، محتاج مستقبل حزم.")
        var shot = false
        for ((ip, t) in info) {
            if (cancelled()) break
            val open = t.first
            val ident = t.second
            val session = t.third
            hostBudget = 0
            val mediaLike = ident.kind == "رسيفر" || ident.kind == "كاميرا" || ident.kind == "غير معروف"
            if (!mediaLike) continue
            for (port in open.filter { HTTP_PORTS.contains(it) }.take(2)) {
                session.port = port
                for ((url, label) in Net.streamUrls(ip, port)) {
                    if (!canProbe(cancelled)) break
                    total++
                    hostBudget++
                    val v = Net.streamProbe(url, cancelled)
                    log(if (v.ok) "✅ $label • $url — ${v.detail}" else "❌ $label • $url — ${v.detail}")
                }
                for (path in Net.snapshotPaths()) {
                    if (!canProbe(cancelled)) break
                    total++
                    hostBudget++
                    val r = session.fetch(path, follow = true)
                    if (r.first.startsWith("ff d8")) {
                        shot = true
                        log("✅ لقطة محتملة: http://$ip:$port$path → ${r.status} ${r.type} (${r.first})")
                    } else {
                        log("❌ http://$ip:$port$path → ${if (r.status == -1) "لا رد" else r.status.toString()}")
                    }
                }
            }
        }
        log("")
        if (shot) log("— الخلاصة: فيه مسار بيرجّع صورة، وده الطريق الوحيد إن التطبيق يشوف شاشة التلفاز.")
        else log("— الخلاصة: مفيش أي مسار بيرجّع صورة. يعني مفيش طريقة يشوف التطبيق شاشة التلفاز من غير مصدر تاني زي ADB.")
        if (total >= MAX_TOTAL) log("⚠ وصلنا سقف $MAX_TOTAL طلب، الفحص وقف عند السقف.")
        return total
    }

    /** تعريف الجهاز من ترويسة السيرفر وعنوان الصفحة والمنافذ. */
    private fun identify(s: Session): Ident {
        val r = s.fetch("/", follow = true)
        val title = Regex("(?i)<title[^>]*>(.*?)</title>").find(r.body)?.groupValues?.get(1)?.trim() ?: ""
        val body = r.body.lowercase()
        val server = r.server.lowercase()
        val evidence = buildString {
            if (r.server.isNotBlank()) append("Server: ").append(r.server).append(" • ")
            append("HTTP ").append(r.status)
            if (title.isNotBlank()) append(" • العنوان: ").append(title.take(40))
            if (r.needsLogin) append(" • محمي بدخول")
        }
        val needsLogin = r.needsLogin || (body.contains("password") && body.contains("<form"))
        val kind = when {
            server.contains("availink") || body.contains("availink") -> "رسيفر"
            s.port == 9890 -> "رسيفر"
            body.contains("login.htm") || body.contains("sat2ip") || body.contains("settop") -> "رسيفر"
            server.contains("hipcam") || server.contains("hikvision") || server.contains("dahua") ||
                body.contains("onvif") || body.contains("ipcam") || body.contains("netwave") -> "كاميرا"
            title.contains("router") || title.contains("gateway") || title.contains("tp-link") ||
                title.contains("d-link") || title.contains("zte") || title.contains("admin") ||
                body.contains("router") || server.contains("mini_httpd") || server.contains("boa") -> "راوتر"
            else -> "غير معروف"
        }
        return Ident(kind, evidence, needsLogin)
    }

    /** RTSP: OPTIONS أو DESCRIBE مع ملخص SDP والترميزات. */
    fun rtsp(ip: String, port: Int, path: String, method: String, cancelled: () -> Boolean): RtspResult {
        val url = "rtsp://$ip:$port$path"
        var sock: Socket? = null
        return try {
            val s = Socket()
            sock = s
            s.connect(InetSocketAddress(ip, port), 2500)
            s.soTimeout = 3500
            val out = DataOutputStream(s.getOutputStream())
            val req = if (method == "OPTIONS") {
                "OPTIONS $url RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: SatLiveProbe/1.2\r\n\r\n"
            } else {
                "DESCRIBE $url RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: SatLiveProbe/1.2\r\nAccept: application/sdp\r\n\r\n"
            }
            out.write(req.toByteArray())
            out.flush()
            val buf = ByteArray(8192)
            val n = try { s.getInputStream().read(buf) } catch (e: Exception) { -1 }
            if (n <= 0) return RtspResult(url, method, -1, false, "لا يوجد رد")
            val txt = String(buf, 0, n, Charsets.ISO_8859_1)
            val firstLine = txt.lineSequence().firstOrNull()?.trim() ?: ""
            val code = Regex("RTSP/1\\.0\\s+(\\d{3})").find(firstLine)?.groupValues?.get(1)?.toIntOrNull() ?: -1
            val sdp = txt.substringAfter("\r\n\r\n", "")
            val media = Regex("(?m)^m=(\\w+)[^\\r\\n]*").findAll(sdp).map { it.groupValues[1] }.toList()
            val codecs = Regex("a=rtpmap:\\d+\\s+([A-Za-z0-9\\-]+)/").findAll(sdp).map { it.groupValues[1] }.distinct().toList()
            val detail = buildString {
                append(if (firstLine.isBlank()) "رد غير مفهوم" else firstLine.removePrefix("RTSP/1.0 ").trim())
                if (media.isNotEmpty()) append(" • المسارات: ").append(media.joinToString(","))
                if (codecs.isNotEmpty()) append(" • الترميز: ").append(codecs.joinToString(","))
                if (media.isEmpty() && codecs.isEmpty() && method == "DESCRIBE" && code in 200..299) append(" • بدون SDP")
            }
            RtspResult(url, method, code, code in 200..299, detail)
        } catch (e: Exception) {
            RtspResult(url, method, -1, false, e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try { sock?.close() } catch (e: Exception) { }
        }
    }
}
