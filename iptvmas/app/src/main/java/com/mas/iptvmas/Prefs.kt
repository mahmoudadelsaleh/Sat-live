package com.mas.iptvmas

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("iptvmas", Context.MODE_PRIVATE)

    var sources: List<Source>
        get() = try {
            val a = JSONArray(sp.getString("sources", "[]") ?: "[]")
            val out = ArrayList<Source>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                out.add(
                    Source(
                        o.optString("id"), o.optString("type"), o.optString("name"),
                        o.optString("host"), o.optString("port"), o.optString("user"),
                        o.optString("pass"), o.optString("url")
                    )
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
        set(v) {
            val a = JSONArray()
            for (s in v) {
                a.put(
                    JSONObject().apply {
                        put("id", s.id); put("type", s.type); put("name", s.name)
                        put("host", s.host); put("port", s.port); put("user", s.user)
                        put("pass", s.pass); put("url", s.url)
                    }
                )
            }
            sp.edit().putString("sources", a.toString()).apply()
        }

    var activeSourceId: String
        get() = sp.getString("active", "") ?: ""
        set(v) {
            sp.edit().putString("active", v).apply()
        }

    var receiverHost: String
        get() = sp.getString("rx_host", "") ?: ""
        set(v) {
            sp.edit().putString("rx_host", v).apply()
        }

    var receiverWebPort: Int
        get() = sp.getInt("rx_wport", 9890)
        set(v) {
            sp.edit().putInt("rx_wport", v).apply()
        }

    var receiverStreamPort: Int
        get() = sp.getInt("rx_sport", 9891)
        set(v) {
            sp.edit().putInt("rx_sport", v).apply()
        }

    var receiverUser: String
        get() = sp.getString("rx_user", "root") ?: "root"
        set(v) {
            sp.edit().putString("rx_user", v).apply()
        }

    var receiverPass: String
        get() = sp.getString("rx_pass", "root") ?: "root"
        set(v) {
            sp.edit().putString("rx_pass", v).apply()
        }

    fun activeSource(): Source? {
        val all = sources
        return all.firstOrNull { it.id == activeSourceId } ?: all.firstOrNull()
    }

    fun addSource(s: Source) {
        sources = sources.filter { it.id != s.id } + s
        activeSourceId = s.id
    }

    fun removeSource(id: String) {
        sources = sources.filter { it.id != id }
        try {
            channelCache(id).delete()
        } catch (e: Exception) {
        }
        if (activeSourceId == id) activeSourceId = sources.firstOrNull()?.id ?: ""
    }

    private fun channelCache(id: String): File = File(app.filesDir, "channels_$id.json")

    fun saveChannels(id: String, list: List<Channel>) {
        try {
            val a = JSONArray()
            for (c in list) {
                a.put(
                    JSONArray().apply {
                        put(c.name); put(c.url); put(c.group); put(c.num); put(c.logo)
                        put(c.opts.joinToString("\n"))
                    }
                )
            }
            channelCache(id).writeText(a.toString())
        } catch (e: Exception) {
        }
    }

    fun loadChannels(id: String): List<Channel> = try {
        val f = channelCache(id)
        if (!f.exists()) emptyList() else {
            val a = JSONArray(f.readText())
            val out = ArrayList<Channel>()
            for (i in 0 until a.length()) {
                val r = a.optJSONArray(i) ?: continue
                val o = r.optString(5)
                val opts = if (o.isBlank()) emptyList() else o.split("\n").filter { it.isNotBlank() }
                out.add(Channel(r.optString(0), r.optString(1), r.optString(2), r.optInt(3), r.optString(4), opts))
            }
            out
        }
    } catch (e: Exception) {
        emptyList()
    }

    var cacheMs: Int
        get() = sp.getInt("cache_ms", 1500)
        set(v) {
            sp.edit().putInt("cache_ms", v.coerceIn(300, 30000)).apply()
        }

    var liveMs: Int
        get() = sp.getInt("live_ms", 1500)
        set(v) {
            sp.edit().putInt("live_ms", v.coerceIn(300, 30000)).apply()
        }

    var clockFix: Boolean
        get() = sp.getBoolean("clock_fix", false)
        set(v) {
            sp.edit().putBoolean("clock_fix", v).apply()
        }

    var swDecode: Boolean
        get() = sp.getBoolean("sw_decode", false)
        set(v) {
            sp.edit().putBoolean("sw_decode", v).apply()
        }

    private fun favSet(): MutableSet<String> {
        val out = HashSet<String>()
        val raw = sp.getString("favs", "") ?: ""
        for (l in raw.split("\n")) if (l.isNotBlank()) out.add(l)
        return out
    }

    fun isFav(key: String): Boolean = favSet().contains(key)

    fun toggleFav(key: String): Boolean {
        val s = favSet()
        val now = if (s.contains(key)) {
            s.remove(key)
            false
        } else {
            s.add(key)
            true
        }
        sp.edit().putString("favs", s.joinToString("\n")).apply()
        return now
    }

    fun favCount(): Int = favSet().size

    var pin: String
        get() = sp.getString("pin", "") ?: ""
        set(v) {
            sp.edit().putString("pin", v).apply()
        }

    var lockAll: Boolean
        get() = sp.getBoolean("lock_all", false)
        set(v) {
            sp.edit().putBoolean("lock_all", v).apply()
        }

    private fun lockSet(): MutableSet<String> {
        val out = HashSet<String>()
        val raw = sp.getString("locked", "") ?: ""
        for (l in raw.split("\n")) if (l.isNotBlank()) out.add(l)
        return out
    }

    fun isLocked(key: String): Boolean = lockAll || lockSet().contains(key)

    fun toggleLock(key: String): Boolean {
        val s = lockSet()
        val now = if (s.contains(key)) {
            s.remove(key)
            false
        } else {
            s.add(key)
            true
        }
        sp.edit().putString("locked", s.joinToString("\n")).apply()
        return now
    }

    fun lockedCount(): Int = lockSet().size

    fun exportsDir(): File = File(app.filesDir, "exports").apply { if (!exists()) mkdirs() }

    var exports: List<Export>
        get() = try {
            val a = JSONArray(sp.getString("exports", "[]") ?: "[]")
            val out = ArrayList<Export>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val p = o.optString("path")
                if (p.isNotBlank() && File(p).exists()) {
                    out.add(Export(o.optString("name"), p, o.optString("host"), o.optInt("port"), o.optInt("count"), o.optLong("at")))
                }
            }
            out.sortedByDescending { it.at }
        } catch (e: Exception) {
            emptyList()
        }
        set(v) {
            val a = JSONArray()
            for (e in v) {
                a.put(
                    JSONObject().apply {
                        put("name", e.name); put("path", e.path); put("host", e.host)
                        put("port", e.port); put("count", e.count); put("at", e.at)
                    }
                )
            }
            sp.edit().putString("exports", a.toString()).apply()
        }

    fun addExport(e: Export) {
        exports = exports.filter { it.path != e.path } + e
    }

    fun removeExport(path: String) {
        exports = exports.filter { it.path != path }
        try {
            File(path).delete()
        } catch (e: Exception) {
        }
    }
}
