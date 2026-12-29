package com.mas.satlive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** معلومات تردد القمر لتردد (TP) معيّن، مقروءة من جدول NIT داخل البث. */
data class TpInfo(val freq: Int, val pol: String, val sr: Int, val orbit10: Int, val west: Boolean)

fun satLabel(orbit10: Int, west: Boolean): String {
    val deg = String.format(java.util.Locale.US, "%.1f°%s", orbit10 / 10.0, if (west) "W" else "E")
    val key = if (west) -orbit10 else orbit10
    val name = when (key) {
        -70 -> "Nilesat 201 / Eutelsat 7 West A"
        -50 -> "Eutelsat 5 West A"
        48 -> "Astra 4A / SES-5"
        90 -> "Eutelsat 9B"
        100 -> "Eutelsat 10A"
        130 -> "Hot Bird"
        160 -> "Eutelsat 16A"
        192 -> "Astra 1"
        215 -> "Eutelsat 21B"
        260 -> "Badr / Arabsat"
        282 -> "Astra 2"
        360 -> "Eutelsat 36B"
        390 -> "Hellas Sat"
        420 -> "Türksat"
        525 -> "Yahsat 1A"
        else -> ""
    }
    return if (name.isEmpty()) deg else "$deg  $name"
}

/** يجمّع أقسام PSI (PAT/NIT) من حزم TS. */
class SectionAsm {
    private val bo = ByteArrayOutputStream()

    fun push(pusi: Boolean, p: ByteArray, off: Int, len: Int, out: (ByteArray) -> Unit) {
        if (len <= 0) return
        if (pusi) {
            val ptr = p[off].toInt() and 0xFF
            if (bo.size() > 0 && ptr > 0) {
                bo.write(p, off + 1, minOf(ptr, len - 1))
                drain(out)
            }
            bo.reset()
            val start = off + 1 + ptr
            if (start < off + len) bo.write(p, start, off + len - start)
        } else if (bo.size() > 0) {
            bo.write(p, off, len)
        }
        drain(out)
    }

    private fun drain(out: (ByteArray) -> Unit) {
        while (true) {
            val b = bo.toByteArray()
            if (b.size < 3) return
            if ((b[0].toInt() and 0xFF) == 0xFF) { bo.reset(); return }
            val total = 3 + (((b[1].toInt() and 0x0F) shl 8) or (b[2].toInt() and 0xFF))
            if (b.size < total) return
            out(b.copyOf(total))
            bo.reset()
            if (b.size > total) bo.write(b, total, b.size - total)
        }
    }
}

object TpSniffer {
    private val lock = Any()
    private var busy = false
    private val last = HashMap<Int, Long>()

    /** يقرأ بث القناة الحالية ويستخرج تردد وقمر الـTP. ينادي done مرة واحدة (أو لا ينادي لو قراءة أخرى جارية). */
    fun fetch(store: Store, tp: Int, done: (TpInfo?) -> Unit) {
        val now = System.currentTimeMillis()
        var recentlyTried = false
        synchronized(lock) {
            if (busy) return
            if ((last[tp] ?: 0L) + 120_000L > now) recentlyTried = true else { busy = true; last[tp] = now }
        }
        if (recentlyTried) { done(null); return }
        Thread {
            var res: TpInfo? = null
            try { res = sniff(store.url(0)) } catch (e: Exception) { }
            synchronized(lock) { busy = false }
            if (res != null) store.saveTpInfo(tp, res)
            done(res)
        }.start()
    }

    private fun bcd(s: ByteArray, off: Int, nBytes: Int): Long {
        var v = 0L
        for (i in 0 until nBytes) {
            val b = s[off + i].toInt() and 0xFF
            v = v * 100 + ((b shr 4) and 0xF) * 10 + (b and 0xF)
        }
        return v
    }

