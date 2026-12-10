package com.obddoctor.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.obddoctor.obd.AppLook

/** لوحة ألوان كاملة لشكل واحد. أسماء الحقول تطابق [Ink]. */
class InkPalette(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val navBg: Color,
    val navPill: Color,
    val line: Color,
    val track: Color,
    val accent: Color,
    val accentDim: Color,
    val text: Color,
    val textDim: Color,
    val muted: Color,
    val ok: Color,
    val warn: Color,
    val bad: Color,
    val bgTop: Color,
    val bgBottom: Color,
    val glassFill: Color,
    val glassBorder: Color,
    val navGlassTop: Color,
    val navGlassBottom: Color,
    val navBorder: Color,
    val navActive: Color,
)

private val GlassPalette = InkPalette(
    bg = Color(0xFF0C1417),
    surface = Color(0xFF1B2026),
    surfaceHigh = Color(0xFF2E3639),
    navBg = Color(0xFF16232B),
    navPill = Color(0xFF374955),
    line = Color(0xFF242C33),
    track = Color(0xFF1A1F25),
    accent = Color(0xFF93CDEB),
    accentDim = Color(0xFF5E8CA3),
    text = Color(0xFFE2E3E8),
    textDim = Color(0xFFC1C8CE),
    muted = Color(0xFF8D979E),
    ok = Color(0xFF3FA34A),
    warn = Color(0xFFD4A62A),
    bad = Color(0xFFC0392B),
    bgTop = Color(0xFF121A23),
    bgBottom = Color(0xFF090D12),
    glassFill = Color(0x1496BEE6),
    glassBorder = Color(0x17FFFFFF),
    navGlassTop = Color(0x4D8ECAE6),
    navGlassBottom = Color(0x294682C8),
    navBorder = Color(0x52FFFFFF),
    navActive = Color(0x38FFFFFF),
)

private val CockpitPalette = InkPalette(
    bg = Color(0xFF0B1115),
    surface = Color(0xFF161D23),
    surfaceHigh = Color(0xFF27313A),
    navBg = Color(0xFF16232B),
    navPill = Color(0xFF374955),
    line = Color(0xFF222B33),
    track = Color(0xFF141A20),
    accent = Color(0xFF8FCDEB),
    accentDim = Color(0xFF5E8CA3),
    text = Color(0xFFE4E6EA),
    textDim = Color(0xFFC1C8CE),
    muted = Color(0xFF8A949B),
    ok = Color(0xFF3FA34A),
    warn = Color(0xFFD4A62A),
    bad = Color(0xFFD2483A),
    bgTop = Color(0xFF0B1115),
    bgBottom = Color(0xFF0B1115),
    glassFill = Color(0xFF151C22),
    glassBorder = Color(0xFF232C34),
    navGlassTop = Color(0xFF16232B),
    navGlassBottom = Color(0xFF16232B),
    navBorder = Color(0xFF24323C),
    navActive = Color(0xFF374955),
)

private val SunsetPalette = InkPalette(
    bg = Color(0xFF3A1456),
    surface = Color(0xFF4B2169),
    surfaceHigh = Color(0xFF62367F),
    navBg = Color(0xFF4B2169),
    navPill = Color(0xFF62367F),
    line = Color(0xFF5A2F78),
    track = Color(0xFF2E0F47),
    accent = Color(0xFFFFC233),
    accentDim = Color(0xFFC9962A),
    text = Color(0xFFFFF4FA),
    textDim = Color(0xFFEBD9F5),
    muted = Color(0xFFC8B0DC),
    ok = Color(0xFF4ADE9A),
    warn = Color(0xFFFFB020),
    bad = Color(0xFFFF5468),
    bgTop = Color(0xFF2A0F47),
    bgBottom = Color(0xFFC8501E),
    glassFill = Color(0x26FFFFFF),
    glassBorder = Color(0x40FFFFFF),
    navGlassTop = Color(0x40FFFFFF),
    navGlassBottom = Color(0x2EFFFFFF),
    navBorder = Color(0x59FFFFFF),
    navActive = Color(0x40FFFFFF),
)

val AppLook.palette: InkPalette
    get() = when (this) {
        AppLook.GLASS -> GlassPalette
        AppLook.COCKPIT -> CockpitPalette
        AppLook.SUNSET -> SunsetPalette
    }

/**
 * الشكل المفعّل الآن. حالة Compose، فكل قراءة لـ [Ink] داخل واجهة تُعيد رسمها تلقائياً عند التبديل.
 * يكتبها ObdViewModel عند الإقلاع وعند اختيار شكل جديد (دائماً من الخيط الرئيسي).
 */
object LookState {
    var current: AppLook by mutableStateOf(AppLook.GLASS)
}
