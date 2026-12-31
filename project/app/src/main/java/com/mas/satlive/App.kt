package com.mas.satlive

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * بيكتب أي كراش في ملف، وبينسخ نصه على الحافظة كمان،
 * عشان لو التطبيق قفل قبل ما يفتح نقدر نعرف السبب من غير logcat.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        install(this)
    }

    companion object {
        private var done = false

        fun install(ctx: Context) {
            if (done) return
            done = true
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                try {
                    val sw = StringWriter()
                    e.printStackTrace(PrintWriter(sw))
                    val when_ = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                    val text = "SatLive 2 crash — $when_\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                        "${Build.MANUFACTURER} ${Build.MODEL}\n\n" + sw.toString()
                    try { File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "crash.txt").writeText(text) } catch (x: Throwable) { }
                    try { File(ctx.filesDir, "crash.txt").writeText(text) } catch (x: Throwable) { }
                    try {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("SatLive crash", text.take(4000)))
                    } catch (x: Throwable) { }
                } catch (x: Throwable) { }
                prev?.uncaughtException(t, e)
            }
        }
    }
}
