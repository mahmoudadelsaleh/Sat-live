package com.mas.satlive

import android.graphics.Color
import android.os.Bundle
import android.widget.ScrollView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** شاشة الاشتراك والتفعيل (نفس محتوى تاب التفعيل). */
class ActivationActivity : AppCompatActivity() {
    private lateinit var panel: ActivationPanel

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        panel = ActivationPanel(this) { finish() }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(panel.view)
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (License.check(this@ActivationActivity).active) finish() else finishAffinity()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (::panel.isInitialized) panel.refresh()
    }
}
