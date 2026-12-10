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
 * ألوان التطبيق. القيم تأتي من لوحة الشكل المختار (زجاجي / كوكبيت / غروب) في Look.kt؛
 * الشكل الزجاجي هو اللوحة الأصلية: خلفية شبه سوداء مزرقة ولمسة سماوية واحدة للتمييز.
 */
object Ink {
    // كل خاصية تقرأ من لوحة الشكل المفعّل (LookState)، فتتبدّل ألوان التطبيق كله دفعة واحدة
    private val p: InkPalette get() = LookState.current.palette

    val bg: Color get() = p.bg
    val surface: Color get() = p.surface
    val surfaceHigh: Color get() = p.surfaceHigh
    val navBg: Color get() = p.navBg
    val navPill: Color get() = p.navPill
    val line: Color get() = p.line
    val track: Color get() = p.track
    val accent: Color get() = p.accent
    val accentDim: Color get() = p.accentDim
    val text: Color get() = p.text
    val textDim: Color get() = p.textDim
    val muted: Color get() = p.muted
    val ok: Color get() = p.ok
    val warn: Color get() = p.warn
    val bad: Color get() = p.bad

    // ---- الطبقة الزجاجية والشريط السفلي ----
    val bgTop: Color get() = p.bgTop
    val bgBottom: Color get() = p.bgBottom
    val glassFill: Color get() = p.glassFill
    val glassBorder: Color get() = p.glassBorder
    val navGlassTop: Color get() = p.navGlassTop
    val navGlassBottom: Color get() = p.navGlassBottom
    val navBorder: Color get() = p.navBorder
    val navActive: Color get() = p.navActive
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
