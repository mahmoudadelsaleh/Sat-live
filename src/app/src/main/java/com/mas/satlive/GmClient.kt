package com.mas.satlive

import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * عميل بروتوكول GMScreen (رسيفرات GX6605 / Gospell): TCP على المنفذ 20000.
 * المصافحة: إرسال HANDSHAKE_MOBILE ثم تسجيل دخول (أمر 998) ثم أوامر الريموت (أمر 1040 بالمفتاح KeyValue).
 * الإطار: "Start" + طول الحمولة بسبع خانات + "End" + الحمولة (XML أو JSON).
 * مستخرج من تطبيق GMScreen وغير مجرّب على الجهاز.
 */
class GmClient {
    @Volatile var state = "غير متصل"
        private set
    @Volatile var ready = false
        private set
    @Volatile var onState: ((String) -> Unit)? = null
    @Volatile var useXml = true

    private var sock: Socket? = null
    private var out: OutputStream? = null
    private val sender = Executors.newSingleThreadExecutor()
    private val lock = Any()

    private fun setState(s: String) {
        state = s
        onState?.invoke(s)
    }

    private fun frame(payload: String): ByteArray {
        val body = payload.toByteArray(Charsets.UTF_8)
        val len = body.size.toString().padStart(7, '0')
        return ("Start" + len + "End").toByteArray(Charsets.UTF_8) + body
    }

    private fun xmlCmd(req: Int, inner: String) =
        "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><Command request=\"" + req + "\">" + inner + "</Command>"

    fun connect(ip: String) {
        close()
        thread(name = "gm-client") {
            try {
                setState("جارٍ الاتصال بـ " + ip + " …")
                val s = Socket()
                s.connect(InetSocketAddress(ip, 20000), 4000)
                s.soTimeout = 4000
                sock = s
                val os = s.getOutputStream()
                val ins = s.getInputStream()
                out = os
                os.write("HANDSHAKE_MOBILE".toByteArray())
                os.flush()
                Thread.sleep(300)
                val buf = ByteArray(108)
                val n = try { ins.read(buf) } catch (e: Exception) { -1 }
                val hello = if (n > 0) String(buf, 0, n, Charsets.UTF_8).trim() else ""
                if (hello != "HANDSHAKE_MOBILE") {
                    setState("الرسيفر لا يرد بروتوكول GMScreen (الرد: " + (if (hello.isEmpty()) "لا رد" else hello.take(30)) + ")")
                    close()
                    return@thread
                }
                // تسجيل الدخول (أمر 998)
                val login = xmlCmd(998, "<data>SatLiveMas</data><uuid>" + UUID.randomUUID().toString().replace("-", "") + "</uuid>")
                os.write(frame(login))
                os.flush()
                val n2 = try { ins.read(buf) } catch (e: Exception) { -1 }
                val ack = if (n2 > 0) String(buf, 0, n2, Charsets.UTF_8) else ""
                ready = true
                setState(if (ack.startsWith("39WwijOog54a")) "جاهز" else "متصل (دون تأكيد دخول)")
                s.soTimeout = 0
                // نقرأ ما يرسله الرسيفر كي لا يمتلئ المخزن، ونكتشف الانقطاع
                while (true) { if (ins.read(buf) < 0) break }
                setState("انقطع الاتصال")
            } catch (e: Exception) {
                setState("تعذّر الاتصال: " + e.javaClass.simpleName)
            } finally {
                ready = false
            }
        }
    }

    fun close() {
        ready = false
        try { sock?.close() } catch (e: Exception) { }
        sock = null
        out = null
    }

    /** يرسل رمز زر الريموت (KeyValue). */
    fun key(code: Int) {
        sender.execute {
            try {
                val payload = if (useXml) xmlCmd(1040, "<KeyValue>" + code + "</KeyValue>")
                else "{\"request\":\"1040\",\"array\":[{\"KeyValue\":\"" + code + "\"}]}"
                synchronized(lock) {
                    val o = out ?: throw java.io.IOException("غير متصل")
                    o.write(frame(payload))
                    o.flush()
                }
            } catch (e: Exception) {
                setState("فشل الإرسال: " + e.javaClass.simpleName)
            }
        }
    }
}

object GmHub {
    @Volatile private var c: GmClient? = null
    fun get(): GmClient = c ?: synchronized(this) { c ?: GmClient().also { c = it } }
}
