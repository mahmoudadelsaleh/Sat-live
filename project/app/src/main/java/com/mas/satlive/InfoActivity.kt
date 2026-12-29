package com.mas.satlive

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity

/** صفحتا «طريقة التشغيل» و«عن البرنامج والمطوّر» (نفس محتوى التابين). */
class InfoActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val about = intent.getStringExtra("mode") == "about"
        val content = if (about) {
            InfoPages.about(this) {
                startActivity(Intent(this, InfoActivity::class.java).putExtra("mode", "help"))
            }
        } else InfoPages.help(this)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(content)
        })
    }
}
