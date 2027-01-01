package com.mas.satipmas.activator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.mas.satipmas.activator.ui.ActivatorTheme
import com.mas.satipmas.activator.ui.AppRoot

/** حالة القفل المشتركة بين الواجهة ودورة حياة النشاط. */
object Session {
    var locked by mutableStateOf(true)
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ActivatorTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AppRoot()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // عند الخروج للخلفية: امسح المفتاح واطلب كلمة السر من جديد.
        if (!isChangingConfigurations) {
            KeyVault.lock()
            Session.locked = true
        }
    }
}
