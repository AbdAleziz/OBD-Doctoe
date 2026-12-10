package com.obddoctor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import kotlin.math.roundToInt
import com.obddoctor.obd.Pid
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Box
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

/** قراءة تجريبية تظهر في بلاطة المعاينة. */
private class SampleTile(val pid: Pid, val value: String, val fraction: Float)

private val CockpitTiles = listOf(
    SampleTile(Pid.COOLANT, "89", 0.60f),
    SampleTile(Pid.VOLTS, "14.1", 0.70f),
    SampleTile(Pid.INTAKE_TEMP, "31", 0.30f),
    SampleTile(Pid.LOAD, "34", 0.34f),
)

private val DefaultTiles = listOf(
    SampleTile(Pid.SPEED, "62", 0.25f),
    SampleTile(Pid.COOLANT, "89", 0.60f),
    SampleTile(Pid.VOLTS, "14.1", 0.70f),
    SampleTile(Pid.LOAD, "34", 0.34f),
)

/** عدّاد قوسي من الشرطات: المضاء بلون التمييز، والأخير أحمر (منطقة الخطر). */
@Composable
private fun MockDial(pal: InkPalette, look: AppLook, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val c = Offset(w / 2f, h * 0.54f)
        val r = minOf(w * 0.46f, h * 0.5f)
        val cockpit = look == AppLook.COCKPIT
        val total = if (cockpit) 40 else 24
        val lit = (total * 0.27f).roundToInt()
        val redFrom = (total * 0.82f).toInt()
        val inner = if (cockpit) 0.84f else 0.76f
        val stroke = if (cockpit) w * 0.012f else w * 0.022f
        for (i in 0 until total) {
            val deg = 150f + 240f * (i + 0.5f) / total
            val color = when {
                i < lit -> pal.accent
                i >= redFrom -> pal.bad.copy(alpha = 0.8f)
                else -> pal.surfaceHigh
            }
            drawLine(color, arcPoint(c, r * inner, deg), arcPoint(c, r, deg), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** شريط الدورات الأفقي المقسّم لشكل «غروب»: يتدرّج من الأصفر إلى البرتقالي وينتهي بمنطقة حمراء. */
@Composable
private fun MockSegments(pal: InkPalette, modifier: Modifier) {
    Canvas(modifier) {
        val total = 28
        val lit = 8
        val gap = size.width * 0.008f
        val segW = (size.width - gap * (total - 1)) / total
        for (i in 0 until total) {
            val color = when {
                i < lit -> lerp(pal.accent, Color(0xFFFF7A1A), i / (lit - 1f))
                i >= 24 -> pal.bad
                else -> Color.White.copy(alpha = 0.18f)
            }
            drawRoundRect(
                color,
                topLeft = Offset(i * (segW + gap), 0f),
                size = Size(segW, size.height),
                cornerRadius = CornerRadius(segW * 0.3f, segW * 0.3f),
            )
        }
    }
}

@Composable
private fun MockTile(pal: InkPalette, tile: SampleTile, bar: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .background(pal.glassFill)
            .border(1.dp, pal.glassBorder, shape)
            .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        Text(
            stringResource(if (tile.pid == Pid.VOLTS) R.string.look_prev_battery else tile.pid.labelRes),
            fontSize = 9.sp,
            color = pal.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
            Text(tile.value, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = pal.text)
            Spacer(Modifier.width(3.dp))
            Text(tile.pid.unit, fontSize = 9.sp, color = pal.muted, modifier = Modifier.padding(bottom = 3.dp))
        }
        Box(
            Modifier
                .padding(top = 5.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(pal.track),
        ) {
            Box(Modifier.fillMaxWidth(tile.fraction).fillMaxHeight().background(bar))
        }
    }
}

/**
 * معاينة كبيرة لشاشة «الحالة» بالشكل المعطى، بكل تفاصيلها (رأس الشاشة، بطاقة السيارة، العداد،
 * القراءات، تنبيه الكود، شريط التنقل) ومرسومة بلوحة ألوان ذلك الشكل، فيرى المستخدم ما سيحصل عليه فعلاً.
 * مصمَّمة لعرض نحو 300dp ونسبة 1:2.
 */
@Composable
fun LookMockup(look: AppLook, modifier: Modifier = Modifier) {
    val pal = look.palette
    val tiles = if (look == AppLook.COCKPIT) CockpitTiles else DefaultTiles
    val cardShape = RoundedCornerShape(16.dp)
    val sunsetBars = listOf(pal.bad, pal.warn, pal.ok, pal.warn)

    Box(
        modifier
            .clip(RoundedCornerShape(34.dp))
            .background(Color(0xFF15181C))
            .padding(6.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(pal.bgTop, pal.bg, pal.bgBottom)))
                .padding(horizontal = 12.dp),
        ) {
            // شريط الحالة
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("9:41", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = pal.text)
                Spacer(Modifier.weight(1f))
                Box(Modifier.width(15.dp).height(7.dp).clip(RoundedCornerShape(2.dp)).background(pal.text.copy(alpha = 0.8f)))
            }

            // رأس الشاشة: العنوان وحالة الاتصال
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.title_status),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (look == AppLook.COCKPIT) pal.accent else pal.text,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(pal.glassFill)
                        .border(1.dp, pal.glassBorder, RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(pal.ok))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.conn_connected_short), fontSize = 9.sp, color = pal.textDim)
                }
            }

            // بطاقة السيارة
            when (look) {
                AppLook.GLASS -> Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(pal.glassFill)
                        .border(1.dp, pal.glassBorder, cardShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(R.string.look_prev_car_year), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text)
                    Text(stringResource(R.string.look_prev_meta), fontSize = 9.sp, color = pal.muted)
                }
                AppLook.COCKPIT -> Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(pal.glassFill)
                        .border(1.dp, pal.glassBorder, cardShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.look_prev_car_year), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.text)
                            Text(stringResource(R.string.look_prev_meta), fontSize = 9.sp, color = pal.muted)
                        }
                        Text(
                            "✓ " + stringResource(R.string.look_prev_ok),
                            fontSize = 9.sp,
                            color = pal.ok,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(pal.ok.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(stringResource(R.string.look_prev_sensors), "ISO 15765-4 CAN").forEach { chip ->
                            Text(
                                chip,
                                fontSize = 8.sp,
                                color = pal.textDim,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(1.dp, pal.glassBorder, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                AppLook.SUNSET -> Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                    Text(stringResource(R.string.look_prev_car), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = pal.text)
                    Text(stringResource(R.string.look_prev_meta_long), fontSize = 9.sp, color = pal.muted)
                }
            }
            Spacer(Modifier.height(8.dp))

            // العداد
            if (look == AppLook.SUNSET) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(pal.glassFill)
                        .border(1.dp, pal.glassBorder, cardShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(stringResource(Pid.RPM.labelRes), fontSize = 10.sp, color = pal.muted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("2150", fontSize = 42.sp, fontWeight = FontWeight.Bold, color = pal.text)
                        Spacer(Modifier.width(6.dp))
                        Text("RPM", fontSize = 11.sp, color = pal.muted, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    MockSegments(pal, Modifier.padding(top = 4.dp).fillMaxWidth().height(14.dp))
                    // مقياس 0..8 يُرسم دائماً من اليسار لليمين مهما كان اتجاه اللغة
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf("0", "2", "4", "6", "8").forEach { Text(it, fontSize = 8.sp, color = pal.muted) }
                        }
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(cardShape)
                        .background(pal.glassFill)
                        .border(1.dp, pal.glassBorder, cardShape),
                    contentAlignment = Alignment.Center,
                ) {
                    MockDial(pal, look, Modifier.fillMaxSize().padding(10.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("2150", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = pal.text)
                        Text(stringResource(R.string.look_prev_rpm_unit), fontSize = 9.sp, color = pal.muted)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            // القراءات الأربع (2×2)
            for (row in 0..1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (col in 0..1) {
                        val i = row * 2 + col
                        MockTile(
                            pal,
                            tiles[i],
                            if (look == AppLook.SUNSET) sunsetBars[i] else pal.accent,
                            Modifier.weight(1f),
                        )
                    }
                }
                if (row == 0) Spacer(Modifier.height(8.dp))
            }

            // تنبيه كود قيد الانتظار: يظهر في «غروب» بلون بارز
            if (look == AppLook.SUNSET) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(pal.bad.copy(alpha = 0.22f))
                        .border(1.dp, pal.bad.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.look_prev_dtc_title), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = pal.text)
                        Text(stringResource(R.string.look_prev_dtc_desc), fontSize = 8.sp, color = pal.textDim)
                    }
                    Text("⚠", fontSize = 14.sp, color = pal.warn)
                }
            }

            Spacer(Modifier.weight(1f))

            // شريط التنقل السفلي
            val navShape = RoundedCornerShape(22.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(navShape)
                    .background(Brush.verticalGradient(listOf(pal.navGlassTop, pal.navGlassBottom)))
                    .border(1.dp, pal.navBorder, navShape)
                    .padding(4.dp),
            ) {
                Tab.entries.forEach { tab ->
                    val on = tab == Tab.STATUS
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (on) pal.navActive else Color.Transparent)
                            .padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            painterResource(tab.icon),
                            contentDescription = null,
                            tint = if (on) pal.text else pal.textDim,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            stringResource(tab.label),
                            fontSize = 7.sp,
                            color = if (on) pal.text else pal.textDim,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppLook.features(): List<String> {
    val ids = when (this) {
        AppLook.GLASS -> listOf(R.string.look_glass_f1, R.string.look_glass_f2, R.string.look_glass_f3)
        AppLook.COCKPIT -> listOf(R.string.look_cockpit_f1, R.string.look_cockpit_f2, R.string.look_cockpit_f3)
        AppLook.SUNSET -> listOf(R.string.look_sunset_f1, R.string.look_sunset_f2, R.string.look_sunset_f3)
    }
    return ids.map { stringResource(it) }
}

/** نقاط الألوان الأربع المميزة للشكل. */
private fun AppLook.swatches(): List<Color> {
    val p = palette
    return when (this) {
        AppLook.GLASS -> listOf(p.accent, p.accentDim, p.surface, p.bg)
        AppLook.COCKPIT -> listOf(p.warn, p.accent, p.surface, p.bg)
        AppLook.SUNSET -> listOf(p.accent, p.bgBottom, p.surface, p.bgTop)
    }
}

/** بطاقة شكل واحد في شاشة الاختيار: معاينة كبيرة ثم الاسم والوصف والمزايا والألوان وزر الاختيار. */
@Composable
private fun LookOptionCard(look: AppLook, on: Boolean, onClick: () -> Unit) {
    val accent = Color(0xFF93CDEB)
    val textColor = Color(0xFFE2E3E8)
    val muted = Color(0xFF9AA5AC)
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (on) Color(0x1F93CDEB) else Color(0xFF151C22))
            .border(if (on) 2.dp else 1.dp, if (on) accent else Color(0xFF26303A), shape)
            .clickable(onClick = onClick)
            .semantics { selected = on }
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LookMockup(look, Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(0.5f))
        Text(
            look.title(),
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = if (on) accent else textColor,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            look.description(),
            fontSize = 14.sp,
            color = muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            look.features().forEach { f ->
                Row {
                    Text("•", fontSize = 14.sp, color = accent)
                    Spacer(Modifier.width(8.dp))
                    Text(f, fontSize = 14.sp, color = Color(0xFFC1C8CE), modifier = Modifier.weight(1f))
                }
            }
        }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            look.swatches().forEach { c ->
                Box(Modifier.size(26.dp).clip(CircleShape).background(c).border(1.dp, Color(0x33FFFFFF), CircleShape))
            }
        }
        Box(
            Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (on) accent else Color.Transparent)
                .border(1.dp, if (on) accent else Color(0xFF3A4651), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(if (on) R.string.look_picked else R.string.look_pick),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (on) Color(0xFF0C1417) else textColor,
            )
        }
    }
}

/**
 * شاشة الاختيار عند أول تشغيل. تظهر مرة واحدة فقط (حتى يُحفظ اختيار)،
 * ثم يُغيَّر الشكل من «إضافات ← المظهر». كل شكل يظهر بمعاينة كبيرة كاملة التفاصيل،
 * وزر «ابدأ» ثابت أسفل الشاشة.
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

    Column(Modifier.fillMaxSize().background(bg).statusBarsPadding()) {
        Column(
            Modifier
                .weight(1f)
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
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                AppLook.entries.forEach { look ->
                    LookOptionCard(look, on = look == current, onClick = { selected = look.code })
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(bg).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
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
