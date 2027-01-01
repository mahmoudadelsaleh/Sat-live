package com.mas.iptvmas

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

/**
 * اختبار سلسلة الرسيفر كاملة على الـJVM: تسجيل دخول، قراءة قنوات،
 * بناء القائمة، كتابة الملف، قراءته، وتعديل الآيبي وإعادة التصدير.
 */
class ChainTest {

    private lateinit var server: HttpServer
    private var port = 0
    private var mode = 1          // 1 تلفزيون، 2 راديو
    private var authed = false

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

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        port = server.address.port

        server.createContext("/api/login") { ex ->
            val body = String(ex.requestBody.readBytes(), Charsets.UTF_8)
            if (body.contains("UserName=root") && body.contains("Password=root")) {
                authed = true
                ex.responseHeaders.add("Set-Cookie", "SESSION=ok; path=/")
                send(ex, 200, "{\"ret\":0}")
            } else {
                send(ex, 401, "bad login")
            }
        }
        server.createContext("/json/channel/current") { ex ->
            if (!check(ex)) return@createContext
            send(ex, 200, "{\"channel_current\":{\"channel_id\":1,\"channel_name\":\"x\",\"service\":" + mode + "}}")
        }
        server.createContext("/json/channel/listrange") { ex ->
            if (!check(ex)) return@createContext
            val q = ex.requestURI.query ?: ""
            val start = Regex("start=(\\d+)").find(q)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val json = if (mode == 2) radioJson else tvJson
            if (start > 0) send(ex, 200, "{\"channel_list\":{\"sub_child1\":[]}}") else send(ex, 200, json)
        }
        server.createContext("/api/channel/servicenum") { ex ->
            if (!check(ex)) return@createContext
            send(ex, 200, "{\"num\":5}")
        }
        server.createContext("/json/channel/list/num") { ex ->
            if (!check(ex)) return@createContext
            send(ex, 200, "{\"num\":5}")
        }
        server.createContext("/api/channel/switchtype") { ex ->
            if (!check(ex)) return@createContext
            val body = String(ex.requestBody.readBytes(), Charsets.UTF_8)
            mode = if (body.contains("servicetype=2")) 2 else 1
            send(ex, 200, "{\"ret\":0}")
        }
        server.createContext("/live/1") { ex ->
            val bytes = ByteArray(188)
            bytes[0] = 0x47
            ex.responseHeaders.add("Content-Type", "video/mp2t")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.executor = null
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
    }

    private fun check(ex: HttpExchange): Boolean {
        val cookie = ex.requestHeaders.getFirst("Cookie") ?: ""
        if (authed && cookie.contains("SESSION=ok")) return true
        send(ex, 401, "<html>login</html>")
        return false
    }

    private fun send(ex: HttpExchange, code: Int, body: String) {
        val b = body.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(code, b.size.toLong())
        ex.responseBody.use { it.write(b) }
    }

    @Test
    fun receiverToFileChain() {
        val rx = ReceiverClient("127.0.0.1", port, "root", "root", null)

        // 1) بورت الصفحة
        assertEquals(port, rx.findWebPort(listOf(port)))

        assertTrue(rx.probe())

        // 2) القنوات (بتسجيل دخول تلقائي لأن الواجهة بترفض من غير جلسة)
        val log = StringBuilder()
        val tvRes = rx.fetchList({ }, log)
        assertEquals("قنوات التلفزيون", 5, tvRes.first.size)
        assertEquals("القناة الأولى", tvRes.first[0].name)
        assertEquals(2, tvRes.second.size)

        // 3) الراديو
        assertTrue(rx.switchType(2))
        val radioRes = rx.fetchList({ }, log)
        assertEquals("محطات الراديو", 4, radioRes.first.size)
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
