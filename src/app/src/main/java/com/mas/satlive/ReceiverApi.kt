package com.mas.satlive

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * عميل واجهة الرسيفر (مستخرجة من تطبيق Sat2IP الرسمي):
 *  POST /api/login  (UserName, Password) ← كوكي جلسة
 *  /api/ir/<key>    أوامر الريموت
 *  /json/...        بيانات (قنوات، نظام)
 */
class ReceiverApi(private val store: Store) {
    data class Resp(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

    companion object {
        @Volatile private var inst: ReceiverApi? = null
        /** جلسة واحدة مشتركة لكل التطبيق (الرسيفر ضعيف ويتأثر بتراكم الجلسات). */
        fun shared(ctx: Context): ReceiverApi =
            inst ?: synchronized(this) {
                inst ?: ReceiverApi(Store(ctx.applicationContext)).also { inst = it }
            }
        fun reset() { inst = null }
        fun logoutShared() {
            val s = inst ?: return
            if (s.hasCookie()) Thread { try { s.logout() } catch (e: Exception) { } }.start()
        }
        @Volatile private var goodSwitch = -1
    }

    @Volatile private var cookie: String? = null
    @Volatile var lastLogin: Resp? = null
        private set

    fun hasCookie() = cookie != null

    private fun base() = "http://${store.host}:${store.webPort}"

    private fun enc(m: Map<String, String>) = m.entries.joinToString("&") {
        URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
    }

    private fun request(
        method: String, path: String, params: Map<String, String> = emptyMap(), withCookie: Boolean = true
    ): Resp {
        var c: HttpURLConnection? = null
        return try {
            val q = if (method == "GET" && params.isNotEmpty()) "?" + enc(params) else ""
            val cn = URL(base() + path + q).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = method
            cn.connectTimeout = 4000
            cn.readTimeout = 10000
            cn.instanceFollowRedirects = false
            if (withCookie) cookie?.let { cn.setRequestProperty("Cookie", it) }
            if (method == "POST") {
                cn.doOutput = true
                cn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                cn.outputStream.use { it.write(enc(params).toByteArray(Charsets.UTF_8)) }
            }
            val code = cn.responseCode
            val st = if (code < 400) cn.inputStream else cn.errorStream
            val body = MixedDecoder.decode(st?.use { it.readBytes() } ?: ByteArray(0))
            Resp(
                code, body,
                mapOf(
                    "set-cookie" to (cn.getHeaderField("Set-Cookie") ?: ""),
                    "location" to (cn.getHeaderField("Location") ?: "")
                )
            )
        } catch (e: Exception) {
            Resp(-1, e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    fun login(): Boolean {
        val r = request(
            "POST", "/api/login",
            mapOf("UserName" to store.user, "Password" to store.pass), withCookie = false
        )
        lastLogin = r
        val sc = r.headers["set-cookie"] ?: ""
        if (sc.isNotEmpty()) cookie = sc.substringBefore(';')
        val loc = r.headers["location"] ?: ""
        return r.code in 200..399 && (sc.isNotEmpty() || loc.contains("Index.htm", true))
    }

    /** طلب مع تسجيل دخول تلقائي وإعادة المحاولة مرة عند انتهاء الجلسة. */
    fun call(method: String, path: String, params: Map<String, String> = emptyMap()): Resp {
        if (cookie == null) login()
        var r = request(method, path, params)
        if (r.code == 401 || r.code == 403 || (r.code in 300..399)) {
            login()
            r = request(method, path, params)
        }
        return r
    }

    /** قراءة بايتات خام (للشعارات) بجلسة الرسيفر. */
    private fun rawGet(path: String): ByteArray? {
        if (cookie == null) login()
        var c: HttpURLConnection? = null
        return try {
            val cn = URL(base() + path).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = "GET"
            cn.connectTimeout = 2500
            cn.readTimeout = 4000
            cn.instanceFollowRedirects = false
            cookie?.let { cn.setRequestProperty("Cookie", it) }
            if (cn.responseCode != 200) return null
            val type = cn.contentType ?: ""
            if (!type.startsWith("image/")) return null
            cn.inputStream.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    /**
     * شعار القناة من الرسيفر. الرسيفر مش موثّق فيه مسار للشعارات، فبنجرّب المسارات المعتادة
     * ونرجّع أول صورة ترد. لو مفيش، بترجع null والتطبيق يعرض أول حرف.
     */
    fun fetchChannelLogo(id: Int): ByteArray? {
        if (id < 0) return null
        for (p in listOf("/logo/$id.png", "/channel_logo/$id.png", "/pic/$id.png")) {
            rawGet(p)?.let { return it }
        }
        return null
    }

    fun logout() {
        var r = request("GET", "/api/logout")
        if (r.code == 404 || r.code == 405) r = request("POST", "/api/logout")
        cookie = null
    }

    /** القناة الحالية في الرسيفر (الرقم الداخلي، الاسم، التردد tp) */
    fun currentChannel(): CurChannel? {
        val r = call("GET", "/json/channel/current")
        return try {
            val o = org.json.JSONObject(r.body).optJSONObject("channel_current") ?: return null
            val svc = o.optInt("service_type", o.optInt("servicetype", 0))
            val radio = svc == 2 || o.optInt("is_radio", 0) == 1 || o.optBoolean("radio", false)
            CurChannel(o.optInt("channel_id", -1), o.optString("channel_name", ""), o.optInt("tp", -1), radio)
        } catch (e: Exception) { null }
    }

    private fun norm(x: String) = x.lowercase().replace(Regex("\\s+"), " ").trim()

    private fun same(cur: CurChannel, ch: Channel) =
        (ch.id >= 0 && cur.id == ch.id) || norm(cur.name) == norm(ch.name)

    /**
     * تغيير قناة الرسيفر. صيغة الطلب مستخرجة من تطبيق Sat2IP لكن غير مجرّبة،
     * فنجرّب عدة صيغ ونتحقق من النتيجة عبر /json/channel/current.
     */
    fun switchChannel(ch: Channel): SwitchResult {
        if (ch.handle < 0) return SwitchResult(false, "no handle for ${ch.name}")
        val params = mapOf(
            "cid" to ch.id.toString(), "cname" to ch.name,
            "handle" to ch.handle.toString(), "tp" to ch.tp.toString()
        )
        val variants = listOf(
            "POST" to "/api/channel/handle/switch",
            "GET" to "/api/channel/handle/switch",
            "POST" to "/api/channel/check/switch",
            "POST" to "/api/channel/switch",
            "GET" to "/api/channel/switch"
        )
        val order = ArrayList<Int>()
        if (goodSwitch >= 0) order.add(goodSwitch)
        for (i in variants.indices) if (i != goodSwitch) order.add(i)
        val log = StringBuilder()
        for (i in order) {
            val (m, path) = variants[i]
            val r = call(m, path, params)
            log.append("$m $path -> ${r.code} ${r.body.take(80)}\n")
            if (r.code !in 200..299) continue
            for (k in 0 until 3) {
                try { Thread.sleep(600) } catch (e: Exception) { }
                val cur = currentChannel()
                if (cur != null && same(cur, ch)) {
                    goodSwitch = i
                    return SwitchResult(true, log.toString())
                }
            }
            log.append("   (لم تتغير القناة الحالية)\n")
        }
        return SwitchResult(false, log.toString())
    }

    private val digitKeys = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

    /** يضغط أرقام القناة على الريموت (ثم OK اختيارياً). يتوقف لو جاء طلب أحدث. */
    fun sendChannelNumber(num: Int, ok: Boolean, stale: () -> Boolean): Boolean {
        if (num <= 0) return false
        var all = true
        for (c in num.toString()) {
            if (stale()) return false
            val r = key(digitKeys[c - '0'])
            if (r.code !in 200..299) all = false
            try { Thread.sleep(150) } catch (e: Exception) { }
        }
        if (ok && !stale()) key("enter")
        return all
    }

    /** أمر ريموت. نجرّب GET ثم POST لو رفض الرسيفر الطريقة. */
    fun key(name: String): Resp {
        var r = call("GET", "/api/ir/$name")
        if (r.code == 404 || r.code == 405 || r.code == 400 || r.code == 501) {
            r = call("POST", "/api/ir/$name")
        }
        return r
    }

    /** صفحة واحدة من قائمة القنوات: GET ثم POST لو الرسيفر رفض الطريقة. */
    private fun fetchPage(start: Int, size: Int, groups: MutableMap<Int, String>, debug: StringBuilder): List<ApiChannel> {
        for (method in listOf("GET", "POST")) {
            val r = call(
                method, "/json/channel/listrange",
                mapOf("start" to start.toString(), "end" to (start + size - 1).toString())
            )
            val got = parseChannels(r.body)
            if (got.isNotEmpty()) {
                groupNames(r.body, groups)
                return got
            }
            if (start == 0 && r.body.contains("error", true)) {
                debug.append("$method start=0 end=${start + size - 1} -> ${r.code} ${r.body.take(300)}\n")
            }
        }
        return emptyList()
    }

    /**
     * قراءة قائمة القنوات على صفحات: صفحة كبيرة + صفحتين متوازيتين بدل صفحة صغيرة متتالية،
     * مع الحفاظ على ترتيب القنوات زي ما هي في الرسيفر.
     */
    fun fetchChannels(onProgress: (Int) -> Unit, debug: StringBuilder, satOut: MutableMap<Int, String>? = null): List<ApiChannel> {
        val all = ArrayList<ApiChannel>()
        val seen = HashSet<String>()
        val groups = java.util.concurrent.ConcurrentHashMap<Int, String>()

        var page = 100
        var first = fetchPage(0, page, groups, debug)
        if (first.isEmpty()) { page = 50; first = fetchPage(0, page, groups, debug) }
        if (first.isEmpty()) { page = 20; first = fetchPage(0, page, groups, debug) }
        if (first.isEmpty()) return all

        val pages = java.util.TreeMap<Int, List<ApiChannel>>()
        val lock = Object()
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        var commitAt = 0
        var nextStart = page

        fun commit() {
            synchronized(lock) {
                while (true) {
                    val rows = pages.remove(commitAt) ?: break
                    for (c in rows) {
                        val key = "${c.id}|${c.handle}|${c.name}"
                        if (seen.add(key)) all.add(c.copy(pos = all.size + 1))
                    }
                    commitAt += page
                    if (rows.size < page) done.set(true)
                }
            }
            onProgress(all.size)
        }

        synchronized(lock) { pages[0] = first }
        commit()

        val workers = (0 until 2).map {
            Thread {
                while (!done.get()) {
                    val start: Int = synchronized(lock) {
                        if (nextStart > 6000) {
                            done.set(true)
                            -1
                        } else {
                            val v = nextStart
                            nextStart += page
                            v
                        }
                    }
                    if (start < 0) break
                    val rows = try {
                        fetchPage(start, page, groups, debug)
                    } catch (e: Exception) {
                        debug.append("page $start: ${e.javaClass.simpleName}\n")
                        emptyList()
                    }
                    synchronized(lock) { pages[start] = rows }
                    commit()
                    if (rows.isEmpty()) done.set(true)
                }
            }.apply { isDaemon = true; start() }
        }
        workers.forEach { it.join() }

        if (satOut != null) {
            val tpSat = HashMap<Int, Int>()
            for (c in all) if (c.sat >= 0 && c.tp >= 0) tpSat[c.tp shr 16] = c.sat
            for ((hi, h) in tpSat) groups[h]?.let { satOut[hi] = it }
        }
        return all
    }

    /** أسماء مجموعات الأقمار من قسم subs (الأب = 0). */
    private fun groupNames(json: String, out: MutableMap<Int, String>) {
        try {
            val arr = org.json.JSONObject(json).optJSONObject("subs")?.optJSONArray("sub_child1") ?: return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optInt("parent_handle", -1) == 0) {
                    out[o.optInt("handle", -1)] = o.optString("name").filter { it.code >= 32 }.trim()
                }
            }
        } catch (e: Exception) { }
    }

    fun parseChannels(json: String): List<ApiChannel> {
        val out = ArrayList<ApiChannel>()
        try { collect(org.json.JSONTokener(json).nextValue(), out) } catch (e: Exception) { }
        return out
    }

    private fun firstStr(o: org.json.JSONObject, vararg keys: String): String {
        for (k in keys) { val v = o.optString(k, ""); if (v.isNotEmpty()) return v }
        return ""
    }

    private fun firstInt(o: org.json.JSONObject, vararg keys: String): Int {
        for (k in keys) if (o.has(k)) return o.optInt(k, -1)
        return -1
    }

    /** أي كائن فيه name و tp (وليس مجموعة) يُعتبر قناة، مهما كان اسم المصفوفة. */
    private fun collect(v: Any?, out: MutableList<ApiChannel>) {
        if (v is org.json.JSONObject) {
            val name = firstStr(v, "name", "channel_name", "cname")
            if (name.isNotEmpty() && v.has("tp") && !v.has("subs") && !v.has("sub_child")) {
                out.add(
                    ApiChannel(
                        0, firstInt(v, "id", "channel_id", "cid"), name,
                        firstInt(v, "handle"), firstInt(v, "tp"),
                        v.optJSONArray("sub_child_handle")?.optInt(0, -1) ?: -1
                    )
                )
                return
            }
            val it = v.keys()
            while (it.hasNext()) collect(v.opt(it.next()), out)
        } else if (v is org.json.JSONArray) {
            for (i in 0 until v.length()) collect(v.opt(i), out)
        }
    }
}

data class ApiChannel(val pos: Int, val id: Int, val name: String, val handle: Int, val tp: Int, val sat: Int = -1)

data class SwitchResult(val ok: Boolean, val log: String)
data class CurChannel(val id: Int, val name: String, val tp: Int, val radio: Boolean = false)

/**
 * الرسيفر يرسل أحياناً نصوصاً بترميز DVB عربي (ISO-8859-6) داخل JSON بترميز UTF-8،
 * فنفك كل بايت غير صالح كـUTF-8 على أنه حرف عربي من ISO-8859-6.
 */
object MixedDecoder {
    private fun iso6(c: Int): Char = when {
        c in 0xC1..0xDA -> (0x0621 + (c - 0xC1)).toChar()
        c in 0xE0..0xF2 -> (0x0640 + (c - 0xE0)).toChar()
        c == 0xAC -> '،'
        c == 0xBB -> '؛'
        c == 0xBF -> '؟'
        c == 0xA0 -> ' '
        else -> ' '
    }

    fun decode(b: ByteArray): String {
        val sb = StringBuilder(b.size)
        var i = 0
        while (i < b.size) {
            val c = b[i].toInt() and 0xFF
            if (c < 0x80) { sb.append(c.toChar()); i++; continue }
            val need = when {
                c in 0xC2..0xDF -> 1
                c in 0xE0..0xEF -> 2
                c in 0xF0..0xF4 -> 3
                else -> -1
            }
            var ok = need > 0 && i + need < b.size
            if (ok) for (k in 1..need) if ((b[i + k].toInt() and 0xC0) != 0x80) { ok = false; break }
            if (ok) {
                var cp = when (need) { 1 -> c and 0x1F; 2 -> c and 0x0F; else -> c and 0x07 }
                for (k in 1..need) cp = (cp shl 6) or (b[i + k].toInt() and 0x3F)
                sb.appendCodePoint(cp)
                i += need + 1
            } else {
                sb.append(iso6(c))
                i++
            }
        }
        return sb.toString()
    }
}
