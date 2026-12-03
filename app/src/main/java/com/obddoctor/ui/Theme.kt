package com.obddoctor.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection

/** لون واحد للتمييز (كهرماني مثل إضاءة لوحة العدادات). الأخضر/الأصفر/الأحمر للخطورة فقط. */
object Ink {
    val bg = Color(0xFF1E2630)
    val line = Color(0xFF334050)
    val track = Color(0xFF2E3A48)
    val text = Color(0xFFE6E9ED)
    val muted = Color(0xFF8D98A5)
    val amber = Color(0xFFF0A030)
    val ok = Color(0xFF5FB36A)
    val warn = Color(0xFFE6C84A)
    val bad = Color(0xFFE5534B)
}

val Mono = FontFamily.Monospace

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Ink.amber,
        onPrimary = Ink.bg,
        background = Ink.bg,
        surface = Ink.bg,
        onBackground = Ink.text,
        onSurface = Ink.text,
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
