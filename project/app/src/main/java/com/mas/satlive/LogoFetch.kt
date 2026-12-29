package com.mas.satlive

import android.content.Context
import android.graphics.BitmapFactory

/**
 * يحاول يجيب شعار القناة من الرسيفر نفسه مرة واحدة لكل قناة.
 * مسارات الشعار مش موثّقة في الرسيفر، فبنجرّب المعتاد ونحفظ النتيجة (نجاح أو فشل)
 * عشان ما نضربش الرسيفر كل مرة. ولو مفيش شعار، الصفحة بتعرض أول حرف زي الأول.
 */
object LogoFetch {
    fun ensure(ctx: Context, api: ReceiverApi, id: Int, name: String): Boolean {
        if (name.isBlank() || id < 0) return false
        if (LogoStore.load(ctx, name) != null) return false
        val p = ctx.getSharedPreferences("satlive", Context.MODE_PRIVATE)
        val key = "logotried_" + name.trim().lowercase().hashCode()
        if (p.getBoolean(key, false)) return false
        p.edit().putBoolean(key, true).apply()
        val bytes = api.fetchChannelLogo(id) ?: return false
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
        return LogoStore.saveBitmap(ctx, name, bmp)
    }
}
