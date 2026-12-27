package com.mas.satlive

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class FoundDevice(
    val host: String,
    val port: Int,
    val name: String,
    val via: String,        // ssdp | mdns | scan
    val protocol: String,   // تخمين أولي
    val hint: String = ""
)

/**
 * بحث شامل عن رسيفرات الشبكة: SSDP ثم mDNS ثم فحص سريع للشبكة المحلية
 * على المنافذ 80 و8080 و8001 و20000. كل نتيجة قابلة للاختيار.
 */
object NetDiscover {
    /**
     * منافذ الفحص السريع. لازم تشمل بورتات البث/الواجهة اللي الرسيفرات والشاشات بتستخدمها فعلاً،
     * وإلا الجهاز بيفضل مختفي من القائمة (رسيفر Sat2IP بيسمع على 9890 وبيبان ويب عادي مش موجود).
     */
    private val scanPorts = intArrayOf(80, 8080, 8001, 20000, 9890, 8009, 8000, 3000, 8060, 554)

    fun search(ctx: Context, onFound: (FoundDevice) -> Unit, onDone: () -> Unit) {
        val seen = java.util.Collections.synchronizedSet(HashSet<String>())
        val done = AtomicBoolean(false)
        val emit = { d: FoundDevice ->
            if (seen.add(d.host + ":" + d.port)) onFound(d)
        }
        Thread {
            try {
                ssdp(ctx, emit)
                mdns(ctx, emit)
                scan(emit)
            } catch (e: Exception) {
            } finally {
                if (done.compareAndSet(false, true)) onDone()
            }
        }.start()
    }

