package com.mas.satlive.probe

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * جلسة لكل جهاز: كوكيز + تسجيل دخول بنفس أسلوب التطبيق الرئيسي (POST /api/login بـUserName/Password)،
 * وصفحة الدخول بتتكتشف من ترويسة التحويل بدل مسار ثابت، والتحقق بمسار JSON حقيقي.
 */
class Session(val host: String, var port: Int) {

    private val cookies = LinkedHashMap<String, String>()

    /** سطر لكل خطوة دخول، بيتطبع في التقرير عشان يبان إيه اللي رجّع إيه. */
    val trail = StringBuilder()

    var loggedIn = false
        private set
    var loginNote = ""
    var loginPage = ""
    var verifyNote = ""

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

    fun cookieNames(): String = if (cookies.isEmpty()) "لا شيء" else cookies.keys.joinToString(", ")

    fun base(): String = "http://$host:$port"

    private fun abs(path: String): String =
        if (path.startsWith("http", true)) path
        else base() + (if (path.startsWith("/")) path else "/$path")

    /** يحوّل Location كامل أو نسبي إلى مسار على نفس الجهاز. */
    fun toPath(loc: String): String {
        val s = loc.trim()
        if (s.isEmpty()) return ""
        if (s.startsWith("http", true)) {
            return try {
                val u = URL(s)
                u.path + (if (u.query != null) "?" + u.query else "")
            } catch (e: Exception) {
                ""
            }
        }
        return if (s.startsWith("/")) s else "/$s"
    }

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
        val url = abs(path)
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = method
            cn.connectTimeout = 2500
            cn.readTimeout = timeoutMs
            cn.instanceFollowRedirects = follow
            cn.setRequestProperty("User-Agent", "SatLiveProbe/1.3")
            cn.setRequestProperty("Connection", "close")
            val ck = cookieHeader()
            if (ck.isNotEmpty()) cn.setRequestProperty("Cookie", ck)
            if (basic) {
                cn.setRequestProperty(
                    "Authorization",
                    "Basic " + android.util.Base64.encodeToString("$user:$pass".toByteArray(), android.util.Base64.NO_WRAP)
                )
            }
            if (method == "POST") {
                cn.doOutput = true
                cn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                val body = (form ?: emptyMap()).entries.joinToString("&") {
                    URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
                }
                cn.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = cn.responseCode
            absorb(cn)
            val server = cn.getHeaderField("Server") ?: ""
            val location = cn.getHeaderField("Location") ?: ""
            val type = (cn.contentType ?: "").substringBefore(';')
            val stream = try {
                if (status < 400) cn.inputStream else cn.errorStream
            } catch (e: Exception) {
                null
            }
            val buf = ByteArray(4096)
            var n = 0
            try { if (stream != null) n = stream.read(buf) } catch (e: Exception) { }
            try { stream?.close() } catch (e: Exception) { }
            val first = if (n > 0) hex(buf, minOf(n, 10)) else ""
            val body = if (n > 0) text(buf, n) else ""
            val needsLogin = status == 401 || status == 403 ||
                (status in 300..399 && Regex("login|signin|auth", RegexOption.IGNORE_CASE).containsMatchIn(location))
            HttpProbe(
                url, method, status, type, first, body, System.currentTimeMillis() - t0,
                status in 200..299, server, location, needsLogin
            )
        } catch (e: Exception) {
            HttpProbe(url, method, -1, "", "", e.javaClass.simpleName + ": " + (e.message ?: ""), System.currentTimeMillis() - t0, false)
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    /** جسم الصفحة كامل (محدود) — عشان نقرأ منها الفورم الحقيقي. */
    fun page(path: String, max: Int = 20000): String {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL(abs(path)).openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 2500
            cn.readTimeout = 5000
            cn.instanceFollowRedirects = true
            cn.setRequestProperty("User-Agent", "SatLiveProbe/1.3")
            cn.setRequestProperty("Connection", "close")
            val ck = cookieHeader()
            if (ck.isNotEmpty()) cn.setRequestProperty("Cookie", ck)
            val st = cn.responseCode
            absorb(cn)
            val ins = try { if (st < 400) cn.inputStream else cn.errorStream } catch (e: Exception) { null }
            val b = try { ins?.use { it.readBytes() } ?: ByteArray(0) } catch (e: Exception) { ByteArray(0) }
            String(b, 0, minOf(b.size, max), Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    /**
     * التحقق الحقيقي من الجلسة: مسار JSON لازم يرجّع 200 بمحتوى، مش 302 لصفحة الدخول.
     */
    fun verify(): Boolean {
        val v = fetch("/json/channel/current", follow = false)
        val ok = v.status in 200..299 && v.body.isNotBlank()
        verifyNote = "GET /json/channel/current → " + (if (v.status == -1) "لا رد" else v.status.toString()) +
            if (ok) " ورد بمحتوى ⟵ " + v.body
            else if (v.location.isNotBlank()) " تحويل إلى " + toPath(v.location) + " (لسه مش داخل)"
            else ""
        return ok
    }

    /**
     * تسجيل الدخول:
     * ١) نعرف صفحة الدخول من ترويسة التحويل على مسار محمي.
     * ٢) نفس أسلوب التطبيق الرئيسي: POST /api/login (UserName, Password) ← كوكي جلسة.
     * ٣) لو فشل: فورم صفحة الدخول الحقيقية بحقوله الحقيقية.
     * ٤) لو فشل: Basic auth.
     * وفي كل خطوة التحقق بمسار JSON، مش بكود التحويل.
     */
    fun login(user: String, pass: String, hint: String, cancelled: () -> Boolean): Boolean {
        if (user.isBlank()) return false

        // ١) هل الجهاز محمي أصلًا؟ ومن فين بيحوّل؟
        val probe = fetch("/json/channel/current", follow = false)
        trail.append("GET /json/channel/current → ${if (probe.status == -1) "لا رد" else probe.status.toString()}")
        if (probe.location.isNotBlank()) trail.append(" • تحويل إلى ${toPath(probe.location)}")
        trail.append('\n')
        if (probe.status in 200..299 && probe.body.isNotBlank()) {
            loggedIn = true
            loginNote = "مش محمي — المسار رجّع ${probe.status} من غير دخول"
            verifyNote = "GET /json/channel/current → ${probe.status} ورد بمحتوى ⟵ ${probe.body}"
            return true
        }

        val fromRedirect = if (probe.needsLogin || probe.status in 300..399) toPath(probe.location) else ""
        val pages = LinkedHashSet<String>()
        if (hint.isNotBlank()) pages.add(toPath(hint))
        if (fromRedirect.isNotBlank()) pages.add(fromRedirect)
        pages.add("/Login.htm")
        pages.add("/")
        pages.add("/Index.htm")

        // صفحة الدخول الحقيقية وحقول الفورم بتاعها
        var formAction = ""
        var fieldNames = listOf<String>()
        for (p in pages) {
            if (cancelled()) return false
            val html = page(p)
            if (html.isBlank()) {
                trail.append("GET $p → فاضي أو 404\n")
                continue
            }
            val act = Regex("(?i)<form[^>]*action=[\"']?([^\"' >]+)").find(html)?.groupValues?.get(1) ?: ""
            val inputs = Regex("(?i)<input[^>]*name=[\"']([^\"']+)[\"']").findAll(html)
                .map { it.groupValues[1] }.distinct().toList()
            trail.append("GET $p → ${html.length} حرف" +
                (if (act.isNotBlank()) " • فورم → $act" else "") +
                (if (inputs.isNotEmpty()) " • حقول: ${inputs.joinToString(",")}" else "") + "\n")
            if (act.isNotBlank() || inputs.isNotEmpty()) {
                loginPage = p
                formAction = if (act.isBlank()) p else act
                fieldNames = inputs
                break
            }
        }

        // ٢) أسلوب التطبيق الرئيسي بالحرف
        val api = fetch("/api/login", "POST", mapOf("UserName" to user, "Password" to pass), follow = false)
        trail.append("POST /api/login (UserName/Password) → ${api.status}" +
            (if (api.location.isNotBlank()) " • تحويل إلى ${toPath(api.location)}" else "") +
            " • كوكي: ${cookieNames()}\n")
        if (verify()) {
            loggedIn = true
            loginNote = "POST /api/login (UserName/Password) → ${api.status} • كوكي: ${cookieNames()}"
            return true
        }
        if (cancelled()) return false

        // ٣) فورم صفحة الدخول الحقيقية
        val pairs = ArrayList<Pair<String, String>>()
        val users = listOf("UserName", "username", "user", "usr", "name", "login", "account", "admin")
        val pwds = listOf("Password", "password", "pass", "pwd", "passwd")
        if (fieldNames.isNotEmpty()) {
            val uField = fieldNames.firstOrNull { it.lowercase().contains("user") || it.lowercase() == "name" || it.lowercase() == "login" || it.lowercase() == "usr" }
            val pField = fieldNames.firstOrNull { it.lowercase().contains("pass") || it.lowercase() == "pwd" }
            if (uField != null && pField != null) pairs.add(uField to pField)
        }
        for (u in users.take(3)) for (p in pwds.take(2)) pairs.add(u to p)

        val target = formAction.ifBlank { if (loginPage.isNotBlank()) loginPage else "/Login.htm" }
        for ((u, p) in pairs.distinct().take(6)) {
            if (cancelled()) return false
            try { Thread.sleep(300) } catch (e: Exception) { }
            val r = fetch(target, "POST", mapOf(u to user, p to pass), follow = false)
            trail.append("POST $target ($u/$p) → ${r.status}" +
                (if (r.location.isNotBlank()) " • تحويل إلى ${toPath(r.location)}" else "") +
                " • كوكي: ${cookieNames()}\n")
            if (verify()) {
                loggedIn = true
                loginNote = "فورم $target ($u/$p) → ${r.status} • كوكي: ${cookieNames()}"
                return true
            }
        }

        // ٤) Basic
        if (cancelled()) return false
        val b = fetch("/", basic = true, user = user, pass = pass, follow = true)
        trail.append("GET / بـBasic → ${b.status}\n")
        if (verify()) {
            loggedIn = true
            loginNote = "Basic auth → ${b.status}"
            return true
        }

        loginNote = "كل محاولات الدخول فشلت (شوف سطور المحاولات)"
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
        return if (s.length > 240) s.take(240) + "…" else s
    }
}

data class RtspResult(val url: String, val method: String, val status: Int, val ok: Boolean, val detail: String) {
    fun line(): String = (if (ok) "✅ " else "❌ ") + "RTSP $method " + url + " — " + detail
}

data class Ident(val kind: String, val evidence: String, val needsLogin: Boolean)

object Engine {

    // السقف الكلي للطلبات، وسقف منفصل لكل نوع على كل جهاز
    private const val MAX_TOTAL = 520
    private const val MAX_API_PER_HOST = 80
    private const val MAX_STREAM_PER_HOST = 12
    private const val MAX_SNAP_PER_HOST = 5

    // فاصل بين الطلبات: الرسيفر سيرفر بخيط واحد
    private const val API_PAUSE = 200L
    private const val STREAM_PAUSE = 1500L

    private var total = 0

    private val HTTP_PORTS = listOf(80, 8080, 8081, 8001, 9890, 9090, 49000, 1234)

    private fun room(cancelled: () -> Boolean): Boolean = !cancelled() && total < MAX_TOTAL

    private fun nap(ms: Long) {
        try { Thread.sleep(ms) } catch (e: Exception) { }
    }

    fun run(
        ctx: Context,
        user: String,
        pass: String,
        loginHint: String,
        log: (String) -> Unit,
        status: (String) -> Unit,
        cancelled: () -> Boolean
    ): Int {
        total = 0
        status("١/٦ اكتشاف الأجهزة: SSDP…")
        log("— ١) الاكتشاف")
        val hosts = LinkedHashMap<String, Host>()
        Net.ssdp(ctx, cancelled) { h ->
            if (hosts.put(h.ip, h) == null) log("✅ SSDP: ${h.ip}" + (if (h.server.isNotBlank()) " • ${h.server}" else ""))
        }
        if (cancelled()) return total
        status("١/٦ اكتشاف الأجهزة: mDNS…")
        Net.mdns(ctx, cancelled) { h ->
            if (hosts.put(h.ip, h) == null) log("✅ mDNS: ${h.ip}")
        }
        if (cancelled()) return total
        status("١/٦ فحص الشبكة المحلية…")
        Net.sweep(cancelled, { h ->
            if (hosts.put(h.ip, h) == null) log("✅ فحص الشبكة: ${h.ip}")
        }, { hit -> log("   منفذ مفتوح ${hit.ip}:${hit.port}") }, { p -> status("١/٦ $p") })
        val subnets = Net.localSubnets()
        log(if (subnets.isEmpty()) "⚠ لا توجد شبكة محلية — تأكد من الواي فاي" else "   الشبكات: " + subnets.joinToString(", "))
        if (hosts.isEmpty()) {
            log("❌ لم يُعثر على أي جهاز. تأكد إن الموبايل على نفس شبكة الرسيفر.")
            return total
        }

        status("٢/٦ تعريف الأجهزة وفحص المنافذ…")
        log("")
        log("— ٢) الأجهزة والمنافذ والدخول")
        val targets = hosts.values.take(10)
        val info = LinkedHashMap<String, Triple<List<Int>, Ident, Session>>()
        for (h in targets) {
            if (cancelled()) break
            status("٢/٦ ${h.ip}: فحص المنافذ…")
            val open = ArrayList<Int>()
            Net.scanPorts(h.ip, cancelled) { hit -> open.add(hit.port) }
            open.sort()
            val httpPort = open.firstOrNull { HTTP_PORTS.contains(it) }
            val session = Session(h.ip, httpPort ?: 80)
            var ident = Ident("غير معروف", "مفيش منفذ HTTP", false)
            if (httpPort != null) {
                status("٢/٦ ${h.ip}: تعريف الجهاز…")
                total++
                ident = identify(session)
                nap(API_PAUSE)
            }
            log("— ${h.ip}: ${ident.kind} • ${ident.evidence}")
            log("   المنافذ المفتوحة: " + (if (open.isEmpty()) "لا شيء" else open.joinToString(", ")))
            val wantLogin = ident.kind == "رسيفر" || (ident.kind == "غير معروف" && ident.needsLogin)
            if (wantLogin) {
                status("٢/٦ ${h.ip}: تسجيل دخول…")
                val ok = session.login(user, pass, loginHint, cancelled)
                for (l in session.trail.lines()) if (l.isNotBlank()) log("   ↳ $l")
                if (ok) {
                    log("✅ دخول ${h.ip}: ${session.loginNote}")
                    log("   تحقق الجلسة: ${session.verifyNote}")
                } else {
                    log("❌ ${h.ip}: ${session.loginNote}")
                    log("   تحقق الجلسة: ${session.verifyNote}")
                }
                nap(API_PAUSE)
            } else if (httpPort != null) {
                log("   ${ident.kind} — ما حاولناش دخول (مش رسيفر، وبنحافظ على سقف الطلبات)")
            }
            info[h.ip] = Triple(open, ident, session)
        }

        // ───── ٣) مسارات API ─────
        status("٣/٦ فحص مسارات API…")
        log("")
        log("— ٣) مسارات API (كل طلب بفاصل ${API_PAUSE}ms، وسقف $MAX_API_PER_HOST لكل جهاز)")
        for ((ip, t) in info) {
            if (cancelled()) break
            val open = t.first
            val ident = t.second
            val session = t.third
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
            var apiCount = 0
            for (path in paths) {
                if (!room(cancelled) || apiCount >= MAX_API_PER_HOST) break
                total++
                apiCount++
                status("٣/٦ $ip: $path")
                val g = session.fetch(path, follow = false)
                if (g.status == -1) {
                    nap(API_PAUSE)
                    continue
                }
                when {
                    g.needsLogin -> log("⚠ $ip$path → ${g.status} تحويل لصفحة الدخول" + (if (g.location.isNotBlank()) " (${session.toPath(g.location)})" else ""))
                    g.status in 200..299 && g.body.isNotBlank() -> log("✅ $ip$path → ${g.status} ${g.type} ⟵ ${g.body}")
                    g.status in 200..299 -> log("⚠ $ip$path → ${g.status} ${g.type} بدون محتوى")
                    else -> {
                        if (room(cancelled) && apiCount < MAX_API_PER_HOST) {
                            total++
                            apiCount++
                            nap(API_PAUSE)
                            val p = session.fetch(path, "POST", emptyMap(), follow = false)
                            if (p.status in 200..299) {
                                log("✅ POST $ip$path → ${p.status} ⟵ ${p.body}")
                                nap(API_PAUSE)
                                continue
                            }
                        }
                        log("❌ $ip$path → ${g.status}")
                    }
                }
                nap(API_PAUSE)
            }
            if (apiCount >= MAX_API_PER_HOST) log("⚠ $ip: وصلنا سقف $MAX_API_PER_HOST طلب API لهذا الجهاز")
        }

        // ───── ٤) RTSP بعميل حقيقي ─────
        status("٤/٦ فحص RTSP…")
        log("")
        log("— ٤) RTSP على منفذ 554 (عميل حقيقي: OPTIONS ثم DESCRIBE)")
        var rtspAny = false
        for ((ip, t) in info) {
            if (cancelled()) break
            if (!t.first.contains(554)) continue
            rtspAny = true
            val ident = t.second
            if (ident.kind == "كاميرا") {
                log("— $ip:554 كاميرا (${ident.evidence.take(48)}) — مش هدفنا، بنسجّل ردها وبس")
            } else {
                log("— $ip:554")
            }
            if (!room(cancelled)) break
            total++
            val opt = Net.rtsp(ip, 554, "/", "OPTIONS", cancelled)
            log(opt.line())
            val paths = if (ident.kind == "كاميرا") listOf("/", "/live", "/stream")
            else listOf("/", "/live", "/stream", "/1", "/channel1", "/av0", "/onvif1", "/live/ch1")
            for (path in paths) {
                if (!room(cancelled)) break
                total++
                val d = Net.rtsp(ip, 554, path, "DESCRIBE", cancelled)
                log(d.line())
                if (d.ok) break
            }
            nap(API_PAUSE)
        }
        if (!rtspAny) log("   مفيش جهاز بمنفذ 554 مفتوح، فما فيش RTSP نجرّبه")

        // ───── ٥) لقطة الشاشة ─────
        status("٥/٦ لقطة الشاشة…")
        log("")
        log("— ٥) لقطة الشاشة (اتقفلت في تقريرك السابق، بنعيد تأكيد سريع على الرسيفر)")
        var shot = false
        for ((ip, t) in info) {
            if (cancelled()) break
            if (t.second.kind != "رسيفر") continue
            val session = t.third
            val ports = t.first.filter { HTTP_PORTS.contains(it) }.take(1)
            var n = 0
            for (port in ports) {
                session.port = port
                for (path in listOf("/json/screenshot", "/snapshot.jpg", "/capture", "/json/snapshot")) {
                    if (!room(cancelled) || n >= MAX_SNAP_PER_HOST) break
                    total++
                    n++
                    val r = session.fetch(path, follow = true)
                    if (r.first.startsWith("ff d8")) {
                        shot = true
                        log("✅ لقطة محتملة: http://$ip:$port$path → ${r.status} ${r.type} (${r.first})")
                    } else {
                        log("❌ http://$ip:$port$path → ${if (r.status == -1) "لا رد" else r.status.toString()}")
                    }
                    nap(API_PAUSE)
                }
            }
        }
        if (!shot) log("   مفيش أي مسار بيرجّع صورة — نفس نتيجة تقريرك السابق.")

        // ───── ٦) البث آخر حاجة ─────
        status("٦/٦ البث — آخر خطوة، بمهلة بين كل فحص…")
        log("")
        log("— ٦) البث عبر HTTP (آخر خطوة، فاصل ${STREAM_PAUSE}ms بين كل فحص، وسقف $MAX_STREAM_PER_HOST لكل جهاز)")
        log("   الرسيفر سيرفر بخيط واحد: فتح بث بيعطّل كل حاجة تانية، عشان كده بنقفل فورًا وبعد كل حاجة نستنى.")
        for ((ip, t) in info) {
            if (cancelled()) break
            val ident = t.second
            if (ident.kind == "راوتر") continue
            if (ident.kind == "كاميرا") {
                log("— $ip: كاميرا — ما فحصناش بث HTTP (الكاميرا بتتكلم RTSP، وده اتفحص فوق)")
                continue
            }
            val ports = t.first.filter { HTTP_PORTS.contains(it) }.take(2)
            if (ports.isEmpty()) continue
            val session = t.third
            val isReceiver = ident.kind == "رسيفر"
            if (isReceiver) nap(2000)
            for (port in ports) {
                if (cancelled()) break
                session.port = port
                var curId = -1
                var curName = ""
                if (isReceiver && session.loggedIn && room(cancelled)) {
                    total++
                    val c = curChannel(session)
                    curId = c.first
                    curName = c.second
                    log("   القناة الحالية من الـAPI: " +
                        (if (curId >= 0) "#$curId • $curName" else "مش معروفة (المسار مش راجّع channel_current)"))
                    nap(API_PAUSE)
                }
                val urls = ArrayList<Pair<String, String>>()
                if (isReceiver) {
                    urls.add("http://$ip:$port/live/" to "/live/ (بدون رقم)")
                    urls.add("http://$ip:$port/live/1" to "/live/1")
                    if (curId > 0 && curId != 1) urls.add("http://$ip:$port/live/$curId" to "/live/$curId (رقم القناة الحالية)")
                    urls.add("http://$ip:$port/live/9999" to "/live/9999 (اختبار: رقم مش موجود)")
                    urls.add("http://$ip:$port/stream" to "/stream")
                    urls.add("http://$ip:$port/1.ts" to "/1.ts")
                    urls.add("http://$ip:$port/hls/live.m3u8" to "HLS /hls/live.m3u8")
                    urls.add("http://$ip:$port/playlist.m3u8" to "HLS /playlist.m3u8")
                } else {
                    urls.add("http://$ip:$port/live/" to "/live/")
                    urls.add("http://$ip:$port/stream" to "/stream")
                }
                val res = LinkedHashMap<String, StreamProbe>()
                var n = 0
                var gotTs = false
                for ((url, label) in urls) {
                    if (!room(cancelled) || n >= MAX_STREAM_PER_HOST) break
                    if (label.startsWith("HLS") && gotTs) continue
                    total++
                    n++
                    status("٦/٦ $url")
                    val v = Net.streamProbe(url, cancelled)
                    res[url] = v
                    log((if (v.ok) "✅ " else "❌ ") + label + " • " + url + " — " + v.detail)
                    if (v.ok && (v.kind == "MPEG-TS")) gotTs = true
                    nap(STREAM_PAUSE)
                }
                if (isReceiver && res.isNotEmpty()) {
                    log("")
                    log("— خلاصة البث على $ip:$port")
                    val liveNo = res["http://$ip:$port/live/"]
                    val live1 = res["http://$ip:$port/live/1"]
                    val liveCur = if (curId > 0 && curId != 1) res["http://$ip:$port/live/$curId"] else null
                    val liveBad = res["http://$ip:$port/live/9999"]
                    log((if (liveNo?.ok == true) "✅" else "❌") + " /live/ " +
                        (if (liveNo?.ok == true) "بيبث القناة الحالية" else "مش بيبث") + " — " + (liveNo?.detail ?: "لم يُفحص"))
                    log((if (live1?.ok == true) "✅" else "❌") + " /live/1 — " + (live1?.detail ?: "لم يُفحص"))
                    if (liveCur != null) log((if (liveCur.ok) "✅" else "❌") + " /live/$curId — " + liveCur.detail)
                    log((if (liveBad?.ok == true) "✅" else "❌") + " /live/9999 — " + (liveBad?.detail ?: "لم يُفحص"))
                    val progs = listOfNotNull(liveNo, live1, liveCur, liveBad)
                        .filter { it.ok && it.kind == "MPEG-TS" }
                        .map { it.programs.joinToString(",") }
                        .distinct()
                    if (progs.size > 1) log("   أرقام البرامج في PMT اختلفت: ${progs.joinToString(" | ")}")
                    else if (progs.size == 1 && progs[0].isNotBlank()) log("   نفس رقم البرنامج في PMT في كل الحالات: ${progs[0]}")
                    val verdict = when {
                        liveNo?.ok != true && live1?.ok != true -> "مفيش بث HTTP على المنفذ ده."
                        liveBad?.ok == true ->
                            "الرقم في المسار مش بيتحكم في القناة: /live/9999 بيرجّع نفس البث، يعني البث دايمًا للقناة الحالية في الرسيفر."
                        else ->
                            "الرقم في المسار مطلوب: /live/9999 مردّش بث، فالأرقام بتتحدد بيها القناة."
                    }
                    log("— النتيجة: $verdict")
                }
            }
        }

        log("")
        if (total >= MAX_TOTAL) log("⚠ وصلنا سقف $MAX_TOTAL طلب، الفحص وقف عند السقف.")
        log("— عدد الطلبات: $total")
        return total
    }

    /** القناة الحالية من /json/channel/current بعد الدخول. */
    private fun curChannel(s: Session): Pair<Int, String> {
        val r = s.fetch("/json/channel/current", follow = false)
        return try {
            val o = org.json.JSONObject(r.body).optJSONObject("channel_current")
                ?: return Pair(-1, "")
            val name = o.optString("channel_name", "").filter { it.code >= 32 && it.code != 127 }.trim()
            Pair(o.optInt("channel_id", -1), name)
        } catch (e: Exception) {
            Pair(-1, "")
        }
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
}
