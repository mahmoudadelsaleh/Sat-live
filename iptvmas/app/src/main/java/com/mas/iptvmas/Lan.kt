package com.mas.iptvmas

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.HttpURLConnection
import java.net.URL

/**
 * شبكة الواي فاي المحلية: لو الموبايل متصل بواي فاي من غير إنترنت، أندرويد بيخلّي
 * بيانات الموبايل هي الشبكة الافتراضية، فالطلبات لـ192.168.x تخرج على الخلية وما توصلش.
 * بنوجّه طلبات الرسيفر على شبكة الواي فاي نفسها، والبث بنربط العملية بيها.
 */
object Lan {
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun isPrivate(host: String): Boolean {
        val x = host.trim()
        if (x == "localhost" || x == "127.0.0.1") return true
        if (x.startsWith("192.168.") || x.startsWith("10.")) return true
        if (x.startsWith("172.")) {
            val second = x.split(".").getOrNull(1)?.toIntOrNull() ?: 0
            return second in 16..31
        }
        return false
    }

    fun wifiNetwork(ctx: Context?): Network? {
        if (ctx == null) return null
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return n
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    /** اتصال لرابط: على الواي فاي لو ده عنوان محلي وفيه واي فاي، وإلا على الشبكة الافتراضية. */
    fun open(url: URL, ctx: Context?, host: String): HttpURLConnection {
        val n = if (isPrivate(host)) wifiNetwork(ctx) else null
        val c = if (n != null) {
            try {
                n.openConnection(url)
            } catch (e: Exception) {
                url.openConnection()
            }
        } else {
            url.openConnection()
        }
        return c as HttpURLConnection
    }

    /** ربط العملية بالواي فاي (للبث، لأن libVLC مش بيمشي على شبكة جافا). */
    fun bindWifi(ctx: Context) {
        if (callback != null) return
        try {
            val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    try {
                        cm.bindProcessToNetwork(network)
                    } catch (e: Exception) {
                    }
                }

                override fun onLost(network: Network) {
                    try {
                        cm.bindProcessToNetwork(null)
                    } catch (e: Exception) {
                    }
                }
            }
            callback = cb
            cm.registerNetworkCallback(req, cb)
        } catch (e: Exception) {
        }
    }

    fun unbind(ctx: Context) {
        val cb = callback ?: return
        try {
            val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(cb)
            cm.bindProcessToNetwork(null)
        } catch (e: Exception) {
        }
        callback = null
    }
}
