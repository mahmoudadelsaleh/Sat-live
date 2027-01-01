package com.mas.iptvmas

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * اختبار سلسلة الرسيفر كاملة على الـJVM: تسجيل دخول، قراءة قنوات،
 * بناء القائمة، كتابة الملف، قراءته، وتعديل الآيبي وإعادة التصدير.
 */
class ChainTest {

    private lateinit var server: MockWebServer
    private var port = 0
    private var mode = 1          // 1 تلفزيون، 2 راديو

    private val tvJson = """
        {"subs":{"sub_child1":[
          {"handle":11,"parent_handle":0,"name":"Nilesat 102/201"},
          {"handle":12,"parent_handle":0,"name":"Eutelsat 7W"}]},
         "channel_list":{"sub_child1":[
          {"handle":101,"id":1,"name":"القناة الأولى","tp":11727000,"sub_child_handle":[11]},
          {"handle":102,"id":2,"name":"القناة الثانية","tp":11727000,"sub_child_handle":[11]},
          {"handle":103,"id":3,"name":"قناة ثالثة","tp":11727000,"sub_child_handle":[11]},
          {"handle":201,"id":4,"name":"Channel Four","tp":12500000,"sub_child_handle":[12]},
          {"handle":202,"id":5,"name":"Channel Five","tp":12500000,"sub_child_handle":[12]}]}}
    """.trimIndent()

    private val radioJson = """
        {"subs":{"sub_child1":[
          {"handle":11,"parent_handle":0,"name":"Nilesat 102/201"}]},
         "channel_list":{"sub_child1":[
          {"handle":301,"id":1,"name":"راديو نايل","tp":11727000,"sub_child_handle":[11]},
          {"handle":302,"id":2,"name":"راديو ماس","tp":11727000,"sub_child_handle":[11]},
          {"handle":303,"id":3,"name":"Radio Three","tp":11727000,"sub_child_handle":[11]},
          {"handle":304,"id":4,"name":"راديو أوروبا","tp":12500000,"sub_child_handle":[12]}]}}
    """.trimIndent()

    private fun locked(): MockResponse =
        MockResponse().setResponseCode(401).setBody("<html>login</html>")

