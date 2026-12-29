package com.mas.satlive

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** بروتوكولات الرسيفرات المدعومة. */
object Protocols {
    const val AVAILINK = "availink"
    const val ENIGMA2 = "enigma2"
    const val GX6605 = "gx6605"
    const val M3U = "m3u"
    const val CUSTOM = "custom"

    val all = listOf(AVAILINK, ENIGMA2, GX6605, M3U, CUSTOM)

    fun label(p: String): String = when (p) {
        AVAILINK -> "Availink / Sat2IP"
        ENIGMA2 -> "Enigma2 (Dreambox/Vu+)"
        GX6605 -> "GX6605 (Qmax وأمثاله)"
        M3U -> "قائمة M3U"
        else -> "مخصص"
    }

    /** Availink هو الوحيد اللي اتجرّب على رسيفر حقيقي؛ الباقي غير مؤكد. */
    fun verified(p: String): Boolean = p == AVAILINK
}

/** أمر ريموت واحد: طلب HTTP أو سطر على TCP. */
data class Cmd(
    val kind: String = "http",       // http | tcp
    val method: String = "GET",      // لـhttp
    val path: String = "",           // لـhttp: /api/ir/power
    val line: String = ""            // لـtcp: سطر يُرسل للرسيفر
)

data class ReceiverProfile(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val host: String,
    val port: Int,
    val protocol: String,
    val template: String,
    val controlPort: Int = 0,
    val commands: Map<String, Cmd> = emptyMap()
)

/**
 * بروفايلات الرسيفر: تُحفظ في SharedPreferences مستقلة، عدة بروفايلات مع بروفايل نشط واحد.
 * قالب الرابط يدعم {ip} {port} {ch} {id} {sid} {freq}.
 */
object Profiles {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("satlive_profiles", Context.MODE_PRIVATE)

