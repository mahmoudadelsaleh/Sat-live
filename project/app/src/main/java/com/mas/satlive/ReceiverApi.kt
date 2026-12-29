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
        /** بعد أول فشل كامل لا نعيد تجربة واجهة التبديل، ونرجع لأرقام القناة. */
        @Volatile private var switchUnsupported = false
    }

    @Volatile private var cookie: String? = null
    @Volatile var lastLogin: Resp? = null
        private set
    /** آخر عنوان اتبنى فعلاً — بيظهر في رسالة الخطأ عشان نعرف بالظبط بنحاول نوصل لفين. */
    @Volatile var lastUrl: String = ""
        private set

    fun hasCookie() = cookie != null

    private fun base() = "http://${store.host}:${store.webPort}"

    private fun enc(m: Map<String, String>) = m.entries.joinToString("&") {
        URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
    }

    private fun request(
        method: String, path: String, params: Map<String, String> = emptyMap(),
        withCookie: Boolean = true, timeoutMs: Int = 0
    ): Resp {
        var c: HttpURLConnection? = null
        return try {
            val q = if (method == "GET" && params.isNotEmpty()) "?" + enc(params) else ""
            lastUrl = base() + path + q
            val cn = URL(lastUrl).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = method
            cn.connectTimeout = if (timeoutMs > 0) minOf(3000, timeoutMs) else 4000
            cn.readTimeout = if (timeoutMs > 0) timeoutMs else 10000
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
    fun call(method: String, path: String, params: Map<String, String> = emptyMap(), timeoutMs: Int = 0): Resp {
        if (cookie == null) login()
        var r = request(method, path, params, timeoutMs = timeoutMs)
        if (r.code == 401 || r.code == 403) {
            login()
            r = request(method, path, params, timeoutMs = timeoutMs)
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
     * شعار القناة من الرسيفر. مفيش مسار موثّق للشعارات، فبنجرّب المعتاد ونرجّع أول صورة ترد.
     * لو مفيش، بترجع null والتطبيق يعرض أول حرف.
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
    /** يشيل حروف التحكم اللي بتيجي من الرسيفر في أول الأسماء (ظهرت في تشخيص جهازه). */
    fun clean(s: String): String =
        s.filter { it.code >= 32 && it.code != 127 && it.code !in 128..159 }.replace(Regex("\\s+"), " ").trim()

    fun currentChannel(): CurChannel? {
        val r = call("GET", "/json/channel/current")
        return try {
            val o = org.json.JSONObject(r.body).optJSONObject("channel_current") ?: return null
            CurChannel(
                o.optInt("channel_id", -1), clean(o.optString("channel_name", "")),
                o.optInt("tp", -1), o.optInt("service", -1)
            )
        } catch (e: Exception) { null }
    }

    /**
     * وضع الرسيفر: 1 تلفزيون، 2 راديو، -1 مش معروف.
     * القائمة اللي بيرجّعها listrange بتتبع الوضع ده، مش معامل في الطلب.
     */
    fun modeService(): Int = currentChannel()?.service ?: -1

    private fun rxModeOf(service: Int): Int = when (service) {
        2 -> 1
        1 -> 0
        else -> -1
    }

    /**
     * يبدّل وضع الرسيفر بضغطة tv_radio، وينتظر لحد ما /json/channel/current يقول الوضع الجديد.
     * مش انتظار ثابت أعمى: بنرجع أول ما الرسيفر يأكّد التغيير.
     * ولو الرسيفر مش بيقول وضعه، بنضغط مرة واحدة بس عشان ما نقلبش الوضع بالغلط.
     */
    fun switchMode(want: Int, dbg: StringBuilder? = null, stop: () -> Boolean = { false }): Boolean {
        if (want != 1 && want != 2) return false
        val before = currentChannel()
        val svc = before?.service ?: -1
        if (svc == want) {
            store.rxMode = rxModeOf(want)
            return true
        }
        if (svc == -1) {
            if (stop()) return false
            key("tv_radio")
            try { Thread.sleep(900) } catch (e: Exception) { }
            dbg?.append("الرسيفر مش بيقول وضعه (service) — ضغطت tv_radio مرة واحدة\n")
            return false
        }
        for (attempt in 1..2) {
            if (stop()) return false
            key("tv_radio")
            val end = System.currentTimeMillis() + 2500
            while (System.currentTimeMillis() < end) {
                if (stop()) return false
                try { Thread.sleep(200) } catch (e: Exception) { }
                val c = currentChannel()
                if (c != null && c.service == want) {
                    store.rxMode = rxModeOf(want)
                    dbg?.append("الوضع بقى ${if (want == 2) "راديو" else "تلفزيون"} (محاولة $attempt)\n")
                    return true
                }
            }
            dbg?.append("محاولة $attempt لتبديل الوضع ما اتأكدتش\n")
        }
        return false
    }

    /** وضع الرسيفر وقناته قبل أي تبديل، عشان نرجّعهم بالظبط زي ما كانوا. */
    data class RxState(val service: Int, val id: Int, val num: Int, val name: String)

    fun saveState(): RxState? {
        val c = currentChannel() ?: return null
        val known = store.channels.firstOrNull { c.id >= 0 && it.id == c.id }
        val num = known?.let { if (it.num > 0) it.num else it.idx } ?: -1
        return RxState(c.service, c.id, num, c.name)
    }

    /** يرجّع الوضع والقناة اللي كانوا قبل الجلب — بيتنادى في finally مهما حصل. */
    fun restoreState(st: RxState?, dbg: StringBuilder? = null) {
        if (st == null) {
            dbg?.append("مفيش حالة محفوظة نرجّعها\n")
            return
        }
        if (st.service == 1 || st.service == 2) switchMode(st.service, dbg)
        var num = st.num
        if (num <= 0) {
            num = store.channels.firstOrNull { st.id >= 0 && it.id == st.id }?.let { if (it.num > 0) it.num else it.idx } ?: -1
        }
        if (num <= 0 && st.name.isNotBlank()) {
            num = store.channels.firstOrNull { norm(it.name) == norm(st.name) }?.let { if (it.num > 0) it.num else it.idx } ?: -1
        }
        if (num > 0) {
            sendChannelNumber(num, store.okAfterDigits) { false }
            dbg?.append("رجّعت القناة رقم $num\n")
        } else {
            dbg?.append("معرفتش رقم القناة اللي كانت شغالة، رجّعت الوضع بس\n")
        }
    }

    /** عدد قنوات الخدمة الحالية: POST /api/channel/servicenum operate=getservice_num. */
    fun serviceCount(debug: StringBuilder? = null): Int? {
        for (m in listOf("POST", "GET")) {
            val r = call(m, "/api/channel/servicenum", mapOf("operate" to "getservice_num"))
            if (debug != null) debug.append("$m servicenum -> ${r.code} ${r.body.take(120)}\n")
            intField(r.body, "num")?.let { return it }
        }
        return null
    }

    /** إجمالي القنوات: POST /json/channel/list/num. */
    fun listNum(debug: StringBuilder? = null): Int? {
        for (m in listOf("POST", "GET")) {
            val r = call(m, "/json/channel/list/num")
            if (debug != null) debug.append("$m list/num -> ${r.code} ${r.body.take(120)}\n")
            intField(r.body, "num")?.let { return it }
        }
        return null
    }

    private fun intField(json: String, key: String): Int? = try {
        val o = org.json.JSONObject(json)
        if (o.has(key)) o.optInt(key, -1).takeIf { it >= 0 } else null
    } catch (e: Exception) {
        null
    }

    /**
     * قراءة قائمة القنوات مع فلتر الخدمة (service=1 تلفزيون، 2 راديو، 0 الكل، null بدون فلتر).
     * GET فقط: هذا الرسيفر يرجّع 404 على POST لـlistrange.
     */
    fun fetchList(
        service: Int?, onProgress: (Int) -> Unit, debug: StringBuilder,
        stop: () -> Boolean = { false }
    ): List<ApiChannel> {
        val all = ArrayList<ApiChannel>()
        val seen = HashSet<String>()
        var start = 0
        var page = 50
        var guard = 0
        while (start < 6000 && guard++ < 400) {
            if (stop()) break
            val params = LinkedHashMap<String, String>()
            params["start"] = start.toString()
            params["end"] = (start + page - 1).toString()
            if (service != null) params["service"] = service.toString()
            val r = call("GET", "/json/channel/listrange", params)
            debug.append("GET listrange service=$service start=$start end=${start + page - 1} -> ${r.code} ${r.body.take(100)}\n")
            if (r.code !in 200..299) break
            val got = parseChannels(r.body)
            if (got.isEmpty()) break
            var added = 0
            for (c in got) {
                val key = "${c.id}|${c.handle}|${c.name}"
                if (seen.add(key)) {
                    all.add(c.copy(pos = all.size + 1))
                    added++
                }
            }
            onProgress(all.size)
            if (added == 0) break
            if (got.size < page) page = maxOf(10, got.size)
            start += got.size.coerceAtLeast(1)
            Thread.sleep(120)
        }
        return all
    }

    private fun norm(x: String) = x.lowercase().replace(Regex("\\s+"), " ").trim()

    private fun same(cur: CurChannel, ch: Channel) =
        (ch.id >= 0 && cur.id == ch.id) || norm(cur.name) == norm(ch.name)

    /**
     * تغيير قناة الرسيفر. صيغة الطلب مستخرجة من تطبيق Sat2IP لكن غير مجرّبة،
     * فنجرّب عدة صيغ ونتحقق من النتيجة عبر /json/channel/current.
     */
    fun switchChannel(ch: Channel): SwitchResult {
        // سقف زمني: الرسيفر لو ما ردّش، ما نعلّقش الشاشة. بعد ٥ ثواني نرجع للأرقام.
        val deadline = System.currentTimeMillis() + 5000
        if (switchUnsupported) return SwitchResult(false, "switch api unsupported")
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
        var tried = 0
        for (i in order) {
            // بعد فشل أول شكلين نرجع لأرقام القنوات فورًا بدل ما نضيّع ثواني في أشكال مش مدعومة
            if (tried >= 2 && goodSwitch < 0) break
            tried++
            val (m, path) = variants[i]
            if (System.currentTimeMillis() > deadline) break
            // مهلة قصيرة: لو الرسيفر ما ردّش على طلب التبديل ما نعلّقش الشاشة ١٠ ثواني لكل محاولة
            val r = call(m, path, params, timeoutMs = 2500)
            log.append("$m $path -> ${r.code} ${r.body.take(80)}\n")
            if (r.code !in 200..299) continue
            // نتابع التغيير بخطوات 200ms لحد ثانية، مش 600ms ثابتة مرتين
            val end = minOf(System.currentTimeMillis() + 1000, deadline)
            while (System.currentTimeMillis() < end) {
                try { Thread.sleep(200) } catch (e: Exception) { }
                val cur = currentChannel()
                if (cur != null && same(cur, ch)) {
                    goodSwitch = i
                    return SwitchResult(true, log.toString())
                }
            }
            log.append("   (لم تتغير القناة الحالية)\n")
        }
        switchUnsupported = true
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
            if (r.code !in 200..399) all = false
            try { Thread.sleep(150) } catch (e: Exception) { }
        }
        if (ok && !stale()) key("enter")
        return all
    }

    private val keyMethod = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** أمر ريموت. نحفظ الطريقة التي نجحت لكل زر حتى لا نجرّبها كل مرة. */
    fun key(name: String): Resp {
        val cached = keyMethod[name]
        if (cached != null) {
            val r = call(cached, "/api/ir/$name")
            if (r.code in 200..399) return r
        }
        var r = call("GET", "/api/ir/$name")
        if (r.code == 404 || r.code == 405 || r.code == 400 || r.code == 501) {
            r = call("POST", "/api/ir/$name")
            if (r.code in 200..399) keyMethod[name] = "POST"
        } else if (r.code in 200..399) {
            keyMethod[name] = "GET"
        }
        return r
    }

    /**
     * طرق قراءة الراديو بالترتيب. بعض رسيفرات Availink تعتبر type=1 هو التلفزيون
     * وتعيد قائمة التلفزيون عند طلب الراديو، لذلك نبدأ بـtype=2 ونتحقق من كل رد.
     */
    private val radioCands: List<Pair<String, Map<String, String>>> = listOf(
        "/json/channel/listrange" to mapOf("type" to "2"),
        "/json/channel/listrange" to mapOf("type" to "1"),
        "/json/channel/listrange" to mapOf("is_radio" to "1"),
        "/json/channel/listrange" to mapOf("radio" to "1"),
        "/json/channel/radio/list" to emptyMap(),
        "/json/channel/listradio" to emptyMap(),
        "/json/channel/list/radio" to emptyMap()
    )
    @Volatile private var radioPath = -1

    private fun endpoints(radio: Boolean): List<Pair<String, Map<String, String>>> {
        if (!radio) return listOf("/json/channel/listrange" to emptyMap())
        val i = radioPath
        return if (i in radioCands.indices) listOf(radioCands[i]) + radioCands.filterIndexed { k, _ -> k != i } else radioCands
    }

    private fun rememberEndpoint(radio: Boolean, path: String, params: Map<String, String>) {
        if (!radio) return
        val i = radioCands.indexOfFirst { it.first == path && it.second == params }
        if (i >= 0) radioPath = i
    }

    /**
     * هل هذا الرد هو قائمة التلفزيون نفسها؟ يحدث لما يتجاهل الرسيفر معامل الراديو،
     * وساعتها كانت محطات الراديو تظهر بأسماء قنوات التلفزيون.
     */
    private fun looksLikeTv(got: List<ApiChannel>, tvNames: Set<String>): Boolean {
        if (tvNames.isEmpty() || got.isEmpty()) return false
        val hits = got.count { tvNames.contains(norm(it.name)) }
        return hits * 4 >= got.size * 3
    }

    /** أسماء القنوات مطبَّعة للمقارنة. */
    fun normalizedNames(list: List<ApiChannel>): Set<String> = list.map { norm(it.name) }.toSet()

    /** قراءة قائمة القنوات على دفعات (الرسيفر يرفض الطلب الكامل: too much channel num). */
    fun fetchChannels(
        onProgress: (Int) -> Unit, debug: StringBuilder,
        satOut: MutableMap<Int, String>? = null, radio: Boolean = false,
        avoidNames: Set<String> = emptySet()
    ): List<ApiChannel> {
        val all = ArrayList<ApiChannel>()
        val groupNames = HashMap<Int, String>()
        val seen = HashSet<String>()
        var start = 0
        var page = 50
        var guard = 0
        while (start < 6000 && guard++ < 400) {
            var got: List<ApiChannel> = emptyList()
            var raw = ""
            var accepted: Pair<String, Map<String, String>>? = null
            for (cand in endpoints(radio)) {
                if (got.isNotEmpty()) break
                val path = cand.first
                val extra = cand.second
                val params = LinkedHashMap<String, String>()
                params["start"] = start.toString()
                params["end"] = (start + page - 1).toString()
                params.putAll(extra)
                for (method in listOf("GET", "POST")) {
                    val r = call(method, path, params)
                    raw = "$method $path $extra start=$start end=${start + page - 1} -> ${r.code} ${r.body}"
                    val parsed = parseChannels(r.body)
                    if (parsed.isNotEmpty()) {
                        if (radio && looksLikeTv(parsed, avoidNames)) {
                            debug.append("تجاهل $path $extra: أعاد قائمة التلفزيون\n")
                        } else {
                            got = parsed
                            accepted = cand
                            groupNames(r.body, groupNames)
                        }
                        break
                    }
                    Thread.sleep(150)
                }
            }
            if (got.isNotEmpty() && accepted != null) rememberEndpoint(radio, accepted.first, accepted.second)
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
                if (seen.add(key)) { all.add(c.copy(pos = all.size + 1, isRadio = c.isRadio || radio)); added++ }
            }
            onProgress(all.size)
            // صفحة بلا جديد = نهاية القائمة. الصفحة القصيرة ليست نهاية.
            if (added == 0) break
            if (got.size < page) page = maxOf(10, got.size)
            start += got.size.coerceAtLeast(1)
            Thread.sleep(120)
        }
        if (satOut != null) {
            val tpSat = HashMap<Int, Int>()
            for (c in all) if (c.sat >= 0 && c.tp >= 0) tpSat[c.tp shr 16] = c.sat
            for ((hi, h) in tpSat) groupNames[h]?.let { satOut[hi] = it }
        }
        return all
    }

    /**
     * عدد القنوات على الرسيفر من رد صغير جداً (start=0,end=0)، أو null لو الرسيفر لا يرسله.
     * نستخدمه حتى لا نجلب القوائم مرتين بلا تغيير.
     */
    fun fetchCount(radio: Boolean): Int? {
        val cands = if (radio) {
            val list = ArrayList<Pair<String, Map<String, String>>>()
            if (radioPath in radioCands.indices) list.add(radioCands[radioPath])
            for (c in radioCands) if (!list.contains(c)) list.add(c)
            list
        } else {
            listOf("/json/channel/listrange" to emptyMap<String, String>())
        }
        for ((path, extra) in cands) {
            val params = LinkedHashMap<String, String>()
            params["start"] = "0"
            params["end"] = "0"
            params.putAll(extra)
            for (method in listOf("GET", "POST")) {
                val r = call(method, path, params)
                if (r.code !in 200..299) continue
                val n = totalFrom(r.body)
                if (n != null) return n
            }
        }
        return null
    }

    private fun totalFrom(json: String): Int? = try {
        findTotal(org.json.JSONTokener(json).nextValue(), 0)
    } catch (e: Exception) {
        null
    }

    /** يبحث عن حقل عدد القنوات في أعلى الرد وفي كائناته الفرعية (بلا مصفوفات). */
    private fun findTotal(v: Any?, depth: Int): Int? {
        if (v !is org.json.JSONObject || depth > 2) return null
        for (k in listOf("total", "total_num", "channel_total", "channel_num", "count", "channels")) {
            if (v.has(k)) {
                val x = v.optInt(k, -1)
                if (x >= 0) return x
            }
        }
        val it = v.keys()
        while (it.hasNext()) {
            val child = v.opt(it.next())
            if (child is org.json.JSONObject) {
                val r = findTotal(child, depth + 1)
                if (r != null) return r
            }
        }
        return null
    }

    /** أسماء مجموعات الأقمار من قسم subs (الأب = 0). */
    private fun groupNames(json: String, out: MutableMap<Int, String>) {
        try {
            val arr = org.json.JSONObject(json).optJSONObject("subs")?.optJSONArray("sub_child1") ?: return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optInt("parent_handle", -1) == 0) {
                    out[o.optInt("handle", -1)] = clean(o.optString("name"))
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
            val name = clean(firstStr(v, "name", "channel_name", "cname"))
            if (name.isNotEmpty() && v.has("tp") && !v.has("subs") && !v.has("sub_child")) {
                out.add(
                    ApiChannel(
                        0, firstInt(v, "id", "channel_id", "cid"), name,
                        firstInt(v, "handle"), firstInt(v, "tp"),
                        v.optJSONArray("sub_child_handle")?.optInt(0, -1) ?: -1,
                        v.optInt("is_radio", -1) == 1 || v.optInt("radio", -1) == 1 || v.optInt("service", -1) == 2,
                        v.optInt("service", -1)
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

data class ApiChannel(
    val pos: Int, val id: Int, val name: String, val handle: Int, val tp: Int,
    val sat: Int = -1, val isRadio: Boolean = false,
    /** الخدمة كما يرسلها الرسيفر: 1 تلفزيون، 2 راديو (أو -1 لو مش موجودة). */
    val service: Int = -1
)

data class SwitchResult(val ok: Boolean, val log: String)
data class CurChannel(val id: Int, val name: String, val tp: Int, val service: Int = -1)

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
