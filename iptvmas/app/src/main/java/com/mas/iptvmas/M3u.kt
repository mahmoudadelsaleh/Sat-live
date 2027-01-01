package com.mas.iptvmas

/** قراءة وكتابة ملفات m3u / m3u8. */
object M3u {
    fun parse(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var name = ""
        var group = ""
        var logo = ""
        var num = 0
        val opts = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val l = raw.trim().trim('\uFEFF', '\u200B')
            if (l.isEmpty()) continue
            if (l.startsWith("#EXTINF", true)) {
                val head = l.substringBefore(',')
                group = attr(head, "group-title")
                logo = attr(head, "tvg-logo")
                num = attr(head, "tvg-chno").toIntOrNull() ?: 0
                name = l.substringAfter(',', "").trim()
            } else if (l.startsWith("#EXTGRP", true)) {
                group = l.substringAfter(':').trim()
            } else if (l.startsWith("#EXTVLCOPT:", true)) {
                val o = l.substringAfter(':').trim()
                if (o.isNotEmpty()) opts.add(":" + o)
            } else if (l.startsWith("#EXTHTTP:", true)) {
                try {
                    val j = org.json.JSONObject(l.substringAfter(':'))
                    val ua = j.optString("User-Agent", "")
                    if (ua.isNotBlank()) opts.add(":http-user-agent=" + ua)
                    val ref = j.optString("Referer", "")
                    if (ref.isNotBlank()) opts.add(":http-referrer=" + ref)
                } catch (e: Exception) {
                }
            } else if (!l.startsWith("#")) {
                val n = name.ifBlank { l.substringAfterLast('/').substringBefore('?') }
                out.add(Channel(n, l, group, num, logo, ArrayList(opts)))
                name = ""
                group = ""
                logo = ""
                num = 0
                opts.clear()
            }
        }
        return out
    }

    private fun attr(head: String, key: String): String {
        val m = Regex("(?i)" + key + "=\"([^\"]*)\"").find(head) ?: return ""
        return m.groupValues[1]
    }

    fun build(channels: List<Channel>): String {
        val sb = StringBuilder("#EXTM3U\n")
        for (c in channels) {
            sb.append("#EXTINF:-1")
            if (c.num > 0) sb.append(" tvg-chno=\"").append(c.num).append('"')
            if (c.group.isNotBlank()) sb.append(" group-title=\"").append(c.group).append('"')
            if (c.logo.isNotBlank()) sb.append(" tvg-logo=\"").append(c.logo).append('"')
            sb.append(',').append(c.name).append('\n')
            for (o in c.opts) if (o.startsWith(":")) sb.append("#EXTVLCOPT:").append(o.substring(1)).append('\n')
            sb.append(c.url).append('\n')
        }
        return sb.toString()
    }

    /** يغيّر الآيبي (والبورت) في كل روابط الملف ويعيد كتابته. */
    fun rewriteHost(text: String, host: String, port: Int): String {
        val to = "http://" + host + ":" + port
        var out = Regex("(?i)http://[^/\\s]+").replace(text, to)
        out = Regex("(?m)^#\\s*الرسيفر:.*$").replace(out, "# الرسيفر: " + host + ":" + port)
        return out
    }

    private val supDigits = arrayOf("⁰", "¹", "²", "³", "⁴", "⁵", "⁶", "⁷", "⁸", "⁹")

    fun sup(n: Int): String {
        val sb = StringBuilder()
        for (ch in n.toString()) sb.append(supDigits[ch - '0'])
        return sb.toString()
    }
}
