package com.satlive.net

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Socket

object SsdpDiscovery {
    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900

    suspend fun isPortOpen(ip: String, port: Int, timeoutMs: Int = 600): Boolean =
        withContext(Dispatchers.IO) {
            try {
                Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs); true }
            } catch (_: Exception) { false }
        }

    suspend fun discover(context: Context, lastKnownIp: String = "192.168.1.88"): List<String> =
        withContext(Dispatchers.IO) {
            val found = linkedSetOf<String>()
            if (isPortOpen(lastKnownIp, 9891) || isPortOpen(lastKnownIp, 9999)) found.add(lastKnownIp)

            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("satlive_ssdp")?.apply {
                setReferenceCounted(false)
                acquire()
            }

            val query = (
                "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_ADDR:$SSDP_PORT\r\n" +
                "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n"
            ).toByteArray()

            try {
                MulticastSocket().use { socket ->
                    socket.soTimeout = 1800
                    socket.send(DatagramPacket(query, query.size, InetAddress.getByName(SSDP_ADDR), SSDP_PORT))
                    val buf = ByteArray(2048)
                    val end = System.currentTimeMillis() + 1800
                    while (System.currentTimeMillis() < end) {
                        try {
                            val p = DatagramPacket(buf, buf.size)
                            socket.receive(p)
                            p.address?.hostAddress?.let { found.add(it) }
                        } catch (_: Exception) { break }
                    }
                }
            } finally {
                if (lock?.isHeld == true) lock.release()
            }
            found.toList()
        }
}