    private fun parseNit(s: ByteArray, out: MutableMap<Int, TpInfo>) {
        val tid = s[0].toInt() and 0xFF
        if ((tid != 0x40 && tid != 0x41) || s.size < 16) return
        var p = 8
        val netLen = ((s[p].toInt() and 0x0F) shl 8) or (s[p + 1].toInt() and 0xFF)
        p += 2 + netLen
        if (p + 2 > s.size) return
        val loopLen = ((s[p].toInt() and 0x0F) shl 8) or (s[p + 1].toInt() and 0xFF)
        p += 2
        val end = minOf(p + loopLen, s.size - 4)
        while (p + 6 <= end) {
            val tsid = ((s[p].toInt() and 0xFF) shl 8) or (s[p + 1].toInt() and 0xFF)
            val dl = ((s[p + 4].toInt() and 0x0F) shl 8) or (s[p + 5].toInt() and 0xFF)
            var q = p + 6
            val dEnd = minOf(q + dl, end)
            while (q + 2 <= dEnd) {
                val tag = s[q].toInt() and 0xFF
                val len = s[q + 1].toInt() and 0xFF
                if (tag == 0x43 && len >= 11 && q + 13 <= s.size) {
                    val d = q + 2
                    val freq = bcd(s, d, 4)
                    val orbit = bcd(s, d + 4, 2)
                    val fl = s[d + 6].toInt() and 0xFF
                    val east = (fl and 0x80) != 0
                    val pol = when ((fl shr 5) and 3) { 0 -> "H"; 1 -> "V"; 2 -> "L"; else -> "R" }
                    var sr = bcd(s, d + 7, 3)
                    sr = sr * 10 + ((s[d + 10].toInt() and 0xFF) shr 4)
                    out[tsid] = TpInfo((freq / 100.0).toInt(), pol, (sr / 10.0).toInt(), orbit.toInt(), !east)
                }
                q += 2 + len
            }
            p += 6 + dl
        }
    }

    private fun sniff(url: String): TpInfo? {
        var c: HttpURLConnection? = null
        try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 5000
            cn.readTimeout = 4000
            val ins = cn.inputStream
            val acc = ByteArray(188 * 600)
            var accLen = 0
            val pat = SectionAsm()
            val nit = SectionAsm()
            var tsid = -1
            val tps = HashMap<Int, TpInfo>()
            val deadline = System.currentTimeMillis() + 16000
            while (System.currentTimeMillis() < deadline) {
                val n = ins.read(acc, accLen, acc.size - accLen)
                if (n < 0) break
                accLen += n
                var i = 0
                while (i + 188 <= accLen) {
                    if (acc[i].toInt() != 0x47) { i++; continue }
                    if (i + 188 < accLen && acc[i + 188].toInt() != 0x47) { i++; continue }
                    val b1 = acc[i + 1].toInt() and 0xFF
                    val b2 = acc[i + 2].toInt() and 0xFF
                    val b3 = acc[i + 3].toInt() and 0xFF
                    val pid = ((b1 and 0x1F) shl 8) or b2
                    val pusi = (b1 and 0x40) != 0
                    val afc = (b3 shr 4) and 3
                    if ((pid == 0 || pid == 0x10) && (afc and 1) != 0) {
                        var off = i + 4
                        if ((afc and 2) != 0) off += 1 + (acc[i + 4].toInt() and 0xFF)
                        val len = i + 188 - off
                        if (len > 0) {
                            if (pid == 0) pat.push(pusi, acc, off, len) { s ->
                                if ((s[0].toInt() and 0xFF) == 0 && s.size > 5) tsid = ((s[3].toInt() and 0xFF) shl 8) or (s[4].toInt() and 0xFF)
                            } else nit.push(pusi, acc, off, len) { s -> parseNit(s, tps) }
                        }
                    }
                    i += 188
                }
                if (i > 0) {
                    System.arraycopy(acc, i, acc, 0, accLen - i)
                    accLen -= i
                }
                if (tsid >= 0) tps[tsid]?.let { return it }
            }
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
        return null
    }
}

/** شعارات القنوات (يختارها المستخدم من المعرض) محفوظة داخل التطبيق. */
object LogoStore {
    private fun file(ctx: Context, name: String): File {
        val dir = File(ctx.filesDir, "logos")
        dir.mkdirs()
        return File(dir, Integer.toHexString(name.trim().lowercase().hashCode()) + ".png")
    }

    fun load(ctx: Context, name: String): Bitmap? = try {
        val f = file(ctx, name)
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    } catch (e: Exception) { null }

    /** يحفظ صورة جاهزة (شعار نزّلناه من الرسيفر) بنفس مفتاح الاسم. */
    fun saveBitmap(ctx: Context, name: String, bmp: Bitmap): Boolean = try {
        val sc = 256f / maxOf(bmp.width, bmp.height)
        val out = Bitmap.createScaledBitmap(
            bmp, (bmp.width * sc).toInt().coerceAtLeast(1), (bmp.height * sc).toInt().coerceAtLeast(1), true
        )
        FileOutputStream(file(ctx, name)).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    } catch (e: Exception) { false }

    fun save(ctx: Context, name: String, uri: Uri): Boolean = try {
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        if (bmp == null) false else {
            val sc = 256f / maxOf(bmp.width, bmp.height)
            val out = Bitmap.createScaledBitmap(
                bmp, (bmp.width * sc).toInt().coerceAtLeast(1), (bmp.height * sc).toInt().coerceAtLeast(1), true
            )
            FileOutputStream(file(ctx, name)).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            true
        }
    } catch (e: Exception) { false }
}
