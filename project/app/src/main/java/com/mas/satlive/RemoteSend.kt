package com.mas.satlive

import android.content.Context
import android.util.Base64
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/** إرسال أوامر الريموت حسب بروتوكول البروفايل النشط. */
object RemoteSend {
    data class Result(val ok: Boolean, val detail: String)

    fun send(ctx: Context, store: Store, key: String): Result {
        val p = Profiles.active(ctx)
        if (p == null || p.protocol == Protocols.AVAILINK) {
            val r = ReceiverApi.shared(ctx).key(key)
            return Result(r.code in 200..399, "Availink ${r.code}")
        }
        val cmd = p.commands[key]
            ?: return Result(false, "لا يوجد أمر باسم «$key» في بروفايل ${p.name}. أضفه من شاشة الريموت المبرمج.")
        return when (cmd.kind) {
            "tcp" -> sendTcp(p, cmd.line.ifBlank { key })
            else -> sendHttp(p, cmd, store)
        }
    }

    private fun sendHttp(p: ReceiverProfile, cmd: Cmd, store: Store): Result {
        var c: HttpURLConnection? = null
        return try {
            // منفذ التحكم أولاً (مثل 80 لواجهة Enigma2)، وإلا منفذ البروفايل
            val port = when {
                p.controlPort > 0 -> p.controlPort
                p.port > 0 -> p.port
                else -> 80
            }
            val path = cmd.path
                .replace("{ip}", p.host)
                .replace("{port}", port.toString())
            val u = if (path.startsWith("http")) path else "http://${p.host}:$port" + (if (path.startsWith("/")) path else "/$path")
            val cn = URL(u).openConnection() as HttpURLConnection
            c = cn
            cn.requestMethod = if (cmd.method.uppercase() == "POST") "POST" else "GET"
            cn.connectTimeout = 4000
            cn.readTimeout = 6000
            val auth = Base64.encodeToString("${store.user}:${store.pass}".toByteArray(), Base64.NO_WRAP)
            cn.setRequestProperty("Authorization", "Basic $auth")
            if (cn.requestMethod == "POST") cn.doOutput = true
            val code = cn.responseCode
            Result(code in 200..399, "HTTP $code")
        } catch (e: Exception) {
            Result(false, e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    private fun sendTcp(p: ReceiverProfile, line: String): Result {
        val port = when {
            p.controlPort > 0 -> p.controlPort
            p.protocol == Protocols.GX6605 -> 20000
            else -> p.port
        }
        var s: Socket? = null
        return try {
            val sock = Socket()
            s = sock
            sock.connect(InetSocketAddress(p.host, port), 4000)
            sock.soTimeout = 2500
            val out = DataOutputStream(sock.getOutputStream())
            out.write((line.trimEnd('\n') + "\n").toByteArray())
            out.flush()
            Result(true, "TCP $port")
        } catch (e: Exception) {
            Result(false, e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try { s?.close() } catch (e: Exception) { }
        }
    }
}

/** اختبار رابط البث: يصنّف الرد MPEG-TS أو HLS أو غير معروف. */
object Probe {
    data class Verdict(val ok: Boolean, val kind: String, val detail: String)

    fun test(url: String): Verdict {
        if (!url.startsWith("http", true)) return Verdict(false, "ERROR", "الرابط لا يبدأ بـhttp")
        var c: HttpURLConnection? = null
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 5000
            cn.readTimeout = 6000
            cn.instanceFollowRedirects = true
            cn.setRequestProperty("User-Agent", "SatLiveMas/1.4.3")
            val code = cn.responseCode
            if (code == 401 || code == 403) {
                Verdict(false, "AUTH", "الرسيفر رفض الطلب ($code). جرّب تعديل اليوزر والباسورد في الإعدادات.")
            } else if (code !in 200..399) {
                Verdict(false, "ERROR", "HTTP $code")
            } else {
                val ct = (cn.contentType ?: "").lowercase()
                val buf = ByteArray(4096)
                var n = 0
                try {
                    val ins = cn.inputStream
                    n = ins.read(buf)
                    ins.close()
                } catch (e: Exception) { }
                if (n <= 0) {
                    if (ct.contains("mpegurl")) Verdict(true, "HLS", "HLS حسب نوع المحتوى ($ct)")
                    else Verdict(false, "ERROR", "لم تصل بيانات من الرابط")
                } else {
                    var ts = 0
                    var i = 0
                    while (i + 188 < n) {
                        if ((buf[i].toInt() and 0xFF) == 0x47 && (buf[i + 188].toInt() and 0xFF) == 0x47) {
                            ts++
                            if (ts >= 2) break
                        }
                        i++
                    }
                    val head = String(buf, 0, minOf(n, 512), Charsets.ISO_8859_1)
                    when {
                        head.startsWith("#EXTM3U") || head.contains("#EXT-X-") || ct.contains("mpegurl") ->
                            Verdict(true, "HLS", "قائمة تشغيل HLS (m3u8)")
                        ts >= 2 || ct.contains("mp2t") ->
                            Verdict(true, "MPEG-TS", "بث MPEG-TS خام (تزامن 0x47 كل 188 بايت)")
                        else -> Verdict(false, "UNKNOWN", "الرد ليس TS ولا HLS. أول بايت: " + (buf[0].toInt() and 0xFF) + "، النوع: " + (ct.ifBlank { "غير معروف" }))
                    }
                }
            }
        } catch (e: Exception) {
            Verdict(false, "ERROR", e.javaClass.simpleName + ": " + (e.message ?: ""))
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }
}