    fun list(ctx: Context): MutableList<ReceiverProfile> {
        val out = mutableListOf<ReceiverProfile>()
        val raw = prefs(ctx).getString("list", "") ?: ""
        if (raw.isBlank()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val cmds = HashMap<String, Cmd>()
                o.optJSONObject("commands")?.let { c ->
                    val it = c.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val v = c.optJSONObject(k) ?: continue
                        cmds[k] = Cmd(
                            v.optString("kind", "http"),
                            v.optString("method", "GET"),
                            v.optString("path", ""),
                            v.optString("line", "")
                        )
                    }
                }
                out.add(
                    ReceiverProfile(
                        o.optString("id", UUID.randomUUID().toString().take(8)),
                        o.optString("name", "رسيفر"),
                        o.optString("host", ""),
                        o.optInt("port", 9890),
                        o.optString("protocol", Protocols.AVAILINK),
                        o.optString("template", defaultTemplate(o.optString("protocol", Protocols.AVAILINK))),
                        o.optInt("controlPort", 0),
                        cmds
                    )
                )
            }
        } catch (e: Exception) { }
        return out
    }

    fun save(ctx: Context, list: List<ReceiverProfile>) {
        val arr = JSONArray()
        for (p in list) {
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("host", p.host)
            o.put("port", p.port)
            o.put("protocol", p.protocol)
            o.put("template", p.template)
            o.put("controlPort", p.controlPort)
            val cmds = JSONObject()
            for ((k, v) in p.commands) {
                cmds.put(k, JSONObject().put("kind", v.kind).put("method", v.method).put("path", v.path).put("line", v.line))
            }
            o.put("commands", cmds)
            arr.put(o)
        }
        prefs(ctx).edit().putString("list", arr.toString()).apply()
    }

    fun activeId(ctx: Context): String = prefs(ctx).getString("active", "") ?: ""

    fun setActive(ctx: Context, id: String) {
        prefs(ctx).edit().putString("active", id).apply()
    }

    /**
     * آيبي الرسيفر هو المصدر الوحيد للعنوان: أي تغيير في الشبكة أو في آيبي الرسيفر بيتحدّث
     * في البروفايل النشط فوراً، فما يفضلش أي رابط بث أو تحكّم معلّق على العنوان القديم.
     */
    fun syncHost(ctx: Context, host: String) {
        val h = host.trim()
        if (h.isEmpty()) return
        try {
            val cur = active(ctx) ?: return
            if (cur.host == h) return
            val all = list(ctx)
            val i = all.indexOfFirst { it.id == cur.id }
            if (i < 0) return
            all[i] = all[i].copy(host = h)
            save(ctx, all)
        } catch (e: Exception) { }
    }

    fun active(ctx: Context): ReceiverProfile? {
        val l = list(ctx)
        val id = activeId(ctx)
        return l.firstOrNull { it.id == id } ?: l.firstOrNull()
    }

    fun upsert(ctx: Context, p: ReceiverProfile) {
        val l = list(ctx)
        val i = l.indexOfFirst { it.id == p.id }
        if (i >= 0) l[i] = p else l.add(p)
        save(ctx, l)
        if (activeId(ctx).isBlank()) setActive(ctx, p.id)
    }

    fun remove(ctx: Context, id: String) {
        val l = list(ctx)
        l.removeAll { it.id == id }
        save(ctx, l)
        if (activeId(ctx) == id) setActive(ctx, l.firstOrNull()?.id ?: "")
    }

    fun defaultTemplate(protocol: String): String = when (protocol) {
        Protocols.ENIGMA2 -> "http://{ip}:{port}/1:0:0:{sid}:0:0:0:0:0:0:"
        Protocols.GX6605 -> "http://{ip}:{port}/live/{ch}"
        Protocols.M3U -> "{ip}"
        else -> "http://{ip}:{port}/live/{id}"
    }

    fun defaultPort(protocol: String): Int = when (protocol) {
        Protocols.ENIGMA2 -> 8001
        Protocols.GX6605 -> 8080
        Protocols.M3U -> 80
        else -> 9890
    }

    fun defaultControlPort(protocol: String): Int = when (protocol) {
        Protocols.ENIGMA2 -> 80
        Protocols.GX6605 -> 20000
        else -> 0
    }

    /** رابط بث قناة واحدة من قالب البروفايل. */
    fun buildUrl(p: ReceiverProfile, ch: Channel): String {
        val chNum = if (ch.num > 0) ch.num else ch.idx
        val idNum = if (ch.id >= 0) ch.id else ch.idx
        return p.template
            .replace("{ip}", p.host)
            .replace("{port}", p.port.toString())
            .replace("{ch}", chNum.toString())
            .replace("{id}", idNum.toString())
            .replace("{sid}", if (ch.sid.isNotBlank()) ch.sid else idNum.toString())
            .replace("{freq}", if (ch.tp >= 0) ch.tp.toString() else "0")
    }

    fun preset(name: String, host: String, port: Int, protocol: String): ReceiverProfile =
        ReceiverProfile(
            UUID.randomUUID().toString().take(8),
            name, host,
            if (port > 0) port else defaultPort(protocol),
            protocol,
            defaultTemplate(protocol),
            defaultControlPort(protocol),
            commandsFor(protocol)
        )

    // ───── خرائط الأوامر الجاهزة لكل بروتوكول ─────

    private val availinkKeys = listOf(
        "power", "mute", "channel_up", "channel_down", "volumn_up", "volumn_down",
        "up", "down", "left", "right", "enter", "menu", "exit", "info", "tv_radio",
        "epg", "fav", "recall", "audio", "subtitle", "text", "sat", "play", "pause", "stop",
        "record", "rewind", "fast_forward", "previous", "next", "pageup", "pagedown",
        "source", "vfmt", "mixer", "red", "green", "yellow", "blue",
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"
    )

    /** أكواد Enigma2 على /web/remotecontrol — غير مؤكدة على جهازه. */
    private val enigma2Codes = linkedMapOf(
        "up" to 103, "down" to 108, "left" to 105, "right" to 106, "enter" to 352,
        "menu" to 139, "exit" to 174, "info" to 137, "mute" to 113,
        "volumn_up" to 115, "volumn_down" to 114, "channel_up" to 402, "channel_down" to 403,
        "play" to 207, "pause" to 119, "stop" to 128, "record" to 167,
        "rewind" to 168, "fast_forward" to 208,
        "red" to 398, "green" to 399, "yellow" to 400, "blue" to 401,
        "zero" to 11, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9
    )

    /** أسماء أوامر GX6605 على منفذ TCP 20000 — غير مؤكدة تماماً. */
    private val gxKeys = listOf(
        "power", "menu", "exit", "up", "down", "left", "right", "enter",
        "channel_up", "channel_down", "volumn_up", "volumn_down", "mute", "info", "tv_radio",
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"
    )

    fun commandsFor(protocol: String): Map<String, Cmd> {
        val m = LinkedHashMap<String, Cmd>()
        when (protocol) {
            Protocols.AVAILINK -> for (k in availinkKeys) m[k] = Cmd("http", "GET", "/api/ir/$k", "")
            Protocols.ENIGMA2 -> for ((k, code) in enigma2Codes) {
                m[k] = Cmd("http", "GET", "/web/remotecontrol?command=$code", "")
            }
            Protocols.GX6605 -> for (k in gxKeys) m[k] = Cmd("tcp", "GET", "", "KEY_" + k.uppercase())
            else -> { }
        }
        return m
    }

    fun noteFor(protocol: String): String = when (protocol) {
        Protocols.AVAILINK -> "Availink: مُجرّب على رسيفر حقيقي في النسخ السابقة."
        Protocols.ENIGMA2 -> "Enigma2: الأوامر على /web/remotecontrol بأكواد Enigma2 المعروفة، لكنها غير مؤكدة على جهازك. جرّب زر واحد أولاً من شاشة الريموت المبرمج."
        Protocols.GX6605 -> "GX6605: صيغة أوامر منفذ 20000 غير موثّقة، والأوامر هنا تخمين أولي. عدّلها من شاشة الريموت المبرمج حتى تجد الصيغة اللي يستجيب لها رسيفرك."
        Protocols.M3U -> "M3U: القنوات تُقرأ من ملف قائمة، ولا يوجد تحكم بالريموت."
        else -> "بروتوكول مخصص: اكتب أوامر الريموت بنفسك، وكل شيء هنا غير مؤكد."
    }
}
