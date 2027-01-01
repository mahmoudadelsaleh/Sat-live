package com.mas.satlive

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** Base32 (RFC 4648) بدون حشو. */
object Base32 {
    private const val A = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun encode(b: ByteArray): String {
        val sb = StringBuilder()
        var buf = 0
        var bits = 0
        for (x in b) {
            buf = (buf shl 8) or (x.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                sb.append(A[(buf shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(A[(buf shl (5 - bits)) and 31])
        return sb.toString()
    }

    fun decode(s: String): ByteArray? {
        val out = ByteArrayOutputStream()
        var buf = 0
        var bits = 0
        for (c in s) {
            val v = A.indexOf(c)
            if (v < 0) return null
            buf = (buf shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buf shr (bits - 8)) and 0xFF)
                bits -= 8
            }
        }
        return out.toByteArray()
    }
}

/**
 * نظام الاشتراك: تجربة يومان، ثم أكواد تفعيل تُصدر دون اتصال وتُوقَّع بمفتاح خاص (ECDSA P-256)
 * لدى المطوّر، ويتحقق التطبيق منها بالمفتاح العام فقط، وكل كود مربوط ببصمة الجهاز.
 */
object License {
    private const val PUB_B64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE4+DBhoo877/O5gWqaPBVIwVCLo+vHlCefuRKlOKW2ofuy+frt7JUSCwPmSo+VsR8szpkG5k/vQ07QuAjdyasMA=="
    const val WA_NUMBER = "201552402912"
    private const val EPOCH_MS = 1735689600000L   // 2025-01-01 UTC
    private const val DAY = 86_400_000L
    private const val TRIAL_MS = 7 * DAY
    /** خطة كود التمديد: يضيف أيامه على المتبقي (تجربة أو اشتراك) ولا يلغيه. */
    private const val PLAN_EXTEND = 9

    class State(
        val active: Boolean,
        val kind: String,          // trial | paid | expired
        val viewing: Boolean,
        val expiry: Long,          // Long.MAX_VALUE = دائم
        val title: String
    )

    private class Parsed(val plan: Int, val viewing: Boolean, val issued: Int, val days: Int)

    private val planNames = mapOf(
        1 to "تجربة أسبوع",
        2 to "٣ شهور",
        3 to "٦ شهور",
        4 to "سنة",
        5 to "دائم",
        6 to "تمديد أسبوع",
        PLAN_EXTEND to "تمديد أسبوع"
    )

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("lic", Context.MODE_PRIVATE)

    private const val SIG_SHA256 = "98747633AF55CF4D3571D53D93D79E72D6DDDA219AC0BD84C41EC2EC460DDEB3"

    /** بصمة شهادة توقيع التطبيق (للتحقق من أن النسخة غير معاد توقيعها). */
    fun signatureHash(ctx: Context): String = try {
        val pm = ctx.packageManager
        val bytes = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0].toByteArray()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures!![0].toByteArray()
        }
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }
    } catch (e: Exception) { "" }

    fun integrityOk(ctx: Context): Boolean = signatureHash(ctx).equals(SIG_SHA256, ignoreCase = true)

    fun deviceId(ctx: Context): ByteArray {
        val aid = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "0"
        val h = MessageDigest.getInstance("SHA-256").digest(("satlivemas|v1|" + aid).toByteArray())
        return h.copyOf(8)
    }

    /** كود الجهاز المعروض للمستخدم (13 خانة). */
    fun deviceCode(ctx: Context): String {
        val s = Base32.encode(deviceId(ctx))
        return s.chunked(4).joinToString("-")
    }

    private fun now(ctx: Context): Long {
        val p = prefs(ctx)
        val last = p.getLong("last", 0L)
        val t = maxOf(System.currentTimeMillis(), last)   // لا يفيد إرجاع ساعة الهاتف للخلف
        if (t > last) p.edit().putLong("last", t).apply()
        return t
    }

    private fun trialStart(ctx: Context, now: Long): Long {
        val p = prefs(ctx)
        val f = File(ctx.filesDir, ".lic_ts")
        val a = p.getLong("trial", 0L)
        val b = try { f.readText().trim().toLong() } catch (e: Exception) { 0L }
        val s = listOf(a, b).filter { it > 0L }.minOrNull() ?: now
        if (a != s) p.edit().putLong("trial", s).apply()
        if (b != s) try { f.writeText(s.toString()) } catch (e: Exception) { }
        return s
    }

    private fun rawToDer(raw: ByteArray): ByteArray {
        fun enc(x: ByteArray): ByteArray {
            var i = 0
            while (i < x.size - 1 && x[i].toInt() == 0) i++
            var v = x.copyOfRange(i, x.size)
            if ((v[0].toInt() and 0x80) != 0) v = byteArrayOf(0) + v
            return byteArrayOf(0x02, v.size.toByte()) + v
        }
        val body = enc(raw.copyOfRange(0, 32)) + enc(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    private fun verify(payload: ByteArray, sigRaw: ByteArray): Boolean = try {
        val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(PUB_B64, Base64.NO_WRAP)))
        val s = Signature.getInstance("SHA256withECDSA")
        s.initVerify(pub)
        s.update(payload)
        s.verify(rawToDer(sigRaw))
    } catch (e: Exception) { false }

