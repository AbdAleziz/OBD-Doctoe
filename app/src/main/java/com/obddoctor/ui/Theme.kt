package com.obddoctor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection

/**
 * لوحة الألوان مأخوذة من التصميم المرجعي:
 * خلفية شبه سوداء مزرقة، بلاطات رمادية داكنة، ولمسة سماوية واحدة للتمييز.
 */
object Ink {
    val bg = Color(0xFF0C1417)
    val surface = Color(0xFF1B2026)
    val surfaceHigh = Color(0xFF2E3639)
    val navBg = Color(0xFF16232B)
    val navPill = Color(0xFF374955)
    val line = Color(0xFF242C33)
    val track = Color(0xFF1A1F25)
    val accent = Color(0xFF93CDEB)
    val accentDim = Color(0xFF5E8CA3)
    val text = Color(0xFFE2E3E8)
    val textDim = Color(0xFFC1C8CE)
    val muted = Color(0xFF8D979E)
    val ok = Color(0xFF3FA34A)
    val warn = Color(0xFFD4A62A)
    val bad = Color(0xFFC0392B)

    // ---- الطبقة الزجاجية (دمج تصميم «زجاجي» مع الكوكبيت) ----
    val bgTop = Color(0xFF121A23)
    val bgBottom = Color(0xFF090D12)
    val glassFill = Color(0x1496BEE6)
    val glassBorder = Color(0x17FFFFFF)
    val navGlassTop = Color(0x4D8ECAE6)
    val navGlassBottom = Color(0x294682C8)
    val navBorder = Color(0x52FFFFFF)
    val navActive = Color(0x38FFFFFF)
}

/** بطاقة زجاجية: تعبئة شفافة مزرقة + حدّ رفيع. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(18.dp)): Modifier =
    this.clip(shape).background(Ink.glassFill, shape).border(1.dp, Ink.glassBorder, shape)

val Mono = FontFamily.Monospace

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Ink.accent,
        onPrimary = Ink.bg,
        background = Ink.bg,
        surface = Ink.surface,
        surfaceVariant = Ink.surfaceHigh,
        onBackground = Ink.text,
        onSurface = Ink.text,
        onSurfaceVariant = Ink.muted,
        outline = Ink.line,
        error = Ink.bad,
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
