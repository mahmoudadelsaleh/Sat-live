package com.mas.iptvmas

/**
 * سلسلة الملف: تحويل قنوات الرسيفر لقائمة، وبناء نص m3u.
 * كل ده منطق خالص من غير أندرويد، عشان يختبر على الـJVM.
 */
object ChannelFile {

    /** ترتيب الأقمار: بترتيب ظهورها في التلفزيون الأول وبعدين الراديو. */
    fun satOrder(tv: List<RxChannel>, radio: List<RxChannel>, satNames: Map<Int, String>): List<String> {
        val order = ArrayList<String>()
        val tvTp = tpMap(tv)
        for (c in tv) {
            val s = satOf(c, tvTp, satNames)
            if (!order.contains(s)) order.add(s)
        }
        val rdTp = tpMap(radio)
        for (c in radio) {
            val s = satOf(c, rdTp, satNames)
            if (!order.contains(s)) order.add(s)
        }
        return order
    }

    fun tpMap(list: List<RxChannel>): Map<Int, Int> {
        val m = HashMap<Int, Int>()
        for (c in list) if (c.sat >= 0 && c.tp >= 0) m[c.tp shr 16] = c.sat
        return m
    }

    fun satOf(c: RxChannel, tpSat: Map<Int, Int>, satNames: Map<Int, String>): String {
        val key = if (c.sat >= 0) c.sat else tpSat[c.tp shr 16] ?: -1
        val nm = satNames[key]
        if (!nm.isNullOrBlank()) return nm
        return if (key >= 0) "قمر " + key else "قمر"
    }

    /** القائمة النهائية: لكل قمر مجموعة تلفزيون وبعدها راديو، وترقيم متصل 1..n. */
    fun build(tv: List<RxChannel>, radio: List<RxChannel>, satNames: Map<Int, String>, host: String, port: Int): List<Channel> {
        val order = satOrder(tv, radio, satNames)
        val tvTp = tpMap(tv)
        val rdTp = tpMap(radio)
        val tvBySat = LinkedHashMap<String, MutableList<RxChannel>>()
        for (c in tv) {
            val s = satOf(c, tvTp, satNames)
            tvBySat.getOrPut(s) { ArrayList() }.add(c)
        }
        val rdBySat = LinkedHashMap<String, MutableList<RxChannel>>()
        for (c in radio) {
            val s = satOf(c, rdTp, satNames)
            rdBySat.getOrPut(s) { ArrayList() }.add(c)
        }
        val out = ArrayList<Channel>()
        var n = 0
        for (i in order.indices) {
            val s = order[i]
            val tag = "Sat" + M3u.sup(i + 1)
            val tvs = tvBySat[s]
            if (tvs != null) for (c in tvs) {
                n++
                out.add(Channel(c.name, "http://" + host + ":" + port + "/live/" + n, tag + "TV", n))
            }
            val rds = rdBySat[s]
            if (rds != null) for (c in rds) {
                n++
                out.add(Channel(c.name, "http://" + host + ":" + port + "/live/" + n, tag + "Radio", n))
            }
        }
        return out
    }

    /** نص الملف كامل: الهيدر وتعليقات الأقمار وبعده القنوات. */
    fun text(tv: List<RxChannel>, radio: List<RxChannel>, satNames: Map<Int, String>, host: String, port: Int): String {
        val list = build(tv, radio, satNames, host, port)
        val order = satOrder(tv, radio, satNames)
        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        sb.append("# IPTVmas — قائمة قنوات الرسيفر\n")
        sb.append("# الرسيفر: ").append(host).append(':').append(port).append('\n')
        sb.append("# القنوات: ").append(list.size).append('\n')
        for (i in order.indices) {
            sb.append("# Sat").append(M3u.sup(i + 1)).append(" = ").append(order[i]).append('\n')
        }
        sb.append(M3u.build(list))
        return sb.toString()
    }
}
