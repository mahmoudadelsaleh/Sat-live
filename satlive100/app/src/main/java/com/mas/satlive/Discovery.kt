package com.mas.satlive

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors

data class Found(val host: String, val port: Int)

/** اكتشاف الرسيفر على الشبكة: SSDP أولاً ثم فحص الشبكة المحلية على بورت الويب. */
object Discovery {
    fun reachable(host: String, port: Int, ms: Int = 1500): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), ms) }
        true
    } catch (e: Exception) { false }

    fun find(ctx: Context, port: Int): Found? = ssdp(ctx) ?: scan(port)

    private fun ssdp(ctx: Context): Found? {
        var lock: WifiManager.MulticastLock? = null
        var sock: DatagramSocket? = null
        try {
            try {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                lock = wm.createMulticastLock("satlive-disc")
                lock.setReferenceCounted(false)
                lock.acquire()
            } catch (e: Exception) { }
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 600
            val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: upnp:rootdevice\r\n\r\n").toByteArray()
            for (k in 0 until 2) {
                try { s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900)) } catch (e: Exception) { }
            }
            val end = System.currentTimeMillis() + 3500
            val buf = ByteArray(2048)
            val re = Regex("(?i)location:\\s*http://([^:/\\s]+):(\\d+)")
            while (System.currentTimeMillis() < end) {
                val pk = DatagramPacket(buf, buf.size)
                try { s.receive(pk) } catch (e: SocketTimeoutException) { continue }
                val txt = String(pk.data, 0, pk.length, Charsets.ISO_8859_1)
                val up = txt.uppercase()
                if (!up.contains("AVAILINK") && !up.contains("WEBSERVER")) continue
                val m = re.find(txt) ?: continue
                return Found(m.groupValues[1], m.groupValues[2].toIntOrNull() ?: 9890)
            }
        } catch (e: Exception) {
        } finally {
            try { sock?.close() } catch (e: Exception) { }
            try { lock?.release() } catch (e: Exception) { }
        }
        return null
    }

    private fun scan(port: Int): Found? {
        val bases = LinkedHashSet<String>()
        val own = HashSet<String>()
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en != null && en.hasMoreElements()) {
                val ni = en.nextElement()
                val n = ni.name.lowercase()
                if (!ni.isUp || ni.isLoopback || n.startsWith("rmnet") || n.startsWith("ccmni") ||
                    n.startsWith("tun") || n.startsWith("dummy") || n.startsWith("p2p") || n.startsWith("v4-")
                ) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && a.isSiteLocalAddress) {
                        val b = a.address
                        bases.add("${b[0].toInt() and 255}.${b[1].toInt() and 255}.${b[2].toInt() and 255}.")
                        own.add(a.hostAddress ?: "")
                    }
                }
            }
        } catch (e: Exception) { }
        if (bases.isEmpty()) return null
        val pool = Executors.newFixedThreadPool(48)
        val ecs = ExecutorCompletionService<Found?>(pool)
        var n = 0
        for (base in bases) {
            for (i in 1..254) {
                val ip = base + i
                if (ip in own) continue
                ecs.submit(Callable { if (reachable(ip, port, 500) && verify(ip, port)) Found(ip, port) else null })
                n++
            }
        }
        try {
            for (k in 0 until n) {
                val f = ecs.take().get()
                if (f != null) return f
            }
        } catch (e: Exception) {
        } finally {
            pool.shutdownNow()
        }
        return null
    }

    /** كل الأجهزة في الشبكة المحلية التي يفتح بورتاً معيّناً (مثل 6466 لأجهزة Google TV). */
    fun findHosts(port: Int): List<String> {
        val bases = LinkedHashSet<String>()
        val own = HashSet<String>()
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en != null && en.hasMoreElements()) {
                val ni = en.nextElement()
                val n = ni.name.lowercase()
                if (!ni.isUp || ni.isLoopback || n.startsWith("rmnet") || n.startsWith("ccmni") ||
                    n.startsWith("tun") || n.startsWith("dummy") || n.startsWith("p2p") || n.startsWith("v4-")
                ) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && a.isSiteLocalAddress) {
                        val b = a.address
                        bases.add("${b[0].toInt() and 255}.${b[1].toInt() and 255}.${b[2].toInt() and 255}.")
                        own.add(a.hostAddress ?: "")
                    }
                }
            }
        } catch (e: Exception) { }
        val found = ArrayList<String>()
        if (bases.isEmpty()) return found
        val pool = Executors.newFixedThreadPool(48)
        val futures = ArrayList<java.util.concurrent.Future<String?>>()
        for (base in bases) {
            for (i in 1..254) {
                val ip = base + i
                if (ip in own) continue
                futures.add(pool.submit(Callable { if (reachable(ip, port, 500)) ip else null }))
            }
        }
        try {
            for (f in futures) { val r = f.get(); if (r != null) found.add(r) }
        } catch (e: Exception) {
        } finally {
            pool.shutdownNow()
        }
        return found
    }

    private fun verify(host: String, port: Int): Boolean {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL("http://$host:$port/device_desc.xml").openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 1500
            cn.readTimeout = 1500
            val txt = cn.inputStream.bufferedReader().use { it.readText() }
            txt.contains("Availink", true) || txt.contains("WebServer", true)
        } catch (e: Exception) {
            false
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }
}
