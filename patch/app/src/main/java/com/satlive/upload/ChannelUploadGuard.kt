package com.satlive.upload

import java.io.File

object ChannelUploadGuard {
    private val allowed = setOf("bin", "sdx", "udf", "abs", "m3u", "m3u8")
    data class Result(val ok: Boolean, val reason: String)

    fun validate(file: File, maxBytes: Long = 16L * 1024 * 1024): Result {
        if (!file.exists() || !file.isFile) return Result(false, "الملف غير موجود")
        val ext = file.extension.lowercase()
        if (ext !in allowed) return Result(false, "امتداد غير مدعوم: .$ext")
        if (file.length() <= 0L || file.length() > maxBytes) return Result(false, "حجم غير مسموح")
        return Result(true, "جاهز للتأكيد")
    }
}
