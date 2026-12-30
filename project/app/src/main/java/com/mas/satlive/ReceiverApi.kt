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
            val body = st?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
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
            CurChannel(o.optInt("channel_id", -1), o.optString("channel_name", ""), o.optInt("tp", -1), o.optInt("service", -1))
        } catch (e: Exception) { null }
    }

    private fun norm(x: String) = x.lowercase().replace(Regex("\\s+"), " ").trim()

    /**
     * يبدّل وضع الرسيفر (1 تلفزيون، 2 راديو) بضغطة tv_radio واحدة،
     * ويرجع أول ما /json/channel/current يأكد الوضع الجديد — مش انتظار ثابت أعمى.
     * لو الرسيفر مش بيقول وضعه (service=-1) بيرجع false بعد ضغطة واحدة،
     * والنداء اللي بيجلب الراديو بيضغط tv_radio تاني عشان يرجع الوضع زي ما كان.
     */
    fun switchMode(want: Int, dbg: StringBuilder? = null): Boolean {
        if (want != 1 && want != 2) return false
        val svc = currentChannel()?.service ?: -1
        if (svc == want) return true
        key("tv_radio")
        val end = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < end) {
            try { Thread.sleep(250) } catch (e: Exception) { }
            val c = currentChannel()
            if (c != null && c.service == want) {
                dbg?.append("الوضع بقى ${if (want == 2) "راديو" else "تلفزيون"}\n")
                return true
            }
        }
        dbg?.append("ما اتأكدتش إن الوضع بقى $want (service=${currentChannel()?.service})\n")
        return false
    }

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

    /** قراءة قائمة القنوات على دفعات (الرسيفر يرفض الطلب الكامل: too much channel num). */
    fun fetchChannels(onProgress: (Int) -> Unit, debug: StringBuilder): List<ApiChannel> {
        val all = ArrayList<ApiChannel>()
        val seen = HashSet<String>()
        var start = 0
        var page = 50
        var guard = 0
        while (start < 6000 && guard++ < 400) {
            var got: List<ApiChannel> = emptyList()
            var raw = ""
            for (method in listOf("GET", "POST")) {
                val r = call(
                    method, "/json/channel/listrange",
                    mapOf("start" to start.toString(), "end" to (start + page - 1).toString())
                )
                raw = "$method start=$start end=${start + page - 1} -> ${r.code} ${r.body}"
                got = parseChannels(r.body)
                if (got.isNotEmpty()) break
                Thread.sleep(300)
            }
            if (got.isEmpty()) {
                if (all.isEmpty()) {
                    debug.append(raw.take(1500)).append('\n')
                    // ربما الدفعة كبيرة على الرسيفر: نصغّرها ونعيد نفس البداية
                    if (page > 10 && raw.contains("error", true)) {
                        page = if (page > 20) 20 else 10
                        continue
                    }
                }
                break
            }
            var added = 0
            for (c in got) {
                val key = "${c.id}|${c.handle}|${c.name}"
                if (seen.add(key)) { all.add(c.copy(pos = all.size + 1)); added++ }
            }
            onProgress(all.size)
            if (added == 0 || got.size < page) break
            start += page
            Thread.sleep(200)
        }
        return all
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
                        firstInt(v, "handle"), firstInt(v, "tp")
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

data class ApiChannel(val pos: Int, val id: Int, val name: String, val handle: Int, val tp: Int)

data class SwitchResult(val ok: Boolean, val log: String)
data class CurChannel(val id: Int, val name: String, val tp: Int, val service: Int = -1)
