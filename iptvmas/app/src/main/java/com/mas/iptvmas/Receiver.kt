package com.mas.iptvmas

import android.content.Context
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URL
import java.net.URLEncoder

/** قناة كما يعطيها الرسيفر. */
data class RxChannel(val pos: Int, val id: Int, val name: String, val handle: Int, val tp: Int, val sat: Int)

/**
 * عميل واجهة الرسيفر (Availink):
 *  /api/login (UserName, Password) ← كوكي جلسة
 *  /json/channel/current · /json/channel/listrange · /api/channel/servicenum ·
 *  /json/channel/list/num · /api/channel/switchtype
 * واجهة JSON على بورت الصفحة، والبث على بورت البث (افتراضي 9891).
 */
class ReceiverClient(
    val host: String,
    var webPort: Int,
    var user: String = "root",
    var pass: String = "root",
    private val ctx: Context? = null
) {
    private var cookie: String? = null
    val log = StringBuilder()

    private fun enc(m: Map<String, String>): String {
        val parts = ArrayList<String>()
        for (e in m.entries) parts.add(URLEncoder.encode(e.key, "UTF-8") + "=" + URLEncoder.encode(e.value, "UTF-8"))
        return parts.joinToString("&")
    }

    private fun once(method: String, path: String, params: Map<String, String>, timeout: Int): Pair<Int, String> {
        var c: java.net.HttpURLConnection? = null
        return try {
            val q = if (method == "GET" && params.isNotEmpty()) "?" + enc(params) else ""
            val u = URL("http://" + host + ":" + webPort + path + q)
            val cn = Lan.open(u, ctx, host)
            c = cn
            cn.requestMethod = method
            cn.connectTimeout = 3000
            cn.readTimeout = timeout
            cn.instanceFollowRedirects = false
            cn.setRequestProperty("User-Agent", "IPTVmas")
            cookie?.let { cn.setRequestProperty("Cookie", it) }
            if (method == "POST") {
                cn.doOutput = true
                cn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                cn.outputStream.use { it.write(enc(params).toByteArray(Charsets.UTF_8)) }
            }
            val code = cn.responseCode
            val sc = cn.getHeaderField("Set-Cookie")
            if (!sc.isNullOrBlank()) cookie = sc.substringBefore(';')
            val st = if (code < 400) cn.inputStream else cn.errorStream
            val body = MixedDecoder.decode(st?.use { it.readBytes() } ?: ByteArray(0))
            code to body
        } catch (e: Exception) {
            -1 to (e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try {
                c?.disconnect()
            } catch (e: Exception) {
            }
        }
    }

    fun login(): Boolean {
        val r = once("POST", "/api/login", mapOf("UserName" to user, "Password" to pass), 6000)
        log.append("login -> ").append(r.first).append(' ').append(r.second.take(60)).append('\n')
        return r.first in 200..399 && !r.second.trimStart().startsWith("<")
    }

    private fun looksLocked(code: Int, body: String): Boolean =
        code == 401 || code == 403 || code == 302 || body.trimStart().startsWith("<")

    /** طلب مع تسجيل دخول تلقائي وإعادة محاولة مرة واحدة. */
    fun call(method: String, path: String, params: Map<String, String> = emptyMap(), timeout: Int = 8000): Pair<Int, String> {
        var r = once(method, path, params, timeout)
        if (looksLocked(r.first, r.second)) {
            if (login()) r = once(method, path, params, timeout)
        }
        return r
    }

    fun probe(): Boolean {
        val a = call("GET", "/json/channel/current", timeout = 5000)
        if (a.first in 200..299 && a.second.contains("channel")) return true
        val b = call("GET", "/device_desc.xml", timeout = 3000)
        return b.first in 200..299 && (b.second.contains("Availink", true) || b.second.contains("WebServer", true))
    }

    /** أول بورت من القائمة بيرد بواجهة JSON. */
    fun findWebPort(ports: List<Int>): Int {
        for (p in ports.distinct()) {
            webPort = p
            cookie = null
            val r = call("GET", "/json/channel/current", timeout = 4000)
            log.append("web port ").append(p).append(" -> ").append(r.first).append('\n')
            if (r.first in 200..299 && (r.second.contains("channel") || r.second.trimStart().startsWith("{"))) return p
        }
        return webPort
    }

    fun currentService(): Int = try {
        val o = JSONObject(call("GET", "/json/channel/current", timeout = 5000).second)
        o.optJSONObject("channel_current")?.optInt("service", 1) ?: 1
    } catch (e: Exception) {
        1
    }

    /** 1 = تلفاز، 2 = راديو. */
    fun switchType(t: Int): Boolean {
        for (m in listOf("POST", "GET")) {
            val r = call(m, "/api/channel/switchtype", mapOf("servicetype" to t.toString()))
            if (r.first in 200..299) {
                for (k in 0 until 6) {
                    try {
                        Thread.sleep(450)
                    } catch (e: Exception) {
                    }
                    if (currentService() == t) return true
                }
            }
        }
        return false
    }

    private fun num(path: String): Int {
        for (m in listOf("POST", "GET")) {
            val r = call(m, path)
            if (r.first !in 200..299) continue
            val n = try {
                JSONObject(r.second).optInt("num", -1)
            } catch (e: Exception) {
                -1
            }
            if (n >= 0) return n
        }
        return -1
    }

    fun counts(): Pair<Int, Int> = num("/api/channel/servicenum") to num("/json/channel/list/num")

    /** قراءة قائمة القنوات على دفعات (الرسيفر بيرفض الطلب الكامل). */
    fun fetchList(onProgress: (Int) -> Unit, log: StringBuilder): Pair<List<RxChannel>, Map<Int, String>> {
        val all = ArrayList<RxChannel>()
        val names = HashMap<Int, String>()
        val seen = HashSet<String>()
        var start = 0
        var page = 50
        var guard = 0
        val cnt: Pair<Int, Int> = try {
            counts()
        } catch (e: Exception) {
            -1 to -1
        }
        log.append("servicenum=").append(cnt.first).append(" listnum=").append(cnt.second).append('\n')
        val target = maxOf(cnt.first, cnt.second, 0)
        while (start < 9000 && guard < 500) {
            guard++
            var got: List<RxChannel> = emptyList()
            var raw = ""
            for (m in listOf("GET", "POST")) {
                val r = call(m, "/json/channel/listrange", mapOf("start" to start.toString(), "end" to (start + page - 1).toString()), 15000)
                raw = m + " start=" + start + " end=" + (start + page - 1) + " -> " + r.first + " " + r.second.take(160)
                got = parse(r.second)
                if (got.isNotEmpty()) {
                    groupNames(r.second, names)
                    break
                }
                try {
                    Thread.sleep(250)
                } catch (e: Exception) {
                }
            }
            if (got.isEmpty()) {
                if (all.isEmpty()) {
                    log.append(raw).append('\n')
                    if (page > 10 && raw.contains("error", true)) {
                        page = if (page > 20) 20 else 10
                        continue
                    }
                }
                break
            }
            var added = 0
            for (c in got) {
                val key = c.id.toString() + "|" + c.handle + "|" + c.name
                if (seen.add(key)) {
                    all.add(c.copy(pos = all.size + 1))
                    added++
                }
            }
            onProgress(all.size)
            if (added == 0) break
            start += if (got.size < page) got.size else page
            if (target > 0 && all.size >= target) break
            try {
                Thread.sleep(120)
            } catch (e: Exception) {
            }
        }
        log.append("fetched=").append(all.size).append(" sats=").append(names.size).append('\n')
        return all to names
    }

    /** أول بورت بيرد ببث على /live/1. */
    fun findStreamPort(ports: List<Int>): Int {
        for (p in ports.distinct()) {
            if (streamOk(p)) return p
        }
        return ports.firstOrNull() ?: 9891
    }

    private fun streamOk(port: Int): Boolean {
        var c: java.net.HttpURLConnection? = null
        return try {
            val u = URL("http://" + host + ":" + port + "/live/1")
            val cn = Lan.open(u, ctx, host)
            c = cn
            cn.connectTimeout = 2000
            cn.readTimeout = 3000
            cn.instanceFollowRedirects = false
            cn.setRequestProperty("User-Agent", "IPTVmas")
            val code = cn.responseCode
            if (code !in 200..399) {
                log.append("stream ").append(port).append(" -> ").append(code).append('\n')
                return false
            }
            val buf = ByteArray(8)
            val n = try {
                cn.inputStream.read(buf)
            } catch (e: Exception) {
                -1
            }
            val isHtml = n > 0 && buf[0] == '<'.code.toByte()
            log.append("stream ").append(port).append(" -> ").append(code).append(" bytes=").append(n).append(if (isHtml) " html" else " data").append('\n')
            !isHtml
        } catch (e: Exception) {
            log.append("stream ").append(port).append(" -> ").append(e.javaClass.simpleName).append('\n')
            false
        } finally {
            try {
                c?.disconnect()
            } catch (e: Exception) {
            }
        }
    }

    fun parse(json: String): List<RxChannel> {
        val out = ArrayList<RxChannel>()
        try {
            collect(JSONTokener(json).nextValue(), out)
        } catch (e: Exception) {
        }
        return out
    }

    private fun firstStr(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.optString(k, "")
            if (v.isNotEmpty()) return v
        }
        return ""
    }

    private fun firstInt(o: JSONObject, vararg keys: String): Int {
        for (k in keys) if (o.has(k)) return o.optInt(k, -1)
        return -1
    }

    private fun collect(v: Any?, out: MutableList<RxChannel>) {
        if (v is JSONObject) {
            val name = firstStr(v, "name", "channel_name", "cname")
            if (name.isNotEmpty() && v.has("tp") && !v.has("subs") && !v.has("sub_child")) {
                out.add(
                    RxChannel(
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

    /** أسماء الأقمار من قسم subs (الأب = 0). */
    private fun groupNames(json: String, out: MutableMap<Int, String>) {
        try {
            val arr = JSONObject(json).optJSONObject("subs")?.optJSONArray("sub_child1") ?: return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optInt("parent_handle", -1) == 0) {
                    out[o.optInt("handle", -1)] = o.optString("name").filter { it.code >= 32 }.trim()
                }
            }
        } catch (e: Exception) {
        }
    }
}

/**
 * الرسيفر بيرسل أحياناً نصوصاً عربية بترميز ISO-8859-6 جوه JSON بترميز UTF-8،
 * فبنفك كل بايت مش صالح كـUTF-8 على إنه حرف عربي من ISO-8859-6.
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
            if (c < 0x80) {
                sb.append(c.toChar())
                i++
                continue
            }
            val need = when {
                c in 0xC2..0xDF -> 1
                c in 0xE0..0xEF -> 2
                c in 0xF0..0xF4 -> 3
                else -> -1
            }
            var ok = need > 0 && i + need < b.size
            if (ok) {
                for (k in 1..need) if ((b[i + k].toInt() and 0xC0) != 0x80) {
                    ok = false
                    break
                }
            }
            if (ok) {
                var cp = when (need) {
                    1 -> c and 0x1F
                    2 -> c and 0x0F
                    else -> c and 0x07
                }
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
