package com.mas.iptvmas

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** طلبات الشبكة وجلب قوائم IPTV (Xtream وملفات m3u). */
object Net {
    private const val UA = "IPTVmas/1.0 (Android)"

    fun text(url: String, timeoutMs: Int = 20000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 10000
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "*/*")
            val code = c.responseCode
            val st = if (code < 400) c.inputStream else c.errorStream
            val bytes = st?.use { it.readBytes() } ?: ByteArray(0)
            if (code >= 400) throw RuntimeException("HTTP " + code)
            String(bytes, Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun base(host: String, port: String): String {
        var h = host.trim().trimEnd('/')
        if (h.isEmpty()) return ""
        if (!h.startsWith("http://") && !h.startsWith("https://")) h = "http://" + h
        val after = h.substringAfter("://")
        if (port.isNotBlank() && !after.contains(":")) h = h + ":" + port.trim()
        return h.trimEnd('/')
    }

    fun xtreamChannels(s: Source): List<Channel> {
        val base = base(s.host, s.port)
        if (base.isEmpty()) return emptyList()
        val q = "username=" + enc(s.user) + "&password=" + enc(s.pass)
        val cats = HashMap<String, String>()
        try {
            val arr = JSONArray(text(base + "/player_api.php?" + q + "&action=get_live_categories"))
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                cats[o.optString("category_id")] = o.optString("category_name")
            }
        } catch (e: Exception) {
        }
        val arr = JSONArray(text(base + "/player_api.php?" + q + "&action=get_live_streams"))
        val out = ArrayList<Channel>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("stream_id", "")
            if (id.isEmpty()) continue
            val name = o.optString("name", "").trim().ifBlank { "CH " + id }
            val group = cats[o.optString("category_id")] ?: ""
            val logo = o.optString("stream_icon", "")
            val num = o.optInt("num", 0)
            out.add(Channel(name, base + "/live/" + s.user + "/" + s.pass + "/" + id + ".m3u8", group, num, logo))
        }
        return out
    }
}
