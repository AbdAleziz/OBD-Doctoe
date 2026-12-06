package com.obddoctor.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import com.obddoctor.obd.Level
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
            fontSize = 28.sp,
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
            Text(ecuLabel, fontSize = 18.sp, color = Ink.muted)
            Icon(
                painterResource(R.drawable.ic_chevron_down),
                contentDescription = null,
                tint = Ink.muted,
                modifier = Modifier.size(24.dp),
            )
        }
        if (trailing != null) Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
    }
}

/** لون المستوى: سماوي طبيعي، أصفر تحذير، أحمر خطر. */
fun levelColor(l: Level): Color = when (l) {
    Level.OK -> Ink.accent
    Level.WARN -> Ink.warn
    Level.BAD -> Ink.bad
}

/**
 * بطاقة قراءة: الاسم في الأعلى، القيمة الكبيرة والوحدة، وشريط رفيع يبيّن موقع القيمة ضمن مداها.
 * لون القيمة والشريط يتغير مع [level] فيلفت النظر لأي قراءة غير طبيعية.
 */
@Composable
fun ParamTile(
    value: Float?,
    label: String,
    unit: String,
    digits: Int,
    fraction: Float? = null,
    level: Level = Level.OK,
    modifier: Modifier = Modifier,
) {
    val color = levelColor(level)
    val target = if (value == null) 0f else (fraction ?: 0f).coerceIn(0f, 1f)
    val frac by animateFloatAsState(target, tween(300), label = "tile")
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Ink.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(label, fontSize = 13.sp, color = Ink.muted, maxLines = 1)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                if (value == null) "--" else String.format(Locale.US, "%.${digits}f", value),
                fontFamily = Mono,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = if (value == null) Ink.textDim else if (level == Level.OK) Ink.text else color,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                if (value == null) stringResource(R.string.na_value) else unit,
                fontSize = 12.sp,
                color = Ink.muted,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Ink.surfaceHigh),
        ) {
            if (fraction != null && value != null) {
                Box(
                    Modifier
                        .fillMaxWidth(frac)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(color),
                )
            }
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

/**
 * عداد قوسي داخل بطاقة. القوس يتحرك بسلاسة ويتلوّن حسب [level] مع توهج خفيف،
 * والقيمة في المنتصف والاسم تحتها. يُعرض عدادان جنباً إلى جنب.
 */
@Composable
fun ArcGauge(
    value: Float?,
    min: Float,
    max: Float,
    label: String,
    unit: String,
    digits: Int = 0,
    level: Level = Level.OK,
    modifier: Modifier = Modifier,
) {
    val target = if (value == null) 0f else ((value - min) / (max - min)).coerceIn(0f, 1f)
    val frac by animateFloatAsState(target, tween(300), label = "arc")
    val color = levelColor(level)
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Ink.surface)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val side = size.minDimension
                val stroke = side * 0.085f
                val arcSide = side - stroke * 2f
                val topLeft = Offset((size.width - arcSide) / 2f, (size.height - arcSide) / 2f)
                val arcSize = Size(arcSide, arcSide)
                // اتجاه معكوس ليناسب القراءة من اليمين لليسار: التعبئة تبدأ من اليمين
                val start = 30f
                val sweep = 240f
                drawArc(
                    Ink.surfaceHigh, start, -sweep, false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                if (value != null && frac > 0.001f) {
                    drawArc(
                        color.copy(alpha = 0.22f), start, -sweep * frac, false, topLeft, arcSize,
                        style = Stroke(stroke * 1.7f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color, start, -sweep * frac, false, topLeft, arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = arcSide / 2f - stroke * 1.2f
                for (i in 0..12) {
                    val a = Math.toRadians((start - sweep * i / 12).toDouble())
                    val len = side * if (i % 3 == 0) 0.05f else 0.028f
                    val p1 = Offset(c.x + cos(a).toFloat() * r, c.y + sin(a).toFloat() * r)
                    val p2 = Offset(c.x + cos(a).toFloat() * (r - len), c.y + sin(a).toFloat() * (r - len))
                    drawLine(Ink.muted.copy(alpha = 0.55f), p1, p2, strokeWidth = 2f)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (value == null) "--" else String.format(Locale.US, "%.${digits}f", value),
                    fontFamily = Mono,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (value == null) Ink.textDim else if (level == Level.OK) Ink.text else color,
                )
                Text(unit, fontFamily = Mono, fontSize = 12.sp, color = Ink.muted)
            }
        }
        Text(label, fontSize = 14.sp, color = Ink.textDim, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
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

/** عنوان صفحة فرعية مع زر رجوع في جهة البداية. */
@Composable
fun SubHeaderTitle(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) {
            Icon(
                painterResource(R.drawable.ic_chevron_down),
                contentDescription = null,
                tint = Ink.accent,
                modifier = Modifier.size(30.dp).rotate(-90f),
            )
            Text(stringResource(R.string.back), fontSize = 18.sp, color = Ink.accent)
        }
        Spacer(Modifier.weight(1f))
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Ink.text)
        Spacer(Modifier.width(12.dp))
    }
}

/** عنوان قسم. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(top = 18.dp, bottom = 8.dp),
        fontSize = 18.sp,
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
        Text(label, fontSize = 17.sp, color = Ink.textDim, modifier = Modifier.weight(1f))
        Text(
            value,
            fontSize = 17.sp,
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
        Text(text, fontSize = 14.sp, color = color)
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
