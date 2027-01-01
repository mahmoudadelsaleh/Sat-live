package com.mas.iptvmas

/** قناة في أي قائمة: من مصدر IPTV أو من الرسيفر. */
data class Channel(
    val name: String,
    val url: String,
    val group: String = "",
    val num: Int = 0,
    val logo: String = "",
    val opts: List<String> = emptyList()
) {
    /** مفتاح ثابت للمفضلة: المصدر + الرابط. */
    fun key(sourceId: String): String = sourceId + "|" + url
}

/** مصدر قنوات: Xtream أو رابط m3u أو ملف m3u أو رابط مباشر. */
data class Source(
    val id: String,
    val type: String,
    val name: String,
    val host: String = "",
    val port: String = "",
    val user: String = "",
    val pass: String = "",
    val url: String = ""
) {
    fun detail(): String = when (type) {
        "xtream" -> host + (if (port.isNotBlank()) ":" + port else "") + (if (user.isNotBlank()) " · " + user else "")
        "file" -> url.substringAfterLast('/')
        else -> url
    }

    fun typeLabel(): String = when (type) {
        "xtream" -> "Xtream"
        "m3u" -> "رابط M3U"
        "file" -> "ملف M3U"
        else -> "رابط مباشر"
    }
}

/** ملف m3u صدّرناه من الرسيفر. */
data class Export(val name: String, val path: String, val host: String, val port: Int, val count: Int, val at: Long)

/** القائمة اللي المشغل بيفتحها. */
object Playback {
    var list: List<Channel> = emptyList()
    var index: Int = 0
    var title: String = ""
    var sourceId: String = ""

    fun set(l: List<Channel>, i: Int, t: String, sid: String) {
        list = l
        index = i
        title = t
        sourceId = sid
    }

    fun current(): Channel? = list.getOrNull(index)
}
