package com.mas.satlive

import android.content.Context

/** صوت ضغطة زي ريموت حقيقي (بيحترم إعدادات النظام). */
object Clicks {
    fun tick(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.playSoundEffect(android.media.AudioManager.FX_KEY_CLICK)
        } catch (e: Exception) { }
    }
}