    private fun multicastLock(ctx: Context): WifiManager.MulticastLock? = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wm.createMulticastLock("satlive-disc2").apply {
            setReferenceCounted(false)
            acquire()
        }
    } catch (e: Exception) {
        null
    }

    private fun ssdp(ctx: Context, emit: (FoundDevice) -> Unit) {
        val lock = multicastLock(ctx)
        var sock: DatagramSocket? = null
        try {
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 500
            val targets = listOf("upnp:rootdevice", "ssdp:all", "urn:schemas-upnp-org:device:MediaServer:1")
            for (st in targets) {
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n").toByteArray()
                for (k in 0 until 2) {
                    try {
                        s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900))
                    } catch (e: Exception) { }
                }
            }
            val end = System.currentTimeMillis() + 2500
            val buf = ByteArray(4096)
            val loc = Regex("(?i)location:\\s*http://([^:/\\s]+):(\\d+)")
            while (System.currentTimeMillis() < end) {
                val pk = DatagramPacket(buf, buf.size)
                try {
                    s.receive(pk)
                } catch (e: Exception) {
                    continue
                }
                val txt = String(pk.data, 0, pk.length, Charsets.ISO_8859_1)
                val m = loc.find(txt) ?: continue
                val host = m.groupValues[1]
                val port = m.groupValues[2].toIntOrNull() ?: 80
                val up = txt.uppercase()
                val name = when {
                    up.contains("AVAILINK") -> "رسيفر Availink"
                    up.contains("ENIGMA") -> "رسيفر Enigma2"
                    up.contains("SAT>IP") || up.contains("SATIP") -> "رسيفر SAT>IP"
                    up.contains("LINUX") -> "جهاز Linux/UPnP"
                    else -> "جهاز UPnP"
                }
                val proto = when {
                    up.contains("ENIGMA") -> Protocols.ENIGMA2
                    up.contains("AVAILINK") || up.contains("SAT>IP") || up.contains("SATIP") -> Protocols.AVAILINK
                    else -> Protocols.CUSTOM
                }
                emit(FoundDevice(host, port, name, "ssdp", proto, "من إعلان UPnP"))
            }
        } catch (e: Exception) {
        } finally {
            try { sock?.close() } catch (e: Exception) { }
            try { lock?.release() } catch (e: Exception) { }
        }
    }

    /** استعلام mDNS بسيط: نرسل الأسئلة ونلتقط أي عناوين IPv4 في الردود. */
    private fun mdns(ctx: Context, emit: (FoundDevice) -> Unit) {
        val lock = multicastLock(ctx)
        var sock: DatagramSocket? = null
        try {
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 500
            val q = buildQuery(listOf("_http._tcp.local", "_satip._tcp.local", "_airplay._tcp.local"))
            for (k in 0 until 2) {
                try {
                    s.send(DatagramPacket(q, q.size, InetAddress.getByName("224.0.0.251"), 5353))
                } catch (e: Exception) { }
            }
            val end = System.currentTimeMillis() + 2000
            val buf = ByteArray(2048)
            while (System.currentTimeMillis() < end) {
                val pk = DatagramPacket(buf, buf.size)
                try {
                    s.receive(pk)
                } catch (e: Exception) {
                    continue
                }
                val host = pk.address?.hostAddress ?: continue
                if (!host.startsWith("192.168.") && !host.startsWith("10.") && !host.startsWith("172.")) continue
                val txt = String(pk.data, 0, pk.length, Charsets.ISO_8859_1)
                val proto = if (txt.contains("satip", true)) Protocols.AVAILINK else Protocols.CUSTOM
                emit(FoundDevice(host, 0, "جهاز mDNS", "mdns", proto, "من إعلان mDNS"))
            }
        } catch (e: Exception) {
        } finally {
            try { sock?.close() } catch (e: Exception) { }
            try { lock?.release() } catch (e: Exception) { }
        }
    }

    /** بناء سؤال mDNS يدوي لأسماء الخدمات. */
    private fun buildQuery(names: List<String>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (n in names) {
            for (part in n.split(".")) {
                if (part.isEmpty()) continue
                val b = part.toByteArray(Charsets.US_ASCII)
                out.write(b.size)
                out.write(b)
            }
            out.write(0)
            out.write(byteArrayOf(0, 12, 0, 1))   // PTR, IN
        }
        return out.toByteArray()
    }

    /** فحص سريع للشبكة المحلية على منافذ الرسيفرات المعروفة. */
    private fun scan(emit: (FoundDevice) -> Unit) {
        val bases = localSubnets()
        if (bases.isEmpty()) return
        val pool = Executors.newFixedThreadPool(64)
        for (base in bases) {
            for (h in 1..254) {
                val host = "$base.$h"
                for (port in scanPorts) {
                    pool.execute {
                        try {
                            Socket().use { it.connect(InetSocketAddress(host, port), 320) }
                            val proto = when (port) {
                                8001 -> Protocols.ENIGMA2
                                20000 -> Protocols.GX6605
                                8080 -> Protocols.GX6605
                                else -> Protocols.AVAILINK
                            }
                            val name = when (port) {
                                20000 -> "منفذ تحكم 20000"
                                8001 -> "واجهة Enigma2"
                                8080 -> "ويب 8080"
                                else -> "ويب 80"
                            }
                            emit(FoundDevice(host, port, name, "scan", proto, "من فحص الشبكة"))
                        } catch (e: Exception) { }
                    }
                }
            }
        }
        pool.shutdown()
        try { pool.awaitTermination(18, TimeUnit.SECONDS) } catch (e: Exception) { }
    }

    /** شبكات /24 المحلية (بدون بيانات الموبايل والـVPN). */
    private fun localSubnets(): List<String> {
        val out = LinkedHashSet<String>()
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en != null && en.hasMoreElements()) {
                val ni = en.nextElement()
                val n = ni.name.lowercase()
                if (!ni.isUp || ni.isLoopback || n.startsWith("rmnet") || n.startsWith("ccmni") ||
                    n.startsWith("tun") || n.startsWith("dummy") || n.startsWith("p2p")
                ) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && a.isSiteLocalAddress) {
                        val s = a.hostAddress ?: continue
                        out.add(s.substringBeforeLast('.'))
                    }
                }
            }
        } catch (e: Exception) { }
        return out.toList()
    }
}