    /** يرجع (الكود المحلّل، رسالة خطأ). */
    private fun parse(ctx: Context, codeRaw: String): Pair<Parsed?, String?> {
        val clean = codeRaw.uppercase().filter { it in 'A'..'Z' || it in '2'..'7' }
        val raw = Base32.decode(clean) ?: return Pair(null, "الكود يحتوي رموزاً غير صالحة")
        if (raw.size != 79) return Pair(null, "طول الكود غير صحيح، انسخه كاملاً")
        val payload = raw.copyOfRange(0, 15)
        if (!verify(payload, raw.copyOfRange(15, 79))) return Pair(null, "كود تفعيل غير صالح")
        if (payload[0].toInt() != 1) return Pair(null, "إصدار الكود غير مدعوم")
        if (!payload.copyOfRange(7, 15).contentEquals(deviceId(ctx))) return Pair(null, "هذا الكود مخصص لجهاز آخر")
        val plan = payload[1].toInt() and 0xFF
        val viewing = (payload[2].toInt() and 1) == 1
        val issued = ((payload[3].toInt() and 0xFF) shl 8) or (payload[4].toInt() and 0xFF)
        val days = ((payload[5].toInt() and 0xFF) shl 8) or (payload[6].toInt() and 0xFF)
        return Pair(Parsed(plan, viewing, issued, days), null)
    }

    /** نهاية صلاحية أكواد التمديد المحفوظة (أو صفر لو مفيش تمديد). */
    private fun extUntil(ctx: Context): Long {
        val p = prefs(ctx)
        var ext = p.getLong("extUntil", 0L)
        if (!p.getBoolean("extChecked", false)) {
            // ترحيل مرة واحدة: كود تمديد اتحفظ قبل التحديث التراكمي
            val r = p.getString("code", null)?.let { parse(ctx, it).first }
            if (r != null && r.plan == PLAN_EXTEND && r.days > 0) {
                ext = maxOf(ext, EPOCH_MS + (r.issued.toLong() + r.days) * DAY)
                p.edit().putLong("extUntil", ext).apply()
            }
            p.edit().putBoolean("extChecked", true).apply()
        }
        return ext
    }

    fun check(ctx: Context): State {
        val now = now(ctx)
        val code = prefs(ctx).getString("code", null)
        if (code != null) {
            val r = parse(ctx, code).first
            if (r != null && r.plan != PLAN_EXTEND) {
                val exp0 = if (r.days == 0) Long.MAX_VALUE else EPOCH_MS + (r.issued.toLong() + r.days) * DAY
                val exp = if (exp0 == Long.MAX_VALUE) exp0 else maxOf(exp0, extUntil(ctx))
                val name = (planNames[r.plan] ?: "اشتراك") + if (r.viewing) " مع المشاهدة" else " (تحكم فقط)"
                return if (now < exp) State(true, "paid", r.viewing, exp, name) else State(false, "expired", false, exp, "انتهى اشتراك " + name)
            }
        }
        val end = maxOf(trialStart(ctx, now) + TRIAL_MS, extUntil(ctx))
        return if (now < end) State(true, "trial", true, end, "تجربة أسبوع مجاناً") else State(false, "expired", false, end, "انتهت التجربة المجانية")
    }

    /** يحفظ الكود إن كان صالحاً. يرجع null عند النجاح أو رسالة الخطأ. */
    fun activate(ctx: Context, codeRaw: String): String? {
        val (r, err) = parse(ctx, codeRaw)
        if (r == null) return err
        // كود التمديد: يضيف أيامه على المتبقي ولا يلمس الكود الأصلي ولا حالته
        if (r.plan == PLAN_EXTEND) {
            if (r.days <= 0) return "كود تمديد غير صالح"
            val cur = check(ctx)
            if (cur.expiry == Long.MAX_VALUE) return "الاشتراك دائم بالفعل"
            val base = maxOf(cur.expiry, now(ctx))
            val until = base + r.days * DAY
            prefs(ctx).edit().putLong("extUntil", maxOf(extUntil(ctx), until)).apply()
            return null
        }
        val exp = if (r.days == 0) Long.MAX_VALUE else EPOCH_MS + (r.issued.toLong() + r.days) * DAY
        if (now(ctx) >= exp) return "هذا الكود منتهي الصلاحية"
        prefs(ctx).edit().putString("code", codeRaw.trim()).apply()
        return null
    }

    fun remaining(st: State): String {
        if (st.expiry == Long.MAX_VALUE) return "دائم"
        val left = st.expiry - System.currentTimeMillis()
        if (left <= 0) return "منتهي"
        val d = left / DAY
        val h = (left % DAY) / 3_600_000L
        return if (d > 0) "متبقي " + d + " يوم و" + h + " ساعة" else "متبقي " + h + " ساعة"
    }
}
