package com.mas.satlive

/**
 * خيارات libVLC للرابط: الكاشينج والتأخير وإصلاح التوقيت وخيارات البروتوكول.
 * منفصلة عن الواجهة عشان تتختبر على الـJVM من غير جهاز.
 */
object PlaybackOptions {
    const val MIN = 300
    const val MAX = 30000

    fun clamp(ms: Int): Int = ms.coerceIn(MIN, MAX)

    fun forUrl(url: String, cacheMs: Int, liveMs: Int, clockFix: Boolean): List<String> {
        val out = ArrayList<String>()
        out.add(":network-caching=" + clamp(cacheMs))
        out.add(":live-caching=" + clamp(liveMs))
        val u = url.trim().lowercase()
        when {
            u.startsWith("rtsp") -> {
                out.add(":rtsp-tcp")
                out.add(":rtsp-frame-buffer-size=1000000")
            }
            u.startsWith("rtmp") -> out.add(":rtmp-timeout=10")
            u.startsWith("http") -> out.add(":http-reconnect")
            u.startsWith("udp") || u.startsWith("rtp") -> out.add(":udp-timeout=10")
        }
        if (clockFix) {
            out.add(":clock-jitter=0")
            out.add(":clock-synchro=0")
        }
        return out
    }

    /** هل الرابط بروتوكول بث مباشر يحتاج كاشينج أكبر لما يتقطع؟ */
    fun isLive(url: String): Boolean {
        val u = url.trim().lowercase()
        return u.startsWith("rtsp") || u.startsWith("rtmp") || u.startsWith("udp") || u.startsWith("rtp") ||
            u.contains("/live/") || u.endsWith(".ts") || u.contains(".m3u8")
    }
}
