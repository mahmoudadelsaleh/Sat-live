package com.mas.iptvmas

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
import java.util.concurrent.Executors

/** البحث عن الرسيفر على الشبكة المحلية. */
object Scan {

    fun portOpen(host: String, port: Int, ms: Int = 500): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), ms) }
        true
    } catch (e: Exception) {
        false
    }

    fun isReceiver(host: String, port: Int): Boolean {
        var c: HttpURLConnection? = null
        return try {
            val cn = URL("http://" + host + ":" + port + "/device_desc.xml").openConnection() as HttpURLConnection
            c = cn
            cn.connectTimeout = 1500
            cn.readTimeout = 1500
            val t = cn.inputStream.bufferedReader().use { it.readText() }
            t.contains("Availink", true) || t.contains("WebServer", true)
        } catch (e: Exception) {
            false
        } finally {
            try {
                c?.disconnect()
            } catch (e: Exception) {
            }
        }
    }

    private fun ssdp(ctx: Context, port: Int): String? {
        var lock: WifiManager.MulticastLock? = null
        var sock: DatagramSocket? = null
        try {
            try {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                lock = wm.createMulticastLock("iptvmas-scan")
                lock.setReferenceCounted(false)
                lock.acquire()
            } catch (e: Exception) {
            }
            val s = DatagramSocket()
            sock = s
            s.soTimeout = 600
            val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: upnp:rootdevice\r\n\r\n").toByteArray()
            for (k in 0 until 2) {
                try {
                    s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900))
                } catch (e: Exception) {
                }
            }
            val end = System.currentTimeMillis() + 3000
            val buf = ByteArray(2048)
            val re = Regex("(?i)location:\\s*http://([^:/\\s]+):(\\d+)")
            while (System.currentTimeMillis() < end) {
                val pk = DatagramPacket(buf, buf.size)
                try {
                    s.receive(pk)
                } catch (e: SocketTimeoutException) {
                    continue
                }
                val txt = String(pk.data, 0, pk.length, Charsets.ISO_8859_1)
                val up = txt.uppercase()
                if (!up.contains("AVAILINK") && !up.contains("WEBSERVER")) continue
                val m = re.find(txt) ?: continue
                return m.groupValues[1]
            }
        } catch (e: Exception) {
        } finally {
            try {
                sock?.close()
            } catch (e: Exception) {
            }
            try {
                lock?.release()
            } catch (e: Exception) {
            }
        }
        return null
    }

    private fun bases(): Pair<List<String>, Set<String>> {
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
                        bases.add((b[0].toInt() and 255).toString() + "." + (b[1].toInt() and 255) + "." + (b[2].toInt() and 255) + ".")
                        own.add(a.hostAddress ?: "")
                    }
                }
            }
        } catch (e: Exception) {
        }
        return bases.toList() to own
    }

    /** بيرجع أول رسيفر يلاقيه. onFound بتتنادى أول ما نلاقي آيبي بيرد. */
    fun find(ctx: Context, port: Int, onFound: (String) -> Unit): String? {
        ssdp(ctx, port)?.let {
            onFound(it)
            return it
        }
        val pair = bases()
        if (pair.first.isEmpty()) return null
        val pool = Executors.newFixedThreadPool(48)
        val futures = ArrayList<java.util.concurrent.Future<String?>>()
        for (base in pair.first) {
            for (i in 1..254) {
                val ip = base + i
                if (ip in pair.second) continue
                futures.add(pool.submit(Callable { if (portOpen(ip, port, 400) && isReceiver(ip, port)) ip else null }))
            }
        }
        try {
            for (f in futures) {
                val r = f.get()
                if (r != null) {
                    onFound(r)
                    return r
                }
            }
        } catch (e: Exception) {
        } finally {
            pool.shutdownNow()
        }
        return null
    }
}