    @Before
    fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                if (path.startsWith("/api/login")) {
                    val body = request.body.readUtf8()
                    return if (body.contains("UserName=root") && body.contains("Password=root")) {
                        MockResponse().setResponseCode(200)
                            .setHeader("Set-Cookie", "SESSION=ok; path=/")
                            .setBody("{\"ret\":0}")
                    } else locked()
                }
                val authed = (request.getHeader("Cookie") ?: "").contains("SESSION=ok")
                if (!authed) return locked()
                return when {
                    path.startsWith("/json/channel/current") ->
                        MockResponse().setBody("{\"channel_current\":{\"channel_id\":1,\"channel_name\":\"x\",\"service\":" + mode + "}}")
                    path.startsWith("/json/channel/listrange") -> {
                        val start = Regex("start=(\\d+)").find(path)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        if (start > 0) MockResponse().setBody("{\"channel_list\":{\"sub_child1\":[]}}")
                        else MockResponse().setBody(if (mode == 2) radioJson else tvJson)
                    }
                    path.startsWith("/api/channel/servicenum") -> MockResponse().setBody("{\"num\":5}")
                    path.startsWith("/json/channel/list/num") -> MockResponse().setBody("{\"num\":5}")
                    path.startsWith("/api/channel/switchtype") -> {
                        val body = request.body.readUtf8()
                        mode = if (body.contains("servicetype=2")) 2 else 1
                        MockResponse().setBody("{\"ret\":0}")
                    }
                    path.startsWith("/live/1") -> {
                        val bytes = ByteArray(188)
                        bytes[0] = 0x47
                        MockResponse().setHeader("Content-Type", "video/mp2t").setBody(Buffer().write(bytes))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        port = server.port
    }

    @After
    fun stop() {
        server.shutdown()
    }

    @Test
    fun receiverToFileChain() {
        val rx = ReceiverClient("127.0.0.1", port, "root", "root", null)

        // 1) بورت الصفحة: الواجهة بترفض من غير جلسة، فالعميل بيسجل دخول لوحده
        assertEquals(port, rx.findWebPort(listOf(port)))
        assertTrue(rx.probe())

        // 2) قنوات التلفزيون
        val log = StringBuilder()
        val tvRes = rx.fetchList({ }, log)
        assertEquals("قنوات التلفزيون\n" + log.toString(), 5, tvRes.first.size)
        assertEquals("القناة الأولى", tvRes.first[0].name)
        assertEquals(2, tvRes.second.size)

        // 3) الراديو
        assertTrue(rx.switchType(2))
        val radioRes = rx.fetchList({ }, log)
        assertEquals("محطات الراديو\n" + log.toString(), 4, radioRes.first.size)
        assertTrue(rx.switchType(1))

        val names = HashMap<Int, String>()
        names.putAll(tvRes.second)
        names.putAll(radioRes.second)

        // 4) القائمة في الذاكرة
        val list = ChannelFile.build(tvRes.first, radioRes.first, names, "192.168.1.110", 9891)
        assertEquals(9, list.size)
        assertEquals("Sat¹TV", list[0].group)
        assertEquals("Sat¹TV", list[2].group)
        assertEquals("Sat¹Radio", list[3].group)
        assertEquals("Sat²TV", list[6].group)
        assertEquals("Sat²Radio", list[8].group)
        assertEquals(1, list[0].num)
        assertEquals(9, list[8].num)
        assertEquals("http://192.168.1.110:9891/live/1", list[0].url)
        assertEquals("http://192.168.1.110:9891/live/9", list[8].url)

        // 5) بورت البث
        assertEquals(port, rx.findStreamPort(listOf(port)))

        // 6) نص الملف + كتابته وقراءته
        val text = ChannelFile.text(tvRes.first, radioRes.first, names, "192.168.1.110", 9891)
        assertTrue(text.startsWith("#EXTM3U"))
        assertTrue(text.contains("# Sat¹ = Nilesat 102/201"))
        assertTrue(text.contains("group-title=\"Sat¹TV\""))
        assertTrue(text.contains("http://192.168.1.110:9891/live/1"))
        val f = File.createTempFile("iptvmas", ".m3u")
        f.writeText(text)
        val back = f.readText()
        assertEquals(text, back)
        val parsed = M3u.parse(back)
        assertEquals(9, parsed.size)
        assertEquals("Sat¹Radio", parsed[3].group)

        // 7) تعديل الآيبي وإعادة التصدير
        val edited = M3u.rewriteHost(back, "10.0.0.5", 9890)
        assertFalse(edited.contains("192.168.1.110"))
        assertTrue(edited.contains("http://10.0.0.5:9890/live/1"))
        assertTrue(edited.contains("http://10.0.0.5:9890/live/9"))
        assertEquals(9, M3u.parse(edited).size)
        val f2 = File.createTempFile("iptvmas2", ".m3u")
        f2.writeText(edited)
        assertEquals(edited, f2.readText())
        f.delete()
        f2.delete()
    }

    @Test
    fun m3uRoundTrip() {
        val src = """
            #EXTM3U
            #EXTINF:-1 tvg-chno="4" group-title="Sat¹TV",قناة عربية
            http://192.168.1.5:9891/live/4
            #EXTINF:-1 group-title="News",News One
            http://example.com/live/news.m3u8
        """.trimIndent()
        val ch = M3u.parse(src)
        assertEquals(2, ch.size)
        assertEquals("قناة عربية", ch[0].name)
        assertEquals("Sat¹TV", ch[0].group)
        assertEquals(4, ch[0].num)
        val again = M3u.parse(M3u.build(ch))
        assertEquals(2, again.size)
        assertEquals("News One", again[1].name)
    }
}
