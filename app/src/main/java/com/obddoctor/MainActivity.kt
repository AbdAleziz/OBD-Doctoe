package com.obddoctor

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.obddoctor.ui.App
import com.obddoctor.ui.AppTheme

class MainActivity : ComponentActivity() {
    private val vm: ObdViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { AppTheme { App(vm) } }
        // حماية من التراكب (Tapjacking): تُتجاهل اللمسات إذا كانت نافذة أخرى تغطي التطبيق
        window.decorView.filterTouchesWhenObscured = true
    }
}
