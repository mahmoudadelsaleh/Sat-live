package com.mas.satipmas.activator

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** سجل الأكواد الصادرة، محفوظ على الجهاز فقط. */
data class Rec(
    val device: String,
    val plan: String,
    val days: Int,
    val viewing: Boolean,
    val issuedMs: Long,
    val code: String
)

object History {

    private const val PREFS = "activator_history"
    private const val KEY = "items"
    private const val MAX = 300

    fun load(ctx: Context): List<Rec> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Rec(
                    device = o.optString("device"),
                    plan = o.optString("plan"),
                    days = o.optInt("days"),
                    viewing = o.optBoolean("viewing"),
                    issuedMs = o.optLong("issuedMs"),
                    code = o.optString("code")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(ctx: Context, rec: Rec) {
        val list = ArrayList<Rec>(load(ctx))
        list.add(0, rec)
        while (list.size > MAX) list.removeAt(list.size - 1)
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject()
                    .put("device", r.device)
                    .put("plan", r.plan)
                    .put("days", r.days)
                    .put("viewing", r.viewing)
                    .put("issuedMs", r.issuedMs)
                    .put("code", r.code)
            )
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
