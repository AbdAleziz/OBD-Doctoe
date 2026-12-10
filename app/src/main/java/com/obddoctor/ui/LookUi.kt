package com.obddoctor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.R
import com.obddoctor.obd.AppLook
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AppLook.title(): String = stringResource(
    when (this) {
        AppLook.GLASS -> R.string.look_glass
        AppLook.COCKPIT -> R.string.look_cockpit
        AppLook.SUNSET -> R.string.look_sunset
    },
)

@Composable
fun AppLook.description(): String = stringResource(
    when (this) {
        AppLook.GLASS -> R.string.look_glass_desc
        AppLook.COCKPIT -> R.string.look_cockpit_desc
        AppLook.SUNSET -> R.string.look_sunset_desc
    },
)

private fun DrawScope.arcPoint(c: Offset, radius: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset(c.x + cos(a).toFloat() * radius, c.y + sin(a).toFloat() * radius)
}

/**
 * معاينة مصغّرة للشكل مرسومة بلوحته هو (لا بلوحة الشكل المفعّل حالياً)،
 * فيرى المستخدم كل شكل كما سيبدو قبل أن يختاره.
 */
@Composable
fun LookPreview(look: AppLook, modifier: Modifier = Modifier) {
    val pal = look.palette
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(pal.bgTop, pal.bg, pal.bgBottom)),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
        )
        when (look) {
            AppLook.GLASS -> {
                val c = Offset(w / 2f, h * 0.34f)
                val r = w * 0.3f
                val total = 14
                for (i in 0 until total) {
                    val deg = 150f + 240f * (i + 0.5f) / total
                    val color = when {
                        i >= 11 -> pal.bad.copy(alpha = 0.6f)
                        i < 6 -> pal.accent
                        else -> pal.surfaceHigh
                    }
                    drawLine(color, arcPoint(c, r * 0.8f, deg), arcPoint(c, r, deg), strokeWidth = w * 0.03f, cap = StrokeCap.Round)
                }
            }
            AppLook.COCKPIT -> {
                val c = Offset(w / 2f, h * 0.34f)
                val r = w * 0.32f
                val total = 26
                for (i in 0 until total) {
                    val deg = 150f + 240f * (i + 0.5f) / total
                    val color = when {
                        i >= 21 -> pal.bad
                        i < 9 -> pal.accent
                        else -> pal.surfaceHigh
                    }
                    drawLine(color, arcPoint(c, r * 0.82f, deg), arcPoint(c, r, deg), strokeWidth = w * 0.02f, cap = StrokeCap.Round)
                }
            }
            AppLook.SUNSET -> {
                val total = 16
                val gap = w * 0.008f
                val left = w * 0.1f
                val segW = (w * 0.8f - gap * (total - 1)) / total
                val top = h * 0.3f
                for (i in 0 until total) {
                    val color = when {
                        i >= 13 -> pal.bad
                        i < 6 -> pal.accent
                        else -> Color.White.copy(alpha = 0.18f)
                    }
                    drawRoundRect(
                        color,
                        topLeft = Offset(left + i * (segW + gap), top),
                        size = Size(segW, h * 0.08f),
                        cornerRadius = CornerRadius(segW * 0.3f, segW * 0.3f),
                    )
                }
            }
        }
        // أربع بلاطات صغيرة (2×2)
        val tileW = w * 0.38f
        val tileH = h * 0.14f
        val gapX = w * 0.04f
        val startX = (w - tileW * 2f - gapX) / 2f
        val corner = CornerRadius(w * 0.05f, w * 0.05f)
        for (row in 0..1) {
            for (col in 0..1) {
                val tl = Offset(startX + col * (tileW + gapX), h * 0.55f + row * (tileH + h * 0.03f))
                drawRoundRect(pal.glassFill, tl, Size(tileW, tileH), corner)
                drawRoundRect(pal.glassBorder, tl, Size(tileW, tileH), corner, style = Stroke(1f))
                drawRoundRect(
                    pal.accent,
                    Offset(tl.x + tileW * 0.12f, tl.y + tileH * 0.72f),
                    Size(tileW * 0.55f, tileH * 0.1f),
                    CornerRadius(tileH * 0.05f, tileH * 0.05f),
                )
            }
        }
        // شريط سفلي
        drawRoundRect(
            Brush.verticalGradient(listOf(pal.navGlassTop, pal.navGlassBottom)),
            topLeft = Offset(w * 0.08f, h * 0.9f),
            size = Size(w * 0.84f, h * 0.06f),
            cornerRadius = CornerRadius(w * 0.1f, w * 0.1f),
        )
    }
}

/**
 * شاشة الاختيار عند أول تشغيل. تظهر مرة واحدة فقط (حتى يُحفظ اختيار)،
 * ثم يُغيَّر الشكل من «إضافات ← المظهر».
 */
@Composable
fun LookChooser(onPick: (AppLook) -> Unit) {
    // ألوان ثابتة محايدة: لا شكل مفعّل بعد
    val bg = Color(0xFF0C1417)
    val textColor = Color(0xFFE2E3E8)
    val muted = Color(0xFF9AA5AC)
    val accent = Color(0xFF93CDEB)
    var selected by rememberSaveable { mutableStateOf(AppLook.GLASS.code) }
    val current = AppLook.decode(selected) ?: AppLook.GLASS

    Column(
        Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
    ) {
        Text(
            stringResource(R.string.look_choose_title),
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
        )
        Text(
            stringResource(R.string.look_choose_sub),
            fontSize = 14.sp,
            color = muted,
            modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppLook.entries.forEach { look ->
                val on = look == current
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(if (on) Color(0x1F93CDEB) else Color(0xFF151C22))
                        .border(if (on) 2.dp else 1.dp, if (on) accent else Color(0xFF26303A), shape)
                        .clickable { selected = look.code }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LookPreview(look, Modifier.fillMaxWidth().aspectRatio(0.5f))
                    Text(
                        look.title(),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (on) accent else textColor,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Text(
                        look.description(),
                        fontSize = 11.sp,
                        color = muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onPick(current) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = bg),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(stringResource(R.string.look_start), fontSize = 17.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** قسم «المظهر» داخل شاشة الإضافات: صف لكل شكل بمعاينته وعلامة على المفعّل. */
@Composable
fun LookSettings(current: AppLook, onSelect: (AppLook) -> Unit) {
    Card {
        AppLook.entries.forEachIndexed { i, look ->
            if (i > 0) HorizontalDivider(color = Ink.line)
            val on = look == current
            val selectedCd = stringResource(R.string.look_selected_cd)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(look) }
                    .semantics { if (on) contentDescription = selectedCd }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LookPreview(look, Modifier.width(44.dp).height(88.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        look.title(),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (on) Ink.accent else Ink.text,
                    )
                    Text(look.description(), fontSize = 13.sp, color = Ink.muted, modifier = Modifier.padding(top = 2.dp))
                }
                if (on) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        tint = Ink.accent,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}
