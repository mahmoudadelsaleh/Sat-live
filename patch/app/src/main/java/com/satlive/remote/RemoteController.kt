package com.satlive.remote

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class RemoteController(private val context: Context) {
    enum class KeyCmd(val code: String) {
        VOL_UP("VOL_UP"), VOL_DOWN("VOL_DOWN"),
        CH_UP("CH_UP"), CH_DOWN("CH_DOWN"),
        OK("OK"), BACK("BACK")
    }

    fun feedback(haptic: Boolean = true, sound: Boolean = true) {
        if (sound) {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.35f)
        }
        if (!haptic) return
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib?.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vib?.vibrate(20)
        }
    }

    suspend fun sendCommand(ip: String, cmd: KeyCmd, tpl: String = "http://%s/remote?cmd=%s"): Result<Int> =
        withContext(Dispatchers.IO) {
            try {
                val conn = (URL(String.format(tpl, ip, cmd.code)).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 1500
                    readTimeout = 1500
                }
                val code = conn.responseCode
                conn.disconnect()
                Result.success(code)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
