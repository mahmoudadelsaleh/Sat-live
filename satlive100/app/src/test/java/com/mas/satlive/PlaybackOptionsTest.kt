package com.mas.satlive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختبار سلسلة التشغيل: الخيارات اللي بتوصل للمشغل لكل نوع رابط. */
class PlaybackOptionsTest {

    @Test
    fun httpStreamGetsCachingAndReconnect() {
        val o = PlaybackOptions.forUrl("http://192.168.1.110:9890/live/7", 1500, 1200, false)
        assertTrue(o.contains(":network-caching=1500"))
        assertTrue(o.contains(":live-caching=1200"))
        assertTrue(o.contains(":http-reconnect"))
        assertFalse(o.contains(":rtsp-tcp"))
    }

    @Test
    fun rtspStreamUsesTcpTransport() {
        val o = PlaybackOptions.forUrl("rtsp://example.com:554/live", 2000, 2000, false)
        assertTrue(o.contains(":rtsp-tcp"))
        assertFalse(o.contains(":http-reconnect"))
    }

    @Test
    fun valuesAreClampedToAllowedRange() {
        val low = PlaybackOptions.forUrl("http://x/live/1", 10, 10, false)
        assertTrue(low.contains(":network-caching=300"))
        assertTrue(low.contains(":live-caching=300"))
        val high = PlaybackOptions.forUrl("http://x/live/1", 999999, 999999, false)
        assertTrue(high.contains(":network-caching=30000"))
        assertTrue(high.contains(":live-caching=30000"))
    }

    @Test
    fun clockFixAddsSyncOptions() {
        val on = PlaybackOptions.forUrl("http://x/live/1", 1500, 1500, true)
        assertTrue(on.contains(":clock-jitter=0"))
        assertTrue(on.contains(":clock-synchro=0"))
        val off = PlaybackOptions.forUrl("http://x/live/1", 1500, 1500, false)
        assertFalse(off.contains(":clock-jitter=0"))
    }

    @Test
    fun liveLinksAreRecognised() {
        assertTrue(PlaybackOptions.isLive("http://host:9890/live/12"))
        assertTrue(PlaybackOptions.isLive("https://cdn/x/index.m3u8"))
        assertTrue(PlaybackOptions.isLive("rtsp://cam/stream"))
        assertFalse(PlaybackOptions.isLive("https://cdn/movie.mp4"))
    }
}
