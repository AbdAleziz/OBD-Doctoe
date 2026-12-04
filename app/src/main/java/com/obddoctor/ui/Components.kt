package com.obddoctor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.R
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** الشريط العلوي: اسم الوحدة (يمين) + عنوان الشاشة (وسط) + إجراء (يسار). */
@Composable
fun TopBar(
    title: String,
    ecuLabel: String,
    onEcuClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Box(Modifier.fillMaxWidth().height(60.dp)) {
        Text(
            title,
            Modifier.align(Alignment.Center),
            fontSize = 25.sp,
            fontWeight = FontWeight.Medium,
            color = Ink.accent,
        )
        Row(
            Modifier
                .align(Alignment.CenterStart)
                .clickable(onClick = onEcuClick)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(ecuLabel, fontSize = 16.sp, color = Ink.muted)
            Icon(
                painterResource(R.drawable.ic_chevron_down),
                contentDescription = null,
                tint = Ink.muted,
                modifier = Modifier.size(18.dp),
            )
        }
        if (trailing != null) Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
    }
}

/** بلاطة قراءة: القيمة في الأعلى والاسم في الشريط السفلي (كما في التصميم المرجعي). */
@Composable
fun ParamTile(
    value: Float?,
    label: String,
    unit: String,
    digits: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Ink.surface),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (value == null) "--" else String.format(Locale.US, "%.${digits}f", value),
                fontFamily = Mono,
                fontSize = 27.sp,
                fontWeight = FontWeight.Medium,
                color = if (value == null) Ink.textDim else Ink.text,
            )
            Text(
                if (value == null) "غير متوفر" else unit,
                fontSize = 12.sp,
                color = Ink.muted,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(Ink.surfaceHigh)
                .padding(vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, fontSize = 13.sp, color = Ink.text, maxLines = 1)
        }
    }
}

/** شريط دورات المحرك المقسّم: أخضر ثم أصفر ثم أحمر. */
@Composable
fun RpmBar(value: Float?, max: Float = 8000f, segments: Int = 26, modifier: Modifier = Modifier) {
    val frac = ((value ?: 0f) / max).coerceIn(0f, 1f)
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(segments) { i ->
                val zone = i / segments.toFloat()
                val color = when {
                    zone < 0.55f -> Ink.ok
                    zone < 0.78f -> Ink.warn
                    else -> Ink.bad
                }
                val on = (i + 1) / segments.toFloat() <= frac
                Box(
                    Modifier
                        .weight(1f)
                        .height(17.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (on) color else color.copy(alpha = 0.16f)),
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (value == null) "--" else value.roundToInt().toString(),
                fontFamily = Mono,
                fontSize = 19.sp,
                color = Ink.textDim,
            )
            Spacer(Modifier.weight(1f))
            Text("RPM", fontSize = 19.sp, color = Ink.textDim)
        }
    }
}

/** عداد قوسي بألوان التصميم. */
@Composable
fun ArcGauge(
    value: Float?,
    min: Float,
    max: Float,
    label: String,
    unit: String,
    digits: Int = 0,
    modifier: Modifier = Modifier,
) {
    val frac = if (value == null) 0f else ((value - min) / (max - min)).coerceIn(0f, 1f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp),
        ) {
            val side = size.minDimension
            val stroke = side * 0.08f
            val inset = stroke / 2 + size.width * 0.03f
            val topLeft = Offset(inset, size.height - inset - side * 0.30f)
            val arc = Size(size.width - inset * 2, side * 0.82f)
            // اتجاه معكوس ليناسب القراءة من اليمين لليسار: التعبئة تبدأ من اليمين
            val start = 30f
            val sweep = 240f
            drawArc(
                Ink.track, start, -sweep, false, topLeft, arc,
                style = Stroke(stroke, cap = StrokeCap.Butt),
            )
            if (value != null) {
                drawArc(
                    Ink.accent, start, -sweep * frac, false, topLeft, arc,
                    style = Stroke(stroke, cap = StrokeCap.Butt),
                )
            }
            val c = Offset(size.width / 2f, topLeft.y + arc.height / 2f)
            val r = arc.width / 2f - stroke * 1.45f
            for (i in 0..12) {
                val a = Math.toRadians((start - sweep * i / 12).toDouble())
                val len = side * if (i % 3 == 0) 0.06f else 0.032f
                val p1 = Offset(c.x + cos(a).toFloat() * r, c.y + sin(a).toFloat() * r)
                val p2 = Offset(c.x + cos(a).toFloat() * (r - len), c.y + sin(a).toFloat() * (r - len))
                drawLine(Ink.muted, p1, p2, strokeWidth = 2.5f)
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (value == null) "--" else String.format(Locale.US, "%.${digits}f", value),
                fontFamily = Mono,
                fontSize = 30.sp,
                fontWeight = FontWeight.Medium,
                color = if (value == null) Ink.textDim else Ink.text,
            )
            Text(unit, fontFamily = Mono, fontSize = 12.sp, color = Ink.muted)
            Text(label, fontSize = 12.sp, color = Ink.muted)
        }
    }
}

/** بطاقة «لا يوجد اتصال» مع زر فتح قائمة الاتصال: تُعرض بدل نتائج فارغة قد تُفهم كأن السيارة سليمة. */
@Composable
fun NotConnectedCard(onOpenConnect: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier) {
        Text(
            stringResource(R.string.status_disconnected_title),
            fontSize = 17.sp,
            color = Ink.text,
            fontWeight = FontWeight.Medium,
        )
        Text(
            stringResource(R.string.status_disconnected_body),
            fontSize = 13.sp,
            color = Ink.muted,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onOpenConnect,
            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            shape = RoundedCornerShape(6.dp),
        ) {
            Text(stringResource(R.string.status_open_conn), fontSize = 14.sp)
        }
    }
}

/** عنوان قسم. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(top = 18.dp, bottom = 8.dp),
        fontSize = 15.sp,
        color = Ink.muted,
        fontWeight = FontWeight.Medium,
    )
}

/** بطاقة عامة. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Ink.surface)
            .padding(14.dp),
        content = content,
    )
}

/** صف معلومات: اسم على اليمين وقيمة على اليسار. */
@Composable
fun InfoRow(label: String, value: String, valueColor: Color = Ink.text, mono: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp, color = Ink.textDim, modifier = Modifier.weight(1f))
        Text(
            value,
            fontSize = 15.sp,
            color = valueColor,
            fontFamily = if (mono) Mono else FontFamily.Default,
        )
    }
}

/** شارة حالة صغيرة. */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, fontSize = 12.sp, color = color)
    }
}

/** نقطة ملوّنة لحالة الاتصال. */
@Composable
fun Dot(color: Color, size: Int = 9) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color),
    )
}
